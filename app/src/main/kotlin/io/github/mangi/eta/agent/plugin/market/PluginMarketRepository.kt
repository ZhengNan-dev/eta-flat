package io.github.mangi.eta.agent.plugin.market

import android.content.Context
import io.github.mangi.eta.agent.model.provider.AgentHttpClient
import io.github.mangi.eta.agent.plugin.model.PendingPluginInstall
import io.github.mangi.eta.agent.plugin.runtime.PluginManager
import io.github.mangi.eta.agent.plugin.runtime.PluginPackageArchive
import java.io.File
import java.util.UUID
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/**
 * 插件市场：来源与开关的自有偏好存储、索引拉取、下载包并走现有安装链路。
 *
 * 安装链路与 AI 构建插件一致：下载 → 解包（zip/tgz）→ 定位插件目录 →
 * [PluginManager.stageForUserConfirmation] 校验并生成待确认卡 →
 * 用户在插件页确认权限后才真正安装。格式不兼容（例如只有 package.json 的
 * DSH/Node 插件）会明确报错，绝不假装安装成功。
 *
 * 开关与来源只存在插件模块自己的 SharedPreferences 里，不碰设置核心文件。
 */
internal class PluginMarketRepository(context: Context) {

    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val manager = PluginManager.get(appContext)
    private val httpClient = AgentHttpClient.client

    // ---- 开关与来源（持久化） ----

    fun isEnabled(): Boolean = preferences.getBoolean(KEY_ENABLED, true)

