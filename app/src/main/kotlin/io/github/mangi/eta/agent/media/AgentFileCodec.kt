package io.github.mangi.eta.agent.media

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import android.webkit.MimeTypeMap
import io.github.mangi.eta.agent.device.BoundedFileCopy
import io.github.mangi.eta.agent.model.provider.AgentModelClient
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.core.safeLogType
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

/**
 * 用户文件附件摄入层：视频、音频与普通文件整文件流式暂存到私有目录，
 * 发送时由 Runtime 物化为 `data:<mime>;base64,...` 多模态内容真实上传，
 * 不再只把本地路径写进提示词。所有文件同一条链路，不按模型分流。
 */
internal object AgentFileCodec {
    const val MAX_FILE_BYTES: Long = 32L * 1024L * 1024L
    private const val STAGED_ATTACHMENT_DIR = "agent-attachments/files"
    private const val STALE_STAGED_ATTACHMENT_AGE_MILLIS = 72L * 60L * 60L * 1_000L

    // 1x1 透明 PNG，仅作音频/普通文件待发送条的占位预览，不进入模型请求与持久历史。
    private const val PLACEHOLDER_PREVIEW =
        "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8Xw8AAwMCAO+ip1sAAAAASUVORK5CYII="

    internal sealed interface StageResult {
        data class Success(
            val file: AgentModelClient.ModelImage,
            val previewDataUrl: String,
        ) : StageResult
        data object InsufficientStorage : StageResult
        data object TooLarge : StageResult
        data object InvalidFile : StageResult
    }

    private val EXTRA_MIME_TYPES = mapOf(
        "md" to "text/markdown",
        "markdown" to "text/markdown",
        "kt" to "text/x-kotlin",
        "kts" to "text/x-kotlin",
        "py" to "text/x-python",
        "js" to "text/javascript",
        "ts" to "text/typescript",
        "json" to "application/json",
        "xml" to "application/xml",
        "csv" to "text/csv",
        "log" to "text/plain",
        "mkv" to "video/x-matroska",
        "flv" to "video/x-flv",
        "wmv" to "video/x-ms-wmv",
        "opus" to "audio/opus",
        "flac" to "audio/flac",
        "m4a" to "audio/mp4",
        "apk" to "application/vnd.android.package-archive",
        "zip" to "application/zip",
        "rar" to "application/vnd.rar",
        "7z" to "application/x-7z-compressed",
        "tar" to "application/x-tar",
        "gz" to "application/gzip",
        "pdf" to "application/pdf",
        "doc" to "application/msword",
        "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "xls" to "application/vnd.ms-excel",
        "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "ppt" to "application/vnd.ms-powerpoint",
        "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
    )

    fun mimeTypeForName(name: String): String? {
        val extension = name.substringAfterLast('.', "").lowercase()
        if (extension.isBlank()) return null
        return EXTRA_MIME_TYPES[extension]
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
    }

    /** 内容类型是否为图片；图片走原有图片链路，其余全部走文件真实上传。 */
    fun isImageReference(context: Context, value: String, intentMimeType: String? = null): Boolean {
        if (intentMimeType?.startsWith("image/", ignoreCase = true) == true) return true
        val uri = runCatching { Uri.parse(value.trim()) }.getOrNull()
        if (uri?.scheme == "content") {
            val type = runCatching { context.contentResolver.getType(uri) }.getOrNull()
            if (!type.isNullOrBlank() && type != "*/*" && type != "application/octet-stream") {
                return type.startsWith("image/", ignoreCase = true)
            }
            val displayName = queryDisplayName(context, uri)
            if (displayName != null) {
                return mimeTypeForName(displayName)?.startsWith("image/") == true
            }
        }
        val path = (uri?.path ?: value).substringBefore('?').substringBefore('#')
        return mimeTypeForName(path)?.startsWith("image/") == true
    }

