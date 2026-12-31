package com.plenara.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.19.0 i18n chrome strings: zh/en share one data class, so key
 * completeness is structural; this guards non-blank values, equal
 * counts, real translation (not a copy) and language selection.
 */
class StringsTest {

    @Test
    fun zhAndEnHaveSameCountAndNoBlanks() {
        val zh = Strings.zh.values()
        val en = Strings.en.values()
        assertEquals(zh.size, en.size)
        assertTrue(zh.isNotEmpty())
        assertTrue(zh.all { it.isNotBlank() })
        assertTrue(en.all { it.isNotBlank() })
    }

    @Test
    fun englishIsActuallyTranslated() {
        assertEquals("COGNARA", Strings.zh.appName)
        assertEquals("COGNARA", Strings.en.appName)
        assertNotEquals(Strings.zh.tabCabin, Strings.en.tabCabin)
        assertNotEquals(Strings.zh.save, Strings.en.save)
        assertNotEquals(Strings.zh.catAppearance, Strings.en.catAppearance)
        assertNotEquals(Strings.zh.feedTitle, Strings.en.feedTitle)
        assertNotEquals(Strings.zh.goalsTitle, Strings.en.goalsTitle)
        // Most chrome strings differ; identical ones are brand/short
        // labels only, never the bulk of the table.
        val same = Strings.zh.values().zip(Strings.en.values())
            .count { (a, b) -> a == b }
        assertTrue(same <= 3)
    }

    @Test
    fun languageSelection() {
        assertEquals(Strings.en, Strings.of("en"))
        assertEquals(Strings.en, Strings.of(" EN "))
        assertEquals(Strings.zh, Strings.of("zh"))
        assertEquals(Strings.zh, Strings.of(""))
        assertEquals(Strings.zh, Strings.of("fr"))
    }
}
