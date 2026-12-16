package io.github.mangi.eta.agent.device

import android.content.Context
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * 执行随包 `libartseek.so`（artseek，MIT）的只读运行时透视请求。
 *
 * 二进制以原生库形式随 arm64-v8a APK 分发，每次调用由 Root 复制到
 * `/data/local/tmp/eta/runtime-inspect` 后以单请求 NDJSON（stdin/stdout）执行；
 * 用户参数只进入 JSON stdin，不拼接到 Shell 命令。目标进程只会被读取（可选 freeze），
 * 不会注入代码或修改字段。
 */
internal class RuntimeInspectController(
    private val context: Context,
    private val root: BoundedRootCommandExecutor,
) {
    fun execute(args: JSONObject): String {
        val action = args.optString("action").trim().lowercase(Locale.ROOT)
        if (action.isEmpty()) return failure("INVALID_ARGUMENT", "缺少必填参数 action")
        val op = when (action) {
            "status" -> "ping"
            "ping" -> "ping"
            else -> action
        }
        if (op !in SUPPORTED_OPS) {
            return failure("INVALID_ARGUMENT", "不支持的 action：$action")
        }
        val binary = nativeBinary() ?: return failure(
            "RUNTIME_INSPECT_UNAVAILABLE",
            "当前安装包不包含 arm64-v8a 运行时透视组件；请确认安装的是完整 Release/Coexist APK",
        )
        val request = JSONObject().put("id", "eta_runtime_inspect").put("op", op)
        if (op !in NO_TARGET_OPS) {
            val target = buildTarget(args)
                ?: return failure("INVALID_ARGUMENT", "需要 package_name 或 pid 指定目标应用")
            request.put("pkg", target.first)
            if (target.second != null) request.put("pid", target.second)
            if (args.has("freeze")) request.put("freeze", args.optBoolean("freeze", false))
            if (args.has("madvise")) request.put("madvise", args.optBoolean("madvise", true))
        }
        val params = buildParams(op, args)
        if (params == null) return failure("INVALID_ARGUMENT", invalidParamsMessage(op))
        request.put("params", params)

        val timeoutMs = args.optInt("timeout_ms", DEFAULT_TIMEOUT_MS)
            .coerceIn(MIN_TIMEOUT_MS, MAX_TIMEOUT_MS).toLong()
        val command = buildCommand(binary)
        val result = root.execute(
            command = command,
            timeoutMillis = timeoutMs,
            maxOutputBytes = MAX_OUTPUT_BYTES,
            input = (request.toString() + "\n").toByteArray(Charsets.UTF_8),
        )
        if (!result.ok) {
            val code = when {
                result.errorCode.isNotBlank() -> result.errorCode
                result.timedOut -> "TIMEOUT"
                else -> "RUNTIME_INSPECT_FAILED"
            }
            val message = when (code) {
                "ROOT_REQUIRED", "ROOT_UNAVAILABLE" -> "此操作需要可用的 Root 授权"
                "TIMEOUT" -> "运行时透视请求超时（${timeoutMs}ms）；可缩小 limit/深度，或先确认目标进程存活"
                else -> "运行时透视组件执行失败（exit=${result.exitCode}）" +
                    stderrSnippet(result.stderr)
            }
            return failure(code, message)
        }
        if (result.truncated) {
            return failure(
                "RESULT_TOO_LARGE",
                "运行时透视结果超过输出上限；请缩小 limit/深度，或改用 query 的 select 只投影需要的字段",
            )
        }
        val payload = result.stdout.lineSequence()
            .map { it.trim() }
            .lastOrNull { it.startsWith("{") && it.endsWith("}") }
            ?: return failure(
                "RUNTIME_INSPECT_FAILED",
                "运行时透视未返回 JSON" + stderrSnippet(result.stderr),
            )
        val response = runCatching { JSONObject(payload) }.getOrNull()
            ?: return failure("RUNTIME_INSPECT_FAILED", "运行时透视返回了无法解析的 JSON")
        if (!response.optBoolean("ok", false)) {
            val error = response.optJSONObject("error")
            return failure(
                error?.optString("code").orEmpty().ifBlank { "RUNTIME_INSPECT_FAILED" },
                error?.optString("message").orEmpty().ifBlank { "运行时透视请求失败" },
            )
        }
        val output = JSONObject().put("ok", true).put("action", action)
        response.optJSONObject("meta")?.let { output.put("meta", it) }
        output.put("data", response.opt("data") ?: JSONObject.NULL)
        return output.toString()
    }

    private fun buildTarget(args: JSONObject): Pair<String, Int?>? {
        val pkg = args.optString("package_name").trim()
        val hasPid = args.has("pid")
        val pid = if (hasPid) args.optInt("pid", -1) else null
        if (pkg.isNotEmpty()) {
            if (!DeviceToolContract.validPackageName(pkg)) return null
            if (hasPid && (pid == null || pid <= 0)) return null
            return pkg to pid
        }
        if (pid != null && pid > 0) return "" to pid
        return null
    }

    private fun buildParams(op: String, args: JSONObject): JSONObject? {
        return when (op) {
        "ping", "calibrate", "roots" -> JSONObject()
        "selfcheck" -> JSONObject().put(
            "autoRecalibrate",
            args.optBoolean("auto_recalibrate", true),
        )
        "tree" -> JSONObject().apply {
            if (args.has("focused")) put("onlyFocused", args.optBoolean("focused", false))
            args.optString("root_addr").takeIf { it.isNotBlank() }?.let { put("rootAddr", it) }
            if (args.has("max_depth")) put("maxDepth", args.optInt("max_depth", 64).coerceIn(1, 256))
        }
        "instances" -> {
            val type = args.optString("type").trim()
            if (type.isEmpty() || type.length > 300) return null
            JSONObject().put("type", type)
                .put("limit", args.optInt("limit", 256).coerceIn(1, 512))
                .put("includeSubclasses", args.optBoolean("include_subclasses", false))
        }
        "strsearch" -> {
            val needle = args.optString("needle")
            if (needle.isEmpty() || needle.length > 500) return null
            JSONObject().put("needle", needle)
                .put("limit", args.optInt("limit", 50).coerceIn(1, 200))
                .put("includeOwnerPreview", args.optBoolean("preview", false))
        }
        "dumpobj" -> {
            val addr = hexAddr(args.optString("addr")) ?: return null
            JSONObject().put("addr", addr)
                .put("depth", args.optInt("depth", 1).coerceIn(0, 4))
                .put("schemaOnly", args.optBoolean("schema_only", false))
                .put("expandCollections", args.optBoolean("expand_collections", false))
                .put("maxArrayItems", args.optInt("max_array_items", 64).coerceIn(1, 512))
                .also { p ->
                    args.optString("expected_class").trim().takeIf { it.isNotEmpty() }?.let {
                        p.put("expectedClass", it)
                    }
                }
        }
        "whorefs" -> {
            val addr = hexAddr(args.optString("addr")) ?: return null
            JSONObject().put("addr", addr)
                .put("limit", args.optInt("limit", 128).coerceIn(1, 512))
        }
        "query" -> {
            val raw = args.opt("spec") ?: return null
            val spec = when (raw) {
                is JSONObject -> runCatching { JSONObject(raw.toString()) }.getOrNull() ?: return null
                is String -> runCatching { JSONObject(raw) }.getOrNull() ?: return null
                else -> return null
            }
            if (spec.optJSONObject("root") == null) return null
            if (!spec.has("steps")) spec.put("steps", JSONArray())
            if (!spec.has("collection")) spec.put("collection", false)
            spec
        }
        else -> null
        }
    }

    private fun invalidParamsMessage(op: String): String = when (op) {
        "instances" -> "action=instances 需要非空的 type（类名或 * 通配）"
        "strsearch" -> "action=strsearch 需要非空的 needle"
        "dumpobj", "whorefs" -> "action=$op 需要十六进制 addr"
        "query" -> "action=query 需要包含 root 的 spec 对象"
        else -> "目标应用需要合法的 package_name 或 pid"
    }

    private fun nativeBinary(): java.io.File? {
        val dir = context.applicationInfo.nativeLibraryDir ?: return null
        val file = java.io.File(dir, BINARY_NAME)
        return file.takeIf { it.isFile && it.canExecute() }
    }

    private fun buildCommand(binary: java.io.File): String {
        val src = DeviceToolContract.quote(binary.absolutePath)
        val staging = STAGING_BINARY
        return "mkdir -p $STAGING_DIR && cp $src $staging && chmod 700 $staging && " +
            "exec $staging --cache-dir $CACHE_DIR"
    }

    private fun hexAddr(raw: String): String? {
        val value = raw.trim()
        if (value.length !in 3..32 || !value.startsWith("0x", ignoreCase = true)) return null
        return if (value.substring(2).all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) value else null
    }

    private fun stderrSnippet(stderr: String): String {
        val text = stderr.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("ETA_ROOT_") }
            .toList()
            .joinToString(" ")
            .takeLast(400)
        return if (text.isBlank()) "" else "：$text"
    }

    private fun failure(code: String, message: String): String =
        DeviceToolContract.failure(code, message).toString()

    private companion object {
        const val BINARY_NAME = "libartseek.so"
        const val STAGING_DIR = "/data/local/tmp/eta/runtime-inspect"
        const val STAGING_BINARY = "$STAGING_DIR/artseek"
        const val CACHE_DIR = "$STAGING_DIR/cache"
        const val DEFAULT_TIMEOUT_MS = 28_000
        const val MIN_TIMEOUT_MS = 1_000
        const val MAX_TIMEOUT_MS = 30_000
        const val MAX_OUTPUT_BYTES = 512 * 1024
        val SUPPORTED_OPS = setOf(
            "ping", "calibrate", "selfcheck", "roots", "tree",
            "instances", "strsearch", "dumpobj", "whorefs", "query",
        )
        val NO_TARGET_OPS = setOf("ping", "calibrate")
    }
}
