package io.github.mangi.eta.data.model

import kotlinx.serialization.Serializable

private const val MIMO_SPEECH_BASE_URL = "https://api.xiaomimimo.com/v1"
private const val DEEPSEEK_SPEECH_BASE_URL = "https://api.deepseek.com"

@Serializable
enum class AsrProvider { SYSTEM, QWEN_REALTIME, QWEN_FLASH, QWEN_FILE, DOUBAO, MIMO, DEEPSEEK }

@Serializable
enum class TtsProvider { NONE, SYSTEM, QWEN, DOUBAO, GEMINI, MINIMAX, MIMO, DEEPSEEK }

@Serializable
data class SystemTtsConfig(
    val speechRate: Float = 1.0f,
    val pitch: Float = 1.0f,
)

@Serializable
enum class SpeechRegion { BEIJING, SINGAPORE }

@Serializable
data class QwenSpeechConfig(
    val region: SpeechRegion = SpeechRegion.BEIJING,
    val baseUrl: String = "",
) {
    fun endpoint(): String = baseUrl.trim().trimEnd('/').ifEmpty {
        if (region == SpeechRegion.BEIJING) "https://dashscope.aliyuncs.com"
        else "https://dashscope-intl.aliyuncs.com"
    }
}

@Serializable
enum class MimoAsrLanguage(val apiId: String) {
    AUTO("auto"),
    CHINESE("zh"),
    ENGLISH("en"),
}

@Serializable
data class MimoAsrConfig(
    val baseUrl: String = MIMO_SPEECH_BASE_URL,
    val language: MimoAsrLanguage = MimoAsrLanguage.AUTO,
)

internal const val DEFAULT_DOUBAO_SPEECH_BASE_URL = "https://openspeech.bytedance.com"
internal const val DEFAULT_DOUBAO_TTS_3_BASE_URL = "https://voice.cn-beijing.volces.com"

@Serializable
data class DoubaoSpeechConfig(
    val baseUrl: String = DEFAULT_DOUBAO_SPEECH_BASE_URL,
    val legacyAuth: Boolean = false,
    val appId: String = "",
    /** 请求头 X-Api-Resource-Id（2.0 / 复刻）或 3.0 模型 ID；留空时由所选默认预设提供。 */
    val resourceId: String = "",
    /** 可选子模型标识：TTS 2.0 对应 req_params.model，ASR 对应 request.model_name。 */
    val model: String = "",
) {
    /**
     * 按豆包 TTS 协议版本解析实际服务地址：
     * 未改写或仍为另一协议官方默认域名时自动切到当前协议默认域名，用户自定义网关地址原样保留。
     */
    fun resolvedTtsBaseUrl(isV3: Boolean): String {
        val trimmed = baseUrl.trim().trimEnd('/')
        if (isV3) {
            return if (trimmed.isEmpty() || trimmed.equals(DEFAULT_DOUBAO_SPEECH_BASE_URL, ignoreCase = true)) {
                DEFAULT_DOUBAO_TTS_3_BASE_URL
            } else {
                trimmed
            }
        }
        return if (trimmed.isEmpty() || trimmed.equals(DEFAULT_DOUBAO_TTS_3_BASE_URL, ignoreCase = true)) {
            DEFAULT_DOUBAO_SPEECH_BASE_URL
        } else {
            trimmed
        }
    }
}


internal const val DOUBAO_TTS_3_MODEL_ID = "doubao-seed-tts-3.0"
internal const val DOUBAO_TTS_3_LEGACY_RESOURCE_ID = "seed-tts-3.0"
internal const val DEFAULT_DOUBAO_TTS_RESOURCE_ID = "seed-tts-2.0"

/** 豆包 TTS 实际模型/资源 ID：resourceId 留空走 2.0 默认，旧 seed-tts-3.0 归一化为官方 3.0 模型 ID。 */
internal fun DoubaoSpeechConfig.resolvedTtsModelId(): String {
    val trimmed = resourceId.trim()
    return when {
        trimmed.isEmpty() -> DEFAULT_DOUBAO_TTS_RESOURCE_ID
        trimmed.equals(DOUBAO_TTS_3_LEGACY_RESOURCE_ID, ignoreCase = true) -> DOUBAO_TTS_3_MODEL_ID
        else -> trimmed
    }
}

