package com.plenara.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * v0.19 legacy bugs B: composer draft store race rules (draft
 * lifted to the ViewModel, keyed by session incl. the uncreated
 * session) and COGNARA/PLENARA export-import compatibility.
 */
class ComposerDraftStoreTest {

    @Test
    fun draftsAreKeyedPerSessionIncludingNew() {
        val store = ComposerDraftStore()
        assertNull(store.get(null))
        assertNull(store.get(1L))
        store.update(null, "新会话草稿")
        store.update(1L, "会话一草稿")
        store.update(2L, "会话二草稿")
        assertEquals("新会话草稿", store.get(null))
        assertEquals("会话一草稿", store.get(1L))
        assertEquals("会话二草稿", store.get(2L))
        // Editing one never bleeds into another.
        store.update(1L, "改过的")
        assertEquals("新会话草稿", store.get(null))
        assertEquals("会话二草稿", store.get(2L))
    }

    @Test
    fun seedNeverOverwritesEditedOrPresentDraft() {
        val store = ComposerDraftStore()
        // Restore race: typing lands before the stale DB row seeds.
        store.update(1L, "刚打的字")
        assertFalse(store.seed(1L, "旧的 DB 草稿"))
        assertEquals("刚打的字", store.get(1L))
        // First seed wins; later emissions cannot clobber.
        assertTrue(store.seed(2L, "DB 草稿"))
        assertFalse(store.seed(2L, "更旧的"))
        assertEquals("DB 草稿", store.get(2L))
        // Even after clearing, an edited key stays edited.
        store.clear(1L)
        assertFalse(store.seed(1L, "旧的 DB 草稿"))
        assertEquals("", store.get(1L))
    }

    @Test
    fun seedAllFillsOnlyAbsentKeys() {
        val store = ComposerDraftStore()
        store.update(1L, "本地最新")
        store.seedAll(mapOf(1L to "DB 旧", 2L to "DB 二", 3L to ""))
        assertEquals("本地最新", store.get(1L))
        assertEquals("DB 二", store.get(2L))
        assertEquals("", store.get(3L))
    }

    @Test
    fun clearIfMatchesProtectsUnrelatedAndPostSendText() {
        val store = ComposerDraftStore()
        store.update(1L, "还没发完的草稿")
        // Programmatic send of other text must not erase the draft.
        assertFalse(store.clearIfMatches(1L, "追问建议"))
        assertEquals("还没发完的草稿", store.get(1L))
        // The sent text itself clears (trim-insensitive).
        assertTrue(store.clearIfMatches(1L, " 还没发完的草稿 "))
        assertEquals("", store.get(1L))
        // Unknown key: nothing to clear.
        assertFalse(store.clearIfMatches(99L, "x"))
    }

    @Test
    fun claimNewSessionMovesPostSendTyping() {
        val store = ComposerDraftStore()
        store.update(null, "发送后新打的")
        assertEquals("发送后新打的", store.claimNewSession(5L))
        assertEquals("发送后新打的", store.get(5L))
        assertEquals("", store.get(null))
    }

    @Test
    fun claimNewSessionKeepsBothWhenSessionHasOwnDraft() {
        val store = ComposerDraftStore()
        store.update(null, "未建会话草稿")
        store.update(5L, "已有会话草稿")
        // No bleed either way: composer shows the session's own.
        assertEquals("已有会话草稿", store.claimNewSession(5L))
        assertEquals("未建会话草稿", store.get(null))
        assertEquals("已有会话草稿", store.get(5L))
    }

    @Test
    fun claimNewSessionWithBlankNewDraftShowsSessionDraft() {
        val store = ComposerDraftStore()
        store.seed(5L, "会话草稿")
        assertEquals("会话草稿", store.claimNewSession(5L))
        assertEquals("", store.get(null))
        // Nothing anywhere: blank, not a crash.
        assertEquals("", ComposerDraftStore().claimNewSession(9L))
    }

    @Test
    fun resetDropsEverythingAndAllowsReseed() {
        val store = ComposerDraftStore()
        store.update(null, "a")
        store.update(1L, "b")
        store.reset()
        assertNull(store.get(null))
        assertNull(store.get(1L))
        // Import path: imported rows may seed again after reset.
        assertTrue(store.seed(1L, "导入的草稿"))
        assertEquals("导入的草稿", store.get(1L))
    }

    @Test
    fun updateReportsChangeForDebounceScheduling() {
        val store = ComposerDraftStore()
        assertTrue(store.update(1L, "x"))
        assertFalse(store.update(1L, "x"))
        assertTrue(store.update(1L, "y"))
    }
}

@RunWith(RobolectricTestRunner::class)
class ExportAppValidationTest {

    @Test
    fun cognaraExportAccepted() {
        validatePlenaraExport(
            JSONObject("""{"app":"COGNARA","sessions":[],"messages":[]}"""),
        )
    }

    @Test
    fun legacyPlenaraExportStillAccepted() {
        validatePlenaraExport(
            JSONObject("""{"app":"PLENARA","sessions":[],"messages":[]}"""),
        )
    }

    @Test
    fun foreignOrIncompleteStillRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            validatePlenaraExport(
                JSONObject("""{"app":"OTHER","sessions":[],"messages":[]}"""),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            validatePlenaraExport(JSONObject("""{"app":"COGNARA"}"""))
        }
        assertThrows(IllegalArgumentException::class.java) {
            validatePlenaraExport(JSONObject("{}"))
        }
    }
}
