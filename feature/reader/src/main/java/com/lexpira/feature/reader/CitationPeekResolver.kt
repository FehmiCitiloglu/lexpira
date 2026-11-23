package com.lexpira.feature.reader

import com.lexpira.core.document.GotoLink
import com.lexpira.core.document.PageRect
import com.lexpira.core.document.PageSize
import com.lexpira.core.document.PageTextBlock
import kotlin.math.abs

enum class PeekTargetKind {
    REFERENCE,
    FIGURE,
    TABLE,
    EQUATION,
}

sealed interface DetectedReference {
    val raw: String

    data class NumericCitation(
        override val raw: String,
        val numbers: List<Int>,
    ) : DetectedReference

    data class AuthorYearCitation(
        override val raw: String,
        val firstAuthorSurname: String,
        val year: Int,
    ) : DetectedReference

    data class VisualReference(
        override val raw: String,
        val kind: PeekTargetKind,
        val identifier: String,
    ) : DetectedReference
}

data class CitationPeekTarget(
    val kind: PeekTargetKind,
    val label: String,
    val targetPageIndex: Int,
    val targetYPoints: Float? = null,
    val excerptText: String,
    val cropRectPoints: PageRect? = null,
)

/**
 * Pure-Kotlin citation, figure, table, and equation peek resolver.
 *
 * Resolves:
 * - Numeric citations (`[14]`, `[3, 7]`, `[12-15]`) → matching bibliography entry on References pages
 * - Author-year citations (`(Vaswani et al., 2017)`, `(Smith & Jones, 2020)`) → matching bibliography entry
 * - Visual captions (`Fig. 3`, `Figure 3a`, `Table 2`, `Eq. (7)`, `Equation 7`) → target page caption + crop rect
 * - PDF internal `GoTo` links targeting references/figures/tables/equations
 */
object CitationPeekResolver {

    private val FIGURE_REGEX = Regex(
        """(?i)\b(?:Figs?\.?|Figures?)\s*(\d+[a-z]?)\b""",
    )
    private val TABLE_REGEX = Regex(
        """(?i)\b(?:Tbls?\.?|Tables?)\s*([IVXLC]+|\d+[a-z]?)\b""",
    )
    private val EQUATION_REGEX = Regex(
        """(?i)\b(?:Eqs?\.?|Equations?)\s*\(?(\d+(?:\.\d+)?[a-z]?)\)?""",
    )
    private val NUMERIC_BRACKET_REGEX = Regex(
        """\[(\d{1,3}(?:\s*[-–—,]\s*\d{1,3})*)]""",
    )
    private val AUTHOR_YEAR_PAREN_REGEX = Regex(
        """\(([A-Z\p{Lu}][A-Za-z\p{L}\-']{1,30})(?:\s+(?:et\s+al\.?|&|and)\s*[A-Za-z\p{L}\-'.]*)?,\s*((?:19|20)\d{2}[a-z]?)\)""",
    )
    private val AUTHOR_YEAR_NARRATIVE_REGEX = Regex(
        """\b([A-Z\p{Lu}][A-Za-z\p{L}\-']{1,30})(?:\s+et\s+al\.?|\s+(?:&|and)\s+[A-Z\p{Lu}][A-Za-z\p{L}\-']{1,30})?\s*\(((?:19|20)\d{2}[a-z]?)\)""",
    )
    private val REFERENCES_HEADING_REGEX = Regex(
        """(?im)^\s*(?:\d+\.?\s+)?(references|bibliography|works\s+cited|literature\s+cited|kaynak[cç]a)\s*$""",
    )

    fun detectPattern(text: String): DetectedReference? {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.length > 160) return null

