package com.lexpira.core.pdf

import android.graphics.PointF
import android.graphics.RectF
import androidx.pdf.PdfDocument
import androidx.pdf.content.PageMatchBounds
import androidx.pdf.content.PageSelection
import androidx.pdf.content.PdfPageTextContent
import com.lexpira.core.common.text.PdfTextCleaner
import com.lexpira.core.document.PageRect
import kotlin.math.abs

/** Mode for expanding an active text selection programmatically. */
enum class SelectionExpandMode {
    NEXT_WORD,
    SENTENCE,
    PARAGRAPH,
}

/** One page segment produced by [SelectionRangeResolver]. */
data class ResolvedSelectionPage(
    val pageIndex: Int,
    val text: String,
    val quads: List<PageRect>,
)

/** Authoritative multi-page or expanded text selection result from [PdfDocument]. */
data class ResolvedSelectionResult(
    val text: String,
    val pages: List<ResolvedSelectionPage>,
)

/**
 * Resolves drag ranges (including backwards or multi-page drags) and word/sentence/paragraph
 * expansions directly against public [PdfDocument] selection/search APIs.
 */
object SelectionRangeResolver {

    suspend fun selectBetweenPoints(
        document: PdfDocument,
        anchorPage: Int,
        anchorPoint: PointF,
        focusPage: Int,
        focusPoint: PointF,
    ): ResolvedSelectionResult? {
        if (anchorPage < 0 || focusPage < 0 || anchorPage >= document.pageCount || focusPage >= document.pageCount) {
            return null
        }

        if (anchorPage == focusPage) {
            val pageSel = document.getSelectionBounds(anchorPage, anchorPoint, focusPoint) ?: return null
            val resolved = pageSel.toResolvedPage(anchorPage) ?: return null
            return ResolvedSelectionResult(text = resolved.text, pages = listOf(resolved))
        }

        val forward = anchorPage < focusPage
        val firstPage = if (forward) anchorPage else focusPage
        val firstPt = if (forward) anchorPoint else focusPoint
        val lastPage = if (forward) focusPage else anchorPage
        val lastPt = if (forward) focusPoint else anchorPoint

        val pages = ArrayList<ResolvedSelectionPage>((lastPage - firstPage + 1).coerceAtMost(8))
        for (page in firstPage..lastPage) {
            val info = runCatching { document.getPageInfo(page) }.getOrNull() ?: continue
            val w = info.width.toFloat().coerceAtLeast(1f)
            val h = info.height.toFloat().coerceAtLeast(1f)
            val startPt = if (page == firstPage) firstPt else PointF(0f, 0f)
            val endPt = if (page == lastPage) lastPt else PointF(w, h)
            val pageSel = document.getSelectionBounds(page, startPt, endPt)
            pageSel?.toResolvedPage(page)?.let { pages += it }
        }
        if (pages.isEmpty()) return null
        return ResolvedSelectionResult(
            text = pages.joinToString("\n\n") { it.text }.trim(),
            pages = pages,
        )
    }

    suspend fun expandSelection(
        document: PdfDocument,
        currentText: String,
        currentPageIndex: Int,
        currentQuads: List<PageRect>,
        mode: SelectionExpandMode,
    ): ResolvedSelectionResult? {
        if (currentPageIndex < 0 || currentPageIndex >= document.pageCount || currentQuads.isEmpty()) {
            return null
        }

        val content = document.getPageContent(currentPageIndex) ?: return null
        val pageText = content.textContents.joinToString("\n\n") { it.text }.trim()
        if (pageText.isEmpty()) return null

        val firstQuad = currentQuads.first()
        val lastQuad = currentQuads.last()

        // Find the authoritative selection endpoints / char index from the engine.
        val engineAnchorSel = document.getSelectionBounds(
            currentPageIndex,
            PointF(firstQuad.left + 1.5f, (firstQuad.top + firstQuad.bottom) / 2f),
            PointF(lastQuad.right - 1.5f, (lastQuad.top + lastQuad.bottom) / 2f),
        )
        val anchorCharIndex = engineAnchorSel?.start?.index?.takeIf { it >= 0 }

        // Determine geometric occurrence ordinal of the first word/token so duplicates match accurately.
        val firstToken = currentText.trim().split(Regex("\\s+")).firstOrNull { it.isNotBlank() }.orEmpty()
        val occurrenceOrdinal = if (firstToken.isNotEmpty()) {
            findGeometricMatchOrdinal(document, currentPageIndex, firstToken, firstQuad)
        } else {
            null
        }

        val currentRange = TextSelectionSpanFinder.locateOccurrence(
            pageText = pageText,
            query = currentText,
            targetOccurrence = occurrenceOrdinal,
            preferredCharIndex = anchorCharIndex,
        ) ?: return null

        val expandedRange = when (mode) {
            SelectionExpandMode.NEXT_WORD -> TextSelectionSpanFinder.expandNextWord(
                pageText, currentRange.start, currentRange.end,
            )
            SelectionExpandMode.SENTENCE -> TextSelectionSpanFinder.expandSentence(
                pageText, currentRange.start, currentRange.end,
            )
            SelectionExpandMode.PARAGRAPH -> TextSelectionSpanFinder.expandParagraph(
                pageText, currentRange.start, currentRange.end,
            )
        }
        if (expandedRange.isEmpty) return null

        val (startNeedle, endNeedle) = TextSelectionSpanFinder.extractSearchEdgeNeedles(pageText, expandedRange)
            ?: return null

        val startHit = findBestEdgeMatch(
            document = document,
            pageIndex = currentPageIndex,
            needle = startNeedle,
            targetCharIndex = expandedRange.start,
            fallbackRect = firstQuad,
        )
        val endHit = findBestEdgeMatch(
            document = document,
            pageIndex = currentPageIndex,
            needle = endNeedle,
            targetCharIndex = expandedRange.end,
            fallbackRect = lastQuad,
            minStartIndex = startHit?.textStartIndex,
            preferLastWordFallback = true,
        )

        val startPoint = startHit?.bounds?.firstOrNull()?.let { r ->
            PointF(r.left + 1.5f, (r.top + r.bottom) / 2f)
        } ?: PointF(firstQuad.left + 1.5f, (firstQuad.top + firstQuad.bottom) / 2f)

        val endPoint = endHit?.bounds?.lastOrNull()?.let { r ->
            // Add small right pad so trailing punctuation outside stripped needle stays captured.
            PointF(r.right + 4f, (r.top + r.bottom) / 2f)
        } ?: PointF(lastQuad.right - 1.5f, (lastQuad.top + lastQuad.bottom) / 2f)

        val expandedSel = document.getSelectionBounds(currentPageIndex, startPoint, endPoint)
        val resolvedPage = expandedSel?.toResolvedPage(currentPageIndex)
        if (resolvedPage != null && resolvedPage.text.isNotBlank()) {
            return ResolvedSelectionResult(text = resolvedPage.text, pages = listOf(resolvedPage))
        }
        return null
    }