internal fun isDoubaoTtsV3Model(modelId: String): Boolean {
    val normalized = modelId.trim()
    return normalized.equals(DOUBAO_TTS_3_MODEL_ID, ignoreCase = true) ||
        normalized.equals(DOUBAO_TTS_3_LEGACY_RESOURCE_ID, ignoreCase = true) ||
        normalized.startsWith("doubao-seed-tts-3", ignoreCase = true) ||
        normalized.startsWith("dola-seed-tts-3", ignoreCase = true)
}

internal fun DoubaoSpeechConfig.isDoubaoTtsV3(): Boolean = isDoubaoTtsV3Model(resolvedTtsModelId())

/** 兼容早期版本曾内置但官方 3.0 音色表不存在的预置 ID，升级后平滑迁移到有效 3.0 音色。 */
internal fun normalizeDoubaoV3Voice(voice: String): String = when (voice.trim()) {
    "multi_female_vv_v3_uranus_bigtts" -> "multi_female_tuanzi_v3_uranus_bigtts"
    "multi_female_xiaohe_v3_uranus_bigtts" -> "multi_female_xiaohe_taiwan_v3_uranus_bigtts"
    "multi_male_alex_v3_uranus_bigtts" -> "multi_male_jamie_v3_uranus_bigtts"
    else -> voice.trim()
}

@Serializable
enum class GeminiTtsModel(val apiId: String) {
    FLASH("gemini-3.8-flash-tts"),
    FLASH_LITE("gemini-3.8-flash-lite-tts"),
}

@Serializable
data class GeminiTtsConfig(
    val baseUrl: String = "https://generativelanguage.googleapis.com",
    val model: GeminiTtsModel = GeminiTtsModel.FLASH,
    val voice: String = "Kore",
    val style: String = "",
)

@Serializable
enum class MiniMaxTtsModel(val apiId: String) {
    TURBO("speech-2.8-turbo"),
    HD("speech-2.8-hd"),
}

@Serializable
data class MiniMaxTtsConfig(
    val baseUrl: String = "https://api.minimax.cn",
    val model: MiniMaxTtsModel = MiniMaxTtsModel.TURBO,
    val voice: String = "female-chengshu",
    val speed: Float = 1f,
)

@Serializable
data class MimoTtsConfig(
    val baseUrl: String = MIMO_SPEECH_BASE_URL,
    val voice: String = "mimo_default",
    val style: String = "",
)

@Serializable
data class DeepSeekAsrConfig(
    val baseUrl: String = DEEPSEEK_SPEECH_BASE_URL,
)

@Serializable
data class DeepSeekTtsConfig(
    val baseUrl: String = DEEPSEEK_SPEECH_BASE_URL,
    val voice: String = "stella",
    val filterMarkdown: Boolean = true,
)

@Serializable
data class SpeechOssConfig(
    val region: String = "cn-beijing",
    val endpoint: String = "https://oss-cn-beijing.aliyuncs.com",
    val bucket: String = "",
    val prefix: String = "eta-speech/",
)

