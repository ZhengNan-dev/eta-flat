package io.github.mangi.eta.agent.widget

import io.github.mangi.eta.agent.model.AgentToolProfile
import io.github.mangi.eta.agent.runtime.AgentRuntimeRunExecutor
import io.github.mangi.eta.agent.tool.AgentToolRequirements
import io.github.mangi.eta.agent.tool.RootRequirement
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentWidgetToolCatalogTest {
    @Test
    fun schemaOnlyExposesBriefAndOptionalTitle() {
        val array = JSONArray()
        AgentWidgetToolCatalog.appendTo(array)
        assertEquals(1, array.length())
        val function = array.getJSONObject(0).getJSONObject("function")
        assertEquals(AgentWidgetToolCatalog.TOOL_NAME, function.getString("name"))
        val parameters = function.getJSONObject("parameters")
        val properties = parameters.getJSONObject("properties")
        assertEquals(setOf("brief", "title"), properties.keys().asSequence().toSet())
        assertEquals("string", properties.getJSONObject("brief").getString("type"))
        assertEquals("string", properties.getJSONObject("title").getString("type"))
        assertEquals(listOf("brief"), (0 until parameters.getJSONArray("required").length()).map {
            parameters.getJSONArray("required").getString(it)
        })
        assertTrue(properties.getJSONObject("brief").getString("description").contains("看不到聊天历史"))
        assertTrue(function.getString("description").contains("不要再输出"))
    }

    @Test
    fun requirementsAndRuntimeCatalogRegisterWidgetToolAsRootless() {
        assertEquals(RootRequirement.NONE, AgentToolRequirements.find(AgentWidgetToolCatalog.TOOL_NAME)?.rootRequirement)
        val withoutWidget = AgentRuntimeRunExecutor.buildRunTools(
            mcpTools = JSONArray(),
            subagentAllowed = false,
            includeHistoryTool = false,
            includeCharacterMemoryTools = false,
        )
        assertFalse(withoutWidget.names().contains(AgentWidgetToolCatalog.TOOL_NAME))
        val withWidget = AgentRuntimeRunExecutor.buildRunTools(
            mcpTools = JSONArray(),
            subagentAllowed = false,
            includeHistoryTool = false,
            includeCharacterMemoryTools = false,
            includeWidgetTool = true,
        )
        assertTrue(withWidget.names().contains(AgentWidgetToolCatalog.TOOL_NAME))
        assertFalse(AgentToolProfile.PURE_CHAT.isToolAllowed(AgentWidgetToolCatalog.TOOL_NAME))
        assertTrue(AgentToolProfile.ALL.isToolAllowed(AgentWidgetToolCatalog.TOOL_NAME))
    }

    private fun JSONArray.names(): List<String> =
        (0 until length()).map { getJSONObject(it).getJSONObject("function").getString("name") }
}
