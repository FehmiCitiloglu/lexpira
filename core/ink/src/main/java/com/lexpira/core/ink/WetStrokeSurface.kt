package com.lexpira.core.ink

import android.content.Context
import android.graphics.Matrix
import android.view.MotionEvent
import android.view.View
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.authoring.InProgressStrokesFinishedListener
import androidx.ink.authoring.InProgressStrokesView
import androidx.ink.strokes.Stroke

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
    fun addToStroke(event: MotionEvent, pointerId: Int, strokeId: InProgressStrokeId)
    fun finishStroke(event: MotionEvent, pointerId: Int, strokeId: InProgressStrokeId)
    fun cancelStroke(strokeId: InProgressStrokeId, event: MotionEvent?)
    fun cancelUnfinishedStrokes()
    fun hasUnfinishedStrokes(): Boolean
}

internal class AndroidInProgressWetSurface(
    context: Context,
) : WetStrokeSurface {
    private val wetView = InProgressStrokesView(context)
    private var activeListener: InProgressStrokesFinishedListener? = null

    override val view: View get() = wetView

    override fun setFinishedListener(listener: ((Map<InProgressStrokeId, Stroke?>) -> Unit)?) {
        activeListener?.let { wetView.removeFinishedStrokesListener(it) }
        if (listener == null) {
            activeListener = null
        } else {
            val wrapped = object : InProgressStrokesFinishedListener {
                override fun onStrokesFinished(strokes: Map<InProgressStrokeId, Stroke>) {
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

    override fun startStroke(event: MotionEvent, pointerId: Int, scaledBrush: BrushSpec): InProgressStrokeId {
        val brush = InkBrushFactory.createBrush(scaledBrush)
        return wetView.startStroke(event, pointerId, brush, Matrix(), Matrix())
    }

    override fun addToStroke(event: MotionEvent, pointerId: Int, strokeId: InProgressStrokeId) {
        wetView.addToStroke(event, pointerId, strokeId, null)
    }

    override fun finishStroke(event: MotionEvent, pointerId: Int, strokeId: InProgressStrokeId) {
        wetView.finishStroke(event, pointerId, strokeId)
    }

    override fun cancelStroke(strokeId: InProgressStrokeId, event: MotionEvent?) {
        wetView.cancelStroke(strokeId, event)
    }

    override fun cancelUnfinishedStrokes() {
        wetView.cancelUnfinishedStrokes()
    }

    override fun hasUnfinishedStrokes(): Boolean = wetView.hasUnfinishedStrokes()
}
