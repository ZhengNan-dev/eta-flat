package io.github.mangi.eta.agent.overlay.ui

import android.view.MotionEvent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.overlay.AgentOverlayPhase
import io.github.mangi.eta.agent.overlay.AgentOverlayState
import io.github.mangi.eta.agent.overlay.localizedText
import io.github.mangi.eta.agent.virtualdisplay.VirtualDisplaySnapshot
import kotlin.math.abs
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text

/** 虚拟屏执行浮窗的三态：边缘细条 / 侧边微缩胶囊 / 可交互预览面板（对齐 aura-notify 设计）。 */
internal enum class VirtualDisplayCapsuleState { EDGE_TAB, CAPSULE, PANEL }

/** 主题自适应的浮窗配色（跟随深浅色模式）。 */
@Immutable
private data class VdPalette(
    val isDark: Boolean,
    val capsuleTop: Color,
    val capsuleBottom: Color,
    val panelFill: Color,
    val previewFill: Color,
    val headerTop: Color,
    val headerBottom: Color,
    val barTop: Color,
    val barBottom: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val chipFill: Color,
    val chipActiveFill: Color,
    val chipActiveContent: Color,
    val dotActive: Color,
    val dotPaused: Color,
    val stopColor: Color,
    val pill: Color,
    val tabStart: Color,
    val tabEnd: Color,
    val menuChipFill: Color,
)

private fun vdPalette(isDark: Boolean): VdPalette = if (isDark) {
    VdPalette(
        isDark = true,
        capsuleTop = Color(0xCC2A2E38),
        capsuleBottom = Color(0x99161920),
        panelFill = Color(0xCC12141A),
        previewFill = Color(0xFF0C0E13),
        headerTop = Color(0xE62A2E38),
        headerBottom = Color(0xBF1C1F27),
        barTop = Color(0xBF1C1F27),
        barBottom = Color(0xD92A2E38),
        textPrimary = Color(0xFFEDEFF5),
        textSecondary = Color(0xFFB7BEC9),
        chipFill = Color(0x22FFFFFF),
        chipActiveFill = Color(0xFFEDEFF5),
        chipActiveContent = Color(0xFF15171C),
        dotActive = Color(0xFF7FA6FF),
        dotPaused = Color(0xFFFFB45E),
        stopColor = Color(0xFFFF6B70),
        pill = Color(0x99D8DDE8),
        tabStart = Color(0xA6C9CED8),
        tabEnd = Color(0x8C9AA3B1),
        menuChipFill = Color(0xE62A2E38),
    )
} else {
    VdPalette(
        isDark = false,
        capsuleTop = Color(0xCCFFFFFF),
        capsuleBottom = Color(0x99E9EDF2),
        panelFill = Color(0xCCF2F3F8),
        previewFill = Color(0xFFF2F3F8),
        headerTop = Color(0xD9FFFFFF),
        headerBottom = Color(0xBFE9EBF2),
        barTop = Color(0xBFE9EBF2),
        barBottom = Color(0xD9FFFFFF),
        textPrimary = Color(0xFF1A1A1E),
        textSecondary = Color(0xFF3A3A40),
        chipFill = Color(0x14000000),
        chipActiveFill = Color(0xFF1A1A1E),
        chipActiveContent = Color(0xFFFFFFFF),
        dotActive = Color(0xFF4B67B4),
        dotPaused = Color(0xFFE8912D),
        stopColor = Color(0xFFE5484D),
        pill = Color(0x801A1A1E),
        tabStart = Color(0xA68A8A8E),
        tabEnd = Color(0x8C6E6E73),
        menuChipFill = Color(0xE6F7F7FA),
    )
}

/** 触摸跟踪：使用屏幕绝对坐标（rawX/rawY），窗口移动时不会因本地坐标偏移而拖慢跟手。 */
private class VdTouch {
    var downEventTime = 0L
    var lastRawX = 0f
    var lastRawY = 0f
    var totalDx = 0f
    var totalDy = 0f
    var dragging = false

    fun reset(event: MotionEvent) {
        downEventTime = event.eventTime
        lastRawX = event.rawX
        lastRawY = event.rawY
        totalDx = 0f
        totalDy = 0f
        dragging = false
    }
}

