package io.github.mangi.eta.agent.model

import io.github.mangi.eta.agent.device.AgentDeviceProfile
import io.github.mangi.eta.agent.device.RootAccessState
import io.github.mangi.eta.agent.device.RootAccessStatus
import io.github.mangi.eta.agent.memory.AgentMemoryContext
import io.github.mangi.eta.agent.model.provider.AgentModelClient
import io.github.mangi.eta.agent.skill.SkillContext
import io.github.mangi.eta.agent.skill.SkillIndexEntry
import io.github.mangi.eta.agent.terminal.TerminalEnvironment
import io.github.mangi.eta.agent.terminal.TerminalExecutionContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentPromptBuilderTest {
    @Test
    fun rootPromptOnlyDependsOnGrantSoTransientProbeStatesKeepThePrefixStable() {
        fun prompt(state: RootAccessState) = AgentPromptBuilder.buildSystemMessages(
            config = modelConfig("", terminalTools = true, browserTools = false),
            skillContext = SkillContext.EMPTY,
            memoryContext = AgentMemoryContext.DISABLED,
            rootAvailable = state.isGranted,
        ).systemContents().joinToString("\n")
        val ungranted = listOf(
            RootAccessState(isChecking = true),
            RootAccessState(RootAccessStatus.UNKNOWN),
            RootAccessState(RootAccessStatus.TIMED_OUT),
            RootAccessState(RootAccessStatus.DENIED),
            RootAccessState(RootAccessStatus.UNAVAILABLE),
        ).map(::prompt)
        assertEquals(1, ungranted.distinct().size)
        val granted = prompt(RootAccessState(RootAccessStatus.GRANTED, suPresent = true))
        assertEquals(granted, prompt(RootAccessState(RootAccessStatus.GRANTED, suPresent = true, isChecking = true)))
        assertTrue(granted.contains("Root is granted"))
        assertTrue(granted.contains("pass `identity=user` only when explicitly needed"))
        assertTrue(ungranted.first().contains("may still support Root"))
        assertTrue(ungranted.first().contains("terminal(action=\"check_root\")"))
    }

    @Test
    fun terminalPromptDescribesTheActualRunWorkspaceAndSeparateLifecycles() {
        val messages = AgentPromptBuilder.buildSystemMessages(
            config = modelConfig("", terminalTools = true, browserTools = false),
            skillContext = SkillContext.EMPTY,
            memoryContext = AgentMemoryContext.DISABLED,
            rootAvailable = false,
            executionContext = TerminalExecutionContext(TerminalEnvironment.DEBIAN, null, "/eta/custom workspace"),
        )
        val terminal = messages.systemContents().single { it.contains("<environment>") }
        assertTrue(terminal.contains("/eta/custom workspace"))
        assertTrue(terminal.contains("debian"))
        assertTrue(terminal.contains("identity=user"))
        assertTrue(terminal.contains("common_tools="))
        assertTrue(terminal.contains("profiles="))
        assertTrue(terminal.contains("terminal_job"))
        assertTrue(terminal.contains("terminal_daemon"))
        assertTrue(terminal.contains("environment=\"linux\""))
        assertTrue(terminal.contains("bind-mounted with `/storage/emulated/0`"))
        assertTrue(terminal.contains("never copy files back and forth"))
        assertTrue(terminal.contains("apktool cannot recompile"))
        assertFalse(terminal.contains("async=true"))
        assertFalse(terminal.contains("read_async_result"))
    }

    @Test
    fun currentModelIdentityAndDeviceProfileFollowConfigWithoutOverridingPersona() {
        val profile = AgentDeviceProfile(
            brand = "realme",
            manufacturer = "realme",
            model = "RMX5200",
            androidRelease = "17",
            sdkInt = 37,
            socModel = "SM8850",
        )
        for (providerPrompt in listOf("你是小满", "")) {
            val config = modelConfig(providerPrompt, terminalTools = false, browserTools = false)
                .copy(
                    providerName = "CustomProvider",
                    model = "provider/model-a",
                    modelDisplayName = "显示名称",
                )
            for (modelId in listOf(config.model, "provider/model-b")) {
                val messages = AgentPromptBuilder.buildSystemMessages(
                    config = config.copy(model = modelId),
                    skillContext = SkillContext.EMPTY,
                    memoryContext = AgentMemoryContext.DISABLED,
                    rootAvailable = true,
                    deviceProfile = profile,
                )

                val identity = messages.systemContents().single { it.contains("<device>") }
                assertFalse(messages.systemContents().any { it.contains("你是 Eta") })
                assertTrue(identity.contains("Mangi-11"))
                assertTrue(identity.contains("https://github.com/Mangi-11/Eta"))
                if (providerPrompt.isNotBlank()) {
                    assertTrue(identity.contains("Running inside Eta, an open-source Android agent harness"))
                    assertFalse(identity.contains("Eta is an open-source Android agent harness and personal assistant"))
                } else {
                    assertTrue(identity.contains("Eta is an open-source Android agent harness and personal assistant"))
                }
                assertTrue(identity.contains("Configured model: \"$modelId\""))
                assertTrue(identity.contains("realme RMX5200 | Android 17 (API 37) | SoC SM8850 | Root granted"))
                assertFalse(identity.contains(config.providerName))
                assertFalse(identity.contains(config.modelDisplayName))
                if (modelId != config.model) assertFalse(identity.contains(config.model))
                if (providerPrompt.isNotBlank()) {
                    assertEquals(providerPrompt, messages.first().content)
                }
            }
        }
    }

    @Test
    fun messagesKeepSystemHistoryAndCurrentImageInputInStableOrder() {
        val image = AgentModelClient.ModelImage(
            reference = "data:image/png;base64,AA==",
            mimeType = "image/png",
            bytes = 1,
        )
        val messages = AgentPromptBuilder.buildInitialMessages(
            config = modelConfig(
                systemPrompt = "自定义系统约束",
                terminalTools = true,
                browserTools = false,
            ),
            prompt = "当前问题",
            images = listOf(image),
            history = listOf(
                AgentModelClient.ConversationMessage(role = "user", content = "旧问题"),
                AgentModelClient.ConversationMessage(role = "assistant", content = "旧回答"),
            ),
            skillContext = SkillContext.EMPTY,
            rootAvailable = true,
        )

        assertEquals(
            listOf("system", "system", "system", "system", "user", "assistant", "user"),
            messages.roles(),
        )
        assertEquals("自定义系统约束", (messages[0] as AgentMessage.System).content)
        val core = (messages[1] as AgentMessage.System).content
        assertTrue(core.contains("<guidelines>"))
        assertTrue(core.contains("<device>"))
        assertTrue(core.contains("<rich_client>"))
        assertTrue(core.contains("structured tools → AppFunctions"))
        assertTrue(core.contains("1–2 step clear operations call tools directly"))
        assertTrue(core.contains("one short plain sentence"))
        assertTrue(core.contains("do not blindly scan unrelated directories (e.g. Download)"))
        assertTrue(core.contains("in parallel in the same round"))
        assertTrue(core.contains("when explicitly asked"))
        assertTrue(core.contains("ok=true alone does not mean the goal is met"))
        assertTrue(core.contains("pre-authorized"))
        assertTrue(core.contains("vague references"))
        assertTrue(core.contains("notification_history"))
        assertTrue(core.contains("memory_get"))
        assertTrue(core.contains("feelings"))
        assertTrue(core.contains("planning"))
        assertTrue(core.contains("stopping after one or two empty results"))
        assertTrue(core.contains("Ignore irrelevant findings"))
        assertTrue(core.contains("include_screenshot=true"))
        assertTrue(core.contains("keeping include_ui_tree=true"))
        assertTrue(core.contains("never mixing new screenshots with stale nodes"))
        assertTrue(core.contains("routinely calling observe_screen/wait"))
        assertTrue(core.contains("do not replay via coordinates or shell"))
        assertTrue(core.contains("no flattery"))
        assertTrue(core.contains("GitHub Flavored Markdown"))
        assertTrue(core.contains("whole-sentence bold"))
        assertTrue(core.contains("blank lines around tables"))

        val terminal = (messages[2] as AgentMessage.System).content
        assertTrue(terminal.contains("Use file tools"))
        assertTrue(terminal.contains("read_image"))
        assertTrue(terminal.contains("app private files and databases"))
        assertTrue((messages[3] as AgentMessage.System).content.contains("<subagent>"))
        assertFalse(messages.systemContents().any { it.contains("<web_and_browser>") })
        assertEquals("旧问题", (messages[4] as AgentMessage.User).plainText())
        assertEquals("旧回答", (messages[5] as AgentMessage.Assistant).textContent)

        val currentParts = (messages[6] as AgentMessage.User).parts
        assertEquals("当前问题", (currentParts[0] as AgentUserContentPart.Text).text)
        assertEquals(image.reference, (currentParts[1] as AgentUserContentPart.Image).reference)
    }

    @Test
    fun visibleToolNamesFilterOutUnavailableSectionsToAvoidGhostInstructions() {
        val messages = AgentPromptBuilder.buildSystemMessages(
            config = modelConfig("", terminalTools = true, browserTools = true, subagentTools = true),
            skillContext = SkillContext.EMPTY,
            memoryContext = AgentMemoryContext.DISABLED,
            rootAvailable = false,
            visibleToolNames = setOf("get_current_context", "web_search", "fetch_url"),
        )
        val joined = messages.systemContents().joinToString("\n")
        assertFalse("无 GUI 工具时不应注入 GUI 指引", joined.contains("GUI: observe"))
        assertFalse("无个人/设备读取工具时不应注入个人上下文指引", joined.contains("notification_history is a key window"))
        assertFalse("无终端/文件工具时不应注入 <terminal_and_files>", joined.contains("<terminal_and_files>"))
        assertFalse("无 subagent 工具时不应注入 <subagent>", joined.contains("<subagent>"))
        assertTrue("有网页工具时应保留 <web_and_browser>", joined.contains("<web_and_browser>"))
        assertFalse("无 browser_use 工具时不应提及 browser_use", joined.contains("browser_use"))
    }

    @Test
    fun browserAndSkillMessagesAreConditionalAndStructurallyComplete() {
        val skill = SkillIndexEntry(
            id = "screen-audit",
            name = "屏幕审计",
            description = "  检查屏幕\n并输出   结论  ",
            rootPath = "/skills/screen-audit",
            skillFilePath = "/skills/screen-audit/SKILL.md",
            hasScripts = true,
            hasReferences = false,
            hasAssets = true,
            hasEvals = false,
        )
        val messages = AgentPromptBuilder.buildInitialMessages(
            config = modelConfig(
                systemPrompt = "",
                terminalTools = false,
                browserTools = true,
            ),
            prompt = "读取网页",
            images = emptyList(),
            history = emptyList(),
            skillContext = SkillContext(installedSkills = listOf(skill)),
        )

        assertEquals(listOf("system", "system", "system", "system", "user"), messages.roles())
        val systemContents = messages.systemContents()
        assertTrue(systemContents.any { it.contains("<web_and_browser>") && it.contains("browser_use") })
        assertFalse(systemContents.any { it.contains("<terminal_and_files>") })
        assertTrue((messages[2] as AgentMessage.System).content.contains("<subagent>"))
        val skillMessage = systemContents.single { it.contains("<available_skills>") }
        assertEquals(skillMessage, (messages[3] as AgentMessage.System).content)
        assertTrue(skillMessage.contains("id=screen-audit"))
        assertTrue(skillMessage.contains("path=/skills/screen-audit/SKILL.md"))
        assertTrue(skillMessage.contains("capabilities=scripts, assets"))
        assertTrue(skillMessage.contains("description=检查屏幕 并输出 结论"))
        assertTrue(skillMessage.contains("call `skills_read` first"))
        assertEquals("读取网页", (messages[4] as AgentMessage.User).plainText())
    }

    @Test
    fun subagentGuidanceFollowsTheSwitchWithoutChangingOtherSystemMessages() {
        val config = modelConfig("自定义系统约束", terminalTools = true, browserTools = true)
        fun contents(enabled: Boolean) = AgentPromptBuilder.buildSystemMessages(
            config = config.copy(subagentTools = enabled),
            skillContext = SkillContext.EMPTY,
            memoryContext = AgentMemoryContext.DISABLED,
            rootAvailable = false,
        ).systemContents()

        val disabled = contents(false)
        val enabled = contents(true)
        assertFalse(disabled.any { it.contains("<subagent>") })
        assertEquals(1, enabled.count { it.contains("<subagent>") })
        val guidanceMessage = enabled.single { it.contains("<subagent>") }
        assertTrue(guidanceMessage.contains("subagent_type"))
        assertTrue(guidanceMessage.contains("subagent_profile"))
        assertTrue(guidanceMessage.contains("synthesize their summaries yourself"))
        assertEquals(disabled, enabled.filterNot { it.contains("<subagent>") })
    }

    @Test
    fun etaFlatRichUiCustomToolsAndAppInspectGuidanceRemainIntact() {
        val full = AgentPromptBuilder.buildSystemMessages(
            config = modelConfig("", terminalTools = true, browserTools = true)
                .copy(appInspectTools = true),
            skillContext = SkillContext.EMPTY,
            memoryContext = AgentMemoryContext.DISABLED,
            rootAvailable = true,
        ).systemContents().joinToString("\n")

        for (token in listOf(
            "eta-gallery",
            "eta-chart",
            "eta-task",
            "eta-ui",
            "eta-doc",
            "mermaid",
            "eta-video",
            "image_search",
            "update_task_list",
            "ask_user_question",
            "plugin_list",
            "plugin_validate",
            "plugin_stage_install",
            "app_inspect",
        )) {
            assertTrue("Missing prompt guidance for $token", full.contains(token))
        }

        val withoutRoot = AgentPromptBuilder.buildSystemMessages(
            config = modelConfig("", terminalTools = true, browserTools = true)
                .copy(appInspectTools = true),
            skillContext = SkillContext.EMPTY,
            memoryContext = AgentMemoryContext.DISABLED,
            rootAvailable = false,
        ).systemContents().joinToString("\n")
        assertFalse(withoutRoot.contains("app_inspect"))
    }

    @Test
    fun localImageReferenceCannotLeakIntoProviderRequest() {
        val image = AgentModelClient.ModelImage(
            reference = "content://example.test/image/1",
            mimeType = "image/png",
            bytes = 128,
        )

        assertThrows(IllegalArgumentException::class.java) {
            AgentPromptBuilder.buildInitialMessages(
                config = modelConfig("", terminalTools = false, browserTools = false),
                prompt = "分析图片",
                images = listOf(image),
                history = emptyList(),
                skillContext = SkillContext.EMPTY,
            )
        }
    }

    @Test
    fun enabledMemoryIsInjectedAsBackgroundWithRevisionAndPriorityBoundary() {
        val messages = AgentPromptBuilder.buildInitialMessages(
            config = modelConfig("", terminalTools = false, browserTools = false),
            prompt = "现在改用英文回答",
            images = emptyList(),
            history = emptyList(),
            skillContext = SkillContext.EMPTY,
            memoryContext = AgentMemoryContext(
                enabled = true,
                revision = "b".repeat(64),
                byteSize = 128,
                coreContent = "# 核心记忆\n用户以前偏好中文",
                coreTruncated = false,
                headingIndex = "# 核心记忆\n# 项目",
                coreBudgetChars = 8_000,
            ),
        )

        val memory = messages.systemContents().single { it.contains("<memory_core>") }
        assertTrue(memory.contains("user-maintained background material"))
        assertTrue(memory.contains("current message and higher-priority instructions always take precedence"))
        assertTrue(memory.contains("revision=${"b".repeat(64)}"))
        assertTrue(memory.contains("用户以前偏好中文"))
        assertEquals("现在改用英文回答", (messages.last() as AgentMessage.User).plainText())
    }

    @Test
    fun deviceProfileFormatsUniversalBuildInfoAndDeduplicatesBrandPrefix() {
        val deduped = AgentDeviceProfile(
            brand = "Pixel",
            manufacturer = "Google",
            model = "Pixel 11 Pro",
            androidRelease = "17",
            sdkInt = 37,
        )
        assertEquals("Pixel 11 Pro | Android 17 (API 37)", deduped.formatSummary())
    }

    @Test
    fun pureChatAndFocusDevProfilesStripIrrelevantPromptSections() {
        val skill = SkillIndexEntry(
            id = "demo-skill",
            name = "演示技能",
            description = "测试技能",
            rootPath = "/skills/demo",
            skillFilePath = "/skills/demo/SKILL.md",
            hasScripts = false,
            hasReferences = false,
            hasAssets = false,
            hasEvals = false,
        )
        val memory = AgentMemoryContext(
            enabled = true,
            revision = "a".repeat(64),
            byteSize = 32,
            coreContent = "用户偏好简洁中文",
            coreTruncated = false,
            headingIndex = "# 偏好",
            coreBudgetChars = 4_000,
        )
        val pureChat = AgentPromptBuilder.buildSystemMessages(
            config = modelConfig("", terminalTools = true, browserTools = true, subagentTools = true)
                .copy(hostedWebSearchEnabled = true),
            skillContext = SkillContext(listOf(skill)),
            memoryContext = memory,
            rootAvailable = true,
            visibleToolNames = emptySet(),
        ).systemContents().joinToString("\n")
        assertFalse(pureChat.contains("GUI: observe"))
        assertFalse(pureChat.contains("<phone_context>"))
        assertFalse(pureChat.contains("<terminal_and_files>"))
        assertFalse(pureChat.contains("<web_and_browser>"))
        assertFalse(pureChat.contains("<subagent>"))
        assertFalse(pureChat.contains("<available_skills>"))
        assertTrue(pureChat.contains("Pure-chat mode"))

        val focusDev = AgentPromptBuilder.buildSystemMessages(
            config = modelConfig("", terminalTools = true, browserTools = true, subagentTools = true),
            skillContext = SkillContext(listOf(skill)),
            memoryContext = memory,
            rootAvailable = true,
            visibleToolNames = AgentToolProfile.FOCUS_DEV_ALLOWED_TOOLS,
        ).systemContents().joinToString("\n")
        assertTrue(focusDev.contains("<terminal_and_files>"))
        assertTrue(focusDev.contains("<subagent>"))
        assertTrue(focusDev.contains("<available_skills>"))
        assertFalse(focusDev.contains("GUI: observe"))
        assertFalse(focusDev.contains("browser_use"))
        assertFalse(focusDev.contains("<phone_context>"))
        assertFalse(focusDev.contains("<web_and_browser>"))
    }

    @Test
    fun widgetToolInstructionReplacesInlineWidgetOnlyWhenVisible() {
        val config = modelConfig("", terminalTools = false, browserTools = false)
        fun core(visible: Set<String>?): String = AgentPromptBuilder.buildSystemMessages(
            config = config,
            skillContext = SkillContext.EMPTY,
            memoryContext = AgentMemoryContext.DISABLED,
            rootAvailable = true,
            visibleToolNames = visible,
        ).systemContents().joinToString("\n")

        val withWidget = core(setOf("generate_widget"))
        assertTrue(withWidget.contains("call `generate_widget`"))
        assertTrue(withWidget.contains("<widget_brief>") || withWidget.contains("brief"))
        assertTrue(withWidget.contains("do not also output an `eta-widget`"))
        assertFalse(withWidget.contains("Open UI: `eta-widget`"))

        val withoutWidget = core(setOf("observe_screen"))
        assertTrue(withoutWidget.contains("Open UI: `eta-widget`"))
        assertFalse(withoutWidget.contains("call `generate_widget`"))

        val unknownTools = core(null)
        assertTrue(unknownTools.contains("Open UI: `eta-widget`"))
    }

    @Test
    fun deferredToolsStayReachableForGuidanceAndGoalFollowsReachableSet() {
        val skill = SkillIndexEntry(
            id = "demo-skill",
            name = "演示技能",
            description = "测试技能",
            rootPath = "/skills/demo",
            skillFilePath = "/skills/demo/SKILL.md",
            hasScripts = false,
            hasReferences = false,
            hasAssets = false,
            hasEvals = false,
        )
        val summary = "Additional tools available via `use_tool` (`action=\"search\"` for schemas, `action=\"call\"` to invoke):\n- browser: browser_use"
        val withGoal = AgentPromptBuilder.buildSystemMessages(
            config = modelConfig("", terminalTools = true, browserTools = true),
            skillContext = SkillContext(listOf(skill)),
            memoryContext = AgentMemoryContext.DISABLED,
            rootAvailable = true,
            visibleToolNames = setOf("use_tool", "read_file", "terminal"),
            allReachableToolNames = setOf(
                "use_tool", "read_file", "terminal", "browser_use", "skills_read", "create_goal",
            ),
            deferredSummary = summary,
        ).systemContents().joinToString("\n")
        assertTrue(withGoal.contains("<extended_tools>"))
        assertTrue(withGoal.contains("browser: browser_use"))
        // browser_use 仅延迟可达时仍保留网页/GUI 相关跨工具指引，不产生幽灵直达指令。
        assertTrue(withGoal.contains("browser_use"))
        assertTrue(withGoal.contains("extended `skills_read`"))
        assertTrue(withGoal.contains("<goal_mode>"))

        val withoutGoal = AgentPromptBuilder.buildSystemMessages(
            config = modelConfig("", terminalTools = true, browserTools = true),
            skillContext = SkillContext.EMPTY,
            memoryContext = AgentMemoryContext.DISABLED,
            rootAvailable = true,
            visibleToolNames = setOf("use_tool", "read_file"),
            allReachableToolNames = setOf("use_tool", "read_file"),
            deferredSummary = summary,
        ).systemContents().joinToString("\n")
        assertFalse(withoutGoal.contains("<goal_mode>"))
        assertFalse(withoutGoal.contains("<available_skills>"))
    }

    private fun modelConfig(
        systemPrompt: String,
        terminalTools: Boolean,
        browserTools: Boolean,
        subagentTools: Boolean = true,
    ): AgentModelClient.ModelConfig =
        AgentModelClient.ModelConfig(
            baseUrl = "https://example.invalid/v1",
            apiKey = "test-key",
            model = "test-model",
            systemPrompt = systemPrompt,
            terminalTools = terminalTools,
            browserTools = browserTools,
            subagentTools = subagentTools,
        )

    private fun List<AgentMessage>.roles(): List<String> = map { message ->
        when (message) {
            is AgentMessage.System -> "system"
            is AgentMessage.User -> "user"
            is AgentMessage.Assistant -> "assistant"
            is AgentMessage.ToolResult -> "tool"
        }
    }

    private fun List<AgentMessage>.systemContents(): List<String> =
        filterIsInstance<AgentMessage.System>().map { it.content }
}
