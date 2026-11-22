package com.lexpira.core.ink

import android.content.Context
import android.graphics.Matrix
import android.view.MotionEvent
import android.view.View
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.authoring.InProgressStrokesFinishedListener
import androidx.ink.authoring.InProgressStrokesView
import androidx.ink.strokes.Stroke
import kotlin.math.abs

/**
 * Seam around [InProgressStrokesView] so wet-ink handoff, pointerId routing, and
 * cancellation can be exercised directly in JVM unit tests without loading native
 * Android `.so` libraries on the host OS.
 */
internal interface WetStrokeSurface {
    val view: View
    fun setFinishedListener(listener: ((Map<InProgressStrokeId, Stroke?>) -> Unit)?)
    fun removeFinishedStrokes(strokeIds: Set<InProgressStrokeId>)
    fun startStroke(event: MotionEvent, pointerId: Int, scaledBrush: BrushSpec): InProgressStrokeId
    fun startStroke(
        event: MotionEvent,
        pointerId: Int,
        brushSpec: BrushSpec,
        pageToViewTransform: InkAffineTransform?,
    ): InProgressStrokeId = startStroke(event, pointerId, brushSpec)
    fun addToStroke(event: MotionEvent, pointerId: Int, strokeId: InProgressStrokeId)
    fun addToStroke(
        event: MotionEvent,
        pointerId: Int,
        strokeId: InProgressStrokeId,
        prediction: MotionEvent?,
    ) = addToStroke(event, pointerId, strokeId)
    fun finishStroke(event: MotionEvent, pointerId: Int, strokeId: InProgressStrokeId)
    fun cancelStroke(strokeId: InProgressStrokeId, event: MotionEvent?)
    fun cancelUnfinishedStrokes()
    fun hasUnfinishedStrokes(): Boolean
    fun eagerInit() = Unit
    fun requestHandoff() = Unit
}

