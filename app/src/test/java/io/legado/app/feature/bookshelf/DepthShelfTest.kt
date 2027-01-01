package io.legado.app.feature.bookshelf

import org.junit.Assert.assertEquals
import org.junit.Test

class DepthShelfTest {
    @Test fun firstVisitAndRemovalStayInBounds() {
        assertEquals(0, initialShelfFocus(-1, 1))
        assertEquals(5, initialShelfFocus(-1, 1000))
        assertEquals(2, initialShelfFocus(9, 3))
        assertEquals(0, initialShelfFocus(0, 100))
    }

    @Test fun finiteEdgesAndFlingLimit() {
        for (count in listOf(1, 2, 10, 1000)) {
            assertEquals(0, snapShelfIndex(0.0, 400f, count))
            assertEquals(count - 1, snapShelfIndex(count - 1.0, -400f, count))
        }
        assertEquals(505, snapShelfIndex(500.0, -200f, 1000))
        assertEquals(495, snapShelfIndex(500.0, 200f, 1000))
    }

    @Test fun slowReleaseSnapsToNearestBook() {
        assertEquals(3, snapShelfIndex(3.49, 0f, 12))
        assertEquals(4, snapShelfIndex(3.51, 0f, 12))
    }
}
