package io.github.mangi.eta.agent.subagent

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * 后台子代理注册表（同进程内存态，UI 与 Runtime 同进程）。
 *
 * - 派发即后台 / 运行中手动转后台都登记在此，输入框上方子代理条与子代理卡片直接订阅 [jobs]，
 *   不依赖父 run 的事件通道（父 run 结束后事件通道即关闭）。
 * - 完成结果优先经当前 run 的 steering 注入下一轮；父 run 已结束/已封口时排入待注入队列，
 *   下一轮 run 启动时由 Runtime 取走注入上下文，不丢结果。
 * - 并行闸门：同时真正执行的子代理最多 [SubagentLimits.MAX_PARALLEL] 个，其余排队等待。
 */
internal object SubagentBackgroundRegistry {

    data class JobInfo(
        val jobKey: String,
        val conversationKey: String,
        val subagentId: String,
        val subagentType: String,
        val description: String,
        val background: Boolean,
        val status: String,
        val snapshotJson: String? = null,
    ) {
        val running: Boolean get() = status == SubagentActivitySnapshot.STATUS_RUNNING
    }

    /** 单次派发的等待句柄：父线程等结果，手动转后台时释放等待、子线程继续跑。 */
    class JobHandle internal constructor(
        val jobKey: String,
        val conversationKey: String,
        val subagentId: String,
    ) {
        private val doneLatch = CountDownLatch(1)
        val backgroundRequested = AtomicBoolean(false)

        @Volatile
        var background: Boolean = false
            internal set

        @Volatile
        var resultContent: String? = null
            private set

        @Volatile
        var resultCommand: String? = null
            private set

        @Volatile
        var backgroundAcked: Boolean = false
            private set

        /**
         * 父线程决定转后台并返回 ack。已完成则返回 false，父线程应直接返回真实结果。
         * 与 [complete] 同步，避免 ack 与完成投递竞态导致结果重复或丢失。
         */
        @Synchronized
        fun tryAckBackground(): Boolean {
            if (isDone) return false
            background = true
            backgroundRequested.set(true)
            backgroundAcked = true
            return true
        }

        /** 返回父线程是否已 ack 转后台（true 时完成方负责投递注入）。 */
        @Synchronized
        fun complete(content: String, command: String?): Boolean {
            resultContent = content
            resultCommand = command
            doneLatch.countDown()
            return backgroundAcked
        }

        /** 等待完成或被转后台；返回 true 表示已完成。 */
        fun awaitSlice(timeoutMs: Long): Boolean =
            doneLatch.await(timeoutMs, TimeUnit.MILLISECONDS)

        val isDone: Boolean get() = doneLatch.count == 0L
    }

    private val _jobs = MutableStateFlow<List<JobInfo>>(emptyList())
    val jobs: StateFlow<List<JobInfo>> = _jobs.asStateFlow()

    private val lock = Any()
    private val handles = linkedMapOf<String, JobHandle>()
    private val pendingInjections = linkedMapOf<String, MutableList<String>>()
    private val steerTargets = linkedMapOf<String, (String) -> Boolean>()
    private val parallelGate = Semaphore(SubagentLimits.MAX_PARALLEL, true)

    fun jobKey(conversationKey: String, subagentId: String): String =
        "$conversationKey#$subagentId"

    fun register(
        conversationKey: String,
        subagentId: String,
        subagentType: String,
        description: String,
        background: Boolean,
    ): JobHandle {
        val key = jobKey(conversationKey, subagentId)
        val handle = JobHandle(key, conversationKey, subagentId).apply {
            this.background = background
            if (background) backgroundRequested.set(true)
        }
        synchronized(lock) { handles[key] = handle }
        _jobs.update { current ->
            (current.filterNot { it.jobKey == key } + JobInfo(
                jobKey = key,
                conversationKey = conversationKey,
                subagentId = subagentId,
                subagentType = subagentType,
                description = description,
                background = background,
                status = SubagentActivitySnapshot.STATUS_RUNNING,
            )).takeLast(MAX_RETAINED_JOBS)
        }
        return handle
    }

    fun updateSnapshot(jobKey: String, snapshotJson: String, status: String, background: Boolean) {
        _jobs.update { current ->
            current.map { job ->
                if (job.jobKey == jobKey) {
                    job.copy(snapshotJson = snapshotJson, status = status, background = background)
                } else {
                    job
                }
            }
        }
    }

    fun finish(jobKey: String, status: String, snapshotJson: String?) {
        synchronized(lock) { handles.remove(jobKey) }
        _jobs.update { current ->
            current.map { job ->
                if (job.jobKey == jobKey) {
                    job.copy(status = status, snapshotJson = snapshotJson ?: job.snapshotJson)
                } else {
                    job
                }
            }.takeLast(MAX_RETAINED_JOBS)
        }
    }

    /** 卡片「转后台」：释放父线程等待，子代理继续跑。已完成/已后台返回 false。 */
    fun requestBackground(jobKey: String): Boolean {
        val handle = synchronized(lock) { handles[jobKey] } ?: return false
        if (handle.isDone || handle.background) return false
        handle.background = true
        handle.backgroundRequested.set(true)
        _jobs.update { current ->
            current.map { job -> if (job.jobKey == jobKey) job.copy(background = true) else job }
        }
        return true
    }

    fun isBackground(jobKey: String): Boolean =
        synchronized(lock) { handles[jobKey]?.background } ?: false

    fun runningCount(): Int = _jobs.value.count { it.running }

    /** 排队等并行名额；被取消时返回 false。 */
    fun acquireParallelSlot(isCancelled: () -> Boolean): Boolean {
        while (!isCancelled()) {
            if (parallelGate.tryAcquire(100, TimeUnit.MILLISECONDS)) return true
        }
        return false
    }

    fun releaseParallelSlot() {
        parallelGate.release()
    }

    /** 当前 run 注册 steering 注入点；新 run 覆盖旧的，旧 run 已封口时 steer 自行返回 false。 */
    fun setSteerTarget(conversationKey: String, steer: (String) -> Boolean) {
        synchronized(lock) { steerTargets[conversationKey] = steer }
    }

    /**
     * 后台结果投递：先试注入当前 run 下一轮，失败则排队等下一轮 run 取走。
     * 返回 true 表示已注入当前 run。
     */
    fun deliverResult(conversationKey: String, injectionText: String): Boolean {
        val steer = synchronized(lock) { steerTargets[conversationKey] }
        if (steer != null && runCatching { steer(injectionText) }.getOrDefault(false)) {
            return true
        }
        synchronized(lock) {
            pendingInjections.getOrPut(conversationKey) { mutableListOf() } += injectionText
        }
        return false
    }

    /** 下一轮 run 启动时取走全部待注入的后台结果。 */
    fun drainPendingInjections(conversationKey: String): List<String> = synchronized(lock) {
        pendingInjections.remove(conversationKey)?.toList().orEmpty()
    }

    fun pendingInjectionCount(conversationKey: String): Int = synchronized(lock) {
        pendingInjections[conversationKey]?.size ?: 0
    }

    /** 仅测试用：清掉全部状态，避免用例间串扰。 */
    internal fun resetForTest() {
        synchronized(lock) {
            handles.clear()
            pendingInjections.clear()
            steerTargets.clear()
        }
        _jobs.value = emptyList()
    }

    private const val MAX_RETAINED_JOBS = 24
}
