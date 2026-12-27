package io.github.mangi.eta.agent.plugin.market

import androidx.compose.runtime.Immutable
import org.json.JSONArray
import org.json.JSONObject

/** 市场索引来源（一个 index.json 地址）。 */
@Immutable
internal data class PluginMarketSource(
    val id: String,
    val name: String,
    val url: String,
    val builtin: Boolean = false,
)

@Immutable
internal data class PluginMarketCategory(
    val id: String,
    val title: String,
)

/**
 * 市场索引中的一个插件条目。
 *
 * 字段已按宽容解析归一化：dsh `format:1` 索引（DSH Market Pro / DSHFind）
 * 与常见的通用 JSON 命名（downloadUrl / url / tarball 等）都能映射进来。
 */
@Immutable
internal data class PluginMarketEntry(
    /** 包名，如 `dsh-context` 或 `@scope/dsh-foo`；通用索引里也可能是插件 id。 */
    val name: String,
    val title: String,
    val description: String = "",
    val author: String = "",
    val version: String = "",
    val category: String = "",
    val keywords: List<String> = emptyList(),
    val homepage: String = "",
    val repositoryUrl: String = "",
    val stars: Long = 0L,
    /**
     * 图标（实测 dsh 索引 `icon` 字段）：https 直链（DSHFind 头像）或
     * `data:image/...;base64,...` 内嵌图（DSH Market Pro 的 webp/svg），可能为空。
     * 相对路径已在解析时按索引地址补全为绝对地址。
     */
    val icon: String = "",
    /** 索引里显式给出的下载地址（downloadUrl/url/tarball/dist.tarball 等），可能为空。 */
    val downloadUrl: String = "",
    /** 版本来源类型：npm / git / 空（未知）。 */
    val sourceType: String = "",
    /** git 来源的仓库地址与提交、包在仓库内的子目录。 */
    val sourceUrl: String = "",
    val sourceCommit: String = "",
    val sourcePath: String = "",
    /** 条目来自哪个市场来源（展示与去重用）。 */
    val marketSourceId: String = "",
    val marketSourceName: String = "",
) {
    val key: String get() = "$marketSourceId:$name"
}

/**
 * 现有图片管线（`rememberChatImageBitmap`：网络加载器 + BitmapFactory）能解码的图标形态。
 * `data:image/svg+xml` 项目内没有 SVG 解码器，返回 false 由 UI 回退统一插件图标，
 * 不为图标引入重依赖；https 的 svg 直链同样解不了，按扩展名一并排除。
 */
internal fun isLoadablePluginMarketIcon(icon: String): Boolean {
    val lower = icon.trim().lowercase()
    if (lower.startsWith("data:image/")) {
        return listOf("png", "jpeg", "jpg", "webp", "gif", "bmp").any { format ->
            lower.startsWith("data:image/$format;") || lower.startsWith("data:image/$format,")
        }
    }
    if (!lower.startsWith("https://") && !lower.startsWith("http://")) return false
    return !lower.substringBefore('?').endsWith(".svg")
}

internal data class PluginMarketIndex(
    val title: String = "",
    val categories: List<PluginMarketCategory> = emptyList(),
    val entries: List<PluginMarketEntry> = emptyList(),
)

/**
 * 市场索引宽容解析器。
 *
 * 已实测的 dsh `format:1` 结构：
 * ```
 * { format:1, title:{zh,en}, metadata:{categories:{key:{title:{zh,en}}}},
 *   plugins:[{ name, title:{zh,en}|string, description:{zh,en}|string, author,
 *              icon:https直链|data:image内嵌图, homepage, repository:{url,directory},
 *              metadata:{category,keywords,labels,sortKeys:{stars}},
 *              versions:[{version, publishTimestamp,
 *                         source:{type:"npm"}|{type:"git",url,commit,path},
 *                         engines:{dsh}}] }] }
 * ```
 * 同时兼容：根为数组、{items|data|packages|results:[...]}、
 * 条目字段 id/package/displayName/summary/category/categories/tags、
 * downloadUrl/download_url/tarball/dist.tarball、author:{name} 等命名。
 */