    fun stageAttachment(context: Context, value: String, source: String): StageResult {
        val trimmed = value.trim()
        if (trimmed.isBlank()) return StageResult.InvalidFile
        val appContext = context.applicationContext
        val stagingDirectory = resolveStagingDirectory(appContext) ?: return StageResult.InvalidFile
        cleanupStale(stagingDirectory)
        val stagedFile = File(stagingDirectory, "att-${UUID.randomUUID()}.file")
        var completed = false
        return try {
            val staged = copyToStagedFile(appContext, trimmed, stagedFile, stagingDirectory)
                ?: return StageResult.InvalidFile
            val size = stagedFile.length()
            when {
                size <= 0L -> return StageResult.InvalidFile
                size > MAX_FILE_BYTES -> return StageResult.TooLarge
            }
            val mimeType = normalizeMimeType(staged.mimeHint, staged.displayName)
            completed = true
            StageResult.Success(
                file = AgentModelClient.ModelImage(
                    reference = stagedFile.absolutePath,
                    mimeType = mimeType,
                    bytes = size.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                    source = source,
                    filename = staged.displayName.ifBlank { "attachment" },
                ),
                previewDataUrl = if (mimeType.startsWith("video/")) {
                    videoPreview(stagedFile) ?: PLACEHOLDER_PREVIEW
                } else {
                    PLACEHOLDER_PREVIEW
                },
            )
        } catch (_: FileTooLargeException) {
            StageResult.TooLarge
        } catch (_: BoundedFileCopy.InsufficientStorageException) {
            StageResult.InsufficientStorage
        } catch (error: Exception) {
            AndroidAgentLogger.warn("stageFile failed: type=${error.safeLogType()}")
            StageResult.InvalidFile
        } finally {
            if (!completed) stagedFile.delete()
        }
    }

    private data class Staged(val mimeHint: String, val displayName: String)

    private fun copyToStagedFile(
        context: Context,
        value: String,
        stagedFile: File,
        stagingDirectory: File,
    ): Staged? {
        val uri = Uri.parse(value)
        return when (uri.scheme) {
            "content" -> {
                val declared = querySize(context, uri)
                if (declared != null && declared > MAX_FILE_BYTES) throw FileTooLargeException()
                val input = context.contentResolver.openInputStream(uri) ?: return null
                input.use { source ->
                    stagedFile.outputStream().use { output ->
                        copyLimited(source, output, stagingDirectory, declared)
                    }
                }
                Staged(
                    mimeHint = runCatching { context.contentResolver.getType(uri) }.getOrNull().orEmpty(),
                    displayName = queryDisplayName(context, uri).orEmpty(),
                )
            }
            "file" -> copyLocalFile(uri.path?.let(::File), stagedFile, stagingDirectory)
            else -> copyLocalFile(File(value), stagedFile, stagingDirectory)
        }
    }

    private class FileTooLargeException : Exception()

    private fun copyLocalFile(file: File?, stagedFile: File, stagingDirectory: File): Staged? {
        if (file == null || !file.isFile) return null
        if (file.length() > MAX_FILE_BYTES) throw FileTooLargeException()
        file.inputStream().use { input ->
            stagedFile.outputStream().use { output ->
                copyLimited(input, output, stagingDirectory, file.length())
            }
        }
        return Staged(mimeHint = "", displayName = file.name)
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
            BoundedFileCopy.copy(input, output, MAX_FILE_BYTES)
        } catch (_: BoundedFileCopy.TooLargeException) {
            throw FileTooLargeException()
        }
    }

    private fun normalizeMimeType(mimeHint: String, displayName: String): String {
        val hinted = mimeHint.substringBefore(';').trim().lowercase()
        if (hinted.isNotBlank() && hinted != "*/*" && hinted != "application/octet-stream") {
            return hinted
        }
        return mimeTypeForName(displayName) ?: "application/octet-stream"
    }

    private fun videoPreview(file: File): String? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val frame = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: return null
            val maxSide = 512
            val longest = maxOf(frame.width, frame.height)
            val scaled = if (longest > maxSide) {
                Bitmap.createScaledBitmap(
                    frame,
                    (frame.width * maxSide.toFloat() / longest).toInt().coerceAtLeast(1),
                    (frame.height * maxSide.toFloat() / longest).toInt().coerceAtLeast(1),
                    true,
                )
            } else {
                frame
            }
            try {
                val output = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, 82, output)
                "data:image/jpeg;base64," + Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
            } finally {
                if (scaled !== frame) scaled.recycle()
                frame.recycle()
            }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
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
