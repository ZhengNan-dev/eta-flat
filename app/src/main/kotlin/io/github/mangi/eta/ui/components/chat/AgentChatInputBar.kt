package io.github.mangi.eta.ui.components.chat

import android.graphics.RuntimeShader

import io.github.mangi.eta.ui.components.cachedGlassStyle
import io.github.mangi.eta.ui.components.cachedGlassMaterial
import io.github.mangi.eta.ui.components.cachedGlassStroke

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mangi.eta.agent.subagent.SubagentBackgroundRegistry
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.model.AgentToolProfile
import io.github.mangi.eta.data.model.ChatBackgroundType
import io.github.mangi.eta.data.model.ChatChromeStyle
import io.github.mangi.eta.data.model.ReasoningEffort
import io.github.mangi.eta.data.repository.SpeechSettingsRepository
import io.github.mangi.eta.ui.app.LocalAppearanceSettings
import io.github.mangi.eta.ui.components.chat.shell.ChatShellMode
import io.github.mangi.eta.ui.components.chat.shell.LocalChatShellMode
import io.github.mangi.eta.ui.components.chat.shell.flatInputContainer
import io.github.mangi.eta.ui.components.chat.shell.rememberFlatChatPalette
import io.github.mangi.eta.ui.markdown.EditorialLineHeightStyle
import io.github.mangi.eta.ui.state.InputPredictionStore
import io.github.mangi.eta.ui.model.AgentContextUsageUi
import io.github.mangi.eta.ui.model.PendingFileReferenceUi
import io.github.mangi.eta.ui.model.PendingImageUi
import io.github.mangi.eta.ui.model.QueuedMessageUi
import io.github.mangi.eta.ui.model.QuotedMessageUi
import io.github.mangi.eta.ui.components.chat.composer.ComposerGhostArgumentHint
import io.github.mangi.eta.ui.components.chat.composer.ComposerTextFieldSyncEffect
import io.github.mangi.eta.ui.components.chat.composer.composerHardwareKeyHandler
import io.github.mangi.eta.ui.components.chat.composer.drawComposerInlineTokenPills
import io.github.mangi.eta.ui.components.chat.composer.rememberComposerInputTransformation
import io.github.mangi.eta.ui.components.chat.composer.rememberComposerOutputTransformation
import io.github.mangi.eta.ui.model.ComposerCallbacks
import io.github.mangi.eta.ui.model.ComposerTriggerKind
import io.github.mangi.eta.ui.model.ComposerUiState
import io.github.mangi.eta.ui.components.SpeechDictationButton
import io.github.mangi.eta.ui.components.SpeechInputFeedback
import io.github.mangi.eta.ui.components.rememberSpeechInput
import io.github.mangi.eta.ui.components.runtimeShaderSupported
import io.github.mangi.eta.ui.components.shortLabel
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassPopupSizing
import top.yukonga.miuix.kmp.glass.GlassTransformPopup
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.glass.glassPopupAnchor
import top.yukonga.miuix.kmp.glass.glassPress
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import io.github.mangi.eta.ui.components.Glass
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.material.GlassShadows
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.material.agsl.MaterialAgsl
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme
import io.github.mangi.eta.ui.components.LocalChatImagePreviewer
import io.github.mangi.eta.ui.components.LocalRoleplayChat
import io.github.mangi.eta.ui.components.StatusError
import io.github.mangi.eta.ui.components.TopLayer
import io.github.mangi.eta.ui.components.color
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.components.label
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

// 低饱和紫色系：避免荧光紫的廉价感，靠明度层次而不是饱和度出质感。
// Ultra 开启时用紫色流光标示。
private val UltraBorderSoft = Color(0xFFC4A8F2)
private val UltraBorderMid = Color(0xFF9A7BDB)
private val UltraBorderHighlight = Color(0xFFEDE6FF)
private val UltraBorderDeep = Color(0xFF6E56CF)

// 流光 7.2 秒绕一圈，相位量化到每圈 216 步即 30fps：60/120Hz 屏幕
// 都整除，不跳帧；慢速流动下与全帧率观感一致，但静止聊天时不再
// 逼着整屏毛玻璃以屏幕刷新率重合成。
private const val UltraFlowStepsPerLap = 216
private const val UltraFlowLapMillis = 7200f

/**
 * 边框流光着色器：按边框弧长逐像素解析计算颜色/透明度，
 * 柔光、本体、高光丝、发丝底边四层在一次绘制里合成。
 *
 * 旧版把光弧切成小段逐段绘制，段间重叠处透明度叠加、平头笔帽在圆角处
 * 留楔形缝，看起来一段一段；段数压低省开销，段感反而更明显。着色器里
 * 整条弧数学上连续，没有段、没有缝、没有珠感，亮峰只沿周长匀速前进
 * 不回弹；绘制从每帧上百次 drawPath 降到沿边框窄带的几次 drawRect。
 *
 * 轮廓距离直接复用 miuix 官方 [MaterialAgsl.SilhouetteSdf]：玻璃容器是
 * GlassShape 的连续曲率（smoothing = 1）圆角，圆角瓦片比半径大
 * 1.53 倍、矮容器时还会被半高截断，自己按普通圆弧算 SDF 会在四角
 * 与玻璃边缘错开几 dp；扁平容器是普通圆角则传 smoothing = 0。
 * 流光中心线是轮廓向内偏 uInset 的等距线（sdf = -uInset）。
 */
private val UltraFlowShaderSource = MaterialAgsl.SilhouetteSdf + """
uniform float uInset;
uniform float uPhase;
uniform float uProgress;
uniform float uDensity;
uniform float3 uDeep;
uniform float3 uMid;
uniform float3 uSoft;
uniform float3 uHighlight;

float4 flowGradient(float t) {
    float3 deep = uDeep;
    float3 mid = uMid;
    float3 soft = uSoft;
    float3 highlight = uHighlight;
    if (t <= 0.0) return float4(deep, 0.0);
    if (t < 0.28) return float4(deep, mix(0.0, 0.55, t / 0.28));
    if (t < 0.55) {
        float k = (t - 0.28) / 0.27;
        return float4(mix(deep, mid, k), mix(0.55, 0.88, k));
    }
    if (t < 0.76) {
        float k = (t - 0.55) / 0.21;
        return float4(mix(mid, soft, k), mix(0.88, 1.0, k));
    }
    if (t < 0.92) {
        float k = (t - 0.76) / 0.16;
        return float4(mix(soft, highlight, k), mix(1.0, 0.85, k));
    }
    if (t < 1.0) {
        float k = (t - 0.92) / 0.08;
        return float4(mix(highlight, soft, k), mix(0.85, 0.0, k));
    }
    return float4(soft, 0.0);
}

float highlightFactor(float t) {
    if (t <= 0.0) return 0.0;
    if (t < 0.45) return t / 0.45 * 0.55;
    if (t < 0.78) return 0.55 + (t - 0.45) / 0.33 * 0.45;
    if (t < 1.0) return 1.0 - (t - 0.78) / 0.22;
    return 0.0;
}

float4 over(float4 dst, float3 rgb, float alpha) {
    float a = clamp(alpha, 0.0, 1.0);
    return float4(rgb * a + dst.rgb * (1.0 - a), a + dst.a * (1.0 - a));
}

float bandCoverage(float dist, float halfWidth) {
    return smoothstep(halfWidth + 0.75, halfWidth - 0.75, dist);
}

float4 addArc(float4 result, float u, float dist, float head, float breathing) {
    float delta = fract(head - u);
    if (delta <= 0.36) {
        float t = 1.0 - delta / 0.36;
        float4 grad = flowGradient(t);
        float bloomHalf = 2.75 * uDensity;
        float bloomCoverage = pow(clamp(1.0 - dist / bloomHalf, 0.0, 1.0), 1.5);
        result = over(
            result, grad.rgb,
            grad.a * 0.30 * bloomCoverage * uProgress * breathing
        );
        result = over(
            result, grad.rgb,
            grad.a * bandCoverage(dist, 0.8 * uDensity) * uProgress * breathing
        );
    }
    if (delta <= 0.2376) {
        float t = 1.0 - delta / 0.2376;
        result = over(
            result, uHighlight,
            highlightFactor(t) * 0.80 * bandCoverage(dist, 0.4 * uDensity)
                * uProgress * breathing
        );
    }
    return result;
}

half4 main(float2 fragCoord) {
    float2 center = in_size * 0.5;
    float2 p = fragCoord - center;
    // 与玻璃轮廓的等距线：中心线在轮廓内侧 uInset 处，四角与容器
    // 实际圆角（连续曲率或普通圆弧）严丝合缝，不再各算各的。
    float dist = abs(silhouetteSdf(fragCoord) + uInset);
    if (dist > 2.75 * uDensity + 1.0) return half4(0.0);

    // 沿边框周长的弧长位置：上边左到右、右边上到下、下边右到左、
    // 左边下到上。直边与圆角的分界按连续曲率瓦片（tile）取而不是按
    // 半径取——瓦片比半径大，曲线在距角 tile 处就开始弯，按半径分界
    // 会在四角出现弧长跳变。圆角段按绕瓦片内角的角度计，弧长取
    // 连续曲率曲线的实测值 1.4931 * tile（普通圆弧为 1.5708 * r），
    // 分界处与直边连续、整圈单调，亮峰不回弹也不跳边。
    float minHalf = min(center.x, center.y);
    float r = min(in_radii.x, minHalf);
    float tile = r;
    float corner = 1.5707963 * r;
    if (in_smoothing > 0.001 && r >= 0.5 && (minHalf - r) > 1.0) {
        tile = min(1.5286649 * r, minHalf);
        corner = 1.4931 * tile;
    }
    float2 inner = max(center - float2(tile), float2(0.0));
    float straightX = 2.0 * inner.x;
    float straightY = 2.0 * inner.y;
    float perimeter = 2.0 * straightX + 2.0 * straightY + 4.0 * corner;
    float s;
    if (abs(p.x) <= inner.x) {
        s = p.y < 0.0
            ? p.x + inner.x
            : straightX + 2.0 * corner + straightY + (inner.x - p.x);
    } else if (abs(p.y) <= inner.y) {
        s = p.x > 0.0
            ? straightX + corner + (p.y + inner.y)
            : 2.0 * straightX + straightY + 3.0 * corner + (inner.y - p.y);
    } else {
        float2 cornerCenter = float2(sign(p.x) * inner.x, sign(p.y) * inner.y);
        float angle = atan(p.y - cornerCenter.y, p.x - cornerCenter.x);
        if (p.x > 0.0 && p.y < 0.0) {
            s = straightX + (angle + 1.5707963) / 1.5707963 * corner;
        } else if (p.x > 0.0) {
            s = straightX + corner + straightY + angle / 1.5707963 * corner;
        } else if (p.y > 0.0) {
            s = 2.0 * straightX + straightY + 2.0 * corner
                + (angle - 1.5707963) / 1.5707963 * corner;
        } else {
            s = 2.0 * straightX + 2.0 * straightY + 3.0 * corner
                + (angle + 3.1415927) / 1.5707963 * corner;
        }
    }
    float u = s / perimeter;
    // 极轻微的呼吸感，避免机械匀速的电子感。
    float breathing = 0.96 + 0.04 * sin(uPhase * 12.5663706);

    float4 result = float4(0.0);
    // 极淡的发丝底边勾勒整圈轮廓，随 Ultra 开关淡入淡出。
    result = over(
        result, uSoft,
        0.50 * bandCoverage(dist, 0.4 * uDensity) * uProgress
    );
    // 两条完全等长、等亮、等宽的光弧，相差半个周长对着分布，
    // 同方向同速绕圈；不再是一条主弧加一条更短更淡的呼应弧。
    result = addArc(result, u, dist, uPhase, breathing);
    result = addArc(result, u, dist, uPhase + 0.5, breathing);
    return half4(result);
}
"""

