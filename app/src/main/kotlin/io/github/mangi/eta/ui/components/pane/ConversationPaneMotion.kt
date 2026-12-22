package io.github.mangi.eta.ui.components.pane

import androidx.compose.ui.util.fastCoerceIn
internal data class ConversationPaneMotion(
    val progress: Float,
    val panelOffset: Float,
)

internal fun conversationPaneMotion(offset: Float, paneWidth: Float): ConversationPaneMotion {
    val width = paneWidth.takeIf { it.isFinite() && it > 0f } ?: 0f
    val displacement = if (offset.isFinite()) offset.fastCoerceIn(0f, width) else 0f
    val progress = if (width > 0f) displacement / width else 0f
    return ConversationPaneMotion(
        progress = progress,
        // 背景（聊天页）静止不动，只有侧栏在上层从左滑入覆盖，不带着背景滑动/缩放。
        panelOffset = displacement - width,
    )
}
