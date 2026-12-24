package io.github.mangi.eta.agent.media

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import io.github.mangi.eta.agent.device.BoundedFileCopy
import io.github.mangi.eta.agent.model.provider.AgentModelClient
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.core.safeLogType
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

/**
 * 用户视频附件摄入层：整文件流式暂存到私有目录，发送时由 Runtime 物化为
 * `data:video/...;base64,...` 多模态内容，而不是只把本地路径写进提示词。
 */
internal object AgentVideoCodec {
    const val MAX_VIDEO_BYTES: Long = 32L * 1024L * 1024L
    private const val STAGED_ATTACHMENT_DIR = "agent-attachments/videos"
    private const val STALE_STAGED_ATTACHMENT_AGE_MILLIS = 72L * 60L * 60L * 1_000L

    internal sealed interface StageResult {
        data class Success(
            val video: AgentModelClient.ModelImage,
            val previewDataUrl: String,
        ) : StageResult
        data object InsufficientStorage : StageResult
        data object TooLarge : StageResult
        data object InvalidVideo : StageResult
    }

    private val VIDEO_EXTENSIONS = mapOf(
        "mp4" to "video/mp4",
        "m4v" to "video/mp4",
        "mov" to "video/quicktime",
        "webm" to "video/webm",
        "mkv" to "video/x-matroska",
        "avi" to "video/x-msvideo",
        "mpeg" to "video/mpeg",
        "mpg" to "video/mpeg",
        "3gp" to "video/3gpp",
        "wmv" to "video/x-ms-wmv",
        "flv" to "video/x-flv",
    )

    fun mimeTypeForName(name: String): String? =
        VIDEO_EXTENSIONS[name.substringAfterLast('.', "").lowercase()]

    fun isVideoReference(context: Context, value: String, intentMimeType: String? = null): Boolean {
        if (intentMimeType?.startsWith("video/", ignoreCase = true) == true) return true
        val trimmed = value.trim()
        val uri = runCatching { Uri.parse(trimmed) }.getOrNull()
        if (uri?.scheme == "content") {
            val type = runCatching { context.contentResolver.getType(uri) }.getOrNull()
            if (type?.startsWith("video/", ignoreCase = true) == true) return true
            val displayName = queryDisplayName(context, uri)
            if (displayName != null && mimeTypeForName(displayName) != null) return true
        }
        val path = uri?.path ?: trimmed
        return mimeTypeForName(path.substringBefore('?').substringBefore('#')) != null
    }

    fun stageAttachment(context: Context, value: String, source: String): StageResult {
        val trimmed = value.trim()
        if (trimmed.isBlank()) return StageResult.InvalidVideo
        val appContext = context.applicationContext
        val stagingDirectory = resolveStagingDirectory(appContext) ?: return StageResult.InvalidVideo
        cleanupStale(stagingDirectory)
        val stagedFile = File(stagingDirectory, "att-${UUID.randomUUID()}.video")
        var completed = false
        return try {
            val mimeHint = copyToStagedFile(appContext, trimmed, stagedFile, stagingDirectory)
                ?: return StageResult.InvalidVideo
            val size = stagedFile.length()
            when {
                size <= 0L -> return StageResult.InvalidVideo
                size > MAX_VIDEO_BYTES -> return StageResult.TooLarge
            }
            val probe = probeVideo(stagedFile) ?: return StageResult.InvalidVideo
            val mimeType = normalizeMimeType(mimeHint, trimmed, probe.mimeType)
            completed = true
            StageResult.Success(
                video = AgentModelClient.ModelImage(
                    reference = stagedFile.absolutePath,
                    mimeType = mimeType,
                    bytes = size.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                    width = probe.width,
                    height = probe.height,
                    source = source,
                ),
                previewDataUrl = probe.previewDataUrl,
            )
        } catch (_: VideoTooLargeException) {
            StageResult.TooLarge
        } catch (_: BoundedFileCopy.InsufficientStorageException) {
            StageResult.InsufficientStorage
        } catch (error: Exception) {
            AndroidAgentLogger.warn("stageVideo failed: type=${error.safeLogType()}")
            StageResult.InvalidVideo
        } finally {
            if (!completed) stagedFile.delete()
        }
    }

    private data class Probe(
        val mimeType: String?,
        val width: Int?,
        val height: Int?,
        val previewDataUrl: String,
    )

