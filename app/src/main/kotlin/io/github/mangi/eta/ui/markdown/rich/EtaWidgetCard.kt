package io.github.mangi.eta.ui.markdown.rich

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.view.MotionEvent
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.components.EtaMonospace
import io.github.mangi.eta.ui.markdown.MarkdownStyle
import java.io.ByteArrayInputStream
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 开放式 UI 小组件卡（`eta-widget` 围栏块）：模型现写 HTML/CSS/JS 片段，
 * 宿主套统一主题外壳后在沙箱 WebView 内渲染，可拖动/点按交互。
 *
 * 与其他富卡片统一的风格：14dp squircle 卡面（[MarkdownStyle.codeBackground]）、
 * 同款标题栏（图标 + 标题 + WIDGET 徽标 + 源码/复制按钮）、0.5dp 细描边。
 * 片段内可用 CSS 变量 `--eta-*` 与现成类 `.card/.plot/.controls/.stats/.btn`
 * 直接拿到与聊天界面一致的深浅色配色，不必自己配色。
 *
 * 安全：CSP 锁死只允许内联脚本/样式与 data: 图片，禁止联网、iframe、表单与跳转；
 * WebView 侧再拦截一切非 data/about 请求。JS 桥只暴露高度上报与
 * `eta.sendPrompt(text)` 追问，不暴露任何本地能力。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun EtaWidgetCard(
    spec: WidgetBlockSpec,
    style: MarkdownStyle,
    modifier: Modifier = Modifier,
) {
    val host = LocalRichMarkdownHost.current
    var showSource by rememberSaveable(spec.html) { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    var contentHeightDp by remember(spec.html) { mutableFloatStateOf(220f) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current

    LaunchedEffect(copied) {
        if (copied) {
            delay(1_400L)
            copied = false
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.apply {
                stopLoading()
                loadUrl("about:blank")
                removeAllViews()
                destroy()
            }
            webViewRef = null
        }
    }

    val accent = MiuixTheme.colorScheme.primary
    val shellHtml = remember(spec.html, style.isDark, accent) {
        EtaWidgetShell.build(spec.html, style, accent)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .squircleSurface(color = style.codeBackground, cornerRadius = 14.dp)
            .squircleBorder(width = 0.5.dp, color = style.subtleBorderColor, cornerRadius = 14.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 38.dp)
                .background(style.codeHeaderBackground)
                .padding(start = 14.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.Dashboard,
                contentDescription = null,
                modifier = Modifier.size(15.dp),
                tint = accent,
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = spec.title ?: stringResource(R.string.rich_widget_title),
                style = MiuixTheme.textStyles.footnote2.copy(
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = style.strongColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "WIDGET",
                style = MiuixTheme.textStyles.footnote2.copy(
                    fontFamily = EtaMonospace,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = style.secondaryColor,
                modifier = Modifier.padding(end = 4.dp),
            )
            IconButton(
                onClick = { showSource = !showSource },
                minWidth = 32.dp,
                minHeight = 32.dp,
            ) {
                Icon(
                    imageVector = if (showSource) Icons.Rounded.Visibility else Icons.Rounded.Code,
                    contentDescription = stringResource(
                        if (showSource) R.string.rich_widget_view else R.string.rich_widget_view_source,
                    ),
                    modifier = Modifier.size(15.dp),
                    tint = style.secondaryColor,
                )
            }
            IconButton(
                onClick = {
                    @Suppress("DEPRECATION")
                    clipboard.setText(AnnotatedString(spec.html))
                    copied = true
                },
                minWidth = 32.dp,
                minHeight = 32.dp,
            ) {
                Icon(
                    imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                    contentDescription = stringResource(
                        if (copied) R.string.copy_copied else R.string.copy_code,
                    ),
                    modifier = Modifier.size(14.dp),
                    tint = if (copied) accent else style.secondaryColor,
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(0.5.dp)
                .background(style.subtleBorderColor),
        )

        if (showSource) {
            val codePalette = rememberCodeHighlightPalette(style.isDark)
            val highlighted = remember(spec.html, codePalette) {
                CodeSyntaxHighlighter.highlight(spec.html, "html", codePalette)
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 11.dp),
            ) {
                Text(
                    text = highlighted,
                    style = style.code,
                    softWrap = false,
                )
            }
        } else {
            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(contentHeightDp.dp.coerceIn(96.dp, 720.dp)),
                factory = { context ->
                    WebView(context).apply {
                        // 硬件层绘制：软件层下大面积 SVG/Canvas 每帧全量重绘，
                        // 拖动巨卡。卡面本身不透明，不进毛玻璃采样。
                        setLayerType(View.LAYER_TYPE_HARDWARE, null)
                        setBackgroundColor(AndroidColor.TRANSPARENT)
                        isVerticalScrollBarEnabled = false
                        isHorizontalScrollBarEnabled = false
                        overScrollMode = View.OVER_SCROLL_NEVER
                        isNestedScrollingEnabled = false
                        setOnLongClickListener { true }
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = false
                            allowFileAccess = false
                            allowContentAccess = false
                            blockNetworkLoads = true
                            loadsImagesAutomatically = false
                            builtInZoomControls = false
                            displayZoomControls = false
                            useWideViewPort = false
                            loadWithOverviewMode = false
                            textZoom = 100
                            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        }
                        val bridge = WidgetBridge(
                            onHeight = { px ->
                                // JS 桥在 WebView 线程回调，切回主线程改 Compose 状态。
                                post {
                                    val density = context.resources.displayMetrics.density
                                    if (density > 0f && px > 0) {
                                        val next = px / density
                                        // 高度只在真变化时更新，避免拖动中每帧重排整卡。
                                        if (kotlin.math.abs(next - contentHeightDp) > 1f) {
                                            contentHeightDp = next
                                        }
                                    }
                                }
                            },
                            onSendPrompt = { text ->
                                val prompt = text.trim().take(2_000)
                                if (prompt.isNotEmpty()) {
                                    post { host?.onSendPrompt(prompt) }
                                }
                            },
                        )
                        addJavascriptInterface(bridge, "EtaWidgetBridge")
                        webViewClient = object : WebViewClient() {
                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?,
                            ): WebResourceResponse? {
                                val url = request?.url?.toString().orEmpty()
                                if (url.startsWith("data:") || url.startsWith("about:")) {
                                    return null
                                }
                                return WebResourceResponse(
                                    "text/plain",
                                    "UTF-8",
                                    ByteArrayInputStream(ByteArray(0)),
                                )
                            }

                            @Deprecated("Deprecated in Java")
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                url: String?,
                            ): Boolean = true
                        }
                        webChromeClient = object : WebChromeClient() {
                            override fun onJsAlert(
                                view: WebView?,
                                url: String?,
                                message: String?,
                                result: android.webkit.JsResult?,
                            ): Boolean {
                                result?.cancel()
                                return true
                            }

                            override fun onJsConfirm(
                                view: WebView?,
                                url: String?,
                                message: String?,
                                result: android.webkit.JsResult?,
                            ): Boolean {
                                result?.cancel()
                                return true
                            }

                            override fun onJsPrompt(
                                view: WebView?,
                                url: String?,
                                message: String?,
                                defaultValue: String?,
                                result: android.webkit.JsPromptResult?,
                            ): Boolean {
                                result?.cancel()
                                return true
                            }
                        }
                        setDownloadListener { _, _, _, _, _ -> }
                        // 触摸落在交互元素上时禁止聊天列表抢滚动（拖滑杆不滚页面），
                        // 落在普通区域则正常滚动。交互判定由宿主脚本上报。
                        setOnTouchListener { view, event ->
                            when (event.actionMasked) {
                                MotionEvent.ACTION_DOWN -> {
                                    // 同步按预上报的交互区域判定，不等异步 JS 桥，
                                    // 拖圆点/滑杆时聊天列表不再抢滚动。
                                    val density = view.resources.displayMetrics.density
                                    val hit = bridge.isInteractiveAt(
                                        event.x / density,
                                        event.y / density,
                                    )
                                    view.parent?.requestDisallowInterceptTouchEvent(hit)
                                }
                                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                                    view.parent?.requestDisallowInterceptTouchEvent(false)
                            }
                            false
                        }
                        webViewRef = this
                        tag = shellHtml
                        loadDataWithBaseURL(
                            "https://widget.eta.invalid/",
                            shellHtml,
                            "text/html",
                            "UTF-8",
                            null,
                        )
                    }
                },
                update = { view ->
                    if (view.tag != shellHtml) {
                        view.tag = shellHtml
                        view.loadDataWithBaseURL(
                            "https://widget.eta.invalid/",
                            shellHtml,
                            "text/html",
                            "UTF-8",
                            null,
                        )
                    }
                },
            )
        }
    }
}