/** 边框路径与周长测量缓存（着色器不可用时的回退绘制用）。 */
private class UltraFlowGeometry {
    var width: Float = -1f
    var height: Float = -1f
    var radius: Float = -1f
    var inset: Float = -1f
    var smoothing: Float = -1f
    var perimeter: Float = 0f
    val path: Path = Path()
    val measure: PathMeasure = PathMeasure()
}

/**
 * [MaterialAgsl.SilhouetteSdf] 的 Kotlin 复刻（回退路径采样轮廓用；
 * 着色器路径直接 include 官方片段）。负值在轮廓内。
 */
private fun ultraSilhouetteSdf(
    x: Float,
    y: Float,
    width: Float,
    height: Float,
    radius: Float,
    smoothing: Float,
): Float {
    val halfWidth = width * 0.5f
    val halfHeight = height * 0.5f
    val minHalf = min(halfWidth, halfHeight)
    val r = min(radius, minHalf)
    val px = abs(x - halfWidth)
    val py = abs(y - halfHeight)
    val dx = px - halfWidth + r
    val dy = py - halfHeight + r
    val box = min(max(dx, dy), 0f) + hypot(max(dx, 0f), max(dy, 0f)) - r
    if (smoothing <= 0.001f || r < 0.5f || (minHalf - r) <= 1f) return box
    val tile = min(1.5286649465560913f * r, minHalf)
    val offX = px - halfWidth
    val offY = py - halfHeight
    val qx = max(0f, (tile + offX) / tile)
    val qy = max(0f, (tile + offY) / tile)
    val hi = max(qx, qy)
    val ratio = if (hi == 0f) 0f else (min(qx, qy) / hi).coerceIn(0f, 1f)
    val fit = (((-0.7391197269f * ratio + 2.4034927648f) * ratio -
        2.4907319173f) * ratio + 0.4768708960f) * ratio + 0.4747847594f
    val length = hypot(qx, qy)
    val distBase = (length + 1f) -
        1f / (1f - ratio * ratio * length.coerceIn(0f, 1f) * fit)
    val supercircle = min(max(tile + offX, tile + offY), 0f) +
        tile * (distBase - 1f)
    return box + (supercircle - box) * smoothing
}

/**
 * 采样轮廓向内偏 [inset] 的等距线成路径（回退绘制用）：直边两端点
 * 加四角各 24 个采样点，采样点沿瓦片内角射线二分求 sdf = -inset，
 * 与着色器中心线同一条曲线，四角不另算一套圆弧。只在尺寸变化时重建。
 */
private fun buildUltraFlowPath(
    path: Path,
    width: Float,
    height: Float,
    radius: Float,
    inset: Float,
    smoothing: Float,
) {
    path.rewind()
    if (width <= 0f || height <= 0f) return
    val halfWidth = width * 0.5f
    val halfHeight = height * 0.5f
    val minHalf = min(halfWidth, halfHeight)
    val r = min(radius, minHalf)
    val tile = if (smoothing > 0.001f && r >= 0.5f && (minHalf - r) > 1f) {
        min(1.5286649465560913f * r, minHalf)
    } else {
        r
    }
    val innerX = max(halfWidth - tile, 0f)
    val innerY = max(halfHeight - tile, 0f)
    path.moveTo(halfWidth - innerX, inset)
    path.lineTo(halfWidth + innerX, inset)
    // 右上、右下、左下、左上四角：瓦片内角为圆心，角度顺时针扫 90°。
    val corners = arrayOf(
        floatArrayOf(innerX, -innerY, (-PI / 2).toFloat()),
        floatArrayOf(innerX, innerY, 0f),
        floatArrayOf(-innerX, innerY, (PI / 2).toFloat()),
        floatArrayOf(-innerX, -innerY, PI.toFloat()),
    )
    val segmentsPerCorner = 24
    for (corner in corners) {
        for (i in 1..segmentsPerCorner) {
            val angle = corner[2] + (PI / 2).toFloat() * i / segmentsPerCorner
            val dirX = cos(angle)
            val dirY = sin(angle)
            var lo = 0f
            var hi = tile * 1.6f + inset
            repeat(32) {
                val mid = (lo + hi) * 0.5f
                val sdf = ultraSilhouetteSdf(
                    x = halfWidth + corner[0] + mid * dirX,
                    y = halfHeight + corner[1] + mid * dirY,
                    width = width,
                    height = height,
                    radius = radius,
                    smoothing = smoothing,
                )
                if (sdf < -inset) lo = mid else hi = mid
            }
            path.lineTo(
                halfWidth + corner[0] + lo * dirX,
                halfHeight + corner[1] + lo * dirY,
            )
        }
    }
    path.close()
}

/**
 * 沿边框周长截取一段以 head 为前端的弧线整段绘制（回退路径用，
 * 每条弧一次绘制、仍连续不分段）。head 允许超出 [0, totalLength]。
 */
private fun DrawScope.drawUltraBorderSegment(
    measure: PathMeasure,
    segmentPath: Path,
    head: Float,
    segmentLength: Float,
    totalLength: Float,
    color: Color,
    stroke: Stroke,
    alpha: Float,
) {
    if (totalLength <= 0f || segmentLength <= 0f) return
    var normalizedHead = head % totalLength
    if (normalizedHead < 0f) normalizedHead += totalLength
    val start = normalizedHead - segmentLength
    segmentPath.rewind()
    if (start >= 0f) {
        measure.getSegment(start, normalizedHead, segmentPath, true)
    } else {
        measure.getSegment(totalLength + start, totalLength, segmentPath, true)
        measure.getSegment(0f, normalizedHead, segmentPath, false)
    }
    drawPath(path = segmentPath, color = color, alpha = alpha, style = stroke)
}

/**
 * Ultra 开启时只在输入框边框上加紫色流光的独立覆盖层：
 * 两条等长等亮的柔和光弧相差半个周长对着分布、沿边框缓慢绕圈；
 * 细发丝线宽、低饱和紫、两端渐隐，不改输入框底色和毛玻璃模糊。
 *
 * 独立层自带 graphicsLayer：30fps 相位更新只重绘流光层，不再逼
 * 整屏毛玻璃跟着重合成；progress 以 lambda 传入并只在绘制期读取，
 * 淡入淡出不重组输入框。光晕可超出边框（clip = false），
 * 绘制只覆盖边框一圈的窄带。
 */
