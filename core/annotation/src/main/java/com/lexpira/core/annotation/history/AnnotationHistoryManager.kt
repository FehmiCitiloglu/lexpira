package com.lexpira.core.annotation.history

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Bounded undo/redo history for annotation commands (mirrors the ink history
 * conventions from Phase 2: redo is cleared on any divergent edit, capacity is
 * bounded, and only successfully executed commands enter history).
 */
class AnnotationHistoryManager(
    private val capacity: Int = DEFAULT_CAPACITY,
) {
    private val undoStack = ArrayDeque<AnnotationCommand>()
    private val redoStack = ArrayDeque<AnnotationCommand>()

    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    private val _canRedo = MutableStateFlow(false)
    val canRedo: StateFlow<Boolean> = _canRedo.asStateFlow()

    /**
     * Executes [command]; on success it becomes the newest undo entry and the redo
     * stack is cleared. On failure nothing enters history and the error propagates.
     */
    suspend fun perform(command: AnnotationCommand): Result<Unit> {
        val result = command.execute()
        if (result is com.lexpira.core.common.AppResult.Err) {
            return Result.failure(CommandFailedException(result.error.toString()))
        }
        undoStack.addLast(command)
        while (undoStack.size > capacity) undoStack.removeFirst()
        redoStack.clear()
        publish()
        return Result.success(Unit)
    }

    /** Undoes the newest command. Returns false when there is nothing to undo. */
    suspend fun undo(): Boolean {
        val command = undoStack.removeLastOrNull() ?: return false
        when (val result = command.undo()) {
            is com.lexpira.core.common.AppResult.Ok -> {
                redoStack.addLast(command)
                publish()
                return true
            }
            is com.lexpira.core.common.AppResult.Err -> {
                // Failed undo: put the command back so history reflects reality.
                undoStack.addLast(command)
                publish()
                return false
            }
        }
    }

    /** Redoes the most recently undone command. Returns false when stack empty. */
    suspend fun redo(): Boolean {
        val command = redoStack.removeLastOrNull() ?: return false
        when (val result = command.execute()) {
            is com.lexpira.core.common.AppResult.Ok -> {
                undoStack.addLast(command)
                publish()
                return true
            }
            is com.lexpira.core.common.AppResult.Err -> {
                redoStack.addLast(command)
                publish()
                return false
            }
        }
    }

    /** Clears both stacks (e.g. when the document session changes). */
    fun clear() {
        undoStack.clear()
        redoStack.clear()
        publish()
    }

    private fun publish() {
        _canUndo.value = undoStack.isNotEmpty()
        _canRedo.value = redoStack.isNotEmpty()
    }

    companion object {
        const val DEFAULT_CAPACITY = 50
    }
}

class CommandFailedException(message: String) : Exception(message)