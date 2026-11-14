package com.lexpira.feature.annotate.text

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.model.AnnotationPayload
import com.lexpira.core.annotation.model.AnnotationType
import com.lexpira.core.annotation.model.PageGeometry
import com.lexpira.core.annotation.model.TextQuad
import com.lexpira.core.pdf.PdfReaderView
import androidx.pdf.PdfPoint

/**
 * Render-layer separation for text annotations (see docs/architecture/annotation-system.md):
 *
 * - [HighlightCanvas]: the ONLY layer that paints text marks. It lives ABOVE the PDF
 *   bitmap layer and BELOW the ink layer, so the reading-appearance transform can
 *   never recolor highlights destructively and ink still draws over highlights.
 *   It is pointer-transparent (never consumes input).
 * - [CommentMarkerLayer]: interactive comment/note indicators drawn ABOVE ink and
 *   consuming input ONLY when a marker is actually hit — every other touch falls
 *   through untouched to the ink layer and the reader (S Pen drawing, scrolling,
 *   selection are unaffected).
 *
 * All geometry is converted from stored PDF page points through the engine's own
 * mapping at draw time, so highlights stay aligned at any zoom/scroll level.
 */

/** Per-quad PDF page point -> viewport pixel mapping via the engine's own mapping. */
class PagePointMapper(private val readerView: PdfReaderView) {
    fun toViewport(pageIndex: Int, x: Float, y: Float): Offset {
        val point = readerView.pdfToView(PdfPoint(pageIndex, x, y)) ?: return Offset.Unspecified
        return Offset(point.x, point.y)
    }

    /** Maps one PDF-space quad to a viewport rect (axis-aligned in view space). */
    fun rectOf(pageIndex: Int, quad: TextQuad): Pair<Offset, Size> {
        val a = toViewport(pageIndex, quad.left, quad.top)
        val b = toViewport(pageIndex, quad.right, quad.bottom)
        if (a == Offset.Unspecified || b == Offset.Unspecified) return Offset.Unspecified to Size.Zero
        val left = minOf(a.x, b.x)
        val top = minOf(a.y, b.y)
        return Offset(left, top) to Size(kotlin.math.abs(b.x - a.x), kotlin.math.abs(b.y - a.y))
    }
}

@Composable
fun rememberPagePointMapper(readerView: PdfReaderView?): PagePointMapper? {
    return remember(readerView) { readerView?.let { PagePointMapper(it) } }
}

/**
 * Paints text-aware highlights/underlines/strikethroughs from stored anchor
 * geometry. Multi-line selections keep their per-line quads (never one giant
 * rectangle). Effective paint opacity is capped so overlapping marks never bury the
 * text (documented precedence rule in HighlightRegionBuilder).
 */
