package com.lexpira.core.ink

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Recognized geometric primitives produced by Hold-to-Snap analysis.
 */
enum class SnappedShapeKind {
    LINE,
    ARROW,
    RECTANGLE,
    ELLIPSE,
    CIRCLE,
    LEFT_BRACKET,
    RIGHT_BRACKET,
}

/**
 * Cleanly resampled geometric stroke ready to commit as a standard vector [InkStroke].
 */
data class SnappedShape(
    val kind: SnappedShapeKind,
    val samples: List<StylusSample>,
    val confidence: Float,
)

/**
 * Pure-Kotlin Hold-to-Snap shape recognizer operating in `PdfPageSpace`.
 *
 * When the stylus tip holds still (`< 6px` movement for `>= 400ms`) at the end of a stroke,
 * [recognize] analyzes the raw [StylusSample] stream and snaps recognized lines, arrows,
 * rectangles, ellipses/circles, and vertical academic margin brackets (`[` / `]`) into
 * clean resampled vector polylines compatible with [StrokeCodec], [InkHistoryManager],
 * erasers, lasso selection, and PDF export.
 */
object ShapeSnapRecognizer {

    const val DEFAULT_HOLD_DURATION_MS: Long = 400L
    const val DEFAULT_STILL_RADIUS_PX: Float = 6f
    const val MIN_SHAPE_SPAN_PT: Float = 12f

    private const val HORIZONTAL_VERTICAL_SNAP_DEGREES = 6.0
    private const val RESAMPLE_STEP_PT = 3.5f

    /**
     * Checks whether the trailing end of [points] (in viewport pixels with timestamps)
     * satisfies the Hold-to-Snap stillness condition (`>= holdDurationMs` within `stillRadiusPx`).
     */
    fun isHoldTriggered(
        anchorX: Float,
        anchorY: Float,
        anchorTimeMs: Long,
        currentX: Float,
        currentY: Float,
        currentTimeMs: Long,
        holdDurationMs: Long = DEFAULT_HOLD_DURATION_MS,
        stillRadiusPx: Float = DEFAULT_STILL_RADIUS_PX,
    ): Boolean {
        if (currentTimeMs - anchorTimeMs < holdDurationMs) return false
        return hypot(currentX - anchorX, currentY - anchorY) < stillRadiusPx
    }

    /**
     * Attempts to recognize a clean geometric shape from raw `PdfPageSpace` [samples].
     * Returns `null` when the stroke looks like freehand writing rather than a primitive.
     */
    fun recognize(
        samples: List<StylusSample>,
        dwellTrimRadiusPt: Float = 2.5f,
    ): SnappedShape? {
        if (samples.size < 4) return null
        val trimmed = trimTrailingDwell(samples, dwellTrimRadiusPt)
        if (trimmed.size < 3) return null

        val pts = trimmed.map { InkPagePoint(it.x, it.y) }
        val bounds = InkPageRect.of(pts)
        val diag = hypot(bounds.width, bounds.height)
        if (!diag.isFinite() || diag < MIN_SHAPE_SPAN_PT) return null

        val totalLength = polylineLength(pts)
        if (!totalLength.isFinite() || totalLength < MIN_SHAPE_SPAN_PT) return null

        val template = representativeSample(trimmed)

        // 1. Straight line (open, low deviation from chord, no sharp reversal).
        tryRecognizeLine(pts, totalLength, template)?.let { return it }

        // 2. Arrow (straight shaft + sharp barb/V reversal at the tip).
        tryRecognizeArrow(pts, totalLength, template)?.let { return it }

        // 3. Vertical academic margin bracket (`[` or `]`).
        tryRecognizeBracket(pts, bounds, diag, template)?.let { return it }

        // 4. Closed geometric primitives: Rectangle vs Ellipse / Circle.
        tryRecognizeClosedShape(pts, bounds, diag, totalLength, template)?.let { return it }

        return null
    }

