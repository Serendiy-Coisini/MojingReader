package io.legado.app.ui.book.audio

import com.google.gson.JsonParser
import io.legado.app.help.config.ReadBookConfig
import io.legado.app.data.repository.migrateLegacyStyle
import io.legado.app.help.readaloud.playback.EdgeNeuralTtsClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AudioTranscriptAndEdgeTtsTest {

    @Test
    fun migrateOnlyIntactBundledTypography() {
        val defaults = ReadBookConfig.Config()
        val old = defaults.copy(textFont = "方正盛世楷书.ttf", lineSpacingExtra = 18, paragraphSpacing = 20)
        assertEquals(defaults, migrateLegacyStyle(old))
        for (custom in listOf(old.copy(textFont = "custom.ttf"), old.copy(paragraphIndent = ""),
            old.copy(lineSpacingExtra = 12), old.copy(paragraphSpacing = 8), defaults)) {
            assertTrue(custom === migrateLegacyStyle(custom))
        }
    }

    @Test
    fun parseAudioLyricsSupportsXimalayaTimedJsonTranscript() {
        val json = """
            [
              {"end": 17568, "start": 464, "text": "欢迎收听多人有声剧《蛊真人》。"},
              {"end": 23100, "start": 17600, "text": "第一章 方源重生"}
            ]
        """.trimIndent()
        val lines = parseAudioLyrics(json)
        assertEquals(2, lines.size)
        assertEquals(464, lines[0].timestampMs)
        assertEquals("欢迎收听多人有声剧《蛊真人》。", lines[0].text)
        assertTrue(lines[0].seekable)
        assertEquals(17600, lines[1].timestampMs)
        assertTrue(lines[1].seekable)
    }

    @Test
    fun parseAudioLyricsSupportsStandardLrcAndPlainHtmlTranscript() {
        val lrc = "[00:01.50]第一句\n[01:02.05]第二句"
        val lrcLines = parseAudioLyrics(lrc)
        assertEquals(2, lrcLines.size)
        assertEquals(1500, lrcLines[0].timestampMs)
        assertTrue(lrcLines[0].seekable)
        assertEquals(62050, lrcLines[1].timestampMs)

        val html = "<p>　　青茅山，春雨绵绵。</p><br/><p>方源静立窗前 &amp; 凝望远方。</p>"
        val plainLines = parseAudioLyrics(html)
        assertEquals(2, plainLines.size)
        assertEquals("青茅山，春雨绵绵。", plainLines[0].text)
        assertFalse(plainLines[0].seekable)
        assertEquals(-1, plainLines[0].timestampMs)
        assertEquals("方源静立窗前 & 凝望远方。", plainLines[1].text)
        assertFalse(plainLines[1].seekable)
    }

    @Test
    fun edgeNeuralTtsSpecAndSsmlEscapingAreValid() {
        val spec = EdgeNeuralTtsClient.parseEdgeSpec("edge://zh-CN-XiaoxiaoNeural", speed = 5)
        assertEquals("zh-CN-XiaoxiaoNeural", spec.voiceName)
        assertEquals("zh-CN", spec.xmlLang)
        assertEquals("+0%", spec.rate)
        assertEquals("+0Hz", spec.pitch)

        val hkSpec = EdgeNeuralTtsClient.parseEdgeSpec("edge://zh-HK-HiuMaanNeural", speed = 7)
        assertEquals("zh-HK", hkSpec.xmlLang)
        assertEquals("+16%", hkSpec.rate)

        val gec = EdgeNeuralTtsClient.generateSecMsGec(1798560000L)
        assertEquals(64, gec.length)
        assertTrue(gec.all { it in '0'..'9' || it in 'A'..'F' })

        val escaped = EdgeNeuralTtsClient.sanitizeSsmlText("“A & B <C> 'D'”\u0000")
        assertEquals("“A &amp; B &lt;C&gt; &apos;D&apos;”", escaped)
    }

    @Test
    fun defaultDataAssetsAndTypographyDefaultsMatchRequirements() {
        val defaults = ReadBookConfig.Config()
        assertEquals("", defaults.textFont)
        assertEquals("　　", defaults.paragraphIndent)
        assertEquals(15, defaults.lineSpacingExtra)
        assertEquals(15, defaults.paragraphSpacing)

        val assetsDir = locateAssetsDir()
        assertFalse("方正盛世楷书应改为云端下载，不应继续打包在 assets/font", File(assetsDir, "font/方正盛世楷书.ttf").exists())

        val readConfigs = JsonParser.parseString(File(assetsDir, "defaultData/readConfig.json").readText()).asJsonArray
        assertTrue(readConfigs.size() >= 5)
        readConfigs.forEach { elem ->
            val obj = elem.asJsonObject
            assertEquals("", obj.get("textFont").asString)
            assertEquals("　　", obj.get("paragraphIndent").asString)
            assertEquals(15, obj.get("lineSpacingExtra").asInt)
            assertEquals(15, obj.get("paragraphSpacing").asInt)
        }

        val httpTts = JsonParser.parseString(File(assetsDir, "defaultData/httpTTS.json").readText()).asJsonArray
        assertTrue(httpTts.size() >= 6)
        assertTrue(httpTts.any { it.asJsonObject.get("url").asString.startsWith("edge://") })
        assertFalse(httpTts.any { it.asJsonObject.get("url").asString.contains("translate.googleapis.com") })

        val bookSources = JsonParser.parseString(File(assetsDir, "defaultData/bookSources.json").readText()).asJsonArray
        val ximalaya = bookSources.first().asJsonObject
        assertEquals("https://www.ximalaya.com", ximalaya.get("bookSourceUrl").asString)
        assertTrue(ximalaya.getAsJsonObject("ruleContent").has("subContent"))
    }

    private fun locateAssetsDir(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, "app/src/main/assets")
            if (candidate.isDirectory) return candidate
            dir = dir.parentFile
        }
        error("无法定位 app/src/main/assets")
    }
}
