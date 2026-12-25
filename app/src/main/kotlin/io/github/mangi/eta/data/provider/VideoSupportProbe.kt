package io.github.mangi.eta.data.provider

import io.github.mangi.eta.agent.model.provider.AgentHttpClient
import io.github.mangi.eta.agent.model.provider.ProviderUrls
import io.github.mangi.eta.data.model.AnthropicProviderSetting
import io.github.mangi.eta.data.model.ApiProtocol
import io.github.mangi.eta.data.model.ProviderSetting
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * 模型视频支持探针：发一个 0.5 秒极小视频问颜色，
 * 成功返回视为能直接看视频；400/422 等参数错误视为不支持，发送时改抽帧。
 * 网络/鉴权类失败返回 null（无法判定），不误标。
 */
internal object VideoSupportProbe {

    private val probeVideoBase64: String =
        "AAAAIGZ0eXBpc29tAAACAGlzb21pc28yYXZjMW1wNDEAAAN2bW9vdgAAAGxtdmhkAAAAAAAAAAAAAAAAAAAD6AAAAfQAAQAAAQAA" +
        "AAAAAAAAAAAAAAEAAAAAAAAAAAAAAAAAAAABAAAAAAAAAAAAAAAAAABAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAgAA" +
        "AqB0cmFrAAAAXHRraGQAAAADAAAAAAAAAAAAAAABAAAAAAAAAfQAAAAAAAAAAAAAAAAAAAAAAAEAAAAAAAAAAAAAAAAAAAABAAAA" +
        "AAAAAAAAAAAAAABAAAAAAEAAAABAAAAAAAAkZWR0cwAAABxlbHN0AAAAAAAAAAEAAAH0AAAIAAABAAAAAAIYbWRpYQAAACBtZGhk" +
        "AAAAAAAAAAAAAAAAAAAoAAAAFABVxAAAAAAALWhkbHIAAAAAAAAAAHZpZGUAAAAAAAAAAAAAAABWaWRlb0hhbmRsZXIAAAABw21p" +
        "bmYAAAAUdm1oZAAAAAEAAAAAAAAAAAAAACRkaW5mAAAAHGRyZWYAAAAAAAAAAQAAAAx1cmwgAAAAAQAAAYNzdGJsAAAAv3N0c2QA" +
        "AAAAAAAAAQAAAK9hdmMxAAAAAAAAAAEAAAAAAAAAAAAAAAAAAAAAAEAAQABIAAAASAAAAAAAAAABFUxhdmM2My4yNC4xMDAgbGli" +
        "eDI2NAAAAAAAAAAAAAAAGP//AAAANWF2Y0MBZAAK/+EAGGdkAAqs2UQmwEQAAAMABAAAAwBQPEiWWAEABmjr48siwP34+AAAAAAQ" +
        "cGFzcAAAAAEAAAABAAAAFGJ0cnQAAAAAAAAw8AAAAAAAAAAYc3R0cwAAAAAAAAABAAAABQAABAAAAAAUc3RzcwAAAAAAAAABAAAA" +
        "AQAAADhjdHRzAAAAAAAAAAUAAAABAAAIAAAAAAEAABQAAAAAAQAACAAAAAABAAAAAAAAAAEAAAQAAAAAHHN0c2MAAAAAAAAAAQAA" +
        "AAEAAAAFAAAAAQAAAChzdHN6AAAAAAAAAAAAAAAFAAAC3QAAAA4AAAAMAAAADAAAAAwAAAAUc3RjbwAAAAAAAAABAAADpgAAAGJ1" +
        "ZHRhAAAAWm1ldGEAAAAAAAAAIWhkbHIAAAAAAAAAAG1kaXJhcHBsAAAAAAAAAAAAAAAALWlsc3QAAAAlqXRvbwAAAB1kYXRhAAAA" +
        "AQAAAABMYXZmNjMuMTYuMTAwAAAACGZyZWUAAAMXbWRhdAAAAq4GBf//qtxF6b3m2Ui3lizYINkj7u94MjY0IC0gY29yZSAxNjQg" +
        "cjMxMDggMzFlMTlmOSAtIEguMjY0L01QRUctNCBBVkMgY29kZWMgLSBDb3B5bGVmdCAyMDAzLTIwMjMgLSBodHRwOi8vd3d3LnZp" +
        "ZGVvbGFuLm9yZy94MjY0Lmh0bWwgLSBvcHRpb25zOiBjYWJhYz0xIHJlZj0zIGRlYmxvY2s9MTowOjAgYW5hbHlzZT0weDM6MHgx" +
        "MTMgbWU9aGV4IHN1Ym1lPTcgcHN5PTEgcHN5X3JkPTEuMDA6MC4wMCBtaXhlZF9yZWY9MSBtZV9yYW5nZT0xNiBjaHJvbWFfbWU9" +
        "MSB0cmVsbGlzPTEgOHg4ZGN0PTEgY3FtPTAgZGVhZHpvbmU9MjEsMTEgZmFzdF9wc2tpcD0xIGNocm9tYV9xcF9vZmZzZXQ9LTIg" +
        "dGhyZWFkcz0yIGxvb2thaGVhZF90aHJlYWRzPTEgc2xpY2VkX3RocmVhZHM9MCBucj0wIGRlY2ltYXRlPTEgaW50ZXJsYWNlZD0w" +
        "IGJsdXJheV9jb21wYXQ9MCBjb25zdHJhaW5lZF9pbnRyYT0wIGJmcmFtZXM9MyBiX3B5cmFtaWQ9MiBiX2FkYXB0PTEgYl9iaWFz" +
        "PTAgZGlyZWN0PTEgd2VpZ2h0Yj0xIG9wZW5fZ29wPTAgd2VpZ2h0cD0yIGtleWludD0yNTAga2V5aW50X21pbj0xMCBzY2VuZWN1" +
        "dD00MCBpbnRyYV9yZWZyZXNoPTAgcmNfbG9va2FoZWFkPTQwIHJjPWNyZiBtYnRyZWU9MSBjcmY9MjMuMCBxY29tcD0wLjYwIHFw" +
        "bWluPTAgcXBtYXg9NjkgcXBzdGVwPTQgaXBfcmF0aW89MS40MCBhcT0xOjEuMDAAgAAAACdliIQAEP/+5sD5llUNV3/9aT0r+M0i" +
        "5SXikjqwoiXld3s2hvheG3kAAAAKQZokbEN//qePiAAAAAhBnkJ4h38FvQAAAAgBnmF0Q38HfAAAAAgBnmNqQ38HfQ==" 

