package io.github.mangi.eta.ui.components.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.widget.WidgetActivityPayload
import io.github.mangi.eta.ui.components.StatusError
import io.github.mangi.eta.ui.markdown.MarkdownTone
import io.github.mangi.eta.ui.markdown.rememberMarkdownStyle
import io.github.mangi.eta.ui.markdown.rich.EtaWidgetCard
import io.github.mangi.eta.ui.markdown.rich.RichBlockParser
import io.github.mangi.eta.ui.model.ToolActivityMessageUi
import io.github.mangi.eta.ui.model.ToolActivityStatusUi
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 聊天流中的独立卡片工具消息（脱离 work-process 折叠，直接展示在对话正文）。
 * 成功时直接解码 WidgetActivityPayload 并交给统一的 EtaWidgetCard 沙箱渲染。
 */
@Composable
internal fun AgentWidgetMessageCard(
    message: ToolActivityMessageUi,
    assistantOverlay: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val payload = remember(message.command) { WidgetActivityPayload.decode(message.command) }
    val horizontalPad = if (assistantOverlay) 14.dp else 20.dp

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPad, vertical = 6.dp),
    ) {
        when (message.status) {
            ToolActivityStatusUi.Running -> WidgetPlaceholderCard(payload)
            ToolActivityStatusUi.Success -> {
                val parsed = remember(payload?.html) {
                    payload?.html?.takeIf { it.isNotBlank() }?.let { html -> RichBlockParser.parseWidget(html) }
                }
                val spec = parsed?.let { block ->
                    val title = payload?.title?.takeIf { it.isNotBlank() } ?: block.title
                    block.copy(title = title)
                }
                if (spec != null) {
                    val style = rememberMarkdownStyle(MarkdownTone.Answer)
                    EtaWidgetCard(spec = spec, style = style)
                } else {
                    WidgetStatusNotice(
                        isError = true,
                        title = stringResource(R.string.widget_card_unrenderable),
                        detail = payload?.errorMessage ?: message.outcomeLine() ?: message.resultSummary,
                    )
                }
            }
            ToolActivityStatusUi.Failed, ToolActivityStatusUi.Unknown -> {
                WidgetStatusNotice(
                    isError = true,
                    title = stringResource(R.string.widget_card_failed),
                    detail = payload?.errorMessage
                        ?: message.outcomeLine()
                        ?: message.resultSummary,
                )
            }
        }
    }
}

@Composable
private fun WidgetPlaceholderCard(payload: WidgetActivityPayload?) {
    val accent = MiuixTheme.colorScheme.primary
    val bg = MiuixTheme.colorScheme.surfaceContainerHigh
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Dashboard,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(18.dp),
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(R.string.widget_card_generating),
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface,
            )
            val title = payload?.title?.takeIf { it.isNotBlank() }
            if (title != null) {
                Text(
                    text = title,
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else if (!payload?.brief.isNullOrBlank()) {
                Text(
                    text = payload.brief,
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun WidgetStatusNotice(
    isError: Boolean,
    title: String,
    detail: String?,
) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val bg = if (isError) {
        StatusError.copy(alpha = if (dark) 0.16f else 0.09f)
    } else {
        MiuixTheme.colorScheme.surfaceContainerHigh
    }
    val tint = if (isError) StatusError else MiuixTheme.colorScheme.primary

    Row(
        modifier = Modifier
            .widthIn(max = 324.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .padding(horizontal = 13.dp, vertical = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = if (isError) Icons.Rounded.ErrorOutline else Icons.Rounded.AutoAwesome,
            contentDescription = null,
            tint = tint,
            modifier = Modifier
                .padding(top = 1.dp)
                .size(18.dp),
        )
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = title,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface,
            )
            if (!detail.isNullOrBlank()) {
                Text(
                    text = detail,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
    }
}