    private suspend fun findGeometricMatchOrdinal(
        document: PdfDocument,
        pageIndex: Int,
        token: String,
        targetQuad: PageRect,
    ): Int? {
        val matches = runCatching {
            document.searchDocument(token, pageIndex..pageIndex).get(pageIndex)
        }.getOrNull().orEmpty()
        if (matches.size <= 1) return null

        val targetCy = (targetQuad.top + targetQuad.bottom) / 2f
        var bestIdx = -1
        var bestDist = Float.MAX_VALUE
        matches.forEachIndexed { idx, match ->
            for (rect in match.bounds) {
                val cy = (rect.top + rect.bottom) / 2f
                val dist = abs(rect.left - targetQuad.left) + abs(cy - targetCy) * 2f
                if (dist < bestDist) {
                    bestDist = dist
                    bestIdx = idx
                }
            }
        }
        return bestIdx.takeIf { it >= 0 }
    }

    private suspend fun findBestEdgeMatch(
        document: PdfDocument,
        pageIndex: Int,
        needle: String,
        targetCharIndex: Int,
        fallbackRect: PageRect,
        minStartIndex: Int? = null,
        preferLastWordFallback: Boolean = false,
    ): PageMatchBounds? {
        val fallbackWord = if (preferLastWordFallback) {
            needle.split(' ').lastOrNull()
        } else {
            needle.split(' ').firstOrNull()
        }
        val candidates = listOfNotNull(
            needle,
            fallbackWord?.takeIf { it.isNotBlank() && it != needle },
        )
        for (query in candidates) {
            val matches = runCatching {
                document.searchDocument(query, pageIndex..pageIndex).get(pageIndex)
            }.getOrNull().orEmpty()
            if (matches.isEmpty()) continue

            val filtered = if (minStartIndex != null) {
                matches.filter { it.textStartIndex >= minStartIndex }.ifEmpty { matches }
            } else {
                matches
            }
            return filtered.minByOrNull { match ->
                val indexDist = abs(match.textStartIndex - targetCharIndex)
                val firstRect: RectF? = match.bounds.firstOrNull()
                if (firstRect != null && abs(indexDist) > 10_000) {
                    abs(firstRect.top - fallbackRect.top).toInt()
                } else {
                    indexDist
                }
            }
        }
        return null
    }

    private fun PageSelection.toResolvedPage(pageIndex: Int): ResolvedSelectionPage? {
        val textParts = selectedContents.filterIsInstance<PdfPageTextContent>()
        if (textParts.isEmpty()) return null
        val text = PdfTextCleaner.joinSegments(
            segments = textParts.map { it.text },
            preserveParagraphBreaks = true,
        )
        val quads = textParts.flatMap { part ->
            part.bounds.map { r ->
                PageRect(left = r.left, top = r.top, right = r.right, bottom = r.bottom)
            }
        }
        if (text.isEmpty() || quads.isEmpty()) return null
        return ResolvedSelectionPage(pageIndex = pageIndex, text = text, quads = quads)
    }
}
