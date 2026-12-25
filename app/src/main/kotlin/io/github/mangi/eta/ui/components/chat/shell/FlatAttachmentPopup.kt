package io.github.mangi.eta.ui.components.chat.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * `+` 附件菜单的一项。
 *
 * [icon] 与 [label] 都由调用方给出，菜单本身不认识任何具体动作 ——
 * 这样附件来源（相册、拍照、文件、剪贴板…）增删都不需要改这个文件。
 */
internal data class FlatAttachmentMenuItem(
    val icon: ImageVector,
    val label: String,
    val onClick: () -> Unit,
)

/**
 * ChatGPT 手机端的 `+` 号弹出菜单。
 *
 * 定位策略：用 `Popup(alignment = BottomStart)` 锚定在触发按钮的布局位置上，
 * 再朝上抬高约一个按钮高度（44dp），让菜单**底边**落在 `+` 上方而不是盖住它。
 * 菜单本身不持有显隐状态，[visible] 完全由调用方控制，便于和输入栏焦点联动。
 */
@Composable
internal fun FlatAttachmentPopup(
    visible: Boolean,
    items: List<FlatAttachmentMenuItem>,
    onDismiss: () -> Unit,
    headerContent: (@Composable (FlatChatPalette) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    if (!visible || (items.isEmpty() && headerContent == null)) return

    val palette = rememberFlatChatPalette()
    val density = LocalDensity.current
    val liftUp = with(density) { (-44).dp.roundToPx() }
    val shape = RoundedCornerShape(28.dp)

    Popup(
        alignment = Alignment.BottomStart,
        offset = IntOffset(0, liftUp),
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        Column(
            modifier = modifier
                .padding(horizontal = 4.dp)
                .widthIn(min = 268.dp, max = 316.dp)
                .shadow(
                    elevation = 18.dp,
                    shape = shape,
                    ambientColor = palette.shadowColor,
                    spotColor = palette.shadowColor,
                )
                .clip(shape)
                .background(
                    palette.surfaceElevated.copy(alpha = if (palette.isDark) 0.88f else 0.92f),
                    shape,
                )
                .border(0.75.dp, palette.borderSubtle, shape)
                .padding(horizontal = 6.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (headerContent != null) {
                headerContent(palette)
                if (items.isNotEmpty()) {
                    FlatAttachmentPopupDivider(palette = palette)
                }
            }
            items.forEach { item ->
                AttachmentRow(
                    item = item,
                    palette = palette,
                    onDismiss = onDismiss,
                )
            }
        }
    }
}

@Composable
private fun AttachmentRow(
    item: FlatAttachmentMenuItem,
    palette: FlatChatPalette,
    onDismiss: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable {
                // 先收起再执行，避免动作触发导航后菜单还挂在旧锚点上。
                onDismiss()
                item.onClick()
            }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(
                    MiuixTheme.colorScheme.primary.copy(alpha = if (palette.isDark) 0.16f else 0.10f),
                    RoundedCornerShape(14.dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = item.icon,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = MiuixTheme.colorScheme.primary,
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = item.label,
            style = MiuixTheme.textStyles.body1.copy(fontSize = 15.sp),
            color = palette.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 菜单分隔线：条目分组时插一条，极浅。 */
@Composable
internal fun FlatAttachmentPopupDivider(palette: FlatChatPalette = rememberFlatChatPalette()) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .heightIn(min = 0.5.dp)
            .background(palette.borderSubtle),
    )
}
