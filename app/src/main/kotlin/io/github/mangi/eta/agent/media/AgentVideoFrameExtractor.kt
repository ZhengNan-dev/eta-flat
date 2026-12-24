package io.github.mangi.eta.agent.media

import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.util.Base64
import io.github.mangi.eta.agent.model.provider.AgentModelClient
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.core.safeLogType
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale

/**
 * 非 GPT 模型的视频默认走抽帧：把视频按时间顺序抽成一组 JPEG 帧图片，
 * 以普通图片多模态内容发送。多数兼容端点不接受 video_url / input_video
 * 参数（直接 HTTP 400），但图片输入是通用能力，抽帧后模型能按帧序理解画面。
 *
 * GPT（含 Astra）保留原生视频上传，不走这里。
 */
internal object AgentVideoFrameExtractor {
    /** 帧图片在 ModelImage.source 上的标记前缀，消息层据此插入抽帧说明。 */
    const val FRAME_SOURCE_PREFIX = "video-frame:"

    private const val MAX_FRAME_SIDE = 1024
    private const val FRAME_JPEG_QUALITY = 80

    /**
     * 是否按 GPT 原生视频处理。模型 id 或显示名含 gpt / astra 即视为 GPT；
     * 其余模型（DeepSeek、Qwen、Gemini、Claude、Kimi 等）默认抽帧。
     */
    fun isGptModel(model: String, modelDisplayName: String = ""): Boolean {
        val identity = "$model $modelDisplayName".lowercase(Locale.ROOT)
        return "gpt" in identity || "astra" in identity
    }

    /** 按时长规划抽帧时间点（毫秒）：短视频少抽、长视频多抽，上限 12 帧控 token。 */
    fun planFrameTimesMs(durationMs: Long): List<Long> {
        if (durationMs <= 0L) return listOf(0L)
        val count = when {
            durationMs <= 5_000L -> 4
            durationMs <= 15_000L -> 6
            durationMs <= 30_000L -> 8
            durationMs <= 60_000L -> 10
            else -> 12
        }
        // 末帧落在结尾前一点，避免取到黑帧/超出时长；首帧固定 0 保留起始画面。
        val lastMs = (durationMs - 300L).coerceAtLeast(0L)
        return (0 until count).map { index ->
            if (count == 1) 0L else lastMs * index / (count - 1)
        }.distinct()
    }

    fun frameSource(index: Int, count: Int, timeMs: Long): String =
        "$FRAME_SOURCE_PREFIX${index + 1}/$count@${formatSeconds(timeMs)}s"

    fun formatSeconds(timeMs: Long): String =
        String.format(Locale.ROOT, "%.1f", timeMs / 1000.0)

    /**
     * 从本地视频文件抽帧。成功返回按时间顺序排列的帧图片（至少 1 张），
     * 无法解码任何一帧时返回空列表，由调用方报错而不是把视频原样发出去吃 400。
     */
    fun extractFrames(file: File): List<AgentModelClient.ModelImage> {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val durationMs = retriever
                .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val rotation = retriever
                .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0
            val extracted = mutableListOf<Pair<Long, AgentModelClient.ModelImage>>()
            for (timeMs in planFrameTimesMs(durationMs)) {
                val bitmap = runCatching {
                    retriever.getFrameAtTime(timeMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                }.getOrNull() ?: continue
                val frame = encodeFrame(bitmap, rotation) ?: continue
                extracted += timeMs to frame
            }
            val count = extracted.size
            extracted.mapIndexed { index, (timeMs, frame) ->
                frame.copy(source = frameSource(index, count, timeMs))
            }
        } catch (error: Throwable) {
            AndroidAgentLogger.warn("extractVideoFrames failed: type=${error.safeLogType()}")
            emptyList()
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun encodeFrame(bitmap: Bitmap, rotationDegrees: Int): AgentModelClient.ModelImage? {
        var current = bitmap
        return try {
            if (rotationDegrees % 360 != 0) {
                val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
                val rotated = Bitmap.createBitmap(current, 0, 0, current.width, current.height, matrix, true)
                if (rotated !== current) {
                    current.recycle()
                    current = rotated
                }
            }
            val longest = maxOf(current.width, current.height)
            if (longest > MAX_FRAME_SIDE) {
                val scale = MAX_FRAME_SIDE.toFloat() / longest.toFloat()
                val scaled = Bitmap.createScaledBitmap(
                    current,
                    (current.width * scale).toInt().coerceAtLeast(1),
                    (current.height * scale).toInt().coerceAtLeast(1),
                    true,
                )
                if (scaled !== current) {
                    current.recycle()
                    current = scaled
                }
            }
            val output = ByteArrayOutputStream()
            if (!current.compress(Bitmap.CompressFormat.JPEG, FRAME_JPEG_QUALITY, output)) return null
            val bytes = output.toByteArray()
            if (bytes.isEmpty()) return null
            AgentModelClient.ModelImage(
                reference = "data:image/jpeg;base64," +
                    Base64.encodeToString(bytes, Base64.NO_WRAP),
                mimeType = "image/jpeg",
                bytes = bytes.size,
                width = current.width,
                height = current.height,
                source = FRAME_SOURCE_PREFIX,
            )
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { current.recycle() }
        }
    }
}
