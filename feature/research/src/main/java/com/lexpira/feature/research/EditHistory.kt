package com.lexpira.feature.research

/**
 * Simple, bounded local undo/redo for plain-text note editing.
 *
 * The stack stores text snapshots (one per committed edit), capped at [limit]
 * entries so long editing sessions cannot grow memory without bound. Recording a
 * new edit clears the redo branch — standard editor semantics. This is a purely
 * local history for the editor's text buffer; it is intentionally NOT the
 * cross-device/history system of the annotation layer.
 */
class EditHistory(private val limit: Int = MAX_ENTRIES) {

    private val undoStack = ArrayDeque<String>()
    private val redoStack = ArrayDeque<String>()

    /** True when an undo is available. */
    val canUndo: Boolean get() = undoStack.isNotEmpty()

    /** True when a redo is available. */
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    /** Number of stored undo steps (test/diagnostics aid). */
    val undoDepth: Int get() = undoStack.size

    /**
     * Records the text as it was BEFORE an edit. Duplicate consecutive snapshots
     * are ignored. Clears the redo branch.
     */
    fun recordEdit(previous: String) {
        if (undoStack.lastOrNull() == previous) return
        undoStack.addLast(previous)
        while (undoStack.size > limit) undoStack.removeFirst()
        redoStack.clear()
    }

    /**
     * Pops the most recent snapshot off the undo stack and returns the text to
     * restore, or null when there is nothing to undo. [current] becomes the redo
     * tip.
     */
    fun undo(current: String): String? {
        val previous = undoStack.removeLastOrNull() ?: return null
        redoStack.addLast(current)
        return previous
    }

    /**
     * Pops the redo stack and returns the text to restore, or null when there is
     * nothing to redo. [current] becomes the undo tip.
     */
    fun redo(current: String): String? {
        val next = redoStack.removeLastOrNull() ?: return null
        undoStack.addLast(current)
        return next
    }

    /** Drops all history. */
    fun clear() {
        undoStack.clear()
        redoStack.clear()
    }

    companion object {
        /** Upper bound on stored snapshots. */
        const val MAX_ENTRIES: Int = 50
    }
}