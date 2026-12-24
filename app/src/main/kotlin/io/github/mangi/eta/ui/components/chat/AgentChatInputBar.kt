package io.github.mangi.eta.ui.components.chat

import io.github.mangi.eta.ui.components.cachedGlassStyle
import io.github.mangi.eta.ui.components.cachedGlassMaterial
import io.github.mangi.eta.ui.components.cachedGlassStroke

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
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
import io.github.mangi.eta.ui.model.AgentContextUsageUi
import io.github.mangi.eta.ui.model.PendingFileReferenceUi
import io.github.mangi.eta.ui.model.PendingImageUi
import io.github.mangi.eta.ui.model.QueuedMessageUi
import io.github.mangi.eta.ui.model.QuotedMessageUi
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
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.glass.Close
import top.yukonga.miuix.kmp.material.GlassDefaults
import top.yukonga.miuix.kmp.material.GlassEdgeStrokes
import top.yukonga.miuix.kmp.material.GlassMaterials
import top.yukonga.miuix.kmp.material.GlassShadows
import top.yukonga.miuix.kmp.material.GlassShape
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
private val OrchestratorBorderDeep = Color(0xFF6E56CF)
private val OrchestratorBorderMid = Color(0xFF9A7BDB)
private val OrchestratorBorderSoft = Color(0xFFC4A8F2)
private val OrchestratorBorderHighlight = Color(0xFFEDE6FF)

/**
 * 沿边框周长截取一段以 head 为前端的弧线，跨越路径起点时分两段补齐。
 * head 允许超出 [0, totalLength]，内部取模归一化。
 */
private fun DrawScope.drawOrchestratorBorderSegment(
    measure: PathMeasure,
    segmentPath: Path,
    head: Float,
    segmentLength: Float,
    totalLength: Float,
    brush: Brush,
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
    drawPath(path = segmentPath, brush = brush, alpha = alpha, style = stroke)
}

/**
 * 流光弧在弧长比例 t（0=尾端，1=前端）处的颜色与透明度：尾部拖长、
 * 峰值偏向前端、两端平滑归零。按弧长取色而不是按直线投影取色，
 * 亮峰位置只随弧长单调前进，不会在上下边折叠处反向回弹。
 */
private fun orchestratorFlowColorAt(t: Float, maxAlpha: Float, fixedColor: Color?): Color {
    val alpha = maxAlpha.coerceIn(0f, 1f)
    if (fixedColor != null) {
        val factor = when {
            t <= 0f -> 0f
            t < 0.45f -> t / 0.45f * 0.55f
            t < 0.78f -> 0.55f + (t - 0.45f) / 0.33f * 0.45f
            t < 1f -> 1f - (t - 0.78f) / 0.22f
            else -> 0f
        }
        return fixedColor.copy(alpha = alpha * factor)
    }
    // 颜色停靠点与透明度系数停靠点一一对应，段内线性插值。
    val (from, to, localT, fromFactor, toFactor) = when {
        t <= 0f -> FlowStop(OrchestratorBorderDeep, OrchestratorBorderDeep, 0f, 0f, 0f)
        t < 0.28f -> FlowStop(
            OrchestratorBorderDeep, OrchestratorBorderDeep, t / 0.28f, 0f, 0.55f,
        )
        t < 0.55f -> FlowStop(
            OrchestratorBorderDeep, OrchestratorBorderMid, (t - 0.28f) / 0.27f, 0.55f, 0.88f,
        )
        t < 0.76f -> FlowStop(
            OrchestratorBorderMid, OrchestratorBorderSoft, (t - 0.55f) / 0.21f, 0.88f, 1f,
        )
        t < 0.92f -> FlowStop(
            OrchestratorBorderSoft, OrchestratorBorderHighlight, (t - 0.76f) / 0.16f, 1f, 0.85f,
        )
        t < 1f -> FlowStop(
            OrchestratorBorderHighlight, OrchestratorBorderSoft, (t - 0.92f) / 0.08f, 0.85f, 0f,
        )
        else -> FlowStop(OrchestratorBorderSoft, OrchestratorBorderSoft, 0f, 0f, 0f)
    }
    val color = androidx.compose.ui.graphics.lerp(from, to, localT)
    return color.copy(alpha = alpha * (fromFactor + (toFactor - fromFactor) * localT))
}

/** 流光渐变的一段停靠点：起止颜色、段内比例、起止透明度系数。 */
private data class FlowStop(
    val from: Color,
    val to: Color,
    val localT: Float,
    val fromFactor: Float,
    val toFactor: Float,
)

