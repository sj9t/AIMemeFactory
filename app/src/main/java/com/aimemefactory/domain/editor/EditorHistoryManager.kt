package com.aimemefactory.domain.editor

import com.aimemefactory.domain.model.MemeDocument

/**
 * Bounded immutable undo/redo stack for [MemeDocument] editing operations.
 *
 * Designed as pure Kotlin so gesture coalescing and history limits can be
 * thoroughly unit tested without Android dependencies.
 */
class EditorHistoryManager(
    initialDocument: MemeDocument,
    private val maxHistorySize: Int = DEFAULT_MAX_HISTORY,
) {
    data class Snapshot(
        val document: MemeDocument,
        val label: String,
    )

    private val stack = ArrayDeque<Snapshot>()
    private var cursor = 0

    init {
        require(maxHistorySize >= 2) { "maxHistorySize must be at least 2" }
        stack.addLast(Snapshot(initialDocument, "Initial"))
    }

    val current: MemeDocument
        get() = stack[cursor].document

    val currentLabel: String
        get() = stack[cursor].label

    val canUndo: Boolean
        get() = cursor > 0

    val canRedo: Boolean
        get() = cursor < stack.lastIndex

    val historyCount: Int
        get() = stack.size

    /**
     * Resets the entire stack when loading a different project or restoring a saved revision.
     */
    fun reset(document: MemeDocument, label: String = "Loaded") {
        stack.clear()
        stack.addLast(Snapshot(document, label))
        cursor = 0
    }

    /**
     * Pushes a new [document] snapshot, discarding any redo branch ahead of [cursor].
     * Duplicate consecutive documents are ignored so no-op gestures do not pollute history.
     */
    fun push(document: MemeDocument, label: String): Boolean {
        if (document == current) return false
        while (stack.lastIndex > cursor) {
            stack.removeLast()
        }
        stack.addLast(Snapshot(document, label))
        if (stack.size > maxHistorySize) {
            stack.removeFirst()
        }
        cursor = stack.lastIndex
        return true
    }

    fun undo(): MemeDocument? {
        if (!canUndo) return null
        cursor--
        return current
    }

    fun redo(): MemeDocument? {
        if (!canRedo) return null
        cursor++
        return current
    }

    companion object {
        const val DEFAULT_MAX_HISTORY = 100
    }
}
