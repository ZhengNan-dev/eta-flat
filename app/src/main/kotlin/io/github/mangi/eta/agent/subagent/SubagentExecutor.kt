package io.github.mangi.eta.agent.subagent

import io.github.mangi.eta.R
import io.github.mangi.eta.agent.device.AgentDeviceProfile
import io.github.mangi.eta.agent.memory.AgentMemoryContext
import io.github.mangi.eta.agent.model.provider.AgentModelClient
import io.github.mangi.eta.agent.model.provider.AgentModelExecutionException
import io.github.mangi.eta.agent.runtime.ipc.AgentEvent
import io.github.mangi.eta.agent.runtime.AgentRunCancelledException
import io.github.mangi.eta.agent.runtime.AgentRunController
import io.github.mangi.eta.agent.skill.SkillContext
import io.github.mangi.eta.agent.terminal.TerminalExecutionContext
import io.github.mangi.eta.agent.tool.AgentToolCapabilities
import io.github.mangi.eta.core.AppStrings
import org.json.JSONArray
import org.json.JSONObject

/**
 * 执行单次 `subagent` 工具调用：管理独立子上下文、过滤工具目录、实时镜像内部步骤，并向父 Agent 返回结构化摘要。
 *
 * 子代理始终跑在独立线程上，父线程只等待结果：
 * - `run_in_background=true` 或卡片手动转后台时父线程立即返回 ack，子代理继续跑，
 *   完成后结果经 [SubagentBackgroundRegistry] 自动注入下一轮（当前 run steering / 下一 run 上下文）。
 * - 前台等待时父 run 被取消会连带取消子代理；已转后台的则与父 run 解绑，不受父取消影响。
 * - 工具软上限、打转拦截、connection closed 断步重试见 [SubagentToolGuard] 与 [runChild]。
 */