internal object PluginMarketIndexParser {

    fun parse(rawJson: String, source: PluginMarketSource): PluginMarketIndex {
        val trimmed = rawJson.trim()
        require(trimmed.isNotEmpty()) { "市场索引为空" }
        if (trimmed.startsWith("[")) {
            val arr = JSONArray(trimmed)
            return PluginMarketIndex(entries = parseEntries(arr, source, emptyMap()))
        }
        val root = JSONObject(trimmed)
        val categoryTitles = parseCategoryTitles(root)
        val entriesArray = findEntriesArray(root)
            ?: throw IllegalArgumentException("市场索引格式无法识别：未找到 plugins/items/data 数组")
        val entries = parseEntries(entriesArray, source, categoryTitles)
        // entry.category 已归一化为展示名，分类列表按索引声明顺序取实际出现的分类。
        val present = entries.mapTo(HashSet()) { it.category }
        val orderedTitles = categoryTitles.values.filter { it in present }
        val extraTitles = entries.map { it.category }
            .filter { it.isNotBlank() && it !in orderedTitles }
            .distinct()
        return PluginMarketIndex(
            title = localizedText(root.opt("title")).ifBlank { source.name },
            categories = (orderedTitles + extraTitles).map { PluginMarketCategory(it, it) },
            entries = entries,
        )
    }

    private fun findEntriesArray(root: JSONObject): JSONArray? {
        for (key in listOf("plugins", "items", "packages", "results", "entries", "list")) {
            root.optJSONArray(key)?.let { return it }
        }
        val data = root.opt("data")
        if (data is JSONArray) return data
        if (data is JSONObject) return findEntriesArray(data)
        return null
    }

