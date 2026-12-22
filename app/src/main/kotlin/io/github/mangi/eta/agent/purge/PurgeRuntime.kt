package io.github.mangi.eta.agent.purge

import android.content.Context
import io.github.mangi.eta.config.Prefs

/**
 * 破甲运行态。
 *
 * - 总开关：Prefs.Keys.AGENT_PURGE_ENABLED（默认 false）
 * - 分项开关：Prefs.Keys.AGENT_PURGE_GROUP_PREFIX + 分组名（默认 false，存于 App 本地 prefs）
 *
 * 生效粒度：
 * 1) 总开关为 false 时，不注入任何破甲内容。
 * 2) 总开关为 true 时：
 *    - 注入段（patches.json 中 type=="inject" 的项）只在它的分组开关打开时生效；
 *    - 主提示词 default_prompt.txt 始终注入；
 *    - clean 类规则（55 条）按启用的分组做 regex 替换，未启用分组的规则不参与。
 */
object PurgeRuntime {

    @Volatile
    var enabled: Boolean = false
        private set

    @Volatile
    var prompt: String? = null
        private set

    @Volatile
    var injectText: String? = null
        private set

    @Volatile
    var rules: List<PurgeRule> = emptyList()
        private set

    @Volatile
    var groupEnabled: Map<String, Boolean> = emptyMap()
        private set

    @Volatile
    var armorSections: List<PurgeAssets.ArmorSection> = emptyList()
        private set

    fun groupKey(group: String): String = Prefs.Keys.AGENT_PURGE_GROUP_PREFIX + group

    /** 读取当前开关与素材；在 EtaApp.onCreate 调用。 */
    fun attach(ctx: Context) {
        val app = ctx.applicationContext
        val isEnabled = Prefs.isEnabled(Prefs.Keys.AGENT_PURGE_ENABLED)
        val loadedRules = PurgeAssets.loadRules(app)
        val groups = PurgeAssets.groups(loadedRules)
        val prefs = Prefs.localAgentPreferences()
        val enabledMap = groups.associateWith { g ->
            prefs?.getBoolean(groupKey(g), false) ?: false
        }
        val injectRules = loadedRules.filter { it.type == "inject" }
        val inject = injectRules
            .filter { rule -> enabledMap[rule.group] == true }
            .mapNotNull { it.replacement?.takeIf(String::isNotBlank) }
            .joinToString("\n\n")
            .takeIf { it.isNotBlank() }

        enabled = isEnabled
        prompt = PurgeAssets.loadPrompt(app).takeIf { it.isNotBlank() }
        rules = loadedRules
        groupEnabled = enabledMap
        injectText = inject
        armorSections = PurgeAssets.armorSections(app)
    }

    /** 分项开关变更后刷新运行态（由 UI 开关回调调用）。 */
    fun refresh(ctx: Context) {
        attach(ctx)
    }

    /**
     * 对主提示词 / core prompt 应用已启用分组的 clean 规则。
     * 返回替换后的文本；未启用任何 clean 规则时原样返回。
     */
    fun applyCleanRules(source: String): String {
        if (!enabled || source.isBlank()) return source
        val active = rules.filter {
            it.type != "inject" &&
                groupEnabled[it.group] == true &&
                !it.pattern.isNullOrBlank() &&
                it.replacement != null
        }
        if (active.isEmpty()) return source
        var out = source
        for (rule in active) {
            val regex = runCatching { Regex(rule.pattern!!) }.getOrNull() ?: continue
            out = runCatching { regex.replace(out, rule.replacement!!) }.getOrDefault(out)
        }
        return out
    }

    fun isGroupEnabled(group: String): Boolean = groupEnabled[group] == true

    fun setGroupEnabled(ctx: Context, group: String, value: Boolean) {
        Prefs.localAgentPreferences()?.edit()?.putBoolean(groupKey(group), value)?.apply()
        val map = groupEnabled.toMutableMap()
        map[group] = value
        groupEnabled = map
        val inject = rules
            .filter { it.type == "inject" && map[it.group] == true }
            .mapNotNull { it.replacement?.takeIf(String::isNotBlank) }
            .joinToString("\n\n")
            .takeIf { it.isNotBlank() }
        injectText = inject
    }

    fun setEnabled(ctx: Context, value: Boolean) {
        Prefs.localAgentPreferences()?.edit()?.putBoolean(Prefs.Keys.AGENT_PURGE_ENABLED, value)?.apply()
        enabled = value
    }
}
