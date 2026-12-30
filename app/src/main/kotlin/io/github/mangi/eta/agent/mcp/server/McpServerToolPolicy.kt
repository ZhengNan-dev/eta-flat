package io.github.mangi.eta.agent.mcp.server

import io.github.mangi.eta.agent.model.provider.AgentModelClient
import io.github.mangi.eta.agent.tool.AgentToolRequirements
import io.github.mangi.eta.agent.tool.RootRequirement
import org.json.JSONArray
import org.json.JSONObject

/** 本地工具对外（MCP server）暴露分级：按既有工具能力合同的 Root 要求派生，不另维护一份名单。 */
internal enum class McpServerToolTier {
    STANDARD,
    ELEVATED,
    ROOT,
}

/**
 * 决定哪些本地工具可以对外暴露。记忆、心智、技能安装与图片生成/展示涉及
 * 用户私有数据或副作用渠道，明确不对外；其余已登记工具全部归入分级。
 * 新增本地工具时，[AgentToolRequirements] 登记后自动归类，
 * 若不应对外，必须加入 [excludedToolNames] 并同步更新测试的不对外清单。
 */
internal object McpServerToolPolicy {
    private val excludedToolNames: Set<String> = setOf(
        "app_functions",
        "memory_get", "memory_write", "character_memory_get", "character_memory_write",
        "mind_read", "mind_update", "mind_write_brief", "mind_forget",
        "skills_list", "skills_read", "skills_read_resource", "skills_list_curated",
        "skills_inspect_github", "skills_install_from_github", "generate_image", "show_image",
    )

    val classifiedToolNames: Set<String>
        get() = AgentToolRequirements.toolNames - excludedToolNames

    fun tierOf(toolName: String): McpServerToolTier? {
        if (toolName in excludedToolNames) return null
        val requirement = AgentToolRequirements.find(toolName) ?: return null
        return when (requirement.rootRequirement) {
            RootRequirement.NONE -> McpServerToolTier.STANDARD
            RootRequirement.PARTIAL -> McpServerToolTier.ELEVATED
            RootRequirement.REQUIRED -> McpServerToolTier.ROOT
        }
    }
}

/** 把本地工具结果映射为 MCP `tools/call` 结果：文本内容、错误标记与图片内容块。 */
internal object McpServerToolBridge {
    fun toCallToolResult(result: AgentModelClient.ToolResult): JSONObject {
        val content = JSONArray()
        content.put(
            JSONObject()
                .put("type", "text")
                .put("text", result.content),
        )
        result.images.forEach { image ->
            val dataUrl = parseDataUrl(image.reference)
            if (dataUrl != null) {
                content.put(
                    JSONObject()
                        .put("type", "image")
                        .put("mimeType", dataUrl.first.ifBlank { image.mimeType })
                        .put("data", dataUrl.second),
                )
            } else {
                // 本地路径对外部 MCP 客户端不可达，只能以文本形式告知引用位置。
                content.put(
                    JSONObject()
                        .put("type", "text")
                        .put("text", image.reference),
                )
            }
        }
        return JSONObject()
            .put("content", content)
            .put("isError", isErrorContent(result.content))
    }

    private fun isErrorContent(content: String): Boolean {
        val json = runCatching { JSONObject(content) }.getOrNull() ?: return false
        return json.has("ok") && !json.optBoolean("ok", true)
    }

    /** 解析 `data:<mime>;base64,<data>`，返回 mime 与 base64 数据；非 data URL 返回 null。 */
    private fun parseDataUrl(reference: String): Pair<String, String>? {
        if (!reference.startsWith("data:")) return null
        val comma = reference.indexOf(',')
        if (comma < 0) return null
        val header = reference.substring(5, comma)
        if (!header.endsWith(";base64", ignoreCase = true)) return null
        val mime = header.dropLast(";base64".length)
        return mime to reference.substring(comma + 1)
    }
}