@Composable
fun HighlightCanvas(
    marks: List<Annotation>,
    mapper: PagePointMapper?,
    darkMode: Boolean,
    modifier: Modifier = Modifier,
    viewportTick: Int = 0,
) {
    if (mapper == null || marks.isEmpty()) return
    Canvas(modifier = modifier.fillMaxSize()) {
        // Read viewportTick in DrawScope so pan/zoom recompositions invalidate the canvas.
        val tick = viewportTick
        marks.forEach { annotation ->
            val color = annotation.displayColor(darkMode)
            annotation.anchors.forEach { anchor ->
                anchor.pageGeometry.forEach { page ->
                    page.quads.forEach { quad ->
                        val (offset, size) = mapper.rectOf(page.pageIndex, quad)
                        if (offset == Offset.Unspecified || size == Size.Zero) return@forEach
                        drawMark(annotation.type, color, annotation.opacity, offset, size)
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawMark(
    type: AnnotationType,
    color: Color,
    opacity: Float,
    offset: Offset,
    size: Size,
) {
    // Combined-opacity cap: 0.75 for overlays over rendered text.
    val alpha = (opacity * 0.42f).coerceAtMost(0.75f)
    when (type) {
        AnnotationType.TEXT_HIGHLIGHT -> drawRect(
            color = color.copy(alpha = alpha),
            topLeft = offset,
            size = size,
        )
        AnnotationType.TEXT_UNDERLINE -> drawLine(
            color = color.copy(alpha = (opacity * 0.9f).coerceAtMost(1f)),
            start = Offset(offset.x, offset.y + size.height - 1.5f),
            end = Offset(offset.x + size.width, offset.y + size.height - 1.5f),
            strokeWidth = 2.5f,
        )
        AnnotationType.TEXT_STRIKETHROUGH -> drawLine(
            color = color.copy(alpha = (opacity * 0.9f).coerceAtMost(1f)),
            start = Offset(offset.x, offset.y + size.height / 2f),
            end = Offset(offset.x + size.width, offset.y + size.height / 2f),
            strokeWidth = 2.5f,
        )
        else -> drawRect(
            color = color.copy(alpha = alpha * 0.6f),
            topLeft = offset,
            size = size,
            style = Stroke(width = 2f),
        )
    }
}

/**
 * Interactive comment/note indicators. Tapping an indicator opens its comment
 * thread; every other touch is left unconsumed (verified fall-through to ink and
 * reader layers). Indicator positions come from the anchor's first quad on each page.
 */
@Composable
fun CommentMarkerLayer(
    annotations: List<Annotation>,
    mapper: PagePointMapper?,
    onIndicatorTap: (Annotation) -> Unit,
    modifier: Modifier = Modifier,
    viewportTick: Int = 0,
) {
    if (mapper == null || annotations.isEmpty()) return
    val visibleMarkers = annotations.mapNotNull { annotation ->
        markerCenterOf(annotation, mapper, viewportTick)?.let { center -> annotation to center }
    }
    if (visibleMarkers.isEmpty()) return

    val density = LocalDensity.current
    val badgeSizePx = with(density) { 24.dp.roundToPx() }.coerceAtLeast(1)
    val markerColor = MaterialTheme.colorScheme.primary

    // Layout has NO pointerInput modifier so Compose hit-testing passes straight
    // through to InkOverlayView and PdfReaderView everywhere except each 24.dp badge.
    androidx.compose.ui.layout.Layout(
        modifier = modifier.fillMaxSize(),
        content = {
            visibleMarkers.forEach { (annotation, _) ->
                androidx.compose.material3.Surface(
                    onClick = { onIndicatorTap(annotation) },
                    shape = androidx.compose.foundation.shape.CircleShape,
                    color = markerColor.copy(alpha = 0.9f),
                    shadowElevation = 2.dp,
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawCircle(color = Color.White, radius = size.minDimension * 0.23f)
                    }
                }
            }
        },
    ) { measurables, constraints ->
        val childConstraints = androidx.compose.ui.unit.Constraints.fixed(badgeSizePx, badgeSizePx)
        val placeables = measurables.map { it.measure(childConstraints) }
        layout(constraints.maxWidth, constraints.maxHeight) {
            placeables.forEachIndexed { index, placeable ->
                val center = visibleMarkers.getOrNull(index)?.second ?: return@forEachIndexed
                val x = kotlin.math.round(center.x - badgeSizePx / 2f).toInt()
                val y = kotlin.math.round(center.y - badgeSizePx / 2f).toInt()
                placeable.placeRelative(x, y)
            }
        }
    }
}

private fun markerCenterOf(
    annotation: Annotation,
    mapper: PagePointMapper,
    @Suppress("UNUSED_PARAMETER") viewportTick: Int,
): Offset? {
    val anchor = annotation.anchors.firstOrNull() ?: return null
    val page = anchor.pageGeometry.firstOrNull() ?: return null
    val quad = page.quads.firstOrNull() ?: return null
    val (offset, size) = mapper.rectOf(page.pageIndex, quad)
    if (offset == Offset.Unspecified) return null
    return Offset(offset.x + size.width + 12f, offset.y + size.height / 2f)
}

/** Stored semantic color, with a contrast-preserving lift on dark reading themes. */
internal fun Annotation.displayColor(darkMode: Boolean): Color {
    val payloadColor = (payload as? AnnotationPayload.TextMark)?.colorArgbOverride
    val base = payloadColor ?: colorArgb
    val color = Color((base and 0xFFFFFFFF).toInt())
    return if (darkMode) {
        // Contrast policy: brighten dark marks on dark pages; stored color untouched.
        val luminance = 0.299f * color.red + 0.587f * color.green + 0.114f * color.blue
        if (luminance < 0.35f) color.copy(red = color.red + 0.4f, green = color.green + 0.4f, blue = color.blue + 0.4f) else color
    } else {
        color
    }
}