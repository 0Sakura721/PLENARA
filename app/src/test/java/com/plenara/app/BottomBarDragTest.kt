package com.plenara.app

import com.plenara.app.ui.bottomBarTabIndexForOffset
import com.plenara.app.ui.clampBottomBarOffset
import org.junit.Assert.assertEquals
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
}
