package io.github.mangi.eta.ui.components.pane

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.components.chat.shell.FlatChatPalette
import io.github.mangi.eta.ui.components.chat.shell.rememberFlatChatPalette
import io.github.mangi.eta.ui.components.chatBubbleGlass
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InputField
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.glass.Close
import top.yukonga.miuix.kmp.icon.glass.NewMessage
import top.yukonga.miuix.kmp.icon.glass.Search
import top.yukonga.miuix.kmp.icon.glass.SecurityStatus
import top.yukonga.miuix.kmp.icon.glass.SettingsFill
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 侧栏导航入口：图标 + 标题 + 可选右侧浅灰计数/说明。
 *
 * [isToggle] 为 true 时这是一行“开关”条目：标题固定为功能名，
 * 右侧渲染真实滑动开关，[checked] 绑定当前状态，点击整行或开关都会回调 [onCheckedChange]。
 */
internal data class FlatPaneNavEntry(
    val icon: ImageVector,
    val title: String,
    val trailing: String? = null,
    /** true 表示这是一个开关行：右侧显示真实 Switch 而不是文字状态。 */
    val isToggle: Boolean = false,
    /** 仅 [isToggle] 为 true 时有意义：开关当前状态。 */
    val checked: Boolean = false,
    /** 仅 [isToggle] 为 true 时有意义：开关切换回调。 */
    val onCheckedChange: ((Boolean) -> Unit)? = null,
    val onClick: () -> Unit = {},
)

/**
 * 侧栏顶部：平时仅呈现品牌标题与多选管理入口；多选态切换为计数、全选/选未置顶与退出操作栏。
 */
@Composable
internal fun FlatPaneHeader(
    onNewConversation: () -> Unit = {},
    backdrop: Backdrop? = null,
    selectionMode: Boolean = false,
    selectedCount: Int = 0,
    allSelected: Boolean = false,
    hasUnpinnedSelectable: Boolean = false,
    onToggleSelectAll: () -> Unit = {},
    onSelectUnpinned: () -> Unit = {},
    onExitSelectionMode: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val palette = rememberFlatChatPalette()
    val safeInsets = WindowInsets.safeDrawing.only(
        WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(safeInsets)
            .padding(start = 18.dp, end = 12.dp, top = 10.dp, bottom = 8.dp)
            .heightIn(min = 40.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (!selectionMode) {
            // 顶部 Eta 做成与底部同款的 Miuix 玻璃胶囊控件，点击开新聊天；
            // 新消息图标明示可点，高度/圆角/tint 与底部搜索和圆钮统一。
            val newChatDescription = stringResource(R.string.action_new_conversation)
            Row(
                modifier = Modifier
                    .height(42.dp)
                    .clip(CircleShape)
                    .chatBubbleGlass(
                        backdrop = backdrop,
                        cornerRadius = 21.dp,
                        isDark = palette.isDark,
                        tintColor = palette.surfaceMuted,
                        shape = CircleShape,
                    )
                    .semantics { contentDescription = newChatDescription }
                    .clickable(role = Role.Button, onClick = onNewConversation)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.flat_pane_brand_title),
                    style = MiuixTheme.textStyles.title1.copy(
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = MiuixIcons.Glass.NewMessage,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                    tint = palette.textPrimary,
                )
            }
            Spacer(modifier = Modifier.weight(1f))
        } else {
            Text(
                text = stringResource(R.string.conversation_batch_selected_count, selectedCount),
                style = MiuixTheme.textStyles.body1.copy(
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (hasUnpinnedSelectable) {
                HeaderTextChip(
                    text = stringResource(R.string.conversation_batch_select_unpinned),
                    color = MiuixTheme.colorScheme.primary,
                    bgColor = MiuixTheme.colorScheme.primary.copy(alpha = 0.10f),
                    onClick = onSelectUnpinned,
                )
            }
            HeaderTextChip(
                text = stringResource(
                    if (allSelected) R.string.conversation_batch_clear_all else R.string.conversation_batch_select_all,
                ),
                color = palette.textPrimary,
                bgColor = palette.surfaceMuted,
                onClick = onToggleSelectAll,
            )
            HeaderTextChip(
                text = stringResource(R.string.conversation_batch_done),
                color = palette.textSecondary,
                bgColor = Color.Transparent,
                onClick = onExitSelectionMode,
            )
        }
    }
}

@Composable
private fun HeaderTextChip(
    text: String,
    color: Color,
    bgColor: Color,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .then(if (bgColor != Color.Transparent) Modifier.background(bgColor, shape) else Modifier)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MiuixTheme.textStyles.footnote2.copy(
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            ),
            color = color,
            maxLines = 1,
        )
    }
}

