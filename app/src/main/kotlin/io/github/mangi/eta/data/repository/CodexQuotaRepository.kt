package io.github.mangi.eta.data.repository

import io.github.mangi.eta.agent.auth.CodexOAuth
import io.github.mangi.eta.agent.runtime.AgentRunController
import io.github.mangi.eta.data.model.ProviderAuthModes
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/** Codex 订阅额度窗口：以 limit_window_seconds 识别窗口，不依赖 primary/secondary 槽位。 */
internal data class CodexQuotaWindow(
    val limitSeconds: Long,
    val usedPercent: Double,
    val resetAtEpochSec: Long,
) {
    val remainingPercent: Double
        get() = (100.0 - usedPercent).coerceIn(0.0, 100.0)
}

internal data class CodexQuotaSnapshot(
    val planType: String = "",
    val windows: List<CodexQuotaWindow> = emptyList(),
    val creditsBalance: String? = null,
    val creditsUnlimited: Boolean = false,
    val resetCreditsAvailable: Int = -1,
)

internal sealed interface CodexQuotaState {
    data object Loading : CodexQuotaState
    data class Loaded(val snapshot: CodexQuotaSnapshot) : CodexQuotaState
    data object Failed : CodexQuotaState
}

/**
 * 读取 ChatGPT/Codex 订阅额度（5 小时/每周窗口、Credits、可用重置次数）。
 * 接口为 chatgpt.com 官方域名下的 wham/usage，凭据复用 Codex 登录令牌，
 * 与模型调用相同的 Bearer + ChatGPT-Account-Id 头；401 时刷新令牌重试一次。
 */
internal object CodexQuotaRepository {
    private const val USAGE_URL = "https://chatgpt.com/backend-api/wham/usage"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    suspend fun fetch(providerId: String): CodexQuotaSnapshot = withContext(Dispatchers.IO) {
        val controller = AgentRunController()
        var rejectedToken: String? = null
        // 首次请求 + 401 刷新令牌后重试一次。
        for (attempt in 0..1) {
            val token = ProviderCredentialRepository.accessToken(
                providerId,
                ProviderAuthModes.OPENAI_CHATGPT,
                controller,
                rejectedToken,
            )
            val request = Request.Builder()
                .url(USAGE_URL)
                .header("Authorization", "Bearer $token")
                .header("ChatGPT-Account-Id", CodexOAuth.accountId(token))
                .header("originator", CodexOAuth.ORIGINATOR)
                .header("User-Agent", "Eta")
                .header("Accept", "application/json")
                .get()
                .build()
            val snapshot = client.newCall(request).execute().use { response ->
                if (response.code == 401 && attempt == 0) {
                    rejectedToken = token
                    null
                } else {
                    check(response.isSuccessful) { "Codex quota request failed: HTTP ${response.code}" }
                    parse(response.body?.string().orEmpty())
                }
            }
            if (snapshot != null) return@withContext snapshot
        }
        error("Codex quota request failed")
    }

    /** 容错解析：字段形状变化时缺失项跳过，窗口按 limit_window_seconds 排序。 */
    internal fun parse(json: String): CodexQuotaSnapshot {
        val root = JSONObject(json)
        val windows = mutableListOf<CodexQuotaWindow>()
        fun addWindow(obj: JSONObject?) {
            if (obj == null || obj.isNull("used_percent")) return
            val used = obj.optDouble("used_percent", -1.0)
            if (used < 0.0) return
            val resetAt = obj.optLong("reset_at", -1L)
            val resetAfter = obj.optLong("reset_after_seconds", -1L)
            windows += CodexQuotaWindow(
                limitSeconds = obj.optLong("limit_window_seconds", -1L),
                usedPercent = used,
                resetAtEpochSec = when {
                    resetAt > 0L -> resetAt
                    resetAfter >= 0L -> System.currentTimeMillis() / 1_000L + resetAfter
                    else -> -1L
                },
            )
        }
        fun addRateLimit(rateLimit: JSONObject?) {
            if (rateLimit == null) return
            addWindow(rateLimit.optJSONObject("primary_window"))
            addWindow(rateLimit.optJSONObject("secondary_window"))
        }
        val status = root.optJSONObject("rate_limit_status")
        addRateLimit(root.optJSONObject("rate_limit") ?: status?.optJSONObject("rate_limit"))
        root.optJSONArray("additional_rate_limits")?.let { additional ->
            for (i in 0 until additional.length()) {
                addRateLimit(additional.optJSONObject(i)?.optJSONObject("rate_limit"))
            }
        }
        val credits = root.optJSONObject("credits") ?: status?.optJSONObject("credits")
        val resets = root.optJSONObject("rate_limit_reset_credits")
        return CodexQuotaSnapshot(
            planType = root.optString("plan_type", ""),
            windows = windows.sortedBy { if (it.limitSeconds <= 0L) Long.MAX_VALUE else it.limitSeconds },
            creditsBalance = credits
                ?.takeIf { !it.isNull("balance") }
                ?.opt("balance")
                ?.toString(),
            creditsUnlimited = credits?.optBoolean("unlimited", false) ?: false,
            resetCreditsAvailable = resets
                ?.takeIf { !it.isNull("available_count") }
                ?.optInt("available_count", -1)
                ?: -1,
        )
    }
}