/**
 * 虚拟屏执行浮窗，参考 aura-notify CapsuleService 的悬浮窗设计：
 * - [VirtualDisplayCapsuleState.CAPSULE]：侧边微缩胶囊（2dp 细边框），实时虚拟屏预览；轻点展开预览面板，
 *   其余位置直接拖动窗口（绝对坐标跟手，无需长按）。
 * - [VirtualDisplayCapsuleState.EDGE_TAB]：6dp 可见细条（22dp 触摸窗），轻点或向内滑动恢复胶囊。
 * - [VirtualDisplayCapsuleState.PANEL]：顶部状态条 + 实时预览 + 底部手势条 + 右下角缩放角标；
 *   除底部横线（唯一收缩入口：上滑收成细条、横滑回胶囊）、右下角缩放角标和菜单按钮外，
 *   其余任意位置按住即可拖动窗口；点按预览区仍向虚拟屏派发点击。
 * 配色随深浅色模式自适应。
 */
@Composable
internal fun VirtualDisplayFloatingCapsule(
    state: AgentOverlayState,
    virtualDisplay: VirtualDisplaySnapshot,
    capsuleState: VirtualDisplayCapsuleState,
    sidebarRight: Boolean,
    onStateChange: (VirtualDisplayCapsuleState) -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onOpenEta: () -> Unit,
    onDragBy: (Float, Float) -> Unit,
    onDragEnd: () -> Unit,
    onResizeBy: (Float, Float) -> Unit,
    onResizeEnd: () -> Unit,
    onTapCanvas: (Float, Float, Boolean) -> Unit,
) {
    val isDark = rememberAgentOverlaySurfaceStyle().isDark
    val palette = remember(isDark) { vdPalette(isDark) }
    when (capsuleState) {
        VirtualDisplayCapsuleState.EDGE_TAB -> VdEdgeTab(palette, sidebarRight, onStateChange)
        VirtualDisplayCapsuleState.CAPSULE -> VdSidebarCapsule(
            palette = palette,
            virtualDisplay = virtualDisplay,
            onStateChange = onStateChange,
            onDragBy = onDragBy,
            onDragEnd = onDragEnd,
        )
        VirtualDisplayCapsuleState.PANEL -> VdPreviewPanel(
            palette = palette,
            state = state,
            virtualDisplay = virtualDisplay,
            sidebarRight = sidebarRight,
            onStateChange = onStateChange,
            onPause = onPause,
            onResume = onResume,
            onStop = onStop,
            onOpenEta = onOpenEta,
            onDragBy = onDragBy,
            onDragEnd = onDragEnd,
            onResizeBy = onResizeBy,
            onResizeEnd = onResizeEnd,
            onTapCanvas = onTapCanvas,
        )
    }
}

@Composable
private fun VdEdgeTab(
    palette: VdPalette,
    sidebarRight: Boolean,
    onStateChange: (VirtualDisplayCapsuleState) -> Unit,
) {
    val touch = remember { VdTouch() }
    val density = LocalDensity.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInteropFilter { event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        touch.reset(event)
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        touch.totalDx += event.rawX - touch.lastRawX
                        touch.totalDy += event.rawY - touch.lastRawY
                        touch.lastRawX = event.rawX
                        touch.lastRawY = event.rawY
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        val towardCenter = if (sidebarRight) -touch.totalDx else touch.totalDx
                        val tap = abs(touch.totalDx) < with(density) { 12.dp.toPx() } &&
                            abs(touch.totalDy) < with(density) { 12.dp.toPx() }
                        if (tap || towardCenter > with(density) { 20.dp.toPx() }) {
                            onStateChange(VirtualDisplayCapsuleState.CAPSULE)
                        }
                        true
                    }
                    MotionEvent.ACTION_CANCEL -> true
                    else -> false
                }
            },
        contentAlignment = if (sidebarRight) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Brush.horizontalGradient(listOf(palette.tabStart, palette.tabEnd))),
        )
    }
}

