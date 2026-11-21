package com.lexpira.feature.reader

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.util.Size
import com.lexpira.core.dictionary.language.OcrPage
import com.lexpira.core.dictionary.language.OcrWord
import com.lexpira.core.ink.InkPagePoint
import com.lexpira.core.ink.InkPageRect
import com.lexpira.core.ink.InkSelectionController
import com.lexpira.core.ink.InkStroke
import com.lexpira.core.ink.InkStrokeBitmapRenderer
import com.lexpira.core.ink.LassoRegion
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.round

/**
 * Pure geometry, bitmap-padding, and ink-fallback helpers for selected-area OCR.
 */
internal object RegionOcrHelper {

    data class RegionTileSpec(
        val scale: Float,
        val fullScaledWidth: Int,
        val fullScaledHeight: Int,
        val tileLeft: Int,
        val tileTop: Int,
        val tileRight: Int,
        val tileBottom: Int,
        val originPageX: Float,
        val originPageY: Float,
    ) {
        val tileWidthPx: Int get() = tileRight - tileLeft
        val tileHeightPx: Int get() = tileBottom - tileTop

        fun toFullSize(): Size = Size(fullScaledWidth, fullScaledHeight)

        fun toTileRect(): Rect = Rect(tileLeft, tileTop, tileRight, tileBottom)
    }

    data class PaddedOcrBitmap(
        val bitmap: Bitmap,
        val widthPoints: Float,
        val heightPoints: Float,
        val ownsBitmap: Boolean,
    )

    /**
     * Computes a padded, high-DPI PDF tile crop for [bounds] on a page of size
     * `([pageWidthPt], [pageHeightPt])`, clamping full-page and tile dimensions safely.
     */
    fun computeTileSpec(
        pageWidthPt: Float,
        pageHeightPt: Float,
        bounds: InkPageRect,
        padPt: Float = DEFAULT_PADDING_PT,
    ): RegionTileSpec? {
        if (!pageWidthPt.isFinite() || !pageHeightPt.isFinite() || pageWidthPt <= 0f || pageHeightPt <= 0f) {
            return null
        }
        val minX = minOf(bounds.left, bounds.right)
        val maxX = maxOf(bounds.left, bounds.right)
        val minY = minOf(bounds.top, bounds.bottom)
        val maxY = maxOf(bounds.top, bounds.bottom)

        val cropLeft = (minX - padPt).coerceIn(0f, pageWidthPt)
        val cropRight = (maxX + padPt).coerceIn(0f, pageWidthPt)
        val cropTop = (minY - padPt).coerceIn(0f, pageHeightPt)
        val cropBottom = (maxY + padPt).coerceIn(0f, pageHeightPt)

        val cropWidthPt = cropRight - cropLeft
        val cropHeightPt = cropBottom - cropTop
        if (cropWidthPt < 1f || cropHeightPt < 1f) return null

        val maxPageSide = maxOf(pageWidthPt, pageHeightPt)
        val maxCropSide = maxOf(cropWidthPt, cropHeightPt)
        val scale = minOf(
            TARGET_OCR_SCALE,
            (MAX_FULL_SCALED_SIDE_PX - 2f) / maxPageSide,
            (MAX_TILE_SIDE_PX - 2f) / maxCropSide,
        ).coerceIn(MIN_OCR_SCALE, MAX_OCR_SCALE)

        val fullW = maxOf(1, round(pageWidthPt * scale).toInt())
        val fullH = maxOf(1, round(pageHeightPt * scale).toInt())
        val tileLeft = floor(cropLeft * scale).toInt().coerceIn(0, fullW - 1)
        val tileTop = floor(cropTop * scale).toInt().coerceIn(0, fullH - 1)
        val tileRight = ceil(cropRight * scale).toInt().coerceIn(tileLeft + 1, fullW)
        val tileBottom = ceil(cropBottom * scale).toInt().coerceIn(tileTop + 1, fullH)

        return RegionTileSpec(
            scale = scale,
            fullScaledWidth = fullW,
            fullScaledHeight = fullH,
            tileLeft = tileLeft,
            tileTop = tileTop,
            tileRight = tileRight,
            tileBottom = tileBottom,
            originPageX = tileLeft / scale,
            originPageY = tileTop / scale,
        )
    }

    /**
     * Ensures [source] meets ML Kit's minimum bitmap dimensions by copying onto a white canvas at
     * `(0, 0)` when smaller than [minSidePx], preserving the point coordinate origin `(0, 0)`.
     */
    fun ensureMinOcrBitmap(
        source: Bitmap,
        scale: Float,
        minSidePx: Int = ML_KIT_MIN_SAFE_SIDE_PX,
    ): PaddedOcrBitmap {
        if (source.width >= minSidePx && source.height >= minSidePx) {
            return PaddedOcrBitmap(
                bitmap = source,
                widthPoints = source.width / scale,
                heightPoints = source.height / scale,
                ownsBitmap = false,
            )
        }
        val targetW = maxOf(source.width, minSidePx)
        val targetH = maxOf(source.height, minSidePx)
        val padded = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(padded)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(source, 0f, 0f, null)
        return PaddedOcrBitmap(
            bitmap = padded,
            widthPoints = targetW / scale,
            heightPoints = targetH / scale,
            ownsBitmap = true,
        )
    }

