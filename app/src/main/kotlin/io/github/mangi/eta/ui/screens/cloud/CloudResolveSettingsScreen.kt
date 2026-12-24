package io.github.mangi.eta.ui.screens.cloud

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Message
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.cloud.CloudAccountStore
import io.github.mangi.eta.config.Prefs
import io.github.mangi.eta.ui.components.ScaffoldPage
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.ThreadLocalRandom
import java.util.zip.CRC32
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference

private data class CloudPlatform(
    val id: String,
    val nameRes: Int,
    val loginUrl: String,
    val cookieUrls: List<String>,
    val userAgent: String,
)

// 云盘登录必须用桌面 UA：移动 UA 打开 pan.quark.cn 会被跳到 App 下载页，根本没法登录。
// UA 与登录地址取自 YunGet 的夸克/123 登录实现，仅用于本页的登录 WebView，不影响内置浏览器。
private const val QUARK_DESKTOP_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/130.0.0.0 Safari/537.36 QuarkPC/6.0.8.649"
private const val PAN123_DESKTOP_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/127.0.0.0 Safari/537.36"
private const val BAIDU_DESKTOP_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/124.0.0.0 Safari/537.36"

private val PLATFORMS = listOf(
    CloudPlatform(
        id = "quark",
        nameRes = R.string.cloud_quark,
        loginUrl = "https://pan.quark.cn/?fr=pc&platform=pc",
        cookieUrls = listOf("https://pan.quark.cn", "https://drive-pc.quark.cn", "https://quark.cn"),
        userAgent = QUARK_DESKTOP_UA,
    ),
    CloudPlatform(
        id = "pan123",
        nameRes = R.string.cloud_pan123,
        // 123 个人盘主页：未登录自动进登录流程，登录后 authorToken 写进 localStorage。
        loginUrl = "https://yun.123pan.cn/",
        cookieUrls = listOf("https://yun.123pan.cn", "https://www.123pan.com"),
        userAgent = PAN123_DESKTOP_UA,
    ),
    CloudPlatform(
        id = "baidu",
        nameRes = R.string.cloud_baidu,
        // 百度网盘主页：未登录自动进 passport 登录，登录后 BDUSS/STOKEN 写进 Cookie。
        loginUrl = "https://pan.baidu.com/",
        cookieUrls = listOf("https://pan.baidu.com", "https://yun.baidu.com", "https://passport.baidu.com"),
        userAgent = BAIDU_DESKTOP_UA,
    ),
)

