package io.github.mangi.eta.data.model

/**
 * 插件运行时的可调限制。
 *
 * 这些值原先硬编码在 `PluginHostBridge` / `PluginToolExecutor` / `PluginJsEngine` 的
 * companion object 里，改一次就要重新编译整个 APK。现在集中到这里，由
 * `PluginLimitsStore` 从 App 本地 SharedPreferences 读取，设置页可直接调整。
 *
 * 设计原则：把「多大算够用」交给用户，同时用 [sanitized] 守住下限与一个很高的上限，
 * 避免把值调成 0 导致插件完全不可用，或调到离谱数值把磁盘写满。
 */
data class PluginRuntimeLimits(
    /** 单个插件最多能注册多少个工具。 */
    val maxRegisteredTools: Int = DEFAULT_MAX_REGISTERED_TOOLS,
    /** 所有插件合计最多暴露给模型多少个工具。 */
    val maxTotalPluginTools: Int = DEFAULT_MAX_TOTAL_PLUGIN_TOOLS,
    /** 插件单次 HTTP 请求的超时上限（毫秒）。 */
    val maxHttpTimeoutMs: Long = DEFAULT_MAX_HTTP_TIMEOUT_MS,
    /** `Eta.http.request` 单次响应正文上限（MiB）。 */
    val maxHttpResponseMiB: Int = DEFAULT_MAX_HTTP_RESPONSE_MIB,
    /** `Eta.http.download` 单次落盘上限（MiB）。 */
    val maxHttpDownloadMiB: Int = DEFAULT_MAX_HTTP_DOWNLOAD_MIB,
    /** 单插件 KV 存储上限（KiB）。 */
    val maxStorageKiB: Int = DEFAULT_MAX_STORAGE_KIB,
    /** 插件私有目录单文件读写上限（KiB）。 */
    val maxFsFileKiB: Int = DEFAULT_MAX_FS_FILE_KIB,
) {
    val responseBytes: Long
        get() = maxHttpResponseMiB.toLong() * 1024L * 1024L

    val downloadBytes: Long
        get() = maxHttpDownloadMiB.toLong() * 1024L * 1024L

    val storageBytes: Int
        get() = maxStorageKiB * 1024

    val fsFileBytes: Int
        get() = maxFsFileKiB * 1024

    /** 把越界值夹回合法区间；存储损坏或手改配置时兜底。 */
    fun sanitized(): PluginRuntimeLimits = PluginRuntimeLimits(
        maxRegisteredTools = maxRegisteredTools.coerceIn(MIN_TOOL_CAP, MAX_TOOL_CAP_CEILING),
        maxTotalPluginTools = maxTotalPluginTools.coerceIn(MIN_TOTAL_TOOL_CAP, MAX_TOTAL_TOOL_CAP_CEILING),
        maxHttpTimeoutMs = maxHttpTimeoutMs.coerceIn(MIN_HTTP_TIMEOUT_MS, MAX_HTTP_TIMEOUT_MS_CEILING),
        maxHttpResponseMiB = maxHttpResponseMiB.coerceIn(MIN_HTTP_RESPONSE_MIB, MAX_HTTP_RESPONSE_MIB_CEILING),
        maxHttpDownloadMiB = maxHttpDownloadMiB.coerceIn(MIN_HTTP_DOWNLOAD_MIB, MAX_HTTP_DOWNLOAD_MIB_CEILING),
        maxStorageKiB = maxStorageKiB.coerceIn(MIN_STORAGE_KIB, MAX_STORAGE_KIB_CEILING),
        maxFsFileKiB = maxFsFileKiB.coerceIn(MIN_FS_FILE_KIB, MAX_FS_FILE_KIB_CEILING),
    )

    companion object {
        /** 单插件工具数：原版硬编码 16，默认放宽到 32。 */
        const val DEFAULT_MAX_REGISTERED_TOOLS = 32
        /** 全局插件工具数：原版硬编码 32，默认放宽到 64。 */
        const val DEFAULT_MAX_TOTAL_PLUGIN_TOOLS = 64
        /** HTTP 超时：原版硬编码 15_000，默认放宽到 120_000。 */
        const val DEFAULT_MAX_HTTP_TIMEOUT_MS = 120_000L
        /** 响应正文：维持原版 2 MiB（插件多读文本，放大意义不大）。 */
        const val DEFAULT_MAX_HTTP_RESPONSE_MIB = 2
        /** 下载落盘：原版 15 MiB，默认放宽到 128 MiB（够放 APK 与构建产物）。 */
        const val DEFAULT_MAX_HTTP_DOWNLOAD_MIB = 128
        /** 插件存储：原版 256 KiB。 */
        const val DEFAULT_MAX_STORAGE_KIB = 256
        /** 单文件读写：原版 512 KiB。 */
        const val DEFAULT_MAX_FS_FILE_KIB = 512

        const val MIN_TOOL_CAP = 1
        const val MAX_TOOL_CAP_CEILING = 256
        const val MIN_TOTAL_TOOL_CAP = 1
        const val MAX_TOTAL_TOOL_CAP_CEILING = 1024
        const val MIN_HTTP_TIMEOUT_MS = 1_000L
        const val MAX_HTTP_TIMEOUT_MS_CEILING = 600_000L
        const val MIN_HTTP_RESPONSE_MIB = 1
        const val MAX_HTTP_RESPONSE_MIB_CEILING = 64
        const val MIN_HTTP_DOWNLOAD_MIB = 1
        const val MAX_HTTP_DOWNLOAD_MIB_CEILING = 4096
        const val MIN_STORAGE_KIB = 16
        const val MAX_STORAGE_KIB_CEILING = 16 * 1024
        const val MIN_FS_FILE_KIB = 16
        const val MAX_FS_FILE_KIB_CEILING = 64 * 1024

        val DEFAULTS = PluginRuntimeLimits()
    }
}
