package com.aimemefactory.domain.editor

import com.aimemefactory.domain.model.MemeDocument
import com.aimemefactory.domain.model.MemeLayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorHistoryManagerTest {

    private fun docWithText(text: String): MemeDocument = MemeDocument(
        layers = listOf(MemeLayer.TextLayer(id = "t1", text = text)),
    )

    @Test
    fun `push undo redo and branch truncation work as expected`() {
        val manager = EditorHistoryManager(docWithText("Step 0"))
        assertFalse(manager.canUndo)
        assertFalse(manager.canRedo)

        assertTrue(manager.push(docWithText("Step 1"), "Edit 1"))
        assertTrue(manager.push(docWithText("Step 2"), "Edit 2"))
        assertTrue(manager.canUndo)
        assertFalse(manager.canRedo)

        // Duplicate state is ignored
        assertFalse(manager.push(docWithText("Step 2"), "No-op"))

        val undone1 = manager.undo()
        assertEquals("Step 1", (undone1?.layers?.first() as MemeLayer.TextLayer).text)
        assertTrue(manager.canUndo)
        assertTrue(manager.canRedo)

        // Pushing after undo clears redo branch
        assertTrue(manager.push(docWithText("Branch 2"), "Branch"))
        assertFalse(manager.canRedo)
        assertNull(manager.redo())

        val backTo1 = manager.undo()
        assertEquals("Step 1", (backTo1?.layers?.first() as MemeLayer.TextLayer).text)
        val forward = manager.redo()
        assertEquals("Branch 2", (forward?.layers?.first() as MemeLayer.TextLayer).text)
    }

    @Test
    fun `default history retains at most 100 document states`() {
        val manager = EditorHistoryManager(docWithText("0"))
        for (i in 1..110) {
            manager.push(docWithText("$i"), "Step $i")
        }

        assertEquals(100, manager.historyCount)
        var undoSteps = 0
        while (manager.undo() != null) {
            undoSteps++
        }
        assertEquals(99, undoSteps)
        assertEquals("11", (manager.current.layers.first() as MemeLayer.TextLayer).text)
    }

    @Test
    fun `history respects maxHistorySize bound`() {
        val manager = EditorHistoryManager(docWithText("0"), maxHistorySize = 4)
        for (i in 1..6) {
            manager.push(docWithText("$i"), "Step $i")
        }
        assertEquals(4, manager.historyCount)

        var undoSteps = 0
        while (manager.undo() != null) {
            undoSteps++
        }
        assertEquals(3, undoSteps)
        assertEquals("3", (manager.current.layers.first() as MemeLayer.TextLayer).text)
    }
}