@Composable
private fun UltraBorderFlowOverlay(
    progress: () -> Float,
    cornerRadiusDp: Float,
    // 与容器圆角同款：玻璃容器 GlassShape 连续曲率传 1，扁平普通圆角传 0。
    smoothing: Float,
    modifier: Modifier = Modifier,
) {
    val active by remember { derivedStateOf { progress() > 0.01f } }
    val phaseState = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        var startNanos = 0L
        var lastStep = -1
        while (true) {
            withFrameNanos { now ->
                if (startNanos == 0L) startNanos = now
                val elapsedMillis = (now - startNanos) / 1_000_000f
                val step = (elapsedMillis / UltraFlowLapMillis *
                    UltraFlowStepsPerLap).toInt()
                if (step != lastStep) {
                    lastStep = step
                    phaseState.floatValue =
                        (step % UltraFlowStepsPerLap).toFloat() /
                            UltraFlowStepsPerLap
                }
            }
        }
    }
    val shader = remember {
        if (!runtimeShaderSupported) {
            null
        } else {
            try {
                RuntimeShader(UltraFlowShaderSource)
            } catch (_: RuntimeException) {
                null
            }
        }
    }
    val shaderBrush = remember(shader) { shader?.let { ShaderBrush(it) } }
    val borderSoft = UltraBorderSoft
    val borderMid = UltraBorderMid
    val borderHighlight = UltraBorderHighlight
    val borderDeep = UltraBorderDeep
    val geometry = remember { UltraFlowGeometry() }
    val segmentPath = remember { Path() }
    val density = LocalDensity.current
    val baseStroke = remember(density) {
        Stroke(width = with(density) { 0.8.dp.toPx() }, cap = StrokeCap.Round)
    }
    val bloomStroke = remember(density) {
        Stroke(width = with(density) { 5.5.dp.toPx() }, cap = StrokeCap.Round)
    }
    val flowStroke = remember(density) {
        Stroke(width = with(density) { 1.6.dp.toPx() }, cap = StrokeCap.Round)
    }
    val highlightStroke = remember(density) {
        Stroke(width = with(density) { 0.8.dp.toPx() }, cap = StrokeCap.Round)
    }
    Box(
        modifier = modifier
            .graphicsLayer { clip = false }
            .drawWithContent {
                val flowProgress = progress()
                if (flowProgress <= 0.01f) return@drawWithContent
                val phase = phaseState.floatValue
                // 中心线贴在边框内侧 0.75dp，柔光由此向边框外溢出。
                val inset = 0.75.dp.toPx()
                val radius = cornerRadiusDp.dp.toPx()
                if (shader != null && shaderBrush != null &&
                    drawContext.canvas.nativeCanvas.isHardwareAccelerated
                ) {
                    shader.setFloatUniform("in_size", size.width, size.height)
                    shader.setFloatUniform("in_radii", radius, radius, radius, radius)
                    shader.setFloatUniform("in_smoothing", smoothing)
                    shader.setFloatUniform("uInset", inset)
                    shader.setFloatUniform("uPhase", phase)
                    shader.setFloatUniform("uProgress", flowProgress)
                    shader.setFloatUniform("uDensity", density.density)
                    shader.setFloatUniform("uDeep", borderDeep.red, borderDeep.green, borderDeep.blue)
                    shader.setFloatUniform("uMid", borderMid.red, borderMid.green, borderMid.blue)
                    shader.setFloatUniform("uSoft", borderSoft.red, borderSoft.green, borderSoft.blue)
                    shader.setFloatUniform(
                        "uHighlight",
                        borderHighlight.red,
                        borderHighlight.green,
                        borderHighlight.blue,
                    )
                    // 只画边框一圈的窄带（上下整宽、左右中间段，无重叠），
                    // 不整框跑着色器；pad 让光晕完整溢出边框外不被截断。
                    // band 必须盖住圆角斜边：斜边中点距上下/左右边都有
                    // 对角内缩（连续曲率 0.171*tile、圆弧 0.293*r）再加
                    // 光晕半径，旧版固定 4dp 把四角斜边漏在带外，流光
                    // 在四角断开、看起来与玻璃圆角对不上。
                    val pad = 4.dp.toPx()
                    val minHalf = size.minDimension / 2f
                    val clampedRadius = min(radius, minHalf)
                    val tile = if (smoothing > 0.001f && clampedRadius >= 0.5f &&
                        (minHalf - clampedRadius) > 1f
                    ) {
                        min(1.5286649465560913f * clampedRadius, minHalf)
                    } else {
                        clampedRadius
                    }
                    val diagonalInset = tile * if (tile > clampedRadius) 0.171f else 0.293f
                    val band = (diagonalInset + 3.5.dp.toPx())
                        .coerceIn(4.dp.toPx(), max(size.height / 2f, 4.dp.toPx()))
                    val bandHeight = band + pad
                    drawRect(
                        brush = shaderBrush,
                        topLeft = Offset(-pad, -pad),
                        size = Size(size.width + pad * 2f, bandHeight),
                    )
                    drawRect(
                        brush = shaderBrush,
                        topLeft = Offset(-pad, size.height - band),
                        size = Size(size.width + pad * 2f, bandHeight),
                    )
                    val sideHeight = (size.height - band * 2f).coerceAtLeast(0f)
                    if (sideHeight > 0f) {
                        drawRect(
                            brush = shaderBrush,
                            topLeft = Offset(-pad, band),
                            size = Size(bandHeight, sideHeight),
                        )
                        drawRect(
                            brush = shaderBrush,
                            topLeft = Offset(size.width - band, band),
                            size = Size(bandHeight, sideHeight),
                        )
                    }
                } else {
                    // 回退：非硬件画布/着色器不可用时每条弧整段一次绘制，
                    // 仍连续不分段，只是没有沿弧长的渐变。
                    if (geometry.width != size.width || geometry.height != size.height ||
                        geometry.radius != radius || geometry.inset != inset ||
                        geometry.smoothing != smoothing
                    ) {
                        geometry.width = size.width
                        geometry.height = size.height
                        geometry.radius = radius
                        geometry.inset = inset
                        geometry.smoothing = smoothing
                        buildUltraFlowPath(
                            path = geometry.path,
                            width = size.width,
                            height = size.height,
                            radius = radius,
                            inset = inset,
                            smoothing = smoothing,
                        )
                        geometry.measure.setPath(geometry.path, true)
                        geometry.perimeter = geometry.measure.length
                    }
                    drawPath(
                        path = geometry.path,
                        color = borderSoft,
                        alpha = 0.50f * flowProgress,
                        style = baseStroke,
                    )
                    val perimeter = geometry.perimeter
                    if (perimeter > 0f) {
                        val arcLength = perimeter * 0.36f
                        for (arcIndex in 0..1) {
                            val arcHead = phase * perimeter + arcIndex * perimeter * 0.5f
                            drawUltraBorderSegment(
                                measure = geometry.measure,
                                segmentPath = segmentPath,
                                head = arcHead,
                                segmentLength = arcLength,
                                totalLength = perimeter,
                                color = borderSoft,
                                stroke = bloomStroke,
                                alpha = 0.18f * flowProgress,
                            )
                            drawUltraBorderSegment(
                                measure = geometry.measure,
                                segmentPath = segmentPath,
                                head = arcHead,
                                segmentLength = arcLength,
                                totalLength = perimeter,
                                color = borderMid,
                                stroke = flowStroke,
                                alpha = 0.90f * flowProgress,
                            )
                            drawUltraBorderSegment(
                                measure = geometry.measure,
                                segmentPath = segmentPath,
                                head = arcHead,
                                segmentLength = arcLength * 0.66f,
                                totalLength = perimeter,
                                color = borderHighlight,
                                stroke = highlightStroke,
                                alpha = 0.80f * flowProgress,
                            )
                        }
                    }
                }
            },
    )
}

private val SendButtonVisualSize = ChatInputActionIconSize
private val StopIconSize = 10.dp

