package com.plenara.app

import com.plenara.app.agent.DeckSnapshot
import com.plenara.app.agent.DeckUndoCodec
import com.plenara.app.agent.UndoStack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeckUndoTest {

    @Test
    fun pushUndoRedoRoundTrip() {
        val stack = UndoStack<String>()
        assertFalse(stack.canUndo)
        assertFalse(stack.canRedo)
        assertNull(stack.undo("now"))
        assertNull(stack.redo("now"))

        stack.push("v1")
        stack.push("v2")
        assertTrue(stack.canUndo)
        assertEquals(2, stack.undoDepth)
        assertEquals("v2", stack.peekUndo())

        assertEquals("v2", stack.undo("v3"))
        assertTrue(stack.canRedo)
        assertEquals("v3", stack.peekRedo())
        assertEquals("v1", stack.undo("v2"))
        assertFalse(stack.canUndo)
        assertNull(stack.undo("v1"))

        assertEquals("v2", stack.redo("v1"))
        assertEquals("v3", stack.redo("v2"))
        assertFalse(stack.canRedo)
        assertEquals(2, stack.undoDepth)
    }

    @Test
    fun newEditClearsRedo() {
        val stack = UndoStack<String>()
        stack.push("v1")
        assertEquals("v1", stack.undo("v2"))
        assertTrue(stack.canRedo)
        stack.push("v1-edited")
        assertFalse(stack.canRedo)
        assertNull(stack.redo("anything"))
        assertEquals("v1-edited", stack.peekUndo())
    }

    @Test
    fun capacityDropsOldest() {
        val stack = UndoStack<Int>(capacity = 3)
        for (i in 1..5) stack.push(i)
        assertEquals(3, stack.undoDepth)
        assertEquals(listOf(3, 4, 5), stack.undoSnapshots)
        // Undoing past capacity also caps the redo side.
        assertEquals(5, stack.undo(6))
        assertEquals(4, stack.undo(5))
        assertEquals(3, stack.undo(4))
        assertEquals(listOf(6, 5, 4), stack.redoSnapshots)
    }

    @Test
    fun defaultCapacityIsThirty() {
        val stack = UndoStack<Int>()
        for (i in 1..40) stack.push(i)
        assertEquals(30, stack.undoDepth)
        assertEquals(11, stack.undoSnapshots.first())
    }

    @Test
    fun restoreCapsAndKeepsOrder() {
        val stack = UndoStack<Int>(capacity = 2)
        stack.restore(undo = listOf(1, 2, 3), redo = listOf(4, 5, 6))
        assertEquals(listOf(2, 3), stack.undoSnapshots)
        assertEquals(listOf(5, 6), stack.redoSnapshots)
        assertEquals(3, stack.undo(7))
        assertEquals(7, stack.redo(3))
    }

    private fun snapshot(label: String, pages: String) = DeckSnapshot(
        title = "讲义《测试》",
        status = "ready",
        outlineJson = "[{\"title\":\"第一节\",\"goal\":\"目标:含冒号\"}]",
        pagesJson = pages,
        label = label,
        atEpochMs = 123456789L,
    )

    @Test
    fun codecRoundTripsHostileContent() {
        val stack = UndoStack<DeckSnapshot>()
        // Newlines, colons, digits and the header text inside fields
        // must survive the length-prefixed encoding verbatim.
        stack.push(
            snapshot(
                "重排页面",
                "[{\"body\":\"第一行\\n12:34 PLENARA-DECK-UNDO-1\\n\"}]",
            ),
        )
        stack.push(snapshot("删除第 2 页", "[]"))
        assertEquals(
            "删除第 2 页",
            stack.undo(snapshot("删除第 2 页", "[{\"title\":\"x\"}]"))
                ?.label,
        )
        val decoded = DeckUndoCodec.decode(DeckUndoCodec.encode(stack))
        assertEquals(stack.undoSnapshots, decoded.undoSnapshots)
        assertEquals(stack.redoSnapshots, decoded.redoSnapshots)
        assertEquals("重排页面", decoded.peekUndo()?.label)
        assertEquals(123456789L, decoded.peekUndo()?.atEpochMs)
    }

    @Test
    fun codecToleratesCorruptHistory() {
        assertFalse(DeckUndoCodec.decode(null).canUndo)
        assertFalse(DeckUndoCodec.decode("").canUndo)
        assertFalse(DeckUndoCodec.decode("garbage").canUndo)
        assertFalse(
            DeckUndoCodec.decode("PLENARA-DECK-UNDO-1\n99\n").canUndo,
        )
        assertFalse(
            DeckUndoCodec.decode("PLENARA-DECK-UNDO-1\n1\n5:ab").canUndo,
        )
        assertFalse(
            DeckUndoCodec.decode("PLENARA-DECK-UNDO-1\nx\n").canUndo,
        )
    }

    @Test
    fun trimToCharsDropsOldestFirstKeepsOne() {
        val big = "x".repeat(1_000)
        val stack = UndoStack<DeckSnapshot>()
        repeat(5) { stack.push(snapshot("编辑$it", big)) }
        val trimmed = DeckUndoCodec.trimToChars(stack, maxChars = 2_500)
        assertTrue(trimmed)
        assertTrue(DeckUndoCodec.encode(stack).length <= 2_500)
        // Newest survives, oldest dropped.
        assertEquals("编辑4", stack.peekUndo()?.label)

        // A single oversized snapshot is kept whole.
        val single = UndoStack<DeckSnapshot>()
        single.push(snapshot("大编辑", "y".repeat(10_000)))
        DeckUndoCodec.trimToChars(single, maxChars = 100)
        assertEquals(1, single.undoDepth)
        assertEquals("大编辑", single.peekUndo()?.label)
    }

    @Test
    fun emptyStackEncodesToDecodableEmpty() {
        val decoded = DeckUndoCodec.decode(
            DeckUndoCodec.encode(UndoStack()),
        )
        assertFalse(decoded.canUndo)
        assertFalse(decoded.canRedo)
    }
}
