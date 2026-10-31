package com.lexpira.core.annotation.anchor

import com.lexpira.core.annotation.model.AnchorResolution
import com.lexpira.core.annotation.model.AnchorStatus
import com.lexpira.core.annotation.model.DocumentFingerprint
import com.lexpira.core.annotation.model.DocumentTextAnchor
import com.lexpira.core.annotation.model.PageGeometry
import com.lexpira.core.annotation.model.PageTextItem
import com.lexpira.core.annotation.model.PageTextSnapshot
import com.lexpira.core.annotation.model.TextQuad

/**
 * Deterministic anchor resolution (docs/architecture/document-anchors.md). The
 * decision ladder is fixed and tested:
 *
 * 1. Revision mismatch downgrades confidence; it never aborts resolution.
 * 2. Exact range: stored offsets still slicing to the exact quote = strongest
 *    evidence (single-page anchors; multi-page anchors go through step 4).
 * 3. Geometry overlap between stored quads and current text items is collected as
 *    evidence (never the sole decision input unless text is gone entirely).
 * 4. ALL normalized quote occurrences across the given page snapshots are collected
 *    (multi-segment anchors match across consecutive snapshots).
 * 5. Candidates are scored on prefix context, suffix context, page proximity,
 *    geometry overlap and exact-range verification. A STRICTLY best candidate wins
 *    (RESOLVED_EXACT when range-verified, else RESOLVED_CONTEXTUAL).
 * 6. Ties are AMBIGUOUS — we never silently reattach to an arbitrary identical
 *    sentence. No text evidence + geometry still touching text = GEOMETRY_ONLY.
 *    Otherwise ORPHANED.
 *
 * All comparison goes through [TextNormalizer.normalizeForMatch], so OCR whitespace
 * noise, ligatures, casing and hyphenated line breaks are non-fatal.
 */
class AnchorResolver {

    /** Internal candidate occurrence of the anchor quote. */
    private data class Candidate(
        val startPage: Int,
        val spanPages: Int,
        val startOffset: Int,
        val endOffset: Int,
        val quads: List<PageGeometry>,
        val prefixMatch: Boolean,
        val suffixMatch: Boolean,
        val geometryOverlap: Boolean,
        val pageProximity: Double,
        val exactRange: Boolean,
        val exactOriginalText: Boolean,
    ) {
        fun score(): Double {
            var score = 0.0
            if (exactRange) score += 3.0
            if (prefixMatch) score += 3.0
            if (suffixMatch) score += 3.0
            if (geometryOverlap) score += 2.0
            if (exactOriginalText) score += 1.0
            score += pageProximity
            return score
        }

        fun signalsAgreed(): Int = listOf(
            exactRange, prefixMatch, suffixMatch, geometryOverlap, exactOriginalText,
        ).count { it } + if (pageProximity >= 1.0) 1 else 0
    }

    fun resolve(
        anchor: DocumentTextAnchor,
        pages: List<PageTextSnapshot>,
        fingerprint: DocumentFingerprint,
        previousStatuses: Map<String, AnchorStatus> = emptyMap(),
    ): AnchorResolution {
        val revisionMismatch = fingerprint.revision != anchor.documentRevision
        val pagesByIndex = pages.associateBy { it.pageIndex }
        // Segment count comes from the anchor's per-segment geometry, NOT from naive
        // "\n" splitting: a single-page quote may itself contain newlines (hyphenated
        // line breaks) and must stay one segment.
        val quoteSegments =
            if (anchor.pageGeometry.size > 1) anchor.selectedText.split("\n")
            else listOf(anchor.selectedText)

        val candidates = findCandidates(anchor, pages, pagesByIndex, quoteSegments)

        if (candidates.isEmpty()) {
            return geometryOnlyOrOrphaned(anchor, pagesByIndex, revisionMismatch)
        }

        val sorted = candidates.sortedByDescending { it.score() }
        val top = sorted.first()
        val tied = sorted.filter { it.score() == top.score() }

        if (tied.size > 1) {
            return AnchorResolution(
                anchorId = anchor.id,
                status = AnchorStatus.AMBIGUOUS,
                resolvedStartPageIndex = null,
                resolvedEndPageIndex = null,
                resolvedGeometry = null,
                confidence = 0.5f,
                evidenceNote = "quote occurs ${candidates.size}x, equally plausible",
            )
        }

        val status = when {
            top.exactRange || (top.exactOriginalText && candidates.size == 1) -> AnchorStatus.RESOLVED_EXACT
            else -> AnchorStatus.RESOLVED_CONTEXTUAL
        }
        val confidence = computeConfidence(top, revisionMismatch)
        return AnchorResolution(
            anchorId = anchor.id,
            status = status,
            resolvedStartPageIndex = top.startPage,
            resolvedEndPageIndex = top.startPage + top.spanPages - 1,
            resolvedGeometry = top.quads,
            confidence = confidence,
            evidenceNote = evidenceNoteFor(top, candidates.size, revisionMismatch),
        )
    }

