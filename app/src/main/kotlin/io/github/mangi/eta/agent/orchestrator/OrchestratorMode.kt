package io.github.mangi.eta.agent.orchestrator

/**
 * 双阶段编排三档：关 / 自动 / 开。
 * 自动档在本地用规则判断本轮是否值得走规划层，不额外调用模型、不增加 token：
 * 画卡片、查东西、问答、改一处这类一两步的事直接执行；
 * 多文件、并行派活、步骤明显多的才进双阶段编排。
 */
enum class OrchestratorMode(val wireValue: String) {
    OFF("off"),
    AUTO("auto"),
    ON("on"),
    ;

    /** 本轮是否真正启用编排。AUTO 按本地规则看用户这句话。 */
    fun resolvesEnabled(prompt: String): Boolean = when (this) {
        OFF -> false
        ON -> true
        AUTO -> OrchestratorAutoPolicy.shouldOrchestrate(prompt)
    }

    companion object {
        fun fromWireValue(value: String?): OrchestratorMode =
            entries.firstOrNull { it.wireValue == value?.trim()?.lowercase() } ?: OFF

        /** 兼容旧版布尔存储：true 是旧的「开」，false 是「关」。 */
        fun fromStored(value: Any?): OrchestratorMode = when (value) {
            is Boolean -> if (value) ON else OFF
            is String -> fromWireValue(value)
            else -> OFF
        }
    }
}

object OrchestratorAutoPolicy {
    private val complexKeywords = listOf(
        "重构", "全面审计", "审计一遍", "所有文件", "多个文件", "并行", "子代理",
        "迁移", "批量", "整个项目", "全部改", "逐个", "移植", "同步上游",
        "refactor", "migrate", "parallel", "subagent", "audit",
    )
    private val stepMarkers = listOf("然后", "接着", "同时", "并且", "以及", "之后再", "最后再")
    private val fileNameRegex = Regex("""[\w./-]+\.(kt|java|py|js|ts|tsx|xml|json|md|gradle|kts)\b""")
    private val numberedLineRegex = Regex("""(?m)^\s*(\d+[.、)]|[-*•])\s+\S""")

    fun shouldOrchestrate(prompt: String): Boolean {
        val text = prompt.trim()
        if (text.isEmpty()) return false
        var score = 0
        if (text.length > 180) score += 2 else if (text.length > 80) score += 1
        score += complexKeywords.count { text.contains(it, ignoreCase = true) }
        if (stepMarkers.count { text.contains(it) } >= 2) score += 1
        if (numberedLineRegex.findAll(text).count() >= 2) score += 2
        if (fileNameRegex.findAll(text).count() >= 2) score += 2
        if (text.contains("先") && text.contains("再")) score += 1
        return score >= 2
    }
}
