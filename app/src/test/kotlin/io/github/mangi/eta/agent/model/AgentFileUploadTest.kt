package io.github.mangi.eta.agent.model

import io.github.mangi.eta.agent.model.provider.AgentModelClient
import io.github.mangi.eta.agent.model.provider.openai.OpenAiRequestMessages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentFileUploadTest {
    private fun file(mime: String, name: String) = AgentModelClient.ModelImage(
        reference = "data:$mime;base64,QUJD",
        mimeType = mime,
        bytes = 3,
        source = "user_attach",
        filename = name,
    )

    @Test
    fun allFilesUploadAsNativeContentWithoutModelDiversion() {
        val message = AgentMessage.user(
            text = "看这些文件",
            images = listOf(
                file("video/mp4", "clip.mp4"),
                file("audio/mpeg", "voice.mp3"),
                file("application/pdf", "doc.pdf"),
            ),
        )
        val parts = message.parts.filterIsInstance<AgentUserContentPart.File>()
        assertEquals(3, parts.size)
        assertEquals("doc.pdf", parts[2].filename)

        // 非视觉模型也不省略文件：真实上传不分流。
        val wire = OpenAiRequestMessages.forChatCompletions(
            listOf(message),
            supportsImages = false,
        ).toString()
        assertTrue(wire.contains("video_url"))
        assertTrue(wire.contains("input_audio"))
        assertTrue(wire.contains("\"file\""))
        assertTrue(wire.contains("doc.pdf"))
        assertTrue(wire.contains("data:application/pdf;base64,QUJD"))
    }

    @Test
    fun durableHistoryOmitsFileBase64() {
        val durable = AgentModelClient.buildUserHistoryMessage(
            text = "看文件",
            images = listOf(file("application/pdf", "doc.pdf")),
        )
        assertFalse(durable.contentJson.contains("QUJD"))
        assertTrue(durable.contentJson.contains(AgentConversationCodec.FILE_OMITTED_TEXT))
    }
}
