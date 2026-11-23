package com.lexpira.core.input

import com.lexpira.core.common.preferences.SPenButtonAction

/**
 * Pure-Kotlin router deciding how a stylus touch or hover press with the side barrel button
 * (`MotionEvent.BUTTON_STYLUS_PRIMARY`) should behave given the user's [SPenButtonAction].
 *
 * Hardware eraser tips (`TOOL_TYPE_ERASER`) ALWAYS erase regardless of [SPenButtonAction].
 */
object SPenButtonRouter {

    enum class TouchBehavior {
        /** Follow the active surface mode normally. */
        NORMAL,
        /** Route the touch stroke to the eraser. */
        ERASE,
        /** Route the touch stroke to lasso selection. */
        LASSO,
        /** Let the touch fall through to the PDF text-selection drag handler. */
        PASS_THROUGH_TEXT_SELECT,
        /** Consume the press and toggle back to the previously active brush preset. */
        TOGGLE_LAST_BRUSH,
        /** Consume the press and trigger instant lookup/translation at the touch coordinate. */
        QUICK_TRANSLATE,
    }

    /**
     * Resolves what a stylus contact event should do.
     *
     * @param isHardwareEraserTip true when `MotionEvent.getToolType == TOOL_TYPE_ERASER`.
     * @param isPrimaryBarrelPressed true when `BUTTON_STYLUS_PRIMARY` is pressed.
     * @param configuredAction user-selected [SPenButtonAction].
     * @param inReadMode true when the annotation overlay is in READ mode.
     * @param hasStrokes true when the document has at least one ink stroke on canvas.
     */
    fun resolveTouch(
        isHardwareEraserTip: Boolean,
        isPrimaryBarrelPressed: Boolean,
        configuredAction: SPenButtonAction,
        inReadMode: Boolean,
        hasStrokes: Boolean,
    ): TouchBehavior {
        if (isHardwareEraserTip) {
            return if (!inReadMode || hasStrokes) TouchBehavior.ERASE else TouchBehavior.NORMAL
        }
        if (!isPrimaryBarrelPressed) return TouchBehavior.NORMAL

        return when (configuredAction) {
            SPenButtonAction.ERASER ->
                if (!inReadMode || hasStrokes) TouchBehavior.ERASE else TouchBehavior.PASS_THROUGH_TEXT_SELECT
            SPenButtonAction.LASSO ->
                if (inReadMode) TouchBehavior.LASSO else TouchBehavior.LASSO
            SPenButtonAction.TEXT_SELECT ->
                TouchBehavior.PASS_THROUGH_TEXT_SELECT
            SPenButtonAction.TOGGLE_LAST_BRUSH ->
                TouchBehavior.TOGGLE_LAST_BRUSH
            SPenButtonAction.QUICK_TRANSLATE ->
                TouchBehavior.QUICK_TRANSLATE
        }
    }
}
