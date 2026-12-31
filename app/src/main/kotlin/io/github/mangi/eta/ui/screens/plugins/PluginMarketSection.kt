package io.github.mangi.eta.ui.screens.plugins

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.agent.plugin.market.PluginMarketEntry
import io.github.mangi.eta.agent.plugin.market.isLoadablePluginMarketIcon
import io.github.mangi.eta.ui.components.DialogActions
import io.github.mangi.eta.ui.components.StatusWarning
import io.github.mangi.eta.ui.components.chat.rememberChatImageBitmap
import io.github.mangi.eta.ui.components.chat.shell.FlatCircleIconButton
import io.github.mangi.eta.ui.components.chat.shell.rememberFlatChatPalette
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.components.plugin.PluginInstallConfirmCard
import io.github.mangi.eta.ui.screens.settings.FlatSettingsGroupCard
import io.github.mangi.eta.ui.screens.settings.FlatSettingsSectionHeader
import io.github.mangi.eta.ui.state.AgentPluginsUiState
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 插件市场页签：开关、来源管理、分类筛选、搜索（复用顶部搜索框）、安装。
 * 安装走下载 → 校验 → 顶部权限确认卡 → 确认安装的现有链路。
 */
@Composable
internal fun PluginMarketTab(
    state: AgentPluginsUiState,
    onEnabledChange: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onSelectCategory: (String?) -> Unit,
    onAddSource: (name: String, url: String) -> Unit,
    onRemoveSource: (String) -> Unit,
    onRestoreDefaultSources: () -> Unit,
    onInstallEntry: (PluginMarketEntry) -> Unit,
    onImportFromLink: (String) -> Unit,
    onImportLocal: () -> Unit,
    onConfirmPending: (String) -> Unit,
    onDismissPending: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = rememberFlatChatPalette()
    var showSourcesDialog by remember { mutableStateOf(false) }
    var showLinkImportDialog by remember { mutableStateOf(false) }

    if (showSourcesDialog) {
        MarketSourcesDialog(
            state = state,
            onDismiss = { showSourcesDialog = false },
            onAddSource = onAddSource,
            onRemoveSource = onRemoveSource,
            onRestoreDefaultSources = onRestoreDefaultSources,
        )
    }
    if (showLinkImportDialog) {
        PluginLinkImportDialog(
            importing = state.isImporting,
            onDismiss = { showLinkImportDialog = false },
            onConfirm = { url ->
                showLinkImportDialog = false
                onImportFromLink(url)
            },
        )
    }

    if (!state.marketEnabled) {
        Column(modifier = modifier.fillMaxSize()) {
            FlatSettingsSectionHeader("插件市场")
            FlatSettingsGroupCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "插件市场已关闭",
                                style = MiuixTheme.textStyles.body1.copy(
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = palette.textPrimary,
                            )
                            Text(
                                text = "开启后可浏览 DSH Market Pro、DSHFind 等来源的插件索引；" +
                                    "只有打开市场页时才会联网拉取，安装前仍需你确认权限。",
                                style = MiuixTheme.textStyles.footnote1.copy(fontSize = 12.5.sp),
                                color = palette.textSecondary,
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Switch(checked = false, onCheckedChange = onEnabledChange)
                    }
                }
            }
        }
        return
    }

    val query = state.searchQuery.trim().lowercase()
    val filtered = remember(state.marketEntries, query, state.marketSelectedCategory) {
        state.marketEntries.filter { entry ->
            (state.marketSelectedCategory == null || entry.category == state.marketSelectedCategory) &&
                (query.isEmpty() ||
                    entry.title.lowercase().contains(query) ||
                    entry.name.lowercase().contains(query) ||
                    entry.description.lowercase().contains(query) ||
                    entry.author.lowercase().contains(query) ||
                    entry.category.lowercase().contains(query) ||
                    entry.keywords.any { it.lowercase().contains(query) })
        }
    }
    val installedById = remember(state.plugins) {
        state.plugins.associateBy { it.manifest.id }
    }
    val installedByName = remember(state.plugins) {
        state.plugins.associateBy { it.manifest.name }
    }

    val navInsets = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(navInsets),
        contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (state.pendingInstalls.isNotEmpty()) {
            item(key = "market-pending-header") {
                FlatSettingsSectionHeader("待确认安装")
            }
            itemsIndexed(
                items = state.pendingInstalls,
                key = { _, item -> "market-pending-${item.stagingId}" },
            ) { _, item ->
                PluginInstallConfirmCard(
                    pending = item,
                    busy = state.isImporting,
                    onConfirm = { onConfirmPending(item.stagingId) },
                    onDismiss = { onDismissPending(item.stagingId) },
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
        }

        item(key = "market-header") {
            FlatSettingsGroupCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "插件市场",
                            style = MiuixTheme.textStyles.body1.copy(
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = palette.textPrimary,
                        )
                        Text(
                            text = when {
                                state.marketLoading -> "正在拉取 ${state.marketSources.size} 个来源的索引…"
                                state.marketLoaded ->
                                    "共 ${state.marketEntries.size} 个插件 · ${state.marketSources.size} 个来源"
                                else -> "${state.marketSources.size} 个来源"
                            },
                            style = MiuixTheme.textStyles.footnote1.copy(fontSize = 12.sp),
                            color = palette.textSecondary,
                        )
                    }
                    FlatCircleIconButton(
                        onClick = onRefresh,
                        enabled = !state.marketLoading,
                        size = 34.dp,
                        contentDescription = "刷新市场",
                        palette = palette,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "刷新市场",
                            modifier = Modifier.size(18.dp),
                            tint = palette.textPrimary,
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Switch(checked = true, onCheckedChange = onEnabledChange)
                }
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = palette.borderSubtle,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    MarketActionButton(
                        icon = Icons.Rounded.Language,
                        label = "来源管理",
                        onClick = { showSourcesDialog = true },
                    )
                    MarketActionButton(
                        icon = Icons.Rounded.Link,
                        label = "链接导入",
                        onClick = { showLinkImportDialog = true },
                    )
                    MarketActionButton(
                        icon = Icons.Rounded.FolderZip,
                        label = "本地导入",
                        onClick = onImportLocal,
                    )
                }
            }
        }

        if (state.marketSourceErrors.isNotEmpty()) {
            item(key = "market-errors") {
                FlatSettingsGroupCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        state.marketSourceErrors.forEach { error ->
                            Text(
                                text = error,
                                style = MiuixTheme.textStyles.footnote1.copy(fontSize = 12.sp),
                                color = StatusWarning,
                            )
                        }
                    }
                }
            }
        }

        if (state.marketCategories.isNotEmpty()) {
            item(key = "market-categories") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CategoryChip(
                        label = "全部",
                        selected = state.marketSelectedCategory == null,
                        onClick = { onSelectCategory(null) },
                    )
                    state.marketCategories.forEach { category ->
                        CategoryChip(
                            label = category.title,
                            selected = state.marketSelectedCategory == category.id,
                            onClick = { onSelectCategory(category.id) },
                        )
                    }
                }
            }
        }

        when {
            state.marketLoading && state.marketEntries.isEmpty() -> {
                item(key = "market-loading") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 36.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        InfiniteProgressIndicator(size = 28.dp)
                        Text(
                            text = "正在拉取插件索引…",
                            style = MiuixTheme.textStyles.footnote1.copy(fontSize = 12.5.sp),
                            color = palette.textSecondary,
                        )
                    }
                }
            }
            filtered.isEmpty() -> {
                item(key = "market-empty") {
                    FlatSettingsGroupCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 18.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = if (query.isNotEmpty() || state.marketSelectedCategory != null) {
                                    "没有匹配的插件"
                                } else {
                                    "暂无可展示的插件"
                                },
                                style = MiuixTheme.textStyles.body1.copy(
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = palette.textPrimary,
                            )
                            Text(
                                text = if (query.isNotEmpty()) {
                                    "换个关键词，或切换分类再看看。"
                                } else {
                                    "点右上角刷新重试，或在「来源管理」检查索引地址。"
                                },
                                style = MiuixTheme.textStyles.footnote1.copy(fontSize = 12.5.sp),
                                color = palette.textSecondary,
                            )
                        }
                    }
                }
            }
            else -> {
                items(
                    items = filtered,
                    key = { entry -> entry.key },
                ) { entry ->
                    val installed = installedById[entry.name]
                        ?: installedById[entry.name.substringAfterLast('/')]
                        ?: installedByName[entry.title]
                    MarketEntryCard(
                        entry = entry,
                        installedVersion = installed?.manifest?.version,
                        installing = state.marketInstallingKey == entry.key,
                        installStage = if (state.marketInstallingKey == entry.key) state.marketInstallStage else null,
                        installProgress = if (state.marketInstallingKey == entry.key) state.marketInstallProgress else null,
                        installEnabled = state.marketInstallingKey == null && !state.isImporting,
                        onInstall = { onInstallEntry(entry) },
                    )
                }
            }
        }
    }
}

