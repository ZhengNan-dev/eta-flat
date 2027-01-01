package io.github.mangi.eta.agent.inspect

import io.github.mangi.eta.agent.model.catalog.AgentToolSchema
import org.json.JSONArray
import org.json.JSONObject

internal object AppInspectToolCatalog {
    const val TOOL_NAME = "app_inspect"

    fun appendTo(tools: JSONArray, advanced: Boolean) {
        val actions = if (advanced) {
            listOf("view_tree", "extract_list", "inspect_object", "find_instances")
        } else {
            listOf("view_tree", "extract_list")
        }
        val actionDescription = if (advanced) {
            "Inspect action: view_tree reads the target app's native View tree and list containers; " +
                "extract_list batch-extracts loaded list data and image/link URLs from RecyclerView/ListView adapters; " +
                "inspect_object drills into runtime object fields/collections by target_ref; " +
                "find_instances searches live heap instances by class-name fragment."
        } else {
            "Inspect action: view_tree reads the target app's native View tree and list containers (bypasses anti-accessibility); " +
                "extract_list batch-extracts loaded list data and image/link URLs from RecyclerView/ListView adapters."
        }
        val description = if (advanced) {
            "Requires Root. Zero-injection read-only inspection of the target app ART heap and native View tree: anti-accessibility page observation, no-paging batch list extraction, and deep runtime object inspection."
        } else {
            "Requires Root. Zero-injection read-only inspection of the target app ART heap and native View tree: anti-accessibility page observation and no-paging batch extraction of loaded lists."
        }

        val properties = JSONObject()
            .put(
                "action",
                JSONObject()
                    .put("type", "string")
                    .put("enum", JSONArray(actions))
                    .put("description", actionDescription),
            )
            .put(
                "package_name",
                JSONObject()
                    .put("type", "string")
                    .put("maxLength", 255)
                    .put("description", "Optional exact target package; omit to auto-detect the foreground app on the active display"),
            )
            .put(
                "display_id",
                JSONObject()
                    .put("type", "integer")
                    .put("minimum", 0)
                    .put("maximum", Int.MAX_VALUE)
                    .put("description", "Optional Android display ID; omit to follow the active canvas (main or background virtual display)"),
            )
            .put(
                "target_ref",
                JSONObject()
                    .put("type", "string")
                    .put("maxLength", 32)
                    .put(
                        "description",
                        if (advanced) {
                            "Optional hex object ref (e.g. 0x12c04800) selecting a list/adapter for extract_list or an object for inspect_object"
                        } else {
                            "Optional hex object ref (e.g. 0x12c04800) selecting a list/adapter for extract_list"
                        },
                    ),
            )
            .put(
                "query",
                JSONObject()
                    .put("type", "string")
                    .put("maxLength", 128)
                    .put("description", "Optional text/class filter for action=view_tree"),
            )
            .put(
                "include_gone",
                JSONObject()
                    .put("type", "boolean")
                    .put("default", false)
                    .put("description", "Include GONE invisible nodes for action=view_tree (default false)"),
            )
            .put(
                "offset",
                JSONObject()
                    .put("type", "integer")
                    .put("minimum", 0)
                    .put("maximum", 10_000)
                    .put("default", 0)
                    .put(
                        "description",
                        if (advanced) {
                            "Collection pagination start index for extract_list / inspect_object (default 0)"
                        } else {
                            "Collection pagination start index for action=extract_list (default 0)"
                        },
                    ),
            )
            .put(
                "limit",
                JSONObject()
                    .put("type", "integer")
                    .put("minimum", 1)
                    .put("maximum", 50)
                    .put("default", 20)
                    .put(
                        "description",
                        if (advanced) {
                            "Max items for extract_list / inspect_object / find_instances (default 20, max 50)"
                        } else {
                            "Max items for action=extract_list (default 20, max 50)"
                        },
                    ),
            )
            .put(
                "max_depth",
                JSONObject()
                    .put("type", "integer")
                    .put("minimum", 1)
                    .put("maximum", 4)
                    .put("default", 2)
                    .put(
                        "description",
                        if (advanced) {
                            "Nested object expansion depth for extract_list / inspect_object (default 2, max 4)"
                        } else {
                            "Nested object expansion depth for action=extract_list (default 2, max 4)"
                        },
                    ),
            )
            .put(
                "max_nodes",
                JSONObject()
                    .put("type", "integer")
                    .put("minimum", 1)
                    .put("maximum", 300)
                    .put("default", 120)
                    .put("description", "Max nodes for action=view_tree (default 120, max 300)"),
            )

        if (advanced) {
            properties.put(
                "class_query",
                JSONObject()
                    .put("type", "string")
                    .put("maxLength", 192)
                    .put("description", "Required for action=find_instances: class-name fragment to search (case-insensitive)"),
            )
        }

        tools.put(
            AgentToolSchema.function(
                name = TOOL_NAME,
                description = description,
                parameters = JSONObject()
                    .put("type", "object")
                    .put("properties", properties)
                    .put("required", JSONArray().put("action"))
                    .put("additionalProperties", false),
            ),
        )
    }
}
