package io.github.mangi.eta.ui.components.chat.shell

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import io.github.mangi.eta.ui.app.LocalAppearanceSettings
import kotlinx.coroutines.delay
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
 * 材质与底部输入框一致（`flatInputContainer`：自适应壁纸的轻透底色 + 高光描边 + 同档阴影），
 * 展开/收起带缩放 + 淡入淡出 + 轻微上滑动画。
 * 菜单本身不持有显隐状态，[visible] 完全由调用方控制，便于和输入栏焦点联动。
 */
@Composable
internal fun FlatAttachmentPopup(
    visible: Boolean,
    items: List<FlatAttachmentMenuItem>,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var present by remember { mutableStateOf(visible) }
    if (visible && !present) present = true
    LaunchedEffect(visible) {
        if (!visible && present) {
            // 等待退出动画播完再卸载 Popup，避免菜单瞬间消失
            delay(200L)
            present = false
        }
    }
    if (!present || items.isEmpty()) return

    val palette = rememberFlatChatPalette()
    val chatBackground = LocalAppearanceSettings.current.chatBackground
    val density = LocalDensity.current
    val liftUp = with(density) { (-44).dp.roundToPx() }
    val shape = RoundedCornerShape(24.dp)
    val springEase = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

    Popup(
        alignment = Alignment.BottomStart,
        offset = IntOffset(0, liftUp),
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(durationMillis = 140)) +
                scaleIn(
                    animationSpec = tween(durationMillis = 220, easing = springEase),
                    initialScale = 0.82f,
                    transformOrigin = TransformOrigin(0f, 1f),
                ) +
                slideInVertically(tween(durationMillis = 220, easing = springEase)) { height -> height / 10 },
            exit = fadeOut(tween(durationMillis = 120)) +
                scaleOut(
                    animationSpec = tween(durationMillis = 160),
                    targetScale = 0.9f,
                    transformOrigin = TransformOrigin(0f, 1f),
                ) +
                slideOutVertically(tween(durationMillis = 160)) { height -> height / 12 },
        ) {
            Column(
                modifier = modifier
                    .padding(horizontal = 4.dp)
                    .widthIn(min = 216.dp, max = 272.dp)
                    .flatInputContainer(
                        palette = palette,
                        cornerRadius = 20.dp,
                        chatBackground = chatBackground,
                        useHighlightBorder = true,
                    )
                    .padding(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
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
            .heightIn(min = 50.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable {
                // 先收起再执行，避免动作触发导航后菜单还挂在旧锚点上。
                onDismiss()
                item.onClick()
            }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(palette.surfaceMuted, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = item.icon,
                contentDescription = null,
                modifier = Modifier.size(19.dp),
                tint = palette.textPrimary,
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

/** 供调用方构造统一风格的菜单项，避免各处重复写 icon/label/onClick 三件套。 */
internal fun flatAttachmentMenuItem(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
): FlatAttachmentMenuItem = FlatAttachmentMenuItem(icon = icon, label = label, onClick = onClick)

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