// 性能：流光每层只切固定少量小段。旧版每 1.5dp 一段，两条弧三层
// 合计每帧上千次 drawPath + 新建渐变画刷，是开销大头。颜色/透明度
// 沿弧长变化很平缓，每段约 9dp（柔光层更宽、更淡，约 18dp）且段间
// 首尾同色、平头相接，拼出来仍是一整条连续光弧，没有块感/珠感，
// 亮峰仍只沿周长单调前进。端点颜色与弧位置无关，预先算好常驻，
// 每帧不再逐段算色；淡入淡出改走 drawPath 的 alpha 参数。
private const val OrchestratorBloomSegments = 16
private const val OrchestratorFlowSegments = 32
private const val OrchestratorHighlightSegments = 20

private val OrchestratorBloomColors: List<Color> =
    List(OrchestratorBloomSegments + 1) { index ->
        orchestratorFlowColorAt(index.toFloat() / OrchestratorBloomSegments, 0.30f, null)
    }
private val OrchestratorFlowColors: List<Color> =
    List(OrchestratorFlowSegments + 1) { index ->
        orchestratorFlowColorAt(index.toFloat() / OrchestratorFlowSegments, 1.0f, null)
    }
private val OrchestratorHighlightColors: List<Color> =
    List(OrchestratorHighlightSegments + 1) { index ->
        orchestratorFlowColorAt(
            index.toFloat() / OrchestratorHighlightSegments,
            0.80f,
            OrchestratorBorderHighlight,
        )
    }

// 流光 7.2 秒绕一圈，相位量化到每圈 216 步即 30fps：60/120Hz 屏幕
// 都整除，不跳帧；慢速流动下与全帧率观感一致，但静止聊天时不再
// 逼着整屏毛玻璃以 120fps 重合成，这是待机开销的最大一项。
private const val OrchestratorFlowStepsPerLap = 216

/** 边框路径与周长测量缓存：尺寸/圆角不变时每帧直接复用，不重建路径、不重测周长。 */
private class OrchestratorFlowGeometry {
    var width: Float = -1f
    var height: Float = -1f
    var radius: Float = -1f
    var inset: Float = -1f
    var perimeter: Float = 0f
    val path: Path = Path()
    val measure: PathMeasure = PathMeasure()
}

/**
 * 画一条柔和渐隐的流光弧。颜色与透明度必须按弧长参数化：输入框宽而扁，
 * 长弧会同时覆盖上边与下边，若用尾端到前端的直线渐变，亮峰在投影折叠处
 * 会先反向移动再跳到另一边，看起来像回弹一下。因此把弧切成许多小段，
 * 每段用自己两端弧长位置的颜色做线性渐变，段内近似直线、段间首尾相接，
 * 拼出来仍是一整条连续流光，亮峰只沿周长匀速前进。
 */
private fun DrawScope.drawOrchestratorFlowArc(
    measure: PathMeasure,
    segmentPath: Path,
    head: Float,
    arcLength: Float,
    totalLength: Float,
    colors: List<Color>,
    alpha: Float,
    stroke: Stroke,
) {
    if (totalLength <= 0f || arcLength <= 0f || alpha <= 0f) return
    val tail = head - arcLength
    // 平头笔帽、段间首尾同色相接：圆头小段叠加透明度会一颗一颗，
    // 平头小段拼出来是一整条连续光弧，没有珠感。
    val segments = colors.size - 1
    val segmentLength = arcLength / segments
    for (index in 0 until segments) {
        val t0 = index.toFloat() / segments
        val t1 = (index + 1).toFloat() / segments
        val segmentTail = tail + arcLength * t0
        val segmentHead = tail + arcLength * t1
        var normalizedTail = segmentTail % totalLength
        if (normalizedTail < 0f) normalizedTail += totalLength
        var normalizedHead = segmentHead % totalLength
        if (normalizedHead < 0f) normalizedHead += totalLength
        val brush = Brush.linearGradient(
            colors = listOf(colors[index], colors[index + 1]),
            start = measure.getPosition(normalizedTail),
            end = measure.getPosition(normalizedHead),
        )
        drawOrchestratorBorderSegment(
            measure = measure,
            segmentPath = segmentPath,
            head = segmentHead,
            // 相邻小段极轻微重叠，避免段间出现缝隙；渐变连续，重叠不产生块感。
            segmentLength = segmentLength * 1.02f,
            totalLength = totalLength,
            brush = brush,
            stroke = stroke,
            alpha = alpha,
        )
    }
}

/**
 * 双阶段编排开启时只在输入框边框上加紫色流光：两条等长等亮的柔和光弧
 * 相差半个周长对着分布、沿边框缓慢绕圈；细发丝线宽、低饱和紫、两端渐隐，
 * 不改输入框底色和毛玻璃模糊。progress 控制淡入淡出。
 */