/** 云盘解析设置：夸克/123/百度网页登录，登录凭证加密保存供内置 cloud_resolve 工具使用。 */
@Composable
internal fun CloudResolveSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    var loginPlatform by remember { mutableStateOf<CloudPlatform?>(null) }
    var cloudEnabled by remember {
        mutableStateOf(Prefs.isEnabled(Prefs.Keys.AGENT_CLOUD_RESOLVE_ENABLED))
    }

    ScaffoldPage(title = stringResource(R.string.cloud_resolve_title), onBack = onBack) {
        item(key = "accounts-$refresh") {
            Column {
                // 关掉后 cloud_resolve 不进工具目录、提示词也不带解析说明，每轮省 token。
                SwitchPreference(
                    title = stringResource(R.string.cloud_resolve_enabled),
                    summary = stringResource(R.string.cloud_resolve_enabled_summary),
                    checked = cloudEnabled,
                    onCheckedChange = { enabled ->
                        cloudEnabled = enabled
                        Prefs.localAgentPreferences()?.edit()
                            ?.putBoolean(Prefs.Keys.AGENT_CLOUD_RESOLVE_ENABLED, enabled)
                            ?.apply()
                    },
                )
                PLATFORMS.forEach { platform ->
                    val loggedIn = CloudAccountStore.isLoggedIn(context, platform.id)
                    ArrowPreference(
                        title = stringResource(platform.nameRes),
                        summary = stringResource(
                            if (loggedIn) R.string.cloud_logged_in else R.string.cloud_not_logged_in,
                        ),
                        onClick = { loginPlatform = platform },
                    )
                    if (loggedIn) {
                        ArrowPreference(
                            title = stringResource(R.string.cloud_logout, stringResource(platform.nameRes)),
                            onClick = {
                                CloudAccountStore.clear(context, platform.id)
                                refresh++
                            },
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.cloud_resolve_note),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
        }
    }

    loginPlatform?.let { platform ->
        CloudLoginDialog(
            platform = platform,
            onDismiss = { loginPlatform = null },
            onSaved = {
                loginPlatform = null
                refresh++
            },
        )
    }
}

@Composable
private fun CloudLoginDialog(
    platform: CloudPlatform,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isLoading by remember { mutableStateOf(true) }
    var loadFailed by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var popupWebView by remember { mutableStateOf<WebView?>(null) }
    var webViewGeneration by remember { mutableIntStateOf(0) }
    // 白屏兜底：页面 finished 却没渲染出内容时自动重载一次，再白屏就报加载失败给重试入口。
    var blankAutoReloads by remember { mutableIntStateOf(0) }
    var currentPageUrl by remember { mutableStateOf<String?>(null) }
    var blankCheckForUrl by remember { mutableStateOf<String?>(null) }
    val notDetectedText = stringResource(R.string.cloud_login_not_detected)

    fun configure(webView: WebView, isPopup: Boolean) {
        webView.setBackgroundColor(Color.WHITE)
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            mediaPlaybackRequiresUserGesture = false
            // 登录常靠 window.open 弹 passport 窗口：没开多窗口支持时点登录毫无反应、页面像黑屏。
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(true)
            userAgentString = platform.userAgent
            useWideViewPort = true
            loadWithOverviewMode = true
            if (platform.id == "baidu") {
                // 与 YunGet 百度登录一致：窄列布局 + 初始缩放交给 viewport，
                // 否则桌面版页面在手机 WebView 里可能整页空白。
                layoutAlgorithm = WebSettings.LayoutAlgorithm.NARROW_COLUMNS
                webView.setInitialScale(0)
            }
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            // App 是深色主题时 WebView 会把浅色登录页算法反色成黑屏，关掉强制深色。
            setAlgorithmicDarkeningAllowed(false)
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?,
            ): Boolean {
                // 拦截 baiduboxapp:// / baidunetdisk:// / intent:// 等客户端唤起协议：
                // 不拦截时 WebView 跟随跳转失败，登录页直接白屏（YunGet 百度登录同款处理）。
                val scheme = request?.url?.scheme?.lowercase().orEmpty()
                return scheme.isNotEmpty() && scheme != "http" && scheme != "https"
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                if (!isPopup) {
                    isLoading = true
                    loadFailed = false
                    currentPageUrl = url
                    blankCheckForUrl = null
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (isPopup || view == null) return
                if (platform.id == "baidu" || platform.id == "pan123") {
                    // 强制覆盖 viewport 适配屏幕宽度（YunGet 同款）：桌面版页面无 viewport
                    // 或限制缩放时，内容会被缩到看不见/整页空白。
                    view.evaluateJavascript(
                        "(function(){var m=document.querySelector('meta[name=\"viewport\"]');" +
                            "var c='width=device-width,initial-scale=1.0,maximum-scale=5.0,user-scalable=yes';" +
                            "if(m){m.setAttribute('content',c);}else{var n=document.createElement('meta');" +
                            "n.name='viewport';n.content=c;document.head.appendChild(n);}" +
                            "window.dispatchEvent(new Event('resize'));})()",
                        null,
                    )
                }
                // 白屏检测：SPA 登录页渲染需要时间，等一会儿再看正文/可交互元素是否为空。
                // 空则自动重载一次；再空就明确报加载失败（带重试），不再留一页白屏没提示。
                val finishedUrl = url
                if (blankCheckForUrl == finishedUrl) return
                blankCheckForUrl = finishedUrl
                scope.launch {
                    delay(2_000)
                    if (currentPageUrl != finishedUrl || loadFailed) return@launch
                    val contentScore = suspendCancellableCoroutine<Int> { continuation ->
                        view.evaluateJavascript(
                            "(function(){var b=document.body;if(!b)return 0;" +
                                "var t=(b.innerText||'').trim().length;" +
                                "var els=b.querySelectorAll('img,canvas,video,input,button,a,iframe').length;" +
                                "return t+els;})()",
                        ) { value ->
                            continuation.resume(value?.trim()?.trim('"')?.toIntOrNull() ?: -1)
                        }
                    }
                    if (currentPageUrl != finishedUrl || loadFailed) return@launch
                    when {
                        contentScore > 0 -> isLoading = false
                        blankAutoReloads < 1 -> {
                            blankAutoReloads++
                            view.reload()
                        }
                        else -> {
                            isLoading = false
                            loadFailed = true
                        }
                    }
                }
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?,
            ) {
                if (!isPopup && request?.isForMainFrame == true) {
                    isLoading = false
                    loadFailed = true
                }
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                if (!isPopup) {
                    isLoading = false
                    loadFailed = true
                }
                (view.parent as? ViewGroup)?.removeView(view)
                return true
            }
        }
        webView.webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?,
            ): Boolean {
                val popup = WebView(context)
                configure(popup, isPopup = true)
                popupWebView = popup
                val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                transport.webView = popup
                resultMsg.sendToTarget()
                return true
            }

            override fun onCloseWindow(window: WebView?) {
                if (window != null && window === popupWebView) {
                    popupWebView = null
                    window.destroy()
                }
            }
        }
    }

    val webView = remember(webViewGeneration) {
        WebView(context).also { view ->
            configure(view, isPopup = false)
            view.loadUrl(platform.loginUrl)
        }
    }
    DisposableEffect(webView) {
        onDispose { runCatching { webView.destroy() } }
    }
    DisposableEffect(Unit) {
        onDispose {
            popupWebView?.let { runCatching { it.destroy() } }
            popupWebView = null
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                key(webViewGeneration) {
                    AndroidView(
                        factory = { webView },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                when {
                    loadFailed -> Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(stringResource(R.string.cloud_login_load_failed))
                        Button(
                            onClick = {
                                loadFailed = false
                                isLoading = true
                                blankAutoReloads = 0
                                // 渲染进程可能已死，换新 WebView 重新加载而不是 reload 尸体。
                                webViewGeneration++
                            },
                            modifier = Modifier.padding(top = 12.dp),
                        ) {
                            Text(stringResource(R.string.cloud_retry))
                        }
                    }
                    isLoading -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }
            }
            errorText?.let { text ->
                Text(
                    text = text,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            Button(
                onClick = {
                    if (saving) return@Button
                    saving = true
                    errorText = null
                    scope.launch {
                        val credential = extractCredential(platform, webView)
                        if (credential == null) {
                            // 访客 Cookie/localStorage 空值不算登录：不落库、不关窗，明确提示先登录。
                            saving = false
                            errorText = notDetectedText
                        } else {
                            CloudAccountStore.saveCookie(context, platform.id, credential)
                            saving = false
                            onSaved()
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            ) {
                Text(
                    stringResource(
                        if (saving) R.string.cloud_validating_login else R.string.cloud_save_login,
                    ),
                )
            }
        }
    }

    popupWebView?.let { popup ->
        Dialog(
            onDismissRequest = {
                popupWebView = null
                runCatching { popup.destroy() }
            },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            AndroidView(factory = { popup }, modifier = Modifier.fillMaxSize())
        }
    }
}

/**
 * 提取并校验真实登录凭证；未登录返回 null（绝不把访客 Cookie 当登录态保存）。
 * 夸克：Cookie 必须含非空 __pus 与 __puus（YunGet 同款判据）。
 * 百度：Cookie 必须含非空 BDUSS（YunGet 同款判据）。
 * 123：localStorage 的 authorToken，且须经 user/info 接口校验通过，保存为 Bearer 凭证。
 */
private suspend fun extractCredential(platform: CloudPlatform, webView: WebView): String? =
    when (platform.id) {
        "quark", "baidu" -> {
            val manager = CookieManager.getInstance()
            manager.flush()
            val pairs = platform.cookieUrls
                .mapNotNull { manager.getCookie(it) }
                .flatMap { it.split(';') }
                .map { it.trim() }
                .filter { it.contains('=') }
                .associate { it.substringBefore('=') to it.substringAfter('=') }
            val cookie = pairs.entries.joinToString("; ") { "${it.key}=${it.value}" }
            cookie.takeIf { CloudAccountStore.isValidCredential(platform.id, it) }
        }
        else -> {
            val raw = suspendCancellableCoroutine<String?> { continuation ->
                webView.evaluateJavascript(
                    "(function(){try{return localStorage.getItem('authorToken')||'';}catch(e){return '';}})()",
                ) { value -> continuation.resume(value) }
            }
            val token = raw?.trim()?.trim('"')?.takeIf { it.isNotBlank() && it != "null" }
                ?: return null
            if (withContext(Dispatchers.IO) { validatePan123Token(token) }) {
                "Bearer $token"
            } else {
                null
            }
        }
    }

/** 123 登录态校验：GET /b/api/user/info（签名 + Bearer），code=0 才算真登录。 */
private fun validatePan123Token(token: String): Boolean = runCatching {
    val (authKey, authValue) = pan123Sign("/b/api/user/info")
    val connection = URL("https://yun.123pan.cn/b/api/user/info").openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 15_000
        connection.readTimeout = 15_000
        connection.setRequestProperty("Authorization", "Bearer $token")
        connection.setRequestProperty("platform", "web")
        connection.setRequestProperty("app-version", "3")
        connection.setRequestProperty("auth-key", authKey)
        connection.setRequestProperty("auth-value", authValue)
        connection.setRequestProperty("User-Agent", PAN123_DESKTOP_UA)
        if (connection.responseCode != 200) return@runCatching false
        val body = connection.inputStream.bufferedReader().use { it.readText() }
        JSONObject(body).optInt("code", -1) == 0
    } finally {
        connection.disconnect()
    }
}.getOrDefault(false)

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
