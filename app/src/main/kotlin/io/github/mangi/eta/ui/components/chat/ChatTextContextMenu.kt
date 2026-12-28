package io.github.mangi.eta.ui.components.chat

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.MutatorMutex
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.contextmenu.data.ProcessTextKey
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuComponent
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuData
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuItem
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuKeys
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuSession
import androidx.compose.foundation.text.contextmenu.provider.LocalTextContextMenuToolbarProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuDataProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import io.github.mangi.eta.ui.components.chat.shell.FlatChatPalette
import io.github.mangi.eta.ui.components.chat.shell.rememberFlatChatPalette
import kotlin.math.roundToInt
import kotlinx.coroutines.channels.Channel
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 聊天消息区与选词抽屉专用的极简自绘选字胶囊浮条宿主。
 *
 * 通过接管 Compose 原生 [LocalTextContextMenuToolbarProvider]，彻底过滤第三方应用注入的
 * `ACTION_PROCESS_TEXT` 杂乱项，将高频动作（复制 / 引用追问 / 全选 / 更多）收敛为一行直达胶囊，
 * 同时保留原位蓝色水滴拖动手柄。
 */
@Composable
internal fun ChatTextContextMenuHost(
    modifier: Modifier = Modifier,
    topSafePadding: Dp = 0.dp,
    bottomSafePadding: Dp = 0.dp,
    content: @Composable () -> Unit,
) {
    val provider = rememberChatTextContextMenuToolbarProvider()
    val palette = rememberFlatChatPalette()
    var hostCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }

    Box(
        modifier = modifier.onGloballyPositioned { hostCoordinates = it },
    ) {
        CompositionLocalProvider(LocalTextContextMenuToolbarProvider provides provider) {
            content()
        }
        provider.Overlay(
            palette = palette,
            anchorCoordinates = { hostCoordinates },
            topSafePadding = topSafePadding,
            bottomSafePadding = bottomSafePadding,
            modifier = Modifier
                .matchParentSize()
                .zIndex(10f),
        )
    }
}

@Stable
internal class ChatTextContextMenuToolbarProvider : TextContextMenuProvider {
    private val mutatorMutex = MutatorMutex()
    private var activeSession by mutableStateOf<SessionImpl?>(null)

    override suspend fun showTextContextMenu(dataProvider: TextContextMenuDataProvider) {
        val localSession = SessionImpl(dataProvider)
        mutatorMutex.mutate {
            try {
                activeSession = localSession
                localSession.awaitClose()
            } finally {
                if (activeSession === localSession) {
                    activeSession = null
                }
            }
        }
    }

    fun cancel() {
        activeSession?.close()
    }

    @Composable
    fun Overlay(
        palette: FlatChatPalette,
        anchorCoordinates: () -> LayoutCoordinates?,
        topSafePadding: Dp,
        bottomSafePadding: Dp,
        modifier: Modifier = Modifier,
    ) {
        val currentSession = activeSession ?: return
        val data = currentSession.dataProvider.data()
        val items = resolveChatTextMenuItems(data)
        if (items.isEmpty()) return

        val haptics = LocalHapticFeedback.current
        val accentColor = MiuixTheme.colorScheme.primary
        val enterAlpha = remember(currentSession) { Animatable(0f) }
        LaunchedEffect(currentSession) {
            enterAlpha.animateTo(1f, tween(120))
        }

        Layout(
            modifier = modifier,
            content = {
                Row(
                    modifier = Modifier
                        .graphicsLayer {
                            val p = enterAlpha.value
                            alpha = p
                            val scale = 0.94f + 0.06f * p
                            scaleX = scale
                            scaleY = scale
                        }
                        .shadow(
                            elevation = 10.dp,
                            shape = CircleShape,
                            ambientColor = palette.shadowColor,
                            spotColor = palette.shadowColor,
                        )
                        .clip(CircleShape)
                        .background(palette.surfaceElevated, CircleShape)
                        .border(0.5.dp, palette.borderSubtle, CircleShape)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    items.forEachIndexed { index, item ->
                        if (index > 0) {
                            Box(
                                modifier = Modifier
                                    .width(0.5.dp)
                                    .height(14.dp)
                                    .background(palette.borderSubtle),
                            )
                        }
                        val interactionSource = remember(item.key) { MutableInteractionSource() }
                        val textColor = if (item.key == EtaQuoteSelectionMenuKey) {
                            accentColor
                        } else {
                            palette.textPrimary
                        }
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .semantics { role = Role.Button }
                                .clickable(
                                    interactionSource = interactionSource,
                                    indication = null,
                                    role = Role.Button,
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        with(item) { currentSession.onClick() }
                                    },
                                )
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = item.label,
                                color = textColor,
                                fontSize = 13.5.sp,
                                lineHeight = 16.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                            )
                        }
                    }
                }
            },
        ) { measurables, constraints ->
            val edgeMarginPx = 12.dp.roundToPx()
            val aboveGapPx = 12.dp.roundToPx()
            // 翻转到选区下方时预留蓝色水滴拖动手柄高度，避免遮挡拖动点。
            val belowGapPx = 36.dp.roundToPx()

            val safeStart = edgeMarginPx
            val safeEnd = (constraints.maxWidth - edgeMarginPx).coerceAtLeast(safeStart)
            val maxToolbarWidth = (safeEnd - safeStart).coerceAtLeast(0)
            val placeable = measurables.first().measure(
                Constraints(
                    maxWidth = maxToolbarWidth,
                    maxHeight = constraints.maxHeight,
                ),
            )
            val viewportSize = IntSize(constraints.maxWidth, constraints.maxHeight)

            layout(viewportSize.width, viewportSize.height) {
                val coords = anchorCoordinates()?.takeIf { it.isAttached } ?: return@layout
                val selectionBounds = currentSession.dataProvider.contentBounds(coords)
                val safeTop = (topSafePadding.roundToPx() + edgeMarginPx).coerceAtLeast(edgeMarginPx)
                val safeBottom = (viewportSize.height - bottomSafePadding.roundToPx() - edgeMarginPx)
                    .coerceAtLeast(safeTop)
                val offset = calculateChatTextToolbarOffset(
                    selectionBounds = selectionBounds,
                    toolbarSize = IntSize(placeable.width, placeable.height),
                    viewportSize = viewportSize,
                    safeTopPx = safeTop,
                    safeBottomPx = safeBottom,
                    safeStartPx = safeStart,
                    safeEndPx = safeEnd,
                    aboveGapPx = aboveGapPx,
                    belowGapPx = belowGapPx,
                ) ?: return@layout
                placeable.place(offset.x, offset.y)
            }
        }
    }

    private class SessionImpl(val dataProvider: TextContextMenuDataProvider) : TextContextMenuSession {
        private val closeChannel = Channel<Unit>(capacity = Channel.CONFLATED)

        override fun close() {
            closeChannel.trySend(Unit)
        }

        suspend fun awaitClose() {
            closeChannel.receive()
        }
    }
}

