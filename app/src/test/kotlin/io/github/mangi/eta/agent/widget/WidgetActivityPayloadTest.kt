package io.github.mangi.eta.agent.widget

import io.github.mangi.eta.agent.model.provider.AgentModelClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetActivityPayloadTest {
    @Test
    fun encodesAndDecodesFullWidgetPayloadWithoutLoss() {
        val html = "<div class=\"card\"><button onclick=\"eta.sendPrompt('换一组')\">换一组</button></div>"
        val payload = WidgetActivityPayload(
            title = "实时函数",
            brief = "画一个可拖动参数的正弦函数",
            html = html,
            model = "card-model",
        )
        val encoded = payload.encode()
        assertTrue(WidgetActivityPayload.isWireSafe(encoded))
        val decoded = WidgetActivityPayload.decode(encoded)
        assertEquals(payload, decoded)
        assertEquals(html.length, decoded!!.chars)
        assertEquals(encoded, WidgetActivityPayload.sanitizeForWire(encoded))
    }

    @Test
    fun initialArgumentPayloadIsBoundedAndDecodable() {
        val initial = WidgetActivityPayload.initialFromArguments(
            """{"brief":"${"需".repeat(2000)}","title":"${"标".repeat(120)}"}""",
        )
        assertNotNull(initial)
        assertEquals(WidgetActivityPayload.MAX_TITLE_CHARS, initial!!.title!!.length)
        assertEquals(600, initial.brief.length)
        assertEquals("", initial.html)
        assertNotNull(WidgetActivityPayload.decode(initial.encode()))
        assertNull(WidgetActivityPayload.initialFromArguments("not-json"))
    }

    @Test
    fun failurePayloadDecodesAndRejectsCorruptOrOversizePayloads() {
        val failure = WidgetActivityPayload.failurePayload(
            title = "卡片",
            brief = "需求",
            errorMessage = "超时",
            model = "m",
        )
        assertEquals("超时", WidgetActivityPayload.decode(failure.encode())?.errorMessage)

        assertNull(WidgetActivityPayload.decode(""))
        assertNull(WidgetActivityPayload.decode("{\"version\":1"))
        assertNull(WidgetActivityPayload.decode("[]"))
        assertNull(WidgetActivityPayload.decode("""{"version":99,"html":"<div>旧版</div>"}"""))
        assertNull(WidgetActivityPayload.decode("""{"version":1,"html":""}"""))
        val tooLongHtml = "<div>" + "x".repeat(WidgetActivityPayload.MAX_WIDGET_HTML_CHARS) + "</div>"
        assertNull(WidgetActivityPayload.decode(WidgetActivityPayload(html = tooLongHtml).encode()))
        val overChars = """{"version":1,"html":"<div>ok</div>","padding":"${"x".repeat(WidgetActivityPayload.MAX_ENCODED_CHARS)}"}"""
        assertNull(WidgetActivityPayload.decode(overChars))
        assertNull(WidgetActivityPayload.sanitizeForWire(overChars))
        assertNull(WidgetActivityPayload.sanitizeForWire("""{"version":1,"html":"<div>ok</div>"""))
        assertFalse(WidgetActivityPayload.isWireSafe("中".repeat(90_000)))
        assertTrue(WidgetActivityPayload.isWireSafe("中".repeat(90_000).take(10)))
    }

    @Test
    fun transcriptDetectionMatchesSuccessfulGenerateWidgetCallOnly() {
        val callJson = """[{"id":"call-w","type":"function","function":{"name":"generate_widget","arguments":"{}"}}]"""
        val success = listOf(
            AgentModelClient.ConversationMessage(role = "assistant", toolCallsJson = callJson),
            AgentModelClient.ConversationMessage(role = "tool", toolCallId = "call-w", content = """{"ok":true,"title":"卡"}"""),
        )
        assertTrue(WidgetActivityPayload.transcriptHasSuccessfulWidgetCall(success))

        val failed = listOf(
            AgentModelClient.ConversationMessage(role = "assistant", toolCallsJson = callJson),
            AgentModelClient.ConversationMessage(role = "tool", toolCallId = "call-w", content = """{"ok":false}"""),
        )
        assertFalse(WidgetActivityPayload.transcriptHasSuccessfulWidgetCall(failed))

        val otherTool = listOf(
            AgentModelClient.ConversationMessage(
                role = "assistant",
                toolCallsJson = """[{"id":"call-i","type":"function","function":{"name":"generate_image","arguments":"{}"}}]""",
            ),
            AgentModelClient.ConversationMessage(role = "tool", toolCallId = "call-i", content = """{"ok":true}"""),
        )
        assertFalse(WidgetActivityPayload.transcriptHasSuccessfulWidgetCall(otherTool))
    }
}
