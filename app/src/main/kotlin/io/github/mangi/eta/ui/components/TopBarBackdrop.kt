package io.github.mangi.eta.ui.components

import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import io.github.mangi.eta.ui.app.LocalAppearanceSettings
import io.github.mangi.eta.ui.layout.TopBarBackdropLayout
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.ProgressiveBlur
import top.yukonga.miuix.kmp.blur.progressiveTextureBlur
import top.yukonga.miuix.kmp.glass.GlassTopAppBarDefaults

@Composable
internal fun progressiveTopBarBackdrop(backdrop: Backdrop?): Backdrop? =
    backdrop.takeIf { LocalAppearanceSettings.current.progressiveBlurEnabled && runtimeShaderSupported }

@Composable
internal fun TopBarBackdrop(
    progressiveBackdrop: Backdrop?,
    backgroundColor: Color,
    fallbackBrush: Brush,
    modifier: Modifier = Modifier,
    captureModifier: Modifier = Modifier,
    scrimAlphaScale: Float = 1f,
    content: @Composable () -> Unit,
) {
    val background = if (progressiveBackdrop != null) {
        val scale = scrimAlphaScale.coerceIn(0f, 1f)
        val scrimBrush = remember(backgroundColor, scale) {
            Brush.verticalGradient(
                0f to backgroundColor.copy(alpha = 0.56f * scale),
                0.25f to backgroundColor.copy(alpha = 0.48f * scale),
                0.5f to backgroundColor.copy(alpha = 0.34f * scale),
                0.75f to backgroundColor.copy(alpha = 0.16f * scale),
                0.9f to backgroundColor.copy(alpha = 0.05f * scale),
                1f to Color.Transparent,
            )
        }
        captureModifier
            .progressiveTextureBlur(
                backdrop = progressiveBackdrop,
                shape = RectangleShape,
                gradient = ProgressiveBlur.Top,
                blurRadius = GlassTopAppBarDefaults.ProgressiveBlurRadius.value,
            )
            .drawWithContent {
                drawContent()
                drawRect(brush = scrimBrush)
            }
    } else {
        Modifier.background(fallbackBrush)
    }
    TopBarBackdropLayout(
        modifier = modifier,
        backgroundHeight = { height ->
            if (progressiveBackdrop != null) height + GlassTopAppBarDefaults.ProgressiveBlurOverhang.roundToPx()
            else height + GlassTopAppBarDefaults.BandOverhang.roundToPx()
        },
        backgroundModifier = background,
        content = content,
    )
}
