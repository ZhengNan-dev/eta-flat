package io.github.mangi.eta.agent.plugin

import android.content.Context
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.device.RootAccess
import io.github.mangi.eta.agent.runtime.AgentExecutionService
import io.github.mangi.eta.agent.terminal.LinuxDistribution
import io.github.mangi.eta.agent.terminal.LinuxExecutionBackend
import io.github.mangi.eta.agent.terminal.ShellProcessSupervisor
import io.github.mangi.eta.agent.terminal.TerminalEnvironment
import io.github.mangi.eta.agent.terminal.TerminalRuntime
import io.github.mangi.eta.agent.terminal.linux.DebianEnvironmentInstaller
import io.github.mangi.eta.agent.terminal.linux.DebianInstallResult
import io.github.mangi.eta.agent.terminal.linux.LinuxPackageProfileInstaller
import io.github.mangi.eta.agent.terminal.linux.PackageProfileInstallResult
import io.github.mangi.eta.agent.terminal.linux.LinuxEnvironmentPaths
import io.github.mangi.eta.agent.terminal.linux.LinuxPackageProfiles
import io.github.mangi.eta.agent.terminal.linux.ProotCommandBuilder
import io.github.mangi.eta.agent.terminal.linux.linuxPackageProfileReady
import io.github.mangi.eta.agent.terminal.shellQuote
import io.github.mangi.eta.data.datastore.SettingsDataStore
import io.github.mangi.eta.data.repository.LinuxEnvironmentSettingsRepository
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.FileVisitResult
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

