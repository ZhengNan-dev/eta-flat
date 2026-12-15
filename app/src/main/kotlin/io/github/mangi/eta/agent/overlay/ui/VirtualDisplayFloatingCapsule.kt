package io.github.mangi.eta.agent.overlay.ui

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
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

/**
 * 虚拟屏执行浮窗，参考 aura-notify CapsuleService 的悬浮窗设计：
 * - [VirtualDisplayCapsuleState.CAPSULE]：105×171dp 侧边胶囊，实时虚拟屏微缩预览；
 *   轻点 / 向屏幕内侧滑动展开预览面板，向外侧滑动收成边缘细条，长按拖动窗口。
 * - [VirtualDisplayCapsuleState.EDGE_TAB]：6dp 可见细条（22dp 触摸窗），轻点或向内滑动恢复胶囊。
 * - [VirtualDisplayCapsuleState.PANEL]：顶部状态条（状态点 / 状态词 / 三点菜单 / 应用名）+ 可触摸/滑动的
 *   实时预览 + 底部手势条（上滑细条、横滑回胶囊）；三点菜单展开「补充 / 暂停·恢复 / 停止」。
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
    onTapCanvas: (Float, Float, Boolean) -> Unit,
    onSwipeCanvas: (Float, Float, Float, Float, Int) -> Unit,
) {
    when (capsuleState) {
        VirtualDisplayCapsuleState.EDGE_TAB -> VdEdgeTab(sidebarRight, onStateChange)
        VirtualDisplayCapsuleState.CAPSULE -> VdSidebarCapsule(
            virtualDisplay = virtualDisplay,
            sidebarRight = sidebarRight,
            onStateChange = onStateChange,
            onDragBy = onDragBy,
            onDragEnd = onDragEnd,
        )
        VirtualDisplayCapsuleState.PANEL -> VdPreviewPanel(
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
            onTapCanvas = onTapCanvas,
            onSwipeCanvas = onSwipeCanvas,
        )
    }
}

@Composable
private fun VdEdgeTab(
    sidebarRight: Boolean,
    onStateChange: (VirtualDisplayCapsuleState) -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(sidebarRight) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var total = Offset.Zero
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        total += change.position - change.previousPosition
                        if (!change.pressed) {
                            change.consume()
                            break
                        }
                        change.consume()
                    }
                    val towardCenter = if (sidebarRight) -total.x else total.x
                    val tap = abs(total.x) < 12.dp.toPx() && abs(total.y) < 12.dp.toPx()
                    if (tap || towardCenter > 20.dp.toPx()) {
                        onStateChange(VirtualDisplayCapsuleState.CAPSULE)
                    }
                }
            },
        contentAlignment = if (sidebarRight) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Brush.horizontalGradient(listOf(Color(0xA68A8A8E), Color(0x8C6E6E73)))),
        )
    }
}

@Composable
private fun VdSidebarCapsule(
    virtualDisplay: VirtualDisplaySnapshot,
    sidebarRight: Boolean,
    onStateChange: (VirtualDisplayCapsuleState) -> Unit,
    onDragBy: (Float, Float) -> Unit,
    onDragEnd: () -> Unit,
) {
    val frame = virtualDisplay.frame
    Box(
        modifier = Modifier
            .fillMaxSize()
            .shadow(3.dp, RoundedCornerShape(24.dp))
            .clip(RoundedCornerShape(24.dp))
            .background(Brush.verticalGradient(listOf(Color(0x8CFFFFFF), Color(0x66E9EDF2))))
            .padding(7.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFFF2F3F8))
            .pointerInput(sidebarRight) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val downAt = System.currentTimeMillis()
                    var total = Offset.Zero
                    var dragging = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        val delta = change.position - change.previousPosition
                        total += delta
                        if (!change.pressed) {
                            change.consume()
                            break
                        }
                        if (!dragging &&
                            System.currentTimeMillis() - downAt >= 350L &&
                            total.getDistance() >= viewConfiguration.touchSlop
                        ) {
                            dragging = true
                        }
                        if (dragging) {
                            onDragBy(delta.x, delta.y)
                            change.consume()
                        }
                    }
                    if (dragging) {
                        onDragEnd()
                    } else if (abs(total.x) > 20.dp.toPx() && abs(total.x) > abs(total.y)) {
                        val towardEdge = if (sidebarRight) total.x else -total.x
                        onStateChange(
                            if (towardEdge > 0) VirtualDisplayCapsuleState.EDGE_TAB
                            else VirtualDisplayCapsuleState.PANEL,
                        )
                    } else if (abs(total.x) < 12.dp.toPx() && abs(total.y) < 12.dp.toPx()) {
                        onStateChange(VirtualDisplayCapsuleState.PANEL)
                    }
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
                color = Color(0xFF4B67B4),
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun VdPreviewPanel(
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
    onTapCanvas: (Float, Float, Boolean) -> Unit,
    onSwipeCanvas: (Float, Float, Float, Float, Int) -> Unit,
) {
    val paused = state.phase == AgentOverlayPhase.PAUSED
    val statusText = state.status.localizedText()
    val appLabel = virtualDisplay.appName.ifBlank { virtualDisplay.packageName }
    val frame = virtualDisplay.frame
    var buttonsShown by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xCCF2F3F8)),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 顶部状态条：状态点 + 状态词（左） | 三点菜单（中） | 虚拟屏应用名（右）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(24.dp)
                    .background(
                        Brush.verticalGradient(listOf(Color(0xD9FFFFFF), Color(0xBFE9EBF2))),
                        RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 12.dp, bottomEnd = 12.dp),
                    )
                    .pointerInput(Unit) {
                        awaitEachGesture { awaitFirstDown(requireUnconsumed = false).consume() }
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "●",
                        color = if (paused) Color(0xFFE8912D) else Color(0xFF4B67B4),
                        fontSize = 9.sp,
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = statusText,
                        color = Color(0xFF1A1A1E),
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    modifier = Modifier
                        .width(44.dp)
                        .height(20.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (buttonsShown) Color(0xFF1A1A1E) else Color(0x14000000))
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val downAt = System.currentTimeMillis()
                                var total = Offset.Zero
                                var dragging = false
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    val delta = change.position - change.previousPosition
                                    total += delta
                                    if (!change.pressed) {
                                        change.consume()
                                        break
                                    }
                                    if (!dragging &&
                                        System.currentTimeMillis() - downAt >= 175L &&
                                        total.getDistance() >= viewConfiguration.touchSlop
                                    ) {
                                        dragging = true
                                    }
                                    if (dragging) {
                                        onDragBy(delta.x, delta.y)
                                        change.consume()
                                    }
                                }
                                if (dragging) {
                                    onDragEnd()
                                } else if (abs(total.x) < 12.dp.toPx() && abs(total.y) < 12.dp.toPx()) {
                                    buttonsShown = !buttonsShown
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreHoriz,
                        contentDescription = null,
                        tint = if (buttonsShown) Color.White else Color(0xFF1A1A1E),
                        modifier = Modifier.size(18.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 14.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    Text(
                        text = appLabel,
                        color = Color(0xFF3A3A40),
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 120.dp),
                    )
                }
            }

            // 实时预览 + 触摸/滑动手势 + 隐藏按钮条
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(Color(0xFFF2F3F8)),
            ) {
                if (frame != null) {
                    Image(
                        bitmap = frame,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(text = appLabel.ifBlank { "虚拟屏" }, color = Color(0xFF8A8F99), fontSize = 14.sp)
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(virtualDisplay.frame) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val downAt = System.currentTimeMillis()
                                val start = down.position
                                var end = start
                                var total = Offset.Zero
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    total += change.position - change.previousPosition
                                    end = change.position
                                    if (!change.pressed) {
                                        change.consume()
                                        break
                                    }
                                    change.consume()
                                }
                                if (buttonsShown) {
                                    buttonsShown = false
                                    return@awaitEachGesture
                                }
                                val aspect = frameAspect(virtualDisplay)
                                val (nx, ny) = normalizeCanvasPoint(start, size, aspect)
                                val (ex, ey) = normalizeCanvasPoint(end, size, aspect)
                                val duration = (System.currentTimeMillis() - downAt).coerceAtLeast(80L).toInt()
                                if (total.getDistance() < viewConfiguration.touchSlop) {
                                    onTapCanvas(nx, ny, false)
                                } else {
                                    onSwipeCanvas(nx, ny, ex, ey, duration)
                                }
                            }
                        },
                )

                if (buttonsShown) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 6.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color(0xE6F7F7FA))
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        VdMenuChip(
                            glyph = "✎",
                            label = stringResource(R.string.overlay_supplement),
                            tint = Color(0xFF1A1A1E),
                        ) {
                            buttonsShown = false
                            onOpenEta()
                        }
                        VdMenuChip(
                            glyph = if (paused) "▶" else "❚❚",
                            label = stringResource(if (paused) R.string.overlay_resume else R.string.overlay_pause),
                            tint = Color(0xFF1A1A1E),
                        ) {
                            buttonsShown = false
                            if (paused) onResume() else onPause()
                        }
                        VdMenuChip(
                            glyph = "■",
                            label = stringResource(R.string.action_stop),
                            tint = Color(0xFFE5484D),
                        ) {
                            buttonsShown = false
                            onStop()
                        }
                    }
                }
            }

            // 底部手势条：上滑收成边缘细条，横滑回侧边胶囊
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(24.dp)
                    .background(
                        Brush.verticalGradient(listOf(Color(0xBFE9EBF2), Color(0xD9FFFFFF))),
                        RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp, bottomStart = 18.dp, bottomEnd = 18.dp),
                    )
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
                                    if (total.y < -36.dp.toPx() && abs(total.y) > abs(total.x)) {
                                        fired = true
                                        onStateChange(VirtualDisplayCapsuleState.EDGE_TAB)
                                    } else if (towardSide > 40.dp.toPx() && abs(towardSide) > abs(total.y)) {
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
                        .width(40.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color(0x801A1A1E)),
                )
            }
        }
    }
}

@Composable
private fun VdMenuChip(
    glyph: String,
    label: String,
    tint: Color,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFFFFFFFF))
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var moved = Offset.Zero
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        moved += change.position - change.previousPosition
                        if (!change.pressed) {
                            change.consume()
                            break
                        }
                        change.consume()
                    }
                    if (abs(moved.x) < 12.dp.toPx() && abs(moved.y) < 12.dp.toPx()) onClick()
                }
            }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(text = glyph, color = tint, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Text(text = label, color = tint, fontSize = 12.sp, maxLines = 1)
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
