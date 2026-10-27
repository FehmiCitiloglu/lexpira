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

    fun toInkStroke(domain: InkStroke, brush: Brush): Stroke {
        val batch = MutableStrokeInputBatch()
        for (s in domain.samples) {
            batch.add(
                s.toolType.toInkToolType(),
                s.x,
                s.y,
                s.elapsedTimeMillis,
                DEFAULT_STROKE_UNIT_LENGTH_CM,
                s.pressure ?: StrokeInput.NO_PRESSURE,
                s.tiltRadians ?: StrokeInput.NO_TILT,
                s.orientationRadians ?: StrokeInput.NO_ORIENTATION,
            )
        }
        return Stroke(brush, batch.toImmutable())
    }

    fun brushFor(domain: InkStroke, spec: BrushSpec?): Brush {
        val resolved = spec ?: BuiltInBrushPresets.byId(domain.brushPresetId) ?: BuiltInBrushPresets.BALLPOINT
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