@Composable
private fun MarketActionButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    val palette = rememberFlatChatPalette()
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = palette.textPrimary,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = label,
            style = MiuixTheme.textStyles.footnote1.copy(fontSize = 12.sp),
            color = palette.textSecondary,
        )
    }
}

@Composable
private fun CategoryChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val palette = rememberFlatChatPalette()
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (selected) palette.accentBackground else palette.surfaceMuted, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 7.dp),
    ) {
        Text(
            text = label,
            style = MiuixTheme.textStyles.footnote1.copy(
                fontSize = 12.5.sp,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            ),
            color = if (selected) palette.accentForeground else palette.textSecondary,
        )
    }
}

/**
 * 市场条目图标：有可加载图标（https 直链 / 栅格 data 内嵌图）时走项目现有图片管线
 * [rememberChatImageBitmap]（网络磁盘缓存 + 内存 LRU + 采样解码，不引入新依赖）；
 * 加载中、加载失败、无图标或 svg 内嵌图（无解码器）一律回退统一插件图标。
 */
@Composable
private fun MarketEntryIcon(entry: PluginMarketEntry) {
    val palette = rememberFlatChatPalette()
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(palette.surfaceMuted, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (isLoadablePluginMarketIcon(entry.icon)) {
            val bitmap = rememberChatImageBitmap(source = entry.icon, maxDimensionPx = 256)
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                MarketEntryFallbackIcon()
            }
        } else {
            MarketEntryFallbackIcon()
        }
    }
}

