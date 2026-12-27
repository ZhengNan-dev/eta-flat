package io.github.mangi.eta.ui.components.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.goal.GoalContinuationPolicy
import io.github.mangi.eta.agent.goal.GoalSnapshot
import io.github.mangi.eta.agent.goal.GoalStatus
import io.github.mangi.eta.agent.tasklist.TaskListSnapshot
import io.github.mangi.eta.data.model.ChatBackgroundType
import io.github.mangi.eta.ui.app.LocalAppearanceSettings
import io.github.mangi.eta.ui.components.StatusError
import io.github.mangi.eta.ui.components.chat.shell.rememberFlatChatPalette
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 输入框上方的目标条（目标模式）：与 [LiveTaskProgressBar] 同壳样式，贴在其上方。
 *
 * 一行展示目标 + 状态/续跑轮数/任务进度，右侧暂停（active）或继续（paused/blocked）
 * 与清除按钮。complete 的目标由调用方隐藏，不长期占位。
 */
@Composable
internal fun GoalProgressBar(
    goal: GoalSnapshot,
    taskSnapshot: TaskListSnapshot?,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = rememberFlatChatPalette()
    val colors = MiuixTheme.colorScheme
    val statusColor = when (goal.status) {
        GoalStatus.ACTIVE -> colors.primary
        GoalStatus.BLOCKED -> StatusError
        GoalStatus.PAUSED -> palette.textSecondary
        GoalStatus.COMPLETE -> colors.primary
    }
    val shellShape = RoundedCornerShape(18.dp)
    val isCustomImage =
        LocalAppearanceSettings.current.chatBackground.type == ChatBackgroundType.CUSTOM_IMAGE
    val bgColor = if (isCustomImage) {
        palette.surfaceElevated.copy(alpha = 0.92f)
    } else {
        palette.surfaceElevated
    }

    Column(
        modifier = modifier
            .clip(shellShape)
            .shadow(elevation = 4.dp, shape = shellShape, clip = false)
            .background(bgColor, shellShape)
            .border(0.5.dp, palette.borderSubtle, shellShape)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.Flag,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = statusColor,
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = goal.objective,
                    style = MiuixTheme.textStyles.body2.copy(fontSize = 13.sp),
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = statusLine(goal, taskSnapshot),
                    style = MiuixTheme.textStyles.footnote2.copy(fontSize = 11.5.sp),
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            when (goal.status) {
                GoalStatus.ACTIVE -> GoalBarButton(
                    icon = Icons.Rounded.Pause,
                    description = stringResource(R.string.goal_pause),
                    tint = palette.textSecondary,
                    onClick = onPause,
                )
                GoalStatus.PAUSED, GoalStatus.BLOCKED -> GoalBarButton(
                    icon = Icons.Rounded.PlayArrow,
                    description = stringResource(R.string.goal_resume),
                    tint = colors.primary,
                    onClick = onResume,
                )
                GoalStatus.COMPLETE -> Unit
            }
            Spacer(modifier = Modifier.width(4.dp))
            GoalBarButton(
                icon = Icons.Rounded.Close,
                description = stringResource(R.string.goal_clear),
                tint = palette.textSecondary,
                onClick = onClear,
            )
        }
        goal.detail?.takeIf { it.isNotBlank() }?.let { detail ->
            Text(
                text = detail,
                style = MiuixTheme.textStyles.footnote2.copy(fontSize = 11.5.sp),
                color = palette.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 24.dp, top = 2.dp),
            )
        }
    }
}

@Composable
private fun statusLine(goal: GoalSnapshot, taskSnapshot: TaskListSnapshot?): String {
    val status = stringResource(
        when (goal.status) {
            GoalStatus.ACTIVE -> R.string.goal_status_active
            GoalStatus.COMPLETE -> R.string.goal_status_complete
            GoalStatus.BLOCKED -> R.string.goal_status_blocked
            GoalStatus.PAUSED -> R.string.goal_status_paused
        },
    )
    val rounds = stringResource(
        R.string.goal_rounds,
        goal.continuationRounds,
        GoalContinuationPolicy.MAX_CONTINUATION_ROUNDS,
    )
    val taskProgress = taskSnapshot
        ?.takeIf { it.totalCount > 0 }
        ?.let { stringResource(R.string.goal_task_progress, it.completedCount, it.totalCount) }
    return listOfNotNull(status, rounds, taskProgress).joinToString(" · ")
}

@Composable
private fun GoalBarButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    tint: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            modifier = Modifier.size(17.dp),
            tint = tint,
        )
    }
}
