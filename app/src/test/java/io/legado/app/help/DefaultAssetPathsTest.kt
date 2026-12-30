package io.legado.app.help

import android.app.Application
import io.legado.app.data.entities.BookSource
import io.legado.app.data.entities.HttpTTS
import io.legado.app.utils.GSON
import io.legado.app.utils.fromJsonObject
import io.legado.app.web.utils.AssetsWeb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import splitties.init.injectAsAppCtx

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class DefaultAssetPathsTest {
    @Before
    fun setUp() {
        RuntimeEnvironment.getApplication().injectAsAppCtx()
    }

    @Test
    fun retiredVoicesMatchOnlyOriginalPresets() {
        val assets = RuntimeEnvironment.getApplication().assets
        val presets = assets.open("defaultData/retiredHttpTTS.json").bufferedReader().use {
            HttpTTS.fromJsonArray(it.readText()).getOrThrow()
        }
        assertTrue(presets.isNotEmpty())
        for (preset in presets) {
            assertTrue(DefaultData.isRetiredHttpTts(preset.copy(lastUpdateTime = 1)))
            val restored = GSON.fromJsonObject<HttpTTS>(GSON.toJson(preset)).getOrThrow()
            assertTrue(DefaultData.isRetiredHttpTts(restored))
            assertTrue(!DefaultData.isRetiredHttpTts(preset.copy(speed = 8)))
            assertTrue(!DefaultData.isRetiredHttpTts(preset.copy(url = "https://example.org/custom")))
            assertTrue(!DefaultData.isRetiredHttpTts(preset.copy(id = 42)))
        }
    }

    @Test
    fun upgrade34ReplacesOnlyTheOriginalPlayerScript() {
        val source = DefaultData.bookSources.single { it.bookSourceUrl == "https://www.ximalaya.com" }
        val rule = requireNotNull(source.ruleContent)
        val current = requireNotNull(rule.content)
        assertTrue("java.lang.reflect" !in current)
        val original = current.substringBefore("  var utf8 =") + """
            |  var jBytes = java.lang.reflect.Array.newInstance(java.lang.Byte.TYPE, dataLen);
            |  for (var m = 0; m < dataLen; m++) {
            |    jBytes[m] = java.lang.Byte.valueOf(buf[m] > 127 ? (buf[m] - 256) : buf[m]);
            |  }
            |  var realUrl = String(new java.lang.String(jBytes, 'UTF-8'))""".trimMargin() +
            current.substringAfter("var realUrl = decodeURIComponent(utf8)")
        val old = source.copy(
            enabled = false, loginUrl = "https://example.org/login",
            ruleContent = rule.copy(content = original, subContent = "custom")
        )
        val upgraded = DefaultData.upgradeBundledAudioSource(old)
        assertEquals(current, upgraded.ruleContent?.content)
        assertEquals("custom", upgraded.ruleContent?.subContent)
        assertEquals(old.loginUrl, upgraded.loginUrl)
        assertTrue(!upgraded.enabled)
        assertTrue(DefaultData.upgradeBundledAudioSource(upgraded) === upgraded)
        val edited = old.copy(ruleContent = rule.copy(content = original + "// custom"))
        assertTrue(DefaultData.upgradeBundledAudioSource(edited) === edited)
    }

    @Test
    fun legacyAudioUpgradePreservesUserEditsAndIsIdempotent() {
        val json = """{"bookSourceUrl": "https://www.ximalaya.com", "lastUpdateTime": 1798521952618, "ruleToc": {"chapterList": "$.tracks.list", "chapterName": "title", "chapterUrl": "playPathAacv224||playPathAacv164||playUrl64||playUrl32", "nextTocUrl": "@js:\nvar prefix = String(baseUrl).split(\"1/200\")[0];\nvar list = [];\nvar maxP = Math.min(30, JSON.parse(String(result)).tracks.maxPageId || 1);\nfor (var i = 2; i <= maxP; ++i) {\n  list.push(String(prefix + i + \"/200\"));\n}\nlist"}, "ruleContent": {"content": "@js:baseUrl"}}"""
        val old = GSON.fromJsonObject<BookSource>(json).getOrThrow()
            .copy(enabled = false, bookSourceGroup = "我的分组")
        val upgraded = DefaultData.upgradeBundledAudioSource(old)
        assertTrue(!upgraded.enabled)
        assertEquals("我的分组", upgraded.bookSourceGroup)
        assertTrue(!upgraded.ruleContent?.subContent.isNullOrBlank())
        assertTrue(DefaultData.upgradeBundledAudioSource(upgraded) === upgraded)
        val edited = old.copy(loginUrl = "https://example.org/login")
        assertTrue(DefaultData.upgradeBundledAudioSource(edited) === edited)
    }

    @Test
    fun bundledDefaultsLoadWithoutHostFilesystemSeparators() {
        assertTrue(DefaultData.readConfigs.isNotEmpty())
        assertTrue(DefaultData.txtTocRules.isNotEmpty())
        assertTrue(DefaultData.themeConfigs.isNotEmpty())
        assertTrue(DefaultData.rssSources.isNotEmpty())
        assertNotNull(DefaultData.coverRule)
        assertTrue(DefaultData.dictRules.isNotEmpty())
        assertTrue(DefaultData.bookSources.isNotEmpty())
        assertTrue(DefaultData.replaceRules.isNotEmpty())
        assertTrue(DefaultData.keyboardAssists.isNotEmpty())
        assertTrue(DirectLinkUpload.defaultRules.isNotEmpty())
    }

    @Test
    fun webAssetsAcceptBothRelativeAndRequestPaths() {
        val assets = AssetsWeb("defaultData")
        val expected = RuntimeEnvironment.getApplication().assets
            .open("defaultData/keyboardAssists.json").bufferedReader().use { it.readText() }
        for (path in listOf("keyboardAssists.json", "/keyboardAssists.json", "//keyboardAssists.json")) {
            val actual = assets.getInputStream(path)?.bufferedReader()?.use { it.readText() }
            assertEquals(path, expected, actual)
        }
        assertNull(assets.getInputStream("missing.json"))
    }
}
