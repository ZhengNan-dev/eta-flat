package io.github.mangi.eta.agent.model.catalog

import org.json.JSONArray
import org.json.JSONObject

internal object AgentTerminalToolCatalog {
    val names = setOf("terminal", "terminal_job", "terminal_daemon")

    fun appendTo(tools: JSONArray) {
        tools.put(
            AgentToolSchema.function(
                name = "terminal",
                description = "Execute a shell command. Pass command directly; default environment, identity, and cwd are in <environment>. " +
                    "For long-running builds, tests, or downloads, set background=true: it returns job_id immediately and notifies this conversation automatically when done, so you can end your turn instead of polling. " +
                    "To keep shell state (cd/env), call action=open, run with session_id, then action=close. " +
                    "Single commands exit when done (do not background with &); use terminal_job to inspect, wait for, or stop background jobs, and terminal_daemon for persistent services. " +
                    "Prefer file tools for reading and editing known files. Set a short Chinese `description` stating intent.",
                parameters = parameters(
                    commandProperties()
                        .put("action", action("exec", "open", "close", "check_root")
                            .put("description", "exec (default); open persistent shell; close session; check_root probes/updates Root grant (no command needed, may prompt user)."))
                        .put("session_id", text("Session ID from action=open; inherits its cwd, environment, and identity."))
                        .put("background", bool("Run in a detached background job and return job_id immediately (auto-notifies on completion; default false)."))
                ),
            ),
        )
        tools.put(
            AgentToolSchema.function(
                name = "terminal_job",
                description = "Manage detached background commands that outlive the current reply. start returns job_id immediately and notifies this conversation automatically on completion so you can end your turn instead of polling. " +
                    "Actions: start, list, read (status & log tail; full log at output_path), wait (blocks up to wait_ms and returns tail output), stop.",
                parameters = parameters(
                    executionProperties()
                        .put("action", action("start", "list", "read", "wait", "stop"))
                        .put("command", text("Full shell command for start."))
                        .put("description", text("Optional short Chinese intent label (5-14 chars) for listing, notification, and chat title; not the raw command line."))
                        .put("timeout_ms", integer("Runtime cap in ms for start (default 600000; 0 for no timeout)."))
                        .put("job_id", text("Job ID from start/list for read, wait, stop."))
                        .put("active_only", bool("For list: return only running jobs (default true)."))
                        .put("max_bytes", integer("For read: log tail bytes (default 32000, max 65536; full log in output_path)."))
                        .put("wait_ms", integer("For wait: max wait ms (default 30000, max 300000; timeout does not stop job).")),
                    "action",
                ),
            ),
        )
        tools.put(
            AgentToolSchema.function(
                name = "terminal_daemon",
                description = "Manage persistent background services across runs (e.g. web servers). Actions: start (returns task_id), list, logs, stop.",
                parameters = parameters(
                    executionProperties()
                        .put("action", action("start", "list", "logs", "stop"))
                        .put("command", text("Shell command for start."))
                        .put("description", text("Optional short Chinese intent label (5-14 chars, e.g. \"启动本地预览服务\") shown as the chat title; not the raw command line."))
                        .put("task_id", text("Task ID from start/list for logs, stop.")),
                    "action",
                ),
            ),
        )
    }

    private fun executionProperties(): JSONObject = JSONObject()
        .put("environment", text("Execution environment (default android for system/app/device state; pass linux explicitly for Git, coding, Python/Node, jq/rg/curl, packages, APK analysis, and Linux paths. Workspace/shared dirs map to the same physical folder on both sides; pick by command nature and use matching paths).")
            .put("enum", JSONArray(listOf("android", "linux"))))
        .put("identity", text("Optional host identity (android defaults to root if granted, else user; if granted do not try user first or re-probe; explicit user = Eta app UID; linux fake-root has no Android privileges).")
            .put("enum", JSONArray(listOf("user", "root"))))
        .put("cwd", text("Optional working directory (default environment workspace; relative paths resolve from it)."))

    private fun commandProperties(): JSONObject = executionProperties()
        .put("command", text("Shell command to execute."))
        .put("description", text("Optional short Chinese intent label (5-14 chars, e.g. \"检查仓库状态\", \"编译调试安装包\") shown as the chat title; not the raw command line."))
        .put("timeout_ms", integer("Timeout in ms (default 120000, max 600000; with background=true default 600000, 0 for no timeout)."))
        .put("merge_stderr", bool("Merge stderr into stdout (default false)."))

    private fun parameters(properties: JSONObject, vararg required: String): JSONObject = JSONObject()
        .put("type", "object")
        .put("properties", properties)
        .put("required", JSONArray(required.toList()))
        .put("additionalProperties", false)

    private fun action(vararg values: String): JSONObject = text("Action to perform.")
        .put("enum", JSONArray(values.toList()))

    private fun text(description: String) = JSONObject().put("type", "string").put("description", description)
    private fun bool(description: String) = JSONObject().put("type", "boolean").put("description", description)
    private fun integer(description: String) = JSONObject().put("type", "integer").put("description", description)
}
