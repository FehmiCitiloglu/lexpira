package com.lexpira.core.pdfedit

import kotlin.math.abs

/**
 * Academic layout reading-order sorter for scanned OCR pages (Phase 7.6 / Master Prompt §22).
 *
 * Detects two-column academic articles by checking for a consistent central vertical gutter
 * separating left-column and right-column words while preserving full-width elements
 * (paper titles, banners, full-width tables/figures, headers, and footnotes) in top-to-bottom order.
 */
object AcademicOcrReadingOrder {

    data class OrderedOcrResult(
        val readingOrderMode: OcrReadingOrderMode,
        val orderedWords: List<OcrWordBox>,
        val reconstructedText: String,
    )

    fun sort(words: List<OcrWordBox>, pageWidthPoints: Float): OrderedOcrResult {
        if (words.isEmpty() || pageWidthPoints <= 1f) {
            return OrderedOcrResult(OcrReadingOrderMode.SINGLE_COLUMN, emptyList(), "")
        }

        val midX = pageWidthPoints * 0.5f
        val gutterHalfWidth = pageWidthPoints * 0.03f
        val leftBandMax = midX - gutterHalfWidth
        val rightBandMin = midX + gutterHalfWidth

        val leftWords = mutableListOf<OcrWordBox>()
        val rightWords = mutableListOf<OcrWordBox>()
        val spanningWords = mutableListOf<OcrWordBox>()

        for (w in words) {
            val r = w.rect
            when {
                r.right <= leftBandMax + pageWidthPoints * 0.04f && r.left < midX -> leftWords += w
                r.left >= rightBandMin - pageWidthPoints * 0.04f && r.right > midX -> rightWords += w
                else -> spanningWords += w
            }
        }

        // Heuristic: qualify as TWO_COLUMN when both sides carry meaningful distinct lines
        // and the vast majority of words do not cross the center gutter.
        val leftLines = groupIntoLines(leftWords)
        val rightLines = groupIntoLines(rightWords)
        val isTwoColumn = leftLines.size >= 3 &&
            rightLines.size >= 3 &&
            spanningWords.size < (words.size * 0.30f) &&
            hasVerticalOverlap(leftLines, rightLines)

        if (!isTwoColumn) {
            val lines = groupIntoLines(words)
            val ordered = lines.flatMap { it.words }
            val text = lines.joinToString("\n") { line -> line.words.joinToString(" ") { it.text } }
            return OrderedOcrResult(OcrReadingOrderMode.SINGLE_COLUMN, ordered, text)
        }

        // Split spanning lines into top banner (above columns), middle, and bottom footer (below columns).
        val columnTop = minOf(leftLines.first().top, rightLines.first().top)
        val columnBottom = maxOf(leftLines.last().bottom, rightLines.last().bottom)
        val spanningLines = groupIntoLines(spanningWords)
        val topSpanning = spanningLines.filter { it.bottom <= columnTop + 6f }
        val bottomSpanning = spanningLines.filter { it.top >= columnBottom - 6f }
        val midSpanning = spanningLines.filter { it !in topSpanning && it !in bottomSpanning }

        // Merge any mid-page spanning captions/tables into the column nearest their left edge.
        val allLines = ArrayList<TextLine>(topSpanning.size + leftLines.size + rightLines.size + bottomSpanning.size + midSpanning.size)
        allLines += topSpanning
        allLines += leftLines
        allLines += midSpanning
        allLines += rightLines
        allLines += bottomSpanning

        val orderedWords = allLines.flatMap { it.words }
        val text = allLines.joinToString("\n") { line -> line.words.joinToString(" ") { it.text } }
        return OrderedOcrResult(OcrReadingOrderMode.TWO_COLUMN, orderedWords, text)
    }

    private data class TextLine(
        val top: Float,
        val bottom: Float,
        val words: List<OcrWordBox>,
    ) {
        val centerY: Float get() = (top + bottom) * 0.5f
        val height: Float get() = (bottom - top).coerceAtLeast(1f)
    }

    private fun groupIntoLines(words: List<OcrWordBox>): List<TextLine> {
        if (words.isEmpty()) return emptyList()
        val sortedByY = words.sortedWith(compareBy<OcrWordBox> { it.rect.top }.thenBy { it.rect.left })
        val groups = mutableListOf<MutableList<OcrWordBox>>()

        for (w in sortedByY) {
            val wCenter = (w.rect.top + w.rect.bottom) * 0.5f
            val wHeight = (w.rect.bottom - w.rect.top).coerceAtLeast(4f)
            val target = groups.lastOrNull { group ->
                val refTop = group.minOf { it.rect.top }
                val refBottom = group.maxOf { it.rect.bottom }
                val refCenter = (refTop + refBottom) * 0.5f
                val refHeight = (refBottom - refTop).coerceAtLeast(4f)
                abs(wCenter - refCenter) <= maxOf(wHeight, refHeight) * 0.55f
            }
            if (target != null) {
                target += w
            } else {
                groups += mutableListOf(w)
            }
        }

        return groups.map { grp ->
            val sortedX = grp.sortedBy { it.rect.left }
            TextLine(
                top = sortedX.minOf { it.rect.top },
                bottom = sortedX.maxOf { it.rect.bottom },
                words = sortedX,
            )
        }.sortedBy { it.centerY }
    }

    private fun hasVerticalOverlap(left: List<TextLine>, right: List<TextLine>): Boolean {
        val leftMin = left.minOf { it.top }
        val leftMax = left.maxOf { it.bottom }
        val rightMin = right.minOf { it.top }
        val rightMax = right.maxOf { it.bottom }
        val overlap = minOf(leftMax, rightMax) - maxOf(leftMin, rightMin)
        val minSpan = minOf(leftMax - leftMin, rightMax - rightMin).coerceAtLeast(1f)
        return overlap / minSpan >= 0.35f
    }
}
