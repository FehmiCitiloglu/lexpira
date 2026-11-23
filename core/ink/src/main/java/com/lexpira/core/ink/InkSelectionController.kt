package com.lexpira.core.ink

/**
 * Vector lasso selection over PDF-space strokes. Pure geometry — JVM-testable.
 *
 * Selection rules: a stroke is selected when its polyline crosses the lasso boundary
 * OR lies fully inside it. Multi-page lasso is deliberately out of scope (a lasso is
 * confined to one page; cross-page moves require explicit per-page actions).
 */
class InkSelectionController {

    /** Returns strokes touched or enclosed by the closed lasso polygon. */
    fun select(lasso: List<InkPagePoint>, strokes: List<InkStroke>): List<InkStroke> {
        if (lasso.size < 3) return emptyList()
        val lassoBounds = InkPageRect.of(lasso)
        return strokes.filter { stroke ->
            if (!boundsOverlap(stroke.bounds, lassoBounds)) return@filter false
            enclosedBy(stroke, lasso) || crosses(stroke, lasso)
        }
    }

    fun enclosedBy(stroke: InkStroke, lasso: List<InkPagePoint>): Boolean =
        stroke.samples.all { pointInPolygon(InkPagePoint(it.x, it.y), lasso) }

    fun crosses(stroke: InkStroke, lasso: List<InkPagePoint>): Boolean {
        val pts = stroke.samples.map { InkPagePoint(it.x, it.y) }
        if (pts.isEmpty() || lasso.size < 3) return false
        for (i in 0 until lasso.size) {
            val a = lasso[i]
            val b = lasso[(i + 1) % lasso.size]
            for (j in 0 until pts.size - 1) {
                if (segmentsIntersect(a, b, pts[j], pts[j + 1])) return true
            }
        }
        // Lasso fully inside a fat stroke's path: treat as selection too.
        return pointInPolygon(pts.first(), lasso) || pointInPolygon(pts.last(), lasso)
    }

    /** Moves the current selection; returns the command to execute/undo. */
    fun moveCommand(
        selection: List<InkStroke>,
        dx: Float,
        dy: Float,
        updatedAt: Long,
    ): InkCommand.MoveStrokes? {
        if (selection.isEmpty() || (dx == 0f && dy == 0f)) return null
        return InkCommand.MoveStrokes(selection, dx, dy, updatedAt)
    }

    /** Uniform scale about (originX, originY) — resize for the selection. */
    fun transformCommand(
        selection: List<InkStroke>,
        scale: Float,
        originX: Float,
        originY: Float,
        updatedAt: Long,
    ): InkCommand.TransformStrokes? {
        if (selection.isEmpty() || scale <= 0f || scale == 1f) return null
        val dx = originX * (1f - scale)
        val dy = originY * (1f - scale)
        return InkCommand.TransformStrokes(selection, scale, dx, dy, updatedAt)
    }

    /** Rotates the selection about `(originX, originY)` by [angleRadians]. */
    fun rotateCommand(
        selection: List<InkStroke>,
        angleRadians: Float,
        originX: Float,
        originY: Float,
        updatedAt: Long,
    ): InkCommand.RotateStrokes? {
        if (selection.isEmpty() || !angleRadians.isFinite() || kotlin.math.abs(angleRadians) < 1e-4f) return null
        return InkCommand.RotateStrokes(selection, angleRadians, originX, originY, updatedAt)
    }

    fun styleCommand(
        selection: List<InkStroke>,
        style: InkStrokeStyle,
        updatedAt: Long,
    ): InkCommand.ChangeStrokeStyle? =
        if (selection.isEmpty()) null else InkCommand.ChangeStrokeStyle(selection, style, updatedAt)

    /**
     * Builds an undoable command updating [colorArgb] and/or [thickness] while keeping each
     * stroke's own opacity, pressure sensitivity, and any unspecified attribute intact.
     */
    fun recolorCommand(
        selection: List<InkStroke>,
        colorArgb: Int? = null,
        thickness: Float? = null,
        updatedAt: Long,
    ): InkCommand.ChangeStrokeStyles? {
        if (selection.isEmpty()) return null
        val after = selection.map { stroke ->
            stroke.withStyle(
                stroke.style.copy(
                    colorArgb = colorArgb ?: stroke.style.colorArgb,
                    baseThickness = thickness ?: stroke.style.baseThickness,
                ),
                updatedAt,
            )
        }
        return InkCommand.ChangeStrokeStyles(before = selection, after = after)
    }

    fun deleteCommand(selection: List<InkStroke>): InkCommand.DeleteSelection? =
        if (selection.isEmpty()) null else InkCommand.DeleteSelection(selection)

    /** Duplicates with fresh ids, offset by (dx, dy). */
    fun duplicateCommand(
        selection: List<InkStroke>,
        dx: Float,
        dy: Float,
        updatedAt: Long,
        newId: () -> String,
    ): InkCommand.DuplicateSelection? {
        if (selection.isEmpty()) return null
        val copies = selection.map { it.copy(id = newId(), updatedAt = updatedAt).translated(dx, dy, updatedAt) }
        return InkCommand.DuplicateSelection(copies)
    }

    companion object {
        fun boundsOverlap(a: InkPageRect, b: InkPageRect): Boolean =
            a.left <= b.right && b.left <= a.right && a.top <= b.bottom && b.top <= a.bottom

        /** Ray-casting point-in-polygon. */
        fun pointInPolygon(p: InkPagePoint, polygon: List<InkPagePoint>): Boolean {
            var inside = false
            var j = polygon.size - 1
            for (i in polygon.indices) {
                val pi = polygon[i]
                val pj = polygon[j]
                if ((pi.y > p.y) != (pj.y > p.y) &&
                    p.x < (pj.x - pi.x) * (p.y - pi.y) / (pj.y - pi.y) + pi.x
                ) {
                    inside = !inside
                }
                j = i
            }
            return inside
        }

        fun segmentsIntersect(a1: InkPagePoint, a2: InkPagePoint, b1: InkPagePoint, b2: InkPagePoint): Boolean {
            val d1 = direction(b1, b2, a1)
            val d2 = direction(b1, b2, a2)
            val d3 = direction(a1, a2, b1)
            val d4 = direction(a1, a2, b2)
            return ((d1 > 0 && d2 < 0) || (d1 < 0 && d2 > 0)) &&
                ((d3 > 0 && d4 < 0) || (d3 < 0 && d4 > 0))
        }

        private fun direction(a: InkPagePoint, b: InkPagePoint, c: InkPagePoint): Float =
            (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x)
    }
}