@Composable
private fun VdSidebarCapsule(
    palette: VdPalette,
    virtualDisplay: VirtualDisplaySnapshot,
    onStateChange: (VirtualDisplayCapsuleState) -> Unit,
    onDragBy: (Float, Float) -> Unit,
    onDragEnd: () -> Unit,
) {
    val frame = virtualDisplay.frame
    val touch = remember { VdTouch() }
    val slop = LocalViewConfiguration.current.touchSlop
    val density = LocalDensity.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .shadow(2.dp, RoundedCornerShape(22.dp))
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.verticalGradient(listOf(palette.capsuleTop, palette.capsuleBottom)))
            .padding(horizontal = 2.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(palette.previewFill)
            .pointerInteropFilter { event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        touch.reset(event)
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = event.rawX - touch.lastRawX
                        val dy = event.rawY - touch.lastRawY
                        touch.lastRawX = event.rawX
                        touch.lastRawY = event.rawY
                        touch.totalDx += dx
                        touch.totalDy += dy
                        if (!touch.dragging &&
                            touch.totalDx * touch.totalDx + touch.totalDy * touch.totalDy > slop * slop
                        ) {
                            touch.dragging = true
                        }
                        if (touch.dragging) onDragBy(dx, dy)
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        if (touch.dragging) {
                            onDragEnd()
                        } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                            val tapSlop = with(density) { 12.dp.toPx() }
                            if (abs(touch.totalDx) < tapSlop && abs(touch.totalDy) < tapSlop) {
                                onStateChange(VirtualDisplayCapsuleState.PANEL)
                            }
                        }
                        true
                    }
                    else -> false
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (frame != null) {
            Image(
                bitmap = frame,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            val label = virtualDisplay.appName.ifBlank { virtualDisplay.packageName }
            Text(
                text = label.take(1).ifBlank { "屏" },
                color = palette.dotActive,
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

/** 自由拖动用的通用触摸处理：按下后移动超过 touchSlop 即视为拖动窗口，否则松手视为点击。 */
@Composable
private fun rememberDragModifier(
    onDragBy: (Float, Float) -> Unit,
    onDragEnd: () -> Unit,
    onClick: (() -> Unit)? = null,
): Modifier {
    val touch = remember { VdTouch() }
    val slop = LocalViewConfiguration.current.touchSlop
    val density = LocalDensity.current
    return Modifier.pointerInteropFilter { event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touch.reset(event)
                true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - touch.lastRawX
                val dy = event.rawY - touch.lastRawY
                touch.lastRawX = event.rawX
                touch.lastRawY = event.rawY
                touch.totalDx += dx
                touch.totalDy += dy
                if (!touch.dragging &&
                    touch.totalDx * touch.totalDx + touch.totalDy * touch.totalDy > slop * slop
                ) {
                    touch.dragging = true
                }
                if (touch.dragging) onDragBy(dx, dy)
                true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (touch.dragging) {
                    onDragEnd()
                } else if (event.actionMasked == MotionEvent.ACTION_UP && onClick != null) {
                    val tapSlop = with(density) { 12.dp.toPx() }
                    if (abs(touch.totalDx) < tapSlop && abs(touch.totalDy) < tapSlop) onClick()
                }
                true
            }
            else -> false
        }
    }
}

@Composable
private fun VdPreviewPanel(
    palette: VdPalette,
    state: AgentOverlayState,
    virtualDisplay: VirtualDisplaySnapshot,
    sidebarRight: Boolean,
    onStateChange: (VirtualDisplayCapsuleState) -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onOpenEta: () -> Unit,
    onDragBy: (Float, Float) -> Unit,
    onDragEnd: () -> Unit,
    onResizeBy: (Float, Float) -> Unit,
    onResizeEnd: () -> Unit,
    onTapCanvas: (Float, Float, Boolean) -> Unit,
) {
    val paused = state.phase == AgentOverlayPhase.PAUSED
    val statusText = state.status.localizedText()
    val appLabel = virtualDisplay.appName.ifBlank { virtualDisplay.packageName }
    val frame = virtualDisplay.frame
    var buttonsShown by remember { mutableStateOf(false) }
    val resizeTouch = remember { VdTouch() }
    val canvasTouch = remember { VdTouch() }
    val slop = LocalViewConfiguration.current.touchSlop
    val density = LocalDensity.current
    val latestVirtualDisplay by rememberUpdatedState(virtualDisplay)
    var canvasPos by remember { mutableStateOf(Offset.Zero) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(18.dp))
            .background(palette.panelFill),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 顶部状态条（20dp）：状态点 + 状态词 | 三点菜单 | 虚拟屏应用名
            // 左右两段均可直接拖动窗口；中间三点轻点切换按钮条、按住也可拖动。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(20.dp)
                    .background(
                        Brush.verticalGradient(listOf(palette.headerTop, palette.headerBottom)),
                        RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 10.dp, bottomEnd = 10.dp),
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .then(rememberDragModifier(onDragBy = onDragBy, onDragEnd = onDragEnd))
                        .padding(start = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "●",
                        color = if (paused) palette.dotPaused else palette.dotActive,
                        fontSize = 8.sp,
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = statusText,
                        color = palette.textPrimary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    modifier = Modifier
                        .width(40.dp)
                        .height(16.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (buttonsShown) palette.chipActiveFill else palette.chipFill)
                        .then(
                            rememberDragModifier(
                                onDragBy = onDragBy,
                                onDragEnd = onDragEnd,
                                onClick = { buttonsShown = !buttonsShown },
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreHoriz,
                        contentDescription = null,
                        tint = if (buttonsShown) palette.chipActiveContent else palette.textPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .then(rememberDragModifier(onDragBy = onDragBy, onDragEnd = onDragEnd))
                        .padding(end = 12.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    Text(
                        text = appLabel,
                        color = palette.textSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 120.dp),
                    )
                }
            }

            // 实时预览：轻点 = 虚拟屏点击，按住拖动 = 移动窗口
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(palette.previewFill)
                    .onGloballyPositioned { coordinates ->
                        canvasPos = coordinates.positionInRoot()
                        canvasSize = coordinates.size
                    },
            ) {
                if (frame != null) {
                    Image(
                        bitmap = frame,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        filterQuality = FilterQuality.High,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(text = appLabel.ifBlank { "虚拟屏" }, color = palette.textSecondary, fontSize = 14.sp)
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInteropFilter { event ->
                            when (event.actionMasked) {
                                MotionEvent.ACTION_DOWN -> {
                                    canvasTouch.reset(event)
                                    true
                                }
                                MotionEvent.ACTION_MOVE -> {
                                    val dx = event.rawX - canvasTouch.lastRawX
                                    val dy = event.rawY - canvasTouch.lastRawY
                                    canvasTouch.lastRawX = event.rawX
                                    canvasTouch.lastRawY = event.rawY
                                    canvasTouch.totalDx += dx
                                    canvasTouch.totalDy += dy
                                    if (!canvasTouch.dragging &&
                                        canvasTouch.totalDx * canvasTouch.totalDx +
                                        canvasTouch.totalDy * canvasTouch.totalDy > slop * slop
                                    ) {
                                        canvasTouch.dragging = true
                                    }
                                    if (canvasTouch.dragging) onDragBy(dx, dy)
                                    true
                                }
                                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                                    if (canvasTouch.dragging) {
                                        onDragEnd()
                                    } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                                        if (buttonsShown) {
                                            buttonsShown = false
                                        } else {
                                            val aspect = frameAspect(latestVirtualDisplay)
                                            val local = Offset(event.x - canvasPos.x, event.y - canvasPos.y)
                                            val (nx, ny) = normalizeCanvasPoint(local, canvasSize, aspect)
                                            onTapCanvas(nx, ny, false)
                                        }
                                    }
                                    true
                                }
                                else -> false
                            }
                        },
                )

                if (buttonsShown) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 5.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(palette.menuChipFill)
                            .padding(horizontal = 7.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        VdMenuChip(
                            palette = palette,
                            glyph = "✎",
                            label = stringResource(R.string.overlay_supplement),
                            tint = palette.textPrimary,
                        ) {
                            buttonsShown = false
                            onOpenEta()
                        }
                        VdMenuChip(
                            palette = palette,
                            glyph = if (paused) "▶" else "❚❚",
                            label = stringResource(if (paused) R.string.overlay_resume else R.string.overlay_pause),
                            tint = palette.textPrimary,
                        ) {
                            buttonsShown = false
                            if (paused) onResume() else onPause()
                        }
                        VdMenuChip(
                            palette = palette,
                            glyph = "■",
                            label = stringResource(R.string.action_stop),
                            tint = palette.stopColor,
                        ) {
                            buttonsShown = false
                            onStop()
                        }
                    }
                }
            }

            // 底部手势条（16dp）：只有中间横线（红圈位置）上滑才收起为边缘细条、横滑回侧边胶囊；
            // 横线两侧的条带与其他位置一样可直接拖动窗口。
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(16.dp)
                    .background(
                        Brush.verticalGradient(listOf(palette.barTop, palette.barBottom)),
                        RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp, bottomStart = 18.dp, bottomEnd = 18.dp),
                    ),
            ) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .then(rememberDragModifier(onDragBy = onDragBy, onDragEnd = onDragEnd)),
                    )
                    // 仅此区域（中间横线的扩大触摸区）响应收缩手势
                    Box(
                        modifier = Modifier
                            .width(64.dp)
                            .fillMaxHeight()
                            .pointerInput(sidebarRight) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    var total = Offset.Zero
                                    var fired = false
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                        total += change.position - change.previousPosition
                                        if (!change.pressed) {
                                            change.consume()
                                            break
                                        }
                                        if (!fired) {
                                            val towardSide = if (sidebarRight) total.x else -total.x
                                            if (total.y < -30.dp.toPx() && abs(total.y) > abs(total.x)) {
                                                fired = true
                                                onStateChange(VirtualDisplayCapsuleState.EDGE_TAB)
                                            } else if (towardSide > 36.dp.toPx() && abs(towardSide) > abs(total.y)) {
                                                fired = true
                                                onStateChange(VirtualDisplayCapsuleState.CAPSULE)
                                            }
                                        }
                                        change.consume()
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(36.dp)
                                .height(3.dp)
                                .clip(RoundedCornerShape(1.5.dp))
                                .background(palette.pill),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .then(rememberDragModifier(onDragBy = onDragBy, onDragEnd = onDragEnd)),
                    )
                }
            }
        }

        // 右下角拖拽缩放角标：按下拖动任意调整预览窗口的绝对尺寸（无大小限制）
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .size(22.dp)
                .pointerInteropFilter { event ->
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            resizeTouch.reset(event)
                            true
                        }
                        MotionEvent.ACTION_MOVE -> {
                            val dx = event.rawX - resizeTouch.lastRawX
                            val dy = event.rawY - resizeTouch.lastRawY
                            resizeTouch.lastRawX = event.rawX
                            resizeTouch.lastRawY = event.rawY
                            if (dx != 0f || dy != 0f) onResizeBy(dx, dy)
                            true
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                            onResizeEnd()
                            true
                        }
                        else -> false
                    }
                },
            contentAlignment = Alignment.BottomEnd,
        ) {
            Text(
                text = "◢",
                color = palette.textSecondary.copy(alpha = 0.72f),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(end = 2.dp, bottom = 1.dp),
            )
        }
    }
}

