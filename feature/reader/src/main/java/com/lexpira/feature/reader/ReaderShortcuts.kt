package com.lexpira.feature.reader

import android.view.KeyEvent

enum class ReaderCommand {
    OPEN_DOCUMENT,
    SEARCH,
    GO_TO_PAGE,
    TOGGLE_BOOKMARK,
    SAVE_WORKING,
    SAVE_AS,
    NAVIGATE_BACK,
    NAVIGATE_FORWARD,
    NEXT_PAGE,
    PREVIOUS_PAGE,
    ZOOM_IN,
    ZOOM_OUT,
    FIT_PAGE,
    UNDO,
    REDO,
    ESCAPE,
    STUDY,
    SHORTCUTS,
}

/** Bubble-only shortcuts: editable controls get first refusal. Tab and text editing
 * keys are never repurposed without an explicit command modifier. */
object ReaderShortcuts {
    fun resolve(code: Int, ctrl: Boolean, shift: Boolean, alt: Boolean): ReaderCommand? {
        if (alt) {
            if (ctrl || shift) return null
            return when (code) {
                KeyEvent.KEYCODE_DPAD_LEFT -> ReaderCommand.NAVIGATE_BACK
                KeyEvent.KEYCODE_DPAD_RIGHT -> ReaderCommand.NAVIGATE_FORWARD
                else -> null
            }
        }
        if (ctrl) return when (code) {
            KeyEvent.KEYCODE_O -> if (!shift) ReaderCommand.OPEN_DOCUMENT else null
            KeyEvent.KEYCODE_F -> ReaderCommand.SEARCH
            KeyEvent.KEYCODE_G -> ReaderCommand.GO_TO_PAGE
            KeyEvent.KEYCODE_B -> ReaderCommand.TOGGLE_BOOKMARK
            KeyEvent.KEYCODE_S -> if (shift) ReaderCommand.SAVE_AS else ReaderCommand.SAVE_WORKING
            KeyEvent.KEYCODE_PLUS, KeyEvent.KEYCODE_EQUALS, KeyEvent.KEYCODE_NUMPAD_ADD -> ReaderCommand.ZOOM_IN
            KeyEvent.KEYCODE_MINUS, KeyEvent.KEYCODE_NUMPAD_SUBTRACT -> ReaderCommand.ZOOM_OUT
            KeyEvent.KEYCODE_0, KeyEvent.KEYCODE_NUMPAD_0 -> ReaderCommand.FIT_PAGE
            KeyEvent.KEYCODE_Z -> if (shift) ReaderCommand.REDO else ReaderCommand.UNDO
            KeyEvent.KEYCODE_Y -> ReaderCommand.REDO
            KeyEvent.KEYCODE_D -> ReaderCommand.STUDY
            KeyEvent.KEYCODE_SLASH -> ReaderCommand.SHORTCUTS
            else -> null
        }
        return when (code) {
            KeyEvent.KEYCODE_PAGE_DOWN -> ReaderCommand.NEXT_PAGE
            KeyEvent.KEYCODE_PAGE_UP -> ReaderCommand.PREVIOUS_PAGE
            KeyEvent.KEYCODE_ESCAPE -> ReaderCommand.ESCAPE
            else -> null
        }
    }
}

enum class ReaderMode { READ, STUDY }

sealed interface WorkspaceCommand {
    data class SwitchTab(val index: Int) : WorkspaceCommand
    data object CloseActiveTab : WorkspaceCommand
    data object ToggleActivePane : WorkspaceCommand
}

object WorkspacePolicy {
    const val MIN_SIDE_BY_SIDE_DP = 1000
    const val MIN_SPLIT_FRACTION = 0.30f
    const val MAX_SPLIT_FRACTION = 0.70f
    const val DEFAULT_SPLIT_FRACTION = 0.50f
    const val MAX_OPEN_TABS = 5

    /**
     * Phase 3 Split Workspace 2.0 allows opening the SAME document in both panes
     * (each pane owns an independent NavHostController, ViewModelStore, and PDF session)
     * as well as two distinct documents.
     */
    fun acceptsSecondary(primary: String, secondary: String): Boolean =
        primary.isNotBlank() && secondary.isNotBlank()

    fun sideBySide(widthDp: Int, hasSecondary: Boolean): Boolean =
        hasSecondary && widthDp >= MIN_SIDE_BY_SIDE_DP

    fun clampSplitFraction(fraction: Float): Float =
        if (!fraction.isFinite()) DEFAULT_SPLIT_FRACTION
        else fraction.coerceIn(MIN_SPLIT_FRACTION, MAX_SPLIT_FRACTION)

    fun resolveWorkspaceShortcut(code: Int, ctrl: Boolean, shift: Boolean, alt: Boolean): WorkspaceCommand? {
        if (!ctrl || alt || shift) return null
        return when (code) {
            KeyEvent.KEYCODE_1 -> WorkspaceCommand.SwitchTab(0)
            KeyEvent.KEYCODE_2 -> WorkspaceCommand.SwitchTab(1)
            KeyEvent.KEYCODE_3 -> WorkspaceCommand.SwitchTab(2)
            KeyEvent.KEYCODE_4 -> WorkspaceCommand.SwitchTab(3)
            KeyEvent.KEYCODE_5 -> WorkspaceCommand.SwitchTab(4)
            KeyEvent.KEYCODE_W -> WorkspaceCommand.CloseActiveTab
            KeyEvent.KEYCODE_TAB -> WorkspaceCommand.ToggleActivePane
            else -> null
        }
    }
}