@Composable
private fun SearchField(
    query: String,
    palette: FlatChatPalette,
    backdrop: Backdrop?,
    onSearchChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Miuix InputField + 与顶部 Eta 胶囊同款玻璃底，顶底控件统一风格。
    InputField(
        query = query,
        onQueryChange = onSearchChange,
        onSearch = {},
        expanded = false,
        onExpandedChange = {},
        label = stringResource(R.string.flat_pane_search_hint),
        color = Color.Transparent,
        textStyle = MiuixTheme.textStyles.body2.copy(
            fontSize = 14.sp,
            color = palette.textPrimary,
        ),
        modifier = modifier
            .height(42.dp)
            .clip(CircleShape)
            .chatBubbleGlass(
                backdrop = backdrop,
                cornerRadius = 21.dp,
                isDark = palette.isDark,
                tintColor = palette.surfaceMuted,
                shape = CircleShape,
            ),
        leadingIcon = {
            Icon(
                imageVector = MiuixIcons.Glass.Search,
                contentDescription = null,
                modifier = Modifier
                    .padding(start = 12.dp, end = 6.dp)
                    .size(20.dp),
                tint = palette.textSecondary,
            )
        },
        trailingIcon = {
            if (query.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .size(28.dp)
                        .clip(CircleShape)
                        .clickable { onSearchChange("") },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = MiuixIcons.Glass.Close,
                        contentDescription = stringResource(R.string.page_clear_84fcd7),
                        modifier = Modifier.size(18.dp),
                        tint = palette.textSecondary,
                    )
                }
            }
        },
    )
}

/**
 * 侧栏导航分区：无外框卡片，纯粹靠行高与圆角选中态分隔，视觉噪音最低。
 */
