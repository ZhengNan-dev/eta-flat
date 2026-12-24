package io.github.mangi.eta.agent.cloud

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import dev.turbodl.core.DownloadRequest
import dev.turbodl.core.HttpVersionPolicy
import dev.turbodl.core.TaskState
import dev.turbodl.core.TurboClient
import dev.turbodl.core.TurboConfig
import com.yunget.app.data.download.ProviderDownloadPolicy
import com.yunget.app.data.network.BaiduApi
import com.yunget.app.data.network.Pan123Api
import com.yunget.app.data.network.QuarkApi
import com.yunget.app.data.repository.BaiduResolveRepository
import com.yunget.app.data.repository.Pan123ResolveRepository
import com.yunget.app.data.repository.QuarkResolveRepository
import com.yunget.app.data.repository.ShareResolveRepository
import dev.turbodl.nativebridge.NativeBridge
import dev.turbodl.nativebridge.NativeTransferClient
import io.github.mangi.eta.agent.model.provider.AgentHttpClient
import io.github.mangi.eta.config.Prefs
import java.io.File
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.CRC32
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * 内置网盘/短视频解析（夸克、123 云盘、百度网盘、抖音）。
 * 解析链路移植自 YunGet/YunX（AGPL-3.0，https://github.com/jiayuxuan123/YunGet）：
 * 夸克走游客取链（免登录，约 50MB 上限）、123 走分享列表 + 签名取链、抖音走分享页 _ROUTER_DATA；
 * 百度走 share/verify → xpan/share 列表，下载须登录后转存到临时目录再 locatedownload 取直链。
 * 下载内核为 YunGet 原项目同款 TurboDL（dev.turbodl.core，MIT，源码随仓 vendored，
 * 见 dev/turbodl/LICENSE-TurboDL.txt）：多连接分片、动态分段、断点续传、限流退避。
 */
internal object CloudResolveTools {
    private val client get() = AgentHttpClient.client

    /**
     * TurboDL 下载内核（进程内单例）。
     *
     * 只移植内核源码不够：YunGet 应用侧还会覆盖引擎默认调参。引擎默认开
     * 自适应并发 + 慢启动，网盘每连接限速时自适应会误判聚合封顶并一路降并发，
     * 社区实测关掉后 3MB/s → 40MB/s 级别（YunGet SettingsRepository 同款注释）。
     * 这里对齐 YunGet 应用侧默认：关自适应、关慢启动、强制分片走 HTTP/1.1
     * （h2 多路复用单 TCP 会把多连接塌缩成单连接速度）、连接预热开。
     *
     * 极致档（用户要求速度拉满）：YunGet 本体有原生引擎可开 512 连接，
     * JVM 内核上限 256，这里单任务上限抬到 128，具体每平台连接数见
     * connectionsFor（高于 YunGet 安全并发表，靠背压在 429/503 时自动减半兜底）。
     * 其余旋钮一并拉满：预热并行 4→16 起步即满速；每连接预分块 4→8
     * 增强慢连接工作窃取；分片下限 256KB→1MB、单块上限 16MB→32MB
     * 减少请求往返；读缓冲单连接 1MB→2MB、总预算 32MB→64MB；
     * 进度上报 200ms→500ms 降低回调与通知开销；停滞回收 30s→20s
     * 更快掐掉半死连接换节点；重试 3→5。
     */
    private val turboClient by lazy {
        TurboClient(
            TurboConfig(
                maxConnectionsPerTask = 64,
                maxConcurrentTasks = 1,
                maxRetries = 3,
                dynamicSegmentation = true,
                tailAssist = true,
                segmentsPerConnection = 4,
                minSegmentSize = 256L * 1024,
                blockSize = 16L * 1024 * 1024,
                forceHttp1 = true,
                httpVersionPolicy = HttpVersionPolicy.AUTO,
                warmUpConnections = true,
                warmUpMaxParallel = 4,
                slowStart = false,
                adaptiveConcurrency = false,
                backpressureConsecutiveFailures = 3,
                ioBufferSize = 1024 * 1024,
                ioBufferTotalBudgetBytes = 32 * 1024 * 1024,
                progressIntervalMs = 200,
                stallTimeoutMs = 30_000,
                skipProbeWhenSizeKnown = true,
                maxIdleConnections = 256,
            ),
        )
    }

    /**
     * 每平台连接数（极致档，高于 YunGet ProviderDownloadPolicy 安全并发表）：
     * 百度安全值 4，但 locatedownload 返回多条不同 CDN 直链作镜像分流，
     * 16 连接摊到最多 8 台 CDN、每台约 2 连接，不再是单 host 硬打；
     * 夸克/123 安全值 32，这里翻倍到 64；抖音直链 16→32。
     * 若某平台 CDN 对高并发回 429/503，背压（连续失败 3）会自动减半并发，
     * 不会像早期 16 连接单 CDN 那样被整任务限速到百 KB/s 级。
     */
    private fun connectionsFor(platform: String): Int =
        // YunGet ProviderDownloadPolicy 安全并发表：百度 4（严格限速）、夸克/123 各 32。
        // 极致档翻倍实测更慢（触发 CDN 限速），已收回安全档；速度靠原生引擎补。
        ProviderDownloadPolicy.safeConnectionCap(platform) ?: 16

    /**
     * 当前活跃的 TurboDL 任务 id。下载在工具线程同步等待，正常情况下同一时刻
     * 只会有一个；若上一个任务被用户中断而工具线程被放弃，TurboDL 任务本身
     * 还在引擎里跑（占唯一任务槽、占同一 stableKey 分片租约、写同一目标文件），
     * 新下载提交进去只会排队/撞租约，进度卡永远停在 0%。新下载开始前先把
     * 这种孤儿任务取消并等它收尾，再提交自己的。
     */
    @Volatile
    private var activeTurboTaskId: Long? = null

    private fun cancelOrphanTurboTask() {
        val previous = activeTurboTaskId ?: return
        val state = turboClient.progress.value[previous]?.state
        if (state == TaskState.COMPLETED || state == TaskState.FAILED || state == TaskState.CANCELED) {
            if (activeTurboTaskId == previous) activeTurboTaskId = null
            return
        }
        turboClient.cancel(previous)
        runBlocking {
            withTimeoutOrNull(10_000) { turboClient.awaitSettled(previous) }
        }
        if (activeTurboTaskId == previous) activeTurboTaskId = null
    }

    private val jsonType = "application/json; charset=utf-8".toMediaType()

    private const val QUARK_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "quark-cloud-drive/2.5.20 Chrome/100.0.4896.160 Electron/18.3.5.12-a038f7b798 Safari/537.36 Channel/pckk_other_ch"
    private const val QUARK_API = "https://drive-pc.quark.cn"
    private const val MOBILE_UA =
        "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 " +
            "(KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1"
    private const val BAIDU_UA_WEB =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
    private const val BAIDU_UA_NETDISK =
        "netdisk;13.15.4;piano;android-android;16;JSbridge4.4.0;jointBridge;1.1.0;"
    private const val BAIDU_APP_ID = "250528"
    private const val BAIDU_APP_VERSION = "13.15.4"
    private const val BAIDU_TEMP_DIR = "/EtaX临时转存"

