package io.github.mangi.eta.agent.widget

import androidx.compose.runtime.Immutable
import io.github.mangi.eta.agent.model.provider.AgentModelClient
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.json.JSONArray
import org.json.JSONObject

/**
 * 通过既有 `ToolActivityMessageUi.command` / `AgentEvent.ToolFinished.command` 通道传输的
 * 交互卡片展示负载。完整 HTML 只保存在该负载中，不进入 ToolResult.content 或主模型历史。
 */
@Immutable
@Serializable
internal data class WidgetActivityPayload(
    val version: Int = VERSION,
    val title: String? = null,
    val brief: String = "",
    val html: String = "",
    val model: String = "",
    val errorMessage: String? = null,
) {
    val chars: Int get() = html.length

    fun encode(): String = json.encodeToString(this)

    companion object {
        const val VERSION = 1
        const val MAX_WIDGET_HTML_CHARS = 48_000
        const val MAX_ENCODED_CHARS = 128_000
        const val MAX_ENCODED_BYTES = 256 * 1024
        const val MAX_TITLE_CHARS = 80
        const val MAX_BRIEF_CHARS = 1_200
        const val MAX_ERROR_CHARS = 600
        private const val MAX_INITIAL_BRIEF_CHARS = 600

        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        fun isWireSafe(encoded: String): Boolean =
            encoded.length <= MAX_ENCODED_CHARS &&
                encoded.toByteArray(Charsets.UTF_8).size <= MAX_ENCODED_BYTES

        fun decode(raw: String?): WidgetActivityPayload? {
            if (raw.isNullOrBlank()) return null
            val trimmed = raw.trim()
            if (!trimmed.startsWith("{")) return null
            if (trimmed.length > MAX_ENCODED_CHARS) return null
            if (trimmed.toByteArray(Charsets.UTF_8).size > MAX_ENCODED_BYTES) return null
            val payload = runCatching {
                json.decodeFromString<WidgetActivityPayload>(trimmed)
            }.getOrNull() ?: return null
            if (payload.version != VERSION) return null
            if (payload.html.length > MAX_WIDGET_HTML_CHARS) return null
            if (payload.title != null && payload.title.length > MAX_TITLE_CHARS) return null
            if (payload.brief.length > MAX_BRIEF_CHARS) return null
            if (payload.errorMessage != null && payload.errorMessage.length > MAX_ERROR_CHARS) return null
            if (payload.html.isEmpty() &&
                payload.errorMessage.isNullOrBlank() &&
                payload.brief.isBlank() &&
                payload.title.isNullOrBlank()
            ) {
                return null
            }
            val encoded = payload.encode()
            if (!isWireSafe(encoded)) return null
            return payload
        }

        /** 仅接受合法且在 IPC 预算内的负载，避免 16k 截断破坏 JSON。 */
        fun sanitizeForWire(raw: String?): String? {
            if (raw.isNullOrBlank()) return null
            val payload = decode(raw) ?: return null
            val encoded = payload.encode()
            return encoded.takeIf(::isWireSafe)
        }

        fun initialFromArguments(argumentsJson: String): WidgetActivityPayload? = runCatching {
            val args = JSONObject(argumentsJson)
            val title = args.optString("title").trim()
                .takeIf { it.isNotEmpty() }
                ?.take(MAX_TITLE_CHARS)
            val brief = args.optString("brief").trim().take(MAX_INITIAL_BRIEF_CHARS)
            if (brief.isEmpty() && title == null) return@runCatching null
            WidgetActivityPayload(title = title, brief = brief)
        }.getOrNull()

        fun failurePayload(
            title: String?,
            brief: String,
            errorMessage: String,
            model: String = "",
        ): WidgetActivityPayload = WidgetActivityPayload(
            title = title?.trim()?.takeIf { it.isNotEmpty() }?.take(MAX_TITLE_CHARS),
            brief = brief.trim().take(MAX_BRIEF_CHARS),
            model = model.trim(),
            errorMessage = errorMessage.trim().take(MAX_ERROR_CHARS).ifEmpty { "widget_generation_failed" },
        )

        /**
         * 从持久 transcript 判断本轮是否已完成过一次成功的 generate_widget 调用。
         * 仅用于 early-stop 空正文时抑制 UI 的 EmptyResult 提示，不改变任何模型协议。
         */
        fun transcriptHasSuccessfulWidgetCall(
            transcript: List<AgentModelClient.ConversationMessage>,
        ): Boolean {
            val callIds = mutableSetOf<String>()
            transcript.forEach { message ->
                if (message.role != "assistant" || message.toolCallsJson.isBlank()) return@forEach
                val calls = runCatching { JSONArray(message.toolCallsJson) }.getOrNull() ?: return@forEach
                for (index in 0 until calls.length()) {
                    val call = calls.optJSONObject(index) ?: continue
                    val name = call.optJSONObject("function")?.optString("name")
                        ?.takeIf { it.isNotBlank() }
                        ?: call.optString("name")
                    if (name != AgentWidgetToolCatalog.TOOL_NAME) continue
                    call.optString("id").takeIf { it.isNotBlank() }?.let(callIds::add)
                }
            }
            if (callIds.isEmpty()) return false
            return transcript.any { message ->
                if (message.role != "tool" || message.toolCallId !in callIds) return@any false
                val parsed = runCatching { JSONObject(message.content) }.getOrNull()
                parsed?.optBoolean("ok") == true
            }
        }
    }
}
