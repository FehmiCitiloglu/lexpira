package com.lexpira.core.input

import android.content.Context
import android.hardware.input.InputManager
import android.os.Build
import android.view.MotionEvent
import android.view.PointerIcon

/**
 * Resolves the appropriate Android [PointerIcon] type for stylus and DeX mouse hover
 * across reading, writing, erasing, and lasso transform states.
 *
 * Uses Android 14+ (`API 34`) [PointerIcon.TYPE_HANDWRITING] and checks
 * [InputManager.isStylusPointerIconEnabled] for stylus pointers; never uses
 * API 35-deprecated `PointerIcon.TYPE_DEFAULT` (prefers [PointerIcon.TYPE_ARROW]).
 */
object PointerIconResolver {

    enum class SurfaceMode { READ, WRITE, ERASE, LASSO }

    enum class SelectionHoverZone { NONE, BODY, RESIZE_HANDLE, ROTATE_HANDLE }

    /**
     * Pure integer icon type resolution (JVM-testable without constructing platform [PointerIcon]).
     * Returns `null` when the view should defer to the system default icon.
     */
    fun resolveIconType(
        toolType: Int,
        mode: SurfaceMode,
        hoverZone: SelectionHoverZone = SelectionHoverZone.NONE,
        sdkInt: Int = Build.VERSION.SDK_INT,
        stylusPointerIconEnabled: Boolean = true,
        eraserTipHovering: Boolean = false,
        hasCustomEraserCursor: Boolean = true,
    ): Int? {
        val isStylus = toolType == MotionEvent.TOOL_TYPE_STYLUS || toolType == MotionEvent.TOOL_TYPE_ERASER
        val isMouse = toolType == MotionEvent.TOOL_TYPE_MOUSE
        if (!isStylus && !isMouse) return null

        if (isStylus && sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && !stylusPointerIconEnabled) {
            return null
        }

        if (eraserTipHovering || mode == SurfaceMode.ERASE) {
            // Avoid double-drawing a pointer icon on top of InkOverlayView's live eraser ring.
            return if (hasCustomEraserCursor) PointerIcon.TYPE_NULL else PointerIcon.TYPE_CROSSHAIR
        }

        if (mode == SurfaceMode.LASSO) {
            return when (hoverZone) {
                SelectionHoverZone.RESIZE_HANDLE -> PointerIcon.TYPE_TOP_LEFT_DIAGONAL_DOUBLE_ARROW
                SelectionHoverZone.ROTATE_HANDLE -> PointerIcon.TYPE_ALL_SCROLL
                SelectionHoverZone.BODY -> PointerIcon.TYPE_GRAB
                SelectionHoverZone.NONE -> PointerIcon.TYPE_CROSSHAIR
            }
        }

        return when (mode) {
            SurfaceMode.WRITE -> if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                PointerIcon.TYPE_HANDWRITING
            } else {
                PointerIcon.TYPE_CROSSHAIR
            }
            SurfaceMode.READ -> if (isMouse) PointerIcon.TYPE_ARROW else null
            SurfaceMode.ERASE -> PointerIcon.TYPE_CROSSHAIR
            SurfaceMode.LASSO -> PointerIcon.TYPE_CROSSHAIR
        }
    }

    /** Creates the platform [PointerIcon] for [View.onResolvePointerIcon]. */
    fun resolvePointerIcon(
        context: Context,
        event: MotionEvent,
        pointerIndex: Int,
        mode: SurfaceMode,
        hoverZone: SelectionHoverZone = SelectionHoverZone.NONE,
        eraserTipHovering: Boolean = false,
        hasCustomEraserCursor: Boolean = true,
    ): PointerIcon? {
        if (pointerIndex < 0 || pointerIndex >= event.pointerCount) return null
        val toolType = event.getToolType(pointerIndex)
        val stylusIconEnabled = isStylusIconEnabled(context)
        val iconType = resolveIconType(
            toolType = toolType,
            mode = mode,
            hoverZone = hoverZone,
            sdkInt = Build.VERSION.SDK_INT,
            stylusPointerIconEnabled = stylusIconEnabled,
            eraserTipHovering = eraserTipHovering,
            hasCustomEraserCursor = hasCustomEraserCursor,
        ) ?: return null
        return runCatching { PointerIcon.getSystemIcon(context, iconType) }.getOrNull()
    }

    private fun isStylusIconEnabled(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return true
        return runCatching {
            val im = context.getSystemService(InputManager::class.java)
            im?.isStylusPointerIconEnabled ?: true
        }.getOrDefault(true)
    }
}
