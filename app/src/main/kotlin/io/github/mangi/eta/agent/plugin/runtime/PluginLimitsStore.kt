package io.github.mangi.eta.agent.plugin.runtime

import android.content.Context
import android.content.SharedPreferences
import io.github.mangi.eta.data.model.PluginRuntimeLimits

/**
 * 插件运行时限制的持久化。
 *
 * 用独立的 SharedPreferences 文件而不是 DataStore：`PluginHostBridge` 的所有调用都是
 * 同步阻塞的，读 SharedPreferences 拿到的就是内存快照，不需要在桥接层引入协程或缓存对象。
 * 独立文件也避免污染 `Prefs` 的 agent 配置空间。
 */
internal object PluginLimitsStore {
    private const val PREFS_NAME = "plugin_runtime_limits"
    private const val KEY_TOOL_CAP = "tool_cap_v1"
    private const val KEY_HTTP_TIMEOUT = "http_timeout_ms_v1"
    private const val KEY_RESPONSE_MIB = "http_response_mib_v1"
    private const val KEY_DOWNLOAD_MIB = "http_download_mib_v1"

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 读取当前限制；任何缺失或越界都会回落到默认值。 */
    fun read(context: Context): PluginRuntimeLimits {
        val fallback = PluginRuntimeLimits.DEFAULTS
        val store = prefs(context)
        return PluginRuntimeLimits(
            maxRegisteredTools = store.getInt(KEY_TOOL_CAP, fallback.maxRegisteredTools),
            maxHttpTimeoutMs = store.getLong(KEY_HTTP_TIMEOUT, fallback.maxHttpTimeoutMs),
            maxHttpResponseMiB = store.getInt(KEY_RESPONSE_MIB, fallback.maxHttpResponseMiB),
            maxHttpDownloadMiB = store.getInt(KEY_DOWNLOAD_MIB, fallback.maxHttpDownloadMiB),
        ).sanitized()
    }

    /** 合并写入并回读，返回落盘后的实际值（已 sanitized）。 */
    fun write(context: Context, limits: PluginRuntimeLimits): PluginRuntimeLimits {
        val safe = limits.sanitized()
        prefs(context).edit()
            .putInt(KEY_TOOL_CAP, safe.maxRegisteredTools)
            .putLong(KEY_HTTP_TIMEOUT, safe.maxHttpTimeoutMs)
            .putInt(KEY_RESPONSE_MIB, safe.maxHttpResponseMiB)
            .putInt(KEY_DOWNLOAD_MIB, safe.maxHttpDownloadMiB)
            .apply()
        return safe
    }

    /** 恢复全部默认值。 */
    fun reset(context: Context): PluginRuntimeLimits {
        val safe = PluginRuntimeLimits.DEFAULTS.sanitized()
        prefs(context).edit()
            .putInt(KEY_TOOL_CAP, safe.maxRegisteredTools)
            .putLong(KEY_HTTP_TIMEOUT, safe.maxHttpTimeoutMs)
            .putInt(KEY_RESPONSE_MIB, safe.maxHttpResponseMiB)
            .putInt(KEY_DOWNLOAD_MIB, safe.maxHttpDownloadMiB)
            .apply()
        return safe
    }
}
