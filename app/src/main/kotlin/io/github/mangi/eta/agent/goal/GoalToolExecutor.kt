package io.github.mangi.eta.agent.goal

import android.content.Context
import io.github.mangi.eta.agent.model.provider.AgentModelClient
import org.json.JSONObject

/**
 * 执行 create_goal / get_goal / update_goal：读写 [GoalStore] 中当前会话的目标。
 *
 * 结果同时编码到 `ToolResult.command`（与 update_task_list 同一条通道），
 * 供「工作过程」时间线归档；目标条 UI 与续跑判定直接读 [GoalStore]。
 *
 * 双重门禁：开关关闭或拿不到会话 id（如子代理/Mind 等非主聊天入口）时一律拒绝，
 * 即使旧历史里残留了工具调用也不会误写目标。
 */
internal object GoalToolExecutor {

    fun execute(
        toolName: String,
        args: JSONObject,
        context: Context,
        conversationId: String?,
        now: Long = System.currentTimeMillis(),
    ): AgentModelClient.ToolResult {
        if (!GoalStore.isEnabled()) {
            return error("GOAL_MODE_DISABLED", "目标模式未开启（设置中开启后可用），本次未执行")
        }
        val id = conversationId?.takeIf { it.isNotBlank() }
            ?: return error("NO_CONVERSATION", "当前入口没有会话上下文，目标工具不可用")
        return when (toolName) {
            AgentGoalToolCatalog.CREATE_TOOL_NAME -> create(args, context, id, now)
            AgentGoalToolCatalog.GET_TOOL_NAME -> get(context, id)
            AgentGoalToolCatalog.UPDATE_TOOL_NAME -> update(args, context, id, now)
            else -> error("UNKNOWN_TOOL", "未知目标工具：$toolName")
        }
    }

    private fun create(
        args: JSONObject,
        context: Context,
        conversationId: String,
        now: Long,
    ): AgentModelClient.ToolResult {
        val objective = args.optString("objective").trim()
            .ifBlank { args.optString("goal").trim() }
        if (objective.isBlank()) {
            return error("INVALID_ARGUMENT", "objective 不能为空：一句话写清要达成什么")
        }
        val previous = GoalStore.get(context, conversationId)
        val goal = GoalSnapshot(
            objective = objective.take(MAX_OBJECTIVE_CHARS),
            status = GoalStatus.ACTIVE,
            detail = args.optString("detail").trim().takeIf { it.isNotEmpty() }
                ?.take(MAX_DETAIL_CHARS),
            createdAt = now,
            updatedAt = now,
        )
        if (!GoalStore.save(context, conversationId, goal)) {
            return error("GOAL_SAVE_FAILED", "目标保存失败，本次未创建")
        }
        return result(goal) {
            put(
                "message",
                "目标已创建并处于 active。接下来请用 update_task_list 建立不超过 20 步的任务清单并开始执行；" +
                    "每轮结束系统会自动续跑，直到你标记 complete/blocked。",
            )
            previous?.takeIf { it.isActive }?.let {
                put("replaced_previous_objective", it.objective)
            }
        }
    }

    private fun get(context: Context, conversationId: String): AgentModelClient.ToolResult {
        val goal = GoalStore.get(context, conversationId)
            ?: return AgentModelClient.ToolResult(
                content = JSONObject()
                    .put("ok", true)
                    .put("goal", JSONObject.NULL)
                    .put("message", "当前会话没有目标。需要持续推进时用 create_goal 创建。")
                    .toString(),
            )
        return result(goal)
    }

    private fun update(
        args: JSONObject,
        context: Context,
        conversationId: String,
        now: Long,
    ): AgentModelClient.ToolResult {
        val status = GoalStatus.fromWire(args.optString("status"))
            ?: return error(
                "INVALID_ARGUMENT",
                "status 必须是 active / complete / blocked / paused 之一",
            )
        val current = GoalStore.get(context, conversationId)
            ?: return error("NO_GOAL", "当前会话没有目标，先用 create_goal 创建")
        val detail = args.optString("detail").trim().takeIf { it.isNotEmpty() }
            ?.take(MAX_DETAIL_CHARS)
        val objective = args.optString("objective").trim().takeIf { it.isNotEmpty() }
            ?.take(MAX_OBJECTIVE_CHARS)
        var next = current.copy(
            status = status,
            objective = objective ?: current.objective,
            detail = detail ?: current.detail,
            updatedAt = now,
        )
        // 从 paused/blocked/complete 恢复为 active 视为新一轮推进，续跑额度重新给满；
        // active 内部的 detail/objective 修订保留记账，避免模型靠反复 update 刷额度。
        if (status == GoalStatus.ACTIVE && current.status != GoalStatus.ACTIVE) {
            next = next.resetContinuationAccounting(now)
        }
        if (!GoalStore.save(context, conversationId, next)) {
            return error("GOAL_SAVE_FAILED", "目标保存失败，本次未更新")
        }
        return result(next) {
            put(
                "message",
                when (status) {
                    GoalStatus.ACTIVE -> "目标已恢复 active，系统将继续自动续跑。"
                    GoalStatus.COMPLETE -> "目标已标记 complete，自动续跑停止。"
                    GoalStatus.BLOCKED -> "目标已标记 blocked，自动续跑停止，等待用户介入。"
                    GoalStatus.PAUSED -> "目标已暂停，自动续跑停止。"
                },
            )
        }
    }

    private fun result(
        goal: GoalSnapshot,
        extra: JSONObject.() -> Unit = {},
    ): AgentModelClient.ToolResult {
        val payload = JSONObject()
            .put("ok", true)
            .put(
                "goal",
                JSONObject()
                    .put("objective", goal.objective)
                    .put("status", goal.status.wireName)
                    .put("detail", goal.detail ?: JSONObject.NULL)
                    .put("continuation_rounds", goal.continuationRounds)
                    .put("max_continuation_rounds", GoalContinuationPolicy.MAX_CONTINUATION_ROUNDS),
            )
            .apply(extra)
        return AgentModelClient.ToolResult(
            content = payload.toString(),
            command = goal.encode(),
        )
    }

    private fun error(code: String, message: String): AgentModelClient.ToolResult =
        AgentModelClient.ToolResult(
            content = JSONObject()
                .put("ok", false)
                .put("code", code)
                .put("message", message)
                .toString(),
        )

    private const val MAX_OBJECTIVE_CHARS = 500
    private const val MAX_DETAIL_CHARS = 1000
}