    private fun probeVideo(file: File): Probe? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val hasVideo = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
            if (hasVideo != "yes" && (width == null || height == null)) return null
            val frame = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            val preview = frame?.let { bitmap ->
                val scaled = scalePreview(bitmap)
                try {
                    val output = ByteArrayOutputStream()
                    scaled.compress(Bitmap.CompressFormat.JPEG, 82, output)
                    "data:image/jpeg;base64," + Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
                } finally {
                    if (scaled !== bitmap) scaled.recycle()
                    bitmap.recycle()
                }
            }.orEmpty()
            Probe(
                mimeType = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE),
                width = width,
                height = height,
                previewDataUrl = preview,
            )
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun scalePreview(bitmap: Bitmap): Bitmap {
        val maxSide = 512
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= maxSide) return bitmap
        val scale = maxSide.toFloat() / longest.toFloat()
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scale).toInt().coerceAtLeast(1),
            (bitmap.height * scale).toInt().coerceAtLeast(1),
            true,
        )
    }

    private fun copyToStagedFile(
        context: Context,
        value: String,
        stagedFile: File,
        stagingDirectory: File,
    ): String? {
        val uri = Uri.parse(value)
        return when (uri.scheme) {
            "content" -> {
                val declared = querySize(context, uri)
                if (declared != null && declared > MAX_VIDEO_BYTES) {
                    // 仍返回特殊标记由调用方按大小处理，避免先复制大文件。
                    throw VideoTooLargeException()
                }
                val input = context.contentResolver.openInputStream(uri) ?: return null
                input.use { source ->
                    stagedFile.outputStream().use { output ->
                        copyLimited(source, output, stagingDirectory, declared)
                    }
                }
                runCatching { context.contentResolver.getType(uri) }.getOrNull().orEmpty()
                    .ifBlank { mimeTypeForName(queryDisplayName(context, uri).orEmpty()).orEmpty() }
            }
            "file" -> copyLocalFile(uri.path?.let(::File), stagedFile, stagingDirectory)
            else -> copyLocalFile(File(value), stagedFile, stagingDirectory)
        }
    }

    private class VideoTooLargeException : Exception()

    private fun copyLocalFile(file: File?, stagedFile: File, stagingDirectory: File): String? {
        if (file == null || !file.isFile) return null
        if (file.length() > MAX_VIDEO_BYTES) throw VideoTooLargeException()
        file.inputStream().use { input ->
            stagedFile.outputStream().use { output ->
                copyLimited(input, output, stagingDirectory, file.length())
            }
        }
        return mimeTypeForName(file.name).orEmpty()
    }

    private fun copyLimited(
        input: java.io.InputStream,
        output: java.io.OutputStream,
        stagingDirectory: File,
        declaredBytes: Long?,
    ) {
        val allowance = BoundedFileCopy.availableWriteAllowance(stagingDirectory)
        if (allowance != null && allowance < (declaredBytes ?: 0L)) {
            throw BoundedFileCopy.InsufficientStorageException()
        }
        try {
            BoundedFileCopy.copy(input, output, MAX_VIDEO_BYTES)
        } catch (_: BoundedFileCopy.TooLargeException) {
            throw VideoTooLargeException()
        }
    }

    private fun normalizeMimeType(mimeHint: String, value: String, probed: String?): String {
        val hinted = mimeHint.substringBefore(';').trim().lowercase()
        if (hinted.startsWith("video/")) return hinted
        val probedMime = probed?.substringBefore(';')?.trim()?.lowercase()
        if (!probedMime.isNullOrBlank() && probedMime.startsWith("video/")) return probedMime
        return mimeTypeForName(value.substringBefore('?').substringBefore('#')) ?: "video/mp4"
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()

    private fun querySize(context: Context, uri: Uri): Long? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
        }
    }.getOrNull()

    private fun resolveStagingDirectory(context: Context): File? {
        val candidates = listOfNotNull(
            runCatching { File(context.filesDir, STAGED_ATTACHMENT_DIR) }.getOrNull(),
            runCatching { File(context.cacheDir, STAGED_ATTACHMENT_DIR) }.getOrNull(),
        )
        return candidates.firstOrNull { dir ->
            (dir.isDirectory || dir.mkdirs()) && dir.canWrite()
        }
    }

    private fun cleanupStale(directory: File) {
        val cutoff = System.currentTimeMillis() - STALE_STAGED_ATTACHMENT_AGE_MILLIS
        runCatching {
            directory.listFiles().orEmpty()
                .filter { it.isFile && it.lastModified() < cutoff }
                .forEach { it.delete() }
        }
    }
}
