package io.github.mangi.eta.agent.cloud

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import io.github.mangi.eta.agent.model.provider.AgentHttpClient
import io.github.mangi.eta.config.Prefs
import java.net.URLEncoder
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.ThreadLocalRandom
import java.util.zip.CRC32
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * 内置网盘/短视频解析（夸克、123 云盘、抖音）。
 * 解析链路移植自 YunGet/YunX（AGPL-3.0，https://github.com/jiayuxuan123/YunGet）：
 * 夸克走游客取链（免登录，约 50MB 上限）、123 走分享列表 + 签名取链、抖音走分享页 _ROUTER_DATA。
 */
internal object CloudResolveTools {
    private val client get() = AgentHttpClient.client
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    private const val QUARK_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "quark-cloud-drive/2.5.20 Chrome/100.0.4896.160 Electron/18.3.5.12-a038f7b798 Safari/537.36 Channel/pckk_other_ch"
    private const val QUARK_API = "https://drive-pc.quark.cn"
    private const val MOBILE_UA =
        "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 " +
            "(KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1"

    private data class CloudFile(
        val id: String,
        val name: String,
        val size: Long,
        val isDir: Boolean,
        val token: String = "",
        val parentId: String = "0",
    )

    private data class DirectLink(
        val url: String,
        val filename: String,
        val size: Long,
        val headers: Map<String, String> = emptyMap(),
    )

    fun execute(context: Context, args: JSONObject): String {
        if (!Prefs.isEnabled(Prefs.Keys.AGENT_CLOUD_RESOLVE_ENABLED)) {
            return error("CLOUD_RESOLVE_DISABLED", "云盘解析已在设置-云盘解析中关闭")
        }
        val action = args.optString("action", "resolve").lowercase()
        val text = args.optString("url").ifBlank { args.optString("text") }
        require(text.isNotBlank()) { "缺少 url" }
        val password = args.optString("password").takeIf { it.isNotBlank() }
        val platform = detect(text) ?: return error("UNSUPPORTED_LINK", "未识别为夸克/123/抖音链接")
        return when (platform) {
            "douyin" -> douyin(context, action, text)
            "quark" -> quark(context, action, text, password, args)
            else -> pan123(context, action, text, password, args)
        }
    }

