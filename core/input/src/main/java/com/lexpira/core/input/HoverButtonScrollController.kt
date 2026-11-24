package com.lexpira.core.input

import com.lexpira.core.common.preferences.HoverButtonScrollMode
import com.lexpira.core.common.preferences.HoverMiddleZoneBehavior
import kotlin.math.abs

/**
 * Pure-Kotlin controller for S Pen hover-mode side-button (`BUTTON_STYLUS_PRIMARY`) page scrolling.
 *
 * Works over standard Android EMR/USI hover events (`ACTION_HOVER_ENTER` / `ACTION_HOVER_MOVE` /
 * `ACTION_HOVER_EXIT`) without BLE or Samsung Air Actions.
 *
 * Ergonomic & conflict-safety guarantees (Phase 7.5):
 * 1. **Zone-aware `ZONE_TAP_HOLD` mode (default):**
 *    - Top band (`0%..40%` viewport height) scrolls **UP**.
 *    - Bottom band (`60%..100%` viewport height) scrolls **DOWN**.
 *    - Middle band (`40%..60%`) is neutral by default (or `STEP_DOWN` if configured).
 *    - Short press (`< 280 ms`, released while hovering) emits a smooth animated [Action.StepScroll].
 *    - Sustained hold (`>= 280 ms`) emits continuous frame-driven [Action.ContinuousScroll] with
 *      progressive acceleration nearer the top/bottom edge.
 * 2. **Optional `HOVER_DRAG_PAN` mode:**
 *    - Holding the barrel button while hovering pans the page proportionally to vertical pen movement.
 * 3. **Safe handoff on screen contact (`ACTION_DOWN`):**
 *    - If the stylus touches the display while the barrel button is held, hover scrolling is
 *      immediately cancelled with **zero** spurious step scroll so touch `SPenButtonAction`
 *      (eraser / lasso / text-select) takes over cleanly.
 * 4. **Hover dictionary suppression & cooldown:**
 *    - While hover-scrolling is active and for [COOLDOWN_MS] (`300 ms`) afterward,
 *      [isHoverDictionarySuppressed] returns `true` so `HoverWordPipeline` does not flash
 *      dictionary/translation popups mid-scroll.
 * 5. **Split View isolation:**
 *    - Each PDF pane instantiates its own controller bound strictly to that pane's hover stream.
 */
