package com.lexpira.core.input

/**
 * Primary 4-mode document workspace taxonomy (Phase 7.5 / Master Prompt §29).
 */
enum class WorkspaceDocumentMode {
    /** Pure distraction-free reading, hover dictionary, search, and research notes; no accidental edits. */
    READ,
    /** S Pen ink drawing, highlighter, eraser, lasso, text highlights, comments, margin notes. */
    ANNOTATE,
    /** FreeText boxes, user images/shapes, AcroForm editing, object selection/move/resize handles. */
    EDIT,
    /** Page Organizer grid: thumbnails, multi-select, reorder, rotate, delete, duplicate, insert, merge/split. */
    PAGES,
}

/**
 * Formal gesture state machine governing the 4-mode tablet workspace (Phase 7.5 / Master Prompt §30).
 *
 * Guarantees mutually exclusive states across reading, hover-button scrolling, text selection,
 * ink authoring, object dragging/resizing, form editing, page dragging, and save-in-progress.
 * Always resets cleanly on `ACTION_CANCEL` and palm rejection.
 */
class DocumentGestureStateMachine(
    initialMode: WorkspaceDocumentMode = WorkspaceDocumentMode.READ,
) {
    enum class State {
        READ_IDLE,
        HOVER_SCROLLING,
        TEXT_SELECTION,
        INK_DRAWING,
        OBJECT_SELECTED,
        OBJECT_DRAGGING,
        OBJECT_RESIZING,
        FORM_EDITING,
        PAGE_DRAGGING,
        SAVE_IN_PROGRESS,
    }

    sealed interface Event {
        data class ModeChanged(val mode: WorkspaceDocumentMode) : Event
        data object HoverScrollStarted : Event
        data object HoverScrollEnded : Event
        data object TextSelectionStarted : Event
        data object TextSelectionEnded : Event
        data object InkStrokeStarted : Event
        data object InkStrokeEnded : Event
        data class ObjectSelected(val objectId: String) : Event
        data object ObjectCleared : Event
        data object ObjectDragStarted : Event
        data object ObjectDragEnded : Event
        data object ObjectResizeStarted : Event
        data object ObjectResizeEnded : Event
        data object FormFieldFocused : Event
        data object FormFieldBlurred : Event
        data object PageDragStarted : Event
        data object PageDragEnded : Event
        data object SaveStarted : Event
        data object SaveFinished : Event
        data object Cancel : Event
        data object PalmRejected : Event
    }

    var mode: WorkspaceDocumentMode = initialMode
        private set

    var state: State = State.READ_IDLE
        private set

    var selectedObjectId: String? = null
        private set

    val isHoverDictionaryAllowed: Boolean
        get() = mode == WorkspaceDocumentMode.READ && state == State.READ_IDLE

    val isSaveBlockingEdits: Boolean
        get() = state == State.SAVE_IN_PROGRESS

    val allowsFingerScroll: Boolean
        get() = state != State.INK_DRAWING &&
            state != State.OBJECT_DRAGGING &&
            state != State.OBJECT_RESIZING &&
            state != State.PAGE_DRAGGING &&
            state != State.SAVE_IN_PROGRESS

    fun onEvent(event: Event): State {
        // Save-in-progress blocks all gesture mutations until SaveFinished.
        if (state == State.SAVE_IN_PROGRESS && event !is Event.SaveFinished) {
            return state
        }

        when (event) {
            is Event.SaveStarted -> {
                state = State.SAVE_IN_PROGRESS
            }
            is Event.SaveFinished -> {
                state = idleStateFor(mode)
            }
            is Event.ModeChanged -> {
                mode = event.mode
                if (mode != WorkspaceDocumentMode.EDIT) {
                    selectedObjectId = null
                }
                state = idleStateFor(mode)
            }
            is Event.Cancel,
            is Event.PalmRejected,
            -> {
                state = if (mode == WorkspaceDocumentMode.EDIT && selectedObjectId != null) {
                    State.OBJECT_SELECTED
                } else {
                    idleStateFor(mode)
                }
            }
            is Event.HoverScrollStarted -> {
                if (state == State.READ_IDLE || state == State.OBJECT_SELECTED) {
                    state = State.HOVER_SCROLLING
                }
            }
            is Event.HoverScrollEnded -> {
                if (state == State.HOVER_SCROLLING) {
                    state = if (mode == WorkspaceDocumentMode.EDIT && selectedObjectId != null) {
                        State.OBJECT_SELECTED
                    } else {
                        idleStateFor(mode)
                    }
                }
            }
            is Event.TextSelectionStarted -> {
                if (mode == WorkspaceDocumentMode.READ || mode == WorkspaceDocumentMode.ANNOTATE) {
                    state = State.TEXT_SELECTION
                }
            }
            is Event.TextSelectionEnded -> {
                if (state == State.TEXT_SELECTION) {
                    state = idleStateFor(mode)
                }
            }
            is Event.InkStrokeStarted -> {
                if (mode == WorkspaceDocumentMode.ANNOTATE) {
                    state = State.INK_DRAWING
                }
            }
            is Event.InkStrokeEnded -> {
                if (state == State.INK_DRAWING) {
                    state = idleStateFor(mode)
                }
            }
            is Event.ObjectSelected -> {
                if (mode == WorkspaceDocumentMode.EDIT) {
                    selectedObjectId = event.objectId
                    state = State.OBJECT_SELECTED
                }
            }
            is Event.ObjectCleared -> {
                selectedObjectId = null
                if (state == State.OBJECT_SELECTED || state == State.OBJECT_DRAGGING || state == State.OBJECT_RESIZING) {
                    state = State.READ_IDLE
                }
            }
            is Event.ObjectDragStarted -> {
                if (mode == WorkspaceDocumentMode.EDIT && state == State.OBJECT_SELECTED) {
                    state = State.OBJECT_DRAGGING
                }
            }
            is Event.ObjectDragEnded -> {
                if (state == State.OBJECT_DRAGGING) {
                    state = if (selectedObjectId != null) State.OBJECT_SELECTED else State.READ_IDLE
                }
            }
            is Event.ObjectResizeStarted -> {
                if (mode == WorkspaceDocumentMode.EDIT && state == State.OBJECT_SELECTED) {
                    state = State.OBJECT_RESIZING
                }
            }
            is Event.ObjectResizeEnded -> {
                if (state == State.OBJECT_RESIZING) {
                    state = if (selectedObjectId != null) State.OBJECT_SELECTED else State.READ_IDLE
                }
            }
            is Event.FormFieldFocused -> {
                if (mode == WorkspaceDocumentMode.EDIT) {
                    selectedObjectId = null
                    state = State.FORM_EDITING
                }
            }
            is Event.FormFieldBlurred -> {
                if (state == State.FORM_EDITING) {
                    state = State.READ_IDLE
                }
            }
            is Event.PageDragStarted -> {
                if (mode == WorkspaceDocumentMode.PAGES) {
                    state = State.PAGE_DRAGGING
                }
            }
            is Event.PageDragEnded -> {
                if (state == State.PAGE_DRAGGING) {
                    state = State.READ_IDLE
                }
            }
        }
        return state
    }

    private fun idleStateFor(targetMode: WorkspaceDocumentMode): State = when (targetMode) {
        WorkspaceDocumentMode.READ,
        WorkspaceDocumentMode.ANNOTATE,
        WorkspaceDocumentMode.EDIT,
        WorkspaceDocumentMode.PAGES,
        -> State.READ_IDLE
    }
}