    private fun detect(text: String): String? = when {
        Regex("""pan\.quark\.cn/s/[A-Za-z0-9]+""", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "quark"
        Regex("""123(?:pan|\d+)\.(?:com|cn)/(?:s/|123pan/)""", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "pan123"
        Regex("""(?:v\.douyin\.com|douyin\.com/(?:video|note)/|iesdouyin\.com/share/)""", RegexOption.IGNORE_CASE)
            .containsMatchIn(text) -> "douyin"
        else -> null
    }

    private fun extractPassword(text: String, given: String?): String? =
        given ?: Regex("""[?&](?:pwd|password|passcode)=([A-Za-z0-9]+)""").find(text)?.groupValues?.get(1)
            ?: Regex("""(?:提取码|密码|口令)[:：\s]*([A-Za-z0-9]{4,8})""").find(text)?.groupValues?.get(1)

    // ---------- 夸克（游客链路） ----------

    private fun quark(context: Context, action: String, text: String, password: String?, args: JSONObject): String {
        val shareId = Regex("""pan\.quark\.cn/s/([A-Za-z0-9]+)""", RegexOption.IGNORE_CASE)
            .find(text)?.groupValues?.get(1) ?: return error("INVALID_LINK", "夸克链接缺少分享 ID")
        val pwd = extractPassword(text, password) ?: ""
        val cookie = CloudAccountStore.cookie(context, "quark")
        val tokenJson = postJson(
            "$QUARK_API/1/clouddrive/share/sharepage/token?pr=ucpro&fr=pc",
            JSONObject().put("pwd_id", shareId).put("passcode", pwd)
                .put("support_visit_limit_private_share", true).toString(),
            cookieHeaders(mapOf("User-Agent" to QUARK_UA), cookie),
        )
        checkQuark(tokenJson, "获取分享凭证失败（提取码可能不对）")
        val data = tokenJson.optJSONObject("data") ?: return error("RESOLVE_FAILED", "未获取到分享凭证")
        val stoken = data.optString("stoken")
        val title = data.optString("title")
        val dirId = args.optString("dir_id", "0").ifBlank { "0" }
        val files = quarkList(shareId, stoken, dirId, cookie)
        if (action != "download") return listResult("quark", title, files)
        val file = pickFile(files, args) ?: return error("FILE_NOT_FOUND", "没有可下载的文件，先 resolve 查看列表")
        val link = quarkGuestLink(shareId, stoken, file, cookie)
        return download(context, "quark", link, title.ifBlank { file.name })
    }

    private fun quarkList(shareId: String, stoken: String, dirId: String, cookie: String?): List<CloudFile> {
        val all = mutableListOf<CloudFile>()
        var page = 1
        do {
            val url = "$QUARK_API/1/clouddrive/share/sharepage/detail?pr=ucpro&fr=pc" +
                "&pwd_id=$shareId&stoken=${URLEncoder.encode(stoken, "UTF-8")}&pdir_fid=$dirId" +
                "&ver=2&force=0&_page=$page&_size=100&_fetch_banner=0&_fetch_share=0" +
                "&fetch_relate_conversation=0&_fetch_total=1&_sort=file_type:asc,file_name:asc"
            val json = getJson(
                url,
                cookieHeaders(
                    mapOf(
                        "User-Agent" to QUARK_UA,
                        "Origin" to "https://pan.quark.cn",
                        "Referer" to "https://pan.quark.cn/",
                    ),
                    cookie,
                ),
            )
            checkQuark(json, "获取文件列表失败")
            val array = json.optJSONObject("data")?.optJSONArray("list") ?: JSONArray()
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                all += CloudFile(
                    id = item.optString("fid"),
                    name = item.optString("file_name"),
                    size = item.optLong("size"),
                    isDir = item.optBoolean("dir", false),
                    token = item.optString("share_fid_token"),
                    parentId = item.optString("pdir_fid"),
                )
            }
            page++
        } while (array.length() == 100 && page <= 20)
        return all
    }

    private fun quarkGuestLink(shareId: String, stoken: String, file: CloudFile, cookie: String?): DirectLink {
        val body = JSONObject()
            .put("fids", JSONArray().put(file.id))
            .put("fids_token", JSONArray().put(file.token))
            .put("pwd_id", shareId)
            .put("stoken", stoken)
            .put("speedup_session", "")
            .put("token", "")
            .toString()
        val request = Request.Builder()
            .url("$QUARK_API/1/clouddrive/file/download?pr=ucpro&fr=pc&sys=win32&ve=3.23.2")
            .header("User-Agent", QUARK_UA)
            .apply { if (!cookie.isNullOrBlank()) header("Cookie", cookie) }
            .post(body.toRequestBody(jsonType))
            .build()
        client.newCall(request).execute().use { response ->
            val pugs = response.headers("Set-Cookie").asSequence()
                .map { it.substringBefore(';').trim() }
                .firstOrNull { it.startsWith("__pugs=") && it.length > 7 }
            val json = JSONObject(response.body?.string().orEmpty())
            val code = json.optInt("code")
            if (json.optInt("status") != 200 && code != 0) {
                throw IllegalStateException(
                    when (code) {
                        23018 -> "文件超出夸克游客大小上限（约 50MB），请在设置-云盘解析登录夸克后重试"
                        31001 -> "该分享需要登录夸克，请在设置-云盘解析登录后重试"
                        else -> json.optString("message").ifBlank { "获取下载链接失败" }
                    },
                )
            }
            val item = json.optJSONArray("data")?.optJSONObject(0)
                ?: throw IllegalStateException("未返回下载链接")
            val headers = mutableMapOf("Referer" to "https://pan.quark.cn/", "User-Agent" to QUARK_UA)
            headers["Cookie"] = listOfNotNull(cookie, pugs).joinToString("; ")
            return DirectLink(
                url = item.optString("download_url"),
                filename = item.optString("file_name").ifBlank { file.name },
                size = item.optLong("size", file.size),
                headers = headers,
            )
        }
    }

    private fun checkQuark(json: JSONObject, fallback: String) {
        val code = json.optInt("code")
        if (json.optInt("status") != 200 && code != 0) {
            throw IllegalStateException(json.optString("message").ifBlank { fallback })
        }
    }

    // ---------- 123 云盘 ----------

    private fun pan123(context: Context, action: String, text: String, password: String?, args: JSONObject): String {
        val shareKey = Regex("""123(?:pan|\d+)\.(?:com|cn)/(?:s/|123pan/)([A-Za-z0-9_-]+)""", RegexOption.IGNORE_CASE)
            .find(text)?.groupValues?.get(1)
            ?: Regex("""[?&]sk=([A-Za-z0-9_-]+)""").find(text)?.groupValues?.get(1)
            ?: return error("INVALID_LINK", "123 链接缺少分享 ID")
        val pwd = extractPassword(text, password) ?: ""
        val dirId = args.optString("dir_id", "0").ifBlank { "0" }
        val credential = CloudAccountStore.cookie(context, "pan123")
        val files = pan123List(shareKey, pwd, dirId, credential)
        if (action != "download") return listResult("pan123", shareKey, files)
        val file = pickFile(files, args) ?: return error("FILE_NOT_FOUND", "没有可下载的文件，先 resolve 查看列表")
        val link = pan123Link(shareKey, file, credential)
        return download(context, "pan123", link, file.name)
    }

    private fun pan123List(shareKey: String, pwd: String, dirId: String, credential: String?): List<CloudFile> {
        val all = mutableListOf<CloudFile>()
        var page = 1
        while (page < 50) {
            val url = buildString {
                append("https://yun.123pan.cn/b/api/share/get?limit=100&next=0")
                append("&orderBy=file_name&orderDirection=asc")
                append("&shareKey=").append(URLEncoder.encode(shareKey, "UTF-8"))
                append("&ParentFileId=").append(dirId)
                append("&Page=").append(page)
                if (pwd.isNotBlank()) append("&SharePwd=").append(URLEncoder.encode(pwd, "UTF-8"))
            }
            val json = getJson(url, pan123Headers(mapOf("User-Agent" to "Dart/3.12 (dart:io)"), credential))
            checkPan123(json, "获取文件列表失败（提取码可能不对）")
            val data = json.optJSONObject("data") ?: break
            if (data.optBoolean("Expired", false)) throw IllegalStateException("分享已失效")
            val array = data.optJSONArray("InfoList") ?: JSONArray()
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                all += CloudFile(
                    id = item.optString("FileId"),
                    name = item.optString("FileName"),
                    size = item.optLong("Size"),
                    isDir = item.optInt("Type", 0) == 1,
                    token = "${item.optString("S3KeyFlag")}|${item.optString("Etag")}",
                    parentId = item.optString("ParentFileId"),
                )
            }
            val next = data.optString("Next")
            if (array.length() == 0 || next == "-1") break
            page++
        }
        return all
    }

