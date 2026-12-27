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
            "- 目标模式已开启：用户给出需要多轮持续推进才能完成的目标（或明确要求持续做到完成）时，先调用 create_goal 登记目标，再用 update_task_list 建立不超过 20 步的任务清单，然后开始执行。简单问答或一步能完成的事不要建目标。\n" +
            "- 目标处于 active 时，你的每一轮回复结束后系统会自动续跑下一轮，直到你调用 update_goal 把状态改为 complete（目标已达成并复核）或 blocked（确实被外部条件卡住、需要用户介入）。不要在未达成时就停下等用户催促，也不要为了结束而谎报 complete。\n" +
            "- 每一轮都要有实质进展：调用工具推进，并用 update_task_list 更新步骤状态。连续 3 轮无工具调用或任务状态无变化、或单次自动续跑达到 40 轮，系统会自动暂停目标。\n" +
            "- 不确定当前目标状态时先调用 get_goal；用户暂停或清除了目标时以 get_goal 的结果为准，不要自行恢复已暂停的目标，除非用户明确要求继续。\n" +
            "</goal_mode>"

    fun appendTo(target: JSONArray) {
        target.put(
            AgentToolSchema.function(
                name = CREATE_TOOL_NAME,
                description = "为当前会话创建一个持续推进的目标（目标模式）。" +
                    "创建后目标处于 active：每轮回复结束系统会自动续跑，直到你用 update_goal 标记 complete/blocked、" +
                    "用户暂停，或连续 3 轮无实质进展/续跑满 40 轮自动暂停。" +
                    "创建后应立即用 update_task_list 建立不超过 20 步的任务清单。已有目标时将替换为新目标。",
                parameters = JSONObject()
                    .put("type", "object")
                    .put(
                        "properties",
                        JSONObject()
                            .put(
                                "objective",
                                JSONObject()
                                    .put("type", "string")
                                    .put("description", "目标本身：一句话写清要达成什么、验收标准是什么"),
                            )
                            .put(
                                "detail",
                                JSONObject()
                                    .put("type", "string")
                                    .put("description", "可选补充：背景、约束、已知信息"),
                            ),
                    )
                    .put("required", JSONArray(listOf("objective"))),
            ),
        )
        target.put(
            AgentToolSchema.function(
                name = GET_TOOL_NAME,
                description = "读取当前会话的目标状态（objective/status/detail 与已续跑轮数）。" +
                    "不确定目标是否存在、是否被用户暂停时先调用本工具，不要凭记忆假设。",
                parameters = JSONObject()
                    .put("type", "object")
                    .put("properties", JSONObject()),
            ),
        )
        target.put(
            AgentToolSchema.function(
                name = UPDATE_TOOL_NAME,
                description = "更新当前目标的状态：complete=已达成并复核（停止续跑）；" +
                    "blocked=被外部条件卡住需要用户介入（停止续跑，detail 写清卡在哪）；" +
                    "paused=主动暂停（停止续跑）；active=恢复推进（仅在用户明确要求继续时使用）。" +
                    "可选同时修订 objective 或补充 detail 进展说明。",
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
                                    .put("description", "新的目标状态"),
                            )
                            .put(
                                "detail",
                                JSONObject()
                                    .put("type", "string")
                                    .put("description", "可选：进展说明、完成证据或阻塞原因"),
                            )
                            .put(
                                "objective",
                                JSONObject()
                                    .put("type", "string")
                                    .put("description", "可选：修订后的目标表述（不传则保持不变）"),
                            ),
                    )
                    .put("required", JSONArray(listOf("status"))),
            ),
        )
    }
}