/**
 * Agent 输入器始终保持同一空间结构，聚焦、输入和执行过程只改变状态，不搬动操作入口。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AgentChatInputBar(
    conversationKey: String? = null,
    input: String,
    isCompacting: Boolean,
    contextUsage: AgentContextUsageUi,
    currentProviderId: String? = null,
    showContextUsage: Boolean,
    hasMessages: Boolean = showContextUsage,
    isStreaming: Boolean,
    reasoningEffort: ReasoningEffort,
    availableReasoningEfforts: List<ReasoningEffort>,
    pendingImages: List<PendingImageUi>,
    pendingFileReferences: List<PendingFileReferenceUi>,
    queuedMessages: List<QueuedMessageUi> = emptyList(),
    inputSyncVersion: Int = 0,
    focusInputOnSync: Boolean = true,
    quotedMessage: QuotedMessageUi? = null,
    onClearQuotedMessage: () -> Unit = {},
    isEditingMessage: Boolean,
    editHasLaterTurns: Boolean,
    preserveFollowingMessages: Boolean,
    onReasoningEffortChange: (ReasoningEffort) -> Unit,
    toolProfile: AgentToolProfile = AgentToolProfile.ALL,
    onToolProfileSelected: (AgentToolProfile) -> Unit = {},
    ultraEnabled: Boolean = false,
    onUltraChange: (Boolean) -> Unit = {},
    onCompactContext: () -> Unit,
    canCompactContext: Boolean,
    onOpenTokenUsageDashboard: () -> Unit = {},
    onSubmit: (String) -> Unit,
    onInterruptAndSubmit: (String) -> Unit = onSubmit,
    onSteerQueuedMessage: (String) -> Unit = {},
    onRecallQueuedMessage: (String, String) -> Unit = { _, _ -> },
    onRemoveQueuedMessage: (String) -> Unit = {},
    onStop: () -> Unit,
    onAttachImage: (String) -> Unit,
    onRemoveImage: (String) -> Unit,
    onAttachFiles: (List<String>) -> Unit,
    onAttachFolder: (String) -> Unit,
    onAttachFilePath: (String) -> Unit,
    onRemoveFileReference: (String) -> Unit,
    onCancelMessageEdit: () -> Unit,
    composerState: ComposerUiState = ComposerUiState(),
    composerCallbacks: ComposerCallbacks = ComposerCallbacks.Empty,
    onInputBarHeightChanged: ((Int) -> Unit)? = null,
    glassBackdrop: Backdrop? = null,
    placeholderOverride: String? = null,
    modifier: Modifier = Modifier,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val hapticFeedback = LocalHapticFeedback.current
    val focusRequester = remember { FocusRequester() }
    val textFieldState = rememberTextFieldState(initialText = input)
    val speechSettings by remember { SpeechSettingsRepository.settingsFlow() }.collectAsStateWithLifecycle(initialValue = null)
    val recognitionEnabled = speechSettings?.recognitionEnabled == true
    val dictation = rememberSpeechInput(
        onHoldResult = { recognized ->
            val spoken = recognized.trim()
            if (spoken.isEmpty()) return@rememberSpeechInput
            val draft = textFieldState.text.toString()
            val toSubmit = if (draft.isBlank()) {
                spoken
            } else {
                textFieldState.edit {
                    val range = selection
                    replace(range.min, range.max, spoken)
                    selection = TextRange(range.min + spoken.length)
                }
                textFieldState.text.toString().trim()
            }
            textFieldState.clearText()
            onSubmit(toSubmit)
        },
        onResult = { recognized ->
            textFieldState.edit {
                val range = selection
                replace(range.min, range.max, recognized)
                selection = TextRange(range.min + recognized.length)
            }
        },
    )
    val dictationState by dictation.state.collectAsStateWithLifecycle()
    var holdCancelling by remember { mutableStateOf(false) }
    val isHoldingSpeech =
        dictationState.active && dictationState.holdToTalk &&
            dictationState.phase != io.github.mangi.eta.agent.voice.ui.EtaSpeechPhase.RECOGNIZING
    LaunchedEffect(isHoldingSpeech) {
        if (!isHoldingSpeech) holdCancelling = false
    }
    var syncedConversationKey by remember { mutableStateOf(conversationKey) }
    LaunchedEffect(conversationKey) {
        if (conversationKey != syncedConversationKey) {
            syncedConversationKey = conversationKey
            dictation.cancel()
            if (textFieldState.text.toString() != input) {
                textFieldState.setTextAndPlaceCursorAtEnd(input)
            }
        }
    }
    LaunchedEffect(isEditingMessage, recognitionEnabled) { dictation.cancel() }
    var wasEditingMessage by remember { mutableStateOf(isEditingMessage) }
    var syncedVersion by remember { mutableIntStateOf(inputSyncVersion) }
    val canSend = textFieldState.text.isNotBlank() ||
        pendingImages.isNotEmpty() ||
        pendingFileReferences.isNotEmpty()

    // 输入预测：回复结束后生成的下一句占位。空输入时灰色显示，
    // 按空格（软键盘输入单个空格）或长按输入框填充，填充后可编辑、不会自动发送。
    val inputPredictions by InputPredictionStore.predictions.collectAsStateWithLifecycle()
    val predictionInteractionSource = remember { MutableInteractionSource() }
    val inputPrediction = conversationKey
        ?.takeIf { !isStreaming && !isEditingMessage }
        ?.let { inputPredictions[it] }
        ?.takeIf { it.isNotBlank() }
    val fillInputPrediction: () -> Unit = {
        val prediction = inputPrediction
        if (prediction != null && textFieldState.text.isBlank()) {
            textFieldState.setTextAndPlaceCursorAtEnd(prediction)
            InputPredictionStore.clear(conversationKey)
            focusRequester.requestFocus()
            keyboard?.show()
        }
    }
    LaunchedEffect(inputPrediction) {
        if (inputPrediction == null) return@LaunchedEffect
        snapshotFlow { textFieldState.text.toString() }.collect { text ->
            if (text == " ") fillInputPrediction()
        }
    }

    LaunchedEffect(isEditingMessage, inputSyncVersion) {
        // 编辑态与排队消息撤回由外部业务状态驱动；普通输入只保留在本地，避免每个字符把聊天舞台
        // 的消息流、滚动和 Markdown 一起带入重组。
        val versionChanged = inputSyncVersion != syncedVersion
        if (isEditingMessage || wasEditingMessage || versionChanged) {
            textFieldState.setTextAndPlaceCursorAtEnd(input)
        }
        if (isEditingMessage || (versionChanged && focusInputOnSync && (input.isNotEmpty() || quotedMessage != null))) {
            focusRequester.requestFocus()
            keyboard?.show()
        }
        wasEditingMessage = isEditingMessage
        syncedVersion = inputSyncVersion
    }

    ComposerTextFieldSyncEffect(
        textFieldState = textFieldState,
        composerState = composerState,
        callbacks = composerCallbacks,
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .onSizeChanged { size ->
                onInputBarHeightChanged?.invoke(size.height)
            },
    ) {
        if (recognitionEnabled) SpeechInputFeedback(dictation, holdCancelling = holdCancelling)
        // 子代理条：汇总运行中数量（前台+后台），后台结果完成后自动注入下一轮。
        val subagentJobs by SubagentBackgroundRegistry.jobs.collectAsStateWithLifecycle()
        val runningSubagents = subagentJobs.filter { it.running }
        val backgroundLabel = stringResource(R.string.subagent_background_running)
        AnimatedVisibility(
            visible = runningSubagents.isNotEmpty(),
            enter = fadeIn(tween(160)) + expandVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
                expandFrom = Alignment.Bottom,
            ),
            exit = fadeOut(tween(100)) + shrinkVertically(tween(150)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
                    .squircleSurface(
                        color = MiuixTheme.colorScheme.surfaceContainer,
                        cornerRadius = 16.dp,
                    )
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(
                        R.string.subagent_strip_running,
                        runningSubagents.size,
                    ) + runningSubagents.joinToString(" · ", prefix = " · ") { job ->
                        (if (job.background) "$backgroundLabel " else "") +
                            job.description.ifBlank { job.subagentType }
                    },
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        AnimatedVisibility(
            visible = queuedMessages.isNotEmpty(),
            enter = fadeIn(tween(160)) + expandVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
                expandFrom = Alignment.Bottom,
            ),
            exit = fadeOut(tween(100)) + shrinkVertically(tween(150)),
        ) {
            AgentChatQueueStrip(
                queuedMessages = queuedMessages,
                isStreaming = isStreaming,
                onSteer = onSteerQueuedMessage,
                onRecall = { id -> onRecallQueuedMessage(id, textFieldState.text.toString()) },
                onRemove = onRemoveQueuedMessage,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        AnimatedVisibility(
            visible = pendingFileReferences.isNotEmpty(),
            enter = fadeIn(tween(180)) + expandVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
                expandFrom = Alignment.Bottom,
            ),
            exit = fadeOut(tween(120)) + shrinkVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMedium,
                ),
                shrinkTowards = Alignment.Bottom,
            ),
        ) {
            PendingFileReferenceStrip(
                references = pendingFileReferences,
                onRemoveReference = onRemoveFileReference,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }

        AnimatedVisibility(
            visible = pendingImages.isNotEmpty(),
            enter = fadeIn(tween(180)) + expandVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
                expandFrom = Alignment.Bottom,
            ),
            exit = fadeOut(tween(120)) + shrinkVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMedium,
                ),
                shrinkTowards = Alignment.Bottom,
            ),
        ) {
            PendingImageStrip(
                images = pendingImages,
                onRemoveImage = onRemoveImage,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }

        AnimatedVisibility(
            visible = quotedMessage != null && !isEditingMessage,
            enter = fadeIn(tween(160)) + expandVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
                expandFrom = Alignment.Bottom,
            ),
            exit = fadeOut(tween(100)) + shrinkVertically(tween(140)),
        ) {
            quotedMessage?.let { quote ->
                QuotedMessageBar(
                    quote = quote,
                    onClear = onClearQuotedMessage,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
        }

        AnimatedVisibility(
            visible = isEditingMessage,
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(100)) + shrinkVertically(tween(140)),
        ) {
            Text(
                text = if (preserveFollowingMessages) {
                    stringResource(R.string.chat_edit_preserve_following)
                } else if (editHasLaterTurns) {
                    stringResource(R.string.chat_edit_replace_later)
                } else {
                    stringResource(R.string.chat_edit_replace_message)
                },
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                // 与输入框内正文同一起点（容器 10dp + 文本 8dp）。
                modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 8.dp),
            )
        }

        val flatShell = LocalChatShellMode.current == ChatShellMode.FlatMinimal
        val flatPalette = if (flatShell) rememberFlatChatPalette() else null
        val appearance = LocalAppearanceSettings.current
        val useLiquidGlassInput = flatPalette != null &&
            appearance.chatChromeStyle == ChatChromeStyle.LIQUID_GLASS &&
            glassBackdrop != null &&
            runtimeShaderSupported
        val liquidInputShape = remember { GlassShape(26.dp) }
        val focusManager = LocalFocusManager.current
        val density = LocalDensity.current
        var isInputFocused by remember { mutableStateOf(false) }
        var isThinkingPopupOpen by remember { mutableStateOf(false) }
        val imeBottomPx = WindowInsets.ime.getBottom(density)
        val imeTailThresholdPx = remember(density) { with(density) { 48.dp.roundToPx() } }
        var peakImeBottomPx by remember { mutableIntStateOf(0) }
        var prevImeBottomPx by remember { mutableIntStateOf(0) }
        var imeClosing by remember { mutableStateOf(false) }
        LaunchedEffect(imeBottomPx) {
            when {
                imeBottomPx > prevImeBottomPx -> {
                    peakImeBottomPx = maxOf(peakImeBottomPx, imeBottomPx)
                    imeClosing = false
                }
                imeBottomPx < prevImeBottomPx && peakImeBottomPx > 0 -> {
                    imeClosing = true
                }
            }
            val shouldClearEmptyFocus = isInputFocused &&
                peakImeBottomPx > 0 &&
                (imeBottomPx == 0 || (imeClosing && imeBottomPx <= imeTailThresholdPx)) &&
                textFieldState.text.isEmpty() &&
                pendingImages.isEmpty() &&
                pendingFileReferences.isEmpty() &&
                quotedMessage == null &&
                !isEditingMessage &&
                !isHoldingSpeech &&
                !isThinkingPopupOpen
            if (shouldClearEmptyFocus) {
                focusManager.clearFocus()
                peakImeBottomPx = 0
                imeClosing = false
            } else if (imeBottomPx == 0) {
                peakImeBottomPx = 0
                imeClosing = false
            }
            prevImeBottomPx = imeBottomPx
        }
        // 输入框常驻展开（两行：文本区 + 底部操作行），失焦/空文本也不缩成细条。
        val isFlatExpanded = true
        val expandProgress by animateFloatAsState(
            targetValue = if (isFlatExpanded) 1f else 0f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMedium,
            ),
            label = "flat_input_expand_progress",
        )
        val flatCornerRadius = lerp(28.dp, 24.dp, expandProgress)

        val isDark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
        val inputBg = if (!isDark && MiuixTheme.colorScheme.surfaceContainer == MiuixTheme.colorScheme.surface) {
            Color(0xFFF5F6F8)
        } else {
            MiuixTheme.colorScheme.surfaceContainer
        }
        val defaultInputBorderColor = flatPalette?.borderSubtle ?: MiuixTheme.colorScheme.outline.copy(alpha = 0.5f)
        val inputBorderColor by animateColorAsState(
            targetValue = when {
                isHoldingSpeech && holdCancelling -> StatusError.copy(alpha = 0.45f)
                isHoldingSpeech -> MiuixTheme.colorScheme.primary.copy(alpha = 0.38f)
                else -> defaultInputBorderColor
            },
            animationSpec = tween(durationMillis = 180),
            label = "input_container_border",
        )
        val inputBorderWidth by animateDpAsState(
            targetValue = if (isHoldingSpeech) 1.dp else if (flatShell) 0.75.dp else 0.5.dp,
            animationSpec = tween(durationMillis = 160),
            label = "input_container_border_width",
        )
        val inputShape = remember { GlassShape(24.dp) }
        // Ultra 边框流光的淡入淡出进度（只动边框，不动底色与模糊）；纯聊下熄灭。
        val ultraBorderProgressState = animateFloatAsState(
            targetValue = if (ultraEnabled && toolProfile != AgentToolProfile.PURE_CHAT) 1f else 0f,
            animationSpec = tween(durationMillis = 500),
            label = "ultra_border_progress",
        )
        var inputContainerTopPx by remember { mutableFloatStateOf(0f) }

        val enterToSend = appearance.enterToSendEnabled
        val submitDraftFromKeyboard: () -> Unit = {
            if (canSend && !isCompacting) {
                dictation.cancel()
                if (composerState.isPopupVisible) {
                    composerCallbacks.onDismissPopup()
                }
                val submittedText = textFieldState.text.toString()
                textFieldState.clearText()
                if (isStreaming) {
                    onInterruptAndSubmit(submittedText)
                } else {
                    onSubmit(submittedText)
                }
            }
        }

        val inputTextStyle = MiuixTheme.textStyles.body1.copy(
            lineHeight = 22.sp,
            lineHeightStyle = EditorialLineHeightStyle,
        )
        val character = LocalRoleplayChat.current
        val inputBoxContent: @Composable (Modifier) -> Unit = { boxModifier ->
            Box(
                modifier = boxModifier,
                contentAlignment = if (flatPalette != null && expandProgress < 0.35f) {
                    Alignment.CenterStart
                } else {
                    Alignment.TopStart
                },
            ) {
                if (textFieldState.text.isBlank()) {
                    val hintColor by animateColorAsState(
                        targetValue = when {
                            isHoldingSpeech && holdCancelling -> StatusError
                            isHoldingSpeech -> MiuixTheme.colorScheme.primary
                            else -> MiuixTheme.colorScheme.onSurfaceVariantSummary
                        },
                        animationSpec = tween(durationMillis = 150),
                        label = "input_hint_color",
                    )
                    if (inputPrediction != null && !isHoldingSpeech && character == null) {
                        Column {
                            Text(
                                text = inputPrediction,
                                style = inputTextStyle,
                                color = hintColor,
                                maxLines = 2,
                            )
                            Text(
                                text = stringResource(R.string.input_prediction_fill_hint),
                                style = MiuixTheme.textStyles.body2,
                                color = hintColor,
                                modifier = Modifier
                                    .padding(top = 2.dp)
                                    .background(
                                        MiuixTheme.colorScheme.onSurface.copy(alpha = 0.08f),
                                        RoundedCornerShape(6.dp),
                                    )
                                    .padding(horizontal = 6.dp, vertical = 1.dp),
                            )
                        }
                    } else {
                        Text(
                            text = when {
                                isHoldingSpeech && holdCancelling ->
                                    stringResource(R.string.speech_hold_release_to_cancel)
                                isHoldingSpeech -> stringResource(R.string.voice_release_to_send)
                                // 角色对话的占位文字跟随角色，避免“交给 Eta”打断沉浸感。
                                character != null && isStreaming ->
                                    stringResource(R.string.chat_character_typing, character.characterName)
                                character != null ->
                                    stringResource(R.string.chat_character_input_hint, character.characterName)
                                isStreaming -> stringResource(R.string.chat_eta_working)
                                !placeholderOverride.isNullOrBlank() -> placeholderOverride
                                hasMessages -> stringResource(R.string.chat_input_reply_hint)
                                else -> stringResource(R.string.chat_input_hint)
                            },
                            style = inputTextStyle,
                            color = hintColor,
                        )
                    }
                }
                val textScrollState = rememberScrollState()
                var textLayoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }
                val composerInputTransformation = rememberComposerInputTransformation(
                    textFieldState = textFieldState,
                    tokens = composerState.inlineTokens,
                    armedTokenId = composerState.armedTokenId,
                    onSyncInlineTokens = composerCallbacks.onSyncInlineTokens,
                )
                val composerOutputTransformation = rememberComposerOutputTransformation(
                    tokens = composerState.inlineTokens,
                    armedTokenId = composerState.armedTokenId,
                )
                BasicTextField(
                    state = textFieldState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (inputPrediction != null && textFieldState.text.isBlank()) {
                                Modifier.combinedClickable(
                                    interactionSource = predictionInteractionSource,
                                    indication = null,
                                    onClick = {
                                        focusRequester.requestFocus()
                                        keyboard?.show()
                                    },
                                    onLongClick = { fillInputPrediction() },
                                )
                            } else {
                                Modifier
                            },
                        )
                        .focusRequester(focusRequester)
                        .onFocusChanged { isInputFocused = it.isFocused }
                        .composerHardwareKeyHandler(
                            isPopupVisible = composerState.isPopupVisible,
                            isComposing = { textFieldState.composition != null },
                            callbacks = composerCallbacks,
                        )
                        .drawComposerInlineTokenPills(
                            textLayoutResultProvider = { textLayoutResult },
                            scrollState = textScrollState,
                            tokens = composerState.inlineTokens,
                            armedTokenId = composerState.armedTokenId,
                            primaryColor = MiuixTheme.colorScheme.primary,
                            isDark = isDark,
                        )
                        .onPreviewKeyEvent { keyEvent ->
                            if (inputPrediction != null &&
                                textFieldState.text.isBlank() &&
                                keyEvent.type == KeyEventType.KeyDown &&
                                keyEvent.key == Key.Spacebar
                            ) {
                                fillInputPrediction()
                                true
                            } else if (enterToSend && !composerState.isPopupVisible &&
                                keyEvent.type == KeyEventType.KeyDown &&
                                (keyEvent.key == Key.Enter || keyEvent.key == Key.NumPadEnter) &&
                                !keyEvent.isShiftPressed &&
                                !keyEvent.isCtrlPressed &&
                                !keyEvent.isAltPressed
                            ) {
                                submitDraftFromKeyboard()
                                true
                            } else {
                                false
                            }
                        },
                    inputTransformation = composerInputTransformation,
                    outputTransformation = composerOutputTransformation,
                    scrollState = textScrollState,
                    onTextLayout = { getResult -> textLayoutResult = getResult() },
                    keyboardOptions = KeyboardOptions(
                        imeAction = if (enterToSend) ImeAction.Send else ImeAction.Default,
                    ),
                    onKeyboardAction = if (enterToSend) {
                        KeyboardActionHandler { submitDraftFromKeyboard() }
                    } else {
                        null
                    },
                    textStyle = inputTextStyle.copy(color = MiuixTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
                    lineLimits = TextFieldLineLimits.MultiLine(
                        minHeightInLines = 1,
                        maxHeightInLines = 6,
                    ),
                )
                ComposerGhostArgumentHint(
                    hint = composerState.ghostArgumentHint,
                    leadingCommandToken = composerState.claimedCommandToken,
                    textLayoutResult = textLayoutResult,
                    scrollState = textScrollState,
                    textStyle = inputTextStyle,
                )
            }
        }


        Box(
            modifier = Modifier
                .fillMaxWidth()
                .onGloballyPositioned { coordinates ->
                    inputContainerTopPx = coordinates.boundsInWindow().top
                },
        ) {
            val containerModifier = Modifier
                .fillMaxWidth()
                .then(when {
                    useLiquidGlassInput -> {
                        Modifier
                            .fillMaxWidth()
                            .glassPanel(
                                backdrop = glassBackdrop,
                                shape = liquidInputShape,
                                style = cachedGlassStyle(isDark),
                                material = cachedGlassMaterial(isDark),
                                stroke = cachedGlassStroke(isDark),
                                shadow = GlassShadows.Float,
                                shading = false,
                            )
                            // 毛玻璃之上叠 tint，避免壁纸颜色（蓝天等）整块透出显得突兀；
                            // 只去加号/发送的圆形底，输入框本身的背景保留。
                            .background(
                                flatPalette.surfaceElevated.copy(alpha = if (isDark) 0.16f else 0.24f),
                                liquidInputShape,
                            )
                            .then(
                                if (isHoldingSpeech) {
                                    Modifier.border(inputBorderWidth, inputBorderColor, liquidInputShape)
                                } else {
                                    Modifier
                                },
                            )
                    }
                    flatPalette != null -> {
                        Modifier
                            .fillMaxWidth()
                            .flatInputContainer(
                                palette = flatPalette,
                                borderColor = inputBorderColor,
                                borderWidth = inputBorderWidth,
                                cornerRadius = flatCornerRadius,
                                chatBackground = appearance.chatBackground,
                                useHighlightBorder = !isHoldingSpeech,
                            )
                    }
                    else -> {
                        Modifier
                            .fillMaxWidth()
                            .glassPanel(
                                backdrop = glassBackdrop,
                                shape = inputShape,
                                style = cachedGlassStyle(isDark),
                                material = cachedGlassMaterial(isDark),
                                stroke = cachedGlassStroke(isDark),
                                shadow = GlassShadows.Regular,
                                shading = false,
                                fallback = Modifier
                                    .squircleSurface(
                                        color = inputBg,
                                        cornerRadius = 24.dp,
                                    )
                                    .squircleBorder(
                                        width = inputBorderWidth,
                                        color = inputBorderColor,
                                        cornerRadius = 24.dp,
                                    ),
                            )
                            .background(
                                inputBg.copy(alpha = if (isDark) 0.16f else 0.24f),
                                inputShape,
                            )
                            .then(
                                if (isHoldingSpeech && glassBackdrop != null && runtimeShaderSupported) {
                                    Modifier.border(inputBorderWidth, inputBorderColor, inputShape)
                                } else {
                                    Modifier
                                },
                            )
                    }
                })

            val triggerFromShortcut: (ComposerTriggerKind) -> Unit = { kind ->
                focusRequester.requestFocus()
                keyboard?.show()
                composerCallbacks.onTriggerShortcut(kind)
            }
            if (flatPalette != null) {
                val inputClickSource = remember { MutableInteractionSource() }
                val showStreamingSend = isStreaming && !isCompacting && canSend
                val submitCurrentDraft: (Boolean) -> Unit = { interrupt ->
                    if (canSend) {
                        dictation.cancel()
                        if (composerState.isPopupVisible) {
                            composerCallbacks.onDismissPopup()
                        }
                        val submittedText = textFieldState.text.toString()
                        textFieldState.clearText()
                        if (interrupt) {
                            onInterruptAndSubmit(submittedText)
                        } else {
                            onSubmit(submittedText)
                        }
                    }
                }
                val showPrimaryStop = isStreaming && !showStreamingSend
                val sendCircleSize = 32.dp
                val sendButtonColor by animateColorAsState(
                    targetValue = when {
                        showPrimaryStop -> flatPalette.accentBackground
                        canSend -> flatPalette.accentBackground
                        else -> flatPalette.disabledBackground
                    },
                    animationSpec = tween(durationMillis = 160),
                    label = "flat_send_button_color",
                )
                val innerActionBg = when {
                    useLiquidGlassInput -> if (isDark) {
                        Color.White.copy(alpha = 0.11f)
                    } else {
                        Color.Black.copy(alpha = 0.06f)
                    }
                    appearance.chatBackground.type != ChatBackgroundType.NONE ->
                        flatPalette.surfaceMuted.copy(alpha = 0.65f)
                    else -> flatPalette.surfaceMuted
                }

                // 单一固定 Layout：BasicTextField 永远锚定在槽位 0，展开/收起只调整摆放位置，不搬迁组合节点、绝不掉焦点。
                Layout(
                    modifier = containerModifier
                        .clipToBounds()
                        .padding(
                            horizontal = lerp(8.dp, 10.dp, expandProgress),
                            vertical = lerp(6.dp, 8.dp, expandProgress),
                        ),
                    content = {
                        // Slot 0: 输入框主体
                        inputBoxContent(
                            Modifier
                                .clickable(
                                    interactionSource = inputClickSource,
                                    indication = null,
                                ) {
                                    focusRequester.requestFocus()
                                    keyboard?.show()
                                }
                                .defaultMinSize(minHeight = lerp(38.dp, 36.dp, expandProgress))
                                .padding(
                                    horizontal = lerp(10.dp, 6.dp, expandProgress),
                                    vertical = 5.dp,
                                ),
                        )

                        // Slot 1: 左侧操作区（编辑取消 / +附件按钮 / 展开后的思考深度胶囊）
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (isEditingMessage) {
                                IconButton(
                                    onClick = onCancelMessageEdit,
                                    minWidth = ChatInputActionSize,
                                    minHeight = ChatInputActionSize,
                                ) {
                                    Icon(
                                        imageVector = MiuixIcons.Glass.Close,
                                        contentDescription = stringResource(R.string.ui_cancel_edit_c698df),
                                        modifier = Modifier.size(ChatInputActionIconSize),
                                        tint = MiuixTheme.colorScheme.onSurface,
                                    )
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    AgentAttachmentPickerButton(
                                        glassBackdrop = glassBackdrop,
                                        inputContainerTopPx = inputContainerTopPx,
                                        toolProfile = toolProfile,
                                        onToolProfileSelected = onToolProfileSelected,
                                        ultraEnabled = ultraEnabled,
                                        onUltraChange = onUltraChange,
                                        onAttachImage = onAttachImage,
                                        onAttachFiles = onAttachFiles,
                                        onAttachFolder = onAttachFolder,
                                        onAttachFilePath = onAttachFilePath,
                                        onTriggerCommand = { triggerFromShortcut(ComposerTriggerKind.SLASH) },
                                    )
                                }
                                if ((isFlatExpanded || expandProgress > 0.02f) && availableReasoningEfforts.isNotEmpty()) {
                                    val chipAlpha = ((expandProgress - 0.15f) / 0.85f).coerceIn(0f, 1f)
                                    Row(
                                        modifier = Modifier.graphicsLayer { alpha = chipAlpha },
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        ThinkingEffortChip(
                                            effort = reasoningEffort,
                                            options = availableReasoningEfforts,
                                            enabled = !isStreaming && expandProgress > 0.5f,
                                            glassBackdrop = glassBackdrop,
                                            inputContainerTopPx = inputContainerTopPx,
                                            onEffortChange = onReasoningEffortChange,
                                            onPopupVisibleChange = { isThinkingPopupOpen = it },
                                        )
                                    }
                                }
                            }
                        }

                        // Slot 2: 右侧操作区（上下文用量 / 语音 / 停止 / 发送）
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (showContextUsage && contextUsage.contextTokens != null) {
                                AgentContextUsageButton(
                                    usage = contextUsage,
                                    currentProviderId = currentProviderId,
                                    inputContainerTopPx = inputContainerTopPx,
                                    onCompact = onCompactContext,
                                    canCompact = canCompactContext && !isStreaming,
                                    onOpenTokenUsageDashboard = onOpenTokenUsageDashboard,
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                            }

                            if (!isFlatExpanded) {
                                when {
                                    isStreaming -> {
                                        Box(
                                            modifier = Modifier
                                                .size(36.dp)
                                                .clip(CircleShape)
                                                .clickable(onClick = onStop),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(34.dp)
                                                    .clip(CircleShape)
                                                    .background(flatPalette.accentBackground),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Stop,
                                                    contentDescription = stringResource(R.string.chat_stop),
                                                    modifier = Modifier.size(12.dp),
                                                    tint = flatPalette.accentForeground,
                                                )
                                            }
                                        }
                                    }
                                    recognitionEnabled -> {
                                        Box(
                                            modifier = Modifier
                                                .size(36.dp)
                                                .clip(CircleShape)
                                                .background(innerActionBg),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            SpeechDictationButton(
                                                controller = dictation,
                                                enabled = !isCompacting,
                                                holdCancelling = holdCancelling,
                                                onHoldCancellingChange = { holdCancelling = it },
                                            )
                                        }
                                    }
                                    else -> {
                                        Box(
                                            modifier = Modifier.size(36.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(34.dp)
                                                    .clip(CircleShape)
                                                    .background(flatPalette.disabledBackground),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.ArrowUpward,
                                                    contentDescription = stringResource(R.string.chat_send),
                                                    modifier = Modifier.size(17.dp),
                                                    tint = flatPalette.disabledForeground,
                                                )
                                            }
                                        }
                                    }
                                }
                            } else {
                                if (recognitionEnabled) {
                                    SpeechDictationButton(
                                        controller = dictation,
                                        enabled = !isCompacting,
                                        holdCancelling = holdCancelling,
                                        onHoldCancellingChange = { holdCancelling = it },
                                    )
                                    Spacer(modifier = Modifier.width(2.dp))
                                }

                                AnimatedVisibility(
                                    visible = showStreamingSend,
                                    enter = fadeIn(tween(140)) + scaleIn(tween(160), initialScale = 0.78f) + expandHorizontally(tween(160)),
                                    exit = fadeOut(tween(100)) + scaleOut(tween(120), targetScale = 0.78f) + shrinkHorizontally(tween(140)),
                                ) {
                                    IconButton(
                                        onClick = onStop,
                                        minWidth = ChatInputActionSize,
                                        minHeight = ChatInputActionSize,
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(SendButtonVisualSize)
                                                .clip(CircleShape)
                                                .background(MiuixTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Stop,
                                                contentDescription = stringResource(R.string.chat_stop),
                                                modifier = Modifier.size(StopIconSize),
                                                tint = MiuixTheme.colorScheme.onSurface,
                                            )
                                        }
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .combinedClickable(
                                            enabled = isStreaming || canSend,
                                            onClick = {
                                                if (showPrimaryStop) {
                                                    onStop()
                                                } else {
                                                    submitCurrentDraft(false)
                                                }
                                            },
                                            onLongClick = if (showStreamingSend) {
                                                {
                                                    hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    submitCurrentDraft(true)
                                                }
                                            } else {
                                                null
                                            },
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(sendCircleSize)
                                            .clip(CircleShape)
                                            .background(sendButtonColor),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        AnimatedContent(
                                            targetState = showPrimaryStop,
                                            transitionSpec = {
                                                (fadeIn(tween(130)) + scaleIn(tween(160), initialScale = 0.72f))
                                                    .togetherWith(
                                                        fadeOut(tween(90)) +
                                                            scaleOut(tween(110), targetScale = 0.72f),
                                                    )
                                            },
                                            label = "flat_send_stop_icon",
                                        ) { stopIcon ->
                                            Icon(
                                                imageVector = if (stopIcon) {
                                                    Icons.Rounded.Stop
                                                } else {
                                                    Icons.Rounded.ArrowUpward
                                                },
                                                contentDescription = when {
                                                    stopIcon -> stringResource(R.string.chat_stop)
                                                    isEditingMessage && preserveFollowingMessages -> stringResource(R.string.chat_save_message)
                                                    else -> stringResource(R.string.chat_send)
                                                },
                                                modifier = Modifier.size(if (stopIcon) 12.dp else 17.dp),
                                                tint = when {
                                                    stopIcon -> flatPalette.accentForeground
                                                    canSend -> flatPalette.accentForeground
                                                    else -> flatPalette.disabledForeground
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    },
                ) { measurables, constraints ->
                    val maxW = constraints.maxWidth
                    val loose = constraints.copy(minWidth = 0, minHeight = 0)
                    val leftPlaceable = measurables[1].measure(loose)
                    val rightPlaceable = measurables[2].measure(loose)
                    val progress = expandProgress
                    val collapsedLeftW = if (isEditingMessage) ChatInputActionSize.roundToPx() else 36.dp.roundToPx()
                    val collapsedLeftH = if (isEditingMessage) ChatInputActionSize.roundToPx() else 36.dp.roundToPx()
                    val collapsedInputW = (maxW - collapsedLeftW - rightPlaceable.width).coerceAtLeast(0)
                    val targetInputW = collapsedInputW + ((maxW - collapsedInputW) * progress).roundToInt()
                    val inputPlaceable = measurables[0].measure(
                        constraints.copy(minWidth = targetInputW, maxWidth = targetInputW, minHeight = 0),
                    )
                    val minCollapsedHeight = 40.dp.roundToPx()
                    val collapsedH = maxOf(minCollapsedHeight, collapsedLeftH, inputPlaceable.height, rightPlaceable.height)
                    val rowGap = 4.dp.roundToPx()
                    val bottomH = maxOf(leftPlaceable.height, rightPlaceable.height)
                    val expandedH = inputPlaceable.height + rowGap + bottomH
                    val totalH = collapsedH + ((expandedH - collapsedH) * progress).roundToInt()

                    layout(maxW, totalH) {
                        val inputX = (collapsedLeftW * (1f - progress)).roundToInt()
                        val collapsedInputY = (collapsedH - inputPlaceable.height) / 2
                        val inputY = (collapsedInputY * (1f - progress)).roundToInt()
                        inputPlaceable.placeRelative(inputX, inputY)

                        val bottomY = inputPlaceable.height + rowGap
                        val leftCollapsedY = (collapsedH - leftPlaceable.height) / 2
                        val leftExpandedY = bottomY + (bottomH - leftPlaceable.height) / 2
                        val leftY = leftCollapsedY + ((leftExpandedY - leftCollapsedY) * progress).roundToInt()
                        leftPlaceable.placeRelative(0, leftY)

                        val rightCollapsedY = (collapsedH - rightPlaceable.height) / 2
                        val rightExpandedY = bottomY + (bottomH - rightPlaceable.height) / 2
                        val rightY = rightCollapsedY + ((rightExpandedY - rightCollapsedY) * progress).roundToInt()
                        rightPlaceable.placeRelative(maxW - rightPlaceable.width, rightY)
                    }
                }
            } else {
                Column(
                    modifier = containerModifier.padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    inputBoxContent(
                        Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 36.dp)
                            .padding(horizontal = 6.dp, vertical = 5.dp),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (isEditingMessage) {
                            IconButton(
                                onClick = onCancelMessageEdit,
                                minWidth = ChatInputActionSize,
                                minHeight = ChatInputActionSize,
                            ) {
                                Icon(
                                    imageVector = MiuixIcons.Glass.Close,
                                    contentDescription = stringResource(R.string.ui_cancel_edit_c698df),
                                    modifier = Modifier.size(ChatInputActionIconSize),
                                    tint = MiuixTheme.colorScheme.onSurface,
                                )
                            }
                        } else {
                            AgentAttachmentPickerButton(
                                glassBackdrop = glassBackdrop,
                                inputContainerTopPx = inputContainerTopPx,
                                toolProfile = toolProfile,
                                onToolProfileSelected = onToolProfileSelected,
                                ultraEnabled = ultraEnabled,
                                onUltraChange = onUltraChange,
                                onAttachImage = onAttachImage,
                                onAttachFiles = onAttachFiles,
                                onAttachFolder = onAttachFolder,
                                onAttachFilePath = onAttachFilePath,
                                onTriggerCommand = { triggerFromShortcut(ComposerTriggerKind.SLASH) },
                            )

                            Spacer(modifier = Modifier.width(2.dp))

                            if (availableReasoningEfforts.isNotEmpty()) {
                                ThinkingEffortChip(
                                    effort = reasoningEffort,
                                    options = availableReasoningEfforts,
                                    enabled = !isStreaming,
                                    glassBackdrop = glassBackdrop,
                                    inputContainerTopPx = inputContainerTopPx,
                                    onEffortChange = onReasoningEffortChange,
                                )
                            }
                        }

                        Spacer(modifier = Modifier.weight(1f))

                        if (showContextUsage && contextUsage.contextTokens != null) {
                            AgentContextUsageButton(
                                usage = contextUsage,
                                currentProviderId = currentProviderId,
                                inputContainerTopPx = inputContainerTopPx,
                                onCompact = onCompactContext,
                                canCompact = canCompactContext && !isStreaming,
                                onOpenTokenUsageDashboard = onOpenTokenUsageDashboard,
                            )
                            Spacer(modifier = Modifier.width(2.dp))
                        }

                        if (recognitionEnabled) {
                            SpeechDictationButton(
                                controller = dictation,
                                enabled = !isCompacting,
                                holdCancelling = holdCancelling,
                                onHoldCancellingChange = { holdCancelling = it },
                            )
                            Spacer(modifier = Modifier.width(2.dp))
                        }

                        val showStreamingSend = isStreaming && !isCompacting && canSend
                        val submitCurrentDraft: (Boolean) -> Unit = { interrupt ->
                            if (canSend) {
                                dictation.cancel()
                                if (composerState.isPopupVisible) {
                                    composerCallbacks.onDismissPopup()
                                }
                                val submittedText = textFieldState.text.toString()
                                textFieldState.clearText()
                                if (interrupt) {
                                    onInterruptAndSubmit(submittedText)
                                } else {
                                    onSubmit(submittedText)
                                }
                            }
                        }

                        AnimatedVisibility(
                            visible = showStreamingSend,
                            enter = fadeIn(tween(140)) + scaleIn(tween(160), initialScale = 0.78f) + expandHorizontally(tween(160)),
                            exit = fadeOut(tween(100)) + scaleOut(tween(120), targetScale = 0.78f) + shrinkHorizontally(tween(140)),
                        ) {
                            IconButton(
                                onClick = onStop,
                                minWidth = ChatInputActionSize,
                                minHeight = ChatInputActionSize,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(SendButtonVisualSize)
                                        .clip(CircleShape)
                                        .background(MiuixTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Stop,
                                        contentDescription = stringResource(R.string.chat_stop),
                                        modifier = Modifier.size(StopIconSize),
                                        tint = MiuixTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }

                        val showPrimaryStop = isStreaming && !showStreamingSend
                        val sendCircleSize = 32.dp
                        val ink = MiuixTheme.colorScheme.onSurface.copy(alpha = 1f)
                        val sendButtonColor by animateColorAsState(
                            targetValue = when {
                                showPrimaryStop -> MiuixTheme.colorScheme.primary
                                canSend -> MiuixTheme.colorScheme.primary
                                else -> ink.copy(alpha = if (isDark) 0.08f else 0.06f)
                            },
                            animationSpec = tween(durationMillis = 160),
                            label = "send_button_color",
                        )
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .combinedClickable(
                                    enabled = isStreaming || canSend,
                                    onClick = {
                                        if (showPrimaryStop) {
                                            onStop()
                                        } else {
                                            submitCurrentDraft(false)
                                        }
                                    },
                                    onLongClick = if (showStreamingSend) {
                                        {
                                            hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                                            submitCurrentDraft(true)
                                        }
                                    } else {
                                        null
                                    },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(sendCircleSize)
                                    .clip(CircleShape)
                                    .background(sendButtonColor),
                                contentAlignment = Alignment.Center,
                            ) {
                                AnimatedContent(
                                    targetState = showPrimaryStop,
                                    transitionSpec = {
                                        (fadeIn(tween(130)) + scaleIn(tween(160), initialScale = 0.72f))
                                            .togetherWith(
                                                fadeOut(tween(90)) +
                                                    scaleOut(tween(110), targetScale = 0.72f)
                                            )
                                    },
                                    label = "send_stop_icon",
                                ) { stopIcon ->
                                    Icon(
                                        imageVector = if (stopIcon) {
                                            Icons.Rounded.Stop
                                        } else {
                                            Icons.Rounded.ArrowUpward
                                        },
                                        contentDescription = when {
                                            stopIcon -> stringResource(R.string.chat_stop)
                                            isEditingMessage && preserveFollowingMessages -> stringResource(R.string.chat_save_message)
                                            else -> stringResource(R.string.chat_send)
                                        },
                                        modifier = Modifier.size(if (stopIcon) 12.dp else 17.dp),
                                        tint = when {
                                            stopIcon -> MiuixTheme.colorScheme.surface
                                            canSend -> MiuixTheme.colorScheme.onPrimary
                                            else -> ink.copy(alpha = if (isDark) 0.28f else 0.24f)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
            // Ultra 边框流光独立覆盖层：画在容器裁剪之外，光晕可超出边框；
            // 自带图层隔离重绘，相位更新不逼毛玻璃重合成。
            UltraBorderFlowOverlay(
                progress = { ultraBorderProgressState.value },
                cornerRadiusDp = when {
                    useLiquidGlassInput -> 26f
                    flatPalette != null -> flatCornerRadius.value
                    else -> 24f
                },
                // 与容器同款圆角：GlassShape(26/24dp) 是连续曲率，
                // 扁平 RoundedCornerShape 是普通圆弧；传错四角就错位。
                smoothing = if (flatPalette != null && !useLiquidGlassInput) 0f else 1f,
                modifier = Modifier.matchParentSize(),
            )
        }
    }

}

/**
 * 思考强度胶囊：仅含开关两态时单击直接切换，支持多档强度时展开菜单并在胶囊上直接标明英文档位。
 */
