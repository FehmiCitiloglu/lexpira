package com.lexpira.feature.annotate.text

import android.graphics.PointF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.lexpira.core.annotation.geometry.HighlightRegionBuilder
import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.model.AnnotationPayload
import com.lexpira.core.annotation.model.AnnotationType
import com.lexpira.core.annotation.model.HighlightSemantic
import com.lexpira.core.annotation.model.TextQuad
import com.lexpira.core.designsystem.LocalAppStrings
import com.lexpira.core.pdf.PdfReaderView
import androidx.pdf.PdfPoint
import kotlin.math.roundToInt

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
        if (!readerView.isPageVisible(pageIndex)) return Offset.Unspecified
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
    val byId = remember(marks) { marks.associateBy { it.id.value } }
    val resolvedBands = remember(marks) {
        val rawBands = marks.flatMap { annotation ->
            val semantic = (annotation.payload as? AnnotationPayload.TextMark)?.semantic
                ?: HighlightSemantic.CUSTOM
            val pageGeoms = annotation.anchors.flatMap { it.pageGeometry }
            if (pageGeoms.isEmpty()) {
                emptyList()
            } else {
                HighlightRegionBuilder.bandsFor(
                    annotationId = annotation.id.value,
                    geometry = pageGeoms,
                    colorArgb = annotation.colorArgb,
                    opacity = annotation.opacity,
                    semantic = semantic,
                    createdAt = annotation.createdAt,
                )
            }
        }
        HighlightRegionBuilder.resolveOverlaps(rawBands)
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        // Read viewportTick in DrawScope so pan/zoom recompositions invalidate the canvas.
        val tick = viewportTick
        resolvedBands.forEach { band ->
            val annotation = byId[band.annotationId] ?: return@forEach
            val color = annotation.displayColor(darkMode)
            val paintOpacity = band.effectiveOpacity
            band.rects.forEach { quad ->
                val (offset, size) = mapper.rectOf(band.pageIndex, quad)
                if (offset == Offset.Unspecified || size == Size.Zero) return@forEach
                drawMark(annotation.type, color, paintOpacity, offset, size)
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
        AnnotationType.RESEARCH_REFERENCE -> {
            // Soft highlight wash plus a subtle underline accent so Research Notes
            // remain distinct even when layered with standard semantic highlights.
            drawRect(
                color = color.copy(alpha = (opacity * 0.34f).coerceAtMost(0.65f)),
                topLeft = offset,
                size = size,
            )
            drawLine(
                color = color.copy(alpha = (opacity * 0.85f).coerceAtMost(1f)),
                start = Offset(offset.x, offset.y + size.height - 1.5f),
                end = Offset(offset.x + size.width, offset.y + size.height - 1.5f),
                strokeWidth = 2f,
            )
        }
        else -> drawRect(
            color = color.copy(alpha = alpha * 0.6f),
            topLeft = offset,
            size = size,
            style = Stroke(width = 2f),
        )
    }
}

/**
 * True when an annotation renders a highlight/underline/strikethrough overlay on the page:
 * standard text marks plus Research Notes that still carry a visible highlight color.
 */
fun Annotation.hasVisibleTextMark(): Boolean = when {
    type.isTextMark -> colorArgb != 0L && opacity > 0f
    type == AnnotationType.RESEARCH_REFERENCE ->
        payload is AnnotationPayload.ResearchNote && colorArgb != 0L && opacity > 0f
    else -> false
}

/**
 * Returns visible marks at PDF point ([pageIndex], [pdfX], [pdfY]), newest-first.
 * [hitSlopPt] expands thin quads (e.g. underlines or single words) for finger tapping.
 */
fun findMarksAtPoint(
    annotations: List<Annotation>,
    pageIndex: Int,
    pdfX: Float,
    pdfY: Float,
    hitSlopPt: Float = 6f,
): List<Annotation> = annotations
    .asSequence()
    .filter { it.hasVisibleTextMark() }
    .filter { annotation ->
        annotation.anchors.any { anchor ->
            anchor.pageGeometry.any { geom ->
                geom.pageIndex == pageIndex && geom.quads.any { quad ->
                    quadContains(quad, pdfX, pdfY, hitSlopPt)
                }
            }
        }
    }
    .sortedByDescending { it.createdAt }
    .toList()

/**
 * Returns visible marks intersecting an active text [selection], newest-first.
 * Prefers positive-area quad intersection per page, falling back to anchor offset/text
 * overlap when geometry is absent.
 */
fun findMarksOverlappingSelection(
    annotations: List<Annotation>,
    selection: TextAnnotationViewModel.SelectionSnapshot,
): List<Annotation> {
    val selText = selection.text.trim()
    val selAnchor = selection.anchor
    return annotations
        .asSequence()
        .filter { it.hasVisibleTextMark() }
        .filter { annotation ->
            val geometryHit = selection.regions.any { region ->
                region.quads.isNotEmpty() && annotation.anchors.any { anchor ->
                    anchor.pageGeometry.any { geom ->
                        geom.pageIndex == region.pageIndex && geom.quads.any { aQuad ->
                            region.quads.any { sQuad -> quadsOverlap(aQuad, sQuad) }
                        }
                    }
                }
            }
            if (geometryHit) return@filter true

            val selectionHasQuads = selection.regions.any { it.quads.isNotEmpty() }
            val anchorHasQuads = annotation.anchors.any { a -> a.pageGeometry.any { it.quads.isNotEmpty() } }
            if (selectionHasQuads && anchorHasQuads) return@filter false

            val selPages = selection.regions.map { it.pageIndex }.toSet()
            annotation.anchors.any { anchor ->
                val pageOverlap = selPages.isEmpty() ||
                    selPages.any { it in anchor.startPageIndex..anchor.endPageIndex }
                if (!pageOverlap) return@any false
                if (selAnchor != null &&
                    selAnchor.startPageIndex == anchor.startPageIndex &&
                    selAnchor.endPageIndex == anchor.endPageIndex &&
                    anchor.endTextOffset > anchor.startTextOffset &&
                    selAnchor.endTextOffset > selAnchor.startTextOffset
                ) {
                    val offsetsOverlap =
                        selAnchor.startTextOffset < anchor.endTextOffset &&
                            anchor.startTextOffset < selAnchor.endTextOffset
                    if (offsetsOverlap) return@any true
                }
                val anchorText = anchor.selectedText.trim()
                selText.length >= 3 && anchorText.length >= 3 &&
                    (anchorText.contains(selText, ignoreCase = true) ||
                        selText.contains(anchorText, ignoreCase = true))
            }
        }
        .sortedByDescending { it.createdAt }
        .toList()
}

private fun quadContains(quad: TextQuad, x: Float, y: Float, slop: Float): Boolean {
    val left = minOf(quad.left, quad.right) - slop
    val right = maxOf(quad.left, quad.right) + slop
    val top = minOf(quad.top, quad.bottom) - slop
    val bottom = maxOf(quad.top, quad.bottom) + slop
    return x in left..right && y in top..bottom
}

private fun quadsOverlap(a: TextQuad, b: TextQuad): Boolean {
    val left = maxOf(minOf(a.left, a.right), minOf(b.left, b.right))
    val right = minOf(maxOf(a.left, a.right), maxOf(b.left, b.right))
    val top = maxOf(minOf(a.top, a.bottom), minOf(b.top, b.bottom))
    val bottom = minOf(maxOf(a.top, a.bottom), maxOf(b.top, b.bottom))
    return right > left && bottom > top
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

/**
 * Renders the active selection quads and high-contrast, non-inverted teardrop handles above
 * [HighlightCanvas] and below [InkOverlayView]. Only the two 48dp handle boxes accept pointer
 * input; every other touch falls cleanly through to ink/scrolling/long-press gestures.
 */
@Composable
fun ActiveSelectionOverlay(
    selection: TextAnnotationViewModel.SelectionSnapshot?,
    mapper: PagePointMapper?,
    readerView: PdfReaderView?,
    darkMode: Boolean,
    viewportTick: Int = 0,
    onDragStateChanged: (Boolean) -> Unit,
    onHandleDrag: (anchorPage: Int, anchorPoint: PointF, focusPage: Int, focusPoint: PointF) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (selection == null || mapper == null) return
    val firstRegion = selection.regions.firstOrNull { it.quads.isNotEmpty() } ?: return
    val lastRegion = selection.regions.lastOrNull { it.quads.isNotEmpty() } ?: return
    val firstQuad = firstRegion.quads.first()
    val lastQuad = lastRegion.quads.last()

    @Suppress("UNUSED_VARIABLE")
    val tick = viewportTick
    val startTop = mapper.toViewport(firstRegion.pageIndex, firstQuad.left, firstQuad.top)
    val startBottom = mapper.toViewport(firstRegion.pageIndex, firstQuad.left, firstQuad.bottom)
    val endTop = mapper.toViewport(lastRegion.pageIndex, lastQuad.right, lastQuad.top)
    val endBottom = mapper.toViewport(lastRegion.pageIndex, lastQuad.right, lastQuad.bottom)

    val density = LocalDensity.current
    val handleBoxPx = with(density) { 48.dp.roundToPx() }.coerceAtLeast(1)
    val startEdgeOffsetX = with(density) { 30.dp.roundToPx() }
    val endEdgeOffsetX = with(density) { 18.dp.roundToPx() }
    val topEdgeOffsetY = with(density) { 6.dp.roundToPx() }

    val highlightColor = if (darkMode) Color(0x6664B5F6) else Color(0x4D2F7AF8)
    val handleFill = if (darkMode) Color(0xFF63A8FF) else Color(0xFF2962FF)
    val handleStroke = Color.White

    var overlayCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { overlayCoords = it },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            @Suppress("UNUSED_VARIABLE")
            val canvasTick = viewportTick
            selection.regions.forEach { region ->
                region.quads.forEach { quad ->
                    val (offset, size) = mapper.rectOf(region.pageIndex, quad)
                    if (offset != Offset.Unspecified && size != Size.Zero) {
                        drawRect(color = highlightColor, topLeft = offset, size = size)
                    }
                }
            }
            if (startTop != Offset.Unspecified && startBottom != Offset.Unspecified) {
                drawLine(
                    color = handleFill,
                    start = startTop,
                    end = startBottom,
                    strokeWidth = 2.5.dp.toPx(),
                )
                drawTeardropHandle(
                    tip = startBottom,
                    isStart = true,
                    fillColor = handleFill,
                    strokeColor = handleStroke,
                )
            }
            if (endTop != Offset.Unspecified && endBottom != Offset.Unspecified) {
                drawLine(
                    color = handleFill,
                    start = endTop,
                    end = endBottom,
                    strokeWidth = 2.5.dp.toPx(),
                )
                drawTeardropHandle(
                    tip = endBottom,
                    isStart = false,
                    fillColor = handleFill,
                    strokeColor = handleStroke,
                )
            }
        }

        // Interactive 48dp handle drag boxes without any parent pointerInput so non-handle touches pass through.
        Layout(
            modifier = Modifier.fillMaxSize(),
            content = {
                if (startBottom != Offset.Unspecified) {
                    key("start-handle") {
                        SelectionDragHandleBox(
                            isStart = true,
                            tipScreen = startBottom,
                            lineHeightPx = ((startBottom.y - startTop.y).takeIf { it > 4f } ?: with(density) { 18.dp.toPx() }),
                            selection = selection,
                            readerView = readerView,
                            overlayCoordsProvider = { overlayCoords },
                            onDragStateChanged = onDragStateChanged,
                            onHandleDrag = onHandleDrag,
                        )
                    }
                }
                if (endBottom != Offset.Unspecified) {
                    key("end-handle") {
                        SelectionDragHandleBox(
                            isStart = false,
                            tipScreen = endBottom,
                            lineHeightPx = ((endBottom.y - endTop.y).takeIf { it > 4f } ?: with(density) { 18.dp.toPx() }),
                            selection = selection,
                            readerView = readerView,
                            overlayCoordsProvider = { overlayCoords },
                            onDragStateChanged = onDragStateChanged,
                            onHandleDrag = onHandleDrag,
                        )
                    }
                }
            },
        ) { measurables, constraints ->
            val fixed = Constraints.fixed(handleBoxPx, handleBoxPx)
            val placeables = measurables.map { it.measure(fixed) }
            layout(constraints.maxWidth, constraints.maxHeight) {
                var idx = 0
                if (startBottom != Offset.Unspecified && idx < placeables.size) {
                    val x = (startBottom.x.roundToInt() - startEdgeOffsetX).coerceIn(0, (constraints.maxWidth - handleBoxPx).coerceAtLeast(0))
                    val y = (startBottom.y.roundToInt() - topEdgeOffsetY).coerceIn(0, (constraints.maxHeight - handleBoxPx).coerceAtLeast(0))
                    placeables[idx++].placeRelative(x, y)
                }
                if (endBottom != Offset.Unspecified && idx < placeables.size) {
                    val x = (endBottom.x.roundToInt() - endEdgeOffsetX).coerceIn(0, (constraints.maxWidth - handleBoxPx).coerceAtLeast(0))
                    val y = (endBottom.y.roundToInt() - topEdgeOffsetY).coerceIn(0, (constraints.maxHeight - handleBoxPx).coerceAtLeast(0))
                    placeables[idx].placeRelative(x, y)
                }
            }
        }
    }
}