@Composable
private fun VdMenuChip(
    palette: VdPalette,
    glyph: String,
    label: String,
    tint: Color,
    onClick: () -> Unit,
) {
    val touch = remember { VdTouch() }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(palette.chipFill)
            .pointerInteropFilter { event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        touch.reset(event)
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        touch.totalDx += event.rawX - touch.lastRawX
                        touch.totalDy += event.rawY - touch.lastRawY
                        touch.lastRawX = event.rawX
                        touch.lastRawY = event.rawY
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (abs(touch.totalDx) < 24f && abs(touch.totalDy) < 24f) onClick()
                        true
                    }
                    MotionEvent.ACTION_CANCEL -> true
                    else -> false
                }
            }
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(text = glyph, color = tint, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Text(text = label, color = tint, fontSize = 11.sp, maxLines = 1)
    }
}

private fun frameAspect(virtualDisplay: VirtualDisplaySnapshot): Float {
    val frame = virtualDisplay.frame
    if (frame != null && frame.height > 0) return frame.width.toFloat() / frame.height.toFloat()
    if (virtualDisplay.width > 0 && virtualDisplay.height > 0) {
        return virtualDisplay.width.toFloat() / virtualDisplay.height.toFloat()
    }
    return 9f / 19.5f
}

/** 把预览区内的触点换算成虚拟屏画布的归一化坐标（ContentScale.Fit 居中绘制）。 */
private fun normalizeCanvasPoint(point: Offset, containerSize: IntSize, aspect: Float): Pair<Float, Float> {
    val cw = containerSize.width.toFloat().coerceAtLeast(1f)
    val ch = containerSize.height.toFloat().coerceAtLeast(1f)
    val fitHeight = minOf(ch, cw / aspect)
    val drawnW = fitHeight * aspect
    val drawnH = fitHeight
    val offX = (cw - drawnW) / 2f
    val offY = (ch - drawnH) / 2f
    val nx = ((point.x - offX) / drawnW).coerceIn(0f, 1f)
    val ny = ((point.y - offY) / drawnH).coerceIn(0f, 1f)
    return nx to ny
}
