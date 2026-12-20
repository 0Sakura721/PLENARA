package com.plenara.app

import com.plenara.app.ui.bottomBarScrubIndex
import com.plenara.app.ui.bottomBarTabIndexForOffset
import com.plenara.app.ui.clampBottomBarOffset
import com.plenara.app.ui.clampPageFloat
import com.plenara.app.ui.pageFloatIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BottomBarDragTest {
    @Test
    fun clampKeepsIndicatorInsideBar() {
        assertEquals(0f, clampBottomBarOffset(-50f, 100f, 4), 0.001f)
        assertEquals(150f, clampBottomBarOffset(150f, 100f, 4), 0.001f)
        assertEquals(300f, clampBottomBarOffset(999f, 100f, 4), 0.001f)
        assertEquals(0f, clampBottomBarOffset(10f, 0f, 4), 0.001f)
    }

    @Test
    fun nearestTabRoundsHalfUp() {
        assertEquals(0, bottomBarTabIndexForOffset(0f, 100f, 4))
        assertEquals(0, bottomBarTabIndexForOffset(49f, 100f, 4))
        assertEquals(1, bottomBarTabIndexForOffset(50f, 100f, 4))
        assertEquals(2, bottomBarTabIndexForOffset(240f, 100f, 4))
        assertEquals(3, bottomBarTabIndexForOffset(999f, 100f, 4))
        assertEquals(0, bottomBarTabIndexForOffset(-999f, 100f, 4))
        // Five-tab bar: 问老师 is the center tab (index 2).
        assertEquals(2, bottomBarTabIndexForOffset(200f, 100f, 5))
        assertEquals(400f, clampBottomBarOffset(999f, 100f, 5), 0.001f)
    }

    @Test
    fun liveScrubSelectsOnlyOnTabChange() {
        // Same tab: no re-select while sliding inside it.
        assertNull(bottomBarScrubIndex(0, 10f, 100f, 5))
        assertNull(bottomBarScrubIndex(0, 49f, 100f, 5))
        // Crossing the midpoint selects the next tab immediately.
        assertEquals(1, bottomBarScrubIndex(0, 50f, 100f, 5))
        assertEquals(2, bottomBarScrubIndex(1, 160f, 100f, 5))
        // Sliding back re-selects the previous tab.
        assertEquals(1, bottomBarScrubIndex(2, 140f, 100f, 5))
        // -1 (sources overlay): first movement always selects.
        assertEquals(0, bottomBarScrubIndex(-1, 0f, 100f, 5))
        // Degenerate geometry never selects.
        assertNull(bottomBarScrubIndex(0, 10f, 0f, 5))
    }

    @Test
    fun pagerFloatClampsAndRoundsToNearestTab() {
        // Continuous pager position (v0.15.2 interconnected swipe).
        assertEquals(0f, clampPageFloat(-1.2f, 5), 0.001f)
        assertEquals(2.3f, clampPageFloat(2.3f, 5), 0.001f)
        assertEquals(4f, clampPageFloat(9f, 5), 0.001f)
        assertEquals(0, pageFloatIndex(0.49f, 5))
        assertEquals(1, pageFloatIndex(0.5f, 5))
        assertEquals(2, pageFloatIndex(2.49f, 5))
        assertEquals(4, pageFloatIndex(99f, 5))
        assertEquals(0, pageFloatIndex(-99f, 5))
        assertEquals(0, pageFloatIndex(1f, 0))
    }
}
