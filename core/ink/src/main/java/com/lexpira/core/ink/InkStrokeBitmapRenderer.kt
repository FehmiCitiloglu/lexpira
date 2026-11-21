package com.lexpira.core.ink

import android.graphics.Canvas
import android.graphics.Matrix
import androidx.annotation.ColorInt
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer

/**
 * Renders persisted [InkStroke]s onto an Android [Canvas] in PDF page coordinates mapped via
 * `(offsetX, offsetY)` and uniform [scale].
 */
object InkStrokeBitmapRenderer {

    /**
     * Draws [strokes] onto [canvas], mapping PDF page point `(px, py)` to canvas coordinates
     * `((px - offsetX) * scale, (py - offsetY) * scale)`.
     *
     * When [overrideColorArgb] is provided, strokes are rendered solidly in that color with full
     * opacity so light/translucent handwritten strokes stay legible for OCR.
     */
    fun drawStrokes(
        canvas: Canvas,
        strokes: List<InkStroke>,
        scale: Float,
        offsetX: Float,
        offsetY: Float,
        @ColorInt overrideColorArgb: Int? = null,
    ) {
        if (strokes.isEmpty() || scale <= 0f) return
        LexpiraTextureBitmapStore.shared.preloadAll()
        val renderer = CanvasStrokeRenderer.create(LexpiraTextureBitmapStore.shared)
        val matrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate(-offsetX * scale, -offsetY * scale)
        }
        for (stroke in strokes) {
            if (stroke.samples.isEmpty()) continue
            val prepared = if (overrideColorArgb != null) {
                stroke.withStyle(
                    stroke.style.copy(colorArgb = overrideColorArgb, opacity = 1f),
                    stroke.updatedAt,
                )
            } else {
                stroke
            }
            val inkStroke = StrokeRebuilder.toInkStroke(
                prepared,
                StrokeRebuilder.brushFor(prepared, null),
            )
            renderer.draw(canvas, inkStroke, matrix)
        }
    }
}
