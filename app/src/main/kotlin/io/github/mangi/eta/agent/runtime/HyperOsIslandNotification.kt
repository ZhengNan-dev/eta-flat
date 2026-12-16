package io.github.mangi.eta.agent.runtime

import android.content.Context
import android.graphics.drawable.Icon
import android.os.Bundle
import android.provider.Settings
import androidx.core.app.NotificationCompat
import org.json.JSONObject

/**
 * HyperOS 超级岛（焦点通知）扩展参数，参考 aura-notify 的 focusParam 设计：
 * 在原生通知的 extras 上附加岛参数 JSON（param_v2：大/小岛区、通知内容、息屏与状态栏文案）
 * 以及 `miui.focus.pics` 图标。支持岛通知的设备会按岛模板渲染；
 * 其余系统忽略这些 extras，继续按普通通知 / Live Update 展示。
 */
internal object HyperOsIslandNotification {
    /** 小米超级岛通知的 extras 键。 */
    private const val EXTRA_ISLAND_PARAM = "miui.focus.param"
    private const val EXTRA_FOCUS_PICS = "miui.focus.pics"
    private const val PIC_ICON = "miui.focus.pic_icon"
    private const val BUSINESS = "eta_agent_live"

    private const val SETTING_FOCUS_PROTOCOL = "notification_focus_protocol"

    /** 设备是否声明支持超级岛 / 焦点通知协议（notification_focus_protocol >= 1）。 */
    fun supportsIsland(context: Context): Boolean = runCatching {
        Settings.System.getInt(context.contentResolver, SETTING_FOCUS_PROTOCOL, 0) >= 1
    }.getOrDefault(false)

    /**
     * 把超级岛参数附加到执行通知上。
     * @return 是否实际写入（设备不支持岛协议、参数为空或写入失败时返回 false）。
     */
    fun attach(
        context: Context,
        builder: NotificationCompat.Builder,
        iconRes: Int,
        title: String,
        content: String,
        chip: String,
        floatExpanded: Boolean = true,
    ): Boolean {
        if (!supportsIsland(context)) return false
        if (title.isBlank() || content.isBlank()) return false
        return runCatching {
            val extras = Bundle()
            extras.putString(EXTRA_ISLAND_PARAM, focusParamJson(title, content, chip, floatExpanded))
            extras.putBundle(
                EXTRA_FOCUS_PICS,
                Bundle().apply { putParcelable(PIC_ICON, Icon.createWithResource(context, iconRes)) },
            )
            builder.addExtras(extras)
            true
        }.getOrDefault(false)
    }

    /** 与 aura-notify 的 focusParam 相同的 param_v2 结构（大岛文字 + 图标、小岛图标、标题 / 正文）。 */
    internal fun focusParamJson(
        title: String,
        content: String,
        chip: String,
        floatExpanded: Boolean,
    ): String {
        val word = if (chip.length > 6) chip.substring(0, 6) else chip
        val pic = JSONObject().put("type", 1).put("pic", PIC_ICON)
        val param = JSONObject()
            .put("protocol", 1)
            .put("business", BUSINESS)
            .put("updatable", true)
            .put("enableFloat", floatExpanded)
            .put("ticker", "$word · $content")
            .put("aodTitle", word)
            .put(
                "param_island",
                JSONObject()
                    .put("islandProperty", 1)
                    .put(
                        "bigIslandArea",
                        JSONObject().put(
                            "imageTextInfoLeft",
                            JSONObject()
                                .put("type", 1)
                                .put("picInfo", pic)
                                .put("textInfo", JSONObject().put("title", word)),
                        ),
                    )
                    .put("smallIslandArea", JSONObject().put("picInfo", pic)),
            )
            .put(
                "baseInfo",
                JSONObject().put("type", 2).put("title", title).put("content", content),
            )
        return JSONObject().put("param_v2", param).toString()
    }
}
