package io.github.mangi.eta.ui.screens.settings

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.agent.plugin.runtime.PluginLimitsStore
import io.github.mangi.eta.data.model.PluginRuntimeLimits
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.chat.shell.rememberFlatChatPalette
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 插件运行时限制（二级设置页）。
 *
 * 这些上限原先硬编码在 PluginHostBridge / PluginToolExecutor，改一次要重编 APK。
 * 现在落到 [PluginLimitsStore]（SharedPreferences），调完即时作用于下一次插件调用。
 *
 * 做成独立二级页而不是平铺在设置首页：七项限制是进阶配置，偶尔才改一次，
 * 塞在首页会把常用项挤下去。这里按「工具 / 网络 / 存储」分组，每组一张卡片。
 */
@Composable
internal fun PluginLimitsSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val palette = rememberFlatChatPalette()
    val isDark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    var limits by remember { mutableStateOf(PluginLimitsStore.current) }

    fun persist(next: PluginRuntimeLimits) {
        limits = PluginLimitsStore.write(context, next)
    }

    ScaffoldPage(
        title = "插件运行时限制",
        onBack = onBack,
    ) {
        item(key = "plugin_limits_tools") {
            SmallTitle("工具数量")
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                LimitSlider(
                    label = "单插件工具数上限",
                    caption = "一个插件最多能向模型注册多少工具（原版 16）",
                    value = limits.maxRegisteredTools.toFloat(),
                    valueRange = 1f..256f,
                    display = "${limits.maxRegisteredTools}",
                    isDark = isDark,
                    onValueChange = { persist(limits.copy(maxRegisteredTools = it.toInt())) },
                )
                LimitSlider(
                    label = "全局插件工具数上限",
                    caption = "所有插件合计能暴露多少工具，太多会挤占上下文预算（原版 32）",
                    value = limits.maxTotalPluginTools.toFloat(),
                    valueRange = 8f..1024f,
                    display = "${limits.maxTotalPluginTools}",
                    isDark = isDark,
                    onValueChange = { persist(limits.copy(maxTotalPluginTools = it.toInt())) },
                )
            }
        }

        item(key = "plugin_limits_network") {
            SmallTitle("网络")
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                LimitSlider(
                    label = "HTTP 请求超时",
                    caption = "单次 Eta.http.request 最长等待（原版 15 秒）",
                    value = (limits.maxHttpTimeoutMs / 1000L).toFloat(),
                    valueRange = 1f..600f,
                    display = "${limits.maxHttpTimeoutMs / 1000} 秒",
                    isDark = isDark,
                    onValueChange = { persist(limits.copy(maxHttpTimeoutMs = it.toLong() * 1000L)) },
                )
                LimitSlider(
                    label = "响应正文上限",
                    caption = "Eta.http.request 单次返回的正文大小（原版 2 MiB）",
                    value = limits.maxHttpResponseMiB.toFloat(),
                    valueRange = 1f..64f,
                    display = "${limits.maxHttpResponseMiB} MiB",
                    isDark = isDark,
                    onValueChange = { persist(limits.copy(maxHttpResponseMiB = it.toInt())) },
                )
                LimitSlider(
                    label = "下载落盘上限",
                    caption = "Eta.http.download 单次保存到插件目录的大小（原版 15 MiB）",
                    value = limits.maxHttpDownloadMiB.toFloat(),
                    valueRange = 1f..1024f,
                    display = "${limits.maxHttpDownloadMiB} MiB",
                    isDark = isDark,
                    onValueChange = { persist(limits.copy(maxHttpDownloadMiB = it.toInt())) },
                )
            }
        }

        item(key = "plugin_limits_storage") {
            SmallTitle("存储")
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                LimitSlider(
                    label = "单插件存储上限",
                    caption = "插件键值存储的总体积（原版 256 KiB）",
                    value = limits.maxStorageKiB.toFloat(),
                    valueRange = 16f..4096f,
                    display = "${limits.maxStorageKiB} KiB",
                    isDark = isDark,
                    onValueChange = { persist(limits.copy(maxStorageKiB = it.toInt())) },
                )
                LimitSlider(
                    label = "单文件读写上限",
                    caption = "插件私有目录里单个文件的读写体积（原版 512 KiB）",
                    value = limits.maxFsFileKiB.toFloat(),
                    valueRange = 16f..8192f,
                    display = "${limits.maxFsFileKiB} KiB",
                    isDark = isDark,
                    onValueChange = { persist(limits.copy(maxFsFileKiB = it.toInt())) },
                )
            }
        }

        item(key = "plugin_limits_actions") {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                TextButton(
                    text = "恢复默认值",
                    onClick = { limits = PluginLimitsStore.reset(context) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        item(key = "plugin_limits_note") {
            Text(
                text = "越界数值会自动夹回合法区间；改完立即生效，不用重启。",
                style = MiuixTheme.textStyles.footnote2.copy(fontSize = 11.5.sp),
                color = palette.textSecondary,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
        }
    }
}

/** 自绘数值滑块：与 ChatBackgroundSettingsSection 的 ValueSlider 同源写法。 */
@Composable
private fun LimitSlider(
    label: String,
    caption: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    display: String,
    isDark: Boolean,
    onValueChange: (Float) -> Unit,
) {
    val palette = rememberFlatChatPalette()
    val span = (valueRange.endInclusive - valueRange.start).takeIf { it.isFinite() && it > 0f } ?: 1f
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    val density = LocalDensity.current
    val trackHeight = with(density) { 5.dp.toPx() }
    val knobRadius = with(density) { 9.dp.toPx() }
    val activeColor = MiuixTheme.colorScheme.primary
    val trackColor = if (isDark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.10f)
    val knobFill = if (isDark) Color(0xFF1E1F22) else Color(0xFFFFFFFF)

    fun commit(x: Float, width: Float) {
        if (width <= 0f) return
        val next = valueRange.start + (x / width).coerceIn(0f, 1f) * span
        onValueChange(next.coerceIn(valueRange.start, valueRange.endInclusive))
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MiuixTheme.textStyles.footnote2.copy(
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = display,
                style = MiuixTheme.textStyles.footnote2.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = palette.textPrimary,
                maxLines = 1,
                softWrap = false,
            )
        }
        Text(
            text = caption,
            style = MiuixTheme.textStyles.footnote2.copy(fontSize = 11.5.sp),
            color = palette.textSecondary,
        )

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(26.dp)
                .pointerInput(valueRange) {
                    detectTapGestures { offset ->
                        commit(offset.x, size.width.toFloat())
                    }
                }
                .pointerInput(valueRange) {
                    detectDragGestures { change, _ ->
                        commit(change.position.x, size.width.toFloat())
                        change.consume()
                    }
                },
        ) {
            val centerY = size.height / 2f
            val usable = (size.width - knobRadius * 2f).coerceAtLeast(1f)
            val startX = knobRadius
            val knobX = startX + usable * fraction
            val top = centerY - trackHeight / 2f

            drawRoundRect(
                color = trackColor,
                topLeft = Offset(startX, top),
                size = Size(usable, trackHeight),
                cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f),
            )
            if (fraction > 0f) {
                drawRoundRect(
                    color = activeColor,
                    topLeft = Offset(startX, top),
                    size = Size(usable * fraction, trackHeight),
                    cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f),
                )
            }
            drawCircle(color = activeColor, radius = knobRadius, center = Offset(knobX, centerY))
            drawCircle(
                color = knobFill,
                radius = knobRadius * 0.52f,
                center = Offset(knobX, centerY),
            )
        }
    }
}