@Composable
private fun SelectionDragHandleBox(
    isStart: Boolean,
    tipScreen: Offset,
    lineHeightPx: Float,
    selection: TextAnnotationViewModel.SelectionSnapshot,
    readerView: PdfReaderView?,
    overlayCoordsProvider: () -> LayoutCoordinates?,
    onDragStateChanged: (Boolean) -> Unit,
    onHandleDrag: (anchorPage: Int, anchorPoint: PointF, focusPage: Int, focusPoint: PointF) -> Unit,
) {
    val latestSelection by rememberUpdatedState(selection)
    val latestTipScreen by rememberUpdatedState(tipScreen)
    val latestLineHeight by rememberUpdatedState(lineHeightPx)
    val latestOnDragStateChanged by rememberUpdatedState(onDragStateChanged)
    val latestOnHandleDrag by rememberUpdatedState(onHandleDrag)

    var handleCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val strings = LocalAppStrings.current

    Box(
        modifier = Modifier
            .size(48.dp)
            .semantics {
                contentDescription = if (isStart) strings.annotate.selectionStartDesc else strings.annotate.selectionEndDesc
            }
            .onGloballyPositioned { handleCoords = it }
            .pointerInput(readerView, isStart) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val view = readerView ?: return@awaitEachGesture
                    val overlay = overlayCoordsProvider() ?: return@awaitEachGesture
                    val box = handleCoords ?: return@awaitEachGesture

                    val sel = latestSelection
                    val firstRegion = sel.regions.firstOrNull { it.quads.isNotEmpty() } ?: return@awaitEachGesture
                    val lastRegion = sel.regions.lastOrNull { it.quads.isNotEmpty() } ?: return@awaitEachGesture
                    val fixedPage: Int
                    val fixedPoint: PointF
                    if (isStart) {
                        val q = lastRegion.quads.last()
                        fixedPage = lastRegion.pageIndex
                        fixedPoint = PointF((q.right - 2f).coerceAtLeast(q.left), (q.top + q.bottom) / 2f)
                    } else {
                        val q = firstRegion.quads.first()
                        fixedPage = firstRegion.pageIndex
                        fixedPoint = PointF((q.left + 2f).coerceAtMost(q.right), (q.top + q.bottom) / 2f)
                    }

                    val initialPointerOverlay = overlay.localPositionOf(box, down.position)
                    val touchToTipDelta = latestTipScreen - initialPointerOverlay
                    val lineCenterLift = (latestLineHeight * 0.48f).coerceIn(6f, 36f)
                    down.consume()
                    latestOnDragStateChanged(true)
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull() ?: break
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                            change.consume()
                            val curOverlay = overlayCoordsProvider() ?: overlay
                            val curBox = handleCoords ?: box
                            val pointerOverlay = curOverlay.localPositionOf(curBox, change.position)
                            val sampleScreen = pointerOverlay + touchToTipDelta - Offset(0f, lineCenterLift)
                            val pdfPt = view.viewToPdf(sampleScreen.x, sampleScreen.y)
                            if (pdfPt != null) {
                                latestOnHandleDrag(fixedPage, fixedPoint, pdfPt.pageNum, PointF(pdfPt.x, pdfPt.y))
                            }
                        }
                    } finally {
                        latestOnDragStateChanged(false)
                    }
                }
            },
    )
}