    // ---- candidate discovery ---------------------------------------------------

    private fun findCandidates(
        anchor: DocumentTextAnchor,
        pages: List<PageTextSnapshot>,
        pagesByIndex: Map<Int, PageTextSnapshot>,
        quoteSegments: List<String>,
    ): List<Candidate> {
        val candidates = ArrayList<Candidate>()
        if (quoteSegments.size == 1) {
            val normQuote = TextNormalizer.normalizeForMatch(anchor.selectedText)
            if (normQuote.isEmpty()) return emptyList()
            for (page in pages) {
                val (normText, map) = TextNormalizer.normalizeWithMap(page.text)
                var index = normText.indexOf(normQuote)
                while (index >= 0) {
                    val startOrig = map[index]
                    val endOrig = map[index + normQuote.length - 1] + 1
                    candidates += buildCandidate(
                        anchor = anchor,
                        page = page,
                        pagesByIndex = pagesByIndex,
                        spanPages = 1,
                        startOrig = startOrig,
                        endOrig = endOrig,
                        exactRange = anchor.startPageIndex == page.pageIndex &&
                            anchor.startTextOffset == startOrig &&
                            anchor.endTextOffset == endOrig,
                    )
                    index = normText.indexOf(normQuote, index + 1)
                }
            }
        } else {
            // Multi-segment (cross-page) anchor: segment 0 matches anywhere on page p,
            // remaining segments must match at the start of consecutive pages p+i
            // (how continuous PDF text flows). All-or-nothing per candidate.
            val normSegments = quoteSegments.map { TextNormalizer.normalizeForMatch(it) }
            val firstPage = pages.minByOrNull { it.pageIndex }?.pageIndex ?: return emptyList()
            val lastPage = pages.maxByOrNull { it.pageIndex }?.pageIndex ?: return emptyList()
            for (pageIndex in firstPage..lastPage) {
                val seg0Page = pagesByIndex[pageIndex] ?: continue
                val (normText, map) = TextNormalizer.normalizeWithMap(seg0Page.text)
                var index = normText.indexOf(normSegments.first())
                while (index >= 0) {
                    val startOrig = map[index]
                    val endOrig = map[index + normSegments.first().length - 1] + 1
                    var spanOk = true
                    for (i in 1 until normSegments.size) {
                        val next = pagesByIndex[pageIndex + i]
                        if (next == null) { spanOk = false; break }
                        val (nextNorm, _) = TextNormalizer.normalizeWithMap(next.text)
                        val target = normSegments[i]
                        if (!nextNorm.startsWith(target) &&
                            !nextNorm.startsWith(" $target") // leading whitespace collapsed
                        ) {
                            spanOk = false
                            break
                        }
                    }
                    if (spanOk) {
                        candidates += buildCandidate(
                            anchor = anchor,
                            page = seg0Page,
                            pagesByIndex = pagesByIndex,
                            spanPages = normSegments.size,
                            startOrig = startOrig,
                            endOrig = endOrig,
                            // Cross-page matches never claim range verification from a
                            // single segment; they resolve as CONTEXTUAL at best.
                            exactRange = false,
                        )
                    }
                    index = normText.indexOf(normSegments.first(), index + 1)
                }
            }
        }
        return candidates
    }

    private fun buildCandidate(
        anchor: DocumentTextAnchor,
        page: PageTextSnapshot,
        pagesByIndex: Map<Int, PageTextSnapshot>,
        spanPages: Int,
        startOrig: Int,
        endOrig: Int,
        exactRange: Boolean,
    ): Candidate {
        val quads = ArrayList<PageGeometry>()
        quads += PageGeometry(
            page.pageIndex,
            quadsFor(page, startOrig, endOrig).ifEmpty {
                anchor.pageGeometry.firstOrNull { it.pageIndex == page.pageIndex }?.quads.orEmpty()
            },
        )
        for (i in 1 until spanPages) {
            pagesByIndex[page.pageIndex + i]?.let { next ->
                quads += PageGeometry(
                    next.pageIndex,
                    quadsFor(next, 0, next.text.length).ifEmpty {
                        anchor.pageGeometry.firstOrNull { it.pageIndex == next.pageIndex }?.quads.orEmpty()
                    },
                )
            }
        }

        val beforeNorm = TextNormalizer.normalizeForMatch(
            page.text.substring((startOrig - CONTEXT_WINDOW).coerceAtLeast(0), startOrig)
        )
        val afterNorm = TextNormalizer.normalizeForMatch(
            page.text.substring(endOrig, (endOrig + CONTEXT_WINDOW).coerceAtMost(page.text.length))
        )
        val prefixNorm = TextNormalizer.normalizeForMatch(anchor.prefixText)
        val suffixNorm = TextNormalizer.normalizeForMatch(anchor.suffixText)
        val prefixMatch = prefixNorm.isNotEmpty() && beforeNorm.endsWith(prefixNorm.takeLast(beforeNorm.length))
        val suffixMatch = suffixNorm.isNotEmpty() && afterNorm.startsWith(suffixNorm.take(afterNorm.length))

        val geometryOverlap = anchor.pageGeometry.any { stored ->
            stored.pageIndex == page.pageIndex && stored.quads.any { storedQuad ->
                quads.any { it.quads.any { current -> overlaps(storedQuad, current) } }
            }
        }
        val pageProximity = when {
            page.pageIndex == anchor.startPageIndex -> 1.0
            kotlin.math.abs(page.pageIndex - anchor.startPageIndex) <= 1 -> 0.5
            else -> 0.0
        }
        val exactOriginalText = spanPages == 1 &&
            page.text.substring(startOrig, endOrig) == anchor.selectedText

        return Candidate(
            startPage = page.pageIndex,
            spanPages = spanPages,
            startOffset = startOrig,
            endOffset = endOrig,
            quads = quads,
            prefixMatch = prefixMatch,
            suffixMatch = suffixMatch,
            geometryOverlap = geometryOverlap,
            pageProximity = pageProximity,
            exactRange = exactRange,
            exactOriginalText = exactOriginalText,
        )
    }

