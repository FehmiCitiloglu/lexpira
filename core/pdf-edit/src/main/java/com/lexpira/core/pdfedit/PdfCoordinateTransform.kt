package com.lexpira.core.pdfedit

import com.lexpira.core.document.PageRect
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle

/**
 * Pure coordinate converter between Lexpira's normalized top-left PDF page points
 * (matching AndroidX PDF `PdfPoint`/`PdfRect`) and PDF ISO-32000 bottom-left user space
 * (`PDRectangle`, `QuadPoints`, `InkList`), accounting for `CropBox` origin and `/Rotate`.
 */
object PdfCoordinateTransform {

    data class PageBoxInfo(
        val lowerLeftX: Float,
        val lowerLeftY: Float,
        val width: Float,
        val height: Float,
        val rotationDegrees: Int,
    ) {
        val visualWidth: Float get() = if (rotationDegrees % 180 == 90) height else width
        val visualHeight: Float get() = if (rotationDegrees % 180 == 90) width else height
    }

    fun boxInfoFor(page: PDPage): PageBoxInfo {
        val box = page.cropBox ?: page.mediaBox ?: PDRectangle.A4
        val rot = ((page.rotation % 360) + 360) % 360
        return PageBoxInfo(
            lowerLeftX = box.lowerLeftX,
            lowerLeftY = box.lowerLeftY,
            width = box.width,
            height = box.height,
            rotationDegrees = rot,
        )
    }

    /** Converts a point in Lexpira top-left visual page points to PDF raw user-space (bottom-left). */
    fun visualToPdfPoint(box: PageBoxInfo, vx: Float, vy: Float): Pair<Float, Float> {
        val lx = vx.coerceIn(0f, box.visualWidth)
        val ly = vy.coerceIn(0f, box.visualHeight)
        return when (box.rotationDegrees) {
            90 -> {
                // Visual right -> raw +y, visual down -> raw +x (clockwise 90°)
                val pdfX = box.lowerLeftX + ly
                val pdfY = box.lowerLeftY + lx
                pdfX to pdfY
            }
            180 -> {
                val pdfX = box.lowerLeftX + (box.width - lx)
                val pdfY = box.lowerLeftY + ly
                pdfX to pdfY
            }
            270 -> {
                val pdfX = box.lowerLeftX + (box.width - ly)
                val pdfY = box.lowerLeftY + (box.height - lx)
                pdfX to pdfY
            }
            else -> {
                val pdfX = box.lowerLeftX + lx
                val pdfY = box.lowerLeftY + (box.height - ly)
                pdfX to pdfY
            }
        }
    }

    /** Converts a point in PDF raw user-space (bottom-left) to Lexpira visual top-left page points. */
    fun pdfToVisualPoint(box: PageBoxInfo, pdfX: Float, pdfY: Float): Pair<Float, Float> {
        val rx = pdfX - box.lowerLeftX
        val ry = pdfY - box.lowerLeftY
        return when (box.rotationDegrees) {
            90 -> ry to rx
            180 -> (box.width - rx) to ry
            270 -> (box.height - ry) to (box.width - rx)
            else -> rx to (box.height - ry)
        }
    }

    /** Converts a Lexpira top-left [PageRect] to a PDF bottom-left [PDRectangle]. */
    fun visualToPdfRect(box: PageBoxInfo, rect: PageRect): PDRectangle {
        val (x1, y1) = visualToPdfPoint(box, rect.left, rect.top)
        val (x2, y2) = visualToPdfPoint(box, rect.right, rect.bottom)
        val minX = minOf(x1, x2)
        val maxX = maxOf(x1, x2)
        val minY = minOf(y1, y2)
        val maxY = maxOf(y1, y2)
        return PDRectangle(minX, minY, (maxX - minX).coerceAtLeast(1f), (maxY - minY).coerceAtLeast(1f))
    }

    /** Converts a PDF bottom-left [PDRectangle] to a Lexpira top-left [PageRect]. */
    fun pdfToVisualRect(box: PageBoxInfo, rect: PDRectangle): PageRect {
        val (x1, y1) = pdfToVisualPoint(box, rect.lowerLeftX, rect.lowerLeftY)
        val (x2, y2) = pdfToVisualPoint(box, rect.upperRightX, rect.upperRightY)
        return PageRect(
            left = minOf(x1, x2),
            top = minOf(y1, y2),
            right = maxOf(x1, x2),
            bottom = maxOf(y1, y2),
        )
    }

    /**
     * Converts visual line rectangles to PDF 1.7 QuadPoints (8 floats per quad:
     * top-left, top-right, bottom-left, bottom-right in Adobe/Acrobat & PDFBox order).
     */
    fun visualRectsToQuadPoints(box: PageBoxInfo, rects: List<PageRect>): FloatArray {
        val out = FloatArray(rects.size * 8)
        var i = 0
        for (r in rects) {
            val (tlX, tlY) = visualToPdfPoint(box, r.left, r.top)
            val (trX, trY) = visualToPdfPoint(box, r.right, r.top)
            val (blX, blY) = visualToPdfPoint(box, r.left, r.bottom)
            val (brX, brY) = visualToPdfPoint(box, r.right, r.bottom)
            out[i++] = tlX
            out[i++] = tlY
            out[i++] = trX
            out[i++] = trY
            out[i++] = blX
            out[i++] = blY
            out[i++] = brX
            out[i++] = brY
        }
        return out
    }

    /** Converts PDF QuadPoints (8 floats per quad) back into visual top-left [PageRect]s. */
    fun quadPointsToVisualRects(box: PageBoxInfo, quads: FloatArray): List<PageRect> {
        if (quads.size < 8) return emptyList()
        val count = quads.size / 8
        val result = ArrayList<PageRect>(count)
        for (q in 0 until count) {
            val base = q * 8
            var minX = Float.POSITIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY
            for (corner in 0 until 4) {
                val (vx, vy) = pdfToVisualPoint(box, quads[base + corner * 2], quads[base + corner * 2 + 1])
                if (vx < minX) minX = vx
                if (vy < minY) minY = vy
                if (vx > maxX) maxX = vx
                if (vy > maxY) maxY = vy
            }
            if (minX.isFinite() && maxX > minX && maxY > minY) {
                result += PageRect(minX, minY, maxX, maxY)
            }
        }
        return result
    }

    /** Clamps a visual rect so user-inserted text boxes / images stay safely inside page bounds. */
    fun clampToPageBounds(box: PageBoxInfo, rect: PageRect, minWidth: Float = 24f, minHeight: Float = 16f): PageRect {
        val w = rect.width.coerceIn(minWidth, box.visualWidth.coerceAtLeast(minWidth))
        val h = rect.height.coerceIn(minHeight, box.visualHeight.coerceAtLeast(minHeight))
        val left = rect.left.coerceIn(0f, (box.visualWidth - w).coerceAtLeast(0f))
        val top = rect.top.coerceIn(0f, (box.visualHeight - h).coerceAtLeast(0f))
        return PageRect(left, top, left + w, top + h)
    }
}
