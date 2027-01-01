package io.legado.app.help

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 字体文件夹的两条来源：
 * - SAF 系统选择器：`content://` tree URI；
 * - 应用私有字体目录（「导入字体」写入）：`file://` 路径。
 *
 * 这里只覆盖不依赖 Android 运行时的文件目录扫描，即 `file://` 这条路径的核心：
 * 必须和 SAF 一样按 `.ttf/.otf`（不分大小写）过滤，并且在目录不可读时返回 null，
 * 让 UI 能提示“无法读取”而不是静默显示空列表。
 */
class FontLoaderTest {
    @Test
    fun presetsUsePinnedSourcesWithDistinctNames() {
        assertEquals(listOf("霞鹜文楷.ttf", "思源黑体.otf", "思源宋体.otf", "方正盛世楷书.ttf"),
            downloadableFontPresets.map { it.fileName })
        downloadableFontPresets.forEach { preset ->
            assertTrue(isFontFileName(preset.fileName))
            assertTrue(preset.sha256.matches(Regex("[a-f0-9]{64}")))
            assertTrue(preset.revision.matches(Regex("[a-f0-9]{40}")))
            assertTrue(preset.bytes > 100000)
            val urls = buildFontDownloadUrls(preset)
            assertTrue(urls.first().startsWith("https://raw.githubusercontent.com/"))
            assertTrue(urls.all { it.contains(preset.repository) && it.contains(preset.revision) && it.endsWith(preset.path) })
        }
    }

    @Test
    fun invalidDownloadsNeverReplaceTheInstalledFont() {
        val dir = tempFolder.newFolder()
        val file = File(dir, "test.ttf").apply { writeText("original") }
        val data = ByteArray(100001).apply { this[1] = 1 }
        val sha = java.security.MessageDigest.getInstance("SHA-256").digest(data)
            .joinToString("") { "%02x".format(it.toInt() and 255) }
        for (bad in listOf(data.copyOf(100000), data.copyOf(100002), data.clone().apply { this[80] = 1 })) {
            org.junit.Assert.assertThrows(IllegalStateException::class.java) {
                installPresetFont(file, bad.inputStream(), data.size.toLong(), sha)
            }
            assertEquals("original", file.readText())
            assertEquals(1, dir.listFiles()!!.size)
        }
        installPresetFont(file, data.inputStream(), data.size.toLong(), sha)
        org.junit.Assert.assertArrayEquals(data, file.readBytes())
    }


    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun isFontFileName_matchesTtfAndOtfIgnoringCase() {
        assertTrue(isFontFileName("regular.ttf"))
        assertTrue(isFontFileName("serif.OTF"))
        assertTrue(isFontFileName("字体.Ttf"))
        assertFalse(isFontFileName("readme.txt"))
        assertFalse(isFontFileName("font.ttf.zip"))
        assertFalse(isFontFileName("ttf"))
    }

    @Test
    fun listFontFilesInDir_keepsFontsOnly() {
        val dir = tempFolder.newFolder("fonts").apply {
            File(this, "regular.ttf").writeBytes(byteArrayOf(0, 1))
            File(this, "serif.OTF").writeBytes(byteArrayOf(0, 1))
            File(this, "readme.txt").writeBytes(byteArrayOf(0, 1))
            File(this, "sub").mkdirs()
        }

        val names = listFontFilesInDir(dir)!!.map { it.name }.sorted()

        assertEquals(listOf("regular.ttf", "serif.OTF"), names)
    }

    @Test
    fun listFontFilesInDir_returnsNullWhenNotDirectory() {
        val missing = File(tempFolder.root, "font_not_exists")

        assertNull("不存在的路径必须返回 null，宿主据此提示不可访问", listFontFilesInDir(missing))
        assertNull("普通文件也必须返回 null", listFontFilesInDir(File(tempFolder.root, "a.ttf").apply { writeBytes(byteArrayOf(0)) }))
    }
}