    /**
     * Shifts tile-relative OCR word boxes back to PDF page coordinates and filters them against
     * the lasso polygon, falling back to all tile words if polygon filtering leaves none.
     */
    fun mapAndFilterResult(
        region: LassoRegion,
        tileResult: OcrPage,
        originPageX: Float,
        originPageY: Float,
    ): OcrPage {
        val shiftedWords = tileResult.words.map { w ->
            w.copy(
                left = w.left + originPageX,
                top = w.top + originPageY,
                right = w.right + originPageX,
                bottom = w.bottom + originPageY,
            )
        }
        if (shiftedWords.isEmpty()) {
            return OcrPage(tileResult.text.trim(), emptyList())
        }
        if (region.points.size < 3) {
            return OcrPage(tileResult.text, shiftedWords)
        }
        val filtered = shiftedWords.filter { w ->
            rectIntersectsPolygon(
                left = w.left,
                top = w.top,
                right = w.right,
                bottom = w.bottom,
                bounds = region.bounds,
                polygon = region.points,
            )
        }
        return when {
            filtered.isEmpty() -> OcrPage(tileResult.text, shiftedWords)
            filtered.size == shiftedWords.size -> OcrPage(tileResult.text, shiftedWords)
            else -> rebuildFilteredOcrPage(filtered)
        }
    }

    /**
     * Reconstructs reading-order text and aligned [OcrWord.start]/[OcrWord.end] offsets so
     * downstream sentence/anchor slicing stays index-safe after polygon word filtering.
     */
    internal fun rebuildFilteredOcrPage(words: List<OcrWord>): OcrPage {
        if (words.isEmpty()) return OcrPage("", emptyList())
        val sb = StringBuilder()
        val aligned = ArrayList<OcrWord>(words.size)
        var prev: OcrWord? = null
        for (word in words) {
            if (prev != null) {
                val prevCenterY = (prev.top + prev.bottom) * 0.5f
                val currCenterY = (word.top + word.bottom) * 0.5f
                val lineHeight = maxOf(prev.bottom - prev.top, word.bottom - word.top, 8f)
                val newLine = abs(currCenterY - prevCenterY) > lineHeight * 0.55f ||
                    word.left < prev.left - lineHeight * 0.5f
                sb.append(if (newLine) '\n' else ' ')
            }
            val start = sb.length
            sb.append(word.text)
            val end = sb.length
            aligned.add(word.copy(start = start, end = end))
            prev = word
        }
        return OcrPage(sb.toString(), aligned)
    }

    internal fun rectIntersectsPolygon(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        bounds: InkPageRect,
        polygon: List<InkPagePoint>,
    ): Boolean {
        if (right < bounds.left || left > bounds.right || bottom < bounds.top || top > bounds.bottom) {
            return false
        }
        val cx = (left + right) * 0.5f
        val cy = (top + bottom) * 0.5f
        if (
            InkSelectionController.pointInPolygon(InkPagePoint(cx, cy), polygon) ||
            InkSelectionController.pointInPolygon(InkPagePoint(left, top), polygon) ||
            InkSelectionController.pointInPolygon(InkPagePoint(right, top), polygon) ||
            InkSelectionController.pointInPolygon(InkPagePoint(right, bottom), polygon) ||
            InkSelectionController.pointInPolygon(InkPagePoint(left, bottom), polygon)
        ) {
            return true
        }
        for (i in polygon.indices) {
            val pt = polygon[i]
            if (pt.x in left..right && pt.y in top..bottom) {
                return true
            }
        }
        val rectCorners = arrayOf(
            InkPagePoint(left, top),
            InkPagePoint(right, top),
            InkPagePoint(right, bottom),
            InkPagePoint(left, bottom),
        )
        for (i in polygon.indices) {
            val p1 = polygon[i]
            val p2 = polygon[(i + 1) % polygon.size]
            for (r in 0 until 4) {
                val r1 = rectCorners[r]
                val r2 = rectCorners[(r + 1) % 4]
                if (InkSelectionController.segmentsIntersect(p1, p2, r1, r2)) {
                    return true
                }
            }
        }
        return false
    }

    /** Selects strokes on [region]'s page enclosed/crossed by the lasso or explicitly selected. */
    fun strokesInRegion(
        region: LassoRegion,
        strokes: List<InkStroke>,
        selectedIds: Set<String> = emptySet(),
    ): List<InkStroke> {
        val pageStrokes = strokes.filter { it.pageIndex == region.pageIndex }
        if (pageStrokes.isEmpty()) return emptyList()
        val matched = InkSelectionController().select(region.points, pageStrokes).mapTo(HashSet()) { it.id }
        return pageStrokes.filter { s -> s.id in matched || s.id in selectedIds }
    }

    /** Renders [strokes] onto a white high-contrast bitmap matching [spec] for handwriting OCR. */
    fun renderInkStrokesForOcr(strokes: List<InkStroke>, spec: RegionTileSpec): Bitmap {
        val bitmap = Bitmap.createBitmap(
            spec.tileWidthPx.coerceAtLeast(1),
            spec.tileHeightPx.coerceAtLeast(1),
            Bitmap.Config.ARGB_8888,
        )
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        InkStrokeBitmapRenderer.drawStrokes(
            canvas = canvas,
            strokes = strokes,
            scale = spec.scale,
            offsetX = spec.originPageX,
            offsetY = spec.originPageY,
            overrideColorArgb = Color.BLACK,
        )
        return bitmap
    }

    /** Computes a deterministic cache key suffix for handwritten stroke content. */
    fun inkContentFingerprint(strokes: List<InkStroke>): Long {
        var acc = 17L
        for (s in strokes) {
            acc = 31L * acc + s.id.hashCode()
            acc = 31L * acc + s.updatedAt
        }
        return acc
    }

    private const val DEFAULT_PADDING_PT = 6f
    private const val TARGET_OCR_SCALE = 3.5f
    private const val MIN_OCR_SCALE = 0.1f
    private const val MAX_OCR_SCALE = 4f
    private const val MAX_FULL_SCALED_SIDE_PX = 8192f
    private const val MAX_TILE_SIDE_PX = 2400f
    private const val ML_KIT_MIN_SAFE_SIDE_PX = 64
}
