package com.lexpira.core.input

import android.os.Build
import android.view.InputDevice
import android.view.MotionEvent

/**
 * [StylusInputSource] over the public Android input framework.
 *
 * Capabilities are (re)evaluated from [InputDevice] data AND updated with what is
 * actually observed in the event stream (hover, history, tool kinds, eraser), so the
 * diagnostics screen never claims unobserved hardware features.
 */
class AndroidStylusInputSource : StylusInputSource {

    private data class Observed(
        val toolKinds: MutableSet<StylusToolKind> = mutableSetOf(),
        var hover: Boolean = false,
        var historical: Boolean = false,
        var eraser: Boolean = false,
        var buttons: Boolean = false,
    )

    private val detected = HashMap<Int, StylusCapabilities>()
    private val observed = HashMap<Int, Observed>()

    override fun capabilitiesFor(deviceId: Int): StylusCapabilities {
        val base = detected.getOrPut(deviceId) { detect(deviceId) }
        val obs = observed[deviceId] ?: return base
        return base.copy(
            toolKinds = (base.toolKinds + obs.toolKinds),
            hasHover = base.hasHover || obs.hover,
            hasHistoricalEvents = base.hasHistoricalEvents || obs.historical,
            hasEraser = base.hasEraser || obs.eraser,
            hasButtons = base.hasButtons || obs.buttons,
        )
    }

    override fun decode(event: MotionEvent): StylusEvent {
        val pointerIndex = event.actionIndex
        val toolKind = toolKindOf(event.getToolType(pointerIndex))
        val deviceId = event.deviceId
        val obs = observed.getOrPut(deviceId) { Observed() }
        obs.toolKinds += toolKind

        val type = when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> StylusEvent.Type.DOWN
            MotionEvent.ACTION_MOVE -> StylusEvent.Type.MOVE
            MotionEvent.ACTION_HOVER_ENTER -> {
                obs.hover = true
                StylusEvent.Type.HOVER_ENTER
            }
            MotionEvent.ACTION_HOVER_MOVE -> {
                obs.hover = true
                StylusEvent.Type.HOVER_MOVE
            }
            MotionEvent.ACTION_HOVER_EXIT -> {
                obs.hover = true
                StylusEvent.Type.HOVER_EXIT
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> StylusEvent.Type.UP
            MotionEvent.ACTION_CANCEL -> StylusEvent.Type.CANCEL
            else -> StylusEvent.Type.MOVE
        }

        val historySize = event.historySize
        val historical = ArrayList<HistoricalPoint>(historySize)
        for (h in 0 until historySize) {
            historical += HistoricalPoint(
                x = event.getHistoricalX(pointerIndex, h),
                y = event.getHistoricalY(pointerIndex, h),
                pressure = event.getHistoricalPressure(pointerIndex, h),
                eventTimeMillis = event.getHistoricalEventTime(h),
            )
        }
        if (historical.isNotEmpty()) obs.historical = true

        val buttons = buttonMaskOf(event.buttonState)
        if (buttons != StylusEvent.BUTTON_NONE) obs.buttons = true
        if (toolKind == StylusToolKind.ERASER) obs.eraser = true

        return StylusEvent(
            type = type,
            x = event.getX(pointerIndex),
            y = event.getY(pointerIndex),
            eventTimeMillis = event.eventTime,
            toolKind = toolKind,
            pressure = event.getAxisValue(MotionEvent.AXIS_PRESSURE, pointerIndex),
            tiltRadians = event.getAxisValue(MotionEvent.AXIS_TILT, pointerIndex),
            orientationRadians = event.getAxisValue(MotionEvent.AXIS_ORIENTATION, pointerIndex),
            distance = event.getAxisValue(MotionEvent.AXIS_DISTANCE, pointerIndex),
            buttons = buttons,
            deviceId = deviceId,
            historical = historical,
            cancelled = type == StylusEvent.Type.CANCEL || isCanceledFlag(event),
        )
    }

    private fun isCanceledFlag(event: MotionEvent): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            (event.flags and MotionEvent.FLAG_CANCELED) != 0
        } else {
            false
        }
    }

    private fun toolKindOf(toolType: Int): StylusToolKind = when (toolType) {
        MotionEvent.TOOL_TYPE_STYLUS -> StylusToolKind.STYLUS
        MotionEvent.TOOL_TYPE_ERASER -> StylusToolKind.ERASER
        MotionEvent.TOOL_TYPE_MOUSE -> StylusToolKind.MOUSE
        MotionEvent.TOOL_TYPE_FINGER -> StylusToolKind.FINGER
        else -> StylusToolKind.UNKNOWN
    }

    private fun buttonMaskOf(buttonState: Int): Int {
        var mask = StylusEvent.BUTTON_NONE
        if (buttonState and (MotionEvent.BUTTON_STYLUS_PRIMARY or MotionEvent.BUTTON_PRIMARY) != 0) {
            mask = mask or StylusEvent.BUTTON_PRIMARY
        }
        if (buttonState and MotionEvent.BUTTON_STYLUS_SECONDARY != 0) {
            mask = mask or StylusEvent.BUTTON_SECONDARY
        }
        return mask
    }

    private fun detect(deviceId: Int): StylusCapabilities {
        val device = InputDevice.getDevice(deviceId)
            ?: return StylusCapabilities.EMPTY.copy(deviceId = deviceId, deviceName = "unknown")

        val toolKinds = mutableSetOf<StylusToolKind>()
        if (device.supportsSource(InputDevice.SOURCE_STYLUS)) toolKinds += StylusToolKind.STYLUS
        if (device.supportsSource(InputDevice.SOURCE_TOUCHSCREEN)) toolKinds += StylusToolKind.FINGER
        if (device.supportsSource(InputDevice.SOURCE_MOUSE)) toolKinds += StylusToolKind.MOUSE

        val ranges = device.motionRanges
        fun hasAxis(axis: Int): Boolean = ranges.any { it.axis == axis }

        val hasPressure = hasAxis(MotionEvent.AXIS_PRESSURE)
        val maxPressure = ranges.firstOrNull { it.axis == MotionEvent.AXIS_PRESSURE }?.max

        return StylusCapabilities(
            deviceId = deviceId,
            deviceName = device.name ?: "device-$deviceId",
            toolKinds = toolKinds,
            hasPressure = hasPressure,
            hasTilt = hasAxis(MotionEvent.AXIS_TILT),
            hasOrientation = hasAxis(MotionEvent.AXIS_ORIENTATION),
            hasDistance = hasAxis(MotionEvent.AXIS_DISTANCE),
            hasHover = device.supportsSource(InputDevice.SOURCE_STYLUS) ||
                device.supportsSource(InputDevice.SOURCE_MOUSE),
            // Buttons/eraser are only reported once actually observed in the stream.
            hasButtons = false,
            hasEraser = false,
            hasHistoricalEvents = false,
            maxPressure = maxPressure?.takeIf { it > 0f },
        )
    }
}