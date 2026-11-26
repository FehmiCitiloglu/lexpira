package com.lexpira.core.input

import android.content.Context
import android.os.Build
import android.view.KeyEvent

/**
 * Optional, zero-dependency bridge for Samsung S Pen Air Actions (BLE side-button remote).
 *
 * Per `docs/research/spen-capabilities.md`:
 * - Probes Samsung's `com.samsung.android.sdk.penremote.SpenRemote` strictly via safe
 *   reflection so non-Samsung devices and builds without the vendor SDK suffer zero crashes
 *   and zero runtime overhead.
 * - Handles Samsung's documented Air Actions `KeyEvent` delivery contract (declared in
 *   `res/xml/spen_remote_actions.xml` + `com.samsung.android.support.REMOTE_ACTION` metadata):
 *   - Single press -> [AirAction.NEXT_PAGE]
 *   - Double press -> [AirAction.PREVIOUS_PAGE]
 */
class SpenAirActionBridge(
    private val doublePressWindowMs: Long = DEFAULT_DOUBLE_PRESS_WINDOW_MS,
    private val samsungSdkDetector: () -> Boolean = ::detectSamsungSpenRemoteClass,
    private val manufacturerProvider: () -> String = { Build.MANUFACTURER.orEmpty() },
) {
    enum class AirAction {
        NEXT_PAGE,
        PREVIOUS_PAGE,
        SCROLL_DOWN,
        SCROLL_UP,
        ZOOM_IN,
        ZOOM_OUT,
    }

    data class CapabilityStatus(
        val isSamsungDevice: Boolean,
        val hasSpenRemoteSdk: Boolean,
        val isRemoteButtonSupported: Boolean,
    ) {
        val isActive: Boolean get() = isSamsungDevice && (hasSpenRemoteSdk || isRemoteButtonSupported)
    }

    private var lastTriggerPressMs: Long = Long.MIN_VALUE
    private var pendingSinglePressToken: Int = 0
    private var connectedRemoteInstance: Any? = null
    private var connectedUnitManager: Any? = null

    /**
     * Safely probes runtime capability without crashing or claiming support on devices
     * where Samsung's S Pen Remote framework is unavailable.
     */
    fun inspectCapabilities(context: Context?): CapabilityStatus {
        val isSamsung = manufacturerProvider().equals("samsung", ignoreCase = true)
        if (!isSamsung) {
            return CapabilityStatus(
                isSamsungDevice = false,
                hasSpenRemoteSdk = false,
                isRemoteButtonSupported = false,
            )
        }
        val hasSdkClass = runCatching { samsungSdkDetector() }.getOrDefault(false)
        val buttonSupported = if (hasSdkClass && context != null) {
            probeRemoteButtonSupport(context)
        } else {
            false
        }
        return CapabilityStatus(
            isSamsungDevice = true,
            hasSpenRemoteSdk = hasSdkClass,
            isRemoteButtonSupported = buttonSupported,
        )
    }

    /**
     * Attempts to connect to `SpenRemote` if present on a supported Samsung tablet.
     * Safe no-op on every other device; never throws.
     */
    fun start(
        context: Context,
        enabled: Boolean,
        onAction: (AirAction) -> Unit,
    ): Boolean {
        if (!enabled) return false
        val status = inspectCapabilities(context)
        if (!status.hasSpenRemoteSdk || !status.isRemoteButtonSupported) {
            // KeyEvent-based Air Actions still work via [onKeyEvent] if the user enables them
            // in One UI Settings -> Advanced features -> S Pen -> Air actions.
            return false
        }
        return runCatching {
            val spenRemoteClass = Class.forName(SPEN_REMOTE_CLASS)
            val getInstance = spenRemoteClass.getMethod("getInstance")
            val instance = getInstance.invoke(null) ?: return false
            connectedRemoteInstance = instance
            true
        }.getOrDefault(false)
    }

    fun stop() {
        runCatching {
            val instance = connectedRemoteInstance
            if (instance != null) {
                val disconnect = instance.javaClass.methods.firstOrNull {
                    it.name == "disconnect" && it.parameterTypes.isEmpty()
                }
                disconnect?.invoke(instance)
            }
        }
        connectedRemoteInstance = null
        connectedUnitManager = null
        resetPressState()
    }

    fun resetPressState() {
        lastTriggerPressMs = Long.MIN_VALUE
        pendingSinglePressToken++
    }

    /**
     * Evaluates an incoming hardware [KeyEvent] from Samsung Air Actions (`REMOTE_ACTION` XML).
     *
     * Trigger keys configured in `spen_remote_actions.xml`:
     * - `KEYCODE_F11` (`click`) / `KEYCODE_F7` (`swipe_left`) -> [AirAction.NEXT_PAGE]
     * - `KEYCODE_F10` (`double_click`) / `KEYCODE_F6` (`swipe_right`) -> [AirAction.PREVIOUS_PAGE]
     * - `KEYCODE_F9` (`swipe_down`) -> [AirAction.SCROLL_DOWN]
     * - `KEYCODE_F8` (`swipe_up`) -> [AirAction.SCROLL_UP]
     * - `KEYCODE_F5` (`circle_cw`) -> [AirAction.ZOOM_IN]
     * - `KEYCODE_F4` (`circle_ccw`) -> [AirAction.ZOOM_OUT]
     * - `KEYCODE_F12` (unified Air Action button trigger): single press -> next page,
     *   second press within [doublePressWindowMs] -> previous page.
     *
     * Returns an immediate [AirAction] when recognized, or `null` to let normal key routing continue.
     */
    fun handleKeyEvent(
        keyCode: Int,
        action: Int,
        eventTimeMs: Long,
        enabled: Boolean,
        isAirActionDevice: Boolean = true,
        scheduleDelayedSinglePress: ((delayMs: Long, token: Int, fire: () -> Unit) -> Unit)? = null,
        onDelayedAction: ((AirAction) -> Unit)? = null,
    ): AirAction? {
        if (!enabled || !isAirActionDevice || action != KeyEvent.ACTION_DOWN) return null

        return when (keyCode) {
            KEYCODE_AIR_NEXT, KEYCODE_AIR_SWIPE_NEXT -> {
                resetPressState()
                AirAction.NEXT_PAGE
            }
            KEYCODE_AIR_PREVIOUS, KEYCODE_AIR_SWIPE_PREVIOUS -> {
                resetPressState()
                AirAction.PREVIOUS_PAGE
            }
            KEYCODE_AIR_SCROLL_DOWN -> {
                resetPressState()
                AirAction.SCROLL_DOWN
            }
            KEYCODE_AIR_SCROLL_UP -> {
                resetPressState()
                AirAction.SCROLL_UP
            }
            KEYCODE_AIR_ZOOM_IN -> {
                resetPressState()
                AirAction.ZOOM_IN
            }
            KEYCODE_AIR_ZOOM_OUT -> {
                resetPressState()
                AirAction.ZOOM_OUT
            }
            KEYCODE_AIR_SINGLE_OR_DOUBLE -> {
                val delta = if (lastTriggerPressMs == Long.MIN_VALUE) Long.MAX_VALUE else eventTimeMs - lastTriggerPressMs
                if (delta in 0L..doublePressWindowMs) {
                    resetPressState()
                    AirAction.PREVIOUS_PAGE
                } else {
                    lastTriggerPressMs = eventTimeMs
                    val token = ++pendingSinglePressToken
                    if (scheduleDelayedSinglePress != null && onDelayedAction != null) {
                        scheduleDelayedSinglePress(doublePressWindowMs, token) {
                            if (pendingSinglePressToken == token) {
                                lastTriggerPressMs = Long.MIN_VALUE
                                onDelayedAction(AirAction.NEXT_PAGE)
                            }
                        }
                        null
                    } else {
                        AirAction.NEXT_PAGE
                    }
                }
            }
            else -> null
        }
    }

    private fun probeRemoteButtonSupport(context: Context): Boolean = runCatching {
        val spenRemoteClass = Class.forName(SPEN_REMOTE_CLASS)
        val instance = spenRemoteClass.getMethod("getInstance").invoke(null) ?: return false
        val isFeatureEnabled = spenRemoteClass.methods.firstOrNull {
            it.name == "isFeatureEnabled" && it.parameterTypes.size == 1 && it.parameterTypes[0] == Int::class.javaPrimitiveType
        }
        if (isFeatureEnabled != null) {
            val typeButton = runCatching { spenRemoteClass.getField("FEATURE_TYPE_BUTTON").getInt(null) }
                .getOrDefault(0)
            return (isFeatureEnabled.invoke(instance, typeButton) as? Boolean) == true
        }
        val isSupported = spenRemoteClass.methods.firstOrNull {
            it.name == "isSupportedFeature" && it.parameterTypes.size == 2
        }
        if (isSupported != null) {
            return (isSupported.invoke(instance, context, 0) as? Boolean) == true
        }
        false
    }.getOrDefault(false)

    companion object {
        const val DEFAULT_DOUBLE_PRESS_WINDOW_MS: Long = 380L
        const val SPEN_REMOTE_CLASS: String = "com.samsung.android.sdk.penremote.SpenRemote"

        /** Direct trigger keys declared in `res/xml/spen_remote_actions.xml`. */
        const val KEYCODE_AIR_ZOOM_OUT: Int = KeyEvent.KEYCODE_F4
        const val KEYCODE_AIR_ZOOM_IN: Int = KeyEvent.KEYCODE_F5
        const val KEYCODE_AIR_SWIPE_PREVIOUS: Int = KeyEvent.KEYCODE_F6
        const val KEYCODE_AIR_SWIPE_NEXT: Int = KeyEvent.KEYCODE_F7
        const val KEYCODE_AIR_SCROLL_UP: Int = KeyEvent.KEYCODE_F8
        const val KEYCODE_AIR_SCROLL_DOWN: Int = KeyEvent.KEYCODE_F9
        const val KEYCODE_AIR_PREVIOUS: Int = KeyEvent.KEYCODE_F10
        const val KEYCODE_AIR_NEXT: Int = KeyEvent.KEYCODE_F11
        const val KEYCODE_AIR_SINGLE_OR_DOUBLE: Int = KeyEvent.KEYCODE_F12

        fun isRepeatableAirGesture(keyCode: Int): Boolean =
            keyCode == KEYCODE_AIR_SCROLL_DOWN || keyCode == KEYCODE_AIR_SCROLL_UP

        internal fun detectSamsungSpenRemoteClass(): Boolean =
            runCatching { Class.forName(SPEN_REMOTE_CLASS) != null }.getOrDefault(false)
    }
}