@Composable
internal fun rememberChatTextContextMenuToolbarProvider(): ChatTextContextMenuToolbarProvider {
    val provider = remember { ChatTextContextMenuToolbarProvider() }
    DisposableEffect(provider) {
        onDispose { provider.cancel() }
    }
    return provider
}

internal fun resolveChatTextMenuItems(data: TextContextMenuData): List<TextContextMenuItem> =
    resolveChatTextMenuItems(data.components)

internal fun resolveChatTextMenuItems(
    components: List<TextContextMenuComponent>,
): List<TextContextMenuItem> {
    val seenKeys = LinkedHashSet<Any>()
    val filtered = mutableListOf<TextContextMenuItem>()
    for (component in components) {
        if (component !is TextContextMenuItem) continue
        if (component.key is ProcessTextKey) continue
        if (seenKeys.add(component.key)) {
            filtered += component
        }
    }
    return filtered.sortedBy { item -> chatTextMenuPriority(item.key) }
}

private fun chatTextMenuPriority(key: Any): Int = when (key) {
    TextContextMenuKeys.CopyKey -> 0
    EtaQuoteSelectionMenuKey -> 1
    TextContextMenuKeys.SelectAllKey -> 2
    EtaMoreSelectionMenuKey -> 3
    else -> 4
}

internal fun calculateChatTextToolbarOffset(
    selectionBounds: Rect,
    toolbarSize: IntSize,
    viewportSize: IntSize,
    safeTopPx: Int,
    safeBottomPx: Int,
    safeStartPx: Int,
    safeEndPx: Int,
    aboveGapPx: Int,
    belowGapPx: Int,
): IntOffset? {
    if (viewportSize.width <= 0 || viewportSize.height <= 0) return null
    if (toolbarSize.width <= 0 || toolbarSize.height <= 0) return null
    if (
        selectionBounds.left.isNaN() ||
        selectionBounds.top.isNaN() ||
        selectionBounds.right.isNaN() ||
        selectionBounds.bottom.isNaN()
    ) {
        return null
    }
    if (selectionBounds.width <= 0f && selectionBounds.height <= 0f) return null

    val maxX = (safeEndPx - toolbarSize.width).coerceAtLeast(safeStartPx)
    val maxY = (safeBottomPx - toolbarSize.height).coerceAtLeast(safeTopPx)
    val centeredX = (selectionBounds.center.x - toolbarSize.width * 0.5f).roundToInt()
    val x = centeredX.coerceIn(safeStartPx, maxX)

    val aboveY = selectionBounds.top.roundToInt() - toolbarSize.height - aboveGapPx
    val belowY = selectionBounds.bottom.roundToInt() + belowGapPx
    val y = when {
        aboveY >= safeTopPx -> aboveY.coerceAtMost(maxY)
        belowY + toolbarSize.height <= safeBottomPx -> belowY.coerceAtLeast(safeTopPx)
        else -> aboveY.coerceIn(safeTopPx, maxY)
    }
    return IntOffset(x, y)
}
