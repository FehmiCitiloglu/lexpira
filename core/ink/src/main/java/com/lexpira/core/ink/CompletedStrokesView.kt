package com.lexpira.core.ink

import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.util.AttributeSet
import android.view.View
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.rendering.android.view.ViewStrokeRenderer
import androidx.ink.strokes.Stroke
import com.lexpira.core.common.preferences.ExtendedMarginPref
import com.lexpira.core.common.preferences.ExtendedMarginSide
import com.lexpira.core.common.preferences.MarginPaperPattern

/**
 * Renders completed strokes as vector data above the PDF page layer, in z-order, plus
 * any enabled Extended Virtual Margin paper guide attached to visible PDF page edges.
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
        CanvasStrokeRenderer.create(LexpiraTextureBitmapStore.shared)
    }
    private val viewStrokeRenderer: ViewStrokeRenderer by lazy(LazyThreadSafetyMode.NONE) {
        ViewStrokeRenderer(renderer, this)
    }
    private val inkCache = HashMap<String, Pair<InkStroke, Stroke>>()
    private val drawMatrix = Matrix()
    private val matrixValues = FloatArray(9)
    private val clipRect = Rect()
    private val density = context.resources.displayMetrics.density.coerceAtLeast(1f)

    private var cachedSourceStrokes: List<InkStroke> = emptyList()
    private var sortedStrokes: List<InkStroke> = emptyList()
    private var pageTransforms: Map<Int, InkAffineTransform> = emptyMap()
    private var previewSelectedIds: Set<String> = emptySet()
    private var previewViewDx: Float = 0f
    private var previewViewDy: Float = 0f
    private var previewRotatePivotX: Float = 0f
    private var previewRotatePivotY: Float = 0f
    private var previewRotateDegrees: Float = 0f

    private val marginFillPaint = Paint().apply { style = Paint.Style.FILL }
    private val marginDividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * density
    }
    private val marginGuidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.9f * density
    }
    private val marginDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    /** Active document's extended virtual margin configuration. */
    var extendedMarginConfig: ExtendedMarginPref = ExtendedMarginPref()
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    /** Known PDF page dimensions in points (`pageIndex -> (widthPt, heightPt)`). */
    var pageSizesPoints: Map<Int, Pair<Float, Float>> = emptyMap()
        set(value) {
            if (field == value) return
            field = value
            if (extendedMarginConfig.isEnabled) invalidate()
        }

    /** Fallback page dimensions when a page size hasn't been cached yet. */
    var defaultPageSizePoints: Pair<Float, Float> = 612f to 792f

    /** Theme-matched background paper tint for the extended virtual margin strip. */
    var marginPaperColorArgb: Int = DEFAULT_LIGHT_MARGIN_PAPER
        set(value) {
            if (field == value) return
            field = value
            if (extendedMarginConfig.isEnabled) invalidate()
        }

    private data class DrawItem(val domain: InkStroke, val transform: InkAffineTransform)

    private var items: List<DrawItem> = emptyList()
    internal var onDrawStrokeOverride: ((Canvas, InkStroke, Matrix, Boolean) -> Unit)? = null

    /** Lifts very dark ink toward white on dark pages so it stays readable. */
    var darkAppearance: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            remapCachedBrushesForAppearance()
            invalidate()
        }

    /**
     * Re-brushes already tessellated strokes in place via [Stroke.copy], sharing the native
     * [androidx.ink.geometry.PartitionedMesh] without triggering UI-thread mesh rebuilds.
     */
    private fun remapCachedBrushesForAppearance() {
        if (inkCache.isEmpty()) return
        val iter = inkCache.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            val (domain, existingInk) = entry.value
            val recolored = runCatching {
                val targetBrush = contrastAdjustedBrush(domain)
                if (existingInk.brush == targetBrush) existingInk else existingInk.copy(targetBrush)
            }.getOrNull()
            if (recolored != null) {
                entry.setValue(domain to recolored)
            } else {
                iter.remove()
            }
        }
    }

    /**
     * Pre-populates [inkCache] with an already-tessellated page-space [Stroke] handed off from
     * [WetStrokeSurface] so the first HWUI frame after handoff skips native mesh construction.
     */
    internal fun cacheHandedOffStroke(domain: InkStroke, pageSpaceStroke: Stroke) {
        if (pageSpaceStroke.inputs.isEmpty()) return
        val dryStroke = runCatching {
            val targetBrush = contrastAdjustedBrush(domain)
            if (pageSpaceStroke.brush == targetBrush) {
                pageSpaceStroke
            } else {
                pageSpaceStroke.copy(targetBrush)
            }
        }.getOrNull() ?: return
        inkCache[domain.id] = domain to dryStroke
    }

    internal fun matchesSubmittedStrokes(strokes: List<InkStroke>): Boolean =
        strokes === cachedSourceStrokes || !strokesDiffer(strokes, cachedSourceStrokes)

    private fun isSortedByZOrder(strokes: List<InkStroke>): Boolean {
        for (i in 1 until strokes.size) {
            if (strokes[i - 1].zOrder > strokes[i].zOrder) return false
        }
        return true
    }

    /**
     * Submits strokes with their page->viewport transforms. Rebuilt ink strokes are
     * cached per (id, updatedAt) so scrolling/zooming redraws without mesh rebuilds,
     * and transform-only updates avoid re-sorting or re-allocating when unchanged.
     */
    private fun strokesMatchContent(s1: InkStroke, s2: InkStroke): Boolean =
        s1 === s2 || (
            s1.id == s2.id &&
                s1.updatedAt == s2.updatedAt &&
                s1.zOrder == s2.zOrder &&
                s1.brushPresetId == s2.brushPresetId &&
                s1.style == s2.style &&
                s1.bounds == s2.bounds &&
                s1.samples.size == s2.samples.size &&
                s1.samples.firstOrNull() == s2.samples.firstOrNull() &&
                s1.samples.lastOrNull() == s2.samples.lastOrNull()
            )

    private fun strokesDiffer(a: List<InkStroke>, b: List<InkStroke>): Boolean {
        if (a.size != b.size) return true
        for (i in a.indices) {
            if (!strokesMatchContent(a[i], b[i])) {
                return true
            }
        }
        return false
    }

    fun submit(strokes: List<InkStroke>, transforms: Map<Int, InkAffineTransform>) {
        val strokesChanged = strokes !== cachedSourceStrokes &&
            strokesDiffer(strokes, cachedSourceStrokes)
        if (strokesChanged) {
            cachedSourceStrokes = strokes
            sortedStrokes = if (strokes.size <= 1 || isSortedByZOrder(strokes)) {
                strokes
            } else {
                strokes.sortedBy { it.zOrder }
            }
            if (inkCache.size > sortedStrokes.size + 32) {
                val liveIds = HashSet<String>(sortedStrokes.size * 2)
                for (s in sortedStrokes) liveIds.add(s.id)
                inkCache.keys.retainAll(liveIds)
            }
        }
        val transformsChanged = transforms != pageTransforms
        if (!strokesChanged && !transformsChanged) return
        pageTransforms = transforms
        rebuildVisibleItems()
    }

    /** Fast path used during pan/zoom/scroll so stroke lists are not re-sorted per frame. */
    fun updateTransforms(transforms: Map<Int, InkAffineTransform>) {
        if (transforms == pageTransforms) return
        pageTransforms = transforms
        if (sortedStrokes.isEmpty() && items.isEmpty() && !extendedMarginConfig.isEnabled) return
        rebuildVisibleItems()
    }

    /** Temporarily translates selected strokes at display refresh rate during a canvas lasso drag. */
    fun setDragPreviewOffset(selectedIds: Set<String>, viewDx: Float, viewDy: Float) {
        if (previewSelectedIds == selectedIds &&
            previewViewDx == viewDx &&
            previewViewDy == viewDy &&
            previewRotateDegrees == 0f
        ) {
            return
        }
        previewSelectedIds = selectedIds
        previewViewDx = viewDx
        previewViewDy = viewDy
        previewRotateDegrees = 0f
        invalidate()
    }

    /** Temporarily rotates selected strokes around `(pivotViewX, pivotViewY)` during a lasso rotation drag. */
    fun setRotationPreview(
        selectedIds: Set<String>,
        pivotViewX: Float,
        pivotViewY: Float,
        angleDegrees: Float,
    ) {
        if (previewSelectedIds == selectedIds &&
            previewRotatePivotX == pivotViewX &&
            previewRotatePivotY == pivotViewY &&
            previewRotateDegrees == angleDegrees
        ) {
            return
        }
        previewSelectedIds = selectedIds
        previewViewDx = 0f
        previewViewDy = 0f
        previewRotatePivotX = pivotViewX
        previewRotatePivotY = pivotViewY
        previewRotateDegrees = angleDegrees
        invalidate()
    }

    private fun rebuildVisibleItems() {
        val hadItems = items.isNotEmpty()
        items = if (sortedStrokes.isEmpty() || pageTransforms.isEmpty()) {
            emptyList()
        } else {
            ArrayList<DrawItem>(sortedStrokes.size).apply {
                for (stroke in sortedStrokes) {
                    val transform = pageTransforms[stroke.pageIndex] ?: continue
                    add(DrawItem(stroke, transform))
                }
            }
        }
        if (hadItems || items.isNotEmpty() || extendedMarginConfig.isEnabled) {
            invalidate()
        }
    }

    fun release() {
        cachedSourceStrokes = emptyList()
        sortedStrokes = emptyList()
        pageTransforms = emptyMap()
        items = emptyList()
        inkCache.clear()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val hasClip = canvas.getClipBounds(clipRect)
        if (extendedMarginConfig.isEnabled && pageTransforms.isNotEmpty()) {
            drawExtendedMargins(canvas, hasClip)
        }
        val drawItems = items
        if (drawItems.isEmpty()) return
        val drawOverride = onDrawStrokeOverride
        if (drawOverride != null) {
            for (item in drawItems) {
                if (hasClip && !applyRotationPreview(item.domain.id) && !isVisibleInClip(item, clipRect)) continue
                writeMatrix(
                    transform = item.transform,
                    target = drawMatrix,
                    applyDrag = applyDragPreview(item.domain.id),
                    applyRotate = applyRotationPreview(item.domain.id),
                )
                val saveCount = canvas.save()
                try {
                    canvas.concat(drawMatrix)
                    drawOverride(canvas, item.domain, drawMatrix, darkAppearance)
                } finally {
                    canvas.restoreToCount(saveCount)
                }
            }
            return
        }

        viewStrokeRenderer.drawWithStrokes(canvas) { scope ->
            for (item in drawItems) {
                if (hasClip && !applyRotationPreview(item.domain.id) && !isVisibleInClip(item, clipRect)) continue
                val stroke = cachedInkStroke(item.domain) ?: continue
                writeMatrix(
                    transform = item.transform,
                    target = drawMatrix,
                    applyDrag = applyDragPreview(item.domain.id),
                    applyRotate = applyRotationPreview(item.domain.id),
                )
                val saveCount = canvas.save()
                try {
                    canvas.concat(drawMatrix)
                    scope.drawStroke(stroke)
                } finally {
                    canvas.restoreToCount(saveCount)
                }
            }
        }
    }

    private fun drawExtendedMargins(canvas: Canvas, hasClip: Boolean) {
        val config = extendedMarginConfig
        val paperColor = if (darkAppearance && luminanceOf(marginPaperColorArgb) > 0.35f) {
            DEFAULT_DARK_MARGIN_PAPER
        } else {
            marginPaperColorArgb
        }
        marginFillPaint.color = paperColor
        val isDarkPaper = luminanceOf(paperColor) < 0.35f
        marginDividerPaint.color = if (isDarkPaper) 0x44CBD5E1 else 0x3364748B
        marginGuidePaint.color = if (isDarkPaper) 0x26CBD5E1 else 0x2464748B
        marginDotPaint.color = if (isDarkPaper) 0x38CBD5E1 else 0x3664748B

        for ((pageIndex, transform) in pageTransforms) {
            val (pw, ph) = pageSizesPoints[pageIndex] ?: defaultPageSizePoints
            val rect = ExtendedMarginGeometry.marginRectViewport(pw, ph, transform, config) ?: continue
            if (hasClip && (
                rect.right < clipRect.left ||
                    rect.left > clipRect.right ||
                    rect.bottom < clipRect.top ||
                    rect.top > clipRect.bottom
                )
            ) {
                continue
            }

            canvas.drawRect(rect.left, rect.top, rect.right, rect.bottom, marginFillPaint)
            val seamX = if (config.side == ExtendedMarginSide.RIGHT) rect.left else rect.right
            canvas.drawLine(seamX, rect.top, seamX, rect.bottom, marginDividerPaint)

            when (config.pattern) {
                MarginPaperPattern.PLAIN -> Unit
                MarginPaperPattern.RULED -> {
                    val spacingPx = (ExtendedMarginGeometry.DEFAULT_RULED_LINE_SPACING_PT * transform.scaleY)
                        .coerceAtLeast(10f * density)
                    val startY = if (hasClip && rect.top < clipRect.top) {
                        val skip = ((clipRect.top - rect.top) / spacingPx).toInt().coerceAtLeast(1)
                        rect.top + skip * spacingPx
                    } else {
                        rect.top + spacingPx
                    }
                    val endY = if (hasClip) minOf(rect.bottom, clipRect.bottom.toFloat()) else rect.bottom
                    val padX = 6f * density
                    var y = startY
                    while (y < endY) {
                        canvas.drawLine(rect.left + padX, y, rect.right - padX, y, marginGuidePaint)
                        y += spacingPx
                    }
                }
                MarginPaperPattern.DOTTED -> {
                    val stepX = (ExtendedMarginGeometry.DEFAULT_DOT_SPACING_PT * transform.scaleX)
                        .coerceAtLeast(10f * density)
                    val stepY = (ExtendedMarginGeometry.DEFAULT_DOT_SPACING_PT * transform.scaleY)
                        .coerceAtLeast(10f * density)
                    val dotR = (1.1f * density).coerceIn(1f, 2.2f * density)
                    val startY = if (hasClip && rect.top < clipRect.top) {
                        val skip = ((clipRect.top - rect.top) / stepY).toInt().coerceAtLeast(1)
                        rect.top + skip * stepY
                    } else {
                        rect.top + stepY
                    }
                    val endY = if (hasClip) minOf(rect.bottom, clipRect.bottom.toFloat()) else rect.bottom
                    val startX = rect.left + stepX * 0.5f
                    val endX = rect.right - stepX * 0.3f
                    var y = startY
                    while (y < endY) {
                        var x = startX
                        while (x < endX) {
                            canvas.drawCircle(x, y, dotR, marginDotPaint)
                            x += stepX
                        }
                        y += stepY
                    }
                }
            }
        }
    }

    private fun applyDragPreview(strokeId: String): Boolean =
        (previewViewDx != 0f || previewViewDy != 0f) && strokeId in previewSelectedIds

    private fun applyRotationPreview(strokeId: String): Boolean =
        previewRotateDegrees != 0f && strokeId in previewSelectedIds

    private fun isVisibleInClip(item: DrawItem, clip: Rect): Boolean {
        val t = item.transform
        val b = item.domain.bounds
        val pad = (item.domain.style.baseThickness * t.scaleX).coerceAtLeast(8f)
        val previewing = applyDragPreview(item.domain.id)
        val dragX = if (previewing) previewViewDx else 0f
        val dragY = if (previewing) previewViewDy else 0f
        val left = b.left * t.scaleX + t.translateX + dragX - pad
        val top = b.top * t.scaleY + t.translateY + dragY - pad
        val right = b.right * t.scaleX + t.translateX + dragX + pad
        val bottom = b.bottom * t.scaleY + t.translateY + dragY + pad
        return right >= clip.left && left <= clip.right && bottom >= clip.top && top <= clip.bottom
    }

    private fun writeMatrix(
        transform: InkAffineTransform,
        target: Matrix,
        applyDrag: Boolean,
        applyRotate: Boolean = false,
    ) {
        val dx = if (applyDrag) previewViewDx else 0f
        val dy = if (applyDrag) previewViewDy else 0f
        matrixValues[0] = transform.scaleX
        matrixValues[1] = 0f
        matrixValues[2] = transform.translateX + dx
        matrixValues[3] = 0f
        matrixValues[4] = transform.scaleY
        matrixValues[5] = transform.translateY + dy
        matrixValues[6] = 0f
        matrixValues[7] = 0f
        matrixValues[8] = 1f
        target.setValues(matrixValues)
        if (applyRotate) {
            target.postRotate(previewRotateDegrees, previewRotatePivotX, previewRotatePivotY)
        }
    }

    private fun cachedInkStroke(domain: InkStroke): Stroke? {
        val cached = inkCache[domain.id]
        if (cached != null && strokesMatchContent(cached.first, domain)) return cached.second
        return try {
            val brush = contrastAdjustedBrush(domain)
            val ink = StrokeRebuilder.toInkStroke(domain, brush)
            inkCache[domain.id] = domain to ink
            ink
        } catch (e: Exception) {
            null
        }
    }

    private fun contrastAdjustedBrush(domain: InkStroke): androidx.ink.brush.Brush {
        val spec = StrokeRebuilder.brushFor(domain, null)
        val lifted = contrastAdjustedColor(domain.style.colorArgb, darkAppearance)
        val isHighlighter = BuiltInBrushPresets.forStrokePresetId(domain.brushPresetId)?.kind == InkToolKind.HIGHLIGHTER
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
        private const val DEFAULT_LIGHT_MARGIN_PAPER = 0xFFFAF9F5.toInt()
        private const val DEFAULT_DARK_MARGIN_PAPER = 0xFF181C24.toInt()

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
