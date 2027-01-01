package io.github.mangi.eta.agent.goal

import io.github.mangi.eta.agent.model.catalog.AgentToolSchema
import org.json.JSONArray
import org.json.JSONObject

/**
 * 目标模式工具 Schema（参考 Maple Code 的 create_goal / get_goal / update_goal）。
 *
 * 仅在设置里开启「目标模式」且处于主聊天会话时注册（见 AgentToolCatalog 的 goalTools
 * 与 AgentRuntimeRunExecutor 的注册条件）；关闭时模型完全看不到这三个工具。
 */
internal object AgentGoalToolCatalog {
    const val CREATE_TOOL_NAME = "create_goal"
    const val GET_TOOL_NAME = "get_goal"
    const val UPDATE_TOOL_NAME = "update_goal"

    val names: Set<String> = setOf(CREATE_TOOL_NAME, GET_TOOL_NAME, UPDATE_TOOL_NAME)

    /** 目标模式开启且工具可见时注入系统提示的指引（AgentPromptBuilder 按可见工具名决定）。 */
    const val GUIDANCE: String =
        "<goal_mode>\n" +
            "- Goal mode is on: when the user gives a goal needing multi-round sustained work (or explicitly asks to keep going until done), first call create_goal, then build a ≤20-step checklist with update_task_list, then execute. Do not create goals for simple Q&A or one-step tasks.\n" +
            "- While a goal is active the system auto-continues after each reply until you call update_goal with complete (achieved and verified) or blocked (truly stuck on external conditions needing the user). Do not stop early waiting to be nudged, and never falsely report complete to end.\n" +
            "- Make substantive progress every round: advance with tools and update step states via update_task_list. 3 rounds with no tool calls or no task-state change, or 40 auto-continue rounds, auto-pauses the goal.\n" +
            "- If unsure of goal state, call get_goal first; if the user paused/cleared it, trust get_goal and do not resume a paused goal unless explicitly asked.\n" +
            "</goal_mode>"

    fun appendTo(target: JSONArray) {
        target.put(
            AgentToolSchema.function(
                name = CREATE_TOOL_NAME,
                description = "Create a sustained goal for this conversation (goal mode). It starts active: the system auto-continues after each reply until you mark complete/blocked via update_goal, the user pauses, or 3 rounds without progress / 40 rounds auto-pauses it. Immediately build a ≤20-step checklist with update_task_list. Replaces any existing goal.",
                parameters = JSONObject()
                    .put("type", "object")
                    .put(
                        "properties",
                        JSONObject()
                            .put(
                                "objective",
                                JSONObject()
                                    .put("type", "string")
                                    .put("description", "The goal itself: one sentence stating what to achieve and the acceptance criteria"),
                            )
                            .put(
                                "detail",
                                JSONObject()
                                    .put("type", "string")
                                    .put("description", "Optional background, constraints, and known information"),
                            ),
                    )
                    .put("required", JSONArray(listOf("objective"))),
            ),
        )
        target.put(
            AgentToolSchema.function(
                name = GET_TOOL_NAME,
                description = "Read the current goal state (objective/status/detail and rounds run). Call this first when unsure whether a goal exists or was paused; do not assume from memory.",
                parameters = JSONObject()
                    .put("type", "object")
                    .put("properties", JSONObject()),
            ),
        )
        target.put(
            AgentToolSchema.function(
                name = UPDATE_TOOL_NAME,
                description = "Update goal status: complete=achieved and verified (stops auto-continue); blocked=stuck on external conditions needing the user (stops; state where in detail); paused=pause voluntarily (stops); active=resume (only when the user explicitly asks to continue). Optionally revise objective or add detail progress notes.",
                parameters = JSONObject()
                    .put("type", "object")
                    .put(
                        "properties",
                        JSONObject()
                            .put(
                                "status",
                                JSONObject()
                                    .put("type", "string")
                                    .put(
                                        "enum",
                                        JSONArray(listOf("active", "complete", "blocked", "paused")),
                                    )
                                    .put("description", "New goal status"),
                            )
                            .put(
                                "detail",
                                JSONObject()
                                    .put("type", "string")
                                    .put("description", "Optional progress notes, completion evidence, or blocker reason"),
                            )
                            .put(
                                "objective",
                                JSONObject()
                                    .put("type", "string")
                                    .put("description", "Optional revised objective wording (omit to keep unchanged)"),
                            ),
                    )
                    .put("required", JSONArray(listOf("status"))),
            ),
        )
    }
}