    private fun parseCategoryTitles(root: JSONObject): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        val containers = listOfNotNull(
            root.optJSONObject("metadata")?.opt("categories"),
            root.opt("categories"),
        )
        for (container in containers) {
            when (container) {
                is JSONObject -> {
                    val keys = container.keys()
                    while (keys.hasNext()) {
                        val id = keys.next()
                        val value = container.opt(id)
                        val title = when (value) {
                            is JSONObject -> localizedText(value.opt("title"))
                                .ifBlank { localizedText(value.opt("name")) }
                            is String -> value
                            else -> ""
                        }
                        out[id] = title.ifBlank { id }
                    }
                }
                is JSONArray -> {
                    for (i in 0 until container.length()) {
                        val item = container.optJSONObject(i) ?: continue
                        val id = firstString(item, "id", "key", "slug", "name")
                        if (id.isBlank()) continue
                        val title = localizedText(item.opt("title"))
                            .ifBlank { localizedText(item.opt("name")) }
                        out[id] = title.ifBlank { id }
                    }
                }
            }
            if (out.isNotEmpty()) break
        }
        return out
    }

    private fun parseEntries(
        array: JSONArray,
        source: PluginMarketSource,
        categoryTitles: Map<String, String>,
    ): List<PluginMarketEntry> {
        val out = ArrayList<PluginMarketEntry>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            parseEntry(obj, source, categoryTitles)?.let(out::add)
        }
        return out
    }

    private fun parseEntry(
        obj: JSONObject,
        source: PluginMarketSource,
        categoryTitles: Map<String, String>,
    ): PluginMarketEntry? {
        val name = firstString(obj, "name", "id", "package", "packageName", "slug")
        if (name.isBlank()) return null
        val title = localizedText(obj.opt("title"))
            .ifBlank { localizedText(obj.opt("displayName")) }
            .ifBlank { localizedText(obj.opt("label")) }
            .ifBlank { name }
        val description = localizedText(obj.opt("description"))
            .ifBlank { localizedText(obj.opt("summary")) }
            .ifBlank { localizedText(obj.opt("desc")) }
        val author = when (val raw = obj.opt("author")) {
            is JSONObject -> firstString(raw, "name", "login", "username")
            is String -> raw.trim()
            else -> firstString(obj, "publisher", "owner", "maintainer")
        }
        val metadata = obj.optJSONObject("metadata")
        val categoryId = firstString(metadata, "category")
            .ifBlank { firstString(obj, "category") }
            .ifBlank { firstCategoryId(obj) }
        val keywords = stringList(metadata?.optJSONArray("keywords"))
            .ifEmpty { stringList(obj.optJSONArray("keywords")) }
            .ifEmpty { stringList(obj.optJSONArray("tags")) }
        val repository = obj.opt("repository")
        val repositoryUrl = when (repository) {
            is JSONObject -> firstString(repository, "url", "href")
            is String -> repository.trim()
            else -> firstString(obj, "repositoryUrl", "repo", "github")
        }
        val repositoryDir = (repository as? JSONObject)
            ?.let { firstString(it, "directory", "path") }.orEmpty()
        val homepage = firstString(obj, "homepage", "homePage", "website", "page")
        val stars = metadata?.optJSONObject("sortKeys")?.optLong("stars", 0L)
            ?: obj.optLong("stars", obj.optLong("stargazers", obj.optLong("downloads", 0L)))
        val icon = parseIcon(obj, metadata, source)

        // 版本：优先 versions[] 中发布时间最新的一条，其次条目自身的 version 字段。
        val versionObj = pickLatestVersion(obj.optJSONArray("versions"))
        val version = versionObj?.let { firstString(it, "version", "name", "tag") }
            ?.ifBlank { null }
            ?: firstString(obj, "version", "latestVersion", "latest")
        val versionSource = versionObj?.optJSONObject("source")
        val sourceType = firstString(versionSource, "type")
            .ifBlank { firstString(obj, "sourceType") }
            .lowercase()
        val sourceUrl = firstString(versionSource, "url", "repository", "repo")
        val sourceCommit = firstString(versionSource, "commit", "sha", "ref", "revision")
        val sourcePath = firstString(versionSource, "path", "directory", "subdir")
            .ifBlank { if (sourceType == "git") repositoryDir else "" }

        val downloadUrl = listOf(
            firstString(obj, "downloadUrl", "download_url", "download", "tarball", "tarballUrl", "packageUrl", "assetUrl"),
            versionObj?.let {
                firstString(it, "downloadUrl", "download_url", "download", "tarball", "tarballUrl", "packageUrl", "assetUrl")
            }.orEmpty(),
            obj.optJSONObject("dist")?.let { firstString(it, "tarball", "url") }.orEmpty(),
            versionObj?.optJSONObject("dist")?.let { firstString(it, "tarball", "url") }.orEmpty(),
            // 通用索引有时把直链放在 url 里；仅当它看起来像压缩包直链时才当下载地址。
            firstString(obj, "url").takeIf { looksLikeArchiveUrl(it) }.orEmpty(),
        ).firstOrNull { it.isNotBlank() }.orEmpty()

        return PluginMarketEntry(
            name = name,
            title = title.take(80),
            description = description.take(600),
            author = author.take(64),
            version = version.take(32),
            category = categoryTitles[categoryId] ?: categoryId,
            keywords = keywords.take(24),
            homepage = homepage,
            repositoryUrl = repositoryUrl,
            stars = stars,
            icon = icon,
            downloadUrl = downloadUrl,
            sourceType = sourceType,
            sourceUrl = sourceUrl,
            sourceCommit = sourceCommit,
            sourcePath = sourcePath,
            marketSourceId = source.id,
            marketSourceName = source.name,
        )
    }

    /**
     * 图标宽容解析：条目 / metadata 的 icon、iconUrl、logo、image、avatar、thumbnail 等
     * 常见命名（字符串或 {url|src|href} 对象），再兜底 author 对象的头像。
     * 只保留 http(s) 直链与 data:image 内嵌图；相对路径按索引地址补全；
     * emoji / 图标名之类非图片值直接丢弃，UI 回退统一插件图标。
     */
    private fun parseIcon(obj: JSONObject, metadata: JSONObject?, source: PluginMarketSource): String {
        val author = obj.optJSONObject("author")
        val candidates = listOf(
            iconValue(obj),
            iconValue(metadata),
            imageFieldValue(obj, "logo", "logoUrl", "image", "imageUrl", "avatar", "avatarUrl", "thumbnail", "cover"),
            imageFieldValue(metadata, "logo", "logoUrl", "image", "imageUrl", "avatar", "avatarUrl", "thumbnail", "cover"),
            imageFieldValue(author, "avatar", "avatarUrl", "icon", "image"),
        )
        return candidates.firstNotNullOfOrNull { candidate ->
            normalizeIcon(candidate, source.url).takeIf { it.isNotEmpty() }
        }.orEmpty()
    }

    private fun iconValue(container: JSONObject?): String {
        if (container == null) return ""
        return rawImageValue(container.opt("icon"))
            .ifBlank { imageFieldValue(container, "iconUrl", "icon_url") }
    }

    /** 图片字段值：字符串原样、{url|src|href} 对象取地址、数组取第一个可用项。 */
    private fun imageFieldValue(container: JSONObject?, vararg keys: String): String {
        if (container == null) return ""
        for (key in keys) {
            val value = rawImageValue(container.opt(key))
            if (value.isNotEmpty()) return value
        }
        return ""
    }

    private fun rawImageValue(raw: Any?): String = when (raw) {
        is String -> raw.trim()
        is JSONObject -> firstString(raw, "url", "src", "href")
        is JSONArray -> {
            var found = ""
            for (i in 0 until raw.length()) {
                found = rawImageValue(raw.opt(i))
                if (found.isNotEmpty()) break
            }
            found
        }
        else -> ""
    }

    private fun normalizeIcon(raw: String, sourceUrl: String): String {
        val value = raw.trim()
        // 内嵌图过长会让条目列表常驻大字符串、解码也卡顿；超限宁可回退统一图标。
        if (value.isEmpty() || value.length > MAX_ICON_CHARS) return ""
        val lower = value.lowercase()
        return when {
            lower.startsWith("data:image/") -> value
            lower.startsWith("https://") || lower.startsWith("http://") -> value
            value.startsWith("//") -> "https:$value"
            looksLikeRelativeImagePath(value) -> runCatching {
                val resolved = java.net.URI(sourceUrl).resolve(value).toString()
                resolved.takeIf {
                    it.startsWith("https://", ignoreCase = true) ||
                        it.startsWith("http://", ignoreCase = true)
                }.orEmpty()
            }.getOrDefault("")
            else -> ""
        }
    }

    private fun looksLikeRelativeImagePath(value: String): Boolean {
        if (value.any { it.isWhitespace() }) return false
        val path = value.substringBefore('?').lowercase()
        val hasImageExtension = listOf(".png", ".jpg", ".jpeg", ".webp", ".gif", ".svg", ".ico")
            .any { path.endsWith(it) }
        return hasImageExtension &&
            (value.startsWith("/") || value.startsWith("./") || value.startsWith("../") || value.contains('/'))
    }

    private fun pickLatestVersion(versions: JSONArray?): JSONObject? {
        if (versions == null || versions.length() == 0) return null
        var best: JSONObject? = null
        var bestTs = Long.MIN_VALUE
        for (i in 0 until versions.length()) {
            val item = versions.optJSONObject(i) ?: continue
            val ts = item.optLong(
                "publishTimestamp",
                item.optLong("publishedAt", item.optLong("timestamp", 0L)),
            )
            if (best == null || ts > bestTs) {
                best = item
                bestTs = ts
            }
        }
        return best
    }

    private fun firstCategoryId(obj: JSONObject): String {
        val categories = obj.optJSONArray("categories") ?: return ""
        for (i in 0 until categories.length()) {
            when (val item = categories.opt(i)) {
                is String -> if (item.isNotBlank()) return item.trim()
                is JSONObject -> {
                    val id = firstString(item, "id", "key", "slug", "name")
                    if (id.isNotBlank()) return id
                }
            }
        }
        return ""
    }

    /** 本地化文本：字符串原样返回，{zh,en,...} 优先 zh 其次 en 再任一值。 */
    internal fun localizedText(raw: Any?): String = when (raw) {
        is String -> raw.trim()
        is JSONObject -> {
            val zh = raw.optString("zh", "").trim()
            val en = raw.optString("en", "").trim()
            when {
                zh.isNotEmpty() -> zh
                en.isNotEmpty() -> en
                else -> {
                    var found = ""
                    val keys = raw.keys()
                    while (keys.hasNext() && found.isEmpty()) {
                        found = raw.optString(keys.next(), "").trim()
                    }
                    found
                }
            }
        }
        else -> ""
    }

    private fun firstString(obj: JSONObject?, vararg keys: String): String {
        if (obj == null) return ""
        for (key in keys) {
            val value = obj.optString(key, "").trim()
            if (value.isNotEmpty()) return value
        }
        return ""
    }

    private fun stringList(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        val out = ArrayList<String>(array.length())
        for (i in 0 until array.length()) {
            val value = array.optString(i, "").trim()
            if (value.isNotEmpty()) out += value
        }
        return out
    }

    private fun looksLikeArchiveUrl(url: String): Boolean {
        val path = url.substringBefore('?').lowercase()
        return path.endsWith(".tgz") || path.endsWith(".tar.gz") ||
            path.endsWith(".zip") || path.endsWith(".etaplugin")
    }

    /**
     * 解析条目的实际下载地址。
     * 顺序：索引显式直链 → git 来源（GitHub codeload tar.gz）→ npm 官方 tarball 规则。
     * 都拼不出来时返回 null，由调用方明确报错，绝不假装可安装。
     */
    fun resolveDownloadUrl(entry: PluginMarketEntry): String? {
        if (entry.downloadUrl.isNotBlank()) return entry.downloadUrl
        if (entry.sourceType == "git") {
            val repo = entry.sourceUrl.ifBlank { entry.repositoryUrl }
            githubOwnerRepo(repo)?.let { (owner, name) ->
                val ref = entry.sourceCommit.ifBlank { "HEAD" }
                return "https://codeload.github.com/$owner/$name/tar.gz/$ref"
            }
            return null
        }
        // npm 包（dsh 索引默认形态）：registry 规则 name/-/unscoped-version.tgz
        if (entry.version.isNotBlank() && NPM_NAME_REGEX.matches(entry.name)) {
            val unscoped = entry.name.substringAfterLast('/')
            return "https://registry.npmjs.org/${entry.name}/-/$unscoped-${entry.version}.tgz"
        }
        return null
    }

    /** 图标字符串上限（约 144 KiB 内嵌图），40dp 展示绰绰有余。 */
    private const val MAX_ICON_CHARS = 192 * 1024

    private val NPM_NAME_REGEX = Regex("^(@[a-z0-9][a-z0-9._-]*/)?[a-z0-9][a-z0-9._-]*$")

    private fun githubOwnerRepo(url: String): Pair<String, String>? {
        val cleaned = url.trim()
            .removePrefix("git+")
            .removeSuffix(".git")
        val match = Regex("github\\.com[/:]([^/]+)/([^/#?]+)").find(cleaned) ?: return null
        val owner = match.groupValues[1]
        val repo = match.groupValues[2]
        if (owner.isBlank() || repo.isBlank()) return null
        return owner to repo
    }
}
