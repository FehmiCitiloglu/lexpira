package com.lexpira.core.annotation.geometry

import com.lexpira.core.annotation.model.HighlightSemantic
import com.lexpira.core.annotation.model.PageGeometry
import com.lexpira.core.annotation.model.TextQuad
import kotlin.math.abs

/**
 * Text-aware highlight geometry: turns anchored per-page quads into renderable
 * bands and resolves the alpha/z-order of overlapping highlights.
 *
 * Pure Kotlin, no Android imports, deterministic: identical input always produces
 * identical output.
 *
 * ## Geometry rules
 *
 * A multiline selection is NEVER approximated by one giant bounding rectangle:
 * every visual line keeps its own quad (or quads). [mergeQuads] only consolidates
 * quads that share a visual line and touch or overlap horizontally, so word-level
 * quads become line-level quads while the multiline structure survives untouched.
 *
 * ## Overlap precedence (documented, deterministic)
 *
 * Overlapping bands (rects intersecting with positive area on the same page) form
 * an overlap cluster. Within a cluster the paint order (bottom first, later entries
 * render on top) is:
 *
 * 1. earlier [HighlightBand.createdAt] first — later-created highlights render on top;
 * 2. on timestamp ties, LOWER [HighlightSemantic] precedence first, so the semantic
 *    that appears earlier in [DEFAULT_PRECEDENCE] renders on top;
 * 3. on full ties, [HighlightBand.annotationId] ascending.
 *
 * Text readability is preserved by capping the COMBINED opacity of a cluster at
 * [MAX_COMBINED_OPACITY]: each member's [HighlightBand.opacity] (coerced into 0..1)
 * is multiplied by `min(1, MAX_COMBINED_OPACITY / sumOfClusterOpacities)`, so the
 * member opacities of a cluster always sum to at most [MAX_COMBINED_OPACITY] and
 * relative weight between overlapping highlights is preserved. The result is
 * returned as [HighlightBand.effectiveOpacity] on every band (also for bands that
 * overlap nothing: they are simply capped at [MAX_COMBINED_OPACITY]).
 */
object HighlightRegionBuilder {

    /** Upper bound for the summed opacity of overlapping highlights. */
    const val MAX_COMBINED_OPACITY = 0.75f

    /** Default semantic precedence, highest first. */
    val DEFAULT_PRECEDENCE: List<HighlightSemantic> = listOf(
        HighlightSemantic.IMPORTANT,
        HighlightSemantic.DEFINITION,
        HighlightSemantic.EVIDENCE,
        HighlightSemantic.QUESTION,
        HighlightSemantic.REVIEW,
        HighlightSemantic.CUSTOM,
    )

    /**
     * One highlight band on one page.
     *
     * @property rects per-line quads; never merged into a single bounding box.
     * @property colorArgb ARGB fill color of the highlight.
     * @property opacity requested opacity in 0..1 (coerced).
     * @property semantic semantic purpose; drives z-order on creation-time ties.
     *   Defaults to [HighlightSemantic.CUSTOM] (lowest default precedence).
     * @property createdAt creation timestamp; later values render on top. Only the
     *   relative order of values matters.
     * @property effectiveOpacity the opacity to actually paint with: equals
     *   [opacity] until [resolveOverlaps] computes the 0.75 combined cap.
     */
    data class HighlightBand(
        val pageIndex: Int,
        val rects: List<TextQuad>,
        val annotationId: String,
        val colorArgb: Long,
        val opacity: Float,
        val semantic: HighlightSemantic = HighlightSemantic.CUSTOM,
        val createdAt: Long = 0L,
        val effectiveOpacity: Float = opacity,
    )

    /**
     * Builds one [HighlightBand] per page of an anchored selection.
     *
     * Quads on the same page are consolidated with [mergeQuads] (same-line merges
     * only), so the band's [HighlightBand.rects] are per-line rectangles and a
     * multiline selection stays a list of per-line rects — never one giant rect.
     * When several [PageGeometry] entries share a page index their quads are
     * merged into that page's single band.
     *
     * @param semantic and [createdAt] are optional trailing metadata used by
     *   [resolveOverlaps]; they default to values that place the band at the
     *   lowest precedence.
     */
    fun bandsFor(
        annotationId: String,
        geometry: List<PageGeometry>,
        colorArgb: Long,
        opacity: Float,
        semantic: HighlightSemantic = HighlightSemantic.CUSTOM,
        createdAt: Long = 0L,
    ): List<HighlightBand> {
        val coerced = opacity.coerceIn(0f, 1f)
        return geometry
            .groupBy { it.pageIndex }
            .toSortedMap()
            .map { (pageIndex, pages) ->
                HighlightBand(
                    pageIndex = pageIndex,
                    rects = mergeQuads(pages.flatMap { it.quads }),
                    annotationId = annotationId,
                    colorArgb = colorArgb,
                    opacity = coerced,
                    semantic = semantic,
                    createdAt = createdAt,
                    effectiveOpacity = coerced,
                )
            }
    }

