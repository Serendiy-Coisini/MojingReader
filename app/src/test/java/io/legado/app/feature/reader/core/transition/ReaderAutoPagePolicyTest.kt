package io.legado.app.feature.reader.core.transition

import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderAutoPagePolicyTest {
    @Test
    fun `e ink uses discrete page changes while normal displays reveal progressively`() {
        assertEquals(ReaderAutoPageVisualMode.DISCRETE, ReaderAutoPagePolicy.visualMode(true))
        assertEquals(ReaderAutoPageVisualMode.PROGRESSIVE, ReaderAutoPagePolicy.visualMode(false))
        assertEquals(
            ReaderAutoPageVisualMode.PROGRESSIVE,
            ReaderAutoPagePolicy.visualMode(isEInkGlobalMode = true, transitionMode = ReaderTransitionMode.SCROLL),
        )
        assertEquals(
            ReaderAutoPageVisualMode.DISCRETE,
            ReaderAutoPagePolicy.visualMode(isEInkGlobalMode = true, transitionMode = ReaderTransitionMode.COVER),
        )
    }

    @Test
    fun `paged auto turn plays selected animation unless global eink or none`() {
        val animatedModes = listOf(
            ReaderTransitionMode.COVER,
            ReaderTransitionMode.SLIDE,
            ReaderTransitionMode.SIMULATION,
            ReaderTransitionMode.IOS_CURL,
            ReaderTransitionMode.GOOGLE_CURL,
            ReaderTransitionMode.PARALLAX,
            ReaderTransitionMode.FADE,
        )
        animatedModes.forEach { mode ->
            assertEquals("mode=$mode should animate", true, ReaderAutoPagePolicy.shouldAnimatePagedTurn(false, mode))
            assertEquals("mode=$mode in global eink should not animate", false, ReaderAutoPagePolicy.shouldAnimatePagedTurn(true, mode))
        }
        assertEquals(false, ReaderAutoPagePolicy.shouldAnimatePagedTurn(false, ReaderTransitionMode.NONE))
        assertEquals(false, ReaderAutoPagePolicy.shouldAnimatePagedTurn(false, ReaderTransitionMode.SCROLL))
    }

    @Test
    fun `page duration follows the supported legacy speed range`() {
        assertEquals(1_000L, ReaderAutoPagePolicy.pageDurationMillis(0))
        assertEquals(30_000L, ReaderAutoPagePolicy.pageDurationMillis(30))
        assertEquals(120_000L, ReaderAutoPagePolicy.pageDurationMillis(121))
    }

    @Test
    fun `reveal indicator occupies the pixel immediately above progress`() {
        assertEquals(0f, ReaderAutoPagePolicy.indicatorTopPx(0f, 800f), 0f)
        assertEquals(199f, ReaderAutoPagePolicy.indicatorTopPx(200f, 800f), 0f)
        assertEquals(799f, ReaderAutoPagePolicy.indicatorTopPx(900f, 800f), 0f)
    }
}
