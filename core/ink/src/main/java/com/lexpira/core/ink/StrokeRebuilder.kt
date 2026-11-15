package com.lexpira.core.ink

import androidx.ink.brush.Brush
import androidx.ink.brush.InputToolType
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInput

/**
 * Rebuilds renderable androidx.ink [Stroke]s from persisted domain strokes.
 *
 * The mesh is always regenerated from the stored samples + brush — strokes remain
 * editable vector data for their whole life, never flattened bitmaps. Rebuilding is
 * deterministic: identical samples + brush produce an identical stroke.
 */
object StrokeRebuilder {

    private const val HALF_PI = (Math.PI / 2.0).toFloat()
    private const val TWO_PI = (Math.PI * 2.0).toFloat()

    /**
     * Normalizes an orientation value into `[0, 2π)` required by AndroidX Ink's
     * [StrokeInput], accepting legacy negative `MotionEvent.AXIS_ORIENTATION` values
     * safely instead of throwing [IllegalArgumentException].
     */
    internal fun sanitizeOrientationRadians(raw: Float?): Float {
        if (raw == null || !raw.isFinite() || raw == StrokeInput.NO_ORIENTATION) {
            return StrokeInput.NO_ORIENTATION
        }
        val wrapped = ((raw % TWO_PI) + TWO_PI) % TWO_PI
        return if (!wrapped.isFinite() || wrapped >= TWO_PI) 0f else wrapped
    }

    fun toInkStroke(domain: InkStroke, brush: Brush): Stroke {
        val batch = MutableStrokeInputBatch()
        var lastElapsed = -1L
        var lastX = Float.NaN
        var lastY = Float.NaN
        for (s in domain.samples) {
            if (!s.x.isFinite() || !s.y.isFinite()) continue
            val elapsed = s.elapsedTimeMillis.coerceAtLeast(if (lastElapsed < 0L) 0L else lastElapsed)
            if (elapsed == lastElapsed && s.x == lastX && s.y == lastY) continue
            val pressure = s.pressure?.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: StrokeInput.NO_PRESSURE
            val tilt = s.tiltRadians?.takeIf { it.isFinite() }?.coerceIn(0f, HALF_PI) ?: StrokeInput.NO_TILT
            val orientation = sanitizeOrientationRadians(s.orientationRadians)
            val added = runCatching {
                batch.add(
                    s.toolType.toInkToolType(),
                    s.x,
                    s.y,
                    elapsed,
                    DEFAULT_STROKE_UNIT_LENGTH_CM,
                    pressure,
                    tilt,
                    orientation,
                )
            }.isSuccess
            if (added) {
                lastElapsed = elapsed
                lastX = s.x
                lastY = s.y
            }
        }
        if (batch.isEmpty()) {
            val first = domain.samples.firstOrNull { it.x.isFinite() && it.y.isFinite() }
            if (first != null) {
                batch.add(
                    first.toolType.toInkToolType(),
                    first.x,
                    first.y,
                    first.elapsedTimeMillis.coerceAtLeast(0L),
                    DEFAULT_STROKE_UNIT_LENGTH_CM,
                )
            }
        }
        return Stroke(brush, batch.toImmutable())
    }

    fun brushFor(domain: InkStroke, spec: BrushSpec?): Brush {
        val resolved = spec
            ?: BuiltInBrushPresets.forStrokePresetId(domain.brushPresetId)
            ?: BuiltInBrushPresets.BALLPOINT
        return InkBrushFactory.createBrush(
            resolved.copy(
                colorArgb = domain.style.colorArgb,
                thickness = domain.style.baseThickness,
                opacity = domain.style.opacity,
                pressureSensitivity = domain.style.pressureSensitivity,
            )
        )
    }

    private fun StylusSample.SampleToolType.toInkToolType(): InputToolType = when (this) {
        StylusSample.SampleToolType.STYLUS -> InputToolType.STYLUS
        StylusSample.SampleToolType.TOUCH -> InputToolType.TOUCH
        StylusSample.SampleToolType.MOUSE -> InputToolType.MOUSE
        StylusSample.SampleToolType.UNKNOWN -> InputToolType.UNKNOWN
    }

    /** Stroke-unit length used for velocity-sensitive behaviors (cm per stroke unit). */
    private const val DEFAULT_STROKE_UNIT_LENGTH_CM = 0.025f
}