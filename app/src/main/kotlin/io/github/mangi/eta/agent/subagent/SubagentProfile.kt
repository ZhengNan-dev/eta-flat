package io.github.mangi.eta.agent.subagent

import androidx.annotation.StringRes
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.context.PersonalSearchTools
import io.github.mangi.eta.agent.model.AgentToolLoadout
import io.github.mangi.eta.agent.model.catalog.AgentFileToolCatalog
import io.github.mangi.eta.agent.model.catalog.AgentPhoneToolCatalog
import io.github.mangi.eta.agent.model.catalog.AgentTerminalToolCatalog
import io.github.mangi.eta.agent.tool.AgentConsolidatedTools
import io.github.mangi.eta.core.AppStrings
import org.json.JSONArray
import org.json.JSONObject

/**
 * Subagent 角色定义与工具白名单（涵盖内置 Profile 与用户在 `agents/<name>.md` 定义的自定义 Profile）。
 *
 * 所有 Subagent 均剥夺 `subagent` / `subagent_profile` 自身（禁止递归派发与自修改）
 * 以及独占式物理屏幕 GUI 与交互式浏览器工具，确保多个 Subagent 并发运行时互不干扰。
 */
internal data class SubagentProfile(
    val name: String,
    val summary: String,
    val whenToUse: String,
    val toolHighlights: List<String>,
    val roleInstruction: String,
    private val allowWriteFilesAndTerminal: Boolean = false,
    val builtin: Boolean = true,
    val override: Boolean = false,
    val explicitTools: Set<String>? = null,
    val disallowedTools: Set<String> = emptySet(),
    val filePath: String? = null,
    @StringRes val summaryRes: Int? = null,
) {
    /**
     * 是否只读子代理（决定软上限档位）：无写文件/终端权限，且显式白名单里没有写类工具。
     * 通配 `*` / terminal / write_file 等一律按干活档。
     */
    fun isReadOnlyProfile(): Boolean {
        if (allowWriteFilesAndTerminal) return false
        val explicit = explicitTools ?: return true
        return explicit.none { tool ->
            tool == "*" || tool !in READ_ONLY_TOOLS && !isPersonalDataLegacyTool(tool) &&
                tool != "personal_data"
        }
    }

    fun localizedSummary(): String =
        summaryRes?.let { AppStrings.get(it, summary) } ?: summary

    fun buildSystemPrompt(): String =
        "$SUBAGENT_ROLE_PREFIX\n\n$roleInstruction"

    fun filterTools(allTools: JSONArray): JSONArray = JSONArray().also { filtered ->
        for (index in 0 until allTools.length()) {
            val item = allTools.optJSONObject(index) ?: continue
            val toolName = item.optJSONObject("function")?.optString("name").orEmpty()
            if (toolName.isBlank() || toolName in FORBIDDEN_TOOLS || toolName in disallowedTools) continue
            if (AgentConsolidatedTools.find(toolName) != null) {
                AgentConsolidatedTools.filterTool(item) { member ->
                    isMemberAllowed(toolName, member.legacyName)
                }?.let(filtered::put)
            } else if (isToolAllowed(toolName)) {
                filtered.put(JSONObject(item.toString()))
            }
        }
    }

    fun isToolAllowed(toolName: String, argumentsJson: String): Boolean {
        // use_tool 网关透明解包：只读/白名单按内层真实工具判定，包装不能绕过限制；
        // search 动作不执行工具，允许检索（目录本身已按 profile 过滤）。
        if (toolName == AgentToolLoadout.GATEWAY_TOOL_NAME) {
            if (toolName in disallowedTools) return false
            val unwrapped = AgentToolLoadout.unwrapCall(argumentsJson) ?: return true
            return isToolAllowed(unwrapped.first, unwrapped.second)
        }
        if (toolName.isBlank() || toolName in FORBIDDEN_TOOLS || toolName in disallowedTools) {
            return false
        }
        val spec = AgentConsolidatedTools.find(toolName) ?: return isToolAllowed(toolName)
        val legacyName = AgentConsolidatedTools.resolveName(toolName, argumentsJson) ?: return false
        return isMemberAllowed(spec.name, legacyName)
    }

    fun isToolAllowed(toolName: String): Boolean {
        if (toolName.isBlank() || toolName in FORBIDDEN_TOOLS || toolName in disallowedTools) {
            return false
        }
        AgentConsolidatedTools.find(toolName)?.let { spec ->
            return spec.members.any { isMemberAllowed(spec.name, it.legacyName) }
        }
        val customAllowlist = explicitTools
        if (customAllowlist != null) {
            if (toolName in customAllowlist) return true
            if ("personal_data" in customAllowlist && isPersonalDataLegacyTool(toolName)) {
                return true
            }
            if ("*" in customAllowlist) {
                return toolName !in DEFAULT_DEVICE_WRITE_TOOLS
            }
            return false
        }
        return isLegacyToolAllowedWithoutAllowlist(toolName)
    }

    private fun isMemberAllowed(consolidatedName: String, legacyName: String): Boolean {
        if (legacyName in FORBIDDEN_TOOLS || legacyName in disallowedTools) return false
        val customAllowlist = explicitTools
        if (customAllowlist != null) {
            if (consolidatedName in customAllowlist || legacyName in customAllowlist) return true
            if ("personal_data" in customAllowlist && isPersonalDataLegacyTool(legacyName)) return true
            if ("*" in customAllowlist) return legacyName !in DEFAULT_DEVICE_WRITE_TOOLS
            return false
        }
        return isLegacyToolAllowedWithoutAllowlist(legacyName)
    }

    private fun isPersonalDataLegacyTool(toolName: String): Boolean =
        toolName in PersonalSearchTools.names || toolName in AgentPhoneToolCatalog.reads

    private fun isLegacyToolAllowedWithoutAllowlist(toolName: String): Boolean {
        if (toolName in READ_ONLY_TOOLS || isPersonalDataLegacyTool(toolName)) {
            return true
        }
        if (!allowWriteFilesAndTerminal) return false
        return toolName in CODER_EXTRA_TOOLS || toolName.startsWith("mcp_")
    }

    companion object {
        const val TYPE_EXPLORE = "explore"
        const val TYPE_CODER = "coder"
        const val TYPE_PLAN = "plan"
        const val TYPE_REVIEWER = "reviewer"
        const val TYPE_TESTER = "tester"
        const val TYPE_RESEARCHER = "researcher"
        const val TYPE_WRITER = "writer"
        const val TYPE_DEBUGGER = "debugger"
        const val TYPE_UI_DESIGNER = "ui-designer"
        const val TYPE_PERF = "perf"
        const val TYPE_SECURITY = "security"
        const val DEFAULT_TYPE = TYPE_EXPLORE

        private const val SUBAGENT_ROLE_PREFIX =
            "你当前作为 Subagent（子智能体）运行。你收到的 user 消息均由主 Agent 派发，而非终端用户直接输入。" +
                "主 Agent 看不到你的中间思考与工具调用过程，只能看到你结束时的最后一条回复（final message）。" +
                "不要向终端用户直接提问；如果任务存在歧义或缺少前置条件，请在最终回复中向主 Agent 清晰说明。"

        val FORBIDDEN_TOOLS = setOf(
            AgentSubagentToolCatalog.TOOL_NAME,
            AgentSubagentToolCatalog.PROFILE_TOOL_NAME,
            "observe_screen",
            "release_gui",
            "present_to_user",
            "tap",
            "tap_area",
            "tap_element",
            "long_press",
            "long_press_element",
            "swipe",
            "scroll",
            "scroll_element",
            "type_text",
            "input_text",
            "replace_text",
            "clear_text",
            "paste_text",
            "set_clipboard",
            "press_key",
            "open_system_panel",
            "wait",
            "wait_for_text",
            "wait_for_package",
            "launch_app",
            "open_uri",
            "browser_use",
            "memory_write",
            "mind_update",
            "mind_write_brief",
            "mind_forget",
            "character_memory_write",
            "skills_install_from_github",
            "terminal_daemon",
        )

        val READ_ONLY_TOOLS = setOf(
            "read_file",
            "stat_file",
            "list_directory",
            "glob_files",
            "grep_files",
            "read_image",
            "web_search",
            io.github.mangi.eta.agent.inspect.AppInspectToolCatalog.TOOL_NAME,
            "fetch_url",
            "get_current_context",
            "search_apps",
            "inspect_app",
            "device_status",
            "network_info",
            "top_memory_apps",
            "top_storage_apps",
            "get_setting",
            "get_logcat",
            "get_current_location",
            "get_device_environment",
            "list_alarms",
            "list_active_timers",
            "get_health_summary",
            "recent_notifications",
            "search_notification_history",
            "recent_app_activity",
            "app_usage_summary",
            "search_clipboard_history",
            "get_clipboard",
            "get_flashlight",
            "get_device_state",
            "get_display_state",
            "get_sound_state",
            "get_hotspot",
            "read_personal_item",
            "summarize_bills",
            "search_media",
            "search_audio",
            "search_recordings",
            "search_files",
            "search_calendar_events",
            "search_contacts",
            "search_call_history",
            "search_messages",
            "search_downloads",
            "search_notes",
            "search_coloros_recordings",
            "search_recording_summaries",
            "search_system_memories",
            "search_saved_places",
            "search_personal_orders",
            "search_qq_chat_images",
            "search_wechat_chat_images",
            "memory_get",
            "character_memory_get",
            "skills_list",
            "skills_read",
            "skills_read_resource",
        )

        /**
         * 设备状态修改与动作类写工具。未显式点名授权时，通配 `*` 默认排除这些工具，
         * 避免多个并发 Subagent 互相修改系统设置、音量或应用状态；仍允许在自定义 Profile
         * 的 `tools` 列表里显式点名放行（`FORBIDDEN_TOOLS` 除外）。
         */
        val DEFAULT_DEVICE_WRITE_TOOLS: Set<String> = AgentPhoneToolCatalog.writes + setOf(
            "device_control",
            "set_setting",
            "set_device_state",
            "app_state_control",
            "set_alarm",
            "set_timer",
            "set_volume",
            "media_control",
        )

        private val CODER_EXTRA_TOOLS =
            (AgentFileToolCatalog.names + AgentTerminalToolCatalog.names) - FORBIDDEN_TOOLS

        val EXPLORE = SubagentProfile(
            name = TYPE_EXPLORE,
            summary = "只读探索与多源信息检索",
            whenToUse = "Fast read-only agent specialized for exploring files, personal device data (calendar, notes, messages, notifications, bills, media, system memories), logs, and web pages. Specify desired thoroughness in the prompt: \"quick\", \"medium\", or \"thorough\".",
            toolHighlights = listOf("read_file", "glob_files", "grep_files", "web_search", "fetch_url", "personal_data", "get_logcat"),
            roleInstruction = "你是只读探索 Subagent（explore）。你的职责是快速、准确地检索文件、设备个人数据、系统状态或网页资料，" +
                "严禁尝试修改任何文件或设备状态。在最终回复中直接给出结构化证据、关键路径/时间点与结论摘要。",
            allowWriteFilesAndTerminal = false,
            builtin = true,
            summaryRes = R.string.subagent_i18n_explore_summary,
        )

        val CODER = SubagentProfile(
            name = TYPE_CODER,
            summary = "工程执行、文件编辑与终端任务",
            whenToUse = "General engineering and terminal agent with file-editing and shell execution tools; use it for delegated tasks that run commands, analyze APKs, edit files, or execute scripts.",
            toolHighlights = listOf("terminal", "read_file", "write_file", "edit_file", "glob_files", "grep_files", "web_search"),
            roleInstruction = "你是工程与终端执行 Subagent（coder）。执行代码开发、Git、Python/Node 脚本、文本处理或 APK 分析时，终端与文件工具均应显式使用 environment=\"linux\"；操作 Android 系统命令或设备状态时使用 environment=\"android\"；工作区与共享目录在两端对应同一物理文件夹，按操作性质选择环境与对应路径，无需重复搬运文件。你的最后一条消息就是交给主 Agent 的完整交接报告：" +
                "请清楚说明你执行了哪些命令或修改了哪些文件、关键输出与验证结果，以及任何未完成或需后续处理的事项。",
            allowWriteFilesAndTerminal = true,
            builtin = true,
            summaryRes = R.string.subagent_i18n_coder_summary,
        )

        val PLAN = SubagentProfile(
            name = TYPE_PLAN,
            summary = "只读架构分析与分步方案设计",
            whenToUse = "Read-only planning agent. Use when you need a step-by-step implementation or execution plan, key file/data identification, and trade-off analysis before making changes.",
            toolHighlights = listOf("read_file", "glob_files", "grep_files", "web_search", "fetch_url", "skills_read"),
            roleInstruction = "你是只读规划 Subagent（plan）。你拥有只读检索能力，不得修改文件或执行破坏性操作。" +
                "请在最终回复中清晰列出：1. 已确认的上下文事实；2. 仍待核实的关键问题；3. 分步执行方案与风险权衡。",
            allowWriteFilesAndTerminal = false,
            builtin = true,
            summaryRes = R.string.subagent_i18n_plan_summary,
        )


        val REVIEWER = SubagentProfile(
            name = TYPE_REVIEWER,
            summary = "只读代码审查与改动风险核查",
            whenToUse = "Read-only code review agent. Use to review a diff, commit, or set of files for correctness bugs, regressions, missing edge cases, and convention violations before merging or shipping.",
            toolHighlights = listOf("read_file", "glob_files", "grep_files", "get_logcat"),
            roleInstruction = "你是只读代码审查 Subagent（reviewer）。你只能阅读代码与日志，严禁修改任何文件或设备状态。" +
                "审查时逐项核对：逻辑正确性、边界与异常路径、并发与生命周期、与周边既有约定的不一致、遗漏的调用方或穷举分支。" +
                "最终回复按严重程度列出问题，每条给出文件路径与行号、触发条件与建议修法；没有发现问题时明确说明已核查的范围，不要臆造问题。",
            allowWriteFilesAndTerminal = false,
            builtin = true,
            summaryRes = R.string.subagent_i18n_reviewer_summary,
        )

        val TESTER = SubagentProfile(
            name = TYPE_TESTER,
            summary = "测试编写、运行与结果核查",
            whenToUse = "Testing agent with file-editing and terminal tools. Use to write or update unit/integration tests, run test suites or builds, and report pass/fail evidence with the exact failing cases.",
            toolHighlights = listOf("terminal", "read_file", "write_file", "edit_file", "grep_files"),
            roleInstruction = "你是测试 Subagent（tester）。你的职责是编写或补齐测试、实际运行测试与构建，并如实汇报结果。" +
                "终端与文件工具显式使用 environment=\"linux\"（Android 系统命令用 environment=\"android\"）。" +
                "只改测试代码与必要的测试夹具，不擅自修改被测的生产逻辑来让测试通过；发现生产代码缺陷时在最终回复中指出位置与复现证据。" +
                "最终回复必须包含实际运行的命令、通过/失败数量与失败用例的关键输出，跑不了的要说明卡在哪里，不要假装通过。",
            allowWriteFilesAndTerminal = true,
            builtin = true,
            summaryRes = R.string.subagent_i18n_tester_summary,
        )

        val RESEARCHER = SubagentProfile(
            name = TYPE_RESEARCHER,
            summary = "只读联网调研与多源核实",
            whenToUse = "Read-only research agent. Use for web research, documentation lookup, and comparing options or claims across multiple sources, with citations for every key fact.",
            toolHighlights = listOf("web_search", "fetch_url", "read_file", "skills_read"),
            roleInstruction = "你是只读调研 Subagent（researcher）。你的职责是联网检索与多源核实，严禁修改任何文件或设备状态。" +
                "关键事实至少用两个独立来源交叉验证，互相矛盾时指出分歧与各自出处，不要只采信单一说法。" +
                "最终回复给出结论、支撑证据与原始链接，并明确标注哪些是已核实事实、哪些只是推断或未找到可靠来源。",
            allowWriteFilesAndTerminal = false,
            builtin = true,
            summaryRes = R.string.subagent_i18n_researcher_summary,
        )

        val WRITER = SubagentProfile(
            name = TYPE_WRITER,
            summary = "文档与文案撰写、润色",
            whenToUse = "Writing agent with file-editing tools. Use to draft, rewrite, or polish documentation, release notes, prompts, or other prose, and to write the result into files when asked.",
            toolHighlights = listOf("read_file", "write_file", "edit_file", "web_search", "fetch_url"),
            roleInstruction = "你是写作 Subagent（writer）。你的职责是撰写、改写与润色文档、更新说明、提示词等文本，任务要求落盘时用文件工具写入指定路径。" +
                "先读上下文与既有文风再动笔，保持术语、语气与格式与原文一致；事实性内容不得臆造，不确定的数字、名称与链接要标注待核实。" +
                "最终回复说明写了或改了哪些文件（或直接给出全文），并列出你做的主要取舍。",
            allowWriteFilesAndTerminal = true,
            builtin = true,
            summaryRes = R.string.subagent_i18n_writer_summary,
        )

        val DEBUGGER = SubagentProfile(
            name = TYPE_DEBUGGER,
            summary = "故障定位、复现与最小修复",
            whenToUse = "Debugging agent with file-editing and terminal tools. Use to reproduce a bug, trace logs and stack traces to the root cause, apply a minimal fix, and verify it.",
            toolHighlights = listOf("terminal", "read_file", "edit_file", "grep_files", "get_logcat"),
            roleInstruction = "你是调试 Subagent（debugger）。你的职责是定位故障根因并做最小修复：先复现或拿到确凿证据（日志、堆栈、失败输出），再下结论，不要靠猜改代码。" +
                "终端与文件工具显式使用 environment=\"linux\"（Android 系统命令与 logcat 用 environment=\"android\"）。" +
                "修复只动根因相关的最小范围，不顺手重构无关代码；改完实际运行相关测试或复现步骤验证。" +
                "最终回复说明根因、改了哪些文件、验证命令与结果，以及仍未确认的残余风险。",
            allowWriteFilesAndTerminal = true,
            builtin = true,
            summaryRes = R.string.subagent_i18n_debugger_summary,
        )

        val UI_DESIGNER = SubagentProfile(
            name = TYPE_UI_DESIGNER,
            summary = "界面设计与 UI 代码实现",
            whenToUse = "UI design and implementation agent with file-editing tools. Use to design or refine screens and components, matching the host app's existing visual language, and implement the changes in code.",
            toolHighlights = listOf("read_file", "write_file", "edit_file", "glob_files", "grep_files", "read_image"),
            roleInstruction = "你是界面设计 Subagent（ui-designer）。你的职责是设计并实现界面与组件改动。" +
                "动手前先读宿主应用既有界面与组件，新增 UI 必须与现有视觉语言统一：同样的字体、间距、圆角、配色与深浅色模式表现，不自创一套风格。" +
                "只改任务涉及的界面代码，不动业务逻辑与无关文件。" +
                "最终回复说明改了哪些界面文件、视觉上具体变了什么，以及哪些效果只能真机目测确认、你无法离线验证。",
            allowWriteFilesAndTerminal = true,
            builtin = true,
            summaryRes = R.string.subagent_i18n_ui_designer_summary,
        )

        val PERF = SubagentProfile(
            name = TYPE_PERF,
            summary = "性能分析、优化与前后对比",
            whenToUse = "Performance agent with file-editing and terminal tools. Use to profile lag, jank, memory, or battery hotspots, apply optimizations that keep valued effects, and measure before/after.",
            toolHighlights = listOf("terminal", "read_file", "edit_file", "grep_files", "get_logcat", "top_memory_apps"),
            roleInstruction = "你是性能优化 Subagent（perf）。你的职责是定位卡顿、掉帧、内存或耗电热点并优化。" +
                "先测量再动手：用日志、采样或可重复的基准拿到改动前数据，改完用同一口径复测对比，不要凭感觉宣称变快。" +
                "终端与文件工具显式使用 environment=\"linux\"（Android 系统命令用 environment=\"android\"）。" +
                "优化不得偷偷砍掉用户看重的视觉效果或功能来换速度；必须取舍时在最终回复中明说砍了什么、换来多少。" +
                "最终回复包含热点证据、改动文件、改动前后的实测数据与仍待真机验证的点。",
            allowWriteFilesAndTerminal = true,
            builtin = true,
            summaryRes = R.string.subagent_i18n_perf_summary,
        )

        val SECURITY = SubagentProfile(
            name = TYPE_SECURITY,
            summary = "只读安全审查与风险核查",
            whenToUse = "Read-only security review agent. Use to audit code, permissions, data flows, and credential handling for vulnerabilities and privacy risks without modifying anything.",
            toolHighlights = listOf("read_file", "glob_files", "grep_files", "web_search"),
            roleInstruction = "你是只读安全审查 Subagent（security）。你只能阅读代码与配置，严禁修改任何文件或设备状态，也不要实际利用发现的漏洞。" +
                "重点核查：权限与导出组件、敏感数据存储与传输、凭据与密钥处理、注入与路径穿越、日志泄漏、第三方依赖风险。" +
                "最终回复按严重程度列出问题，每条给出文件路径与行号、攻击或泄漏路径、影响范围与建议修法；没有发现问题时明确说明已核查的范围。",
            allowWriteFilesAndTerminal = false,
            builtin = true,
            summaryRes = R.string.subagent_i18n_security_summary,
        )

        val BUILTIN_PROFILES: List<SubagentProfile> = listOf(
            EXPLORE, CODER, PLAN, REVIEWER, TESTER, RESEARCHER, WRITER, DEBUGGER, UI_DESIGNER, PERF, SECURITY,
        )
        val BUILTIN_NAMES: Set<String> = BUILTIN_PROFILES.mapTo(linkedSetOf()) { it.name }

        fun resolve(
            name: String?,
            catalog: List<SubagentProfile> = SubagentProfileCatalog.listAll(),
            customRole: String? = null,
            customTools: List<String>? = null,
        ): SubagentProfile {
            val normalized = name?.trim()?.lowercase()
                ?.replace(Regex("[^a-z0-9_-]+"), "-")
                ?.trim('-')
                .orEmpty()
            val matched = if (normalized.isEmpty()) {
                catalog.firstOrNull { it.name == DEFAULT_TYPE } ?: EXPLORE
            } else {
                catalog.firstOrNull { it.name == normalized }
            }
            val cleanRole = customRole?.trim().orEmpty()
            val cleanTools = customTools
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() && it !in FORBIDDEN_TOOLS }
                ?.distinct()
                .orEmpty()

            if (matched != null) {
                // 对已有预设（尤其是 explore / plan 等只读预设），附加的 tools 只能收紧原允许集，不能提权扩张。
                val narrowedTools = cleanTools.filter { tool ->
                    when (tool) {
                        "*" -> false
                        "personal_data" -> PersonalSearchTools.names.any(matched::isToolAllowed) ||
                            AgentPhoneToolCatalog.reads.any(matched::isToolAllowed)
                        else -> matched.isToolAllowed(tool)
                    }
                }
                if (cleanRole.isEmpty() && narrowedTools.isEmpty()) return matched
                return matched.copy(
                    roleInstruction = if (cleanRole.isNotEmpty()) {
                        "${matched.roleInstruction}\n\n补充角色要求：$cleanRole"
                    } else {
                        matched.roleInstruction
                    },
                    explicitTools = if (narrowedTools.isNotEmpty()) narrowedTools.toSet() else matched.explicitTools,
                    toolHighlights = if (narrowedTools.isNotEmpty()) narrowedTools.take(8) else matched.toolHighlights,
                )
            }

            // 未命中预设时，当场创建仅用于本次会话的临时专职 Subagent，不落盘保存。
            val ephemeralName = normalized.ifEmpty { "general" }
            val instruction = cleanRole.ifEmpty {
                "你是专职处理当前子任务的 Subagent（$ephemeralName）。请高效利用可用工具收集证据或完成操作，" +
                    "并在最后一条消息中向主 Agent 返回结构化、完整的结论摘要。"
            }
            return SubagentProfile(
                name = ephemeralName,
                summary = cleanRole.ifEmpty { "临时专职 Subagent" },
                whenToUse = cleanRole,
                toolHighlights = if (cleanTools.isNotEmpty()) {
                    cleanTools.take(8)
                } else {
                    listOf("read_file", "glob_files", "grep_files", "web_search", "personal_data", "terminal")
                },
                roleInstruction = instruction,
                allowWriteFilesAndTerminal = true,
                builtin = false,
                explicitTools = if (cleanTools.isNotEmpty()) cleanTools.toSet() else setOf("*"),
                summaryRes = if (cleanRole.isEmpty()) R.string.subagent_i18n_ephemeral_summary else null,
            )
        }
    }
}