class HoverButtonScrollController(
    var mode: HoverButtonScrollMode = HoverButtonScrollMode.ZONE_TAP_HOLD,
    var enabled: Boolean = true,
    var stepFraction: Float = DEFAULT_STEP_FRACTION,
    var speedMultiplier: Float = DEFAULT_SPEED_MULTIPLIER,
    var middleZoneBehavior: HoverMiddleZoneBehavior = HoverMiddleZoneBehavior.NEUTRAL,
    private val holdThresholdMs: Long = DEFAULT_HOLD_THRESHOLD_MS,
    private val cooldownMs: Long = DEFAULT_COOLDOWN_MS,
) {
    enum class ScrollDirection(val sign: Int) {
        UP(-1),
        NONE(0),
        DOWN(1),
    }

    sealed interface Action {
        /** Smooth animated jump triggered by a short barrel tap in mid-air. */
        data class StepScroll(
            val direction: ScrollDirection,
            val deltaPx: Float,
            val triggerHaptic: Boolean = true,
        ) : Action

        /** Continuous frame-step scroll while holding the barrel button in top/bottom zone. */
        data class ContinuousScroll(
            val direction: ScrollDirection,
            val deltaPx: Float,
            val justStarted: Boolean = false,
        ) : Action

        /** Direct mid-air vertical pan in [HoverButtonScrollMode.HOVER_DRAG_PAN]. */
        data class DirectPan(
            val direction: ScrollDirection,
            val deltaPx: Float,
        ) : Action

        /** Cancelled because stylus touched screen (handoff to touch eraser/lasso) or hover exited. */
        data class Cancelled(val reason: CancelReason) : Action
    }

    enum class CancelReason {
        TOUCH_HANDOFF,
        HOVER_EXIT,
        DISABLED,
        EXPLICIT_CANCEL,
    }

    private var buttonPressed = false
    private var pressStartTimeMs = 0L
    private var continuousActive = false
    private var lastHoverX = 0f
    private var lastHoverY = 0f
    private var lastViewportHeightPx = 0f
    private var currentZoneDirection: ScrollDirection = ScrollDirection.NONE
    private var suppressedUntilMs = Long.MIN_VALUE

    /** Active scroll direction for rendering the subtle `↑` / `↓` edge indicator pill. */
    val activeIndicatorDirection: ScrollDirection
        get() = if (enabled && mode != HoverButtonScrollMode.OFF && buttonPressed) currentZoneDirection else ScrollDirection.NONE

    val isContinuousScrolling: Boolean get() = continuousActive
    val isButtonHeldInHover: Boolean get() = buttonPressed

    /** True while hover scrolling owns the stylus or during the post-scroll cooldown window. */
    fun isHoverDictionarySuppressed(nowMs: Long): Boolean =
        enabled && ((mode != HoverButtonScrollMode.OFF && (buttonPressed || continuousActive)) || nowMs < suppressedUntilMs)

    /** Resolves top (`0..0.40`), middle (`0.40..0.60`), and bottom (`0.60..1.00`) viewport zones. */
    fun resolveZone(yPx: Float, viewportHeightPx: Float): ScrollDirection {
        if (viewportHeightPx <= 1f) return ScrollDirection.NONE
        val norm = (yPx / viewportHeightPx).coerceIn(0f, 1f)
        return when {
            norm < TOP_ZONE_END -> ScrollDirection.UP
            norm > BOTTOM_ZONE_START -> ScrollDirection.DOWN
            else -> when (middleZoneBehavior) {
                HoverMiddleZoneBehavior.NEUTRAL -> ScrollDirection.NONE
                HoverMiddleZoneBehavior.STEP_DOWN -> ScrollDirection.DOWN
            }
        }
    }

    /**
     * Feeds a stylus hover motion event (`ACTION_HOVER_ENTER` or `ACTION_HOVER_MOVE`) into the controller.
     * Non-stylus pointers (e.g., mouse hover) are ignored.
     */
    fun onHoverEvent(
        toolKind: StylusToolKind,
        yPx: Float,
        viewportHeightPx: Float,
        primaryBarrelPressed: Boolean,
        eventTimeMs: Long,
        xPx: Float = 0f,
    ): Action? {
        if (!enabled || mode == HoverButtonScrollMode.OFF) {
            if (buttonPressed || continuousActive) {
                resetInternal(eventTimeMs, applyCooldown = false)
                return Action.Cancelled(CancelReason.DISABLED)
            }
            return null
        }
        if (toolKind != StylusToolKind.STYLUS && toolKind != StylusToolKind.ERASER) {
            return null
        }

        val prevY = lastHoverY
        lastHoverX = xPx
        lastHoverY = yPx
        lastViewportHeightPx = viewportHeightPx

        // Rising edge: barrel button just pressed while hovering
        if (!buttonPressed && primaryBarrelPressed) {
            buttonPressed = true
            pressStartTimeMs = eventTimeMs
            continuousActive = false
            currentZoneDirection = resolveZone(yPx, viewportHeightPx)
            return null
        }

        // Held while hovering
        if (buttonPressed && primaryBarrelPressed) {
            if (mode == HoverButtonScrollMode.HOVER_DRAG_PAN) {
                val dy = yPx - prevY
                if (abs(dy) >= DRAG_PAN_SLOP_PX) {
                    // Dragging stylus upward in air pulls content downward (natural scrolling)
                    val deltaPx = -dy * speedMultiplier.coerceIn(0.3f, 2.0f) * HOVER_DRAG_GAIN
                    val dir = if (deltaPx > 0f) ScrollDirection.DOWN else ScrollDirection.UP
                    currentZoneDirection = dir
                    continuousActive = true
                    suppressedUntilMs = eventTimeMs + cooldownMs
                    return Action.DirectPan(direction = dir, deltaPx = deltaPx)
                }
                return null
            }

            // ZONE_TAP_HOLD: update active zone dynamically as pen drifts vertically
            currentZoneDirection = resolveZone(yPx, viewportHeightPx)
            return null
        }

        // Falling edge: barrel button released while still hovering
        if (buttonPressed && !primaryBarrelPressed) {
            val heldDurationMs = (eventTimeMs - pressStartTimeMs).coerceAtLeast(0L)
            val wasContinuous = continuousActive
            val zone = resolveZone(yPx, viewportHeightPx).takeIf { it != ScrollDirection.NONE }
                ?: currentZoneDirection
            resetInternal(eventTimeMs, applyCooldown = true)

            if (mode == HoverButtonScrollMode.ZONE_TAP_HOLD &&
                !wasContinuous &&
                heldDurationMs < holdThresholdMs &&
                zone != ScrollDirection.NONE &&
                viewportHeightPx > 1f
            ) {
                val clampedStep = stepFraction.coerceIn(0.20f, 0.90f)
                val deltaPx = zone.sign * viewportHeightPx * clampedStep
                return Action.StepScroll(direction = zone, deltaPx = deltaPx, triggerHaptic = true)
            }
            return null
        }

        return null
    }

    /**
     * Drives smooth continuous scrolling on each frame (`Choreographer` / `withFrameNanos`)
     * while the user holds the barrel button in `ZONE_TAP_HOLD` mode.
     */
    fun onFrame(nowMs: Long, dtSeconds: Float): Action.ContinuousScroll? {
        if (!enabled || mode != HoverButtonScrollMode.ZONE_TAP_HOLD || !buttonPressed) return null
        if (dtSeconds <= 0f || dtSeconds > 0.25f || lastViewportHeightPx <= 1f) return null
        val heldMs = nowMs - pressStartTimeMs
        if (heldMs < holdThresholdMs) return null

        val dir = currentZoneDirection
        if (dir == ScrollDirection.NONE) return null

        val justStarted = !continuousActive
        continuousActive = true
        suppressedUntilMs = nowMs + cooldownMs

        // Progressive edge acceleration: 1.0x near inner boundary -> 1.9x near top/bottom viewport edge.
        val norm = (lastHoverY / lastViewportHeightPx).coerceIn(0f, 1f)
        val edgeProgress = when (dir) {
            ScrollDirection.UP -> ((TOP_ZONE_END - norm) / TOP_ZONE_END).coerceIn(0f, 1f)
            ScrollDirection.DOWN -> ((norm - BOTTOM_ZONE_START) / (1f - BOTTOM_ZONE_START)).coerceIn(0f, 1f)
            ScrollDirection.NONE -> 0f
        }
        val edgeMultiplier = 1.0f + 0.9f * edgeProgress * edgeProgress
        val basePxPerSec = lastViewportHeightPx * BASE_VIEWPORTS_PER_SECOND
        val speed = speedMultiplier.coerceIn(0.3f, 2.0f)
        val deltaPx = dir.sign * basePxPerSec * edgeMultiplier * speed * dtSeconds
        return Action.ContinuousScroll(direction = dir, deltaPx = deltaPx, justStarted = justStarted)
    }

    /**
     * Called immediately on `ACTION_DOWN` so touching the screen with the side button held
     * cancels hover-scroll cleanly with ZERO spurious step scroll and hands off to touch
     * `SPenButtonAction` (e.g. Eraser / Lasso).
     */
    fun onTouchDown(nowMs: Long): Action.Cancelled? {
        if (!buttonPressed && !continuousActive) return null
        val hadScroll = continuousActive
        resetInternal(nowMs, applyCooldown = hadScroll)
        return Action.Cancelled(CancelReason.TOUCH_HANDOFF)
    }

    fun onHoverExit(nowMs: Long): Action.Cancelled? {
        if (!buttonPressed && !continuousActive) return null
        val hadScroll = continuousActive
        resetInternal(nowMs, applyCooldown = hadScroll)
        return Action.Cancelled(CancelReason.HOVER_EXIT)
    }

    fun cancel(nowMs: Long): Action.Cancelled? {
        if (!buttonPressed && !continuousActive) return null
        resetInternal(nowMs, applyCooldown = true)
        return Action.Cancelled(CancelReason.EXPLICIT_CANCEL)
    }

    private fun resetInternal(nowMs: Long, applyCooldown: Boolean) {
        buttonPressed = false
        continuousActive = false
        pressStartTimeMs = 0L
        currentZoneDirection = ScrollDirection.NONE
        if (applyCooldown) {
            suppressedUntilMs = nowMs + cooldownMs
        }
    }

    companion object {
        const val TOP_ZONE_END = 0.40f
        const val BOTTOM_ZONE_START = 0.60f
        const val DEFAULT_HOLD_THRESHOLD_MS = 280L
        const val DEFAULT_COOLDOWN_MS = 300L
        const val DEFAULT_STEP_FRACTION = 0.35f
        const val DEFAULT_SPEED_MULTIPLIER = 1.0f
        private const val BASE_VIEWPORTS_PER_SECOND = 0.35f
        private const val DRAG_PAN_SLOP_PX = 1.5f
        private const val HOVER_DRAG_GAIN = 0.90f
    }
}
