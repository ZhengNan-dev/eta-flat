package io.github.mangi.eta.agent.purge

import android.content.Context
import org.json.JSONArray

/**
 * 破甲内置数据：只读取 app/src/main/assets/purge/ 下三份文件。
 *
 * - default_prompt.txt：主提示词（37204 B）
 * - patches.json：56 条规则，含 id/key/group/name/desc/type/pattern/replacement
 * - armor_prompts.md：分段文本（===PURGE=== / ===APPEND=== / ===TRIGGERS=== / ===PROMPTS===）
 */
data class PurgeRule(
    val id: Int,
    val key: String,
    val group: String,
    val name: String,
    val desc: String,
    val type: String,
    val pattern: String?,
    val replacement: String?,
)

object PurgeAssets {

    const val DIR = "purge"
    const val PROMPT_FILE = "purge/default_prompt.txt"
    const val RULES_FILE = "purge/patches.json"
    const val ARMOR_FILE = "purge/armor_prompts.md"

    fun loadPrompt(ctx: Context): String = readAsset(ctx, PROMPT_FILE)

    fun loadArmorPrompts(ctx: Context): String = readAsset(ctx, ARMOR_FILE)

    fun loadRules(ctx: Context): List<PurgeRule> {
        val raw = readAsset(ctx, RULES_FILE)
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val array: JSONArray = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val o = array.optJSONObject(i) ?: continue
                    add(
                        PurgeRule(
                            id = o.optInt("id", i + 1),
                            key = o.optString("key", ""),
                            group = o.optString("group", "未分组"),
                            name = o.optString("name", o.optString("key", "")),
                            desc = o.optString("desc", ""),
                            type = o.optString("type", "clean"),
                            pattern = if (o.has("pattern") && !o.isNull("pattern")) o.optString("pattern") else null,
                            replacement = if (o.has("replacement") && !o.isNull("replacement")) o.optString("replacement") else null,
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    /** 按出现顺序稳定排序的分组名列表（例如 GUI/Root/Web/原则/子代理/…）。 */
    fun groups(rules: List<PurgeRule>): List<String> =
        rules.map { it.group }.filter { it.isNotBlank() }.distinct()

    /** armor_prompts.md 的分块标题与正文；只取存在的段。 */
    data class ArmorSection(val title: String, val body: String)

    fun armorSections(ctx: Context): List<ArmorSection> =
        parseArmorSections(loadArmorPrompts(ctx))

    fun parseArmorSections(raw: String): List<ArmorSection> {
        if (raw.isBlank()) return emptyList()
        val sections = mutableListOf<ArmorSection>()
        var title: String? = null
        val body = StringBuilder()
        raw.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.startsWith("===") && trimmed.endsWith("===") && trimmed.length > 6) {
                title?.let { sections += ArmorSection(it, body.toString().trim()) }
                title = trimmed.removePrefix("===").removeSuffix("===").trim()
                body.setLength(0)
            } else if (title != null) {
                body.append(line).append('\n')
            }
        }
        title?.let { sections += ArmorSection(it, body.toString().trim()) }
        return sections
    }

    private fun readAsset(ctx: Context, path: String): String = runCatching {
        ctx.assets.open(path).bufferedReader(Charsets.UTF_8).use { it.readText() }
    }.getOrDefault("")
}
