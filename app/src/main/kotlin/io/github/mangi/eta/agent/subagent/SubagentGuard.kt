package io.github.mangi.eta.agent.subagent

import io.github.mangi.eta.config.Prefs
import org.json.JSONArray
import org.json.JSONObject

/**
 * 子代理软上限配置。只封顶子代理自己的工具调用次数，不限制主模型轮次，
 * 也不恢复双阶段编排 / 一刀切执行轮次限制。
 */
internal data class SubagentLimits(
    val softCapEnabled: Boolean = true,
    val backgroundEnabled: Boolean = true,
    val readOnlyCap: Int = DEFAULT_READ_ONLY_CAP,
    val workerCap: Int = DEFAULT_WORKER_CAP,
    val maxParallel: Int = MAX_PARALLEL,
    /** 到顶时若本段确有新进展，自动续的段数上限（每段为基础封顶的 40%，向上取整）。 */
    val maxExtensions: Int = 2,
) {
    fun capFor(readOnly: Boolean): Int =
        (if (readOnly) readOnlyCap else workerCap).coerceIn(1, 500)

    companion object {
        const val DEFAULT_READ_ONLY_CAP = 25
        const val DEFAULT_WORKER_CAP = 60
        const val MAX_PARALLEL = 3

        fun fromPrefs(): SubagentLimits = SubagentLimits(
            softCapEnabled = Prefs.isEnabled(Prefs.Keys.AGENT_SUBAGENT_SOFT_CAP_ENABLED),
            backgroundEnabled = Prefs.isEnabled(Prefs.Keys.AGENT_SUBAGENT_BACKGROUND_ENABLED),
            readOnlyCap = Prefs.getLocalInt(Prefs.Keys.AGENT_SUBAGENT_READONLY_CAP, DEFAULT_READ_ONLY_CAP),
            workerCap = Prefs.getLocalInt(Prefs.Keys.AGENT_SUBAGENT_WORKER_CAP, DEFAULT_WORKER_CAP),
        )
    }
}

/** 软上限/打转拦截后模型仍反复调用工具时抛出，强制以阶段小结收尾。 */
internal class SubagentSoftCapException(val reason: String) :
    RuntimeException("subagent soft cap: $reason")

/**
 * 单个子代理的工具调用守卫（线程安全）：
 * - 计数封顶：只读默认 25、干活默认 60；到顶先看本段有无新进展，有则自动续一截，
 *   无则拦截后续工具并要求交阶段小结（查到/未查完/卡点）；拦截后仍连呼 3 次直接强制收尾。
 * - 打转拦截：同一文件同范围 / 同关键词同路径等重复查询（中间无写入）直接拦截，不计数。
 * - 进展判定：新签名且成功且结果内容未见过，或成功写入文件；重复查询不算进展。
 */
