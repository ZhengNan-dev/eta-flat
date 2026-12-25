package io.github.mangi.eta.agent.orchestrator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrchestratorModeTest {
    @Test
    fun autoDirectForSimpleTasks() {
        assertFalse(OrchestratorMode.AUTO.resolvesEnabled("生成 y=x³ 函数图像，xy 轴单位可以调整"))
        assertFalse(OrchestratorMode.AUTO.resolvesEnabled("看看原版最近有没有更新"))
        assertFalse(OrchestratorMode.AUTO.resolvesEnabled("统计打不开了"))
    }

    @Test
    fun autoOrchestratesComplexTasks() {
        assertTrue(OrchestratorMode.AUTO.resolvesEnabled("把所有文件全面审计一遍，然后逐个修复并推送"))
        assertTrue(
            OrchestratorMode.AUTO.resolvesEnabled(
                "1. 修改 AgentChatBody.kt 的传参\n2. 修改 AgentChatInputBar.kt 的开关\n3. 跑构建验证",
            ),
        )
    }

    @Test
    fun offAndOnIgnorePrompt() {
        assertFalse(OrchestratorMode.OFF.resolvesEnabled("全面审计所有文件并重构整个项目"))
        assertTrue(OrchestratorMode.ON.resolvesEnabled("你好"))
    }

    @Test
    fun storedValuesCompatibleWithLegacyBoolean() {
        assertEquals(OrchestratorMode.ON, OrchestratorMode.fromStored(true))
        assertEquals(OrchestratorMode.OFF, OrchestratorMode.fromStored(false))
        assertEquals(OrchestratorMode.AUTO, OrchestratorMode.fromStored("auto"))
        assertEquals(OrchestratorMode.OFF, OrchestratorMode.fromStored(null))
    }
}
