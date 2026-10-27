package com.lexpira.core.input

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch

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
) {

    sealed interface Output {
        data class PopupRequested(val result: HoverWordResult.Candidate) : Output
        object PopupDismissed : Output
    }

    private val _outputs = MutableSharedFlow<Output>(replay = 0, extraBufferCapacity = 16)
    val outputs: SharedFlow<Output> = _outputs

    private var lookupJob: Job? = null

    fun onEvent(event: StylusEvent) {
        val effects = gestureController.onEvent(event)
        for (effect in effects) {
            when (effect) {
                is StylusGestureController.Effect.HoverSessionStarted -> dismiss()
                is StylusGestureController.Effect.HoverMoved -> {
                    if (effect.wordLookupEligible) scheduleLookup(effect.x, effect.y)
                }
                is StylusGestureController.Effect.HoverSessionEnded -> dismiss()
                is StylusGestureController.Effect.StrokeStarted -> dismiss()
                is StylusGestureController.Effect.StrokeEnded -> Unit
                is StylusGestureController.Effect.StrokeProgress -> Unit
                is StylusGestureController.Effect.InputRejected -> Unit
            }
        }
    }

    /** Explicit user dismissal (e.g. tapping outside the popup). */
    fun dismissPopup() = dismiss()

    /** Cancels in-flight work; call on lifecycle teardown or document close. */
    fun dispose() {
        lookupJob?.cancel()
        lookupJob = null
    }

    private fun dismiss() {
        lookupJob?.cancel()
        lookupJob = null
        _outputs.tryEmit(Output.PopupDismissed)
    }

    private fun scheduleLookup(x: Float, y: Float) {
        lookupJob?.cancel()
        lookupJob = scope.launch {
            when (val result = resolver.resolve(x, y)) {
                is HoverWordResult.Candidate -> _outputs.emit(Output.PopupRequested(result))
                HoverWordResult.None -> Unit
            }
        }
    }
}