@Composable
private fun Modifier.orchestratorBorderFlow(progress: Float, cornerRadiusDp: Float): Modifier {
    val flowPhaseState = if (progress > 0.01f) {
        val transition = rememberInfiniteTransition(label = "orchestrator_border_flow")
        val rawPhaseState = transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                // 慢速绕圈：高级感来自克制，太快就像跑马灯。
                animation = tween(durationMillis = 7200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "orchestrator_border_flow_phase",
        )
        // 相位量化到 30fps 再进绘制期：量化值不变的帧不触发重绘，
        // 整屏毛玻璃不必跟着流光以屏幕刷新率重合成。
        remember(rawPhaseState) {
            derivedStateOf {
                (rawPhaseState.value * OrchestratorFlowStepsPerLap).toInt()
                    .toFloat() / OrchestratorFlowStepsPerLap
            }
        }
    } else {
        null
    }
    val geometry = remember { OrchestratorFlowGeometry() }
    val segmentPath = remember { Path() }
    val density = LocalDensity.current
    val baseStroke = remember(density) {
        Stroke(width = with(density) { 0.8.dp.toPx() }, cap = StrokeCap.Round)
    }
    // 流光各层用平头笔帽：圆头小段叠加会形成一颗一颗的珠感。
    val bloomStroke = remember(density) {
        // 柔光宽于边框并向外溢出几 dp；绘制层在容器裁剪之外，不会被切掉。
        Stroke(width = with(density) { 5.5.dp.toPx() }, cap = StrokeCap.Butt)
    }
    val flowStroke = remember(density) {
        Stroke(width = with(density) { 1.6.dp.toPx() }, cap = StrokeCap.Butt)
    }
    val highlightStroke = remember(density) {
        Stroke(width = with(density) { 0.8.dp.toPx() }, cap = StrokeCap.Butt)
    }
    if (progress <= 0.01f) return this
    return this.drawWithContent {
        drawContent()
        val flowPhase = flowPhaseState?.value ?: 0f
        // 极轻微的呼吸感，避免机械匀速的电子感。限帧后每秒只算 30 次。
        val breathing = 0.96f + 0.04f * sin(flowPhase * 4f * PI.toFloat())
        // 路径贴在边框线上（只内缩半个底边线宽），柔光由此向边框外溢出。
        val inset = 0.75.dp.toPx()
        val radius = (cornerRadiusDp.dp.toPx() - inset)
            .coerceIn(0f, (size.minDimension / 2f - inset).coerceAtLeast(0f))
        // 路径与周长只在尺寸/圆角变化时重建，静止时每帧零重建。
        if (geometry.width != size.width || geometry.height != size.height ||
            geometry.radius != radius || geometry.inset != inset
        ) {
            geometry.width = size.width
            geometry.height = size.height
            geometry.radius = radius
            geometry.inset = inset
            geometry.path.rewind()
            geometry.path.addRoundRect(
                RoundRect(
                    rect = Rect(
                        offset = Offset(inset, inset),
                        size = Size(size.width - inset * 2f, size.height - inset * 2f),
                    ),
                    cornerRadius = CornerRadius(radius, radius),
                ),
            )
            geometry.measure.setPath(geometry.path, true)
            geometry.perimeter = geometry.measure.length
        }
        // 极淡的发丝底边勾勒整圈轮廓，随编排开关淡入淡出。
        drawPath(
            path = geometry.path,
            color = OrchestratorBorderSoft,
            alpha = 0.50f * progress,
            style = baseStroke,
        )
        val perimeter = geometry.perimeter
        if (perimeter > 0f) {
            val head = flowPhase * perimeter
            // 两条完全等长、等亮、等宽的光弧，相差半个周长对着分布，
            // 同方向同速绕圈；不再是一条主弧加一条更短更淡的呼应弧。
            val arcLength = perimeter * 0.36f
            for (arcIndex in 0..1) {
                val arcHead = head + arcIndex * perimeter * 0.5f
                // 外层柔光：宽而极淡，只负责晕开，不形成粗描边。
                drawOrchestratorFlowArc(
                    measure = geometry.measure,
                    segmentPath = segmentPath,
                    head = arcHead,
                    arcLength = arcLength,
                    totalLength = perimeter,
                    colors = OrchestratorBloomColors,
                    alpha = progress * breathing,
                    stroke = bloomStroke,
                )
                // 光弧本体：细线、低饱和紫沿弧长渐变。
                drawOrchestratorFlowArc(
                    measure = geometry.measure,
                    segmentPath = segmentPath,
                    head = arcHead,
                    arcLength = arcLength,
                    totalLength = perimeter,
                    colors = OrchestratorFlowColors,
                    alpha = progress * breathing,
                    stroke = flowStroke,
                )
                // 内层高光丝：更细的近白紫，只在峰值附近隐约可见，两条弧一致。
                drawOrchestratorFlowArc(
                    measure = geometry.measure,
                    segmentPath = segmentPath,
                    head = arcHead,
                    arcLength = arcLength * 0.66f,
                    totalLength = perimeter,
                    colors = OrchestratorHighlightColors,
                    alpha = progress * breathing,
                    stroke = highlightStroke,
                )
            }
        }
    }
}

