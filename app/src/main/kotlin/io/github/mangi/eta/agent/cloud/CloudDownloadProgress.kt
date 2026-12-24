package io.github.mangi.eta.agent.cloud

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import io.github.mangi.eta.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 云盘下载实时进度：应用内悬浮卡（[state]）+ 系统通知进度条双通道。
 * 下载在工具线程同步执行，进度从写入循环节流上报，用户不用等下载完才知道在下。
 */
internal object CloudDownloadProgress {

    data class State(
        val filename: String,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val speedBytesPerSecond: Long,
        val done: Boolean = false,
        val failed: Boolean = false,
    ) {
        /** 0..1；总大小未知时为 -1（不确定进度）。 */
        val fraction: Float
            get() = if (totalBytes > 0) {
                (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            } else {
                -1f
            }
    }

    private val _state = MutableStateFlow<State?>(null)
    val state: StateFlow<State?> = _state.asStateFlow()

    /**
     * 悬浮进度卡的实测高度（px）。聊天列表据此在底部多留等高空间，
     * 进度卡出现时消息自动抬高，不再与卡片重叠；字号缩放时也准确。
     */
    private val _overlayHeightPx = MutableStateFlow(0)
    val overlayHeightPx: StateFlow<Int> = _overlayHeightPx.asStateFlow()

    fun reportOverlayHeightPx(heightPx: Int) {
        if (heightPx > 0) _overlayHeightPx.value = heightPx
    }

    private const val CHANNEL_ID = "eta_cloud_download"
    private const val NOTIFICATION_ID = 0xC10D

    fun start(context: Context, filename: String, totalBytes: Long) {
        val state = State(filename, 0L, totalBytes, 0L)
        _state.value = state
        notify(context, state)
    }

    /** 上次发系统通知的时间；进度通知节流到 1 秒一次，避免高频 notify 抢 CPU 拖下载。 */
    @Volatile
    private var lastNotifyAtMs: Long = 0L

    fun update(context: Context, downloadedBytes: Long, totalBytes: Long, speedBytesPerSecond: Long) {
        val current = _state.value ?: return
        val state = current.copy(
            downloadedBytes = downloadedBytes,
            totalBytes = if (totalBytes > 0) totalBytes else current.totalBytes,
            speedBytesPerSecond = speedBytesPerSecond,
        )
        _state.value = state
        // 应用内悬浮卡走 StateFlow 实时更新；系统通知 1 秒一次足够，
        // 高速下载时每 500ms 构建并发送通知是纯开销。
        val now = System.currentTimeMillis()
        if (now - lastNotifyAtMs >= 1_000L) {
            lastNotifyAtMs = now
            notify(context, state)
        }
    }

    fun finish(context: Context, downloadedBytes: Long) {
        val current = _state.value ?: return
        val state = current.copy(
            downloadedBytes = downloadedBytes,
            totalBytes = if (current.totalBytes > 0) current.totalBytes else downloadedBytes,
            speedBytesPerSecond = 0L,
            done = true,
        )
        _state.value = state
        notify(context, state)
    }

    fun fail(context: Context) {
        val current = _state.value ?: return
        val state = current.copy(speedBytesPerSecond = 0L, failed = true)
        _state.value = state
        notify(context, state)
    }

    /** 悬浮卡展示完完成/失败态后由 UI 调用清除。 */
    fun clear() {
        _state.value = null
    }

    private fun notify(context: Context, state: State) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.cloud_download_channel),
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }
        val percent = if (state.fraction >= 0f) (state.fraction * 100).toInt() else -1
        val title = when {
            state.failed -> context.getString(R.string.cloud_download_failed)
            state.done -> context.getString(R.string.cloud_download_done)
            percent >= 0 -> context.getString(R.string.cloud_downloading_percent, percent)
            else -> context.getString(R.string.cloud_downloading)
        }
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(state.filename)
            .setOnlyAlertOnce(true)
            .setOngoing(!state.done && !state.failed)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        when {
            state.done -> builder.setProgress(100, 100, false).setTimeoutAfter(5_000)
            state.failed -> builder.setTimeoutAfter(5_000)
            percent >= 0 -> builder.setProgress(100, percent, false)
            else -> builder.setProgress(0, 0, true)
        }
        runCatching { manager.notify(NOTIFICATION_ID, builder.build()) }
    }
}