    private fun pan123Link(shareKey: String, file: CloudFile, credential: String?): DirectLink {
        val parts = file.token.split('|')
        val body = JSONObject()
            .put("ShareKey", shareKey)
            .put("FileID", file.id.toLongOrNull() ?: file.id)
            .put("S3KeyFlag", parts.getOrNull(0) ?: "")
            .put("Size", file.size)
            .put("Etag", parts.getOrNull(1) ?: "")
            .toString()
        val (authKey, authValue) = pan123Sign("/b/api/share/download/info")
        val request = Request.Builder()
            .url("https://www.123865.com/b/api/share/download/info")
            .header("User-Agent", "Dart/3.12 (dart:io)")
            .header("platform", "android")
            .header("app-version", "39")
            .header("auth-key", authKey)
            .header("auth-value", authValue)
            .apply { if (!credential.isNullOrBlank()) header("Authorization", credential) }
            .post(body.toRequestBody(jsonType))
            .build()
        val json = client.newCall(request).execute().use { JSONObject(it.body?.string().orEmpty()) }
        if (json.optInt("code", -1) != 0) {
            throw IllegalStateException(
                "123 取直链失败：${json.optString("message").ifBlank { "需要登录 123 云盘" }}" +
                    "（code=${json.optInt("code")}）。列表解析正常，请在设置-云盘解析登录 123 后重试。",
            )
        }
        var url = json.optJSONObject("data")?.optString("DownloadURL").orEmpty()
        if (url.isBlank()) throw IllegalStateException("未返回下载链接")
        url = decodePan123Url(url) ?: url
        return DirectLink(
            url = url,
            filename = file.name,
            size = file.size,
            headers = mapOf("Referer" to "https://yun.123pan.cn/", "User-Agent" to "Dart/3.12 (dart:io)"),
        )
    }

