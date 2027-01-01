package io.github.mangi.eta.agent.tasklist

import io.github.mangi.eta.agent.model.catalog.AgentToolSchema
import org.json.JSONArray
import org.json.JSONObject

/**
 * 实时任务清单工具 Schema：供 Agent 在执行多步骤复杂任务时声明并实时更新步骤进度。
 */
internal object AgentTaskListToolCatalog {
    const val TOOL_NAME = "update_task_list"

    fun appendTo(target: JSONArray) {
        val itemProps = JSONObject()
            .put("id", JSONObject().put("type", "string").put("description", "Unique step ID, e.g. step_1"))
            .put("title", JSONObject().put("type", "string").put("description", "Short step title"))
            .put(
                "status",
                JSONObject()
                    .put("type", "string")
                    .put("enum", JSONArray(listOf("pending", "in_progress", "completed", "failed")))
                    .put("description", "Step status: pending / in_progress / completed / failed"),
            )
            .put("detail", JSONObject().put("type", "string").put("description", "Optional short result or progress note"))

        val properties = JSONObject()
            .put("title", JSONObject().put("type", "string").put("description", "Overall task title (optional)"))
            .put(
                "items",
                JSONObject()
                    .put("type", "array")
                    .put(
                        "items",
                        JSONObject()
                            .put("type", "object")
                            .put("properties", itemProps)
                            .put("required", JSONArray(listOf("title", "status"))),
                    )
                    .put("description", "Full step list (pass the latest complete list each time), max 20 steps; excess is truncated and reported."),
            )

        target.put(
            AgentToolSchema.function(
                name = TOOL_NAME,
                description = "Create or update the live progress checklist for a multi-step task. For 3+ consecutive tool operations, create the steps first and update states at key stages and at the end; the client shows a bottom progress bar and archives it when done.",
                parameters = JSONObject()
                    .put("type", "object")
                    .put("properties", properties)
                    .put("required", JSONArray(listOf("items"))),
            ),
        )
    }
}
