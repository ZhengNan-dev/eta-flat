package io.github.mangi.eta.agent.browser

import android.webkit.WebView
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * 隔离浏览器 profile 的最小控制器：主动智能（mind）沙箱探索与子代理会话使用独立
 * WebView profile，避免与主会话共享 Cookie / WebStorage；会话释放后清理其数据。
 * Eta X 的浏览器设置仍由 AgentBrowserSession 自行管理，这里只承担 profile 隔离。
 */
internal object BrowserWebViewController {

    fun applyIsolatedProfile(view: WebView, profileName: String) {
        if (profileName.isBlank()) return
        runCatching {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                ProfileStore.getInstance().getOrCreateProfile(profileName)
                WebViewCompat.setProfile(view, profileName)
            }
        }
    }

    fun clearIsolatedProfileData(profileName: String, onDone: (() -> Unit)? = null) {
        if (profileName.isBlank()) {
            onDone?.invoke()
            return
        }
        runCatching {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                onDone?.invoke()
                return
            }
            val profile = ProfileStore.getInstance().getProfile(profileName)
            if (profile == null) {
                onDone?.invoke()
                return
            }
            runCatching { profile.webStorage.deleteAllData() }
            val cm = profile.cookieManager
            cm.removeAllCookies {
                runCatching { cm.flush() }
                onDone?.invoke()
            }
        }.onFailure {
            onDone?.invoke()
        }
    }
}
