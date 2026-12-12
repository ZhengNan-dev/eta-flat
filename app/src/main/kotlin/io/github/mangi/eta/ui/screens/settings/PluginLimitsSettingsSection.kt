package io.github.mangi.eta.ui.screens.settings

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.agent.plugin.runtime.PluginLimitsStore
import io.github.mangi.eta.data.model.PluginRuntimeLimits
import io.github.mangi.eta.ui.components.chat.shell.rememberFlatChatPalette
import top.yukonga.miuix.kmp.basic.Text

/**
 * 「插件运行时限制」设置区块。
 *
 * 这些上限原先全硬编码在 PluginHostBridge / PluginToolExecutor，改一次要重编 APK。
 * 现在全部落到 [PluginLimitsStore]（SharedPreferences），调完即时作用于下一次插件调用。
 *
 * 用 − / + 步进而非滑块：数值都是有意义的离散档位（工具数、秒、MiB），步进能精确落在
 * 目标值上，也不会在滑动手滑时一步窜到极端值。每格都写清「原版」基准，方便随时对照。
 */
@Composable
internal fun PluginLimitsSettingsSection(context: Context) {
    val palette = rememberFlatChatPalette()
    var limits by remember { mutableStateOf(PluginLimitsStore.current) }

    fun persist(next: PluginRuntimeLimits) {
        limits = PluginLimitsStore.write(context, next)
    }

    FlatSettingsGroupCard(modifier = Modifier.padding(bottom = 6.dp)) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            LimitStepRow(
                title = "单插件工具数上限",
                caption = "一个插件最多能向模型注册多少工具（原版 16）",
                valueText = "${limits.maxRegisteredTools}",
                textColor = palette.textPrimary,
                mutedColor = palette.textSecondary,
                stepColor = palette.surfaceMuted,
                onMinus = { persist(limits.copy(maxRegisteredTools = limits.maxRegisteredTools - 4)) },
                onPlus = { persist(limits.copy(maxRegisteredTools = limits.maxRegisteredTools + 4)) },
            )
            LimitStepRow(
                title = "全局插件工具数上限",
                caption = "所有插件合计能暴露多少工具，太多会挤占上下文预算（原版 32）",
                valueText = "${limits.maxTotalPluginTools}",
                textColor = palette.textPrimary,
                mutedColor = palette.textSecondary,
                stepColor = palette.surfaceMuted,
                onMinus = { persist(limits.copy(maxTotalPluginTools = limits.maxTotalPluginTools - 8)) },
                onPlus = { persist(limits.copy(maxTotalPluginTools = limits.maxTotalPluginTools + 8)) },
            )
            LimitStepRow(
                title = "HTTP 请求超时",
                caption = "单次 Eta.http.request 最长等待（原版 15 秒）",
                valueText = "${limits.maxHttpTimeoutMs / 1000} 秒",
                textColor = palette.textPrimary,
                mutedColor = palette.textSecondary,
                stepColor = palette.surfaceMuted,
                onMinus = { persist(limits.copy(maxHttpTimeoutMs = limits.maxHttpTimeoutMs - 15_000L)) },
                onPlus = { persist(limits.copy(maxHttpTimeoutMs = limits.maxHttpTimeoutMs + 15_000L)) },
            )
            LimitStepRow(
                title = "响应正文上限",
                caption = "Eta.http.request 单次返回的正文大小（原版 2 MiB）",
                valueText = "${limits.maxHttpResponseMiB} MiB",
                textColor = palette.textPrimary,
                mutedColor = palette.textSecondary,
                stepColor = palette.surfaceMuted,
                onMinus = { persist(limits.copy(maxHttpResponseMiB = limits.maxHttpResponseMiB - 1)) },
                onPlus = { persist(limits.copy(maxHttpResponseMiB = limits.maxHttpResponseMiB + 1)) },
            )
            LimitStepRow(
                title = "下载落盘上限",
                caption = "Eta.http.download 单次保存到插件目录的大小（原版 15 MiB）",
                valueText = "${limits.maxHttpDownloadMiB} MiB",
                textColor = palette.textPrimary,
                mutedColor = palette.textSecondary,
                stepColor = palette.surfaceMuted,
                onMinus = { persist(limits.copy(maxHttpDownloadMiB = limits.maxHttpDownloadMiB - 16)) },
                onPlus = { persist(limits.copy(maxHttpDownloadMiB = limits.maxHttpDownloadMiB + 16)) },
            )
            LimitStepRow(
                title = "单插件存储上限",
                caption = "插件键值存储的总体积（原版 256 KiB）",
                valueText = "${limits.maxStorageKiB} KiB",
                textColor = palette.textPrimary,
                mutedColor = palette.textSecondary,
                stepColor = palette.surfaceMuted,
                onMinus = { persist(limits.copy(maxStorageKiB = limits.maxStorageKiB - 64)) },
                onPlus = { persist(limits.copy(maxStorageKiB = limits.maxStorageKiB + 64)) },
            )
            LimitStepRow(
                title = "单文件读写上限",
                caption = "插件私有目录里单个文件的读写体积（原版 512 KiB）",
                valueText = "${limits.maxFsFileKiB} KiB",
                textColor = palette.textPrimary,
                mutedColor = palette.textSecondary,
                stepColor = palette.surfaceMuted,
                onMinus = { persist(limits.copy(maxFsFileKiB = limits.maxFsFileKiB - 128)) },
                onPlus = { persist(limits.copy(maxFsFileKiB = limits.maxFsFileKiB + 128)) },
            )

            Box(
                modifier = Modifier
                    .padding(top = 6.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { limits = PluginLimitsStore.reset(context) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = "恢复默认值",
                    fontSize = 13.sp,
                    color = palette.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }

    Text(
        text = "数值越界会自动夹回合法区间；改完立即生效，不需要重启。",
        fontSize = 11.5.sp,
        color = palette.textSecondary,
        modifier = Modifier.padding(start = 28.dp, end = 28.dp, top = 6.dp, bottom = 10.dp),
    )
}

@Composable
private fun LimitStepRow(
    title: String,
    caption: String,
    valueText: String,
    textColor: Color,
    mutedColor: Color,
    stepColor: Color,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
) {
    Row(
        modifier = Modifier.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.padding(end = 10.dp)) {
            Text(
                text = title,
                fontSize = 14.sp,
                color = textColor,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = caption,
                fontSize = 11.5.sp,
                color = mutedColor,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            StepButton(text = "−", textColor = textColor, background = stepColor, onClick = onMinus)
            Box(
                modifier = Modifier.padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = valueText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = textColor,
                )
            }
            StepButton(text = "+", textColor = textColor, background = stepColor, onClick = onPlus)
        }
    }
}

@Composable
private fun StepButton(
    text: String,
    textColor: Color,
    background: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(background)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = textColor,
        )
    }
}