private val SendButtonVisualSize = ChatInputActionIconSize
private val SendIconSize = 16.dp
private val StopIconSize = 10.dp

/**
 * Agent 输入器始终保持同一空间结构，聚焦、输入和执行过程只改变状态，不搬动操作入口。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AgentChatInputBar(
    input: String,
    isCompacting: Boolean,
    contextUsage: AgentContextUsageUi,
    showContextUsage: Boolean,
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
    orchestratorEnabled: Boolean = false,
    onOrchestratorEnabledChange: (Boolean) -> Unit = {},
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
    LaunchedEffect(isEditingMessage, recognitionEnabled) { dictation.cancel() }
    var wasEditingMessage by remember { mutableStateOf(isEditingMessage) }
    var syncedVersion by remember { mutableIntStateOf(inputSyncVersion) }
    val canSend = textFieldState.text.isNotBlank() ||
        pendingImages.isNotEmpty() ||
        pendingFileReferences.isNotEmpty()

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

    Column(
        modifier = modifier
            .fillMaxWidth(),
    ) {
        if (recognitionEnabled) SpeechInputFeedback(dictation, holdCancelling = holdCancelling)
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
        val isFlatExpanded = isInputFocused ||
            textFieldState.text.isNotEmpty() ||
            pendingImages.isNotEmpty() ||
            pendingFileReferences.isNotEmpty() ||
            isEditingMessage ||
            isHoldingSpeech ||
            isThinkingPopupOpen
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
        // 双阶段编排边框流光的淡入淡出进度（只动边框，不动底色与模糊）。
        val orchestratorBorderProgress by animateFloatAsState(
            targetValue = if (orchestratorEnabled) 1f else 0f,
            animationSpec = tween(durationMillis = 500),
            label = "orchestrator_border_progress",
        )
        var inputContainerTopPx by remember { mutableFloatStateOf(0f) }

        val enterToSend = appearance.enterToSendEnabled
        val submitDraftFromKeyboard: () -> Unit = {
            if (canSend && !isCompacting) {
                dictation.cancel()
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
                            else -> stringResource(R.string.chat_input_hint)
                        },
                        style = inputTextStyle,
                        color = hintColor,
                    )
                }
                BasicTextField(
                    state = textFieldState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .onFocusChanged { isInputFocused = it.isFocused }
                        .onPreviewKeyEvent { keyEvent ->
                            if (enterToSend &&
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
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .onGloballyPositioned { coordinates ->
                    inputContainerTopPx = coordinates.boundsInWindow().top
                },
        ) {
            // 流光必须挂在修饰链最外层：玻璃/扁平容器都带圆角裁剪，
            // 挂在内层时超出边框的光晕会被容器切掉（底部硬截断）。
            val containerModifier = Modifier
                .fillMaxWidth()
                .orchestratorBorderFlow(
                    progress = orchestratorBorderProgress,
                    cornerRadiusDp = when {
                        useLiquidGlassInput -> 26f
                        flatPalette != null -> flatCornerRadius.value
                        else -> 24f
                    },
                )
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

            if (flatPalette != null) {
                val inputClickSource = remember { MutableInteractionSource() }
                val showStreamingSend = isStreaming && !isCompacting && canSend
                val submitCurrentDraft: (Boolean) -> Unit = { interrupt ->
                    if (canSend) {
                        dictation.cancel()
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
                                        orchestratorEnabled = orchestratorEnabled,
                                        onOrchestratorEnabledChange = onOrchestratorEnabledChange,
                                        onAttachImage = onAttachImage,
                                        onAttachFiles = onAttachFiles,
                                        onAttachFolder = onAttachFolder,
                                        onAttachFilePath = onAttachFilePath,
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
                                orchestratorEnabled = orchestratorEnabled,
                                onOrchestratorEnabledChange = onOrchestratorEnabledChange,
                                onAttachImage = onAttachImage,
                                onAttachFiles = onAttachFiles,
                                onAttachFolder = onAttachFolder,
                                onAttachFilePath = onAttachFilePath,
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
