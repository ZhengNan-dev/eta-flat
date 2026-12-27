package io.github.mangi.eta.agent.model.provider

import io.github.mangi.eta.agent.model.AgentAssistantBlock
import io.github.mangi.eta.agent.model.AgentMessage
import io.github.mangi.eta.agent.runtime.AgentRunController
import io.github.mangi.eta.agent.runtime.AgentUltraGuidance
import io.github.mangi.eta.data.model.ModelReasoningCapabilities
import io.github.mangi.eta.data.model.ProviderSourceTypes
import io.github.mangi.eta.data.model.ProviderTypes
import io.github.mangi.eta.data.model.ReasoningEffort
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class NativeUltraEffortTest {
    @Before
    fun resetBefore() = NativeUltraEffort.resetForTest()

    @After
    fun resetAfter() = NativeUltraEffort.resetForTest()

    @Test
    fun onlyUltraRunsOnModelsThatDeclareNativeUltraAreWrapped() {
        val base = provider { _, _ -> ok() }
        assertSame(base, NativeUltraEffort.wrap(base, config(ultraMode = false)))
        assertSame(base, NativeUltraEffort.wrap(base, config(ultraMode = true, nativeUltra = false)))
        assertTrue(NativeUltraEffort.wrap(base, config(ultraMode = true)) is NativeUltraFallbackClient)
    }

    @Test
    fun dialectAndSourceGateDecidesWhetherUltraIsActuallyWritten() {
        // 百炼同为 OPENAI_EFFORT 方言也不写 ultra：active 为 false，运行时照常注入指引，也不包降级。
        val bailian = config(ultraMode = true).copy(providerSourceType = ProviderSourceTypes.BAILIAN)
        assertTrue(NativeUltraEffort.declared(bailian))
        assertFalse(NativeUltraEffort.active(bailian))
        val base = provider { _, _ -> ok() }
        assertSame(base, NativeUltraEffort.wrap(base, bailian))

        // OpenRouter / Mistral / 自定义网关允许写。
        for (source in listOf(
            ProviderSourceTypes.OPENAI,
            ProviderSourceTypes.CUSTOM,
            ProviderSourceTypes.OPENROUTER,
            ProviderSourceTypes.MISTRAL,
        )) {
            assertTrue(source, NativeUltraEffort.active(config(ultraMode = true).copy(providerSourceType = source)))
        }

        // Anthropic/Gemini 协议不写 ultra；强度 Off 写的是 none，也不算 active。
        assertFalse(
            NativeUltraEffort.active(
                config(ultraMode = true).copy(providerType = ProviderTypes.ANTHROPIC),
            ),
        )
        assertFalse(
            NativeUltraEffort.active(
                config(ultraMode = true).copy(reasoningEffort = ReasoningEffort.OFF),
            ),
        )
    }

    @Test
    fun rejectedUltraFallsBackToPeakEffortWithGuidanceAndIsRemembered() {
        val sent = mutableListOf<ProviderRequest>()
        var failNext = true
        val client = NativeUltraEffort.wrap(
            provider { request, _ ->
                sent += request
                if (failNext) {
                    failNext = false
                    throw AgentModelFailure("HTTP_400", false, "unsupported reasoning effort")
                }
                ok()
            },
            config(ultraMode = true),
        )

        client.complete(request(), AgentRunController())

        assertEquals(2, sent.size)
        assertTrue(sent[0].config.ultraMode)
        assertFalse(sent[0].hasGuidance())
        assertFalse(sent[1].config.ultraMode)
        assertEquals(ReasoningEffort.MAX, sent[1].config.effectiveReasoningEffort)
        assertTrue(sent[1].hasGuidance())
        // 系统消息仍排在对话前面：指引插在原有系统消息之后、用户消息之前。
        assertTrue(sent[1].messages[0] is AgentMessage.System)
        assertEquals(AgentUltraGuidance.TEXT, (sent[1].messages[1] as AgentMessage.System).content)
        assertTrue(sent[1].messages[2] is AgentMessage.User)

        // 记住拒收：后续请求直接按最高档 + 指引发送，不再先失败一次，active 也随之变 false。
        assertFalse(NativeUltraEffort.active(config(ultraMode = true)))
        sent.clear()
        client.complete(request(), AgentRunController())
        assertEquals(1, sent.size)
        assertFalse(sent[0].config.ultraMode)
        assertTrue(sent[0].hasGuidance())
    }

    @Test
    fun failuresUnrelatedToTheEffortAreNotRetriedOrRemembered() {
        var calls = 0
        val client = NativeUltraEffort.wrap(
            provider { _, _ ->
                calls += 1
                throw AgentModelFailure("HTTP_500", true, "server error")
            },
            config(ultraMode = true),
        )

        assertThrows(AgentModelFailure::class.java) { client.complete(request(), AgentRunController()) }
        assertEquals(1, calls)
        assertTrue(NativeUltraEffort.active(config(ultraMode = true)))
    }

    @Test
    fun failedFallbackIsReportedAndDoesNotMarkUltraRejected() {
        var calls = 0
        val client = NativeUltraEffort.wrap(
            provider { _, _ ->
                calls += 1
                throw AgentModelFailure("HTTP_422", false, "bad request $calls")
            },
            config(ultraMode = true),
        )

        val failure = assertThrows(AgentModelFailure::class.java) {
            client.complete(request(), AgentRunController())
        }
        assertEquals(2, calls)
        assertEquals("bad request 2", failure.message)
        assertTrue(NativeUltraEffort.active(config(ultraMode = true)))
    }

    @Test
    fun rejectionAfterOutputStartedIsNotResent() {
        for (event in listOf(
            ProviderEvent.BlockStart(AssistantBlockKind.TEXT, 0),
            ProviderEvent.BlockDelta(AssistantBlockKind.TEXT, 0, "partial"),
            ProviderEvent.HostedToolStarted("tool-1", "web_search"),
        )) {
            NativeUltraEffort.resetForTest()
            var calls = 0
            val client = NativeUltraEffort.wrap(
                provider { _, onEvent ->
                    calls += 1
                    onEvent(event)
                    throw AgentModelFailure("HTTP_400", false, "late failure")
                },
                config(ultraMode = true),
            )

            assertThrows(AgentModelFailure::class.java) {
                client.complete(request(), AgentRunController())
            }
            assertEquals(1, calls)
            assertTrue(NativeUltraEffort.active(config(ultraMode = true)))
        }
    }

    @Test
    fun guidanceIsNotDuplicatedAndNonChatRequestsStayUnguided() {
        val guided = NativeUltraEffort.withGuidance(messages())
        assertSame(guided, NativeUltraEffort.withGuidance(guided))
        val withoutSystem = listOf<AgentMessage>(AgentMessage.userText("hi"))
        assertTrue(NativeUltraEffort.withGuidance(withoutSystem).first() is AgentMessage.System)

        val compaction = NativeUltraEffort.emulated(request(purpose = ProviderRequestPurpose.COMPACTION))
        assertFalse(compaction.config.ultraMode)
        assertFalse(compaction.hasGuidance())

        val noSubagents = NativeUltraEffort.emulated(
            request().copy(config = config(ultraMode = true).copy(subagentTools = false)),
        )
        assertFalse(noSubagents.hasGuidance())
    }

    private fun ProviderRequest.hasGuidance(): Boolean = messages.any {
        it is AgentMessage.System && AgentUltraGuidance.TEXT in it.content
    }

    private fun ok() = ProviderResponse(
        AgentMessage.Assistant(blocks = listOf(AgentAssistantBlock.Text("done"))),
    )

    private fun messages(): List<AgentMessage> = listOf(
        AgentMessage.System("system prompt"),
        AgentMessage.userText("hello"),
    )

    private fun request(purpose: ProviderRequestPurpose = ProviderRequestPurpose.CHAT) =
        ProviderRequest(config(ultraMode = true), messages(), purpose = purpose)

    private fun config(ultraMode: Boolean, nativeUltra: Boolean = true) = AgentModelClient.ModelConfig(
        providerId = "openai-test",
        providerSourceType = ProviderSourceTypes.OPENAI,
        baseUrl = "https://example.invalid/v1",
        apiKey = "test-key",
        model = "gpt-6-sol",
        systemPrompt = "",
        thinkingEnabled = true,
        reasoningEffort = ReasoningEffort.MAX,
        reasoningCapabilities = ModelReasoningCapabilities(
            supportedEfforts = listOf(
                ReasoningEffort.LOW,
                ReasoningEffort.MEDIUM,
                ReasoningEffort.HIGH,
                ReasoningEffort.MAX,
            ),
            mandatory = true,
            nativeUltra = nativeUltra,
        ),
        subagentTools = true,
        ultraMode = ultraMode,
    )

    private fun provider(
        action: (ProviderRequest, (ProviderEvent) -> Unit) -> ProviderResponse,
    ): AgentProviderClient = object : AgentProviderClient {
        override val id = "test"
        override val capabilities = ProviderCapabilities(EndpointKind.CHAT_COMPLETIONS)
        override fun complete(
            request: ProviderRequest,
            runController: AgentRunController,
            onEvent: (ProviderEvent) -> Unit,
        ) = action(request, onEvent)
    }
}