@Serializable
data class SpeechSettings(
    val asr: AsrProvider = AsrProvider.QWEN_REALTIME,
    val tts: TtsProvider = TtsProvider.NONE,
    val autoSpeak: Boolean = false,
    /** 聊天页回答完成后自动朗读最终回答；与助手浮窗的自动播报分开保存。 */
    val chatAutoSpeak: Boolean = false,
    val language: String = "",
    val qwenAsr: QwenSpeechConfig = QwenSpeechConfig(),
    val qwenTts: QwenSpeechConfig = QwenSpeechConfig(),
    val doubaoAsr: DoubaoSpeechConfig = DoubaoSpeechConfig(),
    val doubaoTts: DoubaoSpeechConfig = DoubaoSpeechConfig(),
    val qwenVoice: String = "Cherry",
    val doubaoVoice: String = "zh_female_vv_uranus_bigtts",
    val geminiTts: GeminiTtsConfig = GeminiTtsConfig(),
    val minimaxTts: MiniMaxTtsConfig = MiniMaxTtsConfig(),
    val oss: SpeechOssConfig = SpeechOssConfig(),
    /** 助手浮窗停顿多久后自动发送；0 表示只在用户点击完成或松手时发送。 */
    val autoSendSilenceMs: Int = DEFAULT_AUTO_SEND_SILENCE_MS,
    /** 识别结果交付前使用当前对话模型保守纠错。 */
    val refineTranscript: Boolean = false,
    /** 只控制 Eta 自身的语音输入，关闭时保留服务配置以便再次开启。 */
    val recognitionEnabled: Boolean = true,
    val mimoAsr: MimoAsrConfig = MimoAsrConfig(),
    val mimoTts: MimoTtsConfig = MimoTtsConfig(),
    val deepseekAsr: DeepSeekAsrConfig = DeepSeekAsrConfig(),
    val deepseekTts: DeepSeekTtsConfig = DeepSeekTtsConfig(),
    val systemTts: SystemTtsConfig = SystemTtsConfig(),
) {
    companion object {
        const val DEFAULT_AUTO_SEND_SILENCE_MS = 2_000
        val AUTO_SEND_SILENCE_OPTIONS = listOf(1_000, 1_500, 2_000, 3_000, 0)
    }
}

internal enum class SpeechCredentialField {
    QWEN_ASR, QWEN_TTS, DOUBAO_ASR, DOUBAO_TTS, GEMINI_TTS, MINIMAX_TTS, OSS_KEY_ID, OSS_KEY_SECRET,
    MIMO_ASR, MIMO_TTS, DEEPSEEK_ASR, DEEPSEEK_TTS,
}

/** 凭据不属于 Settings，避免被普通配置导出或调试输出带出。 */
@Serializable
class SpeechCredentials(
    val qwenAsr: String = "",
    val qwenTts: String = "",
    val doubaoAsr: String = "",
    val doubaoTts: String = "",
    val ossAccessKeyId: String = "",
    val ossAccessKeySecret: String = "",
    val geminiTts: String = "",
    val minimaxTts: String = "",
    val mimoAsr: String = "",
    val mimoTts: String = "",
    val deepseekAsr: String = "",
    val deepseekTts: String = "",
) {
    internal fun withValue(field: SpeechCredentialField, value: String): SpeechCredentials = SpeechCredentials(
        qwenAsr = if (field == SpeechCredentialField.QWEN_ASR) value else qwenAsr,
        qwenTts = if (field == SpeechCredentialField.QWEN_TTS) value else qwenTts,
        doubaoAsr = if (field == SpeechCredentialField.DOUBAO_ASR) value else doubaoAsr,
        doubaoTts = if (field == SpeechCredentialField.DOUBAO_TTS) value else doubaoTts,
        ossAccessKeyId = if (field == SpeechCredentialField.OSS_KEY_ID) value else ossAccessKeyId,
        ossAccessKeySecret = if (field == SpeechCredentialField.OSS_KEY_SECRET) value else ossAccessKeySecret,
        geminiTts = if (field == SpeechCredentialField.GEMINI_TTS) value else geminiTts,
        minimaxTts = if (field == SpeechCredentialField.MINIMAX_TTS) value else minimaxTts,
        mimoAsr = if (field == SpeechCredentialField.MIMO_ASR) value else mimoAsr,
        mimoTts = if (field == SpeechCredentialField.MIMO_TTS) value else mimoTts,
        deepseekAsr = if (field == SpeechCredentialField.DEEPSEEK_ASR) value else deepseekAsr,
        deepseekTts = if (field == SpeechCredentialField.DEEPSEEK_TTS) value else deepseekTts,
    )

    override fun toString(): String = "SpeechCredentials(redacted)"
}
