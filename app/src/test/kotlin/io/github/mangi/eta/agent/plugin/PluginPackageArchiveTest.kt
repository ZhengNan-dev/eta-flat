package io.github.mangi.eta.agent.plugin.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File

class PluginPackageArchiveTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun unpacksSingleTopWrapperDirectoryAndPreservesFiles() {
        val bytes = PluginPackageArchive.packBytes(
            mapOf(
                "my-plugin/manifest.json" to """{"schema_version":1,"id":"com.eta.t1","name":"T1"}""".toByteArray(),
                "my-plugin/main.js" to "Eta.log('hi');".toByteArray(),
                "my-plugin/resources/a.txt" to "ok".toByteArray(),
            ),
        )
        val outDir = tempFolder.newFolder("out")
        PluginPackageArchive.unpackToDirectory(ByteArrayInputStream(bytes), outDir)

        assertTrue(File(outDir, "manifest.json").isFile)
        assertTrue(File(outDir, "main.js").isFile)
        assertEquals("ok", File(outDir, "resources/a.txt").readText())
    }

    @Test
    fun unpacksPackageWithMoreThanOldEntryLimit() {
        // 旧上限 200 会误杀带资源的真实插件包；250 条目应正常解包。
        val entries = buildMap {
            put("manifest.json", """{"schema_version":1,"id":"com.eta.big","name":"Big"}""".toByteArray())
            repeat(250) { index -> put("resources/file-$index.txt", "x".toByteArray()) }
        }
        val outDir = tempFolder.newFolder("big-out")
        PluginPackageArchive.unpackToDirectory(
            ByteArrayInputStream(PluginPackageArchive.packBytes(entries)),
            outDir,
        )
        assertTrue(File(outDir, "manifest.json").isFile)
        assertEquals(250, File(outDir, "resources").listFiles()?.size)
    }

    @Test
    fun rejectsPackageOverEntryLimitWithCountAndLimitInMessage() {
        val entries = buildMap {
            put("manifest.json", "{}".toByteArray())
            repeat(PluginPackageArchive.MAX_ENTRY_COUNT) { index ->
                put("resources/file-$index.txt", "x".toByteArray())
            }
        }
        val outDir = tempFolder.newFolder("over-out")
        val error = runCatching {
            PluginPackageArchive.unpackToDirectory(
                ByteArrayInputStream(PluginPackageArchive.packBytes(entries)),
                outDir,
            )
        }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        val message = error?.message.orEmpty()
        // 文案须含实际读到的条目数（上限+1）与上限本身。
        assertTrue(message.contains("${PluginPackageArchive.MAX_ENTRY_COUNT + 1}"))
        assertTrue(message.contains("${PluginPackageArchive.MAX_ENTRY_COUNT}"))
    }

    @Test(expected = SecurityException::class)
    fun rejectsZipSlipTraversalEntry() {
        val baos = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(java.util.zip.ZipEntry("../../evil.js"))
            zos.write("alert(1)".toByteArray())
            zos.closeEntry()
        }
        val outDir = tempFolder.newFolder("evil")
        PluginPackageArchive.unpackToDirectory(ByteArrayInputStream(baos.toByteArray()), outDir)
    }

    @Test
    fun unpacksGzipTarPackageWithWrapperDirectory() {
        val bytes = gzipTar(
            listOf(
                "package/manifest.json" to """{"schema_version":1,"id":"com.eta.t2","name":"T2"}""",
                "package/main.js" to "Eta.log('tgz');",
            ),
        )
        val outDir = tempFolder.newFolder("tgz-out")
        PluginPackageArchive.unpackToDirectory(ByteArrayInputStream(bytes), outDir)

        assertTrue(File(outDir, "manifest.json").isFile)
        assertEquals("Eta.log('tgz');", File(outDir, "main.js").readText())
    }

    @Test(expected = SecurityException::class)
    fun rejectsTarSlipTraversalEntry() {
        val bytes = gzipTar(listOf("../../evil.js" to "alert(1)"))
        val outDir = tempFolder.newFolder("tgz-evil")
        PluginPackageArchive.unpackToDirectory(ByteArrayInputStream(bytes), outDir)
    }

    /** 构造最小 ustar + gzip 字节流，模拟 npm .tgz。 */
    private fun gzipTar(entries: List<Pair<String, String>>): ByteArray {
        val tar = java.io.ByteArrayOutputStream()
        entries.forEach { (name, content) ->
            val data = content.toByteArray(Charsets.UTF_8)
            val header = ByteArray(512)
            fun put(offset: Int, text: String) {
                val bytes = text.toByteArray(Charsets.UTF_8)
                bytes.copyInto(header, offset, 0, minOf(bytes.size, 512 - offset))
            }
            put(0, name)
            put(100, "0000644\u0000")
            put(124, data.size.toString(8).padStart(11, '0') + "\u0000")
            put(136, "00000000000\u0000")
            header[156] = '0'.code.toByte()
            put(257, "ustar\u0000")
            // 校验和：先填空格再求和
            for (i in 148 until 156) header[i] = ' '.code.toByte()
            val checksum = header.sumOf { it.toInt() and 0xff }
            put(148, checksum.toString(8).padStart(6, '0') + "\u0000 ")
            tar.write(header)
            tar.write(data)
            val padding = (512 - data.size % 512) % 512
            tar.write(ByteArray(padding))
        }
        tar.write(ByteArray(1024))
        val gz = java.io.ByteArrayOutputStream()
        java.util.zip.GZIPOutputStream(gz).use { it.write(tar.toByteArray()) }
        return gz.toByteArray()
    }
}
