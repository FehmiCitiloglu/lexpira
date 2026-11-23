package com.lexpira.feature.reader

import com.lexpira.core.document.PageRect
import com.lexpira.core.document.PageTextBlock

data class PageColumnAnalysis(
    val contentBounds: PageRect?,
    val leftColumnBounds: PageRect?,
    val rightColumnBounds: PageRect?,
) {
    val isTwoColumn: Boolean
        get() = leftColumnBounds != null && rightColumnBounds != null
}

enum class ColumnSnapMode {
    NONE,
    MARGIN_CROP,
    LEFT_COLUMN,
    RIGHT_COLUMN,
}

/**
 * Pure geometry analyzer over extracted PDF text blocks (`PageTextBlock`).
 *
 * Computes:
 * 1. Smart Margin Crop bounds (`contentBounds`) trimming empty PDF page margins with small breathing padding.
 * 2. Two-column academic layout detection (`leftColumnBounds`, `rightColumnBounds`) by finding a
 *    clean vertical gutter near the horizontal midpoint `[0.38..0.62] * pageWidth`.
 */
object PageLayoutAnalyzer {

    private const val MARGIN_PADDING_PT = 10f

    fun analyze(
        pageWidthPoints: Float,
        pageHeightPoints: Float,
        blocks: List<PageTextBlock>,
    ): PageColumnAnalysis {
        if (pageWidthPoints <= 1f || pageHeightPoints <= 1f) {
            return PageColumnAnalysis(null, null, null)
        }
        val rects = blocks.flatMap { it.bounds }
            .filter { it.width > 1f && it.height > 1f }
        if (rects.isEmpty()) {
            return PageColumnAnalysis(null, null, null)
        }

        val rawContent = unionRect(rects)
        val contentBounds = padAndClamp(rawContent, MARGIN_PADDING_PT, pageWidthPoints, pageHeightPoints)

        // Exclude narrow-height running headers/footers and full-width spanning titles/abstracts
        // when probing for a 2-column body gutter.
        val bodyTop = pageHeightPoints * 0.08f
        val bodyBottom = pageHeightPoints * 0.92f
        val columnCandidates = rects.filter { rect ->
            val centerY = (rect.top + rect.bottom) / 2f
            centerY in bodyTop..bodyBottom && rect.width <= pageWidthPoints * 0.54f
        }
        if (columnCandidates.size < 4) {
            return PageColumnAnalysis(contentBounds, null, null)
        }

        // Sweep candidate vertical split lines across the central band [38%..62%] of the page
        val minSplitX = pageWidthPoints * 0.38f
        val maxSplitX = pageWidthPoints * 0.62f
        val steps = 25
        var bestSplitX = -1f
        var bestGapWidth = -1f
        var bestBalance = Float.NEGATIVE_INFINITY

        for (i in 0..steps) {
            val splitX = minSplitX + (maxSplitX - minSplitX) * (i.toFloat() / steps)
            var crossing = 0
            var leftMaxRight = 0f
            var rightMinLeft = pageWidthPoints
            var leftCount = 0
            var rightCount = 0

            for (r in columnCandidates) {
                if (r.right <= splitX + 1f) {
                    leftCount++
                    if (r.right > leftMaxRight) leftMaxRight = r.right
                } else if (r.left >= splitX - 1f) {
                    rightCount++
                    if (r.left < rightMinLeft) rightMinLeft = r.left
                } else {
                    crossing++
                }
            }

            if (leftCount >= 2 && rightCount >= 2 && crossing <= maxOf(1, columnCandidates.size / 12)) {
                val gap = rightMinLeft - leftMaxRight
                val minSideRatio = minOf(leftCount, rightCount).toFloat() / maxOf(leftCount, rightCount).toFloat()
                if (gap >= 6f && minSideRatio >= 0.25f) {
                    val score = gap + minSideRatio * 20f - crossing * 15f
                    if (score > bestBalance) {
                        bestBalance = score
                        bestGapWidth = gap
                        bestSplitX = splitX
                    }
                }
            }
        }

        if (bestSplitX < 0f || bestGapWidth < 6f) {
            return PageColumnAnalysis(contentBounds, null, null)
        }

        val leftRects = columnCandidates.filter { it.right <= bestSplitX + 1f }
        val rightRects = columnCandidates.filter { it.left >= bestSplitX - 1f }
        if (leftRects.isEmpty() || rightRects.isEmpty()) {
            return PageColumnAnalysis(contentBounds, null, null)
        }

        val leftBounds = padAndClamp(unionRect(leftRects), MARGIN_PADDING_PT, bestSplitX, pageHeightPoints)
        val rightBounds = PageRect(
            left = (unionRect(rightRects).left - MARGIN_PADDING_PT).coerceAtLeast(bestSplitX),
            top = (unionRect(rightRects).top - MARGIN_PADDING_PT).coerceAtLeast(0f),
            right = (unionRect(rightRects).right + MARGIN_PADDING_PT).coerceAtMost(pageWidthPoints),
            bottom = (unionRect(rightRects).bottom + MARGIN_PADDING_PT).coerceAtMost(pageHeightPoints),
        )

        return PageColumnAnalysis(
            contentBounds = contentBounds,
            leftColumnBounds = leftBounds,
            rightColumnBounds = rightBounds,
        )
    }

    private fun unionRect(rects: List<PageRect>): PageRect = PageRect(
        left = rects.minOf { it.left },
        top = rects.minOf { it.top },
        right = rects.maxOf { it.right },
        bottom = rects.maxOf { it.bottom },
    )

    private fun padAndClamp(rect: PageRect, pad: Float, maxW: Float, maxH: Float): PageRect = PageRect(
        left = (rect.left - pad).coerceAtLeast(0f),
        top = (rect.top - pad).coerceAtLeast(0f),
        right = (rect.right + pad).coerceAtMost(maxW),
        bottom = (rect.bottom + pad).coerceAtMost(maxH),
    )
}