    /**
     * Projects a highlighter point onto a straight line locked to the stroke's anchor axis.
     * Defaults to horizontal line-lock so text highlighting stays ruler-straight; if the stroke
     * starts decisively vertical (`|dy| > |dx| * 2.2` beyond [axisDecisionThreshold]), locks X.
     */
    fun straightenHighlighterPoint(
        anchor: InkPagePoint,
        current: InkPagePoint,
        lockedAxis: StraightAxis?,
        axisDecisionThreshold: Float = 8f,
    ): Pair<InkPagePoint, StraightAxis?> {
        val dx = current.x - anchor.x
        val dy = current.y - anchor.y
        val axis = lockedAxis ?: when {
            hypot(dx, dy) < axisDecisionThreshold -> StraightAxis.HORIZONTAL
            abs(dy) > abs(dx) * 2.2f -> StraightAxis.VERTICAL
            else -> StraightAxis.HORIZONTAL
        }
        val resolvedAxis = if (lockedAxis == null && hypot(dx, dy) < axisDecisionThreshold) null else axis
        val snapped = when (axis) {
            StraightAxis.HORIZONTAL -> InkPagePoint(current.x, anchor.y)
            StraightAxis.VERTICAL -> InkPagePoint(anchor.x, current.y)
        }
        return snapped to resolvedAxis
    }

    enum class StraightAxis { HORIZONTAL, VERTICAL }

    // ---- Classifiers -----------------------------------------------------------

    private fun tryRecognizeLine(
        pts: List<InkPagePoint>,
        totalLength: Float,
        template: StylusSample,
    ): SnappedShape? {
        val start = pts.first()
        val end = pts.last()
        val chord = dist(start, end)
        if (chord < MIN_SHAPE_SPAN_PT) return null
        val straightnessRatio = totalLength / chord
        if (straightnessRatio > 1.20f) return null

        val maxDeviation = pts.maxOf { perpendicularDistance(it, start, end) }
        val normalizedError = maxDeviation / chord
        if (normalizedError > 0.085f) return null

        val snappedEnd = snapEndpointAngle(start, end)
        val resampled = resamplePolyline(listOf(start, snappedEnd), template)
        val confidence = (1f - normalizedError / 0.085f * 0.35f).coerceIn(0.6f, 0.99f)
        return SnappedShape(
            kind = SnappedShapeKind.LINE,
            samples = resampled,
            confidence = confidence,
        )
    }

    private fun tryRecognizeArrow(
        pts: List<InkPagePoint>,
        totalLength: Float,
        template: StylusSample,
    ): SnappedShape? {
        if (pts.size < 6) return null
        val start = pts.first()

        // Find the tip: point furthest from start, expected to sit after at least 42% of total arc length.
        var tipIdx = -1
        var maxDistFromStart = 0f
        var cumLen = 0f
        val cumLengths = FloatArray(pts.size)
        for (i in 1 until pts.size) {
            cumLen += dist(pts[i - 1], pts[i])
            cumLengths[i] = cumLen
        }
        for (i in 2 until pts.size - 1) {
            val d = dist(start, pts[i])
            if (d > maxDistFromStart) {
                maxDistFromStart = d
                tipIdx = i
            }
        }
        if (tipIdx < 2 || tipIdx >= pts.size - 1) return null

        val shaftArc = cumLengths[tipIdx]
        val headArc = totalLength - shaftArc
        val shaftLen = maxDistFromStart
        if (shaftLen < MIN_SHAPE_SPAN_PT * 1.4f) return null
        if (headArc < shaftLen * 0.10f || headArc > shaftLen * 0.75f) return null
        if (shaftArc / shaftLen > 1.22f) return null

        val tip = pts[tipIdx]
        var maxShaftDev = 0f
        for (i in 0..tipIdx) {
            maxShaftDev = maxOf(maxShaftDev, perpendicularDistance(pts[i], start, tip))
        }
        if (maxShaftDev / shaftLen > 0.095f) return null

        // Verify the tail after the tip forms an acute backward barb rather than continuing forward or closing a loop.
        val headPoints = pts.subList(tipIdx, pts.size)
        val shaftDirX = (tip.x - start.x) / shaftLen
        val shaftDirY = (tip.y - start.y) / shaftLen

        var bestBarbDist = 0f
        var bestBarbDot = 1f
        for (i in 1 until headPoints.size) {
            val vx = headPoints[i].x - tip.x
            val vy = headPoints[i].y - tip.y
            val len = hypot(vx, vy)
            if (len > bestBarbDist) {
                bestBarbDist = len
                bestBarbDot = (vx * shaftDirX + vy * shaftDirY) / len
            }
        }
        // Backward barb makes angle 110..172 degrees with shaft direction => dot in [-0.99, -0.34].
        if (bestBarbDist < shaftLen * 0.08f || bestBarbDist > shaftLen * 0.48f) return null
        if (bestBarbDot > -0.30f || bestBarbDot < -0.995f) return null
        // Reject shapes whose tail comes all the way back near start (looks like closed loop / V-fold).
        if (dist(pts.last(), start) < shaftLen * 0.45f) return null

        val snappedTip = snapEndpointAngle(start, tip)
        val finalShaftLen = dist(start, snappedTip)
        val angle = atan2((snappedTip.y - start.y).toDouble(), (snappedTip.x - start.x).toDouble())
        val barbLength = (bestBarbDist.coerceIn(finalShaftLen * 0.14f, finalShaftLen * 0.30f))
            .coerceIn(8f, 28f)
        val barbSpreadRad = Math.toRadians(28.0)

        val leftBarb = InkPagePoint(
            x = snappedTip.x - (cos(angle - barbSpreadRad) * barbLength).toFloat(),
            y = snappedTip.y - (sin(angle - barbSpreadRad) * barbLength).toFloat(),
        )
        val rightBarb = InkPagePoint(
            x = snappedTip.x - (cos(angle + barbSpreadRad) * barbLength).toFloat(),
            y = snappedTip.y - (sin(angle + barbSpreadRad) * barbLength).toFloat(),
        )

        val arrowPolyline = listOf(start, snappedTip, leftBarb, snappedTip, rightBarb)
        val resampled = resamplePolyline(arrowPolyline, template)
        return SnappedShape(
            kind = SnappedShapeKind.ARROW,
            samples = resampled,
            confidence = 0.88f,
        )
    }

