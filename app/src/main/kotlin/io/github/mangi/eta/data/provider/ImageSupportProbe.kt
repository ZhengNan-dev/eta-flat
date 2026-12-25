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
 * 模型图片支持探针：发一张 1x1 极小 PNG 问颜色，
 * 成功返回视为能看图片；400/422 等参数错误视为不支持，发送时不下发图片。
 * 网络/鉴权类失败返回 null（无法判定），不误标。
 */
internal object ImageSupportProbe {

    // 1x1 PNG
    private const val PROBE_IMAGE_BASE64 =
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg=="

    private const val PROMPT = "What color is this image? Reply one word."

    suspend fun probe(
        provider: ProviderSetting,
        protocol: ApiProtocol,
        baseUrl: String,
        modelId: String,
    ): Boolean? = withContext(Dispatchers.IO) {
        val dataUrl = "data:image/png;base64,$PROBE_IMAGE_BASE64"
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
                                    .put(JSONObject().put("type", "text").put("text", PROMPT))
                                    .put(
                                        JSONObject().put("type", "image_url")
                                            .put("image_url", JSONObject().put("url", dataUrl)),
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
                                    .put(JSONObject().put("type", "input_text").put("text", PROMPT))
                                    .put(JSONObject().put("type", "input_image").put("image_url", dataUrl)),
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
                                .put(JSONObject().put("text", PROMPT))
                                .put(
                                    JSONObject().put(
                                        "inlineData",
                                        JSONObject().put("mimeType", "image/png")
                                            .put("data", PROBE_IMAGE_BASE64),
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
                                    .put(JSONObject().put("type", "text").put("text", PROMPT))
                                    .put(
                                        JSONObject().put("type", "image").put(
                                            "source",
                                            JSONObject().put("type", "base64")
                                                .put("media_type", "image/png")
                                                .put("data", PROBE_IMAGE_BASE64),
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
