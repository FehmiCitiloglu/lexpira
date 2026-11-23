package com.lexpira.core.ink

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Eraser interaction mode:
 * - [WHOLE_STROKE]: touching any segment removes the entire stroke.
 * - [PARTIAL]: splits touched strokes cleanly along the eraser circle/capsule boundary
 *   into 0..N surviving sub-strokes, undoable as a single atomic [InkCommand.Composite].
 */
enum class EraserMode {
    WHOLE_STROKE,
    PARTIAL,
}

/**
 * Result of applying a partial-erase sweep to a list of strokes on one page.
 */
data class PartialEraseResult(
    /** Original strokes touched and removed/replaced by the eraser. */
    val removed: List<InkStroke>,
    /** Newly split surviving sub-strokes replacing touched strokes (0..N per removed stroke). */
    val added: List<InkStroke>,
) {
    val hasChanges: Boolean get() = removed.isNotEmpty()

    /** Wraps the removal and surviving fragment additions into one atomic undoable command. */
    fun toCompositeCommand(): InkCommand.Composite? {
        if (removed.isEmpty()) return null
        val ops = ArrayList<InkCommand>(removed.size + added.size)
        for (stroke in removed) ops.add(InkCommand.EraseStroke(stroke))
        for (fragment in added) ops.add(InkCommand.AddStroke(fragment))
        return InkCommand.Composite(ops)
    }
}

/**
 * Pure-Kotlin geometry engine for partial stroke erasure (`EraserMode.PARTIAL`).
 *
 * Operates exclusively in `PdfPageSpace` (points). Each stroke segment is tested against
 * the swept eraser capsule (`segStart -> segEnd`, radius `baseRadiusPoints + strokeWidth/2`)
 * with exact boundary interpolation so even long sparse segments (such as snapped lines or
 * fast pen strokes) split right at the eraser edge.
 */
object PartialStrokeEraser {

    private const val MIN_FRAGMENT_LENGTH_PT = 0.75f
    private const val SUBDIVIDE_STEP_PT = 2.0f

    fun isHighlighterStroke(stroke: InkStroke): Boolean =
        BuiltInBrushPresets.forStrokePresetId(stroke.brushPresetId)?.kind == InkToolKind.HIGHLIGHTER

    /**
     * Erases portions of [strokes] on [pageIndex] touched by the eraser capsule
     * `([segStart], [segEnd])` with radius [baseRadiusPoints].
     */
    fun eraseSegment(
        strokes: List<InkStroke>,
        pageIndex: Int,
        segStart: InkPagePoint,
        segEnd: InkPagePoint,
        baseRadiusPoints: Float,
        highlighterOnly: Boolean = false,
        updatedAt: Long,
        newId: () -> String,
    ): PartialEraseResult {
        if (strokes.isEmpty() || !baseRadiusPoints.isFinite() || baseRadiusPoints <= 0f) {
            return PartialEraseResult(emptyList(), emptyList())
        }
        val removed = ArrayList<InkStroke>()
        val added = ArrayList<InkStroke>()

        for (stroke in strokes) {
            if (stroke.pageIndex != pageIndex) continue
            if (highlighterOnly && !isHighlighterStroke(stroke)) continue

            val hitRadius = baseRadiusPoints + stroke.style.baseThickness * 0.5f
            if (!StrokeEraseMatcher.strokeNearSegment(stroke, segStart, segEnd, hitRadius)) continue

            val split = splitStroke(
                stroke = stroke,
                segStart = segStart,
                segEnd = segEnd,
                hitRadius = hitRadius,
                updatedAt = updatedAt,
                newId = newId,
            )
            if (split != null) {
                removed.add(stroke)
                added.addAll(split)
            }
        }
        return PartialEraseResult(removed = removed, added = added)
    }

    /**
     * Splits a single [stroke] against the eraser capsule.
     * Returns `null` if the stroke was not actually clipped; returns an empty list if the
     * entire stroke was erased; returns 1..N sub-strokes if portions survived.
     */
    fun splitStroke(
        stroke: InkStroke,
        segStart: InkPagePoint,
        segEnd: InkPagePoint,
        hitRadius: Float,
        updatedAt: Long,
        newId: () -> String,
    ): List<InkStroke>? {
        val raw = stroke.samples
        if (raw.isEmpty()) return null
        if (raw.size == 1) {
            val d = distancePointToSegment(InkPagePoint(raw[0].x, raw[0].y), segStart, segEnd)
            return if (d <= hitRadius) emptyList() else null
        }

        // Densify long segments slightly so boundary splits on long straight lines stay crisp.
        val dense = densifyForSplit(raw)
        val erasedFlags = BooleanArray(dense.size)
        var anyErased = false
        for (i in dense.indices) {
            val pt = InkPagePoint(dense[i].x, dense[i].y)
            val inside = distancePointToSegment(pt, segStart, segEnd) <= hitRadius
            erasedFlags[i] = inside
            if (inside) anyErased = true
        }

        // Handle edge case where the eraser capsule crosses cleanly between two consecutive
        // dense samples without containing either sample center (unlikely after densification,
        // but checked defensively).
        if (!anyErased) {
            for (i in 0 until dense.size - 1) {
                val a = InkPagePoint(dense[i].x, dense[i].y)
                val b = InkPagePoint(dense[i + 1].x, dense[i + 1].y)
                if (segmentToSegmentDistance(a, b, segStart, segEnd) <= hitRadius) {
                    erasedFlags[i] = true
                    erasedFlags[i + 1] = true
                    anyErased = true
                }
            }
        }
        if (!anyErased) return null

        val survivingRuns = ArrayList<List<StylusSample>>()
        var currentRun = ArrayList<StylusSample>()

        fun flushRun() {
            if (currentRun.size >= 2 && runLength(currentRun) >= MIN_FRAGMENT_LENGTH_PT) {
                survivingRuns.add(rebaseTimestamps(currentRun))
            }
            currentRun = ArrayList()
        }

        for (i in dense.indices) {
            val curErased = erasedFlags[i]
            if (!curErased) {
                // Transition from erased -> surviving: insert boundary intersection sample.
                if (i > 0 && erasedFlags[i - 1]) {
                    val boundary = findBoundarySample(dense[i - 1], dense[i], segStart, segEnd, hitRadius, enterAlive = true)
                    currentRun.add(boundary)
                }
                currentRun.add(dense[i])
            } else {
                // Transition from surviving -> erased: append boundary exit sample and flush run.
                if (i > 0 && !erasedFlags[i - 1]) {
                    val boundary = findBoundarySample(dense[i - 1], dense[i], segStart, segEnd, hitRadius, enterAlive = false)
                    currentRun.add(boundary)
                    flushRun()
                }
            }
        }
        flushRun()

        return survivingRuns.map { samples ->
            stroke.copy(
                id = newId(),
                samples = samples,
                bounds = InkPageRect.of(samples.map { InkPagePoint(it.x, it.y) }),
                updatedAt = updatedAt,
                inputBatchBlob = null,
            )
        }
    }