internal class AndroidInProgressWetSurface(
    context: Context,
) : WetStrokeSurface {
    @Suppress("RestrictedApi")
    private val wetView = InProgressStrokesView(context).apply {
        textureBitmapStore = LexpiraTextureBitmapStore.shared
        // Coalesce rapid strokes (letters/dots/crossbars) in the low-latency front buffer so
        // mid-word pauses never force HWUI buffer swaps/5-frame freezes, while longer natural
        // pauses, scrolls, or tool switches hand off promptly.
        handoffDebounceTimeMs = HANDOFF_DEBOUNCE_MS
    }
    private var activeListener: InProgressStrokesFinishedListener? = null
    private var initialized = false
    private val activeStrokeIds = HashSet<InProgressStrokeId>()
    private val pendingCohortStrokeIds = HashSet<InProgressStrokeId>()

    override val view: View get() = wetView

    override fun eagerInit() {
        if (initialized) return
        initialized = true
        LexpiraTextureBitmapStore.shared.preloadAll()
        wetView.eagerInit()
    }

    @Suppress("RestrictedApi")
    override fun requestHandoff() {
        // Never set cohortHandoffAsap=true when nothing is awaiting handoff, because
        // InProgressStrokesManager only clears it on the next handOffFinishedStrokes call.
        if (pendingCohortStrokeIds.isNotEmpty() || wetView.hasUnfinishedStrokes()) {
            wetView.requestHandoff()
        }
    }

    override fun setFinishedListener(listener: ((Map<InProgressStrokeId, Stroke?>) -> Unit)?) {
        activeListener?.let { wetView.removeFinishedStrokesListener(it) }
        if (listener == null) {
            activeListener = null
        } else {
            val wrapped = object : InProgressStrokesFinishedListener {
                override fun onStrokesFinished(strokes: Map<InProgressStrokeId, Stroke>) {
                    activeStrokeIds.removeAll(strokes.keys)
                    pendingCohortStrokeIds.removeAll(strokes.keys)
                    listener(strokes)
                }
            }
            activeListener = wrapped
            wetView.addFinishedStrokesListener(wrapped)
        }
    }

    override fun removeFinishedStrokes(strokeIds: Set<InProgressStrokeId>) {
        wetView.removeFinishedStrokes(strokeIds)
    }

    override fun startStroke(event: MotionEvent, pointerId: Int, scaledBrush: BrushSpec): InProgressStrokeId =
        startStroke(event, pointerId, scaledBrush, pageToViewTransform = null)

    override fun startStroke(
        event: MotionEvent,
        pointerId: Int,
        brushSpec: BrushSpec,
        pageToViewTransform: InkAffineTransform?,
    ): InProgressStrokeId {
        val brush = InkBrushFactory.createBrush(brushSpec)
        val strokeToWorld = pageToViewTransform
            ?.takeIf { isInvertibleTransform(it) }
            ?.toAndroidMatrix()
            ?: Matrix()
        val id = wetView.startStroke(event, pointerId, brush, Matrix(), strokeToWorld)
        activeStrokeIds.add(id)
        pendingCohortStrokeIds.add(id)
        return id
    }

    override fun addToStroke(event: MotionEvent, pointerId: Int, strokeId: InProgressStrokeId) {
        addToStroke(event, pointerId, strokeId, prediction = null)
    }

    override fun addToStroke(
        event: MotionEvent,
        pointerId: Int,
        strokeId: InProgressStrokeId,
        prediction: MotionEvent?,
    ) {
        try {
            if (strokeId !in activeStrokeIds) return
            val safePrediction = sanitizePrediction(event, pointerId, prediction)
            try {
                wetView.addToStroke(event, pointerId, strokeId, safePrediction)
            } catch (_: RuntimeException) {
                if (safePrediction != null) {
                    runCatching { wetView.addToStroke(event, pointerId, strokeId, null) }
                }
            }
        } finally {
            runCatching { prediction?.recycle() }
        }
    }

    override fun finishStroke(event: MotionEvent, pointerId: Int, strokeId: InProgressStrokeId) {
        if (!activeStrokeIds.remove(strokeId)) return
        runCatching { wetView.finishStroke(event, pointerId, strokeId) }
    }

    override fun cancelStroke(strokeId: InProgressStrokeId, event: MotionEvent?) {
        activeStrokeIds.remove(strokeId)
        pendingCohortStrokeIds.remove(strokeId)
        runCatching { wetView.cancelStroke(strokeId, event) }
    }

    override fun cancelUnfinishedStrokes() {
        pendingCohortStrokeIds.removeAll(activeStrokeIds)
        activeStrokeIds.clear()
        runCatching { wetView.cancelUnfinishedStrokes() }
    }

    override fun hasUnfinishedStrokes(): Boolean = wetView.hasUnfinishedStrokes()

    internal companion object {
        internal const val HANDOFF_DEBOUNCE_MS = 420L

        internal fun isInvertibleTransform(transform: InkAffineTransform): Boolean =
            transform.scaleX.isFinite() &&
                transform.scaleY.isFinite() &&
                transform.translateX.isFinite() &&
                transform.translateY.isFinite() &&
                abs(transform.scaleX) > 1e-4f &&
                abs(transform.scaleY) > 1e-4f

        /**
         * Guards native `InProgressStroke.enqueueInputs` against invalid predicted events
         * (e.g. mismatched tool type, non-monotonic timestamps, missing pointer, or NaN coords),
         * which would otherwise throw and drop the entire real input batch for that MOVE event.
         */
        internal fun sanitizePrediction(
            event: MotionEvent,
            pointerId: Int,
            prediction: MotionEvent?,
        ): MotionEvent? {
            if (prediction == null) return null
            if (prediction.actionMasked != MotionEvent.ACTION_MOVE) return null
            val realIdx = event.findPointerIndex(pointerId)
            val predIdx = prediction.findPointerIndex(pointerId)
            if (realIdx < 0 || predIdx < 0) return null
            if (prediction.getToolType(predIdx) != event.getToolType(realIdx)) return null
            val realTime = event.eventTime
            val predTime = prediction.eventTime
            if (predTime <= realTime) return null
            var prevTime = realTime
            for (h in 0 until prediction.historySize) {
                val ht = prediction.getHistoricalEventTime(h)
                if (ht < prevTime || ht > predTime) return null
                val hx = prediction.getHistoricalX(predIdx, h)
                val hy = prediction.getHistoricalY(predIdx, h)
                if (!hx.isFinite() || !hy.isFinite()) return null
                prevTime = ht
            }
            val px = prediction.getX(predIdx)
            val py = prediction.getY(predIdx)
            if (!px.isFinite() || !py.isFinite()) return null
            return prediction
        }
    }
}
