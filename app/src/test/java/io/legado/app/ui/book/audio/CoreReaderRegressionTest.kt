package io.legado.app.ui.book.audio

import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookProgress
import io.legado.app.exception.NoStackTraceException
import io.legado.app.model.audioLoadErrorMessage
import io.legado.app.model.freeAudioUrl
import io.legado.app.model.webBook.optionalAudioTranscript
import io.legado.app.ui.book.read.sheet.fontDisplayLabel
import io.legado.app.ui.login.hasXimalayaSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreReaderRegressionTest {
    @Test fun fontLabelDecodesDocumentPathsWithoutTurningPlusIntoSpace() {
        assertEquals("方正+楷书", fontDisplayLabel(
            "content://docs/document/primary%3AFonts%2F%E6%96%B9%E6%AD%A3+%E6%A5%B7%E4%B9%A6.ttf"
        ))
        assertEquals("宋体", fontDisplayLabel("file:///app/%E5%AE%8B%E4%BD%93.ttf?rev=2"))
        assertEquals("A.B", fontDisplayLabel("D:\\Fonts\\A.B.otf"))
        assertEquals("100%", fontDisplayLabel("/data/100%.ttf"))
    }

    @Test fun autoSyncRechecksIdentityAgeAndLivePosition() {
        val book = Book(name = "甲", author = "乙", durChapterTime = 100)
        val cloud = BookProgress("甲", "乙", 5, 40, 200, "第六章")
        assertTrue(cloud.canAdvance(book, 4, 80, 10))
        assertTrue(cloud.canAdvance(book, 5, 39, 10))
        assertFalse(cloud.canAdvance(book, 5, 40, 10))
        assertFalse(cloud.canAdvance(book, 6, 0, 10))
        assertFalse(cloud.canAdvance(book, 4, 0, 5))
        assertFalse(cloud.copy(author = "丙").canAdvance(book, 4, 0, 10))
        assertFalse(cloud.copy(durChapterTime = 99).canAdvance(book, 4, 0, 10))
        assertFalse(cloud.copy(durChapterPos = -1).canAdvance(book, 4, 0, 10))
    }

    @Test fun optionalTranscriptDoesNotBlockOrBreakAudio() = runTest {
        assertNull(optionalAudioTranscript { error("transcript server offline") })
        assertNull(optionalAudioTranscript { delay(15_000); "late" })
        assertEquals("文稿", optionalAudioTranscript { "文稿" })
        val cancelled = runCatching { optionalAudioTranscript { throw CancellationException() } }
        assertTrue(cancelled.exceptionOrNull() is CancellationException)
    }

    @Test fun transcriptIgnoresErrorObjectsAndHandlesWrappedRows() {
        val json = """{"data":{"sentences":[{"start":120,"text":"甲"},{"start":"bad","text":"乙"}]}}"""
        val lines = parseAudioLyrics("\uFEFF$json")
        assertEquals(listOf("甲", "乙"), lines.map { it.text })
        assertEquals(120, lines.first().timestampMs)
        assertFalse(lines.last().seekable)
        listOf("[]", """{"ret":403,"msg":"unavailable"}""", "[{}]").forEach {
            assertTrue(parseAudioLyrics(it).isEmpty())
        }
    }

    @Test fun guestCookieCannotConfirmMobileLogin() {
        assertFalse(hasXimalayaSession("visitor=1; key=_token=abc"))
        assertFalse(hasXimalayaSession("visitor=1; 1_token="))
        assertFalse(hasXimalayaSession(null))
        assertTrue(hasXimalayaSession("visitor=1; 1_token=test=value"))
    }

    @Test fun deniedChapterDoesNotInterfereWithFreeLinksFromEitherCatalog() {
        val key = "https://www.ximalaya.com"
        val play = "https%3A%2F%2Fexample.org%2Fa.m4a%3Fa%3D1%26b%3D2"
        val legacy = "$key/revision/time?tid=123&play=$play"
        val tabs = "https://mobile.ximalaya.com/mobile-playpage/playpage/tabs/123/web?play=$play"
        val cause = NoStackTraceException("章节未授权")
        assertEquals("章节未授权", audioLoadErrorMessage(Exception("NativeJavaObject", cause)))
        assertNull(freeAudioUrl(key, tabs, true))
        val cdn = "https://audio.xmcdn.com/track.m4a"
        assertEquals(cdn, freeAudioUrl(key, cdn, false))
        assertNull(freeAudioUrl(key, cdn, true))
        for (url in listOf(legacy, tabs)) {
            assertEquals("https://example.org/a.m4a?a=1&b=2", freeAudioUrl(key, url, false))
        }
        assertNull(freeAudioUrl("https://example.org", tabs, false))
        assertNull(freeAudioUrl(key, legacy.replace(play, "file:///tmp/test"), false))
    }
}