    /**
     * 夸克游客态令牌 `__pugs`（未登录访问分享时由响应 Set-Cookie 下发，约 3 小时有效）。
     * 游客直链（dl-guest-*）必须回带与取链同响应的令牌，缺失/过期/与登录 Cookie 混杂
     * 都会被 CDN 回 HTTP 412。进程内缓存最新一份，取链请求也回带（与 YunGet 一致）。
     */
    @Volatile
    private var quarkGuestPugs: String? = null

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
        /** 同一文件的其他 CDN 直链（百度 locatedownload 一次返回多条），作镜像分流。 */
        val mirrors: List<String> = emptyList(),
    )

    fun execute(context: Context, args: JSONObject): String {
        if (!Prefs.isEnabled(Prefs.Keys.AGENT_CLOUD_RESOLVE_ENABLED)) {
            return error("CLOUD_RESOLVE_DISABLED", "云盘解析已在设置-云盘解析中关闭")
        }
        val action = args.optString("action", "resolve").lowercase()
        val text = args.optString("url").ifBlank { args.optString("text") }
        require(text.isNotBlank()) { "缺少 url" }
        val password = args.optString("password").takeIf { it.isNotBlank() }
        val platform = detect(text) ?: return error("UNSUPPORTED_LINK", "未识别为夸克/123/百度/抖音链接")
        if (platform != "douyin") {
            // YunGet 三件套内置：解析直接调用 YunGet :core 仓库（夸克/123/百度统一接口），
            // 登录态用 Eta 现有云盘登录凭证。核心链失败时回退到下方手写移植链兜底，
            // 不让单点解析差异把原本能用的平台弄坏。
            runCatching { coreResolve(context, platform, action, text, password, args) }
                .getOrElse { failure ->
                    if (failure is IllegalStateException &&
                        failure.message.orEmpty().contains("HTTP 412")
                    ) throw failure
                    null
                }?.let { return it }
        }
        return when (platform) {
            "douyin" -> douyin(context, action, text)
            "quark" -> quark(context, action, text, password, args)
            "baidu" -> baidu(context, action, text, password, args)
            else -> pan123(context, action, text, password, args)
        }
    }


    // ---------- YunGet :core 直调（解析内核内置） ----------

    private fun coreRepository(platform: String, credential: String): ShareResolveRepository =
        when (platform) {
            "quark" -> QuarkResolveRepository(QuarkApi())
            "baidu" -> BaiduResolveRepository(BaiduApi())
            else -> Pan123ResolveRepository(Pan123Api()) { credential.ifBlank { null } }
        }

    private fun coreResolve(
        context: Context,
        platform: String,
        action: String,
        text: String,
        password: String?,
        args: JSONObject,
    ): String {
        val stored = CloudAccountStore.cookie(context, platform).orEmpty()
        // 123 在 Eta 存的是 "Bearer xxx"，YunGet core 要裸 token（内部自己拼 Bearer）。
        val credential = if (platform == "pan123") stored.removePrefix("Bearer ").trim() else stored
        val repo = coreRepository(platform, credential)
        val pwd = extractPassword(text, password)
        return runBlocking {
            val session = repo.createSession(text, pwd, credential).getOrThrow()
            val dirId = args.optString("dir_id", "0").ifBlank { "0" }
            val shareFiles = repo.listFiles(session, dirId, credential).getOrThrow()
            val files = shareFiles.map { file ->
                CloudFile(
                    id = file.fid,
                    name = file.fname,
                    size = file.fsize,
                    isDir = file.isdir,
                    token = file.fidToken,
                    parentId = file.pdirFid,
                )
            }
            if (action != "download") {
                return@runBlocking listResult(platform, session.title, files)
            }
            val picked = pickFile(files, args)
                ?: throw IllegalStateException("没有可下载的文件，先 resolve 查看列表")
            val shareFile = shareFiles.first { it.fid == picked.id }
            val linkResult = when {
                platform == "quark" && credential.isBlank() ->
                    repo.getGuestShareDownloadLink(session, shareFile)
                platform == "quark" ->
                    repo.getShareDownloadLinkWithoutSave(session, shareFile, credential)
                        .recoverCatching {
                            repo.getShareDownloadLink(session, shareFile, credential).getOrThrow()
                        }
                else -> repo.getShareDownloadLink(session, shareFile, credential)
            }
            val coreLink = linkResult.getOrThrow()
            val headers = coreLink.headers.toMutableMap()
            if (coreLink.guestCookie.isNotBlank()) {
                headers["Cookie"] = mergeCookies(headers["Cookie"], coreLink.guestCookie)
            }
            if (platform == "baidu") {
                // 百度 appall 直链需 BDUSS + 手机 UA 才满速（YunGet 同款）。
                if (credential.isNotBlank()) headers.putIfAbsent("Cookie", credential)
                headers.putIfAbsent("User-Agent", BAIDU_UA_NETDISK)
            }
            if (platform == "quark") headers.putIfAbsent("User-Agent", QUARK_UA)
            val direct = DirectLink(
                url = coreLink.downloadUrl,
                filename = coreLink.filename.ifBlank { picked.name },
                size = coreLink.size.takeIf { it > 0 } ?: picked.size,
                headers = headers,
            )
            try {
                download(context, platform, direct, session.title.ifBlank { picked.name })
            } finally {
                coreLink.cleanupDirFid?.let { dir ->
                    runCatching { repo.cleanupTempDir(dir, credential) }
                }
            }
        }
    }

    // ---------- TurboDL 原生引擎（下载内核内置） ----------

    @Volatile
    private var nativeClient: NativeTransferClient? = null

    private fun nativeEngine(context: Context): NativeTransferClient? {
        nativeClient?.let { return it }
        return synchronized(this) {
            nativeClient ?: runCatching {
                NativeBridge.loadPackaged()
                NativeTransferClient(
                    checkpointDirectory = File(context.filesDir, "native-checkpoints")
                        .apply { mkdirs() },
                    maxTasks = 1,
                    maxConnections = 64,
                    // 与 YunGet 一致：64MiB 缓冲预算支撑高并发大窗异步写盘。
                    bufferBudgetBytes = 64L * 1024 * 1024,
                )
            }.getOrNull()?.also { nativeClient = it }
        }
    }

    /**
     * 原生引擎优先下载：成功返回 true；引擎不可用/停滞/失败返回 false，
     * 由调用方回退 JVM 内核。夸克 412 直接抛出，交给上层换游客链路重试，
     * 不被回退掩盖。调参对齐 YunGet 应用侧：安全并发、HTTP/1.1 分片、
     * 关自适应与慢启动、请求窗 = blockSize。
     */
    private fun downloadNative(
        context: Context,
        platform: String,
        link: DirectLink,
        filename: String,
        destination: File,
    ): Boolean {
        val engine = nativeEngine(context) ?: return false
        val connections = connectionsFor(platform)
        val taskId = runCatching {
            engine.submitHttp(
                source = NativeTransferClient.HttpSource(link.url, link.headers),
                destination = destination,
                stableKey = "eta-$platform-${filename.hashCode()}-${link.size}",
                knownSize = link.size.takeIf { it > 0 },
                policy = NativeTransferClient.Policy(
                    connections = connections,
                    requestWindowBytes = 16L * 1024 * 1024,
                    retries = 3,
                    maxConnectionsPerHost = connections,
                    cooldownGroup = runCatching {
                        java.net.URI(link.url).host.orEmpty()
                    }.getOrDefault(""),
                    connectTimeoutMs = 15_000,
                    readTimeoutMs = 30_000,
                ),
                network = NativeTransferClient.Network(
                    httpVersion = if (connections > 1) 1 else 0,
                    autoConcurrency = false,
                    slowStart = false,
                ),
            )
        }.getOrElse { return false }
        var lastBytes = 0L
        var lastProgressAt = System.currentTimeMillis()
        var lastSampleAt = lastProgressAt
        var lastSampleBytes = 0L
        try {
            while (true) {
                if (Thread.currentThread().isInterrupted) {
                    runCatching { engine.cancel(taskId) }
                    throw InterruptedException("下载已中断")
                }
                val snapshot = runCatching { engine.query(taskId) }.getOrNull()
                    ?: return false
                val now = System.currentTimeMillis()
                if (snapshot.downloadedBytes > lastBytes) {
                    lastBytes = snapshot.downloadedBytes
                    lastProgressAt = now
                }
                val elapsed = (now - lastSampleAt).coerceAtLeast(1)
                val speed = (snapshot.downloadedBytes - lastSampleBytes) * 1000 / elapsed
                if (now - lastSampleAt >= 500) {
                    lastSampleAt = now
                    lastSampleBytes = snapshot.downloadedBytes
                    CloudDownloadProgress.update(
                        context,
                        snapshot.downloadedBytes,
                        snapshot.totalBytes.takeIf { it > 0 } ?: link.size,
                        speed.coerceAtLeast(0),
                    )
                }
                when (snapshot.state) {
                    NativeTransferClient.COMPLETED -> {
                        runCatching { engine.forget(taskId) }
                        return destination.isFile && destination.length() > 0
                    }
                    NativeTransferClient.FAILED, NativeTransferClient.CANCELLED -> {
                        runCatching { engine.forget(taskId) }
                        if (snapshot.httpStatus == 412 ||
                            snapshot.message.contains("412")
                        ) {
                            throw IllegalStateException(
                                "下载失败 HTTP 412 ${snapshot.message}",
                            )
                        }
                        return false
                    }
                }
                // 停滞看门狗：30 秒无字节进展（校验阶段除外）取消原生任务回退 JVM。
                if (snapshot.state != NativeTransferClient.VERIFYING &&
                    now - lastProgressAt > 30_000
                ) {
                    runCatching { engine.cancel(taskId) }
                    return false
                }
                Thread.sleep(250)
            }
        } catch (interrupted: InterruptedException) {
            throw interrupted
        }
    }

    private fun detect(text: String): String? = when {
        Regex("""pan\.quark\.cn/s/[A-Za-z0-9]+""", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "quark"
        Regex("""123(?:pan|\d+)\.(?:com|cn)/(?:s/|123pan/)""", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "pan123"
        Regex("""(?:pan|yun)\.baidu\.com/(?:s/|share/init)""", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "baidu"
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
            onSetCookies = { captureQuarkPugs(it) },
        )
        checkQuark(tokenJson, "获取分享凭证失败（提取码可能不对）")
        val data = tokenJson.optJSONObject("data") ?: return error("RESOLVE_FAILED", "未获取到分享凭证")
        val stoken = data.optString("stoken")
        val title = data.optString("title")
        val dirId = args.optString("dir_id", "0").ifBlank { "0" }
        val files = quarkList(shareId, stoken, dirId, cookie)
        if (action != "download") return listResult("quark", title, files)
        val file = pickFile(files, args) ?: return error("FILE_NOT_FOUND", "没有可下载的文件，先 resolve 查看列表")
        val displayTitle = title.ifBlank { file.name }
        val link = quarkGuestLink(shareId, stoken, file, cookie)
        return try {
            download(context, "quark", link, displayTitle, reportFailure = false)
        } catch (failure: IllegalStateException) {
            if (!failure.message.orEmpty().contains("HTTP 412")) {
                CloudDownloadProgress.fail(context)
                throw failure
            }
            if (file.size > 55L * 1024 * 1024) {
                // 超出游客上限的大文件换游客链路也下不了，多半是登录状态失效。
                CloudDownloadProgress.fail(context)
                throw IllegalStateException(
                    "夸克下载被服务器拒绝（HTTP 412）：登录状态可能已失效，" +
                        "请在设置-云盘解析重新登录夸克后再试",
                )
            }
            // CDN 412 = 直链绑定的 Cookie 组合被拒（登录 Cookie 与游客 __pugs 混杂、
            // 令牌过期或重复旧值）。丢弃缓存令牌，按 YunGet 游客链路只带本次
            // 取链新下发的 __pugs 重新取链重试一次，不再混入登录 Cookie。
            quarkGuestPugs = null
            try {
                val guestLink = quarkGuestLink(shareId, stoken, file, cookie = null, guestOnly = true)
                download(context, "quark", guestLink, displayTitle)
            } catch (retryFailure: IllegalStateException) {
                if (retryFailure.message.orEmpty().contains("HTTP 412")) {
                    throw IllegalStateException(
                        "夸克下载被服务器拒绝（HTTP 412）：游客令牌或登录状态已失效，" +
                            "请在设置-云盘解析重新登录夸克后再试，或稍等几分钟重试",
                    )
                }
                throw retryFailure
            }
        }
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
                onSetCookies = { captureQuarkPugs(it) },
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

    private fun quarkGuestLink(
        shareId: String,
        stoken: String,
        file: CloudFile,
        cookie: String?,
        guestOnly: Boolean = false,
    ): DirectLink {
        val body = JSONObject()
            .put("fids", JSONArray().put(file.id))
            .put("fids_token", JSONArray().put(file.token))
            .put("pwd_id", shareId)
            .put("stoken", stoken)
            .put("speedup_session", "")
            .put("token", "")
            .toString()
        // 游客链路只回带缓存的游客令牌；登录链路合并登录 Cookie 与最新令牌，
        // 同名 Cookie 去重且新值胜出，避免存量 Cookie 里的旧 __pugs 抢先被 CDN 读到。
        val requestCookie = if (guestOnly) {
            mergeCookies(quarkGuestPugs)
        } else {
            mergeCookies(cookie, quarkGuestPugs)
        }
        val request = Request.Builder()
            .url("$QUARK_API/1/clouddrive/file/download?pr=ucpro&fr=pc&sys=win32&ve=3.23.2")
            .header("User-Agent", QUARK_UA)
            .apply { if (requestCookie.isNotBlank()) header("Cookie", requestCookie) }
            .post(body.toRequestBody(jsonType))
            .build()
        client.newCall(request).execute().use { response ->
            // 本次响应新下发的 __pugs 与本次直链绑定；没下发时回退到缓存的最新一份，
            // 不能让下载请求裸奔（缺令牌 CDN 直接 412）。
            val pugs = captureQuarkPugs(response.headers("Set-Cookie")) ?: quarkGuestPugs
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
            val downloadCookie = if (guestOnly) mergeCookies(pugs) else mergeCookies(cookie, pugs)
            if (downloadCookie.isNotBlank()) headers["Cookie"] = downloadCookie
            return DirectLink(
                url = item.optString("download_url"),
                filename = item.optString("file_name").ifBlank { file.name },
                size = item.optLong("size", file.size),
                headers = headers,
            )
        }
    }

    /** 从响应 Set-Cookie 捕获游客令牌并刷新缓存；没有新令牌时返回 null。 */
    private fun captureQuarkPugs(setCookies: List<String>): String? {
        val pugs = setCookies.asSequence()
            .map { it.substringBefore(';').trim() }
            .firstOrNull { it.startsWith("__pugs=") && it.length > "__pugs=".length }
        if (pugs != null) quarkGuestPugs = pugs
        return pugs
    }

    /** 合并多份 Cookie 串：同名只保留最后一份（新值胜出），空串不产生空 Cookie 头。 */
    private fun mergeCookies(vararg parts: String?): String {
        val merged = LinkedHashMap<String, String>()
        for (part in parts) {
            if (part.isNullOrBlank()) continue
            for (pair in part.split(';')) {
                val trimmed = pair.trim()
                val name = trimmed.substringBefore('=').trim()
                if (name.isNotEmpty() && trimmed.contains('=')) merged[name] = trimmed
            }
        }
        return merged.values.joinToString("; ")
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

    // ---------- 百度网盘 ----------

    private data class BaiduShare(
        val title: String,
        val shareId: String,
        val uk: String,
        val files: List<CloudFile>,
    )

    private fun baidu(context: Context, action: String, text: String, password: String?, args: JSONObject): String {
        val surl = baiduSurl(text) ?: return error("INVALID_LINK", "百度链接缺少分享 ID")
        val pwd = extractPassword(text, password) ?: ""
        val cookie = CloudAccountStore.cookie(context, "baidu").orEmpty()
        // 目录导航用分享内路径作 dir_id（根目录 "/"），与夸克/123 的数字 id 区分。
        val dir = args.optString("dir_id").takeIf { it.startsWith("/") } ?: "/"
        val sekey = if (pwd.isNotBlank()) baiduVerify(surl, pwd, cookie) else ""
        val share = baiduList(surl, sekey, dir, cookie)
        if (action != "download") return listResult("baidu", share.title, share.files)
        val file = pickFile(share.files, args) ?: return error("FILE_NOT_FOUND", "没有可下载的文件，先 resolve 查看列表")
        if (cookie.isBlank()) {
            return error(
                "LOGIN_REQUIRED",
                "百度网盘下载需要先登录：请在设置-云盘解析登录百度网盘后重试（列表解析不需要登录）",
            )
        }
        // 百度没有游客直链：先转存到自己网盘的临时目录，再取直链下载，下完清理转存文件。
        baiduCreateDir(BAIDU_TEMP_DIR, cookie)
        val transferred = baiduTransfer(share.shareId, share.uk, sekey, file.id, BAIDU_TEMP_DIR, cookie)
        try {
            val urls = baiduLocateDownload(transferred.second, transferred.first, cookie)
            val link = DirectLink(
                url = urls.first(),
                mirrors = urls.drop(1),
                filename = file.name,
                size = file.size,
                headers = mapOf(
                    "User-Agent" to BAIDU_UA_NETDISK,
                    "Referer" to "https://pan.baidu.com/",
                    "Cookie" to cookie,
                ),
            )
            return download(context, "baidu", link, share.title.ifBlank { file.name })
        } finally {
            runCatching { baiduDelete(transferred.second, cookie) }
        }
    }

    private fun baiduSurl(text: String): String? {
        Regex("""(?:pan|yun)\.baidu\.com/s/([A-Za-z0-9_-]+)""", RegexOption.IGNORE_CASE)
            .find(text)?.groupValues?.get(1)?.let { sid ->
                return if (sid.startsWith("1") && sid.length > 1) sid.substring(1) else sid
            }
        Regex("""[?&]surl=([A-Za-z0-9_-]+)""").find(text)?.groupValues?.get(1)?.let { sid ->
            return if (sid.startsWith("1") && sid.length > 22) sid.substring(1) else sid
        }
        return null
    }

    /** 验证提取码，返回 randsk（直接作为 sekey/BDCLND 使用）。 */
    private fun baiduVerify(surl: String, pwd: String, cookie: String): String {
        val body = "pwd=${URLEncoder.encode(pwd, "UTF-8")}&vcode_str=&vcode="
        val request = Request.Builder()
            .url("https://pan.baidu.com/share/verify?surl=$surl")
            .header("Cookie", cookie)
            .header("User-Agent", BAIDU_UA_WEB)
            .header("Referer", "https://pan.baidu.com/s/1$surl")
            .header("Content-Type", "application/x-www-form-urlencoded")
            .post(body.toRequestBody("application/x-www-form-urlencoded".toMediaType()))
            .build()
        val json = baiduJson(request)
        checkBaidu(json, "验证提取码失败")
        return json.optString("randsk").takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("未返回分享密钥")
    }

    private fun baiduList(surl: String, sekey: String, dir: String, cookie: String): BaiduShare {
        val files = mutableListOf<CloudFile>()
        var title = ""
        var shareId = ""
        var uk = ""
        var page = 1
        while (page <= 20) {
            val isRoot = dir == "/"
            val url = "https://pan.baidu.com/rest/2.0/xpan/share?method=list" +
                "&shorturl=$surl&page=$page&num=100&root=${if (isRoot) 1 else 0}" +
                "&dir=${URLEncoder.encode(dir, "UTF-8")}" +
                if (sekey.isNotBlank()) "&sekey=$sekey" else ""
            val request = Request.Builder()
                .url(url)
                .header("Cookie", baiduShareCookie(cookie, sekey))
                .header("User-Agent", BAIDU_UA_WEB)
                .header("Referer", "https://pan.baidu.com/s/1$surl")
                .get()
                .build()
            val json = baiduJson(request)
            val errno = json.optInt("errno")
            if (errno != 0) {
                if (sekey.isBlank()) {
                    throw IllegalStateException(
                        if (errno == -6) "该分享需要提取码，或需要登录百度网盘（errno=$errno）"
                        else "该分享需要提取码（errno=$errno）",
                    )
                }
                checkBaidu(json, "获取分享文件列表失败")
            }
            title = json.optString("title").ifBlank { title }
            shareId = json.optString("share_id").ifBlank { shareId }
            uk = json.optString("uk").ifBlank { uk }
            val array = json.optJSONArray("list") ?: JSONArray()
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val isDir = item.optString("isdir") == "1"
                val path = item.optString("path")
                files += CloudFile(
                    // 目录用 path 作 id（导航传参），文件用 fs_id（转存传参）。
                    id = if (isDir) path else item.optString("fs_id"),
                    name = item.optString("server_filename"),
                    size = item.optLong("size"),
                    isDir = isDir,
                    parentId = path,
                )
            }
            if (array.length() < 100) break
            page++
        }
        return BaiduShare(title, shareId, uk, files)
    }

    private fun baiduBdstoken(cookie: String): String {
        val fields = URLEncoder.encode("""["bdstoken"]""", "UTF-8")
        val request = Request.Builder()
            .url("https://pan.baidu.com/api/gettemplatevariable?clienttype=0&app_id=$BAIDU_APP_ID&web=1&fields=$fields")
            .header("Cookie", cookie)
            .header("User-Agent", BAIDU_UA_WEB)
            .get()
            .build()
        val json = baiduJson(request)
        checkBaidu(json, "获取 bdstoken 失败，请重新登录百度网盘")
        return json.optJSONObject("result")?.optString("bdstoken")?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("获取 bdstoken 失败，请重新登录百度网盘")
    }

    private fun baiduCreateDir(path: String, cookie: String) {
        val bdstoken = baiduBdstoken(cookie)
        val body = "path=${URLEncoder.encode(path, "UTF-8")}&isdir=1&size&block_list=%5B%5D&method=post&dataType=json"
        val request = Request.Builder()
            .url(
                "https://pan.baidu.com/api/create?a=commit&channel=chunlei&web=1" +
                    "&app_id=$BAIDU_APP_ID&clienttype=0&bdstoken=$bdstoken",
            )
            .header("Cookie", cookie)
            .header("User-Agent", BAIDU_UA_NETDISK)
            .header("Referer", "https://yun.baidu.com/disk/main")
            .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            .post(body.toRequestBody("application/x-www-form-urlencoded".toMediaType()))
            .build()
        // 目录已存在时 errno 非 0，忽略即可，转存会验证目录可用性。
        runCatching { baiduJson(request) }
    }

    /** 转存分享文件到临时目录，返回新 fs_id 与新路径。 */
    private fun baiduTransfer(
        shareId: String,
        uk: String,
        sekey: String,
        fsId: String,
        toDir: String,
        cookie: String,
    ): Pair<String, String> {
        val bdstoken = baiduBdstoken(cookie)
        val url = "https://pan.baidu.com/share/transfer?shareid=$shareId&from=$uk" +
            "&channel=chunlei&sekey=$sekey&ondup=newcopy&web=1&app_id=$BAIDU_APP_ID" +
            "&bdstoken=$bdstoken&clienttype=0"
        val body = "fsidlist=%5B%22$fsId%22%5D&path=${URLEncoder.encode(toDir, "UTF-8")}"
        val request = Request.Builder()
            .url(url)
            .header("Cookie", baiduShareCookie(cookie, sekey))
            .header("User-Agent", BAIDU_UA_WEB)
            .header("Origin", "https://pan.baidu.com")
            .header("Referer", "https://pan.baidu.com/s/")
            .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            .post(body.toRequestBody("application/x-www-form-urlencoded".toMediaType()))
            .build()
        val json = baiduJson(request)
        checkBaidu(json, "转存失败")
        val first = json.optJSONObject("extra")?.optJSONArray("list")?.optJSONObject(0)
        val newFsId = first?.optString("to_fs_id")?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("转存失败：未返回新文件")
        val newPath = first?.optString("to")?.takeIf { it.isNotBlank() } ?: "$toDir/"
        return newFsId to newPath
    }

    private fun baiduDelete(path: String, cookie: String) {
        val bdstoken = baiduBdstoken(cookie)
        val body = "filelist=${URLEncoder.encode("""["$path"]""", "UTF-8")}"
        val request = Request.Builder()
            .url(
                "https://pan.baidu.com/api/filemanager?async=2&onnest=fail&opera=delete" +
                    "&bdstoken=$bdstoken&newVerify=1&clienttype=0&app_id=$BAIDU_APP_ID&web=1",
            )
            .header("Cookie", cookie)
            .header("User-Agent", BAIDU_UA_NETDISK)
            .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            .post(body.toRequestBody("application/x-www-form-urlencoded".toMediaType()))
            .build()
        baiduJson(request)
    }

    /**
     * 取下载直链（YunGet 三级链路）：预览动态签名 locatedownload → 普通 locatedownload → filemetas dlink。
     * locatedownload 一次返回多条不同 CDN 节点的直链，全部保留作 TurboDL 镜像池分流：
     * 分片摊到多台 CDN，每台只承受少量连接，避免单 host 被严格限速。
     */
    private fun baiduLocateDownload(path: String, fsId: String, cookie: String): List<String> {
        val bduss = baiduCookieValue(cookie, "BDUSS").orEmpty()
        if (bduss.isBlank()) throw IllegalStateException("请先在设置-云盘解析登录百度网盘")
        val deviceId = md5Hex("yunx|$bduss").uppercase() + "|0"
        val baseParams = linkedMapOf(
            "devuid" to deviceId,
            "cuid" to deviceId,
            "freeisp" to "0",
            "queryfree" to "2",
            "apn_id" to "0_0",
            "app_id" to BAIDU_APP_ID,
            "clienttype" to "1",
            "version" to BAIDU_APP_VERSION,
            "channel" to "",
            "bdstoken" to md5Hex(bduss),
        )
        val vipType = runCatching {
            baiduAppGet("https://pan.baidu.com/rest/2.0/xpan/nas", baseParams + ("method" to "uinfo"), cookie)
                .optString("vip_type").takeIf { it in setOf("0", "1", "2") }.orEmpty()
        }.getOrDefault("")
        var lastError: Throwable? = null
        if (path.startsWith("/")) {
            runCatching {
                val extra = baiduPreviewParams(bduss, deviceId, baseParams, vipType, cookie)
                baiduLocateOnce(path, baseParams, extra, cookie)
            }.onSuccess { return it }.onFailure { lastError = it }
            runCatching {
                val extra = if (vipType.isNotEmpty()) mapOf("vip" to vipType) else emptyMap()
                baiduLocateOnce(path, baseParams, extra, cookie)
            }.onSuccess { return it }.onFailure { lastError = it }
        }
        if (fsId.matches(Regex("""^\d{1,32}$"""))) {
            runCatching { baiduFileMetasDlink(fsId, cookie) }
                .onSuccess { return listOf(it) }.onFailure { lastError = it }
        }
        throw IllegalStateException(lastError?.message ?: "获取百度下载链接失败，请稍后重试")
    }

    private fun baiduPreviewParams(
        bduss: String,
        deviceId: String,
        baseParams: Map<String, String>,
        vipType: String,
        cookie: String,
    ): Map<String, String> {
        val identityForm = linkedMapOf(
            "bduss" to bduss,
            "client" to "android",
            "tpl" to "netdisk",
            "appid" to "1",
            "app_version" to BAIDU_APP_VERSION,
            "sdk_version" to "9.0.0.0.3",
            "sdkversion" to "9.0.0.0.3",
            "clientid" to deviceId,
            "cuid" to deviceId,
        )
        identityForm["sig"] = md5Hex("${baiduSortedForm(identityForm)}&sign_key=0c2d71b9d3aee3947c59a7480df05e85")
        val sapiRequest = Request.Builder()
            .url("https://passport.baidu.com/v2/sapi/center/getuinfo")
            .header("Cookie", cookie)
            .header("User-Agent", "tpl:netdisk;android_sapi_v9.0.0.0.3")
            .header("Content-Type", "application/x-www-form-urlencoded; charset=utf-8")
            .post(baiduSortedForm(identityForm).toRequestBody("application/x-www-form-urlencoded".toMediaType()))
            .build()
        val identity = baiduJson(sapiRequest)
        val uid = identity.optString("uid").ifBlank { identity.optString("userid") }
        if (!uid.matches(Regex("""^\d{1,32}$"""))) {
            throw IllegalStateException("百度预览会话不可用（无有效 uid）")
        }
        val channel = "android_16_piano_bd-netdisk_1"
        val reportQuery = LinkedHashMap(baseParams).apply {
            put("channel", channel)
            put("action", "ANDROID_ACTIVE_FRONTDESK")
            put("timestamp", System.currentTimeMillis().toString())
            if (vipType.isNotEmpty()) put("vip", vipType)
        }
        val activation = baiduAppGet("https://pan.baidu.com/api/report/user", reportQuery, cookie)
        val encodedUinfo = activation.optString("uinfo")
        if (encodedUinfo.isBlank() || encodedUinfo.length > 4096) {
            throw IllegalStateException("百度预览会话不可用（缺少 uinfo）")
        }
        val secret = String(
            rc4(uid.toByteArray(Charsets.UTF_8), java.util.Base64.getDecoder().decode(encodedUinfo)),
            Charsets.UTF_8,
        )
        if (secret.isBlank()) throw IllegalStateException("百度预览会话不可用（uinfo 解密为空）")
        val stamp = (System.currentTimeMillis() / 1000L).toString()
        val rand = sha1Hex("${sha1Hex(bduss)}$uid$secret$stamp$deviceId")
        return buildMap {
            put("channel", channel)
            put("time", stamp)
            put("rand", rand)
            put("use", "1")
            if (vipType.isNotEmpty()) put("vip", vipType)
        }
    }

    private fun baiduLocateOnce(
        path: String,
        baseParams: Map<String, String>,
        extra: Map<String, String>,
        cookie: String,
    ): List<String> {
        val query = LinkedHashMap(baseParams).apply {
            put("method", "locatedownload")
            put("ver", "2.0")
            put("check_blue", "1")
            put("esl", "1")
            put("dtype", "0")
            put("ehps", "1")
            put("path", path)
            putAll(extra)
        }
        val json = baiduAppGet("https://d.pcs.baidu.com/rest/2.0/pcs/file", query, cookie, allowMissingCode = true)
        val urls = json.optJSONArray("urls")
        val https = mutableListOf<String>()
        val http = mutableListOf<String>()
        if (urls != null) {
            for (i in 0 until urls.length()) {
                val item = urls.optJSONObject(i) ?: continue
                if (item.has("encrypt") && item.optInt("encrypt", 0) != 0) continue
                val url = item.optString("url")
                if (!isBaiduDownloadUrl(url)) continue
                if (url.startsWith("https://", ignoreCase = true)) https += url else http += url
            }
        }
        // https 优先作主链，其余全部作镜像；去重并限量，避免镜像池过大拖慢冷启动实测。
        val all = (https + http).distinct().take(8)
        return all.ifEmpty { throw IllegalStateException("未返回可用百度下载链接") }
    }

    private fun baiduFileMetasDlink(fsId: String, cookie: String): String {
        val bdstoken = baiduBdstoken(cookie)
        val fsids = URLEncoder.encode("""["$fsId"]""", "UTF-8")
        val request = Request.Builder()
            .url(
                "https://pan.baidu.com/api/filemetas?dlink=1&fsids=$fsids&bdstoken=$bdstoken" +
                    "&clienttype=0&app_id=$BAIDU_APP_ID&web=1",
            )
            .header("Cookie", cookie)
            .header("User-Agent", BAIDU_UA_WEB)
            .get()
            .build()
        val json = baiduJson(request)
        checkBaidu(json, "获取下载链接失败")
        return json.optJSONArray("info")?.optJSONObject(0)?.optString("dlink")?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("未返回下载链接")
    }

    private fun baiduAppGet(
        endpoint: String,
        query: Map<String, String>,
        cookie: String,
        allowMissingCode: Boolean = false,
    ): JSONObject {
        val url = if (query.isEmpty()) endpoint else "$endpoint?${baiduSortedForm(query)}"
        val request = Request.Builder()
            .url(url)
            .header("Cookie", cookie)
            .header("User-Agent", BAIDU_UA_NETDISK)
            .get()
            .build()
        val json = baiduJson(request)
        val rawCode = when {
            json.has("errno") && !json.isNull("errno") -> json.optInt("errno", Int.MIN_VALUE)
            json.has("error_code") && !json.isNull("error_code") -> json.optInt("error_code", Int.MIN_VALUE)
            else -> null
        }
        if (rawCode == null && !allowMissingCode) throw IllegalStateException("百度接口响应缺少状态码")
        if (rawCode != null && rawCode != 0) checkBaidu(json, "获取高速下载链接失败")
        return json
    }

    private fun baiduJson(request: Request): JSONObject =
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            runCatching { JSONObject(body) }.getOrElse {
                throw IllegalStateException("百度接口响应解析失败（HTTP ${response.code}）")
            }
        }

    private fun checkBaidu(json: JSONObject, fallback: String) {
        val errno = json.optInt("errno")
        if (errno == 0) return
        val serverMsg = listOf("err_msg", "show_msg", "errmsg")
            .firstNotNullOfOrNull { key -> json.optString(key).takeIf { it.isNotBlank() && it != "null" } }
        val hint = when (errno) {
            -6 -> "登录已失效，请在设置-云盘解析重新登录百度网盘"
            -12 -> "提取码错误"
            12 -> "批量转存受限或目标位置已存在同名文件"
            8888 -> "百度接口触发校验限制，请稍后重试或重新登录"
            9013 -> "账号可能触发百度风控限制，请前往官方客户端验证或更换账号"
            31066 -> "文件不存在或分享已失效"
            else -> null
        }
        throw IllegalStateException(
            when {
                serverMsg != null && hint != null && !serverMsg.contains(hint) -> "$serverMsg（errno=$errno，$hint）"
                serverMsg != null -> "$serverMsg（errno=$errno）"
                hint != null -> "$fallback（errno=$errno，$hint）"
                else -> "$fallback（errno=$errno）"
            },
        )
    }

    /** 子目录/转存必须带本次分享的 BDCLND（= verify 的 randsk），旧分享残留的要替换掉。 */
    private fun baiduShareCookie(cookie: String, sekey: String): String {
        val cleaned = cookie.split(';')
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("BDCLND=", ignoreCase = true) }
        val parts = if (sekey.isNotBlank()) cleaned + "BDCLND=$sekey" else cleaned
        return parts.joinToString("; ")
    }

    private fun baiduCookieValue(cookie: String, name: String): String? =
        Regex("(?:^|;\\s*)" + Regex.escape(name) + "=([^;]+)")
            .find(cookie)?.groupValues?.getOrNull(1)?.trim()

    private fun baiduSortedForm(data: Map<String, String>): String =
        data.keys.sorted().joinToString("&") { key ->
            val encodedKey = URLEncoder.encode(key, "UTF-8").replace("+", "%20").replace("%7E", "~")
            val encodedVal = URLEncoder.encode(data[key].orEmpty(), "UTF-8").replace("+", "%20").replace("%7E", "~")
            "$encodedKey=$encodedVal"
        }

    private fun isBaiduDownloadUrl(value: String): Boolean {
        val uri = runCatching { java.net.URI(value) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        if (scheme != "https" && scheme != "http") return false
        if (!uri.userInfo.isNullOrEmpty() || !uri.fragment.isNullOrEmpty()) return false
        val host = uri.host?.lowercase() ?: return false
        return host == "baidu.com" || host.endsWith(".baidu.com") ||
            host == "baidupcs.com" || host.endsWith(".baidupcs.com") ||
            host == "baidubce.com" || host.endsWith(".baidubce.com")
    }

    private fun md5Hex(text: String): String =
        MessageDigest.getInstance("MD5").digest(text.toByteArray())
            .joinToString("") { "%02x".format(it) }

    private fun sha1Hex(text: String): String =
        MessageDigest.getInstance("SHA-1").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun rc4(key: ByteArray, data: ByteArray): ByteArray {
        val s = IntArray(256) { it }
        var j = 0
        for (i in 0 until 256) {
            j = (j + s[i] + (key[i % key.size].toInt() and 0xFF)) and 0xFF
            val tmp = s[i]; s[i] = s[j]; s[j] = tmp
        }
        val out = ByteArray(data.size)
        var i = 0
        j = 0
        for (k in data.indices) {
            i = (i + 1) and 0xFF
            j = (j + s[i]) and 0xFF
            val tmp = s[i]; s[i] = s[j]; s[j] = tmp
            out[k] = ((data[k].toInt() and 0xFF) xor s[(s[i] + s[j]) and 0xFF]).toByte()
        }
        return out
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

    private fun download(
        context: Context,
        platform: String,
        link: DirectLink,
        displayTitle: String = link.filename,
        posterUrl: String? = null,
        reportFailure: Boolean = true,
    ): String {
        require(link.url.startsWith("http")) { "直链无效" }
        val filename = link.filename.replace(Regex("""[\\/:*?"<>|]"""), "_").ifBlank { "download.bin" }
        // 先亮进度（悬浮卡 + 通知），用户立刻知道已经开始下载，而不是下完才有消息。
        CloudDownloadProgress.start(context, filename, link.size)
        try {
            return downloadBody(context, platform, link, filename, displayTitle, posterUrl)
        } catch (failure: Throwable) {
            // 调用方准备重试（如夸克 412 换游客链路）时先不亮失败态，避免进度卡闪烁。
            if (reportFailure) CloudDownloadProgress.fail(context)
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
    ): String {
        // TurboDL 内核需要真实文件做分片/续传：先下到缓存目录，完成后落 MediaStore。
        val tempDir = File(context.cacheDir, "cloud-downloads").apply { mkdirs() }
        val destination = File(tempDir, filename)
        // YunGet 三件套：原生引擎优先（与 YunGet 本体同款 libturbodl_engine.so），
        // 不可用/停滞/失败才回退下方 JVM 内核，再失败单连接兜底。
        val nativeDone = downloadNative(context, platform, link, filename, destination)
        if (!nativeDone) {
        // 上一个被中断任务留下的孤儿下载先取消，否则新任务排队/撞租约停在 0%。
        cancelOrphanTurboTask()
        val taskId = turboClient.submit(
            DownloadRequest(
                url = link.url,
                destination = destination,
                headers = link.headers,
                knownSize = link.size.takeIf { it > 0 } ?: -1,
                connectionsOverride = connectionsFor(platform),
                mirrors = link.mirrors,
                // 稳定键使同一文件重试/换链（如夸克 412 换游客链路）能复用已下分片续传。
                stableKey = "eta-$platform-${filename.hashCode()}-${link.size}",
            ),
            // 分片目录放应用专属缓存（与 YunGet chunkWorkDir 一致），不用系统 tmpdir，
            // 避免 tmpdir 被清理/受限时分片写不进去、任务在 0% 空转重试。
            File(context.cacheDir, "turbodl_chunks").apply { mkdirs() },
        )
        activeTurboTaskId = taskId
        val stalled = AtomicBoolean(false)
        val result = try {
            runBlocking {
                val lastBytes = AtomicLong(0)
                val lastProgressAt = AtomicLong(System.currentTimeMillis())
                // 任务状态序号（-1=未知）；合并分片阶段字节数不再增长，不能误判停滞。
                val lastStateOrdinal = AtomicLong(-1)
                val progressJob = launch {
                    turboClient.progress.collect { byId ->
                        byId[taskId]?.let { progress ->
                            lastStateOrdinal.set(progress.state.ordinal.toLong())
                            if (progress.downloadedBytes > lastBytes.get()) {
                                lastBytes.set(progress.downloadedBytes)
                                lastProgressAt.set(System.currentTimeMillis())
                            }
                            CloudDownloadProgress.update(
                                context,
                                progress.downloadedBytes,
                                progress.totalBytes.takeIf { it > 0 } ?: link.size,
                                progress.speedBytesPerSec,
                            )
                        }
                    }
                }
                // 停滞看门狗：30 秒没有任何字节进展（CDN 拒 Range、多连接被打挂、
                // 探测/重试空转都会表现为进度卡死 0%），取消 TurboDL 任务，
                // 改走单连接直下兜底，不让用户对着 0% 干等。
                val watchdogJob = launch {
                    while (true) {
                        delay(1_000)
                        if (lastStateOrdinal.get() != TaskState.MERGING.ordinal.toLong() &&
                            System.currentTimeMillis() - lastProgressAt.get() > 30_000
                        ) {
                            stalled.set(true)
                            turboClient.cancel(taskId)
                            break
                        }
                    }
                }
                try {
                    turboClient.await(taskId)
                } finally {
                    progressJob.cancel()
                    watchdogJob.cancel()
                    // 等分片清理收尾，避免紧接着的重试与旧任务抢同一分片目录。
                    runCatching { withTimeoutOrNull(10_000) { turboClient.awaitSettled(taskId) } }
                }
            }
        } catch (cancelled: CancellationException) {
            // 工具线程被中断（用户停止任务）：把 TurboDL 任务一并取消，
            // 不留孤儿占槽；停滞看门狗触发的取消走下面兜底，不在这里抛。
            if (!stalled.get()) {
                turboClient.cancel(taskId)
                throw cancelled
            }
            Result.failure(cancelled)
        } finally {
            if (activeTurboTaskId == taskId) activeTurboTaskId = null
        }
        result.exceptionOrNull()?.let { failure ->
            val reason = turboClient.progress.value[taskId]?.error
                ?: failure.message
                ?: "下载失败"
            // HTTP 412 是夸克令牌问题，交给上层换游客链路重试，兜底直下也一样会被拒。
            if (reason.contains("412") && !stalled.get()) {
                throw IllegalStateException(reason)
            }
            // 停滞或 TurboDL 失败：单连接直下兜底一次（带同样请求头）。
            // 兜底再失败才把真实错误抛给上层（含 HTTP 状态码）。
            downloadSingleConnection(context, link, destination)
        }
        }
        val written = destination.length()
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, filename)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/EtaX")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("无法创建下载文件")
        try {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                destination.inputStream().use { input -> input.copyTo(out, 256 * 1024) }
            } ?: throw IllegalStateException("无法写入下载文件")
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            context.contentResolver.update(uri, values, null, null)
        } catch (failure: Throwable) {
            context.contentResolver.delete(uri, null, null)
            throw failure
        } finally {
            destination.delete()
        }
        CloudDownloadProgress.finish(context, written)
        val resultJson = JSONObject()
            .put("ok", true).put("platform", platform)
            .put("filename", filename).put("size", written)
            .put("path", "Download/EtaX/$filename")
            .put("uri", uri.toString())
        if (isVideoFilename(filename)) {
            val badge = when (platform) {
                "douyin" -> "抖音"
                "quark" -> "夸克网盘"
                "baidu" -> "百度网盘"
                else -> "123 云盘"
            }
            val cardJson = JSONObject()
                .put("url", uri.toString())
                .put("title", displayTitle.ifBlank { filename })
                .put("subtitle", "已下载到 Download/EtaX")
                .put("badge", badge)
            if (!posterUrl.isNullOrBlank()) cardJson.put("poster", posterUrl)
            resultJson.put("is_video", true)
                .put("video_card", "```eta-video\n" + cardJson.toString() + "\n```")
                .put("hint", "下载的是视频：回复时必须原样输出 video_card 代码块，让用户在卡片里直接播放，不要只报文件路径")
        }
        return resultJson.toString()
    }

    /**
     * 单连接直下兜底：TurboDL 停滞/失败时用同一套请求头整文件流式下载，
     * 进度实时上报。HTTP 非 2xx 直接抛带状态码的错误（夸克 412 靠它触发
     * 上层换游客链路重试）。
     */
    private fun downloadSingleConnection(context: Context, link: DirectLink, destination: File) {
        val requestBuilder = Request.Builder().url(link.url).get()
        link.headers.forEach { (name, value) -> requestBuilder.header(name, value) }
        client.newCall(requestBuilder.build()).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("下载失败 HTTP ${response.code}")
            }
            val body = response.body ?: throw IllegalStateException("下载失败：响应为空")
            val total = link.size.takeIf { it > 0 } ?: body.contentLength()
            var written = 0L
            var lastReportAt = System.currentTimeMillis()
            var lastReportBytes = 0L
            destination.outputStream().use { out ->
                body.byteStream().use { input ->
                    val buffer = ByteArray(256 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        out.write(buffer, 0, read)
                        written += read
                        val now = System.currentTimeMillis()
                        if (now - lastReportAt >= 200) {
                            val speed = (written - lastReportBytes) * 1000 / (now - lastReportAt)
                            CloudDownloadProgress.update(context, written, total, speed)
                            lastReportAt = now
                            lastReportBytes = written
                        }
                    }
                }
            }
            if (written <= 0L) throw IllegalStateException("下载失败：文件为空")
            if (link.size > 0 && written != link.size) {
                throw IllegalStateException("下载不完整：已下 $written / ${link.size} 字节")
            }
            CloudDownloadProgress.update(context, written, total, 0)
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

    private fun getJson(
        url: String,
        headers: Map<String, String>,
        onSetCookies: ((List<String>) -> Unit)? = null,
    ): JSONObject = JSONObject(getText(url, headers, onSetCookies))

    private fun getText(
        url: String,
        headers: Map<String, String>,
        onSetCookies: ((List<String>) -> Unit)? = null,
    ): String {
        val builder = Request.Builder().url(url).get()
        headers.forEach { (k, v) -> builder.header(k, v) }
        return client.newCall(builder.build()).execute().use { response ->
            onSetCookies?.invoke(response.headers("Set-Cookie"))
            val body = response.body?.string().orEmpty()
            if (body.isBlank()) throw IllegalStateException("响应为空 HTTP ${response.code}")
            body
        }
    }

    private fun postJson(
        url: String,
        body: String,
        headers: Map<String, String>,
        onSetCookies: ((List<String>) -> Unit)? = null,
    ): JSONObject {
        val builder = Request.Builder().url(url).post(body.toRequestBody(jsonType))
        headers.forEach { (k, v) -> builder.header(k, v) }
        return client.newCall(builder.build()).execute().use { response ->
            onSetCookies?.invoke(response.headers("Set-Cookie"))
            JSONObject(response.body?.string().orEmpty())
        }
    }

    private fun error(code: String, message: String): String =
        JSONObject().put("ok", false).put("code", code).put("message", message).toString()
}
