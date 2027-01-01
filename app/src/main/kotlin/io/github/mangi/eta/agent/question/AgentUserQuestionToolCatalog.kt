package io.github.mangi.eta.agent.question

import io.github.mangi.eta.agent.model.catalog.AgentToolSchema
import org.json.JSONArray
import org.json.JSONObject

/**
 * 交互式方案询问工具 Schema：在存在明显方案分歧或需澄清关键偏好时，
 * 弹出原生选择框（自动编号 A/B/C… 并在末尾自动附带「其他（自定义填写）」）由用户确认后再继续执行。
 */
internal object AgentUserQuestionToolCatalog {
    const val TOOL_NAME = "ask_user_question"

    fun appendTo(target: JSONArray) {
        val optionProps = JSONObject()
            .put("label", JSONObject().put("type", "string").put("description", "Short option label (no A/B/C prefix needed)"))
            .put("description", JSONObject().put("type", "string").put("description", "Optional short explanation or when it fits"))
            .put("recommended", JSONObject().put("type", "boolean").put("description", "Whether this is the recommended option"))

        val questionProps = JSONObject()
            .put("id", JSONObject().put("type", "string").put("description", "Unique question ID, e.g. q_1"))
            .put("question", JSONObject().put("type", "string").put("description", "The question the user must decide"))
            .put("multi_select", JSONObject().put("type", "boolean").put("description", "Allow multiple selections (default false)"))
            .put(
                "options",
                JSONObject()
                    .put("type", "array")
                    .put(
                        "items",
                        JSONObject()
                            .put("type", "object")
                            .put("properties", optionProps)
                            .put("required", JSONArray(listOf("label"))),
                    )
                    .put("description", "2-6 concrete preset options; the client auto-appends an \"other (custom)\" option — do not add one yourself."),
            )

        val properties = JSONObject()
            .put("title", JSONObject().put("type", "string").put("description", "Dialog title (optional)"))
            .put(
                "questions",
                JSONObject()
                    .put("type", "array")
                    .put(
                        "items",
                        JSONObject()
                            .put("type", "object")
                            .put("properties", questionProps)
                            .put("required", JSONArray(listOf("question", "options"))),
                    )
                    .put("description", "1-4 questions."),
            )

        target.put(
            AgentToolSchema.function(
                name = TOOL_NAME,
                description = "When implementation options, styles, or config preferences diverge and the user must decide, show a native decision dialog with A/B/C options plus auto-appended \"other (custom)\". This round pauses until the user submits.",
                parameters = JSONObject()
                    .put("type", "object")
                    .put("properties", properties)
                    .put("required", JSONArray(listOf("questions"))),
            ),
        )
    }
}