    // ---- geometry helpers -----------------------------------------------------

    /** Quads of the text items overlapping the original-text range [start, end). */
    private fun quadsFor(page: PageTextSnapshot, start: Int, end: Int): List<TextQuad> {
        if (page.items.isEmpty()) return emptyList()
        val byRange = page.items.filter { item ->
            item.charStart >= 0 && item.charEnd > item.charStart &&
                item.charStart < end && item.charEnd > start
        }
        if (byRange.isNotEmpty()) return byRange.flatMap { it.quads }
        // Items without character ranges: fall back to text containment of the slice.
        val slice = page.text.substring(start, end)
        val sliceNorm = TextNormalizer.normalizeForMatch(slice)
        return page.items
            .filter { item ->
                val itemNorm = TextNormalizer.normalizeForMatch(item.text)
                itemNorm.isNotEmpty() &&
                    (sliceNorm.contains(itemNorm) || itemNorm.contains(sliceNorm))
            }
            .flatMap { it.quads }
    }

    private fun overlaps(a: TextQuad, b: TextQuad): Boolean =
        a.left < b.right && a.right > b.left && a.top < b.bottom && a.bottom > b.top

    // ---- outcomes -------------------------------------------------------------

    private fun geometryOnlyOrOrphaned(
        anchor: DocumentTextAnchor,
        pagesByIndex: Map<Int, PageTextSnapshot>,
        revisionMismatch: Boolean,
    ): AnchorResolution {
        val geometryTouchesText = anchor.pageGeometry.any { stored ->
            val page = pagesByIndex[stored.pageIndex] ?: return@any false
            stored.quads.any { storedQuad ->
                page.items.flatMap { it.quads }.any { overlaps(storedQuad, it) }
            }
        }
        return if (geometryTouchesText) {
            AnchorResolution(
                anchorId = anchor.id,
                status = AnchorStatus.GEOMETRY_ONLY,
                resolvedStartPageIndex = anchor.startPageIndex,
                resolvedEndPageIndex = anchor.endPageIndex,
                resolvedGeometry = anchor.pageGeometry,
                confidence = if (revisionMismatch) 0.2f else 0.35f,
                evidenceNote = "text not found; stored geometry still overlaps page text",
            )
        } else {
            AnchorResolution(
                anchorId = anchor.id,
                status = AnchorStatus.ORPHANED,
                resolvedStartPageIndex = null,
                resolvedEndPageIndex = null,
                resolvedGeometry = null,
                confidence = 0f,
                evidenceNote = if (revisionMismatch) {
                    "quote not found (document revision changed)"
                } else {
                    "quote not found"
                },
            )
        }
    }

    private fun computeConfidence(candidate: Candidate, revisionMismatch: Boolean): Float {
        val base = candidate.signalsAgreed() / 6f
        return (if (revisionMismatch) base * 0.8f else base).coerceIn(0f, 1f)
    }

    private fun evidenceNoteFor(candidate: Candidate, occurrenceCount: Int, revisionMismatch: Boolean): String? {
        val parts = ArrayList<String>()
        if (candidate.exactRange) parts += "range verified"
        if (candidate.prefixMatch) parts += "prefix matched"
        if (candidate.suffixMatch) parts += "suffix matched"
        if (candidate.geometryOverlap) parts += "geometry matched"
        if (occurrenceCount > 1) parts += "quote occurs ${occurrenceCount}x"
        if (revisionMismatch) parts += "document revision changed"
        return parts.joinToString(", ").ifBlank { null }
    }

    companion object {
        /** Context radius consulted for prefix/suffix evidence. */
        const val CONTEXT_WINDOW = DocumentTextAnchor.CONTEXT_CHARS * 2
    }
}