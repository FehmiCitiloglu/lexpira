package com.lexpira.feature.reader

import android.view.KeyEvent

enum class ReaderCommand { SEARCH, NEXT_PAGE, PREVIOUS_PAGE, ZOOM_IN, ZOOM_OUT, FIT_PAGE, UNDO, REDO, ESCAPE, STUDY, SHORTCUTS }

/** Bubble-only shortcuts: editable controls get first refusal. Tab and text editing
 * keys are never repurposed without an explicit command modifier. */
object ReaderShortcuts {
    fun resolve(code: Int, ctrl: Boolean, shift: Boolean, alt: Boolean): ReaderCommand? {
        if (alt) return null
        if (ctrl) return when (code) {
            KeyEvent.KEYCODE_F -> ReaderCommand.SEARCH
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

object WorkspacePolicy {
    const val MIN_SIDE_BY_SIDE_DP = 1000
    fun acceptsSecondary(primary: String, secondary: String) = primary.isNotBlank() && secondary.isNotBlank() && primary != secondary
    fun sideBySide(widthDp: Int, hasSecondary: Boolean) = hasSecondary && widthDp >= MIN_SIDE_BY_SIDE_DP
}
