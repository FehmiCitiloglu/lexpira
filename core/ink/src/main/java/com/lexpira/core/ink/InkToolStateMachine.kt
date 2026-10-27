package com.lexpira.core.ink

/**
 * Formal gesture/tool state machine for the annotation surface.
 *
 * Explicit states and transitions — no scattered booleans. Read-mode hover behavior,
 * ink capture, eraser, lasso and transforms are mutually exclusive by construction.
 */
class InkToolStateMachine(
    initialMode: InkMode = InkMode.READ,
) {

    enum class InkMode { READ, WRITE, ERASE, LASSO }

    enum class State {
        READ_IDLE,
        READ_SCROLL,
        TEXT_SELECTION,
        HOVER_WORD,
        INK_READY,
        INK_DRAWING,
        INK_ERASING,
        LASSO_DRAWING,
        LASSO_SELECTED,
        INK_TRANSFORMING,
        POPUP_VISIBLE,
    }

    sealed interface Event {
        data class ModeChanged(val mode: InkMode) : Event
        data object PenDown : Event
        data object PenMove : Event
        data object PenUp : Event
        data object Cancel : Event
        data object FingerDown : Event
        data object FingerUp : Event
        data object HoverStart : Event
        data object HoverEnd : Event
        data object LassoClosed : Event
        data object TransformStarted : Event
        data object TransformEnded : Event
        data object PopupShown : Event
        data object PopupDismissed : Event
        data object TextSelectionStarted : Event
        data object TextSelectionEnded : Event
    }

    var mode: InkMode = initialMode
        private set

    var state: State = if (initialMode == InkMode.READ) State.READ_IDLE else State.INK_READY
        private set

    /** True while ink input must be captured (pen down in a drawing-capable mode). */
    val capturesInk: Boolean
        get() = state == State.INK_DRAWING || state == State.INK_ERASING || state == State.LASSO_DRAWING

    /** True while hover dictionary popups are allowed (Read mode only, no popups open). */
    val hoverDictionaryAllowed: Boolean
        get() = mode == InkMode.READ && state == State.READ_IDLE

    /** True while finger input should scroll/zoom instead of drawing. */
    val fingerScrolls: Boolean
        get() = mode == InkMode.READ || state != State.INK_DRAWING

    fun onEvent(event: Event): State {
        state = transition(state, mode, event)
        if (event is Event.ModeChanged) {
            mode = event.mode
            state = when (event.mode) {
                InkMode.READ -> State.READ_IDLE
                else -> State.INK_READY
            }
        }
        return state
    }

    private fun transition(current: State, currentMode: InkMode, event: Event): State = when {
        event is Event.Cancel -> when (currentMode) {
            InkMode.READ -> State.READ_IDLE
            else -> State.INK_READY
        }

        event is Event.ModeChanged -> current // handled in onEvent

        current == State.READ_IDLE && event is Event.PenDown ->
            if (currentMode == InkMode.READ) State.READ_SCROLL else State.INK_DRAWING

        current == State.READ_IDLE && event is Event.FingerDown -> State.READ_SCROLL
        current == State.READ_SCROLL && (event is Event.PenUp || event is Event.FingerUp) -> State.READ_IDLE

        current == State.READ_IDLE && event is Event.HoverStart -> State.HOVER_WORD
        current == State.HOVER_WORD && event is Event.HoverEnd -> State.READ_IDLE

        current == State.INK_READY && event is Event.PenDown -> when (currentMode) {
            InkMode.WRITE -> State.INK_DRAWING
            InkMode.ERASE -> State.INK_ERASING
            InkMode.LASSO -> State.LASSO_DRAWING
            InkMode.READ -> State.READ_SCROLL
        }

        // Fingers never draw: they scroll while ink is idle.
        current == State.INK_READY && event is Event.FingerDown -> State.READ_SCROLL
        current == State.READ_SCROLL && event is Event.PenUp && currentMode != InkMode.READ -> State.INK_READY

        current == State.INK_DRAWING && event is Event.PenUp -> State.INK_READY
        current == State.INK_ERASING && event is Event.PenUp -> State.INK_READY

        current == State.LASSO_DRAWING && event is Event.PenUp -> State.LASSO_DRAWING // awaits close
        current == State.LASSO_DRAWING && event is Event.LassoClosed -> State.LASSO_SELECTED
        current == State.LASSO_SELECTED && event is Event.TransformStarted -> State.INK_TRANSFORMING
        current == State.INK_TRANSFORMING && event is Event.TransformEnded -> State.LASSO_SELECTED
        current == State.LASSO_SELECTED && event is Event.PenDown -> State.INK_TRANSFORMING

        event is Event.PopupShown && currentMode == InkMode.READ -> State.POPUP_VISIBLE
        event is Event.PopupDismissed && current == State.POPUP_VISIBLE -> State.READ_IDLE

        event is Event.TextSelectionStarted && currentMode == InkMode.READ -> State.TEXT_SELECTION
        event is Event.TextSelectionEnded && current == State.TEXT_SELECTION -> State.READ_IDLE

        else -> current
    }
}