    private fun tryRecognizeBracket(
        pts: List<InkPagePoint>,
        bounds: InkPageRect,
        diag: Float,
        template: StylusSample,
    ): SnappedShape? {
        if (bounds.height < 22f || bounds.width < 5f) return null
        if (bounds.height < bounds.width * 1.35f) return null

        val closureDist = dist(pts.first(), pts.last())
        if (closureDist < bounds.height * 0.45f) return null

        val simplified = ramerDouglasPeucker(pts, epsilon = (diag * 0.055f).coerceIn(2.5f, 14f))
        if (simplified.size !in 4..5) return null

        // For 4 points: p0 -> p1 (top serif), p1 -> p2 (vertical spine), p2 -> p3 (bottom serif).
        // If 5 points due to slight bend in spine, collapse middle spine points to p1 -> p3.
        val p0 = simplified.first()
        val p1 = simplified[1]
        val p2 = simplified[simplified.size - 2]
        val p3 = simplified.last()

        val spineDx = abs(p2.x - p1.x)
        val spineDy = abs(p2.y - p1.y)
        if (spineDy < bounds.height * 0.55f) return null
        if (spineDx > spineDy * 0.28f) return null

        val topSerifDx = p0.x - p1.x
        val topSerifDy = abs(p0.y - p1.y)
        val botSerifDx = p3.x - p2.x
        val botSerifDy = abs(p3.y - p2.y)

        val minSerifLen = maxOf(4f, bounds.width * 0.35f)
        if (abs(topSerifDx) < minSerifLen || abs(botSerifDx) < minSerifLen) return null
        // Both serifs must point horizontally to the SAME side of the vertical spine.
        if (topSerifDx * botSerifDx <= 0f) return null
        if (topSerifDy > abs(topSerifDx) * 0.75f || botSerifDy > abs(botSerifDx) * 0.75f) return null

        // Ensure all raw points stay reasonably close to the 3 bracket segments.
        val maxErr = pts.maxOf { p ->
            minOf(
                distanceToSegment(p, p0, p1),
                distanceToSegment(p, p1, p2),
                distanceToSegment(p, p2, p3),
            )
        }
        if (maxErr / diag > 0.11f) return null

        val spineX = (p1.x + p2.x) * 0.5f
        val topY = minOf(p0.y, p1.y, p2.y, p3.y)
        val bottomY = maxOf(p0.y, p1.y, p2.y, p3.y)
        val serifLen = ((abs(topSerifDx) + abs(botSerifDx)) * 0.5f)
            .coerceIn(6f, (bottomY - topY) * 0.35f)

        val isLeftBracket = topSerifDx > 0f // serifs point right => `[`
        val tipX = if (isLeftBracket) spineX + serifLen else spineX - serifLen

        // Preserve draw direction (top-to-bottom vs bottom-to-top).
        val topToBottom = p0.y <= p3.y
        val vertices = if (topToBottom) {
            listOf(
                InkPagePoint(tipX, topY),
                InkPagePoint(spineX, topY),
                InkPagePoint(spineX, bottomY),
                InkPagePoint(tipX, bottomY),
            )
        } else {
            listOf(
                InkPagePoint(tipX, bottomY),
                InkPagePoint(spineX, bottomY),
                InkPagePoint(spineX, topY),
                InkPagePoint(tipX, topY),
            )
        }

        val resampled = resamplePolyline(vertices, template)
        return SnappedShape(
            kind = if (isLeftBracket) SnappedShapeKind.LEFT_BRACKET else SnappedShapeKind.RIGHT_BRACKET,
            samples = resampled,
            confidence = 0.87f,
        )
    }

