package com.lexpira.core.ink

import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.util.AttributeSet
import android.view.View
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.strokes.Stroke

/**
 * Renders completed strokes as vector data above the PDF page layer, in z-order.
 *
 * Rendering passes are separate from the PDF bitmap pass by construction (sibling of
 * the engine view), so the reading-appearance engine can never recolor annotations.
 * Dark-appearance contrast policy (deliberate, documented): stroke colors are never
 * changed in storage; when the page appearance is dark and a stroke's luminance is too
 * close to the page tint, the RENDERED color is lifted toward white enough to stay
 * legible. This is a visibility adaptation, not a color-semantic change.
 */
@OptIn(androidx.ink.brush.ExperimentalInkCustomBrushApi::class)
class CompletedStrokesView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private val renderer: CanvasStrokeRenderer = CanvasStrokeRenderer.create()
    private val inkCache = HashMap<String, Pair<Long, Stroke>>()

    private data class DrawItem(val domain: InkStroke, val transform: InkAffineTransform)

    private var items: List<DrawItem> = emptyList()

    /** Lifts very dark ink toward white on dark pages so it stays readable. */
    var darkAppearance: Boolean = false

    /**
     * Submits strokes with their page->viewport transforms. Rebuilt ink strokes are
     * cached per (id, updatedAt) so scrolling/zooming redraws without mesh rebuilds.
     */
    fun submit(strokes: List<InkStroke>, transforms: Map<Int, InkAffineTransform>) {
        items = strokes
            .sortedBy { it.zOrder }
            .mapNotNull { stroke ->
                transforms[stroke.pageIndex]?.let { DrawItem(stroke, it) }
            }
        invalidate()
    }

    fun release() {
        items = emptyList()
        inkCache.clear()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        for (item in items) {
            val stroke = cachedInkStroke(item.domain) ?: continue
            val matrix = item.transform.toAndroidMatrix()
            renderer.draw(canvas, stroke, matrix, 1f)
        }
    }

    private fun cachedInkStroke(domain: InkStroke): Stroke? {
        val cached = inkCache[domain.id]
        if (cached != null && cached.first == domain.updatedAt) return cached.second
        return try {
            val brush = contrastAdjustedBrush(domain)
            val ink = StrokeRebuilder.toInkStroke(domain, brush)
            inkCache[domain.id] = domain.updatedAt to ink
            ink
        } catch (e: Exception) {
            null
        }
    }

    private fun contrastAdjustedBrush(domain: InkStroke): androidx.ink.brush.Brush {
        val spec = StrokeRebuilder.brushFor(domain, null)
        if (!darkAppearance) return spec
        val luminance = luminanceOf(domain.style.colorArgb)
        if (luminance >= DARK_LUMINANCE_THRESHOLD) return spec
        return spec.copyWithColorIntArgb(liftTowardWhite(domain.style.colorArgb))
    }

    companion object {
        private const val DARK_LUMINANCE_THRESHOLD = 0.4f

        fun luminanceOf(argb: Int): Float {
            val r = ((argb shr 16) and 0xFF) / 255f
            val g = ((argb shr 8) and 0xFF) / 255f
            val b = (argb and 0xFF) / 255f
            return 0.299f * r + 0.587f * g + 0.114f * b
        }

        fun liftTowardWhite(argb: Int, amount: Float = 0.45f): Int {
            val a = (argb ushr 24) and 0xFF
            val r = (((argb shr 16) and 0xFF) + (255 - ((argb shr 16) and 0xFF)) * amount).toInt()
            val g = (((argb shr 8) and 0xFF) + (255 - ((argb shr 8) and 0xFF)) * amount).toInt()
            val b = ((argb and 0xFF) + (255 - (argb and 0xFF)) * amount).toInt()
            return (a shl 24) or (r shl 16) or (g shl 8) or b
        }
    }
}

internal fun InkAffineTransform.toAndroidMatrix(): Matrix = Matrix().apply {
    setValues(
        floatArrayOf(
            scaleX, 0f, translateX,
            0f, scaleY, translateY,
            0f, 0f, 1f,
        )
    )
}