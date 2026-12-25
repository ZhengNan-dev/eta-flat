package io.github.mangi.eta.agent.device

import android.content.ComponentName
import android.content.Context
import io.github.mangi.eta.agent.accessibility.AgentAccessibilityService
import io.github.mangi.eta.core.AndroidAgentLogger

/**
 * Root 一键授权：逐项尝试 pm grant / appops / settings 授予权限健康页的全部项目。
 * 每条命令独立容错，特殊权限（悬浮窗、通知使用权、无障碍、勿扰、使用情况）用
 * appops/settings/cmd 尝试写入；最终成败由调用方复检权限状态判定，失败项提示手动开启。
 */
internal object RootPermissionGrant {

    data class Outcome(val executed: Boolean, val errorCode: String)

    fun grantAll(context: Context): Outcome {
        val pkg = context.packageName
        require(pkg.matches(Regex("[A-Za-z0-9_.]+"))) { "invalid package name" }
        val accessibility = ComponentName(context, AgentAccessibilityService::class.java).flattenToString()
        val notificationListener =
            ComponentName(context, AgentNotificationHistoryService::class.java).flattenToString()
        val script = buildScript(pkg, accessibility, notificationListener)
        val result = BoundedRootCommandExecutor(AndroidAgentLogger, rootAvailable = { true }).use {
            it.execute(script, timeoutMillis = 60_000L, maxOutputBytes = 4096)
        }
        if (!result.ok) {
            AndroidAgentLogger.warn(
                "Root permission grant failed exit=${result.exitCode} err=${result.errorCode.ifBlank { "none" }}",
            )
        }
        return Outcome(executed = result.ok, errorCode = result.errorCode)
    }

    internal fun buildScript(pkg: String, accessibility: String, notificationListener: String): String {
        val runtimePermissions = listOf(
            "android.permission.READ_CALENDAR",
            "android.permission.WRITE_CALENDAR",
            "android.permission.ACCESS_COARSE_LOCATION",
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.ACCESS_BACKGROUND_LOCATION",
            "android.permission.POST_NOTIFICATIONS",
            "android.permission.RECORD_AUDIO",
            "android.permission.ACCESS_LOCAL_NETWORK",
            "android.permission.QUERY_ALL_PACKAGES",
            "android.permission.PACKAGE_USAGE_STATS",
            "android.permission.MANAGE_EXTERNAL_STORAGE",
        )
        val appOps = listOf(
            "SYSTEM_ALERT_WINDOW", // 悬浮窗
            "GET_USAGE_STATS", // 使用情况访问
            "ACCESS_NOTIFICATION_POLICY", // 勿扰访问
            "MANAGE_EXTERNAL_STORAGE",
            "SCHEDULE_EXACT_ALARM",
            "RUN_IN_BACKGROUND", // 后台运行
            "RUN_ANY_IN_BACKGROUND",
            "START_FOREGROUND",
            "POST_NOTIFICATION",
            "ACCESS_FINE_LOCATION",
            "ACCESS_COARSE_LOCATION",
            "READ_CALENDAR",
            "WRITE_CALENDAR",
            "RECORD_AUDIO",
        )
        return buildString {
            appendLine("pkg=$pkg")
            runtimePermissions.forEach { appendLine("pm grant \$pkg $it 2>/dev/null") }
            appOps.forEach { appendLine("appops set \$pkg $it allow 2>/dev/null") }
            // 后台运行：电池优化白名单
            appendLine("cmd deviceidle whitelist +\$pkg 2>/dev/null")
            appendLine("dumpsys deviceidle whitelist +\$pkg 2>/dev/null")
            // 勿扰访问
            appendLine("cmd notification allow_dnd \$pkg 2>/dev/null")
            // 通知使用权：cmd 优先，settings 列表追加兜底
            appendLine("cmd notification allow_listener $notificationListener 2>/dev/null")
            appendLine(appendSecureList("enabled_notification_listeners", notificationListener))
            // 无障碍：settings 列表追加并开启总开关
            appendLine(appendSecureList("enabled_accessibility_services", accessibility))
            appendLine("settings put secure accessibility_enabled 1 2>/dev/null")
            appendLine("echo ETA_ROOT_GRANT_DONE")
        }
    }

    private fun appendSecureList(key: String, component: String): String =
        "cur=\$(settings get secure $key); " +
            "case \":\$cur:\" in *\":$component:\"*) ;; " +
            "*) if [ -z \"\$cur\" ] || [ \"\$cur\" = \"null\" ]; then " +
            "settings put secure $key $component; " +
            "else settings put secure $key \"\$cur:$component\"; fi ;; esac 2>/dev/null"
}
