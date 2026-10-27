package com.lexpira.core.input

/**
 * Gesture arbitration and hover-session state machine for stylus input.
 *
 * Pure Kotlin (JVM-testable). Responsibilities:
 * - hover enter/move/exit session tracking with dwell-based word-lookup eligibility,
 * - pen/finger arbitration: while the pen is active, finger input is rejected (palm
 *   rejection is ultimately device-side; this is the app-side guarantee),
 * - eraser recognition,
 * - ACTION_CANCEL / FLAG_CANCELED handling: any cancellation resets the machine and
 *   ends open sessions with `cancelled = true`,
 * - historical point batching forwarded to stroke consumers.
 */
class StylusGestureController(
    private val hoverDwellMillis: Long = DEFAULT_DWELL_MILLIS,
    private val wordLookupDebounceMillis: Long = DEFAULT_DEBOUNCE_MILLIS,
    /** How long after pen activity finger input keeps being ignored. */
    private val palmRejectionWindowMillis: Long = DEFAULT_PALM_WINDOW_MILLIS,
) {

    sealed interface Effect {
        data class HoverSessionStarted(val x: Float, val y: Float) : Effect

        /** Hover moved; [wordLookupEligible] true when a word hit-test should run now. */
        data class HoverMoved(
            val x: Float,
            val y: Float,
            val wordLookupEligible: Boolean,
        ) : Effect

        data class HoverSessionEnded(val reason: EndReason) : Effect

        data class StrokeStarted(val x: Float, val y: Float, val toolKind: StylusToolKind) : Effect

        data class StrokeProgress(val points: List<HistoricalPoint>, val x: Float, val y: Float) : Effect

        data class StrokeEnded(val cancelled: Boolean) : Effect

        /** Finger/other input ignored because the pen owns the interaction. */
        data class InputRejected(val toolKind: StylusToolKind) : Effect
    }

    enum class EndReason { EXIT, CANCEL, PEN_DOWN, RESET }

    private var hovering = false
    private var strokeActive = false
    private var activeTool: StylusToolKind = StylusToolKind.UNKNOWN
    private var hoverStartMillis = 0L
    private var lastWordLookupMillis = 0L
    private var lastPenActivityMillis = Long.MIN_VALUE

    val isHovering: Boolean get() = hovering
    val isStrokeActive: Boolean get() = strokeActive

    fun onEvent(event: StylusEvent): List<Effect> {
        val effects = ArrayList<Effect>(3)

        if (event.cancelled || event.type == StylusEvent.Type.CANCEL) {
            effects += cancelAll()
            return effects
        }

        if (event.isPen) {
            lastPenActivityMillis = event.eventTimeMillis
        } else if (event.toolKind == StylusToolKind.FINGER && isPenOwning(event.eventTimeMillis)) {
            // Palm rejection: the pen owns the interaction right now.
            effects += Effect.InputRejected(event.toolKind)
            return effects
        }

        when (event.type) {
            StylusEvent.Type.HOVER_ENTER -> {
                if (strokeActive) {
                    effects += endStroke(cancelled = true)
                }
                hovering = true
                hoverStartMillis = event.eventTimeMillis
                lastWordLookupMillis = 0L
                effects += Effect.HoverSessionStarted(event.x, event.y)
            }

            StylusEvent.Type.HOVER_MOVE -> {
                if (!hovering) {
                    hovering = true
                    hoverStartMillis = event.eventTimeMillis
                    effects += Effect.HoverSessionStarted(event.x, event.y)
                }
                val eligible = isWordLookupDue(event.eventTimeMillis)
                if (eligible) lastWordLookupMillis = event.eventTimeMillis
                effects += Effect.HoverMoved(event.x, event.y, eligible)
            }

            StylusEvent.Type.HOVER_EXIT -> {
                if (hovering) {
                    hovering = false
                    effects += Effect.HoverSessionEnded(EndReason.EXIT)
                }
            }

            StylusEvent.Type.DOWN -> {
                if (hovering) {
                    hovering = false
                    effects += Effect.HoverSessionEnded(EndReason.PEN_DOWN)
                }
                if (strokeActive) {
                    effects += endStroke(cancelled = true)
                }
                strokeActive = true
                activeTool = event.toolKind
                effects += Effect.StrokeStarted(event.x, event.y, event.toolKind)
                if (event.historical.isNotEmpty()) {
                    effects += Effect.StrokeProgress(event.historical, event.x, event.y)
                }
            }

            StylusEvent.Type.MOVE -> {
                if (strokeActive) {
                    effects += Effect.StrokeProgress(event.historical, event.x, event.y)
                }
            }

            StylusEvent.Type.UP -> {
                if (strokeActive) {
                    effects += Effect.StrokeProgress(event.historical, event.x, event.y)
                    effects += endStroke(cancelled = false)
                }
            }

            StylusEvent.Type.CANCEL -> effects += cancelAll()
        }
        return effects
    }

    /** Resets all state (e.g. on lifecycle teardown or document switch). */
    fun reset(): List<Effect> = cancelAll()

    private fun cancelAll(): List<Effect> {
        val effects = ArrayList<Effect>(2)
        if (strokeActive) {
            effects += endStroke(cancelled = true)
        }
        if (hovering) {
            hovering = false
            effects += Effect.HoverSessionEnded(EndReason.CANCEL)
        }
        activeTool = StylusToolKind.UNKNOWN
        return effects
    }

    private fun endStroke(cancelled: Boolean): Effect {
        strokeActive = false
        activeTool = StylusToolKind.UNKNOWN
        return Effect.StrokeEnded(cancelled)
    }

    private fun isPenOwning(eventTimeMillis: Long): Boolean {
        if (strokeActive && activeTool != StylusToolKind.FINGER) return true
        if (lastPenActivityMillis == Long.MIN_VALUE) return false
        return eventTimeMillis - lastPenActivityMillis <= palmRejectionWindowMillis
    }

    private fun isWordLookupDue(eventTimeMillis: Long): Boolean {
        if (eventTimeMillis - hoverStartMillis < hoverDwellMillis) return false
        return eventTimeMillis - lastWordLookupMillis >= wordLookupDebounceMillis
    }

    companion object {
        const val DEFAULT_DWELL_MILLIS = 250L
        const val DEFAULT_DEBOUNCE_MILLIS = 120L
        const val DEFAULT_PALM_WINDOW_MILLIS = 500L
    }
}