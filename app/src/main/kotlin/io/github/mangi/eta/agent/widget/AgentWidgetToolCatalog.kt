package io.github.mangi.eta.agent.widget

import io.github.mangi.eta.agent.model.catalog.AgentToolSchema
import org.json.JSONArray
import org.json.JSONObject

/**
 * 独立卡片生成模型工具 Schema。
 *
 * 仅在用户配置了可用独立卡片模型、且为普通 chat 时注入主模型工具列表；
 * 未配置或模型被停用时完全不暴露，沿用原有内联 eta-widget 输出。
 */
internal object AgentWidgetToolCatalog {
    const val TOOL_NAME = "generate_widget"

    val names: Set<String> = setOf(TOOL_NAME)

    fun appendTo(target: JSONArray) {
        target.put(schema())
    }

    fun schema(): JSONObject {
        val properties = JSONObject()
            .put(
                "brief",
                JSONObject()
                    .put("type", "string")
                    .put(
                        "description",
                        "Self-contained card requirement: the card model cannot see chat history, so include the data, labels, units, interaction goal, and visual intent.",
                    ),
            )
            .put(
                "title",
                JSONObject()
                    .put("type", "string")
                    .put("description", "Optional card title (short, in the user's language, ~40 chars max)."),
            )
        return AgentToolSchema.function(
            name = TOOL_NAME,
            description = "Generate an interactive eta-widget card with the user-configured separate card model and show it directly in chat. Use for draggable/tappable widgets, calculators, charts, or parameter exploration; on success do not also output an eta-widget block or HTML.",
            parameters = JSONObject()
                .put("type", "object")
                .put("properties", properties)
                .put("required", JSONArray(listOf("brief"))),
        )
    }
}