internal class SubagentExecutor(
    private val conversationKey: String,
    private val parentController: AgentRunController,
    private val configProvider: () -> AgentModelClient.ModelConfig,
    private val capabilitiesProvider: () -> AgentToolCapabilities,
    private val baseToolExecutor: AgentModelClient.ToolExecutor,
    private val skillContext: SkillContext,
    private val memoryContext: AgentMemoryContext,
    private val mcpTools: JSONArray,
    private val executionContext: TerminalExecutionContext?,
    private val deviceProfile: AgentDeviceProfile? = null,
    private val onProgress: (AgentEvent.SubagentProgress) -> Unit,
    private val nanoTime: () -> Long = System::nanoTime,
    private val limitsProvider: () -> SubagentLimits = SubagentLimits::fromPrefs,
) {
    fun execute(
        parentRound: Int,
        toolCall: AgentModelClient.ToolCall,
    ): AgentModelClient.ToolResult {
        parentController.throwIfCancelled()
        val args = runCatching { JSONObject(toolCall.argumentsJson) }.getOrNull()
            ?: return errorResult("INVALID_ARGUMENTS", "subagent 参数必须是合法的 JSON 对象")

        val prompt = args.optString("prompt").trim()
        val description = args.optString("description").trim()
            .replace(Regex("\\s+"), " ")
            .takeUtf16Safe(120)
        if (prompt.isEmpty()) {
            return errorResult("INVALID_ARGUMENTS", "prompt 不能为空")
        }
        if (description.isEmpty()) {
            return errorResult("INVALID_ARGUMENTS", "description 不能为空")
        }

        val resumeId = args.optString("resume").trim()
        val requestedType = args.optString("subagent_type").trim().lowercase()
        val isResume = resumeId.isNotEmpty()
        val limits = limitsProvider()
        val backgroundRequestedByModel = args.optBoolean("run_in_background", false)
        val wantBackground = backgroundRequestedByModel && limits.backgroundEnabled

        if (isResume && requestedType.isNotEmpty()) {
            return errorResult(
                "RESUME_WITH_TYPE_UNAVAILABLE",
                "resume 续接已有 Subagent 时不得同时指定 subagent_type；请仅传递 resume 与 prompt。",
            )
        }

        val entry: SubagentSessionStore.Entry
        val priorHistory: List<AgentModelClient.ConversationMessage>
        if (isResume) {
            val existing = SubagentSessionStore.get(conversationKey, resumeId)
                ?: return errorResult(
                    "SUBAGENT_NOT_FOUND",
                    "未找到可续接的 Subagent：$resumeId（可能已过期或不属于当前会话）",
                )
            if (!existing.running.compareAndSet(false, true)) {
                return errorResult(
                    "SUBAGENT_ALREADY_RUNNING",
                    "Subagent $resumeId 当前正在运行中，无法并发续接",
                )
            }
            entry = existing
            priorHistory = existing.history
        } else {
            val catalog = SubagentProfileCatalog.listAll()
            val customRole = args.optString("role").trim()
            val customTools = args.optJSONArray("tools").toStringList()
            val profile = SubagentProfile.resolve(
                name = requestedType,
                catalog = catalog,
                customRole = customRole,
                customTools = customTools,
            )
            entry = SubagentSessionStore.create(conversationKey, profile)
            priorHistory = emptyList()
        }

        val profile = entry.profile
        val subagentId = entry.subagentId
        val childController = AgentRunController()

        val resolvedConfig = runCatching { configProvider() }.getOrElse { throwable ->
            SubagentSessionStore.releaseRunning(conversationKey, subagentId)
            return errorResult("SUBAGENT_CONFIG_ERROR", throwable.message ?: "无法加载 Subagent 模型配置")
        }
        val modelLabel = resolvedConfig.modelDisplayName.ifBlank { resolvedConfig.model }
        val jobKey = SubagentBackgroundRegistry.jobKey(conversationKey, subagentId)
        val tracker = SubagentStepTracker(
            subagentId = subagentId,
            subagentType = profile.name,
            description = description,
            prompt = prompt.truncateWithEllipsis(MAX_SNAPSHOT_PROMPT_CHARS),
            model = modelLabel,
            resumed = isResume,
            jobKey = jobKey,
            background = wantBackground,
        )
        val handle = SubagentBackgroundRegistry.register(
            conversationKey = conversationKey,
            subagentId = subagentId,
            subagentType = profile.name,
            description = description,
            background = wantBackground,
        )

        var lastEmitNanos = 0L
        var lastEmittedJson: String? = null
        val publishLock = Any()
        fun publishSnapshot(force: Boolean): String = synchronized(publishLock) {
            val now = nanoTime()
            if (!force && lastEmittedJson != null && now - lastEmitNanos < PROGRESS_THROTTLE_NANOS) {
                return lastEmittedJson.orEmpty()
            }
            val snapshot = tracker.snapshot()
            val encoded = snapshot.encodeForWire()
            if (!force && encoded == lastEmittedJson) {
                return encoded
            }
            lastEmitNanos = now
            lastEmittedJson = encoded
            SubagentBackgroundRegistry.updateSnapshot(
                jobKey = jobKey,
                snapshotJson = encoded,
                status = snapshot.status,
                background = snapshot.background,
            )
            // 转后台后停走父 run 事件通道：父 run 结束后通道已关闭，继续发会污染 checkpoint；
            // 卡片与输入框条改订阅注册表。转后台前的前台进度照常发。
            if (!handle.background) {
                onProgress(
                    AgentEvent.SubagentProgress(
                        round = parentRound,
                        toolCallId = toolCall.id,
                        subagentId = subagentId,
                        subagentType = profile.name,
                        snapshotJson = encoded,
                    ),
                )
            }
            encoded
        }

        publishSnapshot(force = true)

        val worker = Thread({
            val result = try {
                runChild(
                    toolCall = toolCall,
                    prompt = prompt,
                    description = description,
                    profile = profile,
                    subagentId = subagentId,
                    priorHistory = priorHistory,
                    resolvedConfig = resolvedConfig,
                    modelLabel = modelLabel,
                    childController = childController,
                    tracker = tracker,
                    limits = limits,
                    publishSnapshot = ::publishSnapshot,
                )
            } catch (throwable: Throwable) {
                // runChild 已兜底绝大多数异常；这里只防线程静默死亡导致父线程永等。
                SubagentSessionStore.releaseRunning(conversationKey, subagentId)
                tracker.markFailed(throwable.message ?: throwable.javaClass.simpleName, tracker.partialOutput())
                errorResult("SUBAGENT_FAILED", throwable.message ?: throwable.javaClass.simpleName)
                    .copy(command = publishSnapshot(force = true))
            }
            val terminalSnapshot = result.command ?: publishSnapshot(force = true)
            val ackedBackground = handle.complete(result.content, terminalSnapshot)
            SubagentBackgroundRegistry.finish(
                jobKey = jobKey,
                status = tracker.snapshot().status,
                snapshotJson = terminalSnapshot,
            )
            if (ackedBackground) {
                SubagentBackgroundRegistry.deliverResult(
                    conversationKey = conversationKey,
                    injectionText = backgroundInjectionText(
                        subagentId = subagentId,
                        description = description,
                        resultContent = result.content,
                    ),
                )
            }
        }, "subagent-$subagentId").apply { isDaemon = true }
        worker.start()

        if (wantBackground && handle.tryAckBackground()) {
            tracker.markBackground()
            return backgroundAck(
                subagentId = subagentId,
                profileName = profile.name,
                description = description,
                modelLabel = modelLabel,
                snapshotJson = publishSnapshot(force = true),
            )
        }

        // 前台等待：手动转后台释放等待；父取消连带取消子代理（已后台的除外）。
        while (!handle.isDone) {
            if (handle.backgroundRequested.get() && limits.backgroundEnabled) {
                if (handle.tryAckBackground()) {
                    tracker.markBackground()
                    return backgroundAck(
                        subagentId = subagentId,
                        profileName = profile.name,
                        description = description,
                        modelLabel = modelLabel,
                        snapshotJson = publishSnapshot(force = true),
                    )
                }
                break
            }
            if (parentController.isCancelled) {
                childController.cancel()
            }
            handle.awaitSlice(WAIT_SLICE_MS)
        }
        if (parentController.isCancelled) {
            throw AgentRunCancelledException()
        }
        val content = handle.resultContent
            ?: return errorResult("SUBAGENT_FAILED", "Subagent 未返回结果")
        val finalContent = if (backgroundRequestedByModel && !limits.backgroundEnabled) {
            // 后台开关关着：已按前台跑完，明说一句避免主模型以为还在后台。
            runCatching {
                JSONObject(content).put("background", "disabled_ran_foreground").toString()
            }.getOrDefault(content)
        } else {
            content
        }
        return AgentModelClient.ToolResult(content = finalContent, command = handle.resultCommand)
    }

    private fun backgroundAck(
        subagentId: String,
        profileName: String,
        description: String,
        modelLabel: String,
        snapshotJson: String,
    ): AgentModelClient.ToolResult = AgentModelClient.ToolResult(
        content = JSONObject()
            .put("ok", true)
            .put("subagent_id", subagentId)
            .put("subagent_type", profileName)
            .put("description", description)
            .put("model", modelLabel)
            .put("status", "background_running")
            .put("background", true)
            .put(
                "message",
                "子代理已转后台运行，父代理可继续做别的事。结果完成后会自动注入下一轮上下文，" +
                    "不要轮询等待、不要重复派发同一任务；需要追问时等结果注入后用 resume=\"$subagentId\"。",
            )
            .toString(),
        command = snapshotJson,
    )

    private fun backgroundInjectionText(
        subagentId: String,
        description: String,
        resultContent: String,
    ): String {
        val parsed = runCatching { JSONObject(resultContent) }.getOrNull()
        val status = parsed?.optString("status").orEmpty().ifBlank { "completed" }
        val body = parsed?.optString("summary")?.takeIf { it.isNotBlank() }
            ?: parsed?.optString("message")?.takeIf { it.isNotBlank() }
            ?: resultContent
        return "[后台子代理结果注入] subagent_id=$subagentId，任务「$description」，状态=$status。\n" +
            body.take(MAX_INJECTION_CHARS) +
            "\n（这是系统注入的后台子代理结果，不是用户新指令。请结合当前任务使用该结果，" +
            "不要重复派发同一子任务；需深挖可用 subagent(resume=\"$subagentId\", ...) 续接。）"
    }

    private fun runChild(
        toolCall: AgentModelClient.ToolCall,
        prompt: String,
        description: String,
        profile: SubagentProfile,
        subagentId: String,
        priorHistory: List<AgentModelClient.ConversationMessage>,
        resolvedConfig: AgentModelClient.ModelConfig,
        modelLabel: String,
        childController: AgentRunController,
        tracker: SubagentStepTracker,
        limits: SubagentLimits,
        publishSnapshot: (Boolean) -> String,
    ): AgentModelClient.ToolResult {
        val readOnly = profile.isReadOnlyProfile()
        val guard = SubagentToolGuard(readOnly = readOnly, limits = limits)

        val childToolExecutor = AgentModelClient.ToolExecutor { subCall ->
            childController.throwIfCancelled()
            if (!profile.isToolAllowed(subCall.name, subCall.argumentsJson)) {
                AgentModelClient.ToolResult(
                    content = JSONObject()
                        .put("ok", false)
                        .put("code", "SUBAGENT_TOOL_FORBIDDEN")
                        .put(
                            "message",
                            "当前 Subagent (${profile.name}) 不允许调用工具 ${subCall.name}",
                        )
                        .toString(),
                )
            } else {
                when (val decision = guard.beforeCall(subCall.name, subCall.argumentsJson)) {
                    is SubagentToolGuard.Decision.Block -> {
                        if (decision.forceWrapUp) {
                            // 拦截后仍连呼：取消子 run 强制收尾，外层按软上限交阶段小结而非取消。
                            childController.cancel()
                        }
                        AgentModelClient.ToolResult(
                            content = JSONObject()
                                .put("ok", false)
                                .put("code", decision.code)
                                .put("message", decision.message)
                                .toString(),
                        )
                    }
                    SubagentToolGuard.Decision.Allow -> {
                        var result = baseToolExecutor.execute(subCall)
                        // connection closed 只重试断掉的这一步 1 次（限只读工具，避免写操作重复执行），不整活重跑。
                        if (!isOkResult(result.content) &&
                            SubagentConnectionClosed.isConnectionClosed(result.content) &&
                            subCall.name in SubagentProfile.READ_ONLY_TOOLS
                        ) {
                            childController.throwIfCancelled()
                            result = baseToolExecutor.execute(subCall)
                        }
                        guard.afterCall(
                            toolName = subCall.name,
                            argumentsJson = subCall.argumentsJson,
                            resultContent = result.content,
                            ok = isOkResult(result.content),
                        )
                        result
                    }
                }
            }
        }

        val cap = limits.capFor(readOnly)
        val budgetGuidance = if (limits.softCapEnabled) {
            "\n\n工具预算（软上限）：本次最多约 $cap 次工具调用" +
                "（${if (readOnly) "只读" else "干活"}档），有新进展会自动续一截。" +
                "请高效检索、不要重复查同一文件/同一关键词；接近上限时优先收尾，" +
                "触顶后按【查到】【未查完】【卡点】三段交阶段小结。"
        } else {
            ""
        }
        val subagentConfig = resolvedConfig.copy(
            systemPrompt = profile.buildSystemPrompt() + budgetGuidance,
            subagentTools = false,
        )

        // 并行闸门：同时真正执行的子代理最多 3 个，其余在此排队（后台/前台一致）。
        if (!SubagentBackgroundRegistry.acquireParallelSlot { childController.isCancelled }) {
            SubagentSessionStore.releaseRunning(conversationKey, subagentId)
            tracker.markCancelled(tracker.partialOutput())
            return AgentModelClient.ToolResult(
                content = JSONObject()
                    .put("ok", false)
                    .put("code", "SUBAGENT_CANCELLED")
                    .put("subagent_id", subagentId)
                    .put("status", SubagentActivitySnapshot.STATUS_CANCELLED)
                    .put("message", AppStrings.get(R.string.subagent_status_stopped, "已停止"))
                    .toString(),
                command = publishSnapshot(true),
            )
        }

        try {
            var attemptPrompt = prompt
            var attemptHistory = priorHistory
            var connectionRetried = false
            while (true) {
                try {
                    val response = AgentModelClient.complete(
                        config = subagentConfig,
                        prompt = attemptPrompt,
                        toolExecutor = childToolExecutor,
                        history = attemptHistory,
                        runController = childController,
                        skillContext = skillContext,
                        memoryContext = memoryContext,
                        additionalTools = profile.filterTools(mcpTools),
                        executionContext = executionContext,
                        capabilitiesProvider = capabilitiesProvider,
                        sessionId = "$conversationKey-$subagentId",
                        operationId = "${toolCall.id}-$subagentId",
                        deviceProfile = deviceProfile,
                        toolFilter = profile::filterTools,
                        onEvent = { childEvent ->
                            val force = tracker.onChildEvent(childEvent)
                            publishSnapshot(force)
                        },
                    )
                    val updatedHistory = attemptHistory +
                        AgentModelClient.buildUserHistoryMessage(attemptPrompt, emptyList()) +
                        response.transcript
                    SubagentSessionStore.complete(conversationKey, subagentId, updatedHistory)
                    val capped = guard.isCapped
                    val summary = if (capped && !response.content.contains("【查到】")) {
                        SubagentToolGuard.stageSummary(
                            reason = guard.capReason.orEmpty(),
                            partialOutput = response.content,
                            progressDigest = tracker.buildProgressDigest(),
                        )
                    } else {
                        response.content
                    }
                    if (capped) {
                        tracker.markSoftCap(summary)
                    } else {
                        tracker.markCompleted(response.content)
                    }
                    val terminalSnapshot = publishSnapshot(true)
                    return AgentModelClient.ToolResult(
                        content = JSONObject()
                            .put("ok", true)
                            .put("subagent_id", subagentId)
                            .put("subagent_type", profile.name)
                            .put("description", description)
                            .put("model", modelLabel)
                            .put(
                                "status",
                                if (capped) {
                                    SubagentActivitySnapshot.STATUS_SOFT_CAP
                                } else {
                                    SubagentActivitySnapshot.STATUS_COMPLETED
                                },
                            )
                            .put("tool_calls", tracker.toolCount())
                            .put("soft_cap", capped)
                            .put("soft_cap_limit", guard.effectiveCap)
                            .put("soft_cap_extensions", guard.extensionCount)
                            .put("summary", summary)
                            .put(
                                "resume_hint",
                                "如需在此 Subagent 已有上下文基础上继续追问或深挖，可调用 subagent(resume=\"$subagentId\", prompt=\"...\", description=\"...\")。",
                            )
                            .toString(),
                        command = terminalSnapshot,
                    )
                } catch (throwable: Throwable) {
                    // connection closed：保留已完成轨迹，只从断点续接 1 次，不整活重跑。
                    val execution = throwable as? AgentModelExecutionException
                    if (!connectionRetried &&
                        !childController.isCancelled &&
                        !guard.isCapped &&
                        execution != null &&
                        SubagentConnectionClosed.isConnectionClosed(execution.cause ?: execution)
                    ) {
                        connectionRetried = true
                        attemptHistory = attemptHistory +
                            AgentModelClient.buildUserHistoryMessage(attemptPrompt, emptyList()) +
                            execution.transcript
                        attemptPrompt = "刚才连接中断（connection closed），已完成的部分都在上面的上下文里。" +
                            "请从断点继续完成原任务：不要重复已完成的工具调用与已写入的修改，" +
                            "只补未完成的部分；若其实已完成，直接交最终小结。"
                        continue
                    }
                    throw throwable
                }
            }
        } catch (throwable: Throwable) {
            val partial = (throwable as? AgentModelExecutionException)?.let { ex ->
                val partialHistory = priorHistory +
                    AgentModelClient.buildUserHistoryMessage(prompt, emptyList()) +
                    ex.transcript
                SubagentSessionStore.complete(conversationKey, subagentId, partialHistory)
                tracker.partialOutput()
            } ?: run {
                SubagentSessionStore.releaseRunning(conversationKey, subagentId)
                tracker.partialOutput()
            }

            // 软上限强制收尾：守卫取消了子 run，但这不是用户取消，交阶段小结给主模型。
            if (guard.isCapped && (!parentController.isCancelled || tracker.background)) {
                val summary = SubagentToolGuard.stageSummary(
                    reason = guard.capReason.orEmpty(),
                    partialOutput = partial,
                    progressDigest = tracker.buildProgressDigest(),
                )
                tracker.markSoftCap(summary)
                val terminalSnapshot = publishSnapshot(true)
                return AgentModelClient.ToolResult(
                    content = JSONObject()
                        .put("ok", true)
                        .put("subagent_id", subagentId)
                        .put("subagent_type", profile.name)
                        .put("description", description)
                        .put("model", modelLabel)
                        .put("status", SubagentActivitySnapshot.STATUS_SOFT_CAP)
                        .put("tool_calls", tracker.toolCount())
                        .put("soft_cap", true)
                        .put("soft_cap_limit", guard.effectiveCap)
                        .put("soft_cap_extensions", guard.extensionCount)
                        .put("summary", summary)
                        .put(
                            "resume_hint",
                            "已触软上限交阶段小结；确需继续可调用 subagent(resume=\"$subagentId\", prompt=\"...\", description=\"...\") 续查，或由主 Agent 直接接手。",
                        )
                        .toString(),
                    command = terminalSnapshot,
                )
            }

            val cancelled = (parentController.isCancelled && !tracker.background) ||
                childController.isCancelled ||
                throwable is AgentRunCancelledException
            val errorMessage = if (cancelled) {
                AppStrings.get(R.string.subagent_status_stopped, "已停止")
            } else {
                throwable.message ?: throwable.javaClass.simpleName
            }
            if (cancelled) {
                tracker.markCancelled(partial)
            } else {
                tracker.markFailed(errorMessage, partial)
            }
            val terminalSnapshot = publishSnapshot(true)

            return AgentModelClient.ToolResult(
                content = JSONObject()
                    .put("ok", false)
                    .put("code", if (cancelled) "SUBAGENT_CANCELLED" else "SUBAGENT_FAILED")
                    .put("subagent_id", subagentId)
                    .put("subagent_type", profile.name)
                    .put("description", description)
                    .put("model", modelLabel)
                    .put(
                        "status",
                        if (cancelled) {
                            SubagentActivitySnapshot.STATUS_CANCELLED
                        } else {
                            SubagentActivitySnapshot.STATUS_FAILED
                        },
                    )
                    .put("message", errorMessage)
                    .apply {
                        if (partial.isNotBlank()) put("partial_output", partial)
                        if (!cancelled) {
                            put(
                                "resume_hint",
                                "可调用 subagent(resume=\"$subagentId\", prompt=\"继续完成未完部分\", description=\"$description\") 恢复执行，或由主 Agent 直接接手。",
                            )
                        }
                    }
                    .toString(),
                command = terminalSnapshot,
            )
        } finally {
            SubagentBackgroundRegistry.releaseParallelSlot()
        }
    }

    private fun isOkResult(content: String): Boolean {
        val parsed = runCatching { JSONObject(content) }.getOrNull() ?: return true
        return if (parsed.has("ok")) parsed.optBoolean("ok", true) else true
    }

    fun executeProfileManagement(toolCall: AgentModelClient.ToolCall): AgentModelClient.ToolResult {
        parentController.throwIfCancelled()
        val args = runCatching { JSONObject(toolCall.argumentsJson) }.getOrNull()
            ?: return errorResult("INVALID_ARGUMENTS", "subagent_profile 参数必须是合法的 JSON 对象")
        return when (val action = args.optString("action").trim().lowercase()) {
            "list" -> {
                val profiles = SubagentProfileCatalog.listAll()
                val items = JSONArray().also { array ->
                    profiles.forEach { profile ->
                        array.put(
                            JSONObject()
                                .put("name", profile.name)
                                .put("builtin", profile.builtin)
                                .put("description", profile.summary)
                                .put("when_to_use", profile.whenToUse)
                                .put("tools", JSONArray(profile.toolHighlights)),
                        )
                    }
                }
                AgentModelClient.ToolResult(
                    content = JSONObject()
                        .put("ok", true)
                        .put("action", "list")
                        .put("agents_dir", SubagentProfileCatalog.defaultAgentsDir().absolutePath)
                        .put("profiles", items)
                        .toString(),
                )
            }

            "get" -> {
                val name = args.optString("name").trim().lowercase()
                if (name.isEmpty()) return errorResult("INVALID_ARGUMENTS", "get 需要提供 name")
                val profile = SubagentProfileCatalog.get(name)
                    ?: return errorResult("SUBAGENT_NOT_FOUND", "未找到 Subagent Profile：$name")
                AgentModelClient.ToolResult(
                    content = JSONObject()
                        .put("ok", true)
                        .put("action", "get")
                        .put("name", profile.name)
                        .put("builtin", profile.builtin)
                        .put("description", profile.summary)
                        .put("when_to_use", profile.whenToUse)
                        .put("tools", JSONArray(profile.toolHighlights))
                        .put("disallowed_tools", JSONArray(profile.disallowedTools.toList()))
                        .put("prompt", profile.roleInstruction)
                        .apply { profile.filePath?.let { put("file_path", it) } }
                        .toString(),
                )
            }

            "save" -> {
                val name = args.optString("name").trim().lowercase()
                val description = args.optString("description").trim()
                val whenToUse = args.optString("when_to_use").trim()
                val prompt = args.optString("prompt").trim()
                val tools = args.optJSONArray("tools").toStringList()
                val disallowedTools = args.optJSONArray("disallowed_tools").toStringList()
                runCatching {
                    SubagentProfileCatalog.saveCustomProfile(
                        name = name,
                        description = description,
                        whenToUse = whenToUse,
                        tools = tools,
                        disallowedTools = disallowedTools,
                        prompt = prompt,
                    )
                }.fold(
                    onSuccess = { saved ->
                        AgentModelClient.ToolResult(
                            content = JSONObject()
                                .put("ok", true)
                                .put("action", "save")
                                .put("name", saved.name)
                                .put("description", saved.summary)
                                .put("tools", JSONArray(saved.toolHighlights))
                                .put("file_path", saved.filePath.orEmpty())
                                .put("message", "已保存自定义 Subagent \"${saved.name}\"，现在可直接通过 subagent(subagent_type=\"${saved.name}\", ...) 调用。")
                                .toString(),
                        )
                    },
                    onFailure = { error ->
                        errorResult("SUBAGENT_SAVE_FAILED", error.message ?: "保存自定义 Subagent 失败")
                    },
                )
            }

            "delete" -> {
                val name = args.optString("name").trim().lowercase()
                if (name.isEmpty()) return errorResult("INVALID_ARGUMENTS", "delete 需要提供 name")
                if (name in SubagentProfile.BUILTIN_NAMES) {
                    return errorResult("BUILTIN_SUBAGENT_IMMUTABLE", "内置 Subagent ($name) 不可删除")
                }
                val deleted = SubagentProfileCatalog.deleteCustomProfile(name)
                if (!deleted) {
                    return errorResult("SUBAGENT_NOT_FOUND", "未找到可删除的自定义 Subagent：$name")
                }
                AgentModelClient.ToolResult(
                    content = JSONObject()
                        .put("ok", true)
                        .put("action", "delete")
                        .put("name", name)
                        .toString(),
                )
            }

            else -> errorResult("INVALID_ARGUMENTS", "未知的 action：$action（可选：list, get, save, delete）")
        }
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return (0 until length())
            .mapNotNull { optString(it)?.trim()?.takeIf(String::isNotEmpty) }
    }

    private fun errorResult(code: String, message: String): AgentModelClient.ToolResult =
        AgentModelClient.ToolResult(
            content = JSONObject()
                .put("ok", false)
                .put("code", code)
                .put("message", message)
                .toString(),
        )

    companion object {
        private const val PROGRESS_THROTTLE_NANOS = 200_000_000L
        private const val MAX_SNAPSHOT_PROMPT_CHARS = 4_000
        private const val WAIT_SLICE_MS = 100L
        private const val MAX_INJECTION_CHARS = 8_000
    }
}