/** 一个原包对应一个普通身份的 PRoot 进程；退出和卸载均回收该进程拥有的进程树。 */
internal class PluginProcess(
    context: Context,
    private val dir: File,
    private val log: (String) -> Unit,
    private val onExit: (String) -> Unit,
) : Closeable {
    val modelChanges = Channel<Unit>(Channel.CONFLATED)
    private val context = context.applicationContext
    private val rootfs = rootfs(this.context)
    private val supervisor = ShellProcessSupervisor()
    private val processes = ConcurrentHashMap.newKeySet<Process>()
    private val closed = AtomicBoolean(false)
    private val exitReported = AtomicBoolean(false)
    private val startMutex = Mutex()
    private val leaseLock = Any()
    private val lease = "plugin-${UUID.randomUUID()}"
    private val runtime = File(pluginRoot(this.context), "runtime/${UUID.randomUUID()}")
    val projectRoot get() = File(runtime, "host/project")
    private val stderr = ArrayDeque<String>()
    @Volatile private var startup: Job? = null
    @Volatile private var connection: PluginProcessConnection? = null
    @Volatile private var acquired = false

    val connected: Boolean get() = connection?.isOpen == true && !closed.get() && !exitReported.get()

    suspend fun start(config: JSONObject, historyImport: Boolean, stage: (String, Float?) -> Unit): JSONObject = withContext(Dispatchers.IO) {
        startMutex.withLock {
            check(connection == null)
            ensureOpen()
            startup = currentCoroutineContext()[Job]
            try {
                currentCoroutineContext().ensureActive()
                ensureOpen()
                val packages = File(pluginRoot(context), "packages").canonicalFile.toPath()
                val packagePath = dir.canonicalFile.toPath()
                check(packagePath.startsWith(packages) && packagePath != packages && File(dir, "package.json").isFile) {
                    context.getString(R.string.maple_plugin_process_package_invalid)
                }
                val temporary = File(runtime, "tmp").apply { check(mkdirs()) }
                val host = File(runtime, "host").apply { check(mkdirs()) }
                copyAssets("plugin_host", host)
                check(File(host, "host.mjs").isFile) { context.getString(R.string.maple_plugin_process_host_missing) }
                val data = File(dir, ".maple-data").apply { check(mkdirs() || isDirectory) }
                check(data.canonicalFile.toPath().startsWith(packagePath)) {
                    context.getString(R.string.maple_plugin_process_package_invalid)
                }
                val granted = AgentExecutionService.acquire(context, lease, onStop = {
                    reportExit(context.getString(R.string.maple_plugin_process_stopped))
                    close()
                })
                synchronized(leaseLock) { acquired = granted && !closed.get() }
                if (granted && !acquired) AgentExecutionService.release(lease)
                ensureOpen()
                check(acquired) { context.getString(R.string.capability_background_failed) }
                val guestTemporary = PluginProcessLaunch.guestPath(rootfs, temporary)
                val guestData = PluginProcessLaunch.guestPath(rootfs, data)
                val guestDirectory = PluginProcessLaunch.guestPath(rootfs, dir)
                val workspaces = PluginProcessLaunch.guestPath(rootfs, PluginProcessLaunch.prepareWorkspaces(dir))
                // The real host checks process.permission and registers its module hooks before loading any plugin.
                installDependencies(temporary, guestTemporary, guestData, guestDirectory, stage)
                ensureOpen()
                stage(context.getString(R.string.maple_plugin_process_starting), null)
                val process = spawn(
                    temporary, guestTemporary, guestData,
                    PluginProcessLaunch.hostCommand(PluginProcessLaunch.guestPath(rootfs, host), guestDirectory, guestTemporary, workspaces),
                )
                val channel = PluginProcessConnection(
                    process.inputStream, process.outputStream,
                    onModelsChanged = { modelChanges.trySend(Unit) },
                    onClosed = { failure ->
                        if (!closed.get()) {
                            reportExit(failure.message.orEmpty())
                            close()
                        }
                    },
                )
                connection = channel
                consumeLogs(process)
                channel.start()
                thread(isDaemon = true, name = "plugin-process-exit") {
                    val code = runCatching { process.waitFor() }.getOrDefault(-1)
                    supervisor.retireExitedProcess(process)
                    processes.remove(process)
                    if (!closed.get()) {
                        reportExit(context.getString(R.string.maple_plugin_process_exit_code, code))
                        close()
                    }
                }
                val init = JSONObject().put("config", config).put("locale", locale()).put("app", "2.3.3")
                if (historyImport) init.put("historyImport", true)
                when (JSONObject(File(dir, "package.json").readText()).optString("name")) {
                    "dsh-compact-manager" -> init.put(
                        "compactLabels", JSONArray(context.resources.getStringArray(R.array.maple_plugin_compact_labels).toList()),
                    )
                    "@twilightrain/dsh-shence" -> init.put(
                        "shenceLabels",
                        JSONObject().put("title", context.getString(R.string.maple_plugin_shence_title))
                            .put("previous", context.getString(R.string.maple_plugin_shence_previous))
                            .put("next", context.getString(R.string.maple_plugin_shence_next)),
                    )
                }
                channel.request("init", init, INITIALIZE_TIMEOUT_MS)
            } catch (failure: Throwable) {
                startup = null
                close()
                if (failure is TimeoutCancellationException) {
                    currentCoroutineContext().ensureActive()
                    throw IOException(context.getString(R.string.maple_plugin_process_timeout), failure)
                }
                throw failure
            } finally {
                startup = null
                if (closed.get()) {
                    connection?.close()
                    connection = null
                    cleanupRuntime()
                }
            }
        }
    }

    suspend fun request(
        op: String,
        params: JSONObject,
        onDelta: ((JSONObject) -> Unit)? = null,
        modelCall: (suspend (JSONObject) -> JSONObject)? = null,
    ): JSONObject = withContext(Dispatchers.IO) {
        ensureOpen()
        val channel = connection ?: throw IOException(context.getString(R.string.maple_plugin_process_exited))
        try {
            val timeout = when {
                op == "model.complete" -> 300_000L
                op == "models.list" -> 10_000L
                modelCall != null -> 63_000L // Native deferred deadline (60 s) plus JSONL delivery, inside UI's 65 s.
                op == "tool" || op == "command" -> TOOL_TIMEOUT_MS
                else -> REQUEST_TIMEOUT_MS
            }
            channel.request(op, params, timeout, onDelta, modelCall)
        } catch (timeout: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            // 同步 JS 不响应 AbortSignal 时必须回收进程，避免下一次调用排在永久阻塞之后。
            val reason = context.getString(R.string.maple_plugin_process_timeout)
            reportExit(reason)
            close()
            throw IOException(reason, timeout)
        }
    }

    private suspend fun installDependencies(temporary: File, guestTemporary: String, home: String, directory: String, stage: (String, Float?) -> Unit) {
        val pins = context.assets.open("plugin_dependencies.json").bufferedReader().use { JSONArray(it.readText()) }
        val locks = context.assets.open("plugin_dependency_layouts.json").bufferedReader().use { JSONObject(it.readText()) }
        val ready = try {
            withTimeout(DEPENDENCY_TIMEOUT_MS) {
                PluginDependencies(pins, locks).prepare(dir, PluginPackages::fetchDependency) { message, fraction ->
                    if (fraction > 0f && fraction < 1f) log(message)
                    stage(message, fraction)
                }
            }
        } catch (timeout: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            throw IOException(context.getString(R.string.maple_plugin_process_dependencies_timeout), timeout)
        }
        if (ready) return
        val manifest = File(dir, "package.json").readText()
        val parsed = JSONObject(manifest)
        if ((parsed.optJSONObject("dependencies")?.length() ?: 0) +
            (parsed.optJSONObject("optionalDependencies")?.length() ?: 0) == 0
        ) return
        val digest = MessageDigest.getInstance("SHA-256").digest(manifest.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val marker = File(dir, ".maple-dependencies-ready")
        if (marker.isFile && marker.readText() == digest && File(dir, "node_modules").isDirectory) return
        marker.delete()
        stage(context.getString(R.string.maple_plugin_process_dependencies), null)
        val command = "cd ${shellQuote(directory)} && exec npm install --omit=dev --ignore-scripts " +
            "--legacy-peer-deps --no-audit --no-fund --package-lock=false --workspaces=false " +
            "--cache=${shellQuote("$guestTemporary/npm-cache")}"
        val process = spawn(temporary, guestTemporary, home, command)
        val tail = ArrayDeque<String>()
        val readers = listOf(process.inputStream, process.errorStream).map { input ->
            thread(isDaemon = true, name = "plugin-npm-log") {
                readLogs(input) { line ->
                    synchronized(tail) { tail.addLast(line); if (tail.size > 8) tail.removeFirst() }
                    log(line)
                }
            }
        }
        try {
            withTimeout(DEPENDENCY_TIMEOUT_MS) {
                while (!process.waitFor(100, TimeUnit.MILLISECONDS)) currentCoroutineContext().ensureActive()
            }
            readers.forEach { it.join(1_000) }
            val code = process.exitValue()
            if (code != 0) throw IOException(context.getString(
                R.string.maple_plugin_process_dependencies_failed, code, synchronized(tail) { tail.joinToString("\n") },
            ))
            marker.writeText(digest)
        } catch (timeout: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            throw IOException(context.getString(R.string.maple_plugin_process_dependencies_timeout), timeout)
        } finally {
            supervisor.terminateAndReap(process)
            supervisor.unregisterProcess(process)
            processes.remove(process)
        }
    }

    private fun spawn(temporary: File, guestTemporary: String, home: String, command: String): Process {
        ensureOpen()
        val proot = LinuxEnvironmentPaths.backendOf(rootfs.absolutePath) == LinuxExecutionBackend.PROOT
        val native = TerminalRuntime.nativeLibraryDir
        if (proot && native == null) throw IOException(context.getString(R.string.maple_plugin_process_native_missing))
        return supervisor.startShellProcess(
            // PROOT：沿用 Maple 的 proot 二进制 payload（普通应用身份）。
            // CHROOT（root 模式）：交给 Eta 的 Linux 执行器，由它负责 chroot 与 /proc、/dev 挂载。
            identity = if (proot) "user" else "root",
            command = if (proot) PluginProcessLaunch.payload(rootfs, native!!, temporary, guestTemporary, home, command) else command,
            mergeStderr = false,
            environment = if (proot) TerminalEnvironment.ANDROID else TerminalEnvironment.DEBIAN,
            linuxRootfsPath = if (proot) null else rootfs.absolutePath,
        )?.also { process ->
            processes += process
            if (closed.get()) {
                supervisor.terminateAndReap(process)
                supervisor.unregisterProcess(process)
                processes.remove(process)
                throw IOException(context.getString(R.string.maple_plugin_process_exited))
            }
        } ?: throw IOException(context.getString(R.string.maple_plugin_process_start_failed))
    }

    private fun consumeLogs(process: Process) {
        thread(isDaemon = true, name = "plugin-stderr") {
            readLogs(process.errorStream) { line ->
                synchronized(stderr) { stderr.addLast(line); if (stderr.size > 8) stderr.removeFirst() }
                log(line)
            }
        }
    }

    /** 安装日志里常混入进度条控制符；去掉控制字符并限制长度，避免撑爆 UI。 */
    private fun sanitizeLogLine(raw: String): String =
        raw.replace(Regex("\u001B\\[[0-9;]*[A-Za-z]"), "")
            .replace(Regex("[\u0000-\u0008\u000B\u000C\u000E-\u001F]"), "")
            .trim()
            .take(2_000)

    private fun readLogs(input: java.io.InputStream, consume: (String) -> Unit) {
        runCatching {
            input.bufferedReader(Charsets.UTF_8).use { reader ->
                val line = StringBuilder()
                while (true) {
                    val char = reader.read()
                    if (char < 0) break
                    if (char == '\n'.code) {
                        if (line.isNotEmpty()) consume(sanitizeLogLine(line.toString()))
                        line.setLength(0)
                    } else if (line.length < 2_000) line.append(char.toChar())
                }
                if (line.isNotEmpty()) consume(sanitizeLogLine(line.toString()))
            }
        }
    }

    private fun copyAssets(source: String, destination: File) {
        val children = context.assets.list(source).orEmpty()
        if (children.isEmpty()) {
            context.assets.open(source).use { input -> destination.outputStream().use { input.copyTo(it) } }
        } else {
            check(destination.mkdirs() || destination.isDirectory)
            children.forEach { copyAssets("$source/$it", File(destination, it)) }
        }
    }

    private fun ensureOpen() {
        if (closed.get()) throw IOException(context.getString(R.string.maple_plugin_process_exited))
    }

    private fun reportExit(reason: String) {
        if (!exitReported.compareAndSet(false, true)) return
        val tail = synchronized(stderr) { stderr.joinToString("\n") }
        onExit(listOf(reason, tail).filter { it.isNotBlank() }.joinToString("\n"))
    }

    private fun locale(): String {
        val locale = context.resources.configuration.locales[0]
        return when {
            locale.language != "zh" -> locale.toLanguageTag()
            locale.script == "Hant" || locale.country in listOf("TW", "HK", "MO") -> "zh-Hant"
            else -> "zh-Hans"
        }
    }

    override fun close() = stop(allowFlush = false)

    fun stop(allowFlush: Boolean) {
        if (!closed.compareAndSet(false, true)) return
        modelChanges.cancel()
        startup?.cancel()
        supervisor.beginClosing()
        // The retired host can finish plugin-owned writes before process-tree
        // cleanup. A timeout, crash, replacement or active call skips this grace.
        if (allowFlush && connection?.endIfIdle() == true) {
            processes.singleOrNull()?.let { runCatching { it.waitFor(1_000, TimeUnit.MILLISECONDS) } }
        }
        processes.toList().forEach { process ->
            supervisor.terminateAndReap(process)
            supervisor.unregisterProcess(process)
            processes.remove(process)
        }
        connection?.close()
        connection = null
        synchronized(leaseLock) {
            if (acquired) {
                acquired = false
                AgentExecutionService.release(lease)
            }
        }
        cleanupRuntime()
    }

    private fun cleanupRuntime() {
        runCatching {
            Files.walkFileTree(runtime.toPath(), object : SimpleFileVisitor<Path>() {
                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    Files.deleteIfExists(file)
                    return FileVisitResult.CONTINUE
                }

                override fun postVisitDirectory(directory: Path, error: IOException?): FileVisitResult {
                    if (error != null) throw error
                    Files.deleteIfExists(directory)
                    return FileVisitResult.CONTINUE
                }
            })
        }
    }

    companion object {
        private const val INITIALIZE_TIMEOUT_MS = 60_000L
        private const val REQUEST_TIMEOUT_MS = 30_000L
        private const val TOOL_TIMEOUT_MS = 120_000L
        private const val DEPENDENCY_TIMEOUT_MS = 10 * 60_000L

        private fun backend(context: Context): LinuxExecutionBackend =
            LinuxEnvironmentSettingsRepository.backend(context, LinuxDistribution.DEBIAN)

        private fun rootfs(context: Context): File =
            LinuxEnvironmentPaths.rootfsDir(context, LinuxDistribution.DEBIAN, backend(context))

        fun pluginRoot(context: Context): File = File(rootfs(context), "root/.maple-plugins")

        /** 安装包落盘前调用，避免 rootfs 原子启用时覆盖安装包。取消等待不影响共享安装队列。 */
        suspend fun prepare(context: Context, log: (String) -> Unit, stage: (String, Float?) -> Unit) = withContext(Dispatchers.IO) {
            TerminalRuntime.initialize(context)
            SettingsDataStore.init(context)
            LinuxEnvironmentSettingsRepository.initialize(context)
            if (!ProotCommandBuilder.available()) throw IOException(context.getString(R.string.maple_plugin_process_native_missing))
            val rootfs = rootfs(context)
            if (LinuxEnvironmentPaths.rootfsReady(rootfs.absolutePath) && linuxPackageProfileReady(rootfs, LinuxPackageProfiles.NODE)) { ensurePluginRootWritable(context); return@withContext }
            stage(context.getString(R.string.maple_plugin_store_environment), null)
            log(context.getString(R.string.maple_plugin_process_preparing))
            // Eta 的 Debian 安装器与 Maple 的 DependencyInstallStore 接口不同：
            // 这里直接串起 base -> tools -> Node profile，进度从各自回调上报。
            val debian = DebianEnvironmentInstaller(context)
            when (val base = debian.installBase { progress ->
                val fraction = if (progress.totalBytes > 0) progress.downloadedBytes.toFloat() / progress.totalBytes else null
                stage(progress.stage.name, fraction)
            }) {
                is DebianInstallResult.Failed -> throw IOException(
                    base.message ?: base.code ?: context.getString(R.string.maple_plugin_process_environment_changed),
                )
                is DebianInstallResult.BaseInstalled, DebianInstallResult.AlreadyReady -> Unit
                else -> throw IOException(context.getString(R.string.maple_plugin_process_environment_changed))
            }
            when (val tools = debian.installTools { progress ->
                val fraction = if (progress.totalBytes > 0) progress.downloadedBytes.toFloat() / progress.totalBytes else null
                stage(progress.stage.name, fraction)
            }) {
                is DebianInstallResult.Failed -> throw IOException(
                    tools.message ?: tools.code ?: context.getString(R.string.maple_plugin_process_environment_changed),
                )
                is DebianInstallResult.ToolsInstalled, DebianInstallResult.AlreadyReady -> Unit
                else -> throw IOException(context.getString(R.string.maple_plugin_process_environment_changed))
            }
            when (val node = LinuxPackageProfileInstaller(context, LinuxDistribution.DEBIAN, LinuxPackageProfiles.NODE)
                .install { progress -> stage(progress.stage.name, null) }) {
                is PackageProfileInstallResult.Failed ->
                    throw IOException(context.getString(R.string.maple_plugin_process_environment_changed))
                else -> Unit
            }
            if (!LinuxEnvironmentPaths.rootfsReady(rootfs.absolutePath) ||
                !linuxPackageProfileReady(rootfs, LinuxPackageProfiles.NODE)
            ) {
                throw IOException(context.getString(R.string.maple_plugin_process_environment_changed))
            }
            ensurePluginRootWritable(context)
        }

        /**
         * CHROOT 后端下 rootfs/root 由 root 创建（755），应用身份无法在其中新建
         * .maple-plugins，Files.createDirectories 只抛一条裸路径。安装落盘前先建好
         * packages/runtime 并实测可写；不可写时借已授权的 root 修复目录权限。
         */
        private fun ensurePluginRootWritable(context: Context) {
            val root = pluginRoot(context)
            fun writable(): Boolean {
                val packages = File(root, "packages")
                val runtime = File(root, "runtime")
                if (!packages.isDirectory && !packages.mkdirs()) return false
                if (!runtime.isDirectory && !runtime.mkdirs()) return false
                val probe = File(packages, ".write-probe")
                return runCatching { probe.writeText("ok"); probe.delete() }.isSuccess
            }
            if (writable()) return
            RootAccess.awaitOrRetryIfPreviouslyGranted(context)
            if (RootAccess.isGranted) {
                val script = "mkdir -p ${shellQuote(root.absolutePath + "/packages")} " +
                    "${shellQuote(root.absolutePath + "/runtime")} && " +
                    "chmod 755 ${shellQuote(File(rootfs(context), "root").absolutePath)} && " +
                    "chmod -R a+rwX ${shellQuote(root.absolutePath)}"
                runCatching {
                    val process = RootAccess.processBuilder(script).redirectErrorStream(true).start()
                    process.inputStream.readBytes()
                    process.waitFor(30, TimeUnit.SECONDS)
                }
            }
            if (!writable()) throw IOException(
                "插件目录无法写入（${root.absolutePath}）：Linux 环境以 root 身份创建，应用没有写入权限。" +
                    "请确认已授予 Root 权限后重试，或在终端设置里重置 Debian 环境。",
            )
        }
    }
}
