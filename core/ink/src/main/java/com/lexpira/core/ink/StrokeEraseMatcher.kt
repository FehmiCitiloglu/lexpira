package com.lexpira.core.ink

import kotlin.math.sqrt

/**
 * Pure geometry hit-testing for whole-stroke erasure against an eraser point or drag segment.
 * Operates exclusively in `PdfPageSpace` (points).
 */
internal object StrokeEraseMatcher {

    fun findHitIds(
        strokes: List<InkStroke>,
        pageIndex: Int,
        segStart: InkPagePoint,
        segEnd: InkPagePoint,
        baseRadiusPoints: Float,
        alreadyErased: Set<String> = emptySet(),
        highlighterOnly: Boolean = false,
    ): List<String> {
        val hits = ArrayList<String>()
        for (stroke in strokes) {
            if (stroke.pageIndex != pageIndex || stroke.id in alreadyErased) continue
            if (highlighterOnly && !PartialStrokeEraser.isHighlighterStroke(stroke)) continue
            val hitRadius = baseRadiusPoints + stroke.style.baseThickness * 0.5f
            if (strokeNearSegment(stroke, segStart, segEnd, hitRadius)) {
                hits += stroke.id
            }
        }
        return hits
    }

    fun strokeNearSegment(
        stroke: InkStroke,
        segStart: InkPagePoint,
        segEnd: InkPagePoint,
        radius: Float,
    ): Boolean {
        val segMinX = minOf(segStart.x, segEnd.x)
        val segMaxX = maxOf(segStart.x, segEnd.x)
        val segMinY = minOf(segStart.y, segEnd.y)
        val segMaxY = maxOf(segStart.y, segEnd.y)
        if (segMaxX < stroke.bounds.left - radius ||
            segMinX > stroke.bounds.right + radius ||
            segMaxY < stroke.bounds.top - radius ||
            segMinY > stroke.bounds.bottom + radius
        ) {
            return false
        }
        val pts = stroke.samples
        if (pts.isEmpty()) return false
        if (segStart == segEnd) {
            for (i in 0 until pts.size - 1) {
                if (distanceToSegment(
                        segStart,
                        InkPagePoint(pts[i].x, pts[i].y),
                        InkPagePoint(pts[i + 1].x, pts[i + 1].y),
                    ) <= radius
                ) {
                    return true
                }
            }
            return distanceToPoint(segStart, InkPagePoint(pts.last().x, pts.last().y)) <= radius
        }
        if (pts.size == 1) {
            return distanceToSegment(InkPagePoint(pts[0].x, pts[0].y), segStart, segEnd) <= radius
        }
        for (i in 0 until pts.size - 1) {
            if (segmentToSegmentDistance(
                    InkPagePoint(pts[i].x, pts[i].y),
                    InkPagePoint(pts[i + 1].x, pts[i + 1].y),
                    segStart,
                    segEnd,
                ) <= radius
            ) {
                return true
            }
        }
        return false
    }

    private fun segmentToSegmentDistance(
        a0: InkPagePoint,
        a1: InkPagePoint,
        b0: InkPagePoint,
        b1: InkPagePoint,
    ): Float {
        if (segmentsIntersect(a0, a1, b0, b1)) return 0f
        return minOf(
            distanceToSegment(a0, b0, b1),
            distanceToSegment(a1, b0, b1),
            distanceToSegment(b0, a0, a1),
            distanceToSegment(b1, a0, a1),
        )
    }

    private fun segmentsIntersect(
        p1: InkPagePoint,
        q1: InkPagePoint,
        p2: InkPagePoint,
        q2: InkPagePoint,
    ): Boolean {
        val o1 = orientation(p1, q1, p2)
        val o2 = orientation(p1, q1, q2)
        val o3 = orientation(p2, q2, p1)
        val o4 = orientation(p2, q2, q1)
        if (o1 != o2 && o3 != o4) return true
        return (o1 == 0 && onSegment(p1, p2, q1)) ||
            (o2 == 0 && onSegment(p1, q2, q1)) ||
            (o3 == 0 && onSegment(p2, p1, q2)) ||
            (o4 == 0 && onSegment(p2, q1, q2))
    }

    private fun orientation(p: InkPagePoint, q: InkPagePoint, r: InkPagePoint): Int {
        val v = (q.y - p.y) * (r.x - q.x) - (q.x - p.x) * (r.y - q.y)
        return when {
            v > 1e-5f -> 1
            v < -1e-5f -> -1
            else -> 0
        }
    }

    private fun onSegment(p: InkPagePoint, q: InkPagePoint, r: InkPagePoint): Boolean =
        q.x in minOf(p.x, r.x)..maxOf(p.x, r.x) &&
            q.y in minOf(p.y, r.y)..maxOf(p.y, r.y)

    private fun distanceToPoint(a: InkPagePoint, b: InkPagePoint): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        return sqrt(dx * dx + dy * dy)
    }

    private fun distanceToSegment(p: InkPagePoint, a: InkPagePoint, b: InkPagePoint): Float {
        val abx = b.x - a.x
        val aby = b.y - a.y
        val apx = p.x - a.x
        val apy = p.y - a.y
        val abLenSq = abx * abx + aby * aby
        val t = if (abLenSq == 0f) 0f else ((apx * abx + apy * aby) / abLenSq).coerceIn(0f, 1f)
        val cx = a.x + t * abx
        val cy = a.y + t * aby
        val dx = p.x - cx
        val dy = p.y - cy
        return sqrt(dx * dx + dy * dy)
    }
}