private fun DrawScope.drawTeardropHandle(
    tip: Offset,
    isStart: Boolean,
    fillColor: Color,
    strokeColor: Color,
) {
    val sizePx = 22.dp.toPx()
    val r = sizePx * 0.44f
    val path = Path().apply {
        if (isStart) {
            // Sharp corner at top-right (tip), round drop swinging left & down.
            moveTo(tip.x, tip.y)
            lineTo(tip.x, tip.y + r * 1.15f)
            cubicTo(
                tip.x, tip.y + sizePx,
                tip.x - sizePx, tip.y + sizePx,
                tip.x - sizePx, tip.y + r * 1.05f,
            )
            cubicTo(
                tip.x - sizePx, tip.y + r * 0.1f,
                tip.x - r * 0.9f, tip.y,
                tip.x, tip.y,
            )
            close()
        } else {
            // Sharp corner at top-left (tip), round drop swinging right & down.
            moveTo(tip.x, tip.y)
            lineTo(tip.x + r * 0.9f, tip.y)
            cubicTo(
                tip.x + sizePx, tip.y + r * 0.1f,
                tip.x + sizePx, tip.y + r * 1.05f,
                tip.x + sizePx, tip.y + r * 1.05f,
            )
            cubicTo(
                tip.x + sizePx, tip.y + sizePx,
                tip.x, tip.y + sizePx,
                tip.x, tip.y + r * 1.15f,
            )
            close()
        }
    }
    drawPath(path = path, color = fillColor)
    drawPath(path = path, color = strokeColor, style = Stroke(width = 1.6.dp.toPx()))
}