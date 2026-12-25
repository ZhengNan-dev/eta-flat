package io.github.mangi.eta.ui.components.chat.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 聊天主界面外壳渲染模式：
 * - [FlatMinimal]：极简扁平 ChatGPT 风格壳层（无毛玻璃采样，轻阴影 + 极细描边）
 * - [MiuixGlass]：保留上游 Miuix 玻璃与渐进模糊壳层，便于比对与随时回切
 */
internal enum class ChatShellMode {
    FlatMinimal,
    MiuixGlass,
}

// 必须保持 FlatMinimal：自定义聊天背景层与附件弹窗分段按钮都挂在扁平壳上，
// Miuix 覆盖靠调色板/液态玻璃 chrome 实现，壳层切到 MiuixGlass 会丢背景且弹窗退化为列表菜单。
internal val LocalChatShellMode = staticCompositionLocalOf { ChatShellMode.FlatMinimal }

@Immutable
internal data class FlatChatPalette(
    val isDark: Boolean,
    val pageBackground: Color,
    val surfaceElevated: Color,
    val surfaceMuted: Color,
    val borderSubtle: Color,
    val shadowColor: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val accentBackground: Color,
    val accentForeground: Color,
    val disabledBackground: Color,
    val disabledForeground: Color,
)

@Composable
internal fun rememberFlatChatPalette(): FlatChatPalette {
    val colors = MiuixTheme.colorScheme
    val isDark = colors.surface.luminance() < 0.5f
    val pureBlack = isDark && colors.surface == Color.Black
    return remember(isDark, pureBlack, colors) {
        // 全量 Miuix/HyperOS 覆盖：扁平壳所有表面（设置/抽屉/气泡/输入/对话框/顶栏）
        // 统一映射到 MiuixTheme 色板，不再用硬编码灰阶。
        FlatChatPalette(
            isDark = isDark,
            pageBackground = if (pureBlack) Color.Black else colors.background,
            surfaceElevated = colors.surfaceContainerHigh.copy(alpha = if (isDark) 0.82f else 0.88f),
            surfaceMuted = colors.surfaceContainer.copy(alpha = if (isDark) 0.72f else 0.80f),
            borderSubtle = colors.outline.copy(alpha = if (isDark) 0.35f else 0.45f),
            shadowColor = Color.Black.copy(alpha = if (isDark) 0.42f else 0.10f),
            textPrimary = colors.onSurface,
            textSecondary = colors.onSurfaceVariantSummary,
            accentBackground = colors.primary,
            accentForeground = colors.onPrimary,
            disabledBackground = colors.surfaceContainer.copy(alpha = 0.55f),
            disabledForeground = colors.disabledOnSecondaryVariant,
        )
    }
}
