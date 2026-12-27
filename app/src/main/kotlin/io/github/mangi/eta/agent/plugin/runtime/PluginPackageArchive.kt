package io.github.mangi.eta.agent.plugin.runtime

import io.github.mangi.eta.agent.plugin.model.PluginManifestParser
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.PushbackInputStream
import java.util.zip.GZIPInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * `.etaplugin` / `.zip` / `.tgz`（gzip+tar，npm/dsh 包形态）安全解包与打包工具。
 *
 * 严格限制压缩包体积、解压总字节数、文件总数与相对路径安全，防止 Zip Slip / Zip Bomb。
 * 格式按魔数识别，不依赖文件扩展名。
 */
internal object PluginPackageArchive {
    const val MAX_ARCHIVE_BYTES = 32L * 1024L * 1024L
    const val MAX_UNPACKED_BYTES = 128L * 1024L * 1024L

    /**
     * 条目数上限：真实插件包（带资源/依赖文件）常超过旧上限 200，放宽到 2000；
     * 防爆主要靠压缩包体积、解压总大小、单文件大小三道字节上限，条目数只兜底
     * 海量小文件刷爆文件系统，2000 仍在安全范围内。
     */
    const val MAX_ENTRY_COUNT = 2000
    private const val MAX_SINGLE_FILE_BYTES = 16L * 1024L * 1024L

    fun unpackToDirectory(input: InputStream, targetDir: File) {
        if (targetDir.exists()) {
            targetDir.deleteRecursively()
        }
        targetDir.mkdirs()

        val rootCanonical = targetDir.canonicalFile
        val rootPrefix = rootCanonical.path.let { if (it.endsWith(File.separator)) it else it + File.separator }
        val seenEntries = mutableSetOf<String>()
        var totalEntries = 0
        var totalBytes = 0L

        val boundedInput = BoundedInputStream(input, MAX_ARCHIVE_BYTES)
        val sniffed = PushbackInputStream(boundedInput, 2)
        val magic = ByteArray(2)
        val magicRead = sniffed.read(magic)
        if (magicRead > 0) sniffed.unread(magic, 0, magicRead)
        val isGzip = magicRead == 2 &&
            magic[0] == 0x1f.toByte() && magic[1] == 0x8b.toByte()
        if (isGzip) {
            unpackTar(GZIPInputStream(sniffed), rootCanonical, rootPrefix)
            unwrapSingleTopDirectoryIfNeeded(rootCanonical)
            return
        }
        ZipInputStream(sniffed).use { zis ->
            val buffer = ByteArray(8192)
            while (true) {
                val entry = zis.nextEntry ?: break
                totalEntries++
                if (totalEntries > MAX_ENTRY_COUNT) {
                    throw IllegalArgumentException(
                        "插件压缩包条目数超过上限：已读到 $totalEntries 条，上限 $MAX_ENTRY_COUNT 条，未安装。" +
                        "请精简插件包（删除无关文件/依赖）后重试。",
                    )
                }
                val rawName = entry.name.replace('\\', '/').trim('/')
                if (rawName.isEmpty()) {
                    zis.closeEntry()
                    continue
                }
                if (!PluginManifestParser.isSafeRelativePath(rawName)) {
                    throw SecurityException("插件包包含非法路径: ${entry.name}")
                }
                if (!seenEntries.add(rawName.lowercase())) {
                    throw IllegalArgumentException("插件包存在重复条目: $rawName")
                }

                val dest = File(rootCanonical, rawName).canonicalFile
                if (!dest.path.startsWith(rootPrefix)) {
                    throw SecurityException("插件包路径逃逸: ${entry.name}")
                }

                if (entry.isDirectory) {
                    dest.mkdirs()
                } else {
                    dest.parentFile?.mkdirs()
                    var entryBytes = 0L
                    dest.outputStream().use { out ->
                        while (true) {
                            val read = zis.read(buffer)
                            if (read <= 0) break
                            entryBytes += read
                            totalBytes += read
                            if (entryBytes > MAX_SINGLE_FILE_BYTES) {
                                throw IllegalArgumentException(
                                    "插件包单文件超过上限：$rawName 已达 ${entryBytes / (1024 * 1024)} MiB，" +
                                    "上限 ${MAX_SINGLE_FILE_BYTES / (1024 * 1024)} MiB，未安装。",
                                )
                            }
                            if (totalBytes > MAX_UNPACKED_BYTES) {
                                throw IllegalArgumentException(
                                    "插件包解压总大小超过上限：已解压 ${totalBytes / (1024 * 1024)} MiB，" +
                                    "上限 ${MAX_UNPACKED_BYTES / (1024 * 1024)} MiB，未安装。",
                                )
                            }
                            out.write(buffer, 0, read)
                        }
                    }
                }
                zis.closeEntry()
            }
        }
        // 自动识别并提升单层包裹目录（如 my-plugin/manifest.json）
        unwrapSingleTopDirectoryIfNeeded(rootCanonical)
    }

