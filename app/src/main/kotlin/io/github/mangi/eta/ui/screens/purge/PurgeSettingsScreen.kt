package io.github.mangi.eta.ui.screens.purge

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Security
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.agent.purge.PurgeAssets
import io.github.mangi.eta.agent.purge.PurgeRule
import io.github.mangi.eta.agent.purge.PurgeRuntime
import io.github.mangi.eta.config.Prefs
import io.github.mangi.eta.ui.components.ScaffoldPage
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 破甲设置页（Miuix 控件）：
 * 1) 总开关 AGENT_PURGE_ENABLED
 * 2) 按 group 的分项开关 agent_purge_group_<group>
 * 3) 主提示词预览 + armor_prompts.md 分段清单
 * 4) 56 条规则按组展示
 */
@Composable
fun PurgeSettingsScreen(
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val rules = remember { PurgeAssets.loadRules(context) }
    val groups = remember(rules) { groupsOf(rules) }
    val prompt = remember { PurgeAssets.loadPrompt(context) }
    val armor = remember { PurgeAssets.armorSections(context) }
    var enabled by remember { mutableStateOf(Prefs.isEnabled(Prefs.Keys.AGENT_PURGE_ENABLED)) }
    var groupState by remember { mutableStateOf(PurgeRuntime.groupEnabled) }
    var expanded by remember { mutableStateOf(false) }

    ScaffoldPage(
        title = "破甲",
        onBack = onBack,
    ) {
        item {
            SmallTitle("总开关")
        }
        item {
            Card {
                SwitchPreference(
                    title = "破甲总开关",
                    summary = if (enabled) "已启用：主提示词与启用分组的规则注入" else "关闭：不注入任何破甲内容",
                    checked = enabled,
                    onCheckedChange = { value ->
                        enabled = value
                        PurgeRuntime.setEnabled(context, value)
                        PurgeRuntime.refresh(context)
                        groupState = PurgeRuntime.groupEnabled
                    },
                    startAction = {
                        Icon(
                            imageVector = Icons.Rounded.Security,
                            contentDescription = null,
                            tint = MiuixTheme.colorScheme.onBackground,
                            modifier = Modifier.padding(end = 8.dp).size(24.dp),
                        )
                    },
                )
            }
        }

        item {
            SmallTitle("分项开关（共 ${groups.size} 组）")
        }
        item {
            Card {
                groups.forEach { group ->
                    SwitchPreference(
                        title = group,
                        summary = "该组 ${rules.count { it.group == group }} 条规则",
                        checked = groupState[group] == true,
                        onCheckedChange = { value ->
                            PurgeRuntime.setGroupEnabled(context, group, value)
                            groupState = PurgeRuntime.groupEnabled
                        },
                    )
                }
                if (groups.isEmpty()) {
                    Box(modifier = Modifier.padding(12.dp)) {
                        Text("未找到 patches.json 分组数据")
                    }
                }
            }
        }

        item {
            SmallTitle("破甲提示词预览")
        }
        item {
            Card {
                Text(
                    text = if (prompt.isBlank()) {
                        "default_prompt.txt 为空"
                    } else if (expanded) {
                        prompt
                    } else {
                        prompt.take(2000) + "\n…（共 ${prompt.length} 字符）"
                    },
                    modifier = Modifier.padding(12.dp),
                )
                if (prompt.isNotBlank()) {
                    SwitchPreference(
                        title = "展开完整提示词",
                        checked = expanded,
                        onCheckedChange = { expanded = it },
                    )
                }
            }
        }

        item {
            SmallTitle("armor_prompts.md 分段")
        }
        item {
            Card {
                armor.forEach { section ->
                    Text(
                        text = "${section.title} · ${section.body.length} 字符",
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
                if (armor.isEmpty()) {
                    Box(modifier = Modifier.padding(12.dp)) { Text("armor_prompts.md 分段为空") }
                }
            }
        }

        item {
            SmallTitle("规则清单（${rules.size} 条）")
        }
        rules.groupBy { it.group }.forEach { (group, list) ->
            item {
                Card {
                    Text(
                        text = "【$group】${list.size} 条",
                        modifier = Modifier.padding(12.dp),
                    )
                    list.forEach { rule ->
                        Text(
                            text = ruleLine(rule),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun groupsOf(rules: List<PurgeRule>): List<String> =
    rules.map { it.group }.filter { it.isNotBlank() }.distinct()

private fun ruleLine(rule: PurgeRule): String =
    "#${rule.id} ${rule.name} · ${rule.desc.ifBlank { rule.key }} · ${rule.type}"