@Composable
internal fun FlatPaneNavSection(
    entries: List<FlatPaneNavEntry>,
    modifier: Modifier = Modifier,
) {
    val palette = rememberFlatChatPalette()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        entries.forEach { entry ->
            val interaction = remember { MutableInteractionSource() }
            val toggleable = entry.isToggle
            val rowClick: () -> Unit = if (toggleable) {
                { entry.onCheckedChange?.invoke(!entry.checked) }
            } else {
                entry.onClick
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 46.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(
                        interactionSource = interaction,
                        indication = null,
                        onClick = rowClick,
                    )
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = entry.icon,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = palette.textPrimary,
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = entry.title,
                    style = MiuixTheme.textStyles.body1.copy(fontSize = 15.sp),
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (toggleable) {
                    Spacer(modifier = Modifier.width(8.dp))
                    // 真实滑动开关：与 Miuix 主题一致，整行点击也会切换。
                    Switch(
                        checked = entry.checked,
                        onCheckedChange = { value -> entry.onCheckedChange?.invoke(value) },
                    )
                } else {
                    val trailing = entry.trailing
                    if (!trailing.isNullOrBlank()) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = trailing,
                            style = MiuixTheme.textStyles.footnote2.copy(fontSize = 12.sp),
                            color = palette.textSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 历史会话行（极简）。
 *
 * 选中态铺一层柔和浅底胶囊，而不是加竖条或描边；置顶与运行中只用一个极小的
 * 角标/圆点提示，保证扫视时不会被装饰元素抢走注意力。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FlatConversationRow(
    title: String,
    subtitle: String?,
    statusText: String?,
    selected: Boolean,
    isPinned: Boolean,
    isActiveRun: Boolean,
    selectionMode: Boolean = false,
    checked: Boolean = false,
    characterAvatar: (@Composable () -> Unit)?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = rememberFlatChatPalette()
    val rowShape = RoundedCornerShape(18.dp)
    val hasMeta = !subtitle.isNullOrBlank() || !statusText.isNullOrBlank()
    val rowBg = when {
        selectionMode && checked -> MiuixTheme.colorScheme.primary.copy(alpha = if (palette.isDark) 0.16f else 0.10f)
        !selectionMode && selected -> palette.surfaceMuted
        else -> Color.Transparent
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 1.dp)
            .heightIn(min = 52.dp)
            .clip(rowShape)
            .then(
                if (rowBg != Color.Transparent) {
                    Modifier.background(rowBg, rowShape)
                } else {
                    Modifier
                },
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = 10.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnimatedVisibility(
            visible = selectionMode,
            enter = expandHorizontally(expandFrom = Alignment.Start) + fadeIn(),
            exit = shrinkHorizontally(shrinkTowards = Alignment.Start) + fadeOut(),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val boxColor = when {
                    isActiveRun -> palette.borderSubtle.copy(alpha = 0.4f)
                    checked -> MiuixTheme.colorScheme.primary
                    else -> Color.Transparent
                }
                val borderColor = when {
                    isActiveRun -> palette.textSecondary.copy(alpha = 0.25f)
                    checked -> MiuixTheme.colorScheme.primary
                    else -> palette.textSecondary.copy(alpha = 0.55f)
                }
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(boxColor, CircleShape)
                        .border(1.4.dp, borderColor, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (checked && !isActiveRun) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            modifier = Modifier.size(13.dp),
                            tint = Color.White,
                        )
                    }
                }
                Spacer(modifier = Modifier.width(10.dp))
            }
        }
        if (characterAvatar != null) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                characterAvatar()
            }
            Spacer(modifier = Modifier.width(10.dp))
        }

        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MiuixTheme.textStyles.body1.copy(fontSize = 14.5.sp),
                    color = if (selectionMode && isActiveRun) {
                        palette.textSecondary.copy(alpha = 0.65f)
                    } else {
                        palette.textPrimary
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isActiveRun) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(MiuixTheme.colorScheme.primary, CircleShape),
                    )
                }
                if (isPinned && (!selected || selectionMode)) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.Rounded.PushPin,
                        contentDescription = null,
                        modifier = Modifier.size(11.dp),
                        tint = palette.textSecondary.copy(alpha = 0.65f),
                    )
                }
            }
            if (hasMeta) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val meta = if (selectionMode && isActiveRun) {
                        stringResource(R.string.conversation_batch_running_protected)
                    } else {
                        subtitle?.takeIf { it.isNotBlank() } ?: statusText.orEmpty()
                    }
                    Text(
                        text = meta,
                        style = MiuixTheme.textStyles.footnote2.copy(fontSize = 12.sp),
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    val extra = if (selectionMode && isActiveRun) null else statusText?.takeIf { it.isNotBlank() && it != meta }
                    if (extra != null) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = extra,
                            style = MiuixTheme.textStyles.footnote2.copy(fontSize = 11.5.sp),
                            color = palette.textSecondary.copy(alpha = 0.8f),
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        if (!selectionMode) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onMoreClick),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = stringResource(R.string.action_more),
                    modifier = Modifier.size(17.dp),
                    tint = palette.textSecondary.copy(alpha = if (selected) 0.90f else 0.58f),
                )
            }
        }
    }
}

/**
 * Grok 式底部操作栏：左侧常驻圆角搜索胶囊，右侧权限与设置两个圆形按钮。
 */
