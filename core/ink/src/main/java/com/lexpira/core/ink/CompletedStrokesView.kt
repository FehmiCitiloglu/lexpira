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

    private val renderer: CanvasStrokeRenderer by lazy(LazyThreadSafetyMode.NONE) {
        CanvasStrokeRenderer.create()
    }
    private val inkCache = HashMap<String, Pair<Long, Stroke>>()
    private val drawMatrix = Matrix()
    private val matrixValues = FloatArray(9)

    private data class DrawItem(val domain: InkStroke, val transform: InkAffineTransform)

    private var items: List<DrawItem> = emptyList()
    internal var onDrawStrokeOverride: ((Canvas, InkStroke, Matrix, Boolean) -> Unit)? = null

    /** Lifts very dark ink toward white on dark pages so it stays readable. */
    var darkAppearance: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            inkCache.clear()
            invalidate()
        }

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
        val drawOverride = onDrawStrokeOverride
        for (item in items) {
            writeMatrix(item.transform, drawMatrix)
            val saveCount = canvas.save()
            try {
                canvas.concat(drawMatrix)
                if (drawOverride != null) {
                    drawOverride(canvas, item.domain, drawMatrix, darkAppearance)
                } else {
                    val stroke = cachedInkStroke(item.domain) ?: continue
                    renderer.draw(canvas, stroke, drawMatrix)
                }
            } finally {
                canvas.restoreToCount(saveCount)
            }
        }
    }

    private fun writeMatrix(transform: InkAffineTransform, target: Matrix) {
        matrixValues[0] = transform.scaleX
        matrixValues[1] = 0f
        matrixValues[2] = transform.translateX
        matrixValues[3] = 0f
        matrixValues[4] = transform.scaleY
        matrixValues[5] = transform.translateY
        matrixValues[6] = 0f
        matrixValues[7] = 0f
        matrixValues[8] = 1f
        target.setValues(matrixValues)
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
        val lifted = contrastAdjustedColor(domain.style.colorArgb, darkAppearance)
        val isHighlighter = domain.brushPresetId == BuiltInBrushPresets.HIGHLIGHTER.presetId
        val effectiveOpacity = if (darkAppearance && isHighlighter) {
            domain.style.opacity.coerceAtMost(DARK_HIGHLIGHTER_MAX_OPACITY)
        } else {
            domain.style.opacity
        }
        if (lifted == domain.style.colorArgb && effectiveOpacity == domain.style.opacity) {
            return spec
        }
        return spec.copyWithColorIntArgb(withOpacity(lifted, effectiveOpacity))
    }

    companion object {
        private const val DARK_LUMINANCE_THRESHOLD = 0.4f
        internal const val DARK_HIGHLIGHTER_MAX_OPACITY = 0.28f

        internal fun contrastAdjustedColor(argb: Int, darkAppearance: Boolean): Int {
            if (!darkAppearance) return argb
            return if (luminanceOf(argb) < DARK_LUMINANCE_THRESHOLD) liftTowardWhite(argb) else argb
        }

        internal fun withOpacity(argb: Int, opacity: Float): Int {
            val a = ((argb ushr 24) and 0xFF) * opacity.coerceIn(0f, 1f)
            return ((a.toInt().coerceIn(0, 255)) shl 24) or (argb and 0x00FFFFFF)
        }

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