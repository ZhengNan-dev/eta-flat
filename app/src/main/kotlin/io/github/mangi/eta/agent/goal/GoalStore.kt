package io.github.mangi.eta.agent.goal

import android.content.Context
import android.content.SharedPreferences
import io.github.mangi.eta.config.Prefs

/**
 * 目标状态的按会话存储。
 *
 * 复用本地 Agent 配置（[Prefs.localAgentPreferences]，与目标模式开关同一份），
 * 每个会话一条 `agent_goal_v1_<conversationId>` JSON。工具执行、续跑判定与目标条 UI
 * 都经这里读写，不引入新的数据库表或 IPC 字段。
 *
 * 写入用 commit：目标状态是续跑的事实源，进程在两轮之间被杀也不能丢；
 * 数据量只有一条小 JSON，同步写成本可忽略。
 */
internal object GoalStore {
    private const val KEY_PREFIX = "agent_goal_v1_"

    /** 目标模式总开关（默认关）。关时工具不注册、续跑不触发。 */
    fun isEnabled(): Boolean = Prefs.isEnabled(Prefs.Keys.AGENT_GOAL_MODE_ENABLED)

    fun keyFor(conversationId: String): String = KEY_PREFIX + conversationId

    private fun preferences(context: Context?): SharedPreferences? {
        Prefs.localAgentPreferences()?.let { return it }
        if (context != null) {
            Prefs.initLocal(context)
            return Prefs.localAgentPreferences()
        }
        return null
    }

    fun get(context: Context?, conversationId: String?): GoalSnapshot? {
        val id = conversationId?.takeIf { it.isNotBlank() } ?: return null
        val prefs = preferences(context) ?: return null
        return GoalSnapshot.decode(
            runCatching { prefs.getString(keyFor(id), null) }.getOrNull(),
        )
    }

    fun save(context: Context?, conversationId: String?, goal: GoalSnapshot): Boolean {
        val id = conversationId?.takeIf { it.isNotBlank() } ?: return false
        val prefs = preferences(context) ?: return false
        return runCatching {
            prefs.edit().putString(keyFor(id), goal.encode()).commit()
        }.getOrDefault(false)
    }

    fun clear(context: Context?, conversationId: String?): Boolean {
        val id = conversationId?.takeIf { it.isNotBlank() } ?: return false
        val prefs = preferences(context) ?: return false
        return runCatching {
            prefs.edit().remove(keyFor(id)).commit()
        }.getOrDefault(false)
    }

    /** 读-改-写：目标不存在或 transform 返回 null 时不写，返回写入后的快照。 */
    fun update(
        context: Context?,
        conversationId: String?,
        transform: (GoalSnapshot) -> GoalSnapshot?,
    ): GoalSnapshot? {
        val current = get(context, conversationId) ?: return null
        val next = transform(current) ?: return current
        if (next == current) return current
        return if (save(context, conversationId, next)) next else current
    }
}
