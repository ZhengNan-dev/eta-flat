package io.github.mangi.eta.agent.model.catalog

import org.json.JSONArray
import org.json.JSONObject

/** 内置网盘/短视频解析：夸克、123 云盘、百度网盘、抖音。 */
internal object AgentCloudToolCatalog {
    const val TOOL_NAME = "cloud_resolve"

    fun appendTo(tools: JSONArray) {
        tools.put(
            AgentToolSchema.function(
                name = TOOL_NAME,
                description = "内置解析夸克网盘、123 云盘、百度网盘分享链接与抖音短视频链接（关键词：解析）。" +
                    "用户说解析/下载网盘文件、发夸克、123 或百度分享链接（含提取码文案）、或发抖音链接要无水印视频时，默认直接调用本工具，不要用浏览器打开分享页。" +
                    "action=resolve 列出带编号（index）的文件，回复时按编号列给用户选；用户报几号就 action=download + file_index=几下载到 Download/EtaX（也可传 file_id，不传下第一个）。百度下载需先在设置-云盘解析登录百度网盘（列表解析可免登录）。抖音 resolve 与下载视频的结果都含 video_card，回复须原样输出该代码块供卡片播放，不要只报标题或直链。",
                parameters = JSONObject()
                    .put("type", "object")
                    .put(
                        "properties", JSONObject()
                            .put(
                                "action", JSONObject().put("type", "string")
                                    .put("enum", JSONArray().put("resolve").put("download"))
                                    .put("description", "resolve=解析列文件，download=下载文件。默认 resolve。"),
                            )
                            .put(
                                "url", JSONObject().put("type", "string").put("maxLength", 8192)
                                    .put("description", "分享链接或整段分享文案（含提取码也可）。"),
                            )
                            .put(
                                "password", JSONObject().put("type", "string").put("maxLength", 64)
                                    .put("description", "提取码，文案里已有可不传。"),
                            )
                            .put(
                                "file_id", JSONObject().put("type", "string").put("maxLength", 256)
                                    .put("description", "resolve 返回的 file_id，download 时指定要下的文件。"),
                            )
                            .put(
                                "file_index", JSONObject().put("type", "integer")
                                    .put("description", "resolve 列表里的编号（1 起），用户说几号就传几，download 时按编号下载。"),
                            )
                            .put(
                                "file_name", JSONObject().put("type", "string").put("maxLength", 512)
                                    .put("description", "按文件名匹配下载，与 file_id 二选一。"),
                            )
                            .put(
                                "dir_id", JSONObject().put("type", "string").put("maxLength", 256)
                                    .put("description", "进入子目录时传目录的 file_id。"),
                            ),
                    )
                    .put("required", JSONArray().put("url"))
                    .put("additionalProperties", false),
            ),
        )
    }
}