    private fun densifyForSplit(samples: List<StylusSample>): List<StylusSample> {
        val out = ArrayList<StylusSample>(samples.size * 2)
        out.add(samples[0])
        for (i in 0 until samples.size - 1) {
            val a = samples[i]
            val b = samples[i + 1]
            val segLen = hypot(b.x - a.x, b.y - a.y)
            if (segLen > SUBDIVIDE_STEP_PT * 1.5f) {
                val steps = (segLen / SUBDIVIDE_STEP_PT).toInt().coerceIn(2, 64)
                for (s in 1 until steps) {
                    val t = s.toFloat() / steps.toFloat()
                    out.add(lerpSample(a, b, t))
                }
            }
            out.add(b)
        }
        return out
    }

    private fun findBoundarySample(
        a: StylusSample,
        b: StylusSample,
        segStart: InkPagePoint,
        segEnd: InkPagePoint,
        hitRadius: Float,
        enterAlive: Boolean,
    ): StylusSample {
        var lo = 0f
        var hi = 1f
        repeat(8) {
            val mid = (lo + hi) * 0.5f
            val m = lerpSample(a, b, mid)
            val inside = distancePointToSegment(InkPagePoint(m.x, m.y), segStart, segEnd) <= hitRadius
            if (enterAlive) {
                // a is inside, b is outside -> move lo up while inside
                if (inside) lo = mid else hi = mid
            } else {
                // a is outside, b is inside -> move hi down while inside
                if (inside) hi = mid else lo = mid
            }
        }
        val t = if (enterAlive) hi else lo
        return lerpSample(a, b, t)
    }

    private fun lerpSample(a: StylusSample, b: StylusSample, t: Float): StylusSample {
        val p = when {
            a.pressure != null && b.pressure != null -> a.pressure + (b.pressure - a.pressure) * t
            else -> a.pressure ?: b.pressure
        }
        val tilt = when {
            a.tiltRadians != null && b.tiltRadians != null -> a.tiltRadians + (b.tiltRadians - a.tiltRadians) * t
            else -> a.tiltRadians ?: b.tiltRadians
        }
        val elapsed = a.elapsedTimeMillis + ((b.elapsedTimeMillis - a.elapsedTimeMillis) * t).toLong()
        return StylusSample(
            x = a.x + (b.x - a.x) * t,
            y = a.y + (b.y - a.y) * t,
            pressure = p,
            tiltRadians = tilt,
            orientationRadians = a.orientationRadians ?: b.orientationRadians,
            elapsedTimeMillis = elapsed.coerceAtLeast(a.elapsedTimeMillis),
            toolType = a.toolType,
        )
    }

    private fun rebaseTimestamps(samples: List<StylusSample>): List<StylusSample> {
        val base = samples.first().elapsedTimeMillis
        var prev = -1L
        return samples.map { s ->
            val rel = (s.elapsedTimeMillis - base).coerceAtLeast(if (prev < 0L) 0L else prev + 1L)
            prev = rel
            s.copy(elapsedTimeMillis = rel)
        }
    }

    private fun runLength(samples: List<StylusSample>): Float {
        var len = 0f
        for (i in 1 until samples.size) {
            len += hypot(samples[i].x - samples[i - 1].x, samples[i].y - samples[i - 1].y)
        }
        return len
    }

    private fun distancePointToSegment(p: InkPagePoint, a: InkPagePoint, b: InkPagePoint): Float {
        val abx = b.x - a.x
        val aby = b.y - a.y
        val apx = p.x - a.x
        val apy = p.y - a.y
        val lenSq = abx * abx + aby * aby
        val t = if (lenSq == 0f) 0f else ((apx * abx + apy * aby) / lenSq).coerceIn(0f, 1f)
        val cx = a.x + t * abx
        val cy = a.y + t * aby
        return sqrt((p.x - cx) * (p.x - cx) + (p.y - cy) * (p.y - cy))
    }

    private fun segmentToSegmentDistance(
        a0: InkPagePoint,
        a1: InkPagePoint,
        b0: InkPagePoint,
        b1: InkPagePoint,
    ): Float {
        if (InkSelectionController.segmentsIntersect(a0, a1, b0, b1)) return 0f
        return min(
            min(distancePointToSegment(a0, b0, b1), distancePointToSegment(a1, b0, b1)),
            min(distancePointToSegment(b0, a0, a1), distancePointToSegment(b1, a0, a1)),
        )
    }
}