    /**
     * ustar/pax/GNU 长名 tar 解包（.tgz 内容），限制与路径安全规则与 zip 路径一致。
     * 只落普通文件与目录；符号链接/设备等条目直接跳过（不跟随、不创建）。
     */
    private fun unpackTar(input: InputStream, rootCanonical: File, rootPrefix: String) {
        val seenEntries = mutableSetOf<String>()
        var totalEntries = 0
        var totalBytes = 0L
        var pendingLongName: String? = null
        var pendingPaxPath: String? = null
        val header = ByteArray(512)
        val buffer = ByteArray(8192)
        input.use { stream ->
            while (true) {
                if (!readFully(stream, header)) break
                if (header.all { it == 0.toByte() }) break
                val name = pendingPaxPath ?: pendingLongName ?: tarName(header)
                pendingLongName = null
                pendingPaxPath = null
                val size = tarSize(header)
                val type = header[156].toInt().toChar()
                val paddedSize = ((size + 511) / 512) * 512

                when (type) {
                    'L' -> { // GNU 长文件名，内容是下一条目的名字
                        pendingLongName = readTarText(stream, size, paddedSize)
                        continue
                    }
                    'x', 'g' -> { // pax 扩展头，取 path= 覆盖
                        val text = readTarText(stream, size, paddedSize)
                        if (type == 'x') pendingPaxPath = parsePaxPath(text)
                        continue
                    }
                }

                totalEntries++
                if (totalEntries > MAX_ENTRY_COUNT) {
                    throw IllegalArgumentException(
                        "插件压缩包条目数超过上限：已读到 $totalEntries 条，上限 $MAX_ENTRY_COUNT 条，未安装。" +
                        "请精简插件包（删除无关文件/依赖）后重试。",
                    )
                }
                val rawName = name.replace('\\', '/').trim('/')
                val isDirectory = type == '5' || rawName.endsWith("/")
                if (rawName.isEmpty() || rawName == ".") {
                    skipFully(stream, paddedSize, buffer)
                    continue
                }
                if (!PluginManifestParser.isSafeRelativePath(rawName)) {
                    throw SecurityException("插件包包含非法路径: $name")
                }
                if (!seenEntries.add(rawName.lowercase())) {
                    skipFully(stream, paddedSize, buffer)
                    continue
                }
                val dest = File(rootCanonical, rawName).canonicalFile
                if (!dest.path.startsWith(rootPrefix)) {
                    throw SecurityException("插件包路径逃逸: $name")
                }
                when {
                    isDirectory -> {
                        dest.mkdirs()
                        skipFully(stream, paddedSize, buffer)
                    }
                    type == '0' || type == '\u0000' -> {
                        if (size > MAX_SINGLE_FILE_BYTES) {
                            throw IllegalArgumentException(
                                "插件包单文件超过上限：$rawName 为 ${size / (1024 * 1024)} MiB，" +
                                "上限 ${MAX_SINGLE_FILE_BYTES / (1024 * 1024)} MiB，未安装。",
                            )
                        }
                        totalBytes += size
                        if (totalBytes > MAX_UNPACKED_BYTES) {
                            throw IllegalArgumentException(
                                "插件包解压总大小超过上限：已累计 ${totalBytes / (1024 * 1024)} MiB，" +
                                "上限 ${MAX_UNPACKED_BYTES / (1024 * 1024)} MiB，未安装。",
                            )
                        }
                        dest.parentFile?.mkdirs()
                        dest.outputStream().use { out ->
                            var remaining = size
                            while (remaining > 0) {
                                val read = stream.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                                if (read <= 0) throw IllegalArgumentException("插件包已损坏：tar 条目 $rawName 提前结束")
                                out.write(buffer, 0, read)
                                remaining -= read
                            }
                        }
                        skipFully(stream, paddedSize - size, buffer)
                    }
                    else -> skipFully(stream, paddedSize, buffer)
                }
            }
        }
    }

