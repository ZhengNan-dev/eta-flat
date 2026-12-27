package io.github.mangi.eta.agent.goal

import androidx.compose.runtime.Immutable
import io.github.mangi.eta.agent.tasklist.TaskListSnapshot
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 目标状态。wireName 是工具参数/结果与持久化共用的稳定词表。 */
@Immutable
@Serializable
internal enum class GoalStatus(val wireName: String) {
    ACTIVE("active"),
    COMPLETE("complete"),
    BLOCKED("blocked"),
    PAUSED("paused"),
    ;

    companion object {
        fun fromWire(raw: String?): GoalStatus? = when (raw?.trim()?.lowercase()) {
            "active", "running", "in_progress" -> ACTIVE
            "complete", "completed", "done", "finished" -> COMPLETE
            "blocked", "stuck" -> BLOCKED
            "paused", "pause", "stopped" -> PAUSED
            else -> null
        }
    }
}

/**
 * 单个会话的目标快照（目标模式，参考 Maple Code）。
 *
 * 按会话持久化在本地 Agent 配置里（见 [GoalStore]），工具执行侧与聊天 UI 读同一份，
 * 因此用户在输入框上方暂停/清除后，模型下一次 `get_goal` 看到的就是最新状态。
 *
 * [continuationRounds] / [noProgressStreak] / [lastTaskSignature] 是自动续跑的记账字段：
 * 只由续跑策略与「新建/恢复目标、用户手动发消息」重置，模型经 `update_goal` 改状态时保留。
 */
@Immutable
@Serializable
internal data class GoalSnapshot(
    val version: Int = VERSION,
    val objective: String,
    val status: GoalStatus = GoalStatus.ACTIVE,
    val detail: String? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val continuationRounds: Int = 0,
    val noProgressStreak: Int = 0,
    val lastTaskSignature: String? = null,
) {
    val isActive: Boolean get() = status == GoalStatus.ACTIVE

    fun encode(): String = json.encodeToString(this)

    /** 新建/恢复/用户手动介入时清零续跑记账，重新给满续跑额度。 */
    fun resetContinuationAccounting(now: Long): GoalSnapshot = copy(
        continuationRounds = 0,
        noProgressStreak = 0,
        lastTaskSignature = null,
        updatedAt = now,
    )

    companion object {
        const val VERSION = 1

        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            encodeDefaults = true
            coerceInputValues = true
        }

        fun decode(raw: String?): GoalSnapshot? {
            val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            return runCatching { json.decodeFromString<GoalSnapshot>(trimmed) }
                .getOrNull()
                ?.takeIf { it.objective.isNotBlank() }
        }

        /**
         * 任务清单的「状态签名」：只看步骤 id 与状态，不看标题/说明的措辞变化。
         * 续跑策略用它判断一轮里任务状态有没有实质推进。
         */
        fun taskSignature(snapshot: TaskListSnapshot?): String? =
            snapshot?.items
                ?.takeIf { it.isNotEmpty() }
                ?.joinToString(separator = "|") { item -> "${item.id}:${item.status.name}" }
    }
}