internal class SubagentToolGuard(
    private val readOnly: Boolean,
    private val limits: SubagentLimits,
) {
    sealed interface Decision {
        data object Allow : Decision
        data class Block(val code: String, val message: String, val forceWrapUp: Boolean) : Decision
    }

    private val lock = Any()
    private var executed = 0
    private var currentCap = limits.capFor(readOnly)
    private var extensionsUsed = 0
    private var progressInSegment = 0
    private var blockedStrikes = 0
    private var cappedReason: String? = null
    private val seenSignatures = linkedMapOf<String, Int>()
    private val seenResultHashes = mutableSetOf<Int>()
    private var lastWriteIndex = -1

    val isCapped: Boolean get() = synchronized(lock) { cappedReason != null }
    val capReason: String? get() = synchronized(lock) { cappedReason }
    val executedCount: Int get() = synchronized(lock) { executed }
    val effectiveCap: Int get() = synchronized(lock) { currentCap }
    val extensionCount: Int get() = synchronized(lock) { extensionsUsed }

    fun beforeCall(toolName: String, argumentsJson: String): Decision = synchronized(lock) {
        if (!limits.softCapEnabled) return Decision.Allow
        cappedReason?.let { reason ->
            blockedStrikes += 1
            return Decision.Block(
                code = "SUBAGENT_SOFT_CAP_REACHED",
                message = wrapUpInstruction(reason),
                forceWrapUp = blockedStrikes >= MAX_BLOCKED_STRIKES,
            )
        }
        val signature = signature(toolName, argumentsJson)
        val seenAt = seenSignatures[signature]
        if (seenAt != null && isRepeatSensitive(toolName) && lastWriteIndex < seenAt) {
            blockedStrikes += 1
            if (blockedStrikes >= MAX_BLOCKED_STRIKES) {
                cappedReason = "原地打转：重复查询同一文件/关键词且无新进展"
                return Decision.Block(
                    code = "SUBAGENT_REPEAT_BLOCKED",
                    message = wrapUpInstruction(cappedReason!!),
                    forceWrapUp = true,
                )
            }
            return Decision.Block(
                code = "SUBAGENT_REPEAT_BLOCKED",
                message = "已拦截重复查询：$toolName 的相同参数（同一文件/关键词）此前已查过，" +
                    "中间也没有写入变更，结果不会变。请直接使用上次结果；确需新信息请换文件、换关键词或换范围，" +
                    "不要原样重试。重复拦截累计 $blockedStrikes/$MAX_BLOCKED_STRIKES 次，到顶将强制交阶段小结。",
                forceWrapUp = false,
            )
        }
        if (executed >= currentCap) {
            if (extensionsUsed < limits.maxExtensions && progressInSegment >= PROGRESS_THRESHOLD) {
                extensionsUsed += 1
                val extension = (limits.capFor(readOnly) * 2 + 4) / 5
                currentCap += extension
                progressInSegment = 0
            } else {
                cappedReason = "工具调用达到软上限 $currentCap 次" +
                    if (extensionsUsed > 0) "（含自动续段 $extensionsUsed 次）" else ""
                blockedStrikes += 1
                return Decision.Block(
                    code = "SUBAGENT_SOFT_CAP_REACHED",
                    message = wrapUpInstruction(cappedReason!!),
                    forceWrapUp = blockedStrikes >= MAX_BLOCKED_STRIKES,
                )
            }
        }
        seenSignatures[signature] = executed
        executed += 1
        Decision.Allow
    }

    fun afterCall(toolName: String, argumentsJson: String, resultContent: String, ok: Boolean) {
        if (!limits.softCapEnabled || !ok) return
        synchronized(lock) {
            if (isWriteTool(toolName)) {
                lastWriteIndex = executed
                progressInSegment += PROGRESS_THRESHOLD
                return
            }
            val hash = resultContent.hashCode()
            if (seenResultHashes.add(hash)) {
                progressInSegment += 1
            }
        }
    }

    private fun wrapUpInstruction(reason: String): String =
        "已达到子代理软上限（$reason），后续工具调用已被拦截，不要再调用任何工具。" +
            "请立即用纯文本交阶段小结给主模型，严格按三段写：\n" +
            "【查到】已确认的事实、关键路径/数据（没有就写无）\n" +
            "【未查完】还没查/没做完的部分（没有就写无）\n" +
            "【卡点】卡在哪里、需要主模型或用户补什么（没有就写无）"

    companion object {
        private const val MAX_BLOCKED_STRIKES = 3
        private const val PROGRESS_THRESHOLD = 3

        private val WRITE_TOOLS = setOf(
            "write_file", "edit_file", "delete_file", "apply_patch", "terminal",
        )
        private val REPEAT_SENSITIVE_TOOLS = setOf(
            "read_file", "stat_file", "list_directory", "glob_files", "grep_files",
            "read_image", "show_image", "web_search", "fetch_url", "get_logcat", "search_files",
            "search_messages", "search_notes", "search_calendar_events", "search_contacts",
        )

        fun isWriteTool(toolName: String): Boolean = toolName in WRITE_TOOLS

        fun isRepeatSensitive(toolName: String): Boolean =
            toolName in REPEAT_SENSITIVE_TOOLS || toolName.startsWith("search_")

        /**
         * 规范化签名：只取决定结果的关键字段（路径/关键词/范围/URL/命令），
         * 忽略大小写与多余空白，避免换个 flag 就绕过重复拦截；读同一文件不同 offset 视为不同查询。
         */
        fun signature(toolName: String, argumentsJson: String): String {
            val args = runCatching { JSONObject(argumentsJson.ifBlank { "{}" }) }.getOrNull()
                ?: return "$toolName|${normalize(argumentsJson)}"
            val keys = listOf(
                "path", "file_path", "pattern", "query", "keyword", "url",
                "offset", "limit", "start_line", "end_line", "command", "name",
            )
            val picked = keys.mapNotNull { key ->
                if (!args.has(key) || args.isNull(key)) null
                else "$key=${normalize(args.opt(key).toString())}"
            }
            val body = if (picked.isNotEmpty()) picked.joinToString("&") else canonicalJson(args)
            return "$toolName|$body"
        }

        private fun normalize(raw: String): String =
            raw.trim().lowercase().replace(Regex("\\s+"), " ")

        private fun canonicalJson(value: Any?): String = when (value) {
            is JSONObject -> value.keys().asSequence().sorted().joinToString(",", "{", "}") { key ->
                "$key:${canonicalJson(value.opt(key))}"
            }
            is JSONArray -> (0 until value.length()).joinToString(",", "[", "]") {
                canonicalJson(value.opt(it))
            }
            is String -> normalize(value)
            else -> value?.toString().orEmpty()
        }

        /** 阶段小结兜底：模型没来得及自己写时，用已执行轨迹拼三段式交主模型。 */
        fun stageSummary(reason: String, partialOutput: String, progressDigest: String): String =
            buildString {
                appendLine("【阶段小结】$reason，已强制收尾（未整活重跑）。")
                appendLine("【查到】")
                appendLine(partialOutput.trim().ifBlank { "（子代理未产出文本结论）" })
                if (progressDigest.isNotBlank()) {
                    appendLine("已执行轨迹：")
                    appendLine(progressDigest.trim())
                }
                appendLine("【未查完】原任务在软上限内未确认完成的部分，需主模型决定是否 resume 续查或直接接手。")
                append("【卡点】$reason")
            }
    }
}

/** connection closed 类断连判定（工具结果文本 / 异常链）。 */
internal object SubagentConnectionClosed {
    private val PATTERN = Regex(
        "connection\\s*(closed|reset|lost|refused|aborted)|broken pipe|unexpected end of stream|socket.*(closed|reset)",
        RegexOption.IGNORE_CASE,
    )

    fun isConnectionClosed(text: String?): Boolean =
        !text.isNullOrBlank() && PATTERN.containsMatchIn(text)

    fun isConnectionClosed(throwable: Throwable?): Boolean {
        var current: Throwable? = throwable
        var depth = 0
        while (current != null && depth < 8) {
            if (isConnectionClosed(current.message)) return true
            if (current.javaClass.simpleName in setOf("EOFException", "SocketException")) return true
            current = current.cause
            depth += 1
        }
        return false
    }
}