    suspend fun probe(
        provider: ProviderSetting,
        protocol: ApiProtocol,
        baseUrl: String,
        modelId: String,
    ): Boolean? = withContext(Dispatchers.IO) {
        val dataUrl = "data:video/mp4;base64,$probeVideoBase64"
        val (url, body, headers) = when (protocol) {
            ApiProtocol.OPENAI_CHAT_COMPLETIONS -> Triple(
                ProviderUrls.openAiChatCompletionsUrl(baseUrl),
                JSONObject()
                    .put("model", modelId)
                    .put("max_tokens", 8)
                    .put(
                        "messages",
                        JSONArray().put(
                            JSONObject().put("role", "user").put(
                                "content",
                                JSONArray()
                                    .put(JSONObject().put("type", "text").put("text", "What color is this video? Reply one word."))
                                    .put(
                                        JSONObject().put("type", "video_url")
                                            .put("video_url", JSONObject().put("url", dataUrl)),
                                    ),
                            ),
                        ),
                    ),
                mapOf("Authorization" to "Bearer ${provider.apiKey}"),
            )
            ApiProtocol.OPENAI_RESPONSES -> Triple(
                ProviderUrls.openAiResponsesUrl(baseUrl),
                JSONObject()
                    .put("model", modelId)
                    .put("max_output_tokens", 16)
                    .put(
                        "input",
                        JSONArray().put(
                            JSONObject().put("role", "user").put(
                                "content",
                                JSONArray()
                                    .put(JSONObject().put("type", "input_text").put("text", "What color is this video? Reply one word."))
                                    .put(JSONObject().put("type", "input_video").put("video_url", dataUrl)),
                            ),
                        ),
                    ),
                mapOf("Authorization" to "Bearer ${provider.apiKey}"),
            )
            ApiProtocol.GEMINI_GENERATE_CONTENT -> Triple(
                ProviderUrls.geminiStreamGenerateContentUrl(baseUrl, modelId)
                    .replace(":streamGenerateContent?alt=sse", ":generateContent"),
                JSONObject().put(
                    "contents",
                    JSONArray().put(
                        JSONObject().put(
                            "parts",
                            JSONArray()
                                .put(JSONObject().put("text", "What color is this video? Reply one word."))
                                .put(
                                    JSONObject().put(
                                        "inlineData",
                                        JSONObject().put("mimeType", "video/mp4")
                                            .put("data", probeVideoBase64),
                                    ),
                                ),
                        ),
                    ),
                ),
                mapOf("x-goog-api-key" to provider.apiKey),
            )
            ApiProtocol.ANTHROPIC_MESSAGES -> Triple(
                ProviderUrls.anthropicMessagesUrl(baseUrl),
                JSONObject()
                    .put("model", modelId)
                    .put("max_tokens", 8)
                    .put(
                        "messages",
                        JSONArray().put(
                            JSONObject().put("role", "user").put(
                                "content",
                                JSONArray()
                                    .put(JSONObject().put("type", "text").put("text", "What color is this video? Reply one word."))
                                    .put(
                                        JSONObject().put("type", "document").put(
                                            "source",
                                            JSONObject().put("type", "base64")
                                                .put("media_type", "video/mp4")
                                                .put("data", probeVideoBase64),
                                        ),
                                    ),
                            ),
                        ),
                    ),
                mapOf(
                    "x-api-key" to provider.apiKey,
                    "anthropic-version" to ((provider as? AnthropicProviderSetting)?.anthropicVersion
                        ?: AnthropicProviderSetting.DEFAULT_ANTHROPIC_VERSION),
                ),
            )
            ApiProtocol.GEMINI_INTERACTIONS,
            ApiProtocol.GEMINI_VERTEX_AI,
            -> return@withContext null
        }
        runCatching {
            val request = Request.Builder()
                .url(url)
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .apply { headers.forEach { (k, v) -> if (v.isNotBlank()) header(k, v) } }
                .build()
            AgentHttpClient.client.newCall(request).execute().use { response ->
                when {
                    response.isSuccessful -> true
                    response.code == 400 || response.code == 404 || response.code == 415 ||
                        response.code == 422 -> false
                    else -> null
                }
            }
        }.getOrNull()
    }
}