@Composable
internal fun FlatPaneBottomBar(
    backdrop: Backdrop? = null,
    query: String,
    onSearchChange: (String) -> Unit,
    hasPermissionAttention: Boolean,
    hasUpdateAttention: Boolean = false,
    onOpenPermissions: () -> Unit,
    onOpenSettings: () -> Unit,
    selectionMode: Boolean = false,
    selectedCount: Int = 0,
    onRequestBatchMove: () -> Unit = {},
    onRequestBatchDelete: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val palette = rememberFlatChatPalette()
    val navInsets = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(navInsets)
            .windowInsetsPadding(WindowInsets.ime.exclude(WindowInsets.navigationBars))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (selectionMode) {
            val enabled = selectedCount > 0
            val moveShape = CircleShape
            val moveBg = if (enabled) palette.surfaceMuted else palette.surfaceMuted.copy(alpha = 0.55f)
            val moveFg = if (enabled) palette.textPrimary else palette.textSecondary.copy(alpha = 0.55f)
            Row(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 42.dp)
                    .clip(moveShape)
                    .background(moveBg, moveShape)
                    .border(0.6.dp, palette.borderSubtle, moveShape)
                    .then(
                        if (enabled) {
                            Modifier.clickable(onClick = onRequestBatchMove)
                        } else {
                            Modifier
                        },
                    )
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.DriveFileMove,
                    contentDescription = null,
                    modifier = Modifier.size(17.dp),
                    tint = moveFg,
                )
                Spacer(modifier = Modifier.size(5.dp))
                Text(
                    text = stringResource(R.string.project_move_batch_action),
                    style = MiuixTheme.textStyles.body2.copy(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = moveFg,
                    maxLines = 1,
                )
            }

            val deleteShape = CircleShape
            val bgColor = if (enabled) {
                MiuixTheme.colorScheme.error
            } else {
                MiuixTheme.colorScheme.error.copy(alpha = 0.25f)
            }
            Row(
                modifier = Modifier
                    .weight(1.25f)
                    .heightIn(min = 42.dp)
                    .clip(deleteShape)
                    .background(bgColor, deleteShape)
                    .then(
                        if (enabled) {
                            Modifier.clickable(onClick = onRequestBatchDelete)
                        } else {
                            Modifier
                        },
                    )
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = Color.White.copy(alpha = if (enabled) 1f else 0.7f),
                )
                Spacer(modifier = Modifier.size(6.dp))
                Text(
                    text = stringResource(R.string.conversation_batch_delete_action, selectedCount),
                    style = MiuixTheme.textStyles.body2.copy(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = Color.White.copy(alpha = if (enabled) 1f else 0.7f),
                    maxLines = 1,
                )
            }
            return@Row
        }
        SearchField(
            query = query,
            palette = palette,
            backdrop = backdrop,
            onSearchChange = onSearchChange,
            modifier = Modifier.weight(1f),
        )

        // 权限/设置换 Miuix GlassIconButton，与顶部胶囊、搜索框同玻璃同高度。
        PaneGlassIconButton(
            icon = MiuixIcons.Glass.SecurityStatus,
            contentDescription = stringResource(
                if (hasPermissionAttention) {
                    R.string.conversation_permission_attention
                } else {
                    R.string.route_permissions
                },
            ),
            showBadge = hasPermissionAttention,
            backdrop = backdrop,
            onClick = onOpenPermissions,
        )
        PaneGlassIconButton(
            icon = MiuixIcons.Glass.SettingsFill,
            contentDescription = stringResource(
                if (hasUpdateAttention) {
                    R.string.conversation_settings_update_attention
                } else {
                    R.string.route_settings
                },
            ),
            showBadge = hasUpdateAttention,
            backdrop = backdrop,
            onClick = onOpenSettings,
        )
    }
}

@Composable
private fun PaneGlassIconButton(
    icon: ImageVector,
    contentDescription: String,
    showBadge: Boolean,
    backdrop: Backdrop?,
    onClick: () -> Unit,
) {
    Box(modifier = Modifier.size(42.dp)) {
        GlassIconButton(
            onClick = onClick,
            backdrop = backdrop,
            size = 42.dp,
            modifier = Modifier.size(42.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                modifier = Modifier.size(26.dp),
                tint = MiuixTheme.colorScheme.onSurface,
            )
        }
        if (showBadge) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 7.dp, end = 7.dp)
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(MiuixTheme.colorScheme.error, CircleShape),
            )
        }
    }
}
