package io.github.mangi.eta.agent.model

import io.github.mangi.eta.agent.media.AgentVideoFrameExtractor
import io.github.mangi.eta.agent.model.provider.AgentModelClient
import io.github.mangi.eta.agent.model.provider.gemini.VertexGenerateContentRequest
import io.github.mangi.eta.agent.model.provider.openai.OpenAiRequestMessages
import io.github.mangi.eta.agent.model.provider.openai.OpenAiResponsesProvider
import io.github.mangi.eta.data.model.OpenAiEndpointMode
import io.github.mangi.eta.data.model.GeminiEndpointMode
import io.github.mangi.eta.data.model.GeminiProviderSetting
import io.github.mangi.eta.data.model.ProviderTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentVideoMultimodalTest {
    private val videoUrl = "data:video/mp4;base64,AAAA"
    private val message = AgentMessage.user(
        text = "看这个视频",
        images = listOf(AgentModelClient.ModelImage(videoUrl, "video/mp4", 3)),
    )

    @Test
    fun chatCompletionsUsesVideoUrlDataUrl() {
        val wire = OpenAiRequestMessages.forChatCompletions(listOf(message))
        val part = wire.getJSONObject(0).getJSONArray("content").getJSONObject(1)
        assertEquals("video_url", part.getString("type"))
        assertEquals(videoUrl, part.getJSONObject("video_url").getString("url"))
    }

    @Test
    fun responsesUsesInputVideoDataUrl() {
        val request = OpenAiResponsesProvider.buildRequestJson(
            config = AgentModelClient.ModelConfig(
                providerSourceType = "custom",
                baseUrl = "https://example.com/v1",
                apiKey = "test-key",
                model = "test-model",
                systemPrompt = "",
                openAiEndpointMode = OpenAiEndpointMode.RESPONSES,
            ),
            messages = listOf(message),
            tools = emptyList(),
        )
        val part = request.getJSONArray("input").getJSONObject(0)
            .getJSONArray("content").getJSONObject(1)
        assertEquals("input_video", part.getString("type"))
        assertEquals(videoUrl, part.getString("video_url"))
    }

    @Test
    fun responsesAstraUsesVideoReferenceAndVideoReadTool() {
        val request = OpenAiResponsesProvider.buildRequestJson(
            config = AgentModelClient.ModelConfig(
                providerSourceType = "custom",
                baseUrl = "https://example.com/v1",
                apiKey = "test-key",
                model = "gpt-6.3-astra",
                systemPrompt = "",
                openAiEndpointMode = OpenAiEndpointMode.RESPONSES,
            ),
            messages = listOf(message),
            tools = emptyList(),
        )
        val part = request.getJSONArray("input").getJSONObject(0)
            .getJSONArray("content").getJSONObject(1)
        assertEquals("input_video_reference", part.getString("type"))
        assertEquals(videoUrl, part.getString("video_url"))
        val toolTypes = request.getJSONArray("tools").let { tools ->
            (0 until tools.length()).map { tools.getJSONObject(it).getString("type") }
        }
        assertEquals(listOf("video_read"), toolTypes)
    }

    @Test
    fun geminiUsesInlineVideoData() {
        val body = VertexGenerateContentRequest.build(
            config = AgentModelClient.ModelConfig(
                providerType = ProviderTypes.GEMINI,
                geminiEndpointMode = GeminiEndpointMode.VERTEX_AI,
                baseUrl = GeminiProviderSetting.DEFAULT_VERTEX_BASE_URL,
                apiKey = "test-key",
                model = "gemini-test",
                systemPrompt = "",
            ),
            messages = listOf(message),
        )
        val inline = body.getJSONArray("contents").getJSONObject(0)
            .getJSONArray("parts").getJSONObject(1).getJSONObject("inlineData")
        assertEquals("video/mp4", inline.getString("mimeType"))
        assertEquals("AAAA", inline.getString("data"))
    }

    @Test
    fun chatCompletionsUsesInputAudioData() {
        val audioMessage = AgentMessage.user(
            text = "听这个音频",
            images = listOf(AgentModelClient.ModelImage("data:audio/mpeg;base64,AAAA", "audio/mpeg", 3)),
        )
        val wire = OpenAiRequestMessages.forChatCompletions(listOf(audioMessage))
        val part = wire.getJSONObject(0).getJSONArray("content").getJSONObject(1)
        assertEquals("input_audio", part.getString("type"))
        assertEquals("AAAA", part.getJSONObject("input_audio").getString("data"))
        assertEquals("mp3", part.getJSONObject("input_audio").getString("format"))
    }

    @Test
    fun responsesUsesInputAudioDataUrl() {
        val audioMessage = AgentMessage.user(
            text = "听这个音频",
            images = listOf(AgentModelClient.ModelImage("data:audio/mpeg;base64,AAAA", "audio/mpeg", 3)),
        )
        val request = OpenAiResponsesProvider.buildRequestJson(
            config = AgentModelClient.ModelConfig(
                providerSourceType = "custom",
                baseUrl = "https://example.com/v1",
                apiKey = "test-key",
                model = "test-model",
                systemPrompt = "",
                openAiEndpointMode = OpenAiEndpointMode.RESPONSES,
            ),
            messages = listOf(audioMessage),
            tools = emptyList(),
        )
        val part = request.getJSONArray("input").getJSONObject(0)
            .getJSONArray("content").getJSONObject(1)
        assertEquals("input_audio", part.getString("type"))
        assertEquals("data:audio/mpeg;base64,AAAA", part.getString("audio_url"))
    }

    @Test
    fun durableHistoryOmitsAudioBase64() {
        val audioMessage = AgentMessage.user(
            text = "听这个音频",
            images = listOf(AgentModelClient.ModelImage("data:audio/mpeg;base64,AAAA", "audio/mpeg", 3)),
        )
        val durable = AgentConversationCodec.durableMessage(audioMessage)
        assertFalse(durable.contentJson.contains("base64"))
        assertTrue(durable.contentJson.contains(AgentConversationCodec.AUDIO_OMITTED_TEXT))
    }

    @Test
    fun durableHistoryOmitsVideoBase64() {
        val durable = AgentConversationCodec.durableMessage(message)
        assertFalse(durable.contentJson.contains("base64"))
        assertTrue(durable.contentJson.contains(AgentConversationCodec.VIDEO_OMITTED_TEXT))
    }

    @Test
    fun onlyGptModelsKeepNativeVideo() {
        assertTrue(AgentVideoFrameExtractor.isGptModel("gpt-6.3-astra"))
        assertTrue(AgentVideoFrameExtractor.isGptModel("gpt-6-sol"))
        assertTrue(AgentVideoFrameExtractor.isGptModel("custom-id", "GPT-6.3 Astra"))
        assertFalse(AgentVideoFrameExtractor.isGptModel("deepseek-v4.1-flash-1214"))
        assertFalse(AgentVideoFrameExtractor.isGptModel("gemini-3-pro"))
        assertFalse(AgentVideoFrameExtractor.isGptModel("qwen3-omni"))
        assertFalse(AgentVideoFrameExtractor.isGptModel("claude-sonnet"))
    }

    @Test
    fun framePlanScalesWithDuration() {
        assertEquals(listOf(0L), AgentVideoFrameExtractor.planFrameTimesMs(0L))
        assertEquals(4, AgentVideoFrameExtractor.planFrameTimesMs(4_000L).size)
        assertEquals(8, AgentVideoFrameExtractor.planFrameTimesMs(20_000L).size)
        val longPlan = AgentVideoFrameExtractor.planFrameTimesMs(120_000L)
        assertEquals(12, longPlan.size)
        assertEquals(0L, longPlan.first())
        assertTrue(longPlan.last() < 120_000L)
        assertEquals(longPlan.sorted(), longPlan)
    }

    @Test
    fun extractedFramesBecomeOrderedImagesWithNote() {
        val frames = (0 until 3).map { index ->
            AgentModelClient.ModelImage(
                reference = "data:image/jpeg;base64,AAAA",
                mimeType = "image/jpeg",
                bytes = 3,
                source = AgentVideoFrameExtractor.frameSource(index, 3, index * 2_000L),
            )
        }
        val frameMessage = AgentMessage.user(text = "看一下这个视频", images = frames)
        // 文本 + 抽帧说明 + 3 帧图片，不再有 Video part，兼容端点不会吃 video 参数的 400。
        assertEquals(5, frameMessage.parts.size)
        assertTrue(frameMessage.parts.none { it is AgentUserContentPart.Video })
        val note = (frameMessage.parts[1] as AgentUserContentPart.Text).text
        assertTrue(note.contains("自动抽帧"))
        assertTrue(note.contains("0.0s"))
        assertTrue(note.contains("4.0s"))
        val wire = OpenAiRequestMessages.forChatCompletions(listOf(frameMessage))
        val content = wire.getJSONObject(0).getJSONArray("content")
        val types = (0 until content.length()).map { content.getJSONObject(it).getString("type") }
        assertEquals(listOf("text", "text", "image_url", "image_url", "image_url"), types)
    }
}
