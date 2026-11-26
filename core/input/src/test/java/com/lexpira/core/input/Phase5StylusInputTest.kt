package com.lexpira.core.input

import android.os.Build
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.PointerIcon
import com.lexpira.core.common.preferences.SPenButtonAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase5StylusInputTest {

    @Test
    fun `SPenButtonRouter routes every configured action and always prioritizes hardware eraser tip`() {
        // Hardware eraser tip always erases even when barrel button is configured for something else.
        assertEquals(
            SPenButtonRouter.TouchBehavior.ERASE,
            SPenButtonRouter.resolveTouch(
                isHardwareEraserTip = true,
                isPrimaryBarrelPressed = false,
                configuredAction = SPenButtonAction.QUICK_TRANSLATE,
                inReadMode = false,
                hasStrokes = false,
            ),
        )

        // Barrel button pressed -> follows user's SPenButtonAction.
        assertEquals(
            SPenButtonRouter.TouchBehavior.ERASE,
            SPenButtonRouter.resolveTouch(false, true, SPenButtonAction.ERASER, inReadMode = false, hasStrokes = true),
        )
        // When pen mode is OFF (inReadMode = true), barrel button does NOT trigger eraser even if strokes exist.
        assertEquals(
            SPenButtonRouter.TouchBehavior.PASS_THROUGH_TEXT_SELECT,
            SPenButtonRouter.resolveTouch(false, true, SPenButtonAction.ERASER, inReadMode = true, hasStrokes = true),
        )
        assertEquals(
            SPenButtonRouter.TouchBehavior.LASSO,
            SPenButtonRouter.resolveTouch(false, true, SPenButtonAction.LASSO, inReadMode = false, hasStrokes = true),
        )
        assertEquals(
            SPenButtonRouter.TouchBehavior.PASS_THROUGH_TEXT_SELECT,
            SPenButtonRouter.resolveTouch(false, true, SPenButtonAction.TEXT_SELECT, inReadMode = true, hasStrokes = true),
        )
        assertEquals(
            SPenButtonRouter.TouchBehavior.TOGGLE_LAST_BRUSH,
            SPenButtonRouter.resolveTouch(false, true, SPenButtonAction.TOGGLE_LAST_BRUSH, inReadMode = false, hasStrokes = true),
        )
        assertEquals(
            SPenButtonRouter.TouchBehavior.QUICK_TRANSLATE,
            SPenButtonRouter.resolveTouch(false, true, SPenButtonAction.QUICK_TRANSLATE, inReadMode = true, hasStrokes = true),
        )
        // Normal stylus touch with no button pressed stays NORMAL.
        assertEquals(
            SPenButtonRouter.TouchBehavior.NORMAL,
            SPenButtonRouter.resolveTouch(false, false, SPenButtonAction.LASSO, inReadMode = false, hasStrokes = true),
        )
    }

    @Test
    fun `PointerIconResolver selects Android 14 handwriting icon, DeX mouse icons, and respects system toggle`() {
        // API 34+ stylus in WRITE mode -> TYPE_HANDWRITING
        assertEquals(
            PointerIcon.TYPE_HANDWRITING,
            PointerIconResolver.resolveIconType(
                toolType = MotionEvent.TOOL_TYPE_STYLUS,
                mode = PointerIconResolver.SurfaceMode.WRITE,
                sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
                stylusPointerIconEnabled = true,
            ),
        )
        // System stylus pointer icon disabled -> returns null (never overrides user setting)
        assertNull(
            PointerIconResolver.resolveIconType(
                toolType = MotionEvent.TOOL_TYPE_STYLUS,
                mode = PointerIconResolver.SurfaceMode.WRITE,
                sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
                stylusPointerIconEnabled = false,
            ),
        )
        // Eraser with custom live ring -> TYPE_NULL to avoid double cursor
        assertEquals(
            PointerIcon.TYPE_NULL,
            PointerIconResolver.resolveIconType(
                toolType = MotionEvent.TOOL_TYPE_STYLUS,
                mode = PointerIconResolver.SurfaceMode.ERASE,
                sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
                stylusPointerIconEnabled = true,
                hasCustomEraserCursor = true,
            ),
        )
        // DeX mouse hover over lasso selection zones
        assertEquals(
            PointerIcon.TYPE_GRAB,
            PointerIconResolver.resolveIconType(
                toolType = MotionEvent.TOOL_TYPE_MOUSE,
                mode = PointerIconResolver.SurfaceMode.LASSO,
                hoverZone = PointerIconResolver.SelectionHoverZone.BODY,
            ),
        )
        assertEquals(
            PointerIcon.TYPE_TOP_LEFT_DIAGONAL_DOUBLE_ARROW,
            PointerIconResolver.resolveIconType(
                toolType = MotionEvent.TOOL_TYPE_MOUSE,
                mode = PointerIconResolver.SurfaceMode.LASSO,
                hoverZone = PointerIconResolver.SelectionHoverZone.RESIZE_HANDLE,
            ),
        )
        assertEquals(
            PointerIcon.TYPE_ALL_SCROLL,
            PointerIconResolver.resolveIconType(
                toolType = MotionEvent.TOOL_TYPE_MOUSE,
                mode = PointerIconResolver.SurfaceMode.LASSO,
                hoverZone = PointerIconResolver.SelectionHoverZone.ROTATE_HANDLE,
            ),
        )
        assertEquals(
            PointerIcon.TYPE_ARROW,
            PointerIconResolver.resolveIconType(
                toolType = MotionEvent.TOOL_TYPE_MOUSE,
                mode = PointerIconResolver.SurfaceMode.READ,
            ),
        )
    }

    @Test
    fun `SpenAirActionBridge degrades safely on non-Samsung devices and routes single vs double press`() {
        val nonSamsungBridge = SpenAirActionBridge(
            samsungSdkDetector = { false },
            manufacturerProvider = { "Google" },
        )
        val status = nonSamsungBridge.inspectCapabilities(context = null)
        assertFalse(status.isSamsungDevice)
        assertFalse(status.hasSpenRemoteSdk)
        assertFalse(status.isActive)

        val bridge = SpenAirActionBridge(
            doublePressWindowMs = 380L,
            samsungSdkDetector = { false },
            manufacturerProvider = { "samsung" },
        )

        // Direct REMOTE_ACTION trigger keys: single click (F11) -> NEXT_PAGE, double click (F10) -> PREVIOUS_PAGE
        assertEquals(
            SpenAirActionBridge.AirAction.NEXT_PAGE,
            bridge.handleKeyEvent(SpenAirActionBridge.KEYCODE_AIR_NEXT, KeyEvent.ACTION_DOWN, 1000L, enabled = true),
        )
        assertEquals(
            SpenAirActionBridge.AirAction.PREVIOUS_PAGE,
            bridge.handleKeyEvent(SpenAirActionBridge.KEYCODE_AIR_PREVIOUS, KeyEvent.ACTION_DOWN, 1100L, enabled = true),
        )
        // Air swipe & circle gestures declared in spen_remote_actions.xml
        assertEquals(
            SpenAirActionBridge.AirAction.SCROLL_DOWN,
            bridge.handleKeyEvent(SpenAirActionBridge.KEYCODE_AIR_SCROLL_DOWN, KeyEvent.ACTION_DOWN, 1120L, enabled = true),
        )
        assertEquals(
            SpenAirActionBridge.AirAction.SCROLL_UP,
            bridge.handleKeyEvent(SpenAirActionBridge.KEYCODE_AIR_SCROLL_UP, KeyEvent.ACTION_DOWN, 1140L, enabled = true),
        )
        assertEquals(
            SpenAirActionBridge.AirAction.NEXT_PAGE,
            bridge.handleKeyEvent(SpenAirActionBridge.KEYCODE_AIR_SWIPE_NEXT, KeyEvent.ACTION_DOWN, 1160L, enabled = true),
        )
        assertEquals(
            SpenAirActionBridge.AirAction.PREVIOUS_PAGE,
            bridge.handleKeyEvent(SpenAirActionBridge.KEYCODE_AIR_SWIPE_PREVIOUS, KeyEvent.ACTION_DOWN, 1170L, enabled = true),
        )
        assertEquals(
            SpenAirActionBridge.AirAction.ZOOM_IN,
            bridge.handleKeyEvent(SpenAirActionBridge.KEYCODE_AIR_ZOOM_IN, KeyEvent.ACTION_DOWN, 1180L, enabled = true),
        )
        assertEquals(
            SpenAirActionBridge.AirAction.ZOOM_OUT,
            bridge.handleKeyEvent(SpenAirActionBridge.KEYCODE_AIR_ZOOM_OUT, KeyEvent.ACTION_DOWN, 1190L, enabled = true),
        )
        assertTrue(SpenAirActionBridge.isRepeatableAirGesture(SpenAirActionBridge.KEYCODE_AIR_SCROLL_DOWN))
        assertTrue(SpenAirActionBridge.isRepeatableAirGesture(SpenAirActionBridge.KEYCODE_AIR_SCROLL_UP))
        assertFalse(SpenAirActionBridge.isRepeatableAirGesture(SpenAirActionBridge.KEYCODE_AIR_NEXT))
        // Disabled preference suppresses all Air Action events (including swipe/circle gestures)
        assertNull(
            bridge.handleKeyEvent(SpenAirActionBridge.KEYCODE_AIR_NEXT, KeyEvent.ACTION_DOWN, 1200L, enabled = false),
        )
        assertNull(
            bridge.handleKeyEvent(SpenAirActionBridge.KEYCODE_AIR_SCROLL_DOWN, KeyEvent.ACTION_DOWN, 1210L, enabled = false),
        )
        assertNull(
            bridge.handleKeyEvent(SpenAirActionBridge.KEYCODE_AIR_ZOOM_IN, KeyEvent.ACTION_DOWN, 1220L, enabled = false),
        )

        // Unified button trigger (F12): single press delayed -> NEXT_PAGE; second press within 380ms cancels & emits PREVIOUS_PAGE
        val delayedActions = mutableListOf<SpenAirActionBridge.AirAction>()
        var scheduledCallback: (() -> Unit)? = null
        val firstRes = bridge.handleKeyEvent(
            keyCode = SpenAirActionBridge.KEYCODE_AIR_SINGLE_OR_DOUBLE,
            action = KeyEvent.ACTION_DOWN,
            eventTimeMs = 2000L,
            enabled = true,
            scheduleDelayedSinglePress = { _, _, fire -> scheduledCallback = fire },
            onDelayedAction = { delayedActions += it },
        )
        assertNull(firstRes)
        // Second press 180ms later -> immediate PREVIOUS_PAGE and stale scheduled single-press becomes no-op
        val secondRes = bridge.handleKeyEvent(
            keyCode = SpenAirActionBridge.KEYCODE_AIR_SINGLE_OR_DOUBLE,
            action = KeyEvent.ACTION_DOWN,
            eventTimeMs = 2180L,
            enabled = true,
            scheduleDelayedSinglePress = { _, _, fire -> scheduledCallback = fire },
            onDelayedAction = { delayedActions += it },
        )
        assertEquals(SpenAirActionBridge.AirAction.PREVIOUS_PAGE, secondRes)
        scheduledCallback?.invoke()
        assertTrue(delayedActions.isEmpty())

        // Isolated single press fires NEXT_PAGE once window elapses
        val thirdRes = bridge.handleKeyEvent(
            keyCode = SpenAirActionBridge.KEYCODE_AIR_SINGLE_OR_DOUBLE,
            action = KeyEvent.ACTION_DOWN,
            eventTimeMs = 3000L,
            enabled = true,
            scheduleDelayedSinglePress = { _, _, fire -> scheduledCallback = fire },
            onDelayedAction = { delayedActions += it },
        )
        assertNull(thirdRes)
        scheduledCallback?.invoke()
        assertEquals(listOf(SpenAirActionBridge.AirAction.NEXT_PAGE), delayedActions)
    }
}
