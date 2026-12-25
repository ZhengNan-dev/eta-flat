package io.github.mangi.eta.agent.media

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.util.Base64
import io.github.mangi.eta.agent.model.provider.AgentModelClient
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * 模型不支持直接看视频时的抽帧兜底：按时长均匀抽帧为 JPEG 图片多模态发送。
 * 帧数随时长递增并封顶，避免长视频把上下文撑爆。
 */
internal object AgentVideoFrameExtractor {

    fun extract(videoBytes: ByteArray, filename: String?): List<AgentModelClient.ModelImage> {
        val temp = File.createTempFile("eta-video-", ".mp4")
        val retriever = MediaMetadataRetriever()
        try {
            temp.writeBytes(videoBytes)
            retriever.setDataSource(temp.absolutePath)
            val durationMs = retriever
                .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val frameCount = when {
                durationMs <= 5_000 -> 4
                durationMs <= 15_000 -> 6
                durationMs <= 30_000 -> 8
                durationMs <= 60_000 -> 10
                else -> 12
            }
            val frames = mutableListOf<AgentModelClient.ModelImage>()
            for (i in 0 until frameCount) {
                val atMs = if (durationMs > 0) {
                    durationMs * (i + 1) / (frameCount + 1)
                } else {
                    i * 1_000L
                }
                val bitmap = retriever.getFrameAtTime(
                    atMs * 1_000,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                ) ?: continue
                val scaled = scaleDown(bitmap, 1024)
                val out = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, 80, out)
                val jpeg = out.toByteArray()
                if (scaled !== bitmap) scaled.recycle()
                bitmap.recycle()
                frames += AgentModelClient.ModelImage(
                    reference = "data:image/jpeg;base64," +
                        Base64.encodeToString(jpeg, Base64.NO_WRAP),
                    mimeType = "image/jpeg",
                    bytes = jpeg.size,
                    filename = filename?.let { "$it#${atMs / 1000}s" }.orEmpty(),
                )
            }
            return frames
        } finally {
            runCatching { retriever.release() }
            temp.delete()
        }
    }

    private fun scaleDown(bitmap: Bitmap, maxSide: Int): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= maxSide) return bitmap
        val ratio = maxSide.toFloat() / longest
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * ratio).toInt().coerceAtLeast(1),
            (bitmap.height * ratio).toInt().coerceAtLeast(1),
            true,
        )
    }
}