        FIGURE_REGEX.find(trimmed)?.let { m ->
            return DetectedReference.VisualReference(
                raw = m.value,
                kind = PeekTargetKind.FIGURE,
                identifier = m.groupValues[1],
            )
        }
        TABLE_REGEX.find(trimmed)?.let { m ->
            return DetectedReference.VisualReference(
                raw = m.value,
                kind = PeekTargetKind.TABLE,
                identifier = m.groupValues[1],
            )
        }
        EQUATION_REGEX.find(trimmed)?.let { m ->
            return DetectedReference.VisualReference(
                raw = m.value,
                kind = PeekTargetKind.EQUATION,
                identifier = m.groupValues[1],
            )
        }
        NUMERIC_BRACKET_REGEX.find(trimmed)?.let { m ->
            val numbers = parseNumericList(m.groupValues[1])
            if (numbers.isNotEmpty()) {
                return DetectedReference.NumericCitation(raw = m.value, numbers = numbers)
            }
        }
        AUTHOR_YEAR_PAREN_REGEX.find(trimmed)?.let { m ->
            val surname = m.groupValues[1]
            val year = m.groupValues[2].take(4).toIntOrNull()
            if (year != null) {
                return DetectedReference.AuthorYearCitation(raw = m.value, firstAuthorSurname = surname, year = year)
            }
        }
        AUTHOR_YEAR_NARRATIVE_REGEX.find(trimmed)?.let { m ->
            val surname = m.groupValues[1]
            val year = m.groupValues[2].take(4).toIntOrNull()
            if (year != null && surname.lowercase() !in NON_AUTHOR_WORDS) {
                return DetectedReference.AuthorYearCitation(raw = m.value, firstAuthorSurname = surname, year = year)
            }
        }
        return null
    }

    /**
     * Resolves an inline reference string (selected text or tapped citation token) across the PDF.
     */
    suspend fun resolveFromText(
        referenceText: String,
        pageCount: Int,
        currentPageIndex: Int,
        pageTextProvider: suspend (Int) -> String?,
        pageBlocksProvider: suspend (Int) -> List<PageTextBlock> = { emptyList() },
        pageSizeProvider: suspend (Int) -> PageSize? = { null },
    ): CitationPeekTarget? {
        if (pageCount <= 0) return null
        val detected = detectPattern(referenceText) ?: return null
        return when (detected) {
            is DetectedReference.NumericCitation -> resolveNumericCitation(
                detected = detected,
                pageCount = pageCount,
                pageTextProvider = pageTextProvider,
            )
            is DetectedReference.AuthorYearCitation -> resolveAuthorYearCitation(
                detected = detected,
                pageCount = pageCount,
                pageTextProvider = pageTextProvider,
            )
            is DetectedReference.VisualReference -> resolveVisualReference(
                detected = detected,
                pageCount = pageCount,
                currentPageIndex = currentPageIndex,
                pageTextProvider = pageTextProvider,
                pageBlocksProvider = pageBlocksProvider,
                pageSizeProvider = pageSizeProvider,
            )
        }
    }

    /**
     * Evaluates an internal PDF `GoTo` link. Returns a [CitationPeekTarget] when the link
     * points to a bibliography reference, figure, table, or equation; returns `null` for
     * ordinary section/TOC links so normal GoTo navigation proceeds without interruption.
     */
    suspend fun resolveFromGotoLink(
        link: GotoLink,
        sourceContextText: String?,
        pageCount: Int,
        pageTextProvider: suspend (Int) -> String?,
        pageBlocksProvider: suspend (Int) -> List<PageTextBlock> = { emptyList() },
        pageSizeProvider: suspend (Int) -> PageSize? = { null },
    ): CitationPeekTarget? {
        val targetPage = link.destinationPage
        if (targetPage !in 0 until pageCount) return null
        val detected = sourceContextText?.let(::detectPattern)
        val destText = pageTextProvider(targetPage).orEmpty()
        val destBlocks = pageBlocksProvider(targetPage)
        val destSize = pageSizeProvider(targetPage)

        // 1. Explicit visual reference (Fig / Table / Eq)
        if (detected is DetectedReference.VisualReference) {
            val caption = findVisualCaptionOnPage(detected, targetPage, destText, destBlocks, destSize, link.destinationY)
            return caption ?: CitationPeekTarget(
                kind = detected.kind,
                label = detected.raw,
                targetPageIndex = targetPage,
                targetYPoints = link.destinationY.takeIf { it > 0f },
                excerptText = excerptNearY(destBlocks, link.destinationY, destText),
                cropRectPoints = computeFallbackCropAroundY(detected.kind, link.destinationY, destSize),
            )
        }

        // 2. Explicit numeric or author-year citation
        if (detected is DetectedReference.NumericCitation) {
            val entry = findNumericReferenceEntry(destText, detected.numbers.first())
                ?: excerptNearY(destBlocks, link.destinationY, destText)
            if (entry.isNotBlank()) {
                return CitationPeekTarget(
                    kind = PeekTargetKind.REFERENCE,
                    label = detected.raw,
                    targetPageIndex = targetPage,
                    targetYPoints = link.destinationY.takeIf { it > 0f },
                    excerptText = entry,
                )
            }
        }
        if (detected is DetectedReference.AuthorYearCitation) {
            val entry = findAuthorYearReferenceEntry(destText, detected.firstAuthorSurname, detected.year)
                ?: excerptNearY(destBlocks, link.destinationY, destText)
            if (entry.isNotBlank()) {
                return CitationPeekTarget(
                    kind = PeekTargetKind.REFERENCE,
                    label = detected.raw,
                    targetPageIndex = targetPage,
                    targetYPoints = link.destinationY.takeIf { it > 0f },
                    excerptText = entry,
                )
            }
        }

        // 3. Heuristic fallback when GoTo link points into a References page or a Figure/Table caption
        val nearText = excerptNearY(destBlocks, link.destinationY, destText)
        val visualNear = detectCaptionStart(nearText)
        if (visualNear != null) {
            return findVisualCaptionOnPage(visualNear, targetPage, destText, destBlocks, destSize, link.destinationY)
                ?: CitationPeekTarget(
                    kind = visualNear.kind,
                    label = visualNear.raw,
                    targetPageIndex = targetPage,
                    targetYPoints = link.destinationY.takeIf { it > 0f },
                    excerptText = nearText,
                    cropRectPoints = computeFallbackCropAroundY(visualNear.kind, link.destinationY, destSize),
                )
        }
        if (looksLikeReferencesPage(destText) && nearText.isNotBlank()) {
            return CitationPeekTarget(
                kind = PeekTargetKind.REFERENCE,
                label = sourceContextText?.trim()?.take(32)?.ifBlank { "Reference" } ?: "Reference",
                targetPageIndex = targetPage,
                targetYPoints = link.destinationY.takeIf { it > 0f },
                excerptText = nearText,
            )
        }

        // Normal section/chapter jump — let standard GoTo navigation handle it
        return null
    }

    // ---- Citation resolution ---------------------------------------------------

    private suspend fun resolveNumericCitation(
        detected: DetectedReference.NumericCitation,
        pageCount: Int,
        pageTextProvider: suspend (Int) -> String?,
    ): CitationPeekTarget? {
        val targetNum = detected.numbers.firstOrNull() ?: return null
        // Scan from the back of the paper first (where References almost always live)
        val refPages = findCandidateReferencePages(pageCount, pageTextProvider)
        for (page in refPages) {
            val text = pageTextProvider(page) ?: continue
            val entry = findNumericReferenceEntry(text, targetNum)
            if (entry != null) {
                return CitationPeekTarget(
                    kind = PeekTargetKind.REFERENCE,
                    label = "[$targetNum]",
                    targetPageIndex = page,
                    excerptText = entry,
                )
            }
        }
        return null
    }

    private suspend fun resolveAuthorYearCitation(
        detected: DetectedReference.AuthorYearCitation,
        pageCount: Int,
        pageTextProvider: suspend (Int) -> String?,
    ): CitationPeekTarget? {
        val refPages = findCandidateReferencePages(pageCount, pageTextProvider)
        for (page in refPages) {
            val text = pageTextProvider(page) ?: continue
            val entry = findAuthorYearReferenceEntry(text, detected.firstAuthorSurname, detected.year)
            if (entry != null) {
                return CitationPeekTarget(
                    kind = PeekTargetKind.REFERENCE,
                    label = detected.raw,
                    targetPageIndex = page,
                    excerptText = entry,
                )
            }
        }
        return null
    }

    private suspend fun findCandidateReferencePages(
        pageCount: Int,
        pageTextProvider: suspend (Int) -> String?,
    ): List<Int> {
        // Check last min(12, pageCount) pages in reverse to find the References section quickly
        val scanStart = (pageCount - 12).coerceAtLeast(0)
        var refHeadingPage: Int? = null
        for (p in (pageCount - 1) downTo scanStart) {
            val text = pageTextProvider(p).orEmpty()
            if (REFERENCES_HEADING_REGEX.containsMatchIn(text)) {
                refHeadingPage = p
                break
            }
        }
        return if (refHeadingPage != null) {
            (refHeadingPage until pageCount).toList()
        } else {
            ((pageCount - 1) downTo scanStart).toList()
        }
    }

    internal fun findNumericReferenceEntry(pageText: String, number: Int): String? {
        if (pageText.isBlank()) return null
        val patterns = listOf(
            Regex("""(?m)^\s*\[$number]\s+(.+?)(?=\n\s*\[\d{1,3}]\s+|\n\s*\n|\z)""", setOf(RegexOption.DOT_MATCHES_ALL)),
            Regex("""(?m)^\s*$number\.\s+([A-Z\p{Lu}].+?)(?=\n\s*\d{1,3}\.\s+|\n\s*\n|\z)""", setOf(RegexOption.DOT_MATCHES_ALL)),
        )
        for (regex in patterns) {
            regex.find(pageText)?.let { m ->
                val full = m.value.replace(Regex("""\s+"""), " ").trim()
                if (full.length >= 16) return full.take(700)
            }
        }
        return null
    }

    internal fun findAuthorYearReferenceEntry(
        pageText: String,
        surname: String,
        year: Int,
    ): String? {
        if (pageText.isBlank()) return null
        val paragraphs = pageText.split(Regex("""\n\s*\n"""))
            .map { it.replace(Regex("""\s+"""), " ").trim() }
            .filter { it.length >= 20 }
        val surnameRegex = Regex("""(?i)\b${Regex.escape(surname)}\b""")
        val yearRegex = Regex("""\b$year[a-z]?\b""")

        // Prefer paragraphs starting with the first author's surname
        paragraphs.firstOrNull { para ->
            para.startsWith(surname, ignoreCase = true) && yearRegex.containsMatchIn(para)
        }?.let { return it.take(700) }

        // Next check single-line separated bibliography entries
        val lines = pageText.lines()
        for (idx in lines.indices) {
            val line = lines[idx].trim()
            if (line.startsWith(surname, ignoreCase = true)) {
                val window = lines.subList(idx, minOf(lines.size, idx + 6))
                    .joinToString(" ") { it.trim() }
                    .replace(Regex("""\s+"""), " ")
                if (yearRegex.containsMatchIn(window)) return window.take(700)
            }
        }

        return paragraphs.firstOrNull { para ->
            surnameRegex.containsMatchIn(para) && yearRegex.containsMatchIn(para)
        }?.take(700)
    }

    // ---- Figure / Table / Equation resolution ---------------------------------

    private suspend fun resolveVisualReference(
        detected: DetectedReference.VisualReference,
        pageCount: Int,
        currentPageIndex: Int,
        pageTextProvider: suspend (Int) -> String?,
        pageBlocksProvider: suspend (Int) -> List<PageTextBlock>,
        pageSizeProvider: suspend (Int) -> PageSize?,
    ): CitationPeekTarget? {
        // Search outward from current page first (figures/tables/equations are often nearby)
        val searchOrder = buildSearchOrder(currentPageIndex, pageCount)
        for (page in searchOrder) {
            val text = pageTextProvider(page) ?: continue
            if (!quickContainsVisualCandidate(detected, text)) continue
            val blocks = pageBlocksProvider(page)
            val size = pageSizeProvider(page)
            findVisualCaptionOnPage(detected, page, text, blocks, size, hintY = null)?.let { return it }
        }
        return null
    }

    private fun quickContainsVisualCandidate(
        detected: DetectedReference.VisualReference,
        pageText: String,
    ): Boolean {
        val id = Regex.escape(detected.identifier)
        return when (detected.kind) {
            PeekTargetKind.FIGURE -> Regex("""(?i)(?:figure|fig\.?)\s*$id\b""").containsMatchIn(pageText)
            PeekTargetKind.TABLE -> Regex("""(?i)(?:table|tbl\.?)\s*$id\b""").containsMatchIn(pageText)
            PeekTargetKind.EQUATION -> Regex("""\($id\)""").containsMatchIn(pageText) ||
                Regex("""(?i)(?:eq\.?|equation)\s*\(?$id\)?""").containsMatchIn(pageText)
            PeekTargetKind.REFERENCE -> false
        }
    }

    private fun findVisualCaptionOnPage(
        detected: DetectedReference.VisualReference,
        pageIndex: Int,
        pageText: String,
        blocks: List<PageTextBlock>,
        pageSize: PageSize?,
        hintY: Float?,
    ): CitationPeekTarget? {
        val id = Regex.escape(detected.identifier)
        val captionRegex = when (detected.kind) {
            PeekTargetKind.FIGURE -> Regex("""(?im)(?:^|\n)\s*((?:Figure|Fig\.?)\s*$id\s*[:.—\-][^\n]*(?:\n[^\n]+){0,3})""")
            PeekTargetKind.TABLE -> Regex("""(?im)(?:^|\n)\s*((?:Table|Tbl\.?)\s*$id\s*[:.—\-][^\n]*(?:\n[^\n]+){0,3})""")
            PeekTargetKind.EQUATION -> Regex("""(?m)([^\n]{0,120}\($id\)\s*$)""")
            PeekTargetKind.REFERENCE -> return null
        }

        val blockMatch = blocks.firstOrNull { block ->
            val t = block.text.trim()
            when (detected.kind) {
                PeekTargetKind.FIGURE -> Regex("""(?i)^(?:Figure|Fig\.?)\s*$id\s*[:.—\-]""").containsMatchIn(t)
                PeekTargetKind.TABLE -> Regex("""(?i)^(?:Table|Tbl\.?)\s*$id\s*[:.—\-]""").containsMatchIn(t)
                PeekTargetKind.EQUATION -> Regex("""\($id\)\s*$""").containsMatchIn(t)
                PeekTargetKind.REFERENCE -> false
            }
        }

        val textMatch = captionRegex.find(pageText)?.groupValues?.get(1)
            ?.replace(Regex("""\s+"""), " ")
            ?.trim()
            ?.take(420)

        if (blockMatch == null && textMatch == null) return null

        val captionText = textMatch ?: blockMatch?.text?.replace(Regex("""\s+"""), " ")?.trim()?.take(420).orEmpty()
        val captionRect = blockMatch?.bounds?.takeIf { it.isNotEmpty() }?.let { rects ->
            PageRect(
                left = rects.minOf { it.left },
                top = rects.minOf { it.top },
                right = rects.maxOf { it.right },
                bottom = rects.maxOf { it.bottom },
            )
        }

        val cropRect = computeVisualCropRect(
            kind = detected.kind,
            captionRect = captionRect,
            hintY = hintY,
            pageSize = pageSize,
        )

        val labelPrefix = when (detected.kind) {
            PeekTargetKind.FIGURE -> "Figure ${detected.identifier}"
            PeekTargetKind.TABLE -> "Table ${detected.identifier}"
            PeekTargetKind.EQUATION -> "Eq. (${detected.identifier})"
            PeekTargetKind.REFERENCE -> detected.raw
        }

        return CitationPeekTarget(
            kind = detected.kind,
            label = labelPrefix,
            targetPageIndex = pageIndex,
            targetYPoints = captionRect?.top ?: hintY,
            excerptText = captionText,
            cropRectPoints = cropRect,
        )
    }

    internal fun computeVisualCropRect(
        kind: PeekTargetKind,
        captionRect: PageRect?,
        hintY: Float?,
        pageSize: PageSize?,
    ): PageRect? {
        val w = pageSize?.widthPoints?.takeIf { it > 20f } ?: return null
        val h = pageSize.heightPoints.takeIf { it > 20f } ?: return null
        val marginX = w * 0.05f

        val (left, right) = if (captionRect != null) {
            val isNarrowColumn = captionRect.width < w * 0.52f
            if (isNarrowColumn) {
                val inLeftHalf = (captionRect.left + captionRect.right) / 2f < w * 0.5f
                if (inLeftHalf) marginX to (w * 0.51f) else (w * 0.49f) to (w - marginX)
            } else {
                marginX to (w - marginX)
            }
        } else {
            marginX to (w - marginX)
        }

        return when (kind) {
            PeekTargetKind.FIGURE -> {
                val anchorBottom = captionRect?.bottom ?: hintY?.let { (it + h * 0.25f).coerceAtMost(h - 16f) } ?: (h * 0.55f)
                val anchorTop = captionRect?.top ?: (anchorBottom - h * 0.35f)
                PageRect(
                    left = left,
                    top = (anchorTop - h * 0.38f).coerceAtLeast(16f),
                    right = right,
                    bottom = (anchorBottom + 16f).coerceAtMost(h - 12f),
                )
            }
            PeekTargetKind.TABLE -> {
                val anchorTop = captionRect?.top ?: hintY?.coerceAtLeast(16f) ?: (h * 0.12f)
                val anchorBottom = captionRect?.bottom ?: (anchorTop + 28f)
                PageRect(
                    left = left,
                    top = (anchorTop - 14f).coerceAtLeast(12f),
                    right = right,
                    bottom = (anchorBottom + h * 0.36f).coerceAtMost(h - 16f),
                )
            }
            PeekTargetKind.EQUATION -> {
                val centerY = captionRect?.let { (it.top + it.bottom) / 2f } ?: hintY ?: (h * 0.5f)
                PageRect(
                    left = left,
                    top = (centerY - 64f).coerceAtLeast(12f),
                    right = right,
                    bottom = (centerY + 64f).coerceAtMost(h - 12f),
                )
            }
            PeekTargetKind.REFERENCE -> null
        }
    }

    private fun computeFallbackCropAroundY(
        kind: PeekTargetKind,
        destinationY: Float,
        pageSize: PageSize?,
    ): PageRect? = computeVisualCropRect(
        kind = kind,
        captionRect = null,
        hintY = destinationY.takeIf { it > 0f },
        pageSize = pageSize,
    )

    private fun excerptNearY(
        blocks: List<PageTextBlock>,
        destinationY: Float,
        fallbackPageText: String,
    ): String {
        if (blocks.isNotEmpty() && destinationY > 0f) {
            val ordered = blocks.mapNotNull { block ->
                val top = block.bounds.minOfOrNull { it.top } ?: return@mapNotNull null
                top to block.text
            }.sortedBy { abs(it.first - destinationY) }
            val nearest = ordered.take(3).joinToString(" ") { it.second }
                .replace(Regex("""\s+"""), " ")
                .trim()
            if (nearest.isNotBlank()) return nearest.take(500)
        }
        return fallbackPageText.replace(Regex("""\s+"""), " ").trim().take(420)
    }

    private fun detectCaptionStart(text: String): DetectedReference.VisualReference? {
        val trimmed = text.trim()
        FIGURE_REGEX.find(trimmed)?.takeIf { it.range.first <= 12 }?.let {
            return DetectedReference.VisualReference(it.value, PeekTargetKind.FIGURE, it.groupValues[1])
        }
        TABLE_REGEX.find(trimmed)?.takeIf { it.range.first <= 12 }?.let {
            return DetectedReference.VisualReference(it.value, PeekTargetKind.TABLE, it.groupValues[1])
        }
        return null
    }

    private fun looksLikeReferencesPage(pageText: String): Boolean {
        if (REFERENCES_HEADING_REGEX.containsMatchIn(pageText)) return true
        val bracketEntries = Regex("""(?m)^\s*\[\d{1,3}]\s+""").findAll(pageText).count()
        return bracketEntries >= 3
    }

    private fun buildSearchOrder(currentPageIndex: Int, pageCount: Int): List<Int> {
        val result = ArrayList<Int>(pageCount)
        val clamped = currentPageIndex.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
        result += clamped
        var offset = 1
        while (result.size < pageCount) {
            val forward = clamped + offset
            val backward = clamped - offset
            if (forward < pageCount) result += forward
            if (backward >= 0) result += backward
            offset++
        }
        return result
    }

    private fun parseNumericList(raw: String): List<Int> {
        val result = mutableListOf<Int>()
        for (part in raw.split(',')) {
            val cleaned = part.trim()
            val rangeParts = cleaned.split(Regex("""[-–—]"""))
            if (rangeParts.size == 2) {
                val a = rangeParts[0].trim().toIntOrNull()
                val b = rangeParts[1].trim().toIntOrNull()
                if (a != null && b != null && a in 1..999 && b >= a && (b - a) <= 20) {
                    for (n in a..b) result += n
                }
            } else {
                cleaned.toIntOrNull()?.takeIf { it in 1..999 }?.let { result += it }
            }
        }
        return result.distinct()
    }

    private val NON_AUTHOR_WORDS = setOf(
        "figure", "table", "section", "chapter", "equation", "theorem", "lemma", "appendix", "in", "see", "since", "after", "before",
    )
}