    /**
     * Merges quads that lie on the SAME visual line and touch or overlap
     * horizontally; quads on different lines are never merged, so multiline
     * structure is preserved.
     *
     * "Same visual line" means `|centerY difference| <= rowTolerance` measured
     * against the line's first (topmost, then leftmost) quad; "adjacent" means the
     * next quad's left edge is at most [rowTolerance] right of the running merged
     * right edge (overlapping quads always merge). Merged rects are the bounding
     * box of their members. The result is sorted top-to-bottom, left-to-right.
     *
     * @param rowTolerance vertical line tolerance and horizontal adjacency
     *   tolerance in page points (coerced to >= 0).
     */
    fun mergeQuads(quads: List<TextQuad>, rowTolerance: Float = 2f): List<TextQuad> {
        if (quads.size <= 1) return quads
        val tolerance = rowTolerance.coerceAtLeast(0f)

        // Deterministic processing order: centerY asc, then left asc.
        val sorted = quads.sortedWith(compareBy({ it.centerY }, { it.left }))

        // Group into visual lines greedily against each line's reference centerY
        // (its first quad's). Sorted input keeps this deterministic.
        val lines = mutableListOf<MutableList<TextQuad>>()
        for (quad in sorted) {
            val line = lines.lastOrNull()
            if (line != null && abs(quad.centerY - line[0].centerY) <= tolerance) {
                line.add(quad)
            } else {
                lines.add(mutableListOf(quad))
            }
        }

        val merged = ArrayList<TextQuad>(lines.size)
        for (line in lines) {
            val byLeft = line.sortedWith(compareBy({ it.left }, { it.right }))
            var current = byLeft[0]
            for (i in 1 until byLeft.size) {
                val quad = byLeft[i]
                if (quad.left - current.right <= tolerance) {
                    // Same line and horizontally adjacent/overlapping: union.
                    current = TextQuad(
                        left = minOf(current.left, quad.left),
                        top = minOf(current.top, quad.top),
                        right = maxOf(current.right, quad.right),
                        bottom = maxOf(current.bottom, quad.bottom),
                    )
                } else {
                    merged.add(current)
                    current = quad
                }
            }
            merged.add(current)
        }
        return merged.sortedWith(compareBy({ it.top }, { it.left }))
    }

    /**
     * Resolves overlapping highlights into deterministic paint order plus a
     * computed [HighlightBand.effectiveOpacity] per band (see the class KDoc for
     * the precedence and cap rules).
     *
     * The returned list is in paint order within each page: page index ascending,
     * then bottom-to-top as described in the class KDoc — later entries render on
     * top. Bands are returned as copies; the input list is never modified.
     *
     * @param precedence semantic precedence, highest first; semantics missing from
     *   the list rank below every listed one.
     */
    fun resolveOverlaps(
        bands: List<HighlightBand>,
        precedence: List<HighlightSemantic> = DEFAULT_PRECEDENCE,
    ): List<HighlightBand> {
        if (bands.isEmpty()) return emptyList()
        val precedenceIndex = HashMap<HighlightSemantic, Int>(precedence.size)
        for ((index, semantic) in precedence.withIndex()) {
            precedenceIndex.putIfAbsent(semantic, index)
        }
        fun rank(semantic: HighlightSemantic): Int = precedenceIndex[semantic] ?: Int.MAX_VALUE

        val indexed = bands.withIndex().toList()
        val effective = FloatArray(indexed.size)

        // Overlap clustering per page: two bands overlap when any rect pair
        // intersects with positive area on the same page.
        for ((_, group) in indexed.groupBy { it.value.pageIndex }) {
            val cluster = IntArray(group.size) { -1 }
            var clusterCount = 0
            for (start in group.indices) {
                if (cluster[start] != -1) continue
                val queue = ArrayDeque<Int>()
                queue.add(start)
                cluster[start] = clusterCount
                while (queue.isNotEmpty()) {
                    val a = queue.removeFirst()
                    for (b in group.indices) {
                        if (cluster[b] == -1 && bandsOverlap(group[a].value, group[b].value)) {
                            cluster[b] = clusterCount
                            queue.add(b)
                        }
                    }
                }
                clusterCount++
            }
            for (c in 0 until clusterCount) {
                val members = group.indices.filter { cluster[it] == c }
                val total = members.fold(0f) { acc, m -> acc + group[m].value.opacity.coerceIn(0f, 1f) }
                val scale =
                    if (total > MAX_COMBINED_OPACITY) MAX_COMBINED_OPACITY / total else 1f
                for (m in members) {
                    effective[group[m].index] = group[m].value.opacity.coerceIn(0f, 1f) * scale
                }
            }
        }

        // Paint order: per page, earlier creation first (renders under), semantic
        // precedence ascending toward the top, then annotationId for stability.
        return indexed
            .sortedWith(
                compareBy(
                    { it.value.pageIndex },
                    { it.value.createdAt },
                    { -rank(it.value.semantic) },
                    { it.value.annotationId },
                )
            )
            .map { (index, band) -> band.copy(effectiveOpacity = effective[index]) }
    }

    /** True when [a] and [b] share a page and any rect pair overlaps with positive area. */
    private fun bandsOverlap(a: HighlightBand, b: HighlightBand): Boolean {
        if (a.pageIndex != b.pageIndex) return false
        for (ra in a.rects) {
            for (rb in b.rects) {
                if (ra.left < rb.right && ra.right > rb.left &&
                    ra.top < rb.bottom && ra.bottom > rb.top
                ) {
                    return true
                }
            }
        }
        return false
    }
}