/** JS 桥：只上报高度/触摸交互态与追问文本，不暴露本地能力。 */
private class WidgetBridge(
    private val onHeight: (Int) -> Unit,
    private val onSendPrompt: (String) -> Unit,
) {
    @Volatile
    private var interactiveRects: List<FloatArray> = emptyList()

    fun isInteractiveAt(cssX: Float, cssY: Float): Boolean =
        interactiveRects.any { r -> cssX >= r[0] && cssY >= r[1] && cssX <= r[2] && cssY <= r[3] }

    @JavascriptInterface
    fun reportInteractiveRects(json: String) {
        interactiveRects = runCatching {
            json.split(';').mapNotNull { part ->
                val v = part.split(',').mapNotNull { it.toFloatOrNull() }
                if (v.size == 4) floatArrayOf(v[0], v[1], v[2], v[3]) else null
            }
        }.getOrDefault(emptyList())
    }

    @JavascriptInterface
    fun reportHeight(px: Int) {
        onHeight(px)
    }

    @JavascriptInterface
    fun sendPrompt(text: String) {
        onSendPrompt(text)
    }
}

/**
 * 宿主主题外壳：把 [MarkdownStyle] 的深浅色与 Miuix 主色注入为 CSS 变量和
 * 现成样式类，模型片段直接用即可与聊天界面统一风格。纯函数，便于单测。
 */
