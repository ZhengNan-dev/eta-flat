package io.github.mangi.eta.agent.tasklist

import io.github.mangi.eta.agent.model.provider.AgentModelClient
import org.json.JSONObject

/**
 * 执行 `update_task_list` 工具：解析模型提交的步骤清单并编码到 `ToolResult.command`，
 * 供前端底部实时进度条与「工作过程」时间线同步展示与归档。
 *
 * 清单上限 [TaskListSnapshot.MAX_ITEMS] 步：超出部分截断，并在结果里明确报告
 * `truncated`/`dropped`，让模型知道要合并步骤而不是以为全部登记成功。
 */
internal object TaskListToolExecutor {
    fun execute(args: JSONObject): AgentModelClient.ToolResult {
        val snapshot = TaskListSnapshot.fromArgumentsJson(args.toString())
            ?: return AgentModelClient.ToolResult(
                content = JSONObject()
                    .put("ok", false)
                    .put("code", "INVALID_ARGUMENT")
                    .put("message", "items 不能为空且每项需包含 title")
                    .toString(),
            )
        val submittedCount = submittedItemCount(args)
        // 只报告「超上限截断」；无效项被解析丢弃不算截断，避免误导模型合并步骤。
        val dropped = if (submittedCount > TaskListSnapshot.MAX_ITEMS) {
            submittedCount - snapshot.totalCount
        } else {
            0
        }
        val payload = JSONObject()
            .put("ok", true)
            .put("completed", snapshot.completedCount)
            .put("total", snapshot.totalCount)
            .apply {
                snapshot.currentRunningItem?.let { put("current", it.title) }
                if (dropped > 0) {
                    put("truncated", true)
                    put("dropped", dropped)
                    put(
                        "message",
                        "任务清单最多 ${TaskListSnapshot.MAX_ITEMS} 步：提交了 $submittedCount 步，" +
                            "已截断保留前 ${snapshot.totalCount} 步，丢弃 $dropped 步。请合并步骤后重新提交完整清单。",
                    )
                }
            }
        return AgentModelClient.ToolResult(
            content = payload.toString(),
            command = snapshot.encode(),
        )
    }

    /** 模型实际提交的步数（与 fromArgumentsJson 相同的字段别名），用于计算截断量。 */
    private fun submittedItemCount(args: JSONObject): Int {
        for (key in listOf("items", "steps", "tasks", "todos", "subtasks")) {
            args.optJSONArray(key)?.let { return it.length() }
        }
        val keys = args.keys()
        while (keys.hasNext()) {
            args.optJSONArray(keys.next())?.let { return it.length() }
        }
        return 0
    }
}