    private fun tarName(header: ByteArray): String {
        val name = tarString(header, 0, 100)
        val prefix = tarString(header, 345, 155)
        return if (prefix.isNotEmpty()) "$prefix/$name" else name
    }

    private fun tarString(header: ByteArray, offset: Int, length: Int): String {
        var end = offset
        val limit = offset + length
        while (end < limit && header[end] != 0.toByte()) end++
        return String(header, offset, end - offset, Charsets.UTF_8).trim()
    }

    private fun tarSize(header: ByteArray): Long {
        // base-256 编码（高位为 1）用于超大文件；插件包场景直接按数值解。
        if (header[124].toInt() and 0x80 != 0) {
            var value = (header[124].toInt() and 0x7f).toLong()
            for (i in 125 until 136) {
                value = (value shl 8) or (header[i].toInt() and 0xff).toLong()
            }
            return value
        }
        val text = tarString(header, 124, 12).trim()
        if (text.isEmpty()) return 0L
        return text.toLongOrNull(8)
            ?: throw IllegalArgumentException("插件包已损坏：tar 条目大小字段非法")
    }

    private fun parsePaxPath(text: String): String? {
        // pax 记录格式："<长度> <key>=<value>\n"
        var index = 0
        while (index < text.length) {
            val space = text.indexOf(' ', index)
            if (space < 0) break
            val recordLength = text.substring(index, space).toIntOrNull() ?: break
            if (recordLength <= 0 || index + recordLength > text.length) break
            val record = text.substring(space + 1, index + recordLength).trimEnd('\n')
            if (record.startsWith("path=")) return record.removePrefix("path=").trim()
            index += recordLength
        }
        return null
    }

    private fun readTarText(stream: InputStream, size: Long, paddedSize: Long): String {
        require(size in 0..(1024L * 1024L)) { "插件包已损坏：tar 扩展头过大" }
        val bytes = ByteArray(size.toInt())
        var offset = 0
        while (offset < bytes.size) {
            val read = stream.read(bytes, offset, bytes.size - offset)
            if (read <= 0) throw IllegalArgumentException("插件包已损坏：tar 扩展头提前结束")
            offset += read
        }
        val buffer = ByteArray(512)
        skipFully(stream, paddedSize - size, buffer)
        return String(bytes, Charsets.UTF_8).trimEnd('\u0000', '\n').trim()
    }

    private fun readFully(stream: InputStream, target: ByteArray): Boolean {
        var offset = 0
        while (offset < target.size) {
            val read = stream.read(target, offset, target.size - offset)
            if (read < 0) return offset > 0 && throwTruncated()
            offset += read
        }
        return true
    }

    private fun throwTruncated(): Nothing =
        throw IllegalArgumentException("插件包已损坏：tar 头不完整")

    private fun skipFully(stream: InputStream, bytes: Long, buffer: ByteArray) {
        var remaining = bytes
        while (remaining > 0) {
            val read = stream.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            if (read <= 0) throw IllegalArgumentException("插件包已损坏：tar 数据提前结束")
            remaining -= read
        }
    }

