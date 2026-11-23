package com.lexpira.core.ink

/**
 * Command-based undo/redo over the in-memory stroke store. Bounded memory
 * ([maxEntries]); a divergent edit clears the redo stack. Completed document content
 * survives independently through the repository — history is session-scoped.
 */
interface InkStrokeStore {
    fun strokesForPage(pageIndex: Int): List<InkStroke>
    fun allStrokes(): List<InkStroke>
    fun stroke(id: String): InkStroke?
    fun add(stroke: InkStroke)
    fun remove(strokeId: String)
    fun replace(stroke: InkStroke)
}

class InMemoryInkStrokeStore : InkStrokeStore {
    private val strokes = LinkedHashMap<String, InkStroke>()

    override fun strokesForPage(pageIndex: Int): List<InkStroke> =
        strokes.values.filter { it.pageIndex == pageIndex }.sortedBy { it.zOrder }

    override fun allStrokes(): List<InkStroke> = strokes.values.sortedBy { it.zOrder }

    override fun stroke(id: String): InkStroke? = strokes[id]

    override fun add(stroke: InkStroke) {
        strokes[stroke.id] = stroke
    }

    override fun remove(strokeId: String) {
        strokes.remove(strokeId)
    }

    override fun replace(stroke: InkStroke) {
        strokes[stroke.id] = stroke
    }
}

sealed interface InkCommand {
    fun apply(store: InkStrokeStore)
    fun revert(store: InkStrokeStore)
    /** Ids touched, for repository syncing. */
    val affectedStrokeIds: Set<String>

    data class AddStroke(val stroke: InkStroke) : InkCommand {
        override fun apply(store: InkStrokeStore) = store.add(stroke)
        override fun revert(store: InkStrokeStore) = store.remove(stroke.id)
        override val affectedStrokeIds: Set<String> = setOf(stroke.id)
    }

    data class EraseStroke(val stroke: InkStroke) : InkCommand {
        override fun apply(store: InkStrokeStore) = store.remove(stroke.id)
        override fun revert(store: InkStrokeStore) = store.add(stroke)
        override val affectedStrokeIds: Set<String> = setOf(stroke.id)
    }

    data class MoveStrokes(val before: List<InkStroke>, val dx: Float, val dy: Float, val updatedAt: Long) : InkCommand {
        private val after = before.map { it.translated(dx, dy, updatedAt) }
        override fun apply(store: InkStrokeStore) = after.forEach { store.replace(it) }
        override fun revert(store: InkStrokeStore) = before.forEach { store.replace(it) }
        override val affectedStrokeIds: Set<String> = before.map { it.id }.toSet()
    }

    data class TransformStrokes(
        val before: List<InkStroke>,
        val scale: Float,
        val dx: Float,
        val dy: Float,
        val updatedAt: Long,
    ) : InkCommand {
        private val after = before.map { it.transformed(scale, dx, dy, updatedAt) }
        override fun apply(store: InkStrokeStore) = after.forEach { store.replace(it) }
        override fun revert(store: InkStrokeStore) = before.forEach { store.replace(it) }
        override val affectedStrokeIds: Set<String> = before.map { it.id }.toSet()
    }

    data class RotateStrokes(
        val before: List<InkStroke>,
        val angleRadians: Float,
        val pivotX: Float,
        val pivotY: Float,
        val updatedAt: Long,
    ) : InkCommand {
        private val after = before.map { it.rotated(angleRadians, pivotX, pivotY, updatedAt) }
        override fun apply(store: InkStrokeStore) = after.forEach { store.replace(it) }
        override fun revert(store: InkStrokeStore) = before.forEach { store.replace(it) }
        override val affectedStrokeIds: Set<String> = before.map { it.id }.toSet()
    }

    /** Executes multiple commands atomically as a single undo/redo history step (e.g. partial stroke erasure). */
    data class Composite(
        val commands: List<InkCommand>,
    ) : InkCommand {
        override fun apply(store: InkStrokeStore) {
            for (cmd in commands) cmd.apply(store)
        }

        override fun revert(store: InkStrokeStore) {
            for (i in commands.lastIndex downTo 0) commands[i].revert(store)
        }

        override val affectedStrokeIds: Set<String> =
            commands.flatMapTo(LinkedHashSet()) { it.affectedStrokeIds }
    }

    data class ChangeStrokeStyle(
        val before: List<InkStroke>,
        val newStyle: InkStrokeStyle,
        val updatedAt: Long,
    ) : InkCommand {
        private val after = before.map { it.withStyle(newStyle, updatedAt) }
        override fun apply(store: InkStrokeStore) = after.forEach { store.replace(it) }
        override fun revert(store: InkStrokeStore) = before.forEach { store.replace(it) }
        override val affectedStrokeIds: Set<String> = before.map { it.id }.toSet()
    }

    /**
     * Updates styles per stroke so mixed selections (e.g. ballpoint + highlighter) keep each
     * stroke's individual opacity, thickness, and pressure sensitivity.
     */
    data class ChangeStrokeStyles(
        val before: List<InkStroke>,
        val after: List<InkStroke>,
    ) : InkCommand {
        init {
            require(before.size == after.size) { "before and after lists must have equal size" }
        }

        override fun apply(store: InkStrokeStore) = after.forEach { store.replace(it) }
        override fun revert(store: InkStrokeStore) = before.forEach { store.replace(it) }
        override val affectedStrokeIds: Set<String> = before.map { it.id }.toSet()
    }

    data class DeleteSelection(val strokes: List<InkStroke>) : InkCommand {
        override fun apply(store: InkStrokeStore) = strokes.forEach { store.remove(it.id) }
        override fun revert(store: InkStrokeStore) = strokes.forEach { store.add(it) }
        override val affectedStrokeIds: Set<String> = strokes.map { it.id }.toSet()
    }

    data class DuplicateSelection(val copies: List<InkStroke>) : InkCommand {
        override fun apply(store: InkStrokeStore) = copies.forEach { store.add(it) }
        override fun revert(store: InkStrokeStore) = copies.forEach { store.remove(it.id) }
        override val affectedStrokeIds: Set<String> = copies.map { it.id }.toSet()
    }
}

class InkHistoryManager(
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
) {
    private val undoStack = ArrayDeque<InkCommand>()
    private val redoStack = ArrayDeque<InkCommand>()

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
    val undoCount: Int get() = undoStack.size

    /** Applies the command and records it. Returns the ids to persist. */
    fun execute(command: InkCommand, store: InkStrokeStore): Set<String> {
        command.apply(store)
        undoStack.addLast(command)
        while (undoStack.size > maxEntries) undoStack.removeFirst()
        redoStack.clear() // divergent edit invalidates redo
        return command.affectedStrokeIds
    }

    fun undo(store: InkStrokeStore): Set<String>? {
        val command = undoStack.removeLastOrNull() ?: return null
        command.revert(store)
        redoStack.addLast(command)
        return command.affectedStrokeIds
    }

    fun redo(store: InkStrokeStore): Set<String>? {
        val command = redoStack.removeLastOrNull() ?: return null
        command.apply(store)
        undoStack.addLast(command)
        return command.affectedStrokeIds
    }

    fun clear() {
        undoStack.clear()
        redoStack.clear()
    }

    companion object {
        const val DEFAULT_MAX_ENTRIES = 100
    }
}