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
                        "自包含的卡片生成需求：卡片生成模型看不到聊天历史，必须写清需要展示的数据、标签、单位、交互目标与视觉意图。",
                    ),
            )
            .put(
                "title",
                JSONObject()
                    .put("type", "string")
                    .put("description", "可选卡片标题（简短中文或用户语言，最多约 40 字）。"),
            )
        return AgentToolSchema.function(
            name = TOOL_NAME,
            description = "调用用户配置的独立卡片模型生成交互式 eta-widget 卡片并直接展示在聊天中。需要可拖动/可点按的小组件、计算器、图表或参数探索时使用；调用成功后不要再输出 eta-widget 代码块或 HTML。",
            parameters = JSONObject()
                .put("type", "object")
                .put("properties", properties)
                .put("required", JSONArray(listOf("brief"))),
        )
    }
}