@Composable
private fun ThinkingEffortChip(
    effort: ReasoningEffort,
    options: List<ReasoningEffort>,
    enabled: Boolean,
    glassBackdrop: Backdrop?,
    inputContainerTopPx: Float,
    onEffortChange: (ReasoningEffort) -> Unit,
    onPopupVisibleChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var showPopup by remember { mutableStateOf(false) }
    var chipTopPx by remember { mutableFloatStateOf(0f) }
    var chipBottomPx by remember { mutableFloatStateOf(0f) }
    var measuredPopupHeightPx by remember { mutableFloatStateOf(0f) }
    val active = effort != ReasoningEffort.OFF
    val interactive = enabled && options.size > 1
    val binaryToggleTarget = remember(options, effort) {
        if (options.size == 2 && ReasoningEffort.OFF in options) {
            options.firstOrNull { it != effort }
        } else {
            null
        }
    }
    val popupAnchor = rememberGlassPopupAnchor()
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(interactive) {
        if (!interactive) showPopup = false
    }
    LaunchedEffect(showPopup, interactive) {
        onPopupVisibleChange(showPopup && interactive)
    }
    DisposableEffect(Unit) {
        onDispose { onPopupVisibleChange(false) }
    }

    val flatShell = LocalChatShellMode.current == ChatShellMode.FlatMinimal
    val flatPalette = if (flatShell) rememberFlatChatPalette() else null
    val colors = MiuixTheme.colorScheme
    val isDark = colors.surface.luminance() < 0.5f
    val ink = colors.onSurface.copy(alpha = 1f)
    val contentColor by animateColorAsState(
        targetValue = when {
            flatPalette != null && active -> flatPalette.textPrimary
            flatPalette != null -> flatPalette.textSecondary
            active -> colors.primary
            else -> ink.copy(alpha = if (isDark) 0.58f else 0.54f)
        },
        animationSpec = tween(durationMillis = 160),
        label = "thinking_content",
    )
    val bgColor by animateColorAsState(
        targetValue = when {
            flatPalette != null -> flatPalette.surfaceMuted
            active -> colors.primary.copy(alpha = if (isDark) 0.18f else 0.10f)
            else -> ink.copy(alpha = if (isDark) 0.06f else 0.038f)
        },
        animationSpec = tween(durationMillis = 160),
        label = "thinking_bg",
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            flatPalette != null -> flatPalette.borderSubtle
            active -> colors.primary.copy(alpha = if (isDark) 0.30f else 0.22f)
            else -> ink.copy(alpha = if (isDark) 0.10f else 0.065f)
        },
        animationSpec = tween(durationMillis = 160),
        label = "thinking_border",
    )

    val chipLabel = if (flatShell) {
        when (effort) {
            ReasoningEffort.OFF -> stringResource(R.string.flat_reasoning_short_off)
            ReasoningEffort.DEFAULT -> stringResource(R.string.reasoning_chip_default)
            else -> "${stringResource(R.string.flat_reasoning_short_default)} · ${effort.shortLabel()}"
        }
    } else {
        when (effort) {
            ReasoningEffort.OFF -> stringResource(R.string.reasoning_chip_off)
            ReasoningEffort.DEFAULT -> stringResource(R.string.reasoning_chip_default)
            else -> effort.displayName
        }
    }
    val accessibilityLabel = stringResource(R.string.chat_reasoning_effort, effort.displayName)
    val interactionSource = remember { MutableInteractionSource() }
    // 思考强度菜单统一走 Miuix GlassTransformPopup，扁平壳也不再用自绘的 FlatSelectionPopup。
    val useTransformPopup = binaryToggleTarget == null
    val density = LocalDensity.current
    val estimatedPopupHeightPx = with(density) { 136.dp.toPx() }
    val popupLayout = rememberInputBarPopupLayout(
        inputContainerTopPx = inputContainerTopPx,
        anchorTopPx = chipTopPx,
        anchorBottomPx = chipBottomPx,
        measuredHeightPx = if (measuredPopupHeightPx > 0f) measuredPopupHeightPx else estimatedPopupHeightPx,
    )
    val chipContent: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = ImageVector.vectorResource(R.drawable.ic_atom),
                contentDescription = null,
                modifier = Modifier.size(14.5.dp),
                tint = contentColor,
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = chipLabel,
                style = MiuixTheme.textStyles.footnote1.copy(
                    fontSize = 12.5.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = contentColor,
                maxLines = 1,
            )
        }
    }

    Box(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .then(
                    if (useTransformPopup) {
                        Modifier.glassPopupAnchor(
                            anchor = popupAnchor,
                            cornerRadius = 15.dp,
                        )
                    } else {
                        Modifier
                    },
                )
                .onGloballyPositioned {
                    val bounds = it.boundsInWindow()
                    chipTopPx = bounds.top
                    chipBottomPx = bounds.bottom
                }
                .heightIn(min = 30.dp)
                .clip(CircleShape)
                .background(bgColor, CircleShape)
                .border(0.5.dp, borderColor, CircleShape)
                .glassPress(interactionSource, enabled = interactive)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    enabled = interactive,
                    role = Role.Button,
                    onClick = {
                        if (binaryToggleTarget != null) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onEffortChange(binaryToggleTarget)
                        } else {
                            showPopup = true
                        }
                    },
                )
                .semantics {
                    contentDescription = accessibilityLabel
                }
                .padding(horizontal = 10.dp, vertical = 5.dp),
        ) {
            chipContent()
        }
        if (binaryToggleTarget == null) {
            val overlayBackdrop = currentGlassOverlayBackdrop() ?: glassBackdrop
            TopLayer {
                GlassTransformPopup(
                    show = showPopup && interactive,
                    onDismissRequest = { showPopup = false },
                    anchor = popupAnchor,
                    backdrop = overlayBackdrop,
                    gap = popupLayout.gap,
                    sizing = GlassPopupSizing(maxHeight = popupLayout.maxHeight),
                    onMeasured = { measuredPopupHeightPx = it.height },
                    anchorContent = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .heightIn(min = 30.dp)
                                .clip(CircleShape)
                                .background(bgColor, CircleShape)
                                .border(0.5.dp, borderColor, CircleShape)
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            chipContent()
                        }
                    },
                ) {
                    // 思考强度改拉进度条：拖动按档位吸附，跨档即时生效并震动提示，
                    // 松手不关闭弹窗，点弹窗外关闭。
                    val selectedIndex = options.indexOf(effort).coerceAtLeast(0)
                    var sliderValue by remember(showPopup, options) {
                        mutableFloatStateOf(selectedIndex.toFloat())
                    }
                    Column(
                        modifier = Modifier
                            .width(264.dp)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = stringResource(R.string.flat_reasoning_depth_title),
                                style = MiuixTheme.textStyles.footnote1.copy(
                                    fontSize = 13.sp,
                                    lineHeight = 16.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = ink.copy(alpha = if (isDark) 0.72f else 0.68f),
                                maxLines = 1,
                            )
                            Text(
                                text = options[sliderValue.roundToInt().coerceIn(0, options.lastIndex)].displayName,
                                style = MiuixTheme.textStyles.footnote1.copy(
                                    fontSize = 13.sp,
                                    lineHeight = 16.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = colors.primary,
                                maxLines = 1,
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Slider(
                            value = sliderValue,
                            onValueChange = { raw ->
                                val snapped = raw.roundToInt().coerceIn(0, options.lastIndex)
                                if (snapped.toFloat() != sliderValue) {
                                    sliderValue = snapped.toFloat()
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    val target = options[snapped]
                                    if (target != effort) onEffortChange(target)
                                }
                            },
                            valueRange = 0f..options.lastIndex.toFloat(),
                        )
                        Row(modifier = Modifier.fillMaxWidth()) {
                            options.forEachIndexed { index, option ->
                                val selected = index == sliderValue.roundToInt()
                                Text(
                                    text = option.shortLabel(),
                                    style = MiuixTheme.textStyles.footnote2.copy(
                                        fontSize = 10.5.sp,
                                        lineHeight = 13.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    ),
                                    color = if (selected) {
                                        colors.primary
                                    } else {
                                        ink.copy(alpha = if (isDark) 0.48f else 0.44f)
                                    },
                                    maxLines = 1,
                                    modifier = Modifier.weight(1f),
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PendingImageStrip(
    images: List<PendingImageUi>,
    onRemoveImage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val imagePreviewer = LocalChatImagePreviewer.current
    val itemBounds = remember { HashMap<String, Rect>() }
    var previousCount by remember { mutableIntStateOf(images.size) }
    LaunchedEffect(images.size) {
        if (images.size > previousCount && images.isNotEmpty()) {
            listState.animateScrollToItem(images.lastIndex)
        }
        previousCount = images.size
    }
    LazyRow(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        itemsIndexed(
            items = images,
            key = { _, item -> item.id },
            contentType = { _, _ -> "pending-image" },
        ) { index, image ->
            Box(
                modifier = Modifier
                    .animateItem(
                        fadeInSpec = null,
                        placementSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMediumLow,
                        ),
                        fadeOutSpec = tween(durationMillis = 120),
                    )
                    .attachmentItemEntrance()
                    .size(64.dp)
                    .onGloballyPositioned { coords ->
                        if (coords.isAttached) itemBounds[image.id] = coords.boundsInWindow()
                    }
                    .graphicsLayer {
                        alpha = if (imagePreviewer?.isPresenting(PendingImagesGroupKey, index) == true) 0f else 1f
                    }
                    .clip(RoundedCornerShape(12.dp))
                    .background(MiuixTheme.colorScheme.surfaceContainer.copy(alpha = 0.85f))
                    .border(
                        width = 0.5.dp,
                        color = MiuixTheme.colorScheme.outline.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(12.dp),
                    )
                    .then(
                        if (imagePreviewer != null) {
                            Modifier.clickable {
                                imagePreviewer.open(
                                    images = images.map { it.dataUrl },
                                    initialIndex = index,
                                    groupKey = PendingImagesGroupKey,
                                    sourceBoundsProvider = { page -> images.getOrNull(page)?.let { itemBounds[it.id] } },
                                    sourceCornerRadius = 12.dp,
                                )
                            }
                        } else {
                            Modifier
                        },
                    ),
            ) {
                rememberDataUrlBitmap(image.dataUrl)?.let { bitmap ->
                    Image(
                        bitmap = bitmap,
                        contentDescription = stringResource(R.string.chat_view_image),
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                }
                // 可见圆点保持小巧，触控区放大到右上角 32dp，避免误触缩略图。
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(32.dp)
                        .clickable(interactionSource = null, indication = null) { onRemoveImage(image.id) },
                    contentAlignment = Alignment.TopEnd,
                ) {
                    Box(
                        modifier = Modifier
                            .padding(4.dp)
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.58f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.ui_remove_image_089db3),
                            modifier = Modifier.size(11.dp),
                            tint = Color.White,
                        )
                    }
                }
            }
        }
    }
}

private const val PendingImagesGroupKey = "pending_images_strip"

@Composable
private fun QuotedMessageBar(
    quote: QuotedMessageUi,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = rememberFlatChatPalette()
    val shape = RoundedCornerShape(16.dp)
    val roleLabel = stringResource(
        if (quote.role == "user") R.string.chat_quote_role_user else R.string.chat_quote_role_assistant,
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.surfaceElevated, shape)
            .border(0.5.dp, palette.borderSubtle, shape)
            .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(2.5.dp)
                .height(28.dp)
                .clip(RoundedCornerShape(percent = 50))
                .background(MiuixTheme.colorScheme.primary),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = roleLabel,
                style = MiuixTheme.textStyles.footnote2.copy(
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = MiuixTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = quote.preview,
                style = MiuixTheme.textStyles.footnote1.copy(fontSize = 12.5.sp),
                color = palette.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .clickable(onClick = onClear),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.chat_quote_clear),
                modifier = Modifier.size(15.dp),
                tint = palette.textSecondary,
            )
        }
    }
}