    private fun unwrapSingleTopDirectoryIfNeeded(rootDir: File) {
        if (File(rootDir, "manifest.json").isFile) return
        val children = rootDir.listFiles()?.toList().orEmpty()
        if (children.size != 1 || !children.first().isDirectory) return
        val inner = children.first()
        if (!File(inner, "manifest.json").isFile) return
        inner.listFiles()?.forEach { child ->
            val target = File(rootDir, child.name)
            if (!child.renameTo(target)) {
                child.copyRecursively(target, overwrite = true)
                child.deleteRecursively()
            }
        }
        inner.deleteRecursively()
    }

    fun packDirectory(sourceDir: File, outputArchive: File) {
        val rootCanonical = sourceDir.canonicalFile
        require(rootCanonical.isDirectory) { "插件源目录不存在: ${sourceDir.path}" }
        val manifestFile = File(rootCanonical, "manifest.json")
        require(manifestFile.isFile) { "缺少 manifest.json" }

        val files = collectSafeFiles(rootCanonical)
        outputArchive.parentFile?.mkdirs()
        ZipOutputStream(outputArchive.outputStream().buffered()).use { zos ->
            files.forEach { (relPath, file) ->
                val entry = ZipEntry(relPath)
                zos.putNextEntry(entry)
                file.inputStream().use { it.copyTo(zos) }
                zos.closeEntry()
            }
        }
    }

    fun packBytes(entries: Map<String, ByteArray>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            entries.forEach { (relPath, data) ->
                require(PluginManifestParser.isSafeRelativePath(relPath)) { "非法条目路径: $relPath" }
                zos.putNextEntry(ZipEntry(relPath))
                zos.write(data)
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }

    private fun collectSafeFiles(root: File): List<Pair<String, File>> {
        val out = mutableListOf<Pair<String, File>>()
        val rootPrefix = root.path.let { if (it.endsWith(File.separator)) it else it + File.separator }
        fun walk(dir: File) {
            dir.listFiles()?.sortedBy { it.name }?.forEach { file ->
                if (file.name.startsWith(".")) return@forEach
                val canonical = file.canonicalFile
                if (!canonical.path.startsWith(rootPrefix)) return@forEach
                if (canonical.isDirectory) {
                    walk(canonical)
                } else if (canonical.isFile) {
                    val rel = canonical.path.removePrefix(rootPrefix).replace(File.separatorChar, '/')
                    if (out.size >= MAX_ENTRY_COUNT) {
                        throw IllegalArgumentException(
                            "插件文件数量超过上限：已统计到第 ${out.size + 1} 个文件，" +
                            "上限 $MAX_ENTRY_COUNT 个，未打包。请精简插件目录后重试。",
                        )
                    }
                    out += rel to canonical
                }
            }
        }
        walk(root)
        return out
    }

    private class BoundedInputStream(
        private val delegate: InputStream,
        private val maxBytes: Long,
    ) : InputStream() {
        private var readSoFar = 0L

        override fun read(): Int {
            val b = delegate.read()
            if (b != -1) {
                readSoFar++
                if (readSoFar > maxBytes) {
                    throw IllegalArgumentException(
                        "插件压缩包超过体积上限：已读到 ${readSoFar / (1024 * 1024)} MiB，" +
                        "上限 ${MAX_ARCHIVE_BYTES / (1024 * 1024)} MiB，未安装。",
                    )
                }
            }
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = delegate.read(b, off, len)
            if (n > 0) {
                readSoFar += n
                if (readSoFar > maxBytes) {
                    throw IllegalArgumentException(
                        "插件压缩包超过体积上限：已读到 ${readSoFar / (1024 * 1024)} MiB，" +
                        "上限 ${MAX_ARCHIVE_BYTES / (1024 * 1024)} MiB，未安装。",
                    )
                }
            }
            return n
        }
    }
}