    private fun decodePan123Url(raw: String): String? {
        val trimmed = raw.trim()
        val encoded = when {
            !trimmed.contains("://") -> trimmed
            trimmed.contains("params=") -> trimmed.substringAfter("params=").substringBefore('&')
            else -> return null
        }
        return runCatching {
            val padded = encoded.replace('-', '+').replace('_', '/')
                .let { it + "=".repeat((4 - it.length % 4) % 4) }
            String(java.util.Base64.getDecoder().decode(padded), Charsets.UTF_8)
                .takeIf { it.startsWith("http") }
        }.getOrNull()
    }

    private fun pan123Sign(path: String): Pair<String, String> {
        val ts = System.currentTimeMillis() / 1000
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = (ts + 57600L) * 1000L
        }
        val minute = String.format(
            "%04d%02d%02d%02d%02d",
            cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH),
            cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE),
        )
        val table = "adefghlmyijnopkqrstubcvwsz"
        val authKey = crc32Hex(minute.map { table[it - '0'] }.joinToString(""))
        val random = ThreadLocalRandom.current().nextInt(0, 10_000_000)
        return authKey to "$ts-$random-${crc32Hex("$ts|$random|$path|web|3|$authKey")}"
    }

    private fun crc32Hex(s: String): String {
        val crc = CRC32()
        crc.update(s.toByteArray(Charsets.UTF_8))
        return java.lang.Long.toHexString(crc.value and 0xFFFFFFFFL)
    }

    private fun checkPan123(json: JSONObject, fallback: String) {
        if (json.optInt("code", -1) != 0) {
            throw IllegalStateException(json.optString("message").ifBlank { fallback })
        }
    }

    // ---------- 抖音 ----------

    private fun douyin(context: Context, action: String, text: String): String {
        val url = Regex("""https?://[^\s]+""").find(text)?.value?.trimEnd('。', '，', ',', ')')
            ?: return error("INVALID_LINK", "未找到抖音链接")
        val videoId = Regex("""(?:video|note)/(\d+)""").find(url)?.groupValues?.get(1)
            ?: run {
                val noRedirect = AgentHttpClient.client.newBuilder().followRedirects(false).build()
                val location = noRedirect.newCall(
                    Request.Builder().url(url).header("User-Agent", MOBILE_UA).get().build(),
                ).execute().use { it.header("Location").orEmpty() }
                Regex("""(?:video|note)/(\d+)""").find(location)?.groupValues?.get(1)
                    ?: Regex("""(\d{15,})""").find(location)?.groupValues?.get(1)
            }
            ?: return error("RESOLVE_FAILED", "未能从抖音链接提取视频 ID")
        val html = getText(
            "https://www.iesdouyin.com/share/video/$videoId/",
            mapOf("User-Agent" to MOBILE_UA),
        )
        val routerData = Regex("""window\._ROUTER_DATA\s*=\s*(\{.*?\})\s*</script>""", RegexOption.DOT_MATCHES_ALL)
            .find(html)?.groupValues?.get(1)
            ?: Regex("""_ROUTER_DATA\s*=\s*(\{.*)""").find(html)?.groupValues?.get(1)?.trimEnd(';')
            ?: return error("RESOLVE_FAILED", "抖音分享页未返回视频数据（可能已失效或需验证）")
        val item = findDouyinItem(JSONObject(routerData))
            ?: return error("RESOLVE_FAILED", "抖音分享页未包含视频信息")
        val desc = item.optString("desc")
        val playUrls = item.optJSONObject("video")?.optJSONObject("play_addr")
            ?.optJSONArray("url_list")
        var playUrl = (0 until (playUrls?.length() ?: 0))
            .mapNotNull { playUrls?.optString(it)?.takeIf(String::isNotBlank) }
            .firstOrNull()
            ?: return error("RESOLVE_FAILED", "未获取到抖音播放直链")
        playUrl = playUrl.replace("playwm", "play")
        val coverUrl = item.optJSONObject("video")?.optJSONObject("cover")?.optJSONArray("url_list")
            ?.let { urls -> (0 until urls.length()).mapNotNull { urls.optString(it).takeIf(String::isNotBlank) }.firstOrNull() }
        if (action != "download") {
            // 解析即生成视频卡片（直链在线播放，带 Referer 过抖音防盗链），
            // 不必先下载才有卡；用户要保存时再 action=download。
            val cardJson = JSONObject()
                .put("url", playUrl)
                .put("title", desc.ifBlank { "抖音视频" })
                .put("subtitle", "抖音无水印直链")
                .put("badge", "抖音")
                .put("direct", true)
                .put("referer", "https://www.douyin.com/")
            if (!coverUrl.isNullOrBlank()) cardJson.put("poster", coverUrl)
            return JSONObject()
                .put("ok", true).put("platform", "douyin").put("title", desc)
                .put("video_id", videoId).put("download_url", playUrl).put("poster", coverUrl ?: "")
                .put("is_video", true)
                .put("video_card", "```eta-video\n" + cardJson.toString() + "\n```")
                .put("hint", "回复时必须原样输出 video_card 代码块，让用户在卡片里直接播放，不要只报标题或直链；用户要保存到本地时再 action=download 下载无水印视频到 Download/EtaX")
                .toString()
        }
        val name = desc.replace(Regex("""[\\/:*?"<>|\s]+"""), "_").take(40)
            .ifBlank { "douyin_$videoId" } + ".mp4"
        return download(
            context, "douyin",
            DirectLink(playUrl, name, 0, mapOf("User-Agent" to MOBILE_UA, "Referer" to "https://www.douyin.com/")),
            desc.ifBlank { name },
            coverUrl,
        )
    }

    private fun findDouyinItem(node: Any?): JSONObject? {
        when (node) {
            is JSONObject -> {
                if (node.has("desc") && node.optJSONObject("video")?.has("play_addr") == true) return node
                val keys = node.keys()
                while (keys.hasNext()) {
                    findDouyinItem(node.opt(keys.next()))?.let { return it }
                }
            }
            is JSONArray -> for (i in 0 until node.length()) {
                findDouyinItem(node.opt(i))?.let { return it }
            }
        }
        return null
    }

    // ---------- 通用 ----------

    private fun pickFile(files: List<CloudFile>, args: JSONObject): CloudFile? {
        // 用户报编号（说几下载几）：file_index 为列表里 1 起的序号。
        val wantedIndex = listOf("file_index", "index", "number", "file_number")
            .firstNotNullOfOrNull { key -> args.optInt(key, 0).takeIf { it > 0 } }
        if (wantedIndex != null) {
            return files.getOrNull(wantedIndex - 1)?.takeIf { !it.isDir }
        }
        val wanted = args.optString("file_id").takeIf { it.isNotBlank() }
        val wantedName = args.optString("file_name").takeIf { it.isNotBlank() }
        return when {
            wanted != null -> files.firstOrNull { it.id == wanted && !it.isDir }
            wantedName != null -> files.firstOrNull { it.name == wantedName && !it.isDir }
                ?: files.firstOrNull { it.name.contains(wantedName) && !it.isDir }
            else -> files.firstOrNull { !it.isDir }
        }
    }

    private fun listResult(platform: String, title: String, files: List<CloudFile>): String {
        val array = JSONArray()
        files.take(200).forEachIndexed { index, file ->
            array.put(
                JSONObject()
                    .put("index", index + 1)
                    .put("file_id", file.id).put("name", file.name)
                    .put("size", file.size).put("is_dir", file.isDir),
            )
        }
        return JSONObject()
            .put("ok", true).put("platform", platform).put("title", title)
            .put("count", files.size).put("files", array)
            .put("hint", "回复用户时按 index 编号列出文件（1. 文件名），让用户报编号选择；用户说几号就传 action=download + file_index=几（同一 url/dir_id）；也可传 file_id；进目录传 dir_id=目录 file_id")
            .toString()
    }

    private fun download(context: Context, platform: String, link: DirectLink, displayTitle: String = link.filename, posterUrl: String? = null): String {
        require(link.url.startsWith("http")) { "直链无效" }
        val filename = link.filename.replace(Regex("""[\\/:*?"<>|]"""), "_").ifBlank { "download.bin" }
        val requestBuilder = Request.Builder().url(link.url).get()
        link.headers.forEach { (k, v) -> requestBuilder.header(k, v) }
        // 先亮进度（悬浮卡 + 通知），用户立刻知道已经开始下载，而不是下完才有消息。
        CloudDownloadProgress.start(context, filename, link.size)
        try {
            return downloadBody(context, platform, link, filename, displayTitle, posterUrl, requestBuilder)
        } catch (failure: Throwable) {
            CloudDownloadProgress.fail(context)
            throw failure
        }
    }

    private fun downloadBody(
        context: Context,
        platform: String,
        link: DirectLink,
        filename: String,
        displayTitle: String,
        posterUrl: String?,
        requestBuilder: Request.Builder,
    ): String {
        client.newCall(requestBuilder.build()).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("下载失败 HTTP ${response.code}")
            }
            val body = response.body ?: throw IllegalStateException("下载响应为空")
            val totalBytes = body.contentLength().takeIf { it > 0 } ?: link.size
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, filename)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/EtaX")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("无法创建下载文件")
            var written = 0L
            try {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        var lastReportAt = 0L
                        var lastReportBytes = 0L
                        var speed = 0L
                        CloudDownloadProgress.update(context, 0L, totalBytes, 0L)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            out.write(buffer, 0, read)
                            written += read
                            val now = System.currentTimeMillis()
                            // 节流上报：最多每 200ms 刷一次悬浮卡与通知，避免刷爆 UI。
                            if (now - lastReportAt >= 200) {
                                if (lastReportAt > 0) {
                                    val instant = (written - lastReportBytes) * 1000 / (now - lastReportAt)
                                    speed = if (speed == 0L) instant else (speed * 3 + instant) / 4
                                }
                                lastReportAt = now
                                lastReportBytes = written
                                CloudDownloadProgress.update(context, written, totalBytes, speed)
                            }
                        }
                    }
                } ?: throw IllegalStateException("无法写入下载文件")
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                context.contentResolver.update(uri, values, null, null)
            } catch (failure: Throwable) {
                context.contentResolver.delete(uri, null, null)
                throw failure
            }
            CloudDownloadProgress.finish(context, written)
            val result = JSONObject()
                .put("ok", true).put("platform", platform)
                .put("filename", filename).put("size", written)
                .put("path", "Download/EtaX/$filename")
                .put("uri", uri.toString())
            if (isVideoFilename(filename)) {
                val badge = when (platform) {
                    "douyin" -> "抖音"
                    "quark" -> "夸克网盘"
                    else -> "123 云盘"
                }
                val cardJson = JSONObject()
                    .put("url", uri.toString())
                    .put("title", displayTitle.ifBlank { filename })
                    .put("subtitle", "已下载到 Download/EtaX")
                    .put("badge", badge)
                if (!posterUrl.isNullOrBlank()) cardJson.put("poster", posterUrl)
                result.put("is_video", true)
                    .put("video_card", "```eta-video\n" + cardJson.toString() + "\n```")
                    .put("hint", "下载的是视频：回复时必须原样输出 video_card 代码块，让用户在卡片里直接播放，不要只报文件路径")
            }
            return result.toString()
        }
    }

    private fun isVideoFilename(filename: String): Boolean =
        listOf(".mp4", ".m4v", ".webm", ".mkv", ".mov", ".3gp")
            .any { filename.lowercase().endsWith(it) }

    private fun cookieHeaders(base: Map<String, String>, cookie: String?): Map<String, String> =
        if (cookie.isNullOrBlank()) base else base + ("Cookie" to cookie)

    /** 123 登录凭证是 Bearer token（localStorage authorToken），不是 Cookie。 */
    private fun pan123Headers(base: Map<String, String>, credential: String?): Map<String, String> =
        if (credential.isNullOrBlank()) base else base + ("Authorization" to credential)

    private fun getJson(url: String, headers: Map<String, String>): JSONObject =
        JSONObject(getText(url, headers))

    private fun getText(url: String, headers: Map<String, String>): String {
        val builder = Request.Builder().url(url).get()
        headers.forEach { (k, v) -> builder.header(k, v) }
        return client.newCall(builder.build()).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (body.isBlank()) throw IllegalStateException("响应为空 HTTP ${response.code}")
            body
        }
    }

    private fun postJson(url: String, body: String, headers: Map<String, String>): JSONObject {
        val builder = Request.Builder().url(url).post(body.toRequestBody(jsonType))
        headers.forEach { (k, v) -> builder.header(k, v) }
        return client.newCall(builder.build()).execute().use { response ->
            JSONObject(response.body?.string().orEmpty())
        }
    }

    private fun error(code: String, message: String): String =
        JSONObject().put("ok", false).put("code", code).put("message", message).toString()
}
