package io.github.mangi.eta.agent.model.catalog

import org.json.JSONArray
import org.json.JSONObject

/**
 * 应用运行时透视：通过随包提供的只读 ART/View 检查器（零注入、不修改目标进程）
 * 读取目标应用的活对象与原生 View 树，用于列表数据提取和反无障碍页面观察。
 */
internal object AgentRuntimeInspectToolCatalog {
    const val TOOL_NAME = "runtime_inspect"

    fun appendTo(tools: JSONArray) {
        tools.put(
            AgentToolSchema.function(
                name = TOOL_NAME,
                description = "应用运行时透视（需 Root）：零注入、只读目标应用 ART 堆与原生 View 树，不经过无障碍节点，适合反无障碍页面观察、不翻页提取当前已加载列表数据与查谁持有某字符串。" +
                    "典型流程：先 roots 看当前 Activity/窗口，再 tree 遍历 View 树定位 RecyclerView/列表；" +
                    "要批量取列表数据可对 Adapter/数据模型用 instances 扫存活实例，再用 dumpobj 或 query 的 where/select 投影字段；" +
                    "不知道类名时用 strsearch 搜页面上的图片 URL 或文案，再用 whorefs 反查持有它的对象并 dumpobj 看字段。" +
                    "addr 为十六进制地址；每次调用是独立请求，遇到 STALE_REF 需重新扫描。只读，不调用目标方法、不写入目标进程。",
                parameters = JSONObject()
                    .put("type", "object")
                    .put(
                        "properties",
                        JSONObject()
                            .put(
                                "action",
                                text(
                                    "status 检查组件与校准缓存；calibrate 强制重新校准 ART 布局；selfcheck 校验目标进程布局；" +
                                        "roots 列出存活 Activity 与 ViewRoot；tree 读取 View 树；instances 扫描某类全部存活实例；" +
                                        "strsearch 在堆中搜索包含子串的 java.lang.String；dumpobj 按地址 dump 字段；" +
                                        "whorefs 查谁引用了该对象；query 执行完整 QuerySpec（scan/where/select 等）。",
                                ).put(
                                    "enum",
                                    JSONArray(listOf(
                                        "status", "calibrate", "selfcheck", "roots", "tree",
                                        "instances", "strsearch", "dumpobj", "whorefs", "query",
                                    )),
                                ),
                            )
                            .put("package_name", text("目标应用包名；除 status/calibrate 外必填其一（与 pid 二选一）。", 255))
                            .put("pid", integer("目标进程 PID；与 package_name 二选一，优先用 package_name。", 1, Int.MAX_VALUE))
                            .put("type", text("action=instances 时的类名过滤：点号类名、JNI 描述符，或 * 通配（如 *Session）。", 300))
                            .put("include_subclasses", bool("action=instances 时是否包含子类，默认 false。"))
                            .put("needle", text("action=strsearch 时要搜索的字符串子串。", 500))
                            .put("preview", bool("action=strsearch 时是否为持有者附加字段预览，默认 false。"))
                            .put("addr", text("action=dumpobj/whorefs 时的十六进制对象地址，如 0x76558f08。", 32))
                            .put("expected_class", text("action=dumpobj 时校验地址对象类名，防止 STALE_REF。", 300))
                            .put("depth", integer("action=dumpobj 时的字段展开深度，默认 1。", 0, 4))
                            .put("schema_only", bool("action=dumpobj 时只返回对象字段结构，默认 false。"))
                            .put("expand_collections", bool("action=dumpobj 时展开集合字段，默认 false。"))
                            .put("max_array_items", integer("action=dumpobj 时数组最多返回元素数，默认 64。", 1, 512))
                            .put("focused", bool("action=tree 时只返回当前获得焦点的窗口，默认 false。"))
                            .put("root_addr", text("action=tree 时指定 ViewRoot 地址。", 32))
                            .put("max_depth", integer("action=tree 时 View 树最大深度，默认 64。", 1, 256))
                            .put("auto_recalibrate", bool("action=selfcheck 时校验失败是否自动重校准，默认 true。"))
                            .put("freeze", bool("是否在读取期间短暂冻结目标线程（SIGSTOP），默认 false；一般不需要。"))
                            .put("madvise", bool("读取后是否尽量回收页缓存，默认 true。"))
                            .put("timeout_ms", integer("本次调用超时毫秒，默认 28000，范围 1000 到 30000。", 1000, 30000))
                            .put(
                                "spec",
                                JSONObject()
                                    .put("type", "object")
                                    .put(
                                        "description",
                                        "action=query 时的 QuerySpec：{root:{kind:'activity'|'scan'|'view'|'addr', ...}, steps:[{op:'field'|'where'|'select'|'dump'|...}], collection:boolean}。例如扫描数据模型并投影：root={kind:'scan',type:'*OrderModel',includeSubclasses:true}，steps=[{op:'where',filter:{status:'draft'}},{op:'select',shape:{id:'orderId',total:'priceInfo.total'}}]，collection=true。",
                                    ),
                            )
                            .put("limit", integer("action=instances/strsearch/whorefs 等返回数量上限。", 1, 512)),
                    )
                    .put("required", JSONArray().put("action"))
                    .put("additionalProperties", false),
            ),
        )
    }

    private fun text(description: String, maxLength: Int? = null): JSONObject =
        JSONObject().put("type", "string").put("description", description).also { schema ->
            maxLength?.let { schema.put("maxLength", it) }
        }

    private fun integer(description: String, minimum: Int, maximum: Int): JSONObject =
        JSONObject().put("type", "integer").put("description", description)
            .put("minimum", minimum).put("maximum", maximum)

    private fun bool(description: String): JSONObject =
        JSONObject().put("type", "boolean").put("description", description)
}
