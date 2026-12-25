package io.github.mangi.eta.ui.components.pane

import androidx.compose.ui.util.fastCoerceIn
internal data class ConversationPaneMotion(
    val progress: Float,
    val backgroundOffset: Float,
    val foregroundOffset: Float,
    val panelOffset: Float,
)

internal fun conversationPaneMotion(offset: Float, paneWidth: Float): ConversationPaneMotion {
    val width = paneWidth.takeIf { it.isFinite() && it > 0f } ?: 0f
    val displacement = if (offset.isFinite()) offset.fastCoerceIn(0f, width) else 0f
    val progress = if (width > 0f) displacement / width else 0f
    return ConversationPaneMotion(
        progress = progress,
        // 背景只轻微视差，控件（气泡/输入框等）位移明显更多，形成层次。
        backgroundOffset = displacement * 0.08f,
        foregroundOffset = displacement * 0.38f,
        panelOffset = displacement - width,
    )
}
