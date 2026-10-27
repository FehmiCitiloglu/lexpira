package com.lexpira.core.input

/**
 * Stylus foundation: device capability discovery and normalized input events.
 * Nothing here reports a capability that has not been observed on the actual device —
 * [StylusCapabilities] is filled from real [android.view.InputDevice] data at runtime.
 */

enum class StylusToolKind { FINGER, STYLUS, ERASER, MOUSE, UNKNOWN }

/**
 * Capabilities actually observed for the input device behind a stream of events.
 * The diagnostics screen shows exactly these values.
 */
data class StylusCapabilities(
    val deviceId: Int,
    val deviceName: String,
    val toolKinds: Set<StylusToolKind> = emptySet(),
    val hasPressure: Boolean = false,
    val hasTilt: Boolean = false,
    val hasOrientation: Boolean = false,
    val hasDistance: Boolean = false,
    val hasHover: Boolean = false,
    val hasButtons: Boolean = false,
    val hasEraser: Boolean = false,
    val hasHistoricalEvents: Boolean = false,
    val maxPressure: Float? = null,
) {
    companion object {
        val EMPTY = StylusCapabilities(deviceId = -1, deviceName = "none")
    }
}

/** One point from the batched historical stream (low-latency path). */
data class HistoricalPoint(
    val x: Float,
    val y: Float,
    val pressure: Float,
    val eventTimeMillis: Long,
)

/**
 * A normalized stylus/touch/mouse event. Decoded from [android.view.MotionEvent] by
 * [StylusInputSource]; the shape is platform-free so gesture logic is JVM-testable.
 */
data class StylusEvent(
    val type: Type,
    val x: Float,
    val y: Float,
    val eventTimeMillis: Long,
    val toolKind: StylusToolKind,
    val pressure: Float = 0f,
    val tiltRadians: Float = 0f,
    val orientationRadians: Float = 0f,
    val distance: Float = 0f,
    val buttons: Int = BUTTON_NONE,
    val deviceId: Int = -1,
    /** Batched points between the previous event and this one. */
    val historical: List<HistoricalPoint> = emptyList(),
    /** True when the framework cancelled the gesture (FLAG_CANCELED / ACTION_CANCEL). */
    val cancelled: Boolean = false,
) {
    enum class Type { HOVER_ENTER, HOVER_MOVE, HOVER_EXIT, DOWN, MOVE, UP, CANCEL }

    val isPen: Boolean get() = toolKind == StylusToolKind.STYLUS || toolKind == StylusToolKind.ERASER

    companion object {
        const val BUTTON_NONE = 0
        const val BUTTON_PRIMARY = 1
        const val BUTTON_SECONDARY = 2
    }
}

/** Normalized device/stream description source. */
interface StylusInputSource {
    /** Capabilities observed for the device that produced [deviceId]. */
    fun capabilitiesFor(deviceId: Int): StylusCapabilities

    /** Decodes one platform event batch into a normalized [StylusEvent]. */
    fun decode(event: android.view.MotionEvent): StylusEvent
}