internal object EtaWidgetShell {

    fun build(fragmentHtml: String, style: MarkdownStyle, accent: Color): String {
        val vars = linkedMapOf(
            "--eta-bg" to cssColor(style.codeBackground),
            "--eta-surface" to cssColor(style.quoteBackground),
            "--eta-text" to cssColor(style.textColor),
            "--eta-strong" to cssColor(style.strongColor),
            "--eta-secondary" to cssColor(style.secondaryColor),
            "--eta-border" to cssColor(style.subtleBorderColor),
            "--eta-accent" to cssColor(accent),
            "--eta-accent-soft" to cssColor(accent.copy(alpha = if (style.isDark) 0.18f else 0.12f)),
            "--eta-on-accent" to if (style.isDark) "#FFFFFF" else "#FFFFFF",
            "--eta-radius" to "14px",
            "--eta-radius-sm" to "10px",
        ).entries.joinToString(";") { "${it.key}:${it.value}" }

        return """
<!DOCTYPE html>
<html>
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1, user-scalable=no">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data:; media-src data:; font-src data:; base-uri 'none'; form-action 'none'">
<style>
:root{$vars;color-scheme:${if (style.isDark) "dark" else "light"}}
*{box-sizing:border-box;-webkit-tap-highlight-color:transparent}
html,body{margin:0;padding:0;background:transparent}
body{font-family:system-ui,-apple-system,"PingFang SC","Microsoft YaHei",sans-serif;
  font-size:14px;line-height:1.55;color:var(--eta-text);padding:12px 14px;overflow-x:hidden}
h1,h2,h3{color:var(--eta-strong);margin:0 0 8px;line-height:1.35}
h1{font-size:17px}h2{font-size:15px}h3{font-size:14px}
p{margin:0 0 8px}
a{color:var(--eta-accent);text-decoration:none}
.widget,.card{background:var(--eta-surface);border:0.5px solid var(--eta-border);
  border-radius:var(--eta-radius);padding:12px}
.plot{width:100%;display:block}
.controls{display:flex;flex-wrap:wrap;gap:10px 14px;align-items:center;margin-top:10px}
.controls label{display:flex;align-items:center;gap:8px;color:var(--eta-secondary);font-size:13px}
.stats{display:flex;flex-wrap:wrap;gap:8px;margin-top:10px}
.stat{background:var(--eta-surface);border:0.5px solid var(--eta-border);
  border-radius:var(--eta-radius-sm);padding:8px 12px;min-width:84px}
.stat .k{font-size:11px;color:var(--eta-secondary)}
.stat .v{font-size:16px;font-weight:600;color:var(--eta-strong)}
.btn{appearance:none;border:0.5px solid var(--eta-border);background:var(--eta-surface);
  color:var(--eta-text);border-radius:999px;padding:7px 14px;font-size:13px;font-weight:500}
.btn:active{opacity:.75}
.btn-primary{background:var(--eta-accent);border-color:var(--eta-accent);color:var(--eta-on-accent)}
.chip{display:inline-block;background:var(--eta-accent-soft);color:var(--eta-accent);
  border-radius:999px;padding:3px 10px;font-size:12px;font-weight:500}
input[type=range]{accent-color:var(--eta-accent);flex:1;min-width:120px;height:28px;touch-action:none}
button,input,select,textarea,[data-drag]{touch-action:none}
svg,canvas{touch-action:none}
input[type=text],input[type=number],select,textarea{background:var(--eta-surface);
  border:0.5px solid var(--eta-border);border-radius:var(--eta-radius-sm);
  color:var(--eta-text);padding:8px 10px;font-size:14px}
table{border-collapse:collapse;width:100%}
th,td{border-bottom:0.5px solid var(--eta-border);padding:6px 8px;text-align:left}
th{color:var(--eta-strong);font-weight:600}
svg text{fill:var(--eta-secondary);font-size:11px}
.eta-error{margin-top:10px;background:rgba(220,60,60,.12);color:#e5484d;
  border-radius:var(--eta-radius-sm);padding:8px 10px;font-size:12px;white-space:pre-wrap}
</style>
</head>
<body>
$fragmentHtml
<script>
(function(){
  window.alert=window.confirm=window.prompt=function(){};
  window.open=function(){return null};
  window.eta={sendPrompt:function(t){try{EtaWidgetBridge.sendPrompt(String(t||""))}catch(e){}},
    // 滑杆绑定走 rAF 节流：拖动事件再密，每帧最多回调一次，避免卡顿。
    bindRange:function(el,fn){
      if(typeof el==="string")el=document.getElementById(el);
      if(!el||!fn)return el;
      var queued=false;
      function run(){queued=false;fn(parseFloat(el.value),el)}
      el.addEventListener("input",function(){
        if(!queued){queued=true;requestAnimationFrame(run)}
      });
      run();return el;
    }};
  var lastH=0,pending=false,lastRects="";
  function report(){
    if(pending)return;pending=true;
    requestAnimationFrame(function(){
      pending=false;
      try{
        var h=Math.max(document.body.scrollHeight,document.documentElement.scrollHeight);
        if(Math.abs(h-lastH)>1){lastH=h;
          EtaWidgetBridge.reportHeight(Math.ceil(h*window.devicePixelRatio));
          // 交互区域只在布局高度变化时重查：拖动中每帧 querySelectorAll +
          // getBoundingClientRect 会强制同步布局，是卡片拖动卡顿的主因。
          reportRects();}
      }catch(e){}
    });
  }
  function reportRects(){
    try{
      var els=document.querySelectorAll("input,button,select,textarea,a,[data-drag],.controls,svg,canvas");
      var out=[];
      for(var i=0;i<els.length&&out.length<64;i++){
        var r=els[i].getBoundingClientRect();
        if(r.width>0&&r.height>0){
          out.push([r.left+window.scrollX-6,r.top+window.scrollY-6,
            r.right+window.scrollX+6,r.bottom+window.scrollY+6]
            .map(function(v){return Math.round(v)}).join(","));
        }
      }
      var joined=out.join(";");
      if(joined!==lastRects){lastRects=joined;
        EtaWidgetBridge.reportInteractiveRects(joined);}
    }catch(e){}
  }
  if(window.ResizeObserver){new ResizeObserver(report).observe(document.body)}
  // 只观察节点增删，不观察 attributes/characterData：拖动时模型每帧改
  // cx/textContent，若触发上报会与绘制抢主线程。尺寸变化由 ResizeObserver 兜底。
  if(window.MutationObserver){new MutationObserver(report)
    .observe(document.body,{childList:true,subtree:true})}
  window.addEventListener("load",report);
  setTimeout(report,50);setTimeout(report,300);setTimeout(report,1000);
  window.addEventListener("error",function(e){
    var d=document.createElement("div");d.className="eta-error";
    d.textContent="Widget error: "+(e.message||"script error");
    document.body.appendChild(d);report();
  });
})();
</script>
</body>
</html>
""".trimIndent()
    }

    internal fun cssColor(color: Color): String {
        val argb = color.toArgb()
        val a = (argb ushr 24) and 0xFF
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        return if (a >= 255) {
            "#%02X%02X%02X".format(r, g, b)
        } else {
            "rgba($r,$g,$b,${"%.3f".format(a / 255f)})"
        }
    }
}
