package com.lexpira.feature.reader

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.pdf.PdfPoint
import com.lexpira.core.document.PageRect
import com.lexpira.core.document.SearchHit
import com.lexpira.core.pdf.PdfReaderView

/**
 * Draws in-document search match highlights over the PDF surface using [PdfReaderView.pdfToView].
 * The currently active match is painted in bright orange with a crisp border; all other matches
 * on visible pages are painted in translucent yellow. Pointer-transparent (never intercepts touch).
 */
@Composable
internal fun SearchMatchOverlay(
    hits: List<SearchHit>,
    activeHitIndex: Int,
    readerView: PdfReaderView?,
    viewportTick: Int,
    modifier: Modifier = Modifier,
) {
    if (hits.isEmpty() || readerView == null) return
    SearchMatchOverlayCanvas(
        hits = hits,
        activeHitIndex = activeHitIndex,
        isPageVisible = { page -> readerView.isPageVisible(page) },
        mapRect = { pageIndex, rect ->
            val topLeft = readerView.pdfToView(PdfPoint(pageIndex, rect.left, rect.top))
            val bottomRight = readerView.pdfToView(PdfPoint(pageIndex, rect.right, rect.bottom))
            if (topLeft == null || bottomRight == null) {
                null
            } else {
                val left = minOf(topLeft.x, bottomRight.x)
                val top = minOf(topLeft.y, bottomRight.y)
                Offset(left, top) to Size(
                    kotlin.math.abs(bottomRight.x - topLeft.x),
                    kotlin.math.abs(bottomRight.y - topLeft.y),
                )
            }
        },
        viewportTick = viewportTick,
        modifier = modifier,
    )
}

@Composable
internal fun SearchMatchOverlayCanvas(
    hits: List<SearchHit>,
    activeHitIndex: Int,
    isPageVisible: (Int) -> Boolean,
    mapRect: (Int, PageRect) -> Pair<Offset, Size>?,
    viewportTick: Int = 0,
    modifier: Modifier = Modifier,
) {
    if (hits.isEmpty()) return
    val passiveFill = Color(0x52FFEB3B)
    val activeFill = Color(0x73FF9800)
    val activeStroke = Color(0xFFE65100)

    Canvas(modifier = modifier.fillMaxSize()) {
        @Suppress("UNUSED_VARIABLE")
        val tick = viewportTick
        val cornerPx = 3.dp.toPx()
        val strokePx = 1.5.dp.toPx()

        hits.forEachIndexed { index, hit ->
            if (hit.bounds.isEmpty() || !isPageVisible(hit.pageIndex)) return@forEachIndexed
            val isActive = index == activeHitIndex
            val fillColor = if (isActive) activeFill else passiveFill
            hit.bounds.forEach { rect ->
                val mapped = mapRect(hit.pageIndex, rect) ?: return@forEach
                val (topLeft, size) = mapped
                if (size.width <= 0f || size.height <= 0f) return@forEach
                drawRoundRect(
                    color = fillColor,
                    topLeft = topLeft,
                    size = size,
                    cornerRadius = CornerRadius(cornerPx, cornerPx),
                )
                if (isActive) {
                    drawRoundRect(
                        color = activeStroke,
                        topLeft = topLeft,
                        size = size,
                        cornerRadius = CornerRadius(cornerPx, cornerPx),
                        style = Stroke(width = strokePx),
                    )
                }
            }
        }
    }
}