    fun setEnabled(enabled: Boolean) {
        preferences.edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun sources(): List<PluginMarketSource> {
        if (!preferences.getBoolean(KEY_SEEDED, false)) {
            saveSources(DEFAULT_SOURCES)
            preferences.edit().putBoolean(KEY_SEEDED, true).apply()
            return DEFAULT_SOURCES
        }
        val raw = preferences.getString(KEY_SOURCES, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val url = obj.optString("url", "").trim()
                    if (url.isEmpty()) continue
                    add(
                        PluginMarketSource(
                            id = obj.optString("id", "").ifBlank { sourceIdFor(url) },
                            name = obj.optString("name", "").ifBlank { hostOf(url) },
                            url = url,
                            builtin = obj.optBoolean("builtin", false),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun addSource(name: String, url: String): List<PluginMarketSource> {
        val cleanUrl = url.trim()
        require(isHttpUrl(cleanUrl)) { "来源地址必须是 http:// 或 https:// 开头的索引 JSON 链接" }
        val current = sources()
        require(current.none { it.url.equals(cleanUrl, ignoreCase = true) }) {
            "该来源已存在"
        }
        val next = current + PluginMarketSource(
            id = sourceIdFor(cleanUrl),
            name = name.trim().ifBlank { hostOf(cleanUrl) },
            url = cleanUrl,
            builtin = false,
        )
        saveSources(next)
        return next
    }

    fun removeSource(sourceId: String): List<PluginMarketSource> {
        val next = sources().filterNot { it.id == sourceId }
        saveSources(next)
        return next
    }

    fun restoreDefaultSources(): List<PluginMarketSource> {
        val current = sources()
        val missing = DEFAULT_SOURCES.filter { def ->
            current.none { it.url.equals(def.url, ignoreCase = true) }
        }
        val next = missing + current
        saveSources(next)
        return next
    }

    private fun saveSources(sources: List<PluginMarketSource>) {
        val array = JSONArray()
        sources.forEach { source ->
            array.put(
                JSONObject()
                    .put("id", source.id)
                    .put("name", source.name)
                    .put("url", source.url)
                    .put("builtin", source.builtin),
            )
        }
        preferences.edit().putString(KEY_SOURCES, array.toString()).apply()
    }

    // ---- 索引拉取 ----

    data class FetchResult(
        val entries: List<PluginMarketEntry>,
        val categories: List<PluginMarketCategory>,
        /** 每个失败来源一条可读错误；成功来源的条目照常返回。 */
        val sourceErrors: List<String>,
    )

    /** 同步拉取全部来源并合并去重（同名包保留星数高者）。须在 IO 线程调用。 */
    fun fetchAll(): FetchResult {
        val sources = sources()
        if (sources.isEmpty()) {
            return FetchResult(
                entries = emptyList(),
                categories = emptyList(),
                sourceErrors = listOf("尚未添加任何市场来源，可在「来源管理」中添加或恢复默认来源"),
            )
        }
        val errors = mutableListOf<String>()
        val byName = LinkedHashMap<String, PluginMarketEntry>()
        val categories = LinkedHashMap<String, PluginMarketCategory>()
        for (source in sources) {
            runCatching {
                val raw = httpGetText(source.url, MAX_INDEX_BYTES)
                PluginMarketIndexParser.parse(raw, source)
            }.onSuccess { index ->
                index.categories.forEach { categories.putIfAbsent(it.id, it) }
                index.entries.forEach { entry ->
                    val existing = byName[entry.name]
                    if (existing == null) {
                        byName[entry.name] = entry
                    } else {
                        // 同名保留星数高者；其图标缺失/不可解码（如 svg 内嵌图）时，
                        // 借用另一来源的可加载图标，避免明明有图标却回退统一图标。
                        val winner = if (entry.stars > existing.stars) entry else existing
                        val loser = if (winner === entry) existing else entry
                        byName[entry.name] =
                            if (!isLoadablePluginMarketIcon(winner.icon) &&
                                isLoadablePluginMarketIcon(loser.icon)
                            ) {
                                winner.copy(icon = loser.icon)
                            } else {
                                winner
                            }
                    }
                }
            }.onFailure { err ->
                errors += "${source.name}：${err.message ?: "拉取失败"}"
            }
        }
        val entries = byName.values.sortedWith(
            compareByDescending<PluginMarketEntry> { it.stars }
                .thenBy { it.title.lowercase() },
        )
        // 只保留实际有条目的分类，保持索引声明顺序。
        val present = entries.mapTo(HashSet()) { it.category }
        return FetchResult(
            entries = entries,
            categories = categories.values.filter { it.id in present },
            sourceErrors = errors,
        )
    }

    // ---- 下载安装（走现有确认链路） ----

    /**
     * 下载市场条目并生成待确认安装。成功返回待确认项（插件页会出现权限确认卡）；
     * 格式不兼容或校验失败直接抛带明确原因的异常。
     */
    fun stageMarketInstall(entry: PluginMarketEntry): PendingPluginInstall {
        val downloadUrl = PluginMarketIndexParser.resolveDownloadUrl(entry)
            ?: throw IllegalArgumentException(
                "「${entry.title}」在索引中没有可用的下载地址" +
                    "（无 downloadUrl、非 npm 包名或缺版本号），无法安装",
            )
        return stageInstallFromUrl(
            url = downloadUrl,
            sourceLabel = "插件市场 · ${entry.marketSourceName.ifBlank { "未知来源" }}",
            displayName = entry.title,
            subPath = entry.sourcePath,
        )
    }

    /** 从直链导入插件包（.etaplugin/.zip/.tgz），同样先校验再等用户确认权限。 */
    fun stageLinkImport(url: String): PendingPluginInstall {
        val cleanUrl = url.trim()
        require(isHttpUrl(cleanUrl)) { "导入链接必须是 http:// 或 https:// 开头" }
        return stageInstallFromUrl(
            url = cleanUrl,
            sourceLabel = "链接导入",
            displayName = cleanUrl.substringAfterLast('/').substringBefore('?')
                .ifBlank { "链接导入的插件" },
            subPath = "",
        )
    }

    private fun stageInstallFromUrl(
        url: String,
        sourceLabel: String,
        displayName: String,
        subPath: String,
    ): PendingPluginInstall {
        val workDir = File(appContext.cacheDir, "plugin_market/${UUID.randomUUID()}")
        try {
            val archiveFile = File(workDir, "package.bin")
            downloadToFile(url, archiveFile)
            val unpackDir = File(workDir, "unpacked")
            archiveFile.inputStream().use { input ->
                PluginPackageArchive.unpackToDirectory(input, unpackDir)
            }
            val pluginDir = locatePluginDir(unpackDir, subPath)
                ?: throw IllegalArgumentException(incompatibleMessage(unpackDir, displayName))
            // 校验 + 生成待确认卡；校验错误（权限/脚本不兼容等）原样抛给 UI 展示。
            return manager.stageForUserConfirmation(pluginDir, sourceLabel)
        } finally {
            workDir.deleteRecursively()
        }
    }

    /**
     * 在解包目录中定位含 manifest.json 的插件根目录：
     * 先看 git 来源声明的子目录，再浅层优先搜索（跳过 node_modules）。
     */
    private fun locatePluginDir(root: File, subPath: String): File? {
        if (subPath.isNotBlank()) {
            val declared = File(root, subPath)
            if (File(declared, "manifest.json").isFile) return declared
            // git 压缩包多一层 repo-commit/ 包裹目录，再在其下找声明子目录。
            root.listFiles()?.filter { it.isDirectory }?.forEach { child ->
                val nested = File(child, subPath)
                if (File(nested, "manifest.json").isFile) return nested
            }
        }
        if (File(root, "manifest.json").isFile) return root
        var frontier = listOf(root)
        repeat(MAX_LOCATE_DEPTH) {
            val next = mutableListOf<File>()
            for (dir in frontier) {
                val children = dir.listFiles()?.filter {
                    it.isDirectory && it.name != "node_modules" && !it.name.startsWith(".")
                }.orEmpty()
                children.firstOrNull { File(it, "manifest.json").isFile }?.let { return it }
                next += children
            }
            frontier = next
            if (frontier.isEmpty()) return null
        }
        return null
    }

    private fun incompatibleMessage(root: File, displayName: String): String {
        val hasPackageJson = findFileShallow(root, "package.json", MAX_LOCATE_DEPTH) != null
        return if (hasPackageJson) {
            "「$displayName」是 DSH/Node 插件包（只有 package.json，没有 Eta 的 manifest.json），" +
                "Eta 无法直接运行它，未安装。可把插件包发给 Eta，用 plugin-builder 技能移植适配为 .etaplugin 后再导入。"
        } else {
            "「$displayName」包内未找到 manifest.json，不是 Eta 插件格式，未安装。" +
                "Eta 只支持 .etaplugin/.zip/.tgz 内含 manifest.json 的插件包。"
        }
    }

    private fun findFileShallow(root: File, fileName: String, maxDepth: Int): File? {
        if (File(root, fileName).isFile) return File(root, fileName)
        var frontier = listOf(root)
        repeat(maxDepth) {
            val next = mutableListOf<File>()
            for (dir in frontier) {
                val children = dir.listFiles()?.filter {
                    it.isDirectory && it.name != "node_modules" && !it.name.startsWith(".")
                }.orEmpty()
                children.firstOrNull { File(it, fileName).isFile }
                    ?.let { return File(it, fileName) }
                next += children
            }
            frontier = next
            if (frontier.isEmpty()) return null
        }
        return null
    }

    // ---- HTTP ----

    private fun httpGetText(url: String, maxBytes: Long): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("HTTP ${response.code} ${response.message}")
            }
            val body = response.body
            val bytes = readBounded(body.byteStream(), maxBytes)
            return String(bytes, Charsets.UTF_8)
        }
    }

    private fun downloadToFile(url: String, target: File) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("下载失败：HTTP ${response.code} ${response.message}")
            }
            val body = response.body
            target.parentFile?.mkdirs()
            val bytes = readBounded(body.byteStream(), PluginPackageArchive.MAX_ARCHIVE_BYTES)
            target.writeBytes(bytes)
        }
    }

    private fun readBounded(input: java.io.InputStream, maxBytes: Long): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0L
        input.use { stream ->
            while (true) {
                val read = stream.read(buffer)
                if (read <= 0) break
                total += read
                if (total > maxBytes) {
                    throw IllegalArgumentException(
                        "内容超过 ${maxBytes / (1024 * 1024)} MiB 上限，已中止",
                    )
                }
                out.write(buffer, 0, read)
            }
        }
        return out.toByteArray()
    }

    companion object {
        private const val PREFS_NAME = "eta_plugin_market"
        private const val KEY_ENABLED = "market_enabled"
        private const val KEY_SEEDED = "sources_seeded"
        private const val KEY_SOURCES = "sources_json"
        private const val MAX_INDEX_BYTES = 24L * 1024L * 1024L
        private const val MAX_LOCATE_DEPTH = 4
        private const val USER_AGENT = "EtaX-PluginMarket/1.0 (Android)"

        val DEFAULT_SOURCES: List<PluginMarketSource> = listOf(
            PluginMarketSource(
                id = "dsh-market-pro",
                name = "DSH Market Pro",
                url = "https://dsh-market-pro.com/index.json",
                builtin = true,
            ),
            PluginMarketSource(
                id = "dshfind",
                name = "DSHFind",
                url = "https://api.dshfind.com/market/dsh-index.json",
                builtin = true,
            ),
        )

        private fun isHttpUrl(url: String): Boolean =
            url.startsWith("https://", ignoreCase = true) ||
                url.startsWith("http://", ignoreCase = true)

        private fun hostOf(url: String): String =
            url.substringAfter("://").substringBefore('/').ifBlank { url }

        private fun sourceIdFor(url: String): String =
            "src-" + url.lowercase().hashCode().toUInt().toString(16)
    }
}
