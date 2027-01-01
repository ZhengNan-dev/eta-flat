package io.github.mangi.eta.agent.plugin.tool

import io.github.mangi.eta.agent.model.catalog.AgentToolSchema
import org.json.JSONArray
import org.json.JSONObject

/**
 * 声明供模型调用的插件管理与校验工具。
 */
internal object AgentPluginToolCatalog {
    const val TOOL_LIST = "plugin_list"
    const val TOOL_VALIDATE = "plugin_validate"
    const val TOOL_STAGE_INSTALL = "plugin_stage_install"

    val names = setOf(TOOL_LIST, TOOL_VALIDATE, TOOL_STAGE_INSTALL)

    fun appendTo(target: JSONArray) {
        target.put(
            AgentToolSchema.function(
                name = TOOL_LIST,
                description = "List installed Eta plugins with enabled state, permissions, registered tools, and error/circuit-breaker status.",
                parameters = JSONObject()
                    .put("type", "object")
                    .put("properties", JSONObject()),
            ),
        )
        target.put(
            AgentToolSchema.function(
                name = TOOL_VALIDATE,
                description = "Validate a plugin directory: manifest.json spec, permission declarations, JS sync-model compatibility, and QuickJS syntax.",
                parameters = JSONObject()
                    .put("type", "object")
                    .put(
                        "properties",
                        JSONObject().put(
                            "dir_path",
                            JSONObject()
                                .put("type", "string")
                                .put("description", "Plugin directory path (workspace-relative or /workspace/...)"),
                        ),
                    )
                    .put("required", JSONArray(listOf("dir_path"))),
            ),
        )
        target.put(
            AgentToolSchema.function(
                name = TOOL_STAGE_INSTALL,
                description = "Run full validation, then package/stage the plugin and show the user an install-confirmation card (must wait for the user to tap confirm).",
                parameters = JSONObject()
                    .put("type", "object")
                    .put(
                        "properties",
                        JSONObject()
                            .put(
                                "dir_path",
                                JSONObject()
                                    .put("type", "string")
                                    .put("description", "Validated plugin directory path"),
                            )
                            .put(
                                "source_label",
                                JSONObject()
                                    .put("type", "string")
                                    .put("description", "Optional source label, e.g. \"AI created\" or \"ported from DSH/Operit\""),
                            ),
                    )
                    .put("required", JSONArray(listOf("dir_path"))),
            ),
        )
    }
}
