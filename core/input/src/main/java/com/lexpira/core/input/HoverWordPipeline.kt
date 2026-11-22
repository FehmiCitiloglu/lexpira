package com.lexpira.core.input

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

/**
 * Hover-to-word pipeline:
 * stylus hover → viewport coordinates → PDF page coordinates → text geometry →
 * candidate word → sentence extraction → compact popup request.
 *
 * The pipeline is deliberately conservative: when geometry cannot determine a word
 * reliably the resolver returns [HoverWordResult.None] and NO popup is shown.
 * Lookups are local-only; nothing here touches the network. Each new hover position
 * cancels the previous in-flight lookup, and leaving the hover session dismisses the
 * popup immediately.
 */
sealed interface HoverWordResult {
    data class Candidate(
        val word: String,
        val sentence: String?,
        val anchorX: Float,
        val anchorY: Float,
        val pageIndex: Int = -1,
        val charStart: Int = -1,
        val charEnd: Int = -1,
        val bounds: com.lexpira.core.document.PageRect? = null,
        val fromOcr: Boolean = false,
    ) : HoverWordResult

    /** No reliable word at this location — callers must not guess. */
    object None : HoverWordResult
}

fun interface HoverWordResolver {
    suspend fun resolve(viewportX: Float, viewportY: Float): HoverWordResult
}

class HoverWordPipeline(
    private val scope: CoroutineScope,
    private val resolver: HoverWordResolver,
    private val gestureController: StylusGestureController = StylusGestureController(),
    private val dwellMillis: Long = 300,
    private val movementTolerancePx: Float = 8f,
) {

    sealed interface Output {
        data class PopupRequested(val result: HoverWordResult.Candidate) : Output
        object PopupDismissed : Output
    }

    private val _outputs = MutableSharedFlow<Output>(replay = 0, extraBufferCapacity = 16)
    val outputs: SharedFlow<Output> = _outputs

    private var lookupJob: Job? = null
    private var target: Pair<Float, Float>? = null
    private var lastResolvedWasMiss = false
    private var generation = 0L
    @Volatile
    private var popupPinned = false

    val isPopupPinned: Boolean get() = popupPinned

    /** Pins or unpins the active hover popup while the stylus/pointer is over the popup card. */
    fun setPopupPinned(pinned: Boolean) {
        val wasPinned = popupPinned
        popupPinned = pinned
        if (pinned) {
            ++generation
            lookupJob?.cancel()
            lookupJob = null
            lastResolvedWasMiss = false
        } else if (wasPinned) {
            // Reset stale pre-pin target so the next hover event outside the card resolves immediately.
            target = null
            lastResolvedWasMiss = false
        }
    }

    fun onEvent(event: StylusEvent) {
        val effects = gestureController.onEvent(event)
        for (effect in effects) {
            when (effect) {
                is StylusGestureController.Effect.HoverSessionStarted -> {
                    if (!popupPinned) {
                        scheduleLookup(effect.x, effect.y)
                    }
                }
                is StylusGestureController.Effect.HoverMoved -> {
                    if (!popupPinned) {
                        val previous = target
                        val effectiveTolerance = if (lastResolvedWasMiss) {
                            (movementTolerancePx * 0.35f).coerceAtMost(5f)
                        } else {
                            movementTolerancePx
                        }
                        if (previous == null || kotlin.math.hypot(effect.x - previous.first, effect.y - previous.second) > effectiveTolerance) {
                            scheduleLookup(effect.x, effect.y)
                        }
                    }
                }
                is StylusGestureController.Effect.HoverSessionEnded -> {
                    if (!popupPinned) dismiss()
                }
                is StylusGestureController.Effect.StrokeStarted -> {
                    popupPinned = false
                    dismiss()
                }
                is StylusGestureController.Effect.StrokeEnded -> Unit
                is StylusGestureController.Effect.StrokeProgress -> Unit
                is StylusGestureController.Effect.InputRejected -> Unit
            }
        }
    }

    /** Explicit user dismissal (e.g. tapping outside the popup). */
    fun dismissPopup() {
        popupPinned = false
        dismiss()
    }

    /** Cancels any pending hover dwell lookup silently without emitting dismissal churn. */
    fun cancelPendingLookup() {
        if (lookupJob == null && target == null) return
        ++generation
        lookupJob?.cancel()
        lookupJob = null
        target = null
        lastResolvedWasMiss = false
    }

    /** Cancels in-flight work; call on lifecycle teardown or document close. */
    fun dispose() {
        ++generation
        lookupJob?.cancel()
        lookupJob = null
        target = null
        lastResolvedWasMiss = false
        gestureController.reset()
    }

    private fun dismiss() {
        ++generation
        lookupJob?.cancel()
        lookupJob = null
        target = null
        lastResolvedWasMiss = false
        _outputs.tryEmit(Output.PopupDismissed)
    }

    private fun scheduleLookup(x: Float, y: Float) {
        lookupJob?.cancel()
        target = x to y
        lastResolvedWasMiss = false
        val token = ++generation
        lookupJob = scope.launch {
            delay(dwellMillis)
            if (token != generation || popupPinned) return@launch
            when (val result = resolver.resolve(x, y)) {
                is HoverWordResult.Candidate -> if (token == generation && !popupPinned) {
                    lastResolvedWasMiss = false
                    _outputs.emit(Output.PopupRequested(result))
                }
                HoverWordResult.None -> if (token == generation && !popupPinned) {
                    lastResolvedWasMiss = true
                    _outputs.emit(Output.PopupDismissed)
                }
            }
        }
    }
}