    private fun tryRecognizeClosedShape(
        pts: List<InkPagePoint>,
        bounds: InkPageRect,
        diag: Float,
        totalLength: Float,
        template: StylusSample,
    ): SnappedShape? {
        if (bounds.width < 10f || bounds.height < 10f) return null
        val closureDist = dist(pts.first(), pts.last())
        val maxClosure = maxOf(diag * 0.28f, 18f)
        if (closureDist > maxClosure) return null
        if (totalLength < diag * 1.75f) return null

        // Check angular sweep around bounding-box center to reject thin loops/lines folded back on themselves.
        val cx = (bounds.left + bounds.right) * 0.5f
        val cy = (bounds.top + bounds.bottom) * 0.5f
        val rx = (bounds.width * 0.5f).coerceAtLeast(1f)
        val ry = (bounds.height * 0.5f).coerceAtLeast(1f)

        val angularSweep = computeAngularSweep(pts, cx, cy)
        if (angularSweep < PI * 1.45) return null

        // Fit 1: Axis-aligned rectangle perimeter RMS error (normalized by diagonal).
        var rectSqSum = 0.0
        var topHits = 0
        var bottomHits = 0
        var leftHits = 0
        var rightHits = 0
        val edgeTol = maxOf(diag * 0.14f, 6f)
        for (p in pts) {
            val dL = abs(p.x - bounds.left)
            val dR = abs(p.x - bounds.right)
            val dT = abs(p.y - bounds.top)
            val dB = abs(p.y - bounds.bottom)
            val dMin = minOf(dL, dR, dT, dB)
            rectSqSum += (dMin * dMin).toDouble()
            if (dT <= edgeTol) topHits++
            if (dB <= edgeTol) bottomHits++
            if (dL <= edgeTol) leftHits++
            if (dR <= edgeTol) rightHits++
        }
        val rectRms = (sqrt(rectSqSum / pts.size) / diag).toFloat()
        val rectCoversAllEdges = topHits >= 2 && bottomHits >= 2 && leftHits >= 2 && rightHits >= 2

        // Fit 2: Ellipse normalized radial RMS error: r = hypot((x-cx)/rx, (y-cy)/ry), ideal r == 1.
        var ellipseSqSum = 0.0
        for (p in pts) {
            val nx = (p.x - cx) / rx
            val ny = (p.y - cy) / ry
            val r = hypot(nx, ny)
            val err = r - 1.0f
            ellipseSqSum += (err * err).toDouble()
        }
        val ellipseRms = sqrt(ellipseSqSum / pts.size).toFloat()

        // Also inspect corner structure via RDP to reinforce rectangle vs ellipse discrimination.
        val rdp = ramerDouglasPeucker(pts, epsilon = (diag * 0.045f).coerceIn(2.5f, 12f))
        val looksLikeFourCornerPolygon = rdp.size in 4..6 && hasRightAngleCorners(rdp)

        val rectCandidate = rectCoversAllEdges && rectRms <= 0.088f
        val ellipseCandidate = ellipseRms <= 0.145f

        val pickRectangle = when {
            rectCandidate && !ellipseCandidate -> true
            !rectCandidate && ellipseCandidate -> false
            rectCandidate && ellipseCandidate -> {
                // Compare relative fit: on a true rectangle rectRms << ellipseRms (~0.02 vs ~0.15);
                // on a true ellipse ellipseRms << rectRms (~0.04 vs ~0.11).
                if (looksLikeFourCornerPolygon && rectRms <= ellipseRms * 0.95f) {
                    true
                } else {
                    rectRms * 1.35f < ellipseRms
                }
            }
            else -> false
        }

        if (pickRectangle) {
            val rectVertices = listOf(
                InkPagePoint(bounds.left, bounds.top),
                InkPagePoint(bounds.right, bounds.top),
                InkPagePoint(bounds.right, bounds.bottom),
                InkPagePoint(bounds.left, bounds.bottom),
                InkPagePoint(bounds.left, bounds.top),
            )
            val resampled = resamplePolyline(rectVertices, template)
            val confidence = (1f - rectRms / 0.088f * 0.35f).coerceIn(0.65f, 0.98f)
            return SnappedShape(
                kind = SnappedShapeKind.RECTANGLE,
                samples = resampled,
                confidence = confidence,
            )
        }

        if (ellipseCandidate) {
            val aspectRatio = minOf(rx, ry) / maxOf(rx, ry)
            val isCircle = aspectRatio >= 0.85f
            val finalRx = if (isCircle) (rx + ry) * 0.5f else rx
            val finalRy = if (isCircle) (rx + ry) * 0.5f else ry
            val segments = (maxOf(finalRx, finalRy) * 0.75f).roundToInt().coerceIn(40, 96)
            val circlePts = ArrayList<InkPagePoint>(segments + 1)
            val startAngle = atan2((pts.first().y - cy).toDouble(), (pts.first().x - cx).toDouble())
            val ccw = signedPolygonArea(pts) >= 0.0
            val dir = if (ccw) 1.0 else -1.0
            for (i in 0..segments) {
                val theta = startAngle + dir * (2.0 * PI * i / segments)
                circlePts.add(
                    InkPagePoint(
                        x = cx + (cos(theta) * finalRx).toFloat(),
                        y = cy + (sin(theta) * finalRy).toFloat(),
                    ),
                )
            }
            val resampled = buildSamples(circlePts, template)
            val confidence = (1f - ellipseRms / 0.145f * 0.35f).coerceIn(0.65f, 0.98f)
            return SnappedShape(
                kind = if (isCircle) SnappedShapeKind.CIRCLE else SnappedShapeKind.ELLIPSE,
                samples = resampled,
                confidence = confidence,
            )
        }

        return null
    }