@Composable
private fun MarketEntryFallbackIcon() {
    val palette = rememberFlatChatPalette()
    Icon(
        imageVector = Icons.Rounded.Extension,
        contentDescription = null,
        tint = palette.textPrimary,
        modifier = Modifier.size(19.dp),
    )
}

@Composable
private fun MarketEntryCard(
    entry: PluginMarketEntry,
    installedVersion: String?,
    installing: Boolean,
    installStage: String? = null,
    installProgress: Float? = null,
    installEnabled: Boolean,
    onInstall: () -> Unit,
) {
    val palette = rememberFlatChatPalette()
    val shape = RoundedCornerShape(20.dp)
    val alreadyInstalled = installedVersion != null &&
        (entry.version.isBlank() || installedVersion == entry.version)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(shape)
            .background(palette.surfaceElevated, shape)
            .border(0.5.dp, palette.borderSubtle, shape)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MarketEntryIcon(entry = entry)
        Spacer(modifier = Modifier.width(12.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = entry.title,
                    style = MiuixTheme.textStyles.body1.copy(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (entry.version.isNotBlank()) {
                    Text(
                        text = "v${entry.version}",
                        style = MiuixTheme.textStyles.footnote1.copy(fontSize = 11.5.sp),
                        color = palette.textSecondary,
                    )
                }
                if (entry.stars > 0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Star,
                            contentDescription = null,
                            tint = palette.textSecondary,
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = formatStars(entry.stars),
                            style = MiuixTheme.textStyles.footnote1.copy(fontSize = 11.5.sp),
                            color = palette.textSecondary,
                        )
                    }
                }
            }
            if (entry.description.isNotBlank()) {
                Text(
                    text = entry.description,
                    style = MiuixTheme.textStyles.footnote1.copy(fontSize = 12.5.sp),
                    color = palette.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val meta = listOfNotNull(
                entry.author.takeIf { it.isNotBlank() },
                entry.category.takeIf { it.isNotBlank() },
                entry.marketSourceName.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    style = MiuixTheme.textStyles.footnote1.copy(fontSize = 11.5.sp),
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (installing) {
                // 下载/安装进度：阶段文案含已下载大小，进度条显示百分比（未知总量时不定长）。
                val fraction = installProgress?.coerceIn(0f, 1f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(palette.surfaceMuted, RoundedCornerShape(3.dp)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fraction ?: 0.35f)
                            .background(palette.accentBackground, RoundedCornerShape(3.dp))
                            .padding(vertical = 3.dp),
                    )
                }
                Text(
                    text = listOfNotNull(
                        installStage?.takeIf { it.isNotBlank() },
                        fraction?.let { "${(it * 100).toInt()}%" },
                    ).joinToString(" · ").ifBlank { "下载中…" },
                    style = MiuixTheme.textStyles.footnote1.copy(fontSize = 11.5.sp),
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(modifier = Modifier.width(10.dp))
        val pillShape = RoundedCornerShape(16.dp)
        Row(
            modifier = Modifier
                .clip(pillShape)
                .background(
                    if (alreadyInstalled) palette.surfaceMuted else palette.accentBackground,
                    pillShape,
                )
                .clickable(enabled = installEnabled && !alreadyInstalled, onClick = onInstall)
                .padding(horizontal = 13.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            when {
                installing -> InfiniteProgressIndicator(size = 14.dp)
                alreadyInstalled -> Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = palette.textSecondary,
                    modifier = Modifier.size(14.dp),
                )
                else -> Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = null,
                    tint = palette.accentForeground,
                    modifier = Modifier.size(14.dp),
                )
            }
            Text(
                text = when {
                    installing -> installProgress?.let { "${(it.coerceIn(0f, 1f) * 100).toInt()}%" } ?: "下载中"
                    alreadyInstalled -> "已安装"
                    installedVersion != null -> "更新"
                    else -> "安装"
                },
                style = MiuixTheme.textStyles.footnote1.copy(
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = if (alreadyInstalled) palette.textSecondary else palette.accentForeground,
            )
        }
    }
}

private fun formatStars(stars: Long): String = when {
    stars >= 10_000 -> "${stars / 1000}k"
    stars >= 1_000 -> String.format("%.1fk", stars / 1000.0)
    else -> stars.toString()
}

@Composable
private fun MarketSourcesDialog(
    state: AgentPluginsUiState,
    onDismiss: () -> Unit,
    onAddSource: (name: String, url: String) -> Unit,
    onRemoveSource: (String) -> Unit,
    onRestoreDefaultSources: () -> Unit,
) {
    val palette = rememberFlatChatPalette()
    val nameField = rememberTextFieldState("")
    val urlField = rememberTextFieldState("https://")
    GlassDialog(
        show = true,
        backdrop = currentGlassOverlayBackdrop(),
        title = "市场来源管理",
        summary = "索引为 dsh format:1 或通用 JSON；添加/删除后立即重新拉取。默认来源也可删除，删错了可恢复。",
        onDismissRequest = onDismiss,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (state.marketSources.isEmpty()) {
                Text(
                    text = "暂无来源",
                    style = MiuixTheme.textStyles.footnote1.copy(fontSize = 12.5.sp),
                    color = palette.textSecondary,
                )
            }
            state.marketSources.forEach { source ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = source.name + if (source.builtin) "（默认）" else "",
                            style = MiuixTheme.textStyles.body2.copy(
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = source.url,
                            style = MiuixTheme.textStyles.footnote1.copy(fontSize = 11.5.sp),
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "删除来源",
                        tint = palette.textSecondary,
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .clickable { onRemoveSource(source.id) }
                            .padding(2.dp),
                    )
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = palette.borderSubtle)
            TextField(
                state = nameField,
                lineLimits = TextFieldLineLimits.SingleLine,
                label = "来源名称（可空）",
                modifier = Modifier.fillMaxWidth(),
            )
            TextField(
                state = urlField,
                lineLimits = TextFieldLineLimits.SingleLine,
                label = "索引 JSON 地址",
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                GlassDialogButton(
                    onClick = onRestoreDefaultSources,
                    role = GlassDialogButtonRole.Normal,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(text = "恢复默认来源", style = MiuixTheme.textStyles.button)
                }
                GlassDialogButton(
                    onClick = {
                        onAddSource(
                            nameField.text.toString().trim(),
                            urlField.text.toString().trim(),
                        )
                    },
                    role = GlassDialogButtonRole.Primary,
                    modifier = Modifier.weight(1f),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            tint = palette.accentForeground,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(text = "添加来源", style = MiuixTheme.textStyles.button)
                    }
                }
            }
            GlassDialogButton(
                onClick = onDismiss,
                role = GlassDialogButtonRole.Normal,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(text = "完成", style = MiuixTheme.textStyles.button)
            }
        }
    }
}

/** 从链接导入插件包弹窗，已安装页与市场页共用。 */
@Composable
internal fun PluginLinkImportDialog(
    importing: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val urlField = rememberTextFieldState("https://")
    GlassDialog(
        show = true,
        backdrop = currentGlassOverlayBackdrop(),
        title = "从链接导入插件",
        summary = "粘贴 .etaplugin / .zip / .tgz 插件包直链；下载后会先校验，再弹出权限确认，确认后才安装。",
        onDismissRequest = onDismiss,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TextField(
                state = urlField,
                lineLimits = TextFieldLineLimits.SingleLine,
                label = "插件包链接",
                modifier = Modifier.fillMaxWidth(),
            )
            DialogActions(
                confirmText = if (importing) "下载中…" else "下载并校验",
                confirmEnabled = !importing && urlField.text.toString().trim().length > 8,
                onCancel = onDismiss,
                onConfirm = { onConfirm(urlField.text.toString().trim()) },
            )
        }
    }
}
