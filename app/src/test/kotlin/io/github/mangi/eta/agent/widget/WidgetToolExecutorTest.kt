package io.github.mangi.eta.agent.widget

import io.github.mangi.eta.agent.model.AgentMessage
import io.github.mangi.eta.agent.model.provider.AgentModelClient
import io.github.mangi.eta.agent.model.provider.AgentProviderClient
import io.github.mangi.eta.agent.model.provider.AssistantBlockKind
import io.github.mangi.eta.agent.model.provider.AssistantStopReason
import io.github.mangi.eta.agent.model.provider.ProviderEvent
import io.github.mangi.eta.agent.model.provider.ProviderRequest
import io.github.mangi.eta.agent.model.provider.ProviderRequestPurpose
import io.github.mangi.eta.agent.model.provider.ProviderResponse
import io.github.mangi.eta.agent.model.provider.openai.OpenAiChatCompletionsProvider
import io.github.mangi.eta.agent.runtime.AgentRunCancelledException
import io.github.mangi.eta.agent.runtime.AgentRunController
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetToolExecutorTest {
    private val requests = mutableListOf<ProviderRequest>()

    private fun config() = AgentModelClient.ModelConfig(
        baseUrl = "https://fixture.invalid/v1",
        apiKey = "fixture",
        model = "card-model",
        modelDisplayName = "Card Model",
        systemPrompt = "主系统提示绝不能进入卡片请求",
    )

    private fun textReply(
        content: String,
        stop: AssistantStopReason = AssistantStopReason.END_TURN,
        rawStop: String = "stop",
    ) = ProviderResponse(
        AgentMessage.assistant(content = content, stopReason = stop, rawStopReason = rawStop),
    )

    private fun executor(
        parent: AgentRunController = AgentRunController(),
        timeoutMs: Long = WidgetToolExecutor.TIMEOUT_MS,
        configProvider: suspend () -> AgentModelClient.ModelConfig? = { config() },
        reply: (ProviderRequest, AgentRunController, (ProviderEvent) -> Unit) -> ProviderResponse,
    ) = WidgetToolExecutor(
        runController = parent,
        loadConfig = configProvider,
        providerFor = {
            object : AgentProviderClient {
                override val id = "fixture"
                override val capabilities = OpenAiChatCompletionsProvider.capabilities
                override fun complete(
                    request: ProviderRequest,
                    runController: AgentRunController,
                    onEvent: (ProviderEvent) -> Unit,
                ): ProviderResponse {
                    requests += request
                    return reply(request, runController, onEvent)
                }
            }
        },
        timeoutMs = timeoutMs,
    )

    @Test
    fun callsDedicatedModelWithoutToolsHistoryOrMainPromptAndKeepsHtmlOutOfContent() {
        val html = "<div class=\"card\"><span id=\"v\">42</span></div>"
        val raw = "```html\n<!-- title: 实时函数 -->\n$html\n```"
        val result = executor { _, _, _ -> textReply(raw) }
            .execute(AgentModelClient.ToolCall("c1", AgentWidgetToolCatalog.TOOL_NAME, """{"brief":"画一个可拖动参数的正弦函数"}"""))

        val request = requests.single()
        assertEquals(ProviderRequestPurpose.WIDGET_GENERATION, request.purpose)
        assertTrue(request.tools.isEmpty())
        assertTrue(request.effectiveTools.isEmpty())
        assertEquals(2, request.messages.size)
        val system = request.messages[0] as AgentMessage.System
        val user = request.messages[1] as AgentMessage.User
        assertEquals(WidgetToolExecutor.SYSTEM_PROMPT, system.content)
        assertFalse(system.content.contains("主系统提示"))
        val userText = user.plainText()
        assertTrue(userText.contains("<widget_brief>"))
        assertTrue(userText.contains("画一个可拖动参数的正弦函数"))
        assertTrue(userText.contains("</widget_brief>"))
        assertEquals("", request.config.systemPrompt)

        val body = JSONObject(result.content)
        assertTrue(body.getBoolean("ok"))
        assertEquals("实时函数", body.getString("title"))
        assertEquals("Card Model", body.getString("model"))
        assertEquals(html.length, body.getInt("chars"))
        assertTrue(body.has("display_note"))
        assertFalse(result.content.contains(html))
        assertFalse(result.content.contains("<span"))
        assertEquals(html, WidgetActivityPayload.decode(result.command)!!.html)
        assertEquals("实时函数", WidgetActivityPayload.decode(result.command)!!.title)
    }

    @Test
    fun explicitTitleOverridesExtractedAndBodyWrapperIsUnwrapped() {
        val raw = "<!DOCTYPE html><html><head><style>.x{}</style></head><body><!-- title: 被忽略 --><section>内容</section></body></html>"
        val result = executor { _, _, _ -> textReply(raw) }
            .execute(
                AgentModelClient.ToolCall(
                    "c2",
                    AgentWidgetToolCatalog.TOOL_NAME,
                    """{"brief":"展示内容","title":"显式标题"}""",
                ),
            )
        val payload = WidgetActivityPayload.decode(result.command)!!
        assertEquals("显式标题", payload.title)
        assertEquals("<section>内容</section>", payload.html)
    }

    @Test
    fun rejectsEmptyNullOversizeToolCallsAndNonEndTurn() {
        val args = """{"brief":"生成一个计算器"}"""
        val call = AgentModelClient.ToolCall("c3", AgentWidgetToolCatalog.TOOL_NAME, args)

        val nullResult = executor { _, _, _ -> textReply("null") }.execute(call)
        assertFalse(JSONObject(nullResult.content).getBoolean("ok"))
        assertEquals("WIDGET_EMPTY_OUTPUT", JSONObject(nullResult.content).getString("code"))

        val overLimit = executor { _, _, _ -> textReply("x".repeat(WidgetActivityPayload.MAX_WIDGET_HTML_CHARS + 1)) }.execute(call)
        assertFalse(JSONObject(overLimit.content).getBoolean("ok"))
        assertEquals("WIDGET_INVALID_OUTPUT", JSONObject(overLimit.content).getString("code"))
        assertFalse(overLimit.content.contains("x".repeat(100)))

        val toolCall = executor { _, _, onEvent ->
            onEvent(ProviderEvent.BlockStart(AssistantBlockKind.TOOL_CALL, 0, "tool-1", "terminal"))
            textReply("<div>不应采信</div>")
        }.execute(call)
        assertFalse(JSONObject(toolCall.content).getBoolean("ok"))
        assertEquals("WIDGET_TOOL_CALL_REJECTED", JSONObject(toolCall.content).getString("code"))

        val truncated = executor { _, _, _ ->
            textReply("<div>半截</div>", stop = AssistantStopReason.OUTPUT_LIMIT, rawStop = "length")
        }.execute(call)
        assertFalse(JSONObject(truncated.content).getBoolean("ok"))
        assertEquals("WIDGET_INVALID_RESPONSE", JSONObject(truncated.content).getString("code"))
    }

    @Test
    fun missingBriefOrUnavailableModelReturnsStructuredFailureWithoutRequest() {
        val noBrief = executor { _, _, _ -> error("should not call") }
            .execute(AgentModelClient.ToolCall("c4", AgentWidgetToolCatalog.TOOL_NAME, """{"title":"空"}"""))
        assertFalse(JSONObject(noBrief.content).getBoolean("ok"))
        assertEquals("EMPTY_BRIEF", JSONObject(noBrief.content).getString("code"))
        assertTrue(requests.isEmpty())

        val unavailable = executor(configProvider = { null }) { _, _, _ -> error("should not call") }
            .execute(AgentModelClient.ToolCall("c5", AgentWidgetToolCatalog.TOOL_NAME, """{"brief":"画图"}"""))
        assertFalse(JSONObject(unavailable.content).getBoolean("ok"))
        assertEquals("WIDGET_MODEL_UNAVAILABLE", JSONObject(unavailable.content).getString("code"))
        assertTrue(requests.isEmpty())
    }

    @Test
    fun timeoutReturnsStructuredFailureAndCancelsChildRequest() {
        val cancelled = CountDownLatch(1)
        val result = executor(timeoutMs = 50L) { _, controller, _ ->
            val released = CountDownLatch(1)
            controller.register {
                cancelled.countDown()
                released.countDown()
            }
            released.await(10, TimeUnit.SECONDS)
            // 真实 provider 被子 controller 取消后抛 AgentRunCancelledException，
            // 不能让它抢在超时前面冒出去变成整轮 "Agent run cancelled"。
            controller.throwIfCancelled()
            textReply("<div>太晚</div>")
        }.execute(AgentModelClient.ToolCall("c6", AgentWidgetToolCatalog.TOOL_NAME, """{"brief":"慢请求"}"""))

        assertFalse(JSONObject(result.content).getBoolean("ok"))
        assertEquals("WIDGET_TIMEOUT", JSONObject(result.content).getString("code"))
        assertTrue(cancelled.await(1, TimeUnit.SECONDS))
    }

    @Test
    fun childCancellationWithoutParentCancelReturnsStructuredFailure() {
        val result = executor { _, _, _ -> throw AgentRunCancelledException() }
            .execute(AgentModelClient.ToolCall("c6b", AgentWidgetToolCatalog.TOOL_NAME, """{"brief":"画图"}"""))

        assertFalse(JSONObject(result.content).getBoolean("ok"))
        assertEquals("WIDGET_CANCELLED", JSONObject(result.content).getString("code"))
        assertFalse(result.content.contains("Agent run cancelled"))
    }

    @Test
    fun parentCancellationPropagatesAndCancelsChildController() {
        val parent = AgentRunController()
        val started = CountDownLatch(1)
        val childCancelled = CountDownLatch(1)
        var failure: Throwable? = null
        val worker = Thread {
            try {
                executor(parent = parent, timeoutMs = 10_000L) { _, controller, _ ->
                    val released = CountDownLatch(1)
                    controller.register {
                        childCancelled.countDown()
                        released.countDown()
                    }
                    started.countDown()
                    released.await(10, TimeUnit.SECONDS)
                    textReply("<div>晚到</div>")
                }.execute(AgentModelClient.ToolCall("c7", AgentWidgetToolCatalog.TOOL_NAME, """{"brief":"取消"}"""))
            } catch (throwable: Throwable) {
                failure = throwable
            }
        }
        worker.start()
        assertTrue(started.await(1, TimeUnit.SECONDS))
        parent.cancel()
        worker.join(5_000L)
        assertTrue(childCancelled.await(1, TimeUnit.SECONDS))
        assertTrue(failure is AgentRunCancelledException)
    }

    @Test
    fun normalizesFencesTitleBodyAndRejectsInvalidOutput() {
        val cleaned = WidgetToolExecutor.normalizeGeneratedWidget(
            "```html\n<!-- title: 标题 -->\n<html><body><div>内容</div></body></html>\n```",
        )
        assertNotNull(cleaned)
        assertEquals("标题", cleaned!!.title)
        assertEquals("<div>内容</div>", cleaned.html)

        assertEquals("<b>ok</b>", WidgetToolExecutor.normalizeGeneratedWidget("```\n<b>ok</b>\n```")!!.html)
        assertEquals(null, WidgetToolExecutor.normalizeGeneratedWidget("  null  "))
        assertEquals(null, WidgetToolExecutor.normalizeGeneratedWidget("```html\n\n```"))
    }
}