    // ---- Geometry & Resampling Helpers -----------------------------------------

    private fun trimTrailingDwell(
        samples: List<StylusSample>,
        radiusPt: Float,
    ): List<StylusSample> {
        val last = samples.last()
        var endIdx = samples.lastIndex
        while (endIdx > 1) {
            val prev = samples[endIdx - 1]
            if (hypot(prev.x - last.x, prev.y - last.y) <= radiusPt) {
                endIdx--
            } else {
                break
            }
        }
        // Keep one final anchor point so the stroke endpoint is preserved.
        val keepEnd = (endIdx + 1).coerceAtMost(samples.size)
        return samples.subList(0, keepEnd)
    }

    private fun snapEndpointAngle(start: InkPagePoint, end: InkPagePoint): InkPagePoint {
        val dx = end.x - start.x
        val dy = end.y - start.y
        val len = hypot(dx, dy)
        if (len < 1f) return end
        val deg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble()))
        val nearestCardinal = (deg / 90.0).roundToInt() * 90.0
        if (abs(deg - nearestCardinal) <= HORIZONTAL_VERTICAL_SNAP_DEGREES) {
            val rad = Math.toRadians(nearestCardinal)
            return InkPagePoint(
                x = start.x + (cos(rad) * len).toFloat(),
                y = start.y + (sin(rad) * len).toFloat(),
            )
        }
        return end
    }

    private fun representativeSample(samples: List<StylusSample>): StylusSample {
        val pressures = samples.mapNotNull { it.pressure }.sorted()
        val medianPressure = pressures.getOrNull(pressures.size / 2)
        val tilts = samples.mapNotNull { it.tiltRadians }.sorted()
        val medianTilt = tilts.getOrNull(tilts.size / 2)
        val orient = samples.firstOrNull { it.orientationRadians != null }?.orientationRadians
        val toolType = samples.first().toolType
        return StylusSample(
            x = 0f,
            y = 0f,
            pressure = medianPressure,
            tiltRadians = medianTilt,
            orientationRadians = orient,
            elapsedTimeMillis = 0L,
            toolType = toolType,
        )
    }

    private fun resamplePolyline(
        vertices: List<InkPagePoint>,
        template: StylusSample,
    ): List<StylusSample> {
        val outPts = ArrayList<InkPagePoint>(64)
        for (i in 0 until vertices.size - 1) {
            val a = vertices[i]
            val b = vertices[i + 1]
            val segLen = dist(a, b)
            val steps = (segLen / RESAMPLE_STEP_PT).roundToInt().coerceIn(4, 96)
            val startStep = if (i == 0) 0 else 1
            for (s in startStep..steps) {
                val t = s.toFloat() / steps.toFloat()
                outPts.add(
                    InkPagePoint(
                        x = a.x + (b.x - a.x) * t,
                        y = a.y + (b.y - a.y) * t,
                    ),
                )
            }
        }
        return buildSamples(outPts, template)
    }

    private fun buildSamples(
        points: List<InkPagePoint>,
        template: StylusSample,
    ): List<StylusSample> {
        val stepMs = 4L
        return points.mapIndexed { idx, pt ->
            template.copy(
                x = pt.x,
                y = pt.y,
                elapsedTimeMillis = idx * stepMs,
            )
        }
    }

    private fun hasRightAngleCorners(rdp: List<InkPagePoint>): Boolean {
        if (rdp.size < 4) return false
        var rightAngleCount = 0
        for (i in 1 until rdp.size - 1) {
            val v1x = rdp[i].x - rdp[i - 1].x
            val v1y = rdp[i].y - rdp[i - 1].y
            val v2x = rdp[i + 1].x - rdp[i].x
            val v2y = rdp[i + 1].y - rdp[i].y
            val l1 = hypot(v1x, v1y)
            val l2 = hypot(v2x, v2y)
            if (l1 > 1f && l2 > 1f) {
                val cosTheta = (v1x * v2x + v1y * v2y) / (l1 * l2)
                if (abs(cosTheta) <= 0.42f) rightAngleCount++
            }
        }
        return rightAngleCount >= 2
    }

    private fun computeAngularSweep(pts: List<InkPagePoint>, cx: Float, cy: Float): Double {
        var totalSweep = 0.0
        var prevAngle = atan2((pts[0].y - cy).toDouble(), (pts[0].x - cx).toDouble())
        for (i in 1 until pts.size) {
            val angle = atan2((pts[i].y - cy).toDouble(), (pts[i].x - cx).toDouble())
            var delta = angle - prevAngle
            while (delta > PI) delta -= 2.0 * PI
            while (delta < -PI) delta += 2.0 * PI
            totalSweep += delta
            prevAngle = angle
        }
        return abs(totalSweep)
    }

    private fun signedPolygonArea(pts: List<InkPagePoint>): Double {
        var area = 0.0
        for (i in pts.indices) {
            val a = pts[i]
            val b = pts[(i + 1) % pts.size]
            area += (a.x * b.y - b.x * a.y).toDouble()
        }
        return area * 0.5
    }

    private fun ramerDouglasPeucker(
        pts: List<InkPagePoint>,
        epsilon: Float,
    ): List<InkPagePoint> {
        if (pts.size <= 2) return pts
        var maxDist = 0f
        var maxIdx = 0
        val start = pts.first()
        val end = pts.last()
        for (i in 1 until pts.lastIndex) {
            val d = distanceToSegment(pts[i], start, end)
            if (d > maxDist) {
                maxDist = d
                maxIdx = i
            }
        }
        return if (maxDist > epsilon) {
            val left = ramerDouglasPeucker(pts.subList(0, maxIdx + 1), epsilon)
            val right = ramerDouglasPeucker(pts.subList(maxIdx, pts.size), epsilon)
            left.dropLast(1) + right
        } else {
            listOf(start, end)
        }
    }

    private fun polylineLength(pts: List<InkPagePoint>): Float {
        var sum = 0f
        for (i in 1 until pts.size) {
            sum += dist(pts[i - 1], pts[i])
        }
        return sum
    }

    private fun dist(a: InkPagePoint, b: InkPagePoint): Float = hypot(b.x - a.x, b.y - a.y)

    private fun perpendicularDistance(p: InkPagePoint, a: InkPagePoint, b: InkPagePoint): Float {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val len = hypot(dx, dy)
        if (len < 1e-5f) return dist(p, a)
        return abs(dy * p.x - dx * p.y + b.x * a.y - b.y * a.x) / len
    }

    private fun distanceToSegment(p: InkPagePoint, a: InkPagePoint, b: InkPagePoint): Float {
        val abx = b.x - a.x
        val aby = b.y - a.y
        val apx = p.x - a.x
        val apy = p.y - a.y
        val lenSq = abx * abx + aby * aby
        val t = if (lenSq == 0f) 0f else ((apx * abx + apy * aby) / lenSq).coerceIn(0f, 1f)
        val cx = a.x + t * abx
        val cy = a.y + t * aby
        return hypot(p.x - cx, p.y - cy)
    }
}
