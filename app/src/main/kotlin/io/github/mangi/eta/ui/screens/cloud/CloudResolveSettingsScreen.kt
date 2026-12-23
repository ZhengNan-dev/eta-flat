package io.github.mangi.eta.ui.screens.cloud

import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.cloud.CloudAccountStore
import io.github.mangi.eta.ui.components.ScaffoldPage
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference

private data class CloudPlatform(
    val id: String,
    val nameRes: Int,
    val loginUrl: String,
    val cookieUrls: List<String>,
    val userAgent: String,
)

// 云盘登录必须用桌面 UA：移动 UA 打开 pan.quark.cn 会被跳到 App 下载页，根本没法登录。
// UA 与 PC 登录地址取自 YunGet 的夸克/123 登录实现，仅用于本页的登录 WebView，不影响内置浏览器。
private const val QUARK_DESKTOP_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/130.0.0.0 Safari/537.36 QuarkPC/6.0.8.649"
private const val PAN123_DESKTOP_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/127.0.0.0 Safari/537.36"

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
        loginUrl = "https://www.123pan.com/",
        cookieUrls = listOf("https://www.123pan.com", "https://yun.123pan.cn", "https://www.123865.com"),
        userAgent = PAN123_DESKTOP_UA,
    ),
)

/** 云盘解析设置：夸克/123 网页登录，Cookie 加密保存供内置 cloud_resolve 工具使用。 */
@Composable
internal fun CloudResolveSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var refresh by remember { mutableStateOf(0) }
    var loginPlatform by remember { mutableStateOf<CloudPlatform?>(null) }

    ScaffoldPage(title = stringResource(R.string.cloud_resolve_title), onBack = onBack) {
        item(key = "accounts-$refresh") {
            Column {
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
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.userAgentString = platform.userAgent
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        settings.setSupportZoom(true)
                        settings.builtInZoomControls = true
                        settings.displayZoomControls = false
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        webViewClient = WebViewClient()
                        loadUrl(platform.loginUrl)
                    }
                },
            )
            Button(
                onClick = {
                    val manager = CookieManager.getInstance()
                    manager.flush()
                    val cookie = platform.cookieUrls
                        .mapNotNull { manager.getCookie(it) }
                        .flatMap { it.split(';') }
                        .map { it.trim() }
                        .filter { it.isNotBlank() }
                        .distinctBy { it.substringBefore('=') }
                        .joinToString("; ")
                    if (cookie.isNotBlank()) {
                        CloudAccountStore.saveCookie(context, platform.id, cookie)
                        onSaved()
                    } else {
                        onDismiss()
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            ) {
                Text(stringResource(R.string.cloud_save_login))
            }
        }
    }
}
