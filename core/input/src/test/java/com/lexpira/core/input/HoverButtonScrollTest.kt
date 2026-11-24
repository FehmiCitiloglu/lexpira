package com.lexpira.core.input

import com.lexpira.core.common.preferences.HoverButtonScrollMode
import com.lexpira.core.common.preferences.HoverMiddleZoneBehavior
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HoverButtonScrollTest {

    @Test
    fun `zone tap in bottom band scrolls down and top band scrolls up with configured step`() {
        val controller = HoverButtonScrollController(
            mode = HoverButtonScrollMode.ZONE_TAP_HOLD,
            stepFraction = 0.50f,
            speedMultiplier = 1.0f,
        )
        val vh = 1000f

        // Press in bottom zone (75% height) and release after 120ms (< 280ms threshold)
        assertNull(controller.onHoverEvent(StylusToolKind.STYLUS, yPx = 750f, viewportHeightPx = vh, primaryBarrelPressed = true, eventTimeMs = 1000L))
        assertEquals(HoverButtonScrollController.ScrollDirection.DOWN, controller.activeIndicatorDirection)
        assertTrue(controller.isHoverDictionarySuppressed(1050L))

        val downAction = controller.onHoverEvent(StylusToolKind.STYLUS, yPx = 750f, viewportHeightPx = vh, primaryBarrelPressed = false, eventTimeMs = 1120L)
        assertTrue(downAction is HoverButtonScrollController.Action.StepScroll)
        val downStep = downAction as HoverButtonScrollController.Action.StepScroll
        assertEquals(HoverButtonScrollController.ScrollDirection.DOWN, downStep.direction)
        assertEquals(500f, downStep.deltaPx, 0.5f)
        assertTrue(downStep.triggerHaptic)

        // Press in top zone (20% height) and release after 100ms
        assertNull(controller.onHoverEvent(StylusToolKind.STYLUS, yPx = 200f, viewportHeightPx = vh, primaryBarrelPressed = true, eventTimeMs = 2000L))
        assertEquals(HoverButtonScrollController.ScrollDirection.UP, controller.activeIndicatorDirection)
        val upAction = controller.onHoverEvent(StylusToolKind.STYLUS, yPx = 200f, viewportHeightPx = vh, primaryBarrelPressed = false, eventTimeMs = 2100L)
        assertTrue(upAction is HoverButtonScrollController.Action.StepScroll)
        val upStep = upAction as HoverButtonScrollController.Action.StepScroll
        assertEquals(HoverButtonScrollController.ScrollDirection.UP, upStep.direction)
        assertEquals(-500f, upStep.deltaPx, 0.5f)
    }

    @Test
    fun `middle zone is neutral by default and steps down when configured`() {
        val neutral = HoverButtonScrollController(
            mode = HoverButtonScrollMode.ZONE_TAP_HOLD,
            middleZoneBehavior = HoverMiddleZoneBehavior.NEUTRAL,
        )
        neutral.onHoverEvent(StylusToolKind.STYLUS, yPx = 500f, viewportHeightPx = 1000f, primaryBarrelPressed = true, eventTimeMs = 100L)
        assertEquals(HoverButtonScrollController.ScrollDirection.NONE, neutral.activeIndicatorDirection)
        assertNull(neutral.onHoverEvent(StylusToolKind.STYLUS, yPx = 500f, viewportHeightPx = 1000f, primaryBarrelPressed = false, eventTimeMs = 180L))

        val stepDown = HoverButtonScrollController(
            mode = HoverButtonScrollMode.ZONE_TAP_HOLD,
            middleZoneBehavior = HoverMiddleZoneBehavior.STEP_DOWN,
            stepFraction = 0.30f,
        )
        stepDown.onHoverEvent(StylusToolKind.STYLUS, yPx = 500f, viewportHeightPx = 1000f, primaryBarrelPressed = true, eventTimeMs = 100L)
        val action = stepDown.onHoverEvent(StylusToolKind.STYLUS, yPx = 500f, viewportHeightPx = 1000f, primaryBarrelPressed = false, eventTimeMs = 180L)
        assertTrue(action is HoverButtonScrollController.Action.StepScroll)
        assertEquals(300f, (action as HoverButtonScrollController.Action.StepScroll).deltaPx, 0.5f)
    }

    @Test
    fun `sustained hold triggers continuous edge-accelerated scroll and suppresses release step`() {
        val controller = HoverButtonScrollController(
            mode = HoverButtonScrollMode.ZONE_TAP_HOLD,
            speedMultiplier = 1.0f,
        )
        controller.onHoverEvent(StylusToolKind.STYLUS, yPx = 650f, viewportHeightPx = 1000f, primaryBarrelPressed = true, eventTimeMs = 1000L)
        // Before 280ms hold threshold: no continuous scroll yet
        assertNull(controller.onFrame(nowMs = 1200L, dtSeconds = 0.016f))

        // At 300ms hold: continuous scroll starts
        val innerScroll = controller.onFrame(nowMs = 1300L, dtSeconds = 0.016f)
        assertNotNull(innerScroll)
        assertTrue(innerScroll!!.justStarted)
        assertEquals(HoverButtonScrollController.ScrollDirection.DOWN, innerScroll.direction)
        assertTrue(innerScroll.deltaPx > 0f)

        // Move closer to bottom edge (980px): edge acceleration increases velocity
        controller.onHoverEvent(StylusToolKind.STYLUS, yPx = 980f, viewportHeightPx = 1000f, primaryBarrelPressed = true, eventTimeMs = 1320L)
        val edgeScroll = controller.onFrame(nowMs = 1336L, dtSeconds = 0.016f)
        assertNotNull(edgeScroll)
        assertFalse(edgeScroll!!.justStarted)
        assertTrue("Expected edge scroll (${edgeScroll.deltaPx}) > inner scroll (${innerScroll.deltaPx})", edgeScroll.deltaPx > innerScroll.deltaPx * 1.5f)

        // Releasing barrel button after continuous scroll must NOT fire an extra StepScroll
        val release = controller.onHoverEvent(StylusToolKind.STYLUS, yPx = 980f, viewportHeightPx = 1000f, primaryBarrelPressed = false, eventTimeMs = 1400L)
        assertNull(release)
    }

    @Test
    fun `screen touch handoff cancels hover scroll with zero spurious step scroll`() {
        val controller = HoverButtonScrollController(mode = HoverButtonScrollMode.ZONE_TAP_HOLD)
        controller.onHoverEvent(StylusToolKind.STYLUS, yPx = 820f, viewportHeightPx = 1000f, primaryBarrelPressed = true, eventTimeMs = 1000L)
        assertTrue(controller.isButtonHeldInHover)

        // Stylus touches display while barrel button is pressed (user intends to erase / lasso)
        val cancel = controller.onTouchDown(nowMs = 1080L)
        assertNotNull(cancel)
        assertEquals(HoverButtonScrollController.CancelReason.TOUCH_HANDOFF, cancel!!.reason)
        assertFalse(controller.isButtonHeldInHover)
        assertEquals(HoverButtonScrollController.ScrollDirection.NONE, controller.activeIndicatorDirection)

        // Subsequent hover release must NOT fire a delayed StepScroll
        val afterTouch = controller.onHoverEvent(StylusToolKind.STYLUS, yPx = 820f, viewportHeightPx = 1000f, primaryBarrelPressed = false, eventTimeMs = 1150L)
        assertNull(afterTouch)
    }

    @Test
    fun `hover dictionary stays suppressed during scroll and 300ms cooldown`() {
        val controller = HoverButtonScrollController(
            mode = HoverButtonScrollMode.ZONE_TAP_HOLD,
            cooldownMs = 300L,
        )
        assertFalse(controller.isHoverDictionarySuppressed(1000L))
        controller.onHoverEvent(StylusToolKind.STYLUS, yPx = 800f, viewportHeightPx = 1000f, primaryBarrelPressed = true, eventTimeMs = 1000L)
        assertTrue(controller.isHoverDictionarySuppressed(1050L))
        controller.onHoverEvent(StylusToolKind.STYLUS, yPx = 800f, viewportHeightPx = 1000f, primaryBarrelPressed = false, eventTimeMs = 1100L)

        // Within 300ms cooldown -> still suppressed
        assertTrue(controller.isHoverDictionarySuppressed(1250L))
        assertTrue(controller.isHoverDictionarySuppressed(1399L))
        // After cooldown expires -> hover dictionary resumes
        assertFalse(controller.isHoverDictionarySuppressed(1400L))
    }

    @Test
    fun `hover drag pan mode scrolls directly with mid-air stylus movement and OFF mode is inert`() {
        val drag = HoverButtonScrollController(mode = HoverButtonScrollMode.HOVER_DRAG_PAN, speedMultiplier = 1.0f)
        drag.onHoverEvent(StylusToolKind.STYLUS, yPx = 500f, viewportHeightPx = 1000f, primaryBarrelPressed = true, eventTimeMs = 100L)
        val pan = drag.onHoverEvent(StylusToolKind.STYLUS, yPx = 440f, viewportHeightPx = 1000f, primaryBarrelPressed = true, eventTimeMs = 120L)
        assertTrue(pan is HoverButtonScrollController.Action.DirectPan)
        assertEquals(HoverButtonScrollController.ScrollDirection.DOWN, (pan as HoverButtonScrollController.Action.DirectPan).direction)
        assertTrue(pan.deltaPx > 0f)

        val off = HoverButtonScrollController(mode = HoverButtonScrollMode.OFF)
        assertNull(off.onHoverEvent(StylusToolKind.STYLUS, yPx = 850f, viewportHeightPx = 1000f, primaryBarrelPressed = true, eventTimeMs = 100L))
        assertNull(off.onHoverEvent(StylusToolKind.STYLUS, yPx = 850f, viewportHeightPx = 1000f, primaryBarrelPressed = false, eventTimeMs = 180L))
        assertFalse(off.isHoverDictionarySuppressed(180L))
    }

    @Test
    fun `disabled state (pen mode active) suppresses hover scroll completely and re-enables cleanly when pen mode turns off`() {
        val controller = HoverButtonScrollController(
            mode = HoverButtonScrollMode.ZONE_TAP_HOLD,
            enabled = false, // Pen mode ON -> side button reserved for eraser
        )

        // Barrel press + hold + release while pen mode is ON must produce zero scroll actions
        assertNull(controller.onHoverEvent(StylusToolKind.STYLUS, yPx = 800f, viewportHeightPx = 1000f, primaryBarrelPressed = true, eventTimeMs = 1000L))
        assertEquals(HoverButtonScrollController.ScrollDirection.NONE, controller.activeIndicatorDirection)
        assertFalse(controller.isButtonHeldInHover)
        assertNull(controller.onFrame(nowMs = 1500L, dtSeconds = 0.016f))
        assertNull(controller.onHoverEvent(StylusToolKind.STYLUS, yPx = 800f, viewportHeightPx = 1000f, primaryBarrelPressed = false, eventTimeMs = 1600L))
        assertFalse(controller.isHoverDictionarySuppressed(1600L))

        // Turn pen mode OFF -> hover scroll works immediately
        controller.enabled = true
        assertNull(controller.onHoverEvent(StylusToolKind.STYLUS, yPx = 800f, viewportHeightPx = 1000f, primaryBarrelPressed = true, eventTimeMs = 2000L))
        assertEquals(HoverButtonScrollController.ScrollDirection.DOWN, controller.activeIndicatorDirection)
        val step = controller.onHoverEvent(StylusToolKind.STYLUS, yPx = 800f, viewportHeightPx = 1000f, primaryBarrelPressed = false, eventTimeMs = 2100L)
        assertTrue(step is HoverButtonScrollController.Action.StepScroll)

        // Turning pen mode ON mid-hold cancels cleanly without firing a step scroll
        controller.onHoverEvent(StylusToolKind.STYLUS, yPx = 200f, viewportHeightPx = 1000f, primaryBarrelPressed = true, eventTimeMs = 3000L)
        assertTrue(controller.isButtonHeldInHover)
        controller.enabled = false
        val cancel = controller.onHoverEvent(StylusToolKind.STYLUS, yPx = 200f, viewportHeightPx = 1000f, primaryBarrelPressed = false, eventTimeMs = 3080L)
        assertTrue(cancel is HoverButtonScrollController.Action.Cancelled)
        assertEquals(HoverButtonScrollController.CancelReason.DISABLED, (cancel as HoverButtonScrollController.Action.Cancelled).reason)
        assertFalse(controller.isButtonHeldInHover)
    }

    @Test
    fun `document gesture state machine enforces mutually exclusive states and save lock`() {
        val sm = DocumentGestureStateMachine(WorkspaceDocumentMode.READ)
        assertEquals(DocumentGestureStateMachine.State.READ_IDLE, sm.state)
        assertTrue(sm.isHoverDictionaryAllowed)

        assertEquals(DocumentGestureStateMachine.State.HOVER_SCROLLING, sm.onEvent(DocumentGestureStateMachine.Event.HoverScrollStarted))
        assertFalse(sm.isHoverDictionaryAllowed)
        assertEquals(DocumentGestureStateMachine.State.READ_IDLE, sm.onEvent(DocumentGestureStateMachine.Event.HoverScrollEnded))

        // Switch to EDIT mode: object selection, drag, resize, cancel
        sm.onEvent(DocumentGestureStateMachine.Event.ModeChanged(WorkspaceDocumentMode.EDIT))
        assertEquals(DocumentGestureStateMachine.State.OBJECT_SELECTED, sm.onEvent(DocumentGestureStateMachine.Event.ObjectSelected("tb-1")))
        assertEquals(DocumentGestureStateMachine.State.OBJECT_DRAGGING, sm.onEvent(DocumentGestureStateMachine.Event.ObjectDragStarted))
        assertFalse(sm.allowsFingerScroll)
        assertEquals(DocumentGestureStateMachine.State.OBJECT_SELECTED, sm.onEvent(DocumentGestureStateMachine.Event.Cancel))
        assertEquals(DocumentGestureStateMachine.State.OBJECT_RESIZING, sm.onEvent(DocumentGestureStateMachine.Event.ObjectResizeStarted))
        assertEquals(DocumentGestureStateMachine.State.OBJECT_SELECTED, sm.onEvent(DocumentGestureStateMachine.Event.ObjectResizeEnded))
        assertEquals(DocumentGestureStateMachine.State.FORM_EDITING, sm.onEvent(DocumentGestureStateMachine.Event.FormFieldFocused))
        assertEquals(DocumentGestureStateMachine.State.READ_IDLE, sm.onEvent(DocumentGestureStateMachine.Event.FormFieldBlurred))

        // Switch to PAGES mode & SAVE_IN_PROGRESS lock
        sm.onEvent(DocumentGestureStateMachine.Event.ModeChanged(WorkspaceDocumentMode.PAGES))
        assertEquals(DocumentGestureStateMachine.State.PAGE_DRAGGING, sm.onEvent(DocumentGestureStateMachine.Event.PageDragStarted))
        assertEquals(DocumentGestureStateMachine.State.SAVE_IN_PROGRESS, sm.onEvent(DocumentGestureStateMachine.Event.SaveStarted))
        assertTrue(sm.isSaveBlockingEdits)
        // Other events are ignored while save is in progress
        assertEquals(DocumentGestureStateMachine.State.SAVE_IN_PROGRESS, sm.onEvent(DocumentGestureStateMachine.Event.PageDragEnded))
        assertEquals(DocumentGestureStateMachine.State.READ_IDLE, sm.onEvent(DocumentGestureStateMachine.Event.SaveFinished))
    }
}
