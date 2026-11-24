package com.lexpira.feature.reader

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.RotateLeft
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import com.lexpira.core.input.ReadingRulerEdgeScrollController
import kotlinx.coroutines.delay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lexpira.core.designsystem.LocalAppStrings
import com.lexpira.core.document.TocEntry
import kotlin.math.roundToInt

/**
 * Go-to-Page dialog triggered by tapping the `Page X / Y` pill or pressing `Ctrl+G`.
 */
@Composable
fun GoToPageDialog(
    currentPageNumber: Int,
    pageCount: Int,
    onJumpToPageIndex: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    var input by remember(currentPageNumber) { mutableStateOf(currentPageNumber.coerceIn(1, pageCount.coerceAtLeast(1)).toString()) }
    var invalid by remember { mutableStateOf(false) }

    fun submit() {
        val parsed = input.trim().toIntOrNull()
        if (parsed == null || parsed !in 1..pageCount) {
            invalid = true
        } else {
            onJumpToPageIndex(parsed - 1)
            onDismiss()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.reader.nav.goToPageTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { next ->
                        input = next.filter { it.isDigit() }
                        invalid = false
                    },
                    label = { Text(strings.reader.nav.goToPageLabel(pageCount)) },
                    isError = invalid,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Go,
                    ),
                    keyboardActions = KeyboardActions(onGo = { submit() }),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (invalid) {
                    Text(
                        text = strings.reader.nav.goToPageInvalid(pageCount),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = ::submit) { Text(strings.reader.nav.goToPageAction) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.common.cancel) }
        },
    )
}

/**
 * Floating `"← Return to page X"` pill displayed after TOC, search, or internal GoTo link jumps.
 */
@Composable
fun ReturnNavigationPill(
    returnToPageIndex: Int,
    onReturn: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalAppStrings.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shadowElevation = 6.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(onClick = onReturn)
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = strings.reader.nav.returnToPagePill(returnToPageIndex + 1),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                )
            }
            IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = strings.common.close,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
    }
}

/**
 * Confirmation dialog before launching an external browser URI embedded inside a PDF.
 */
@Composable
fun ExternalLinkConfirmDialog(
    url: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.reader.nav.externalLinkTitle) },
        text = { Text(strings.reader.nav.externalLinkBody(url), style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            Button(onClick = onConfirm) { Text(strings.reader.nav.externalLinkOpenBtn) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.common.cancel) }
        },
    )
}

/**
 * Interactive bottom filmstrip page scrubber with live floating thumbnail preview and
 * return-to-previous-position quick marker.
 */
@Composable
fun FilmstripScrubber(
    currentPageIndex: Int,
    pageCount: Int,
    tocEntries: List<TocEntry>,
    returnTargetPageIndex: Int?,
    thumbnailLoader: suspend (Int) -> Bitmap?,
    onScrubCommit: (Int) -> Unit,
    onReturnToPrevious: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (pageCount <= 1) return
    val strings = LocalAppStrings.current
    var scrubbing by remember { mutableStateOf(false) }
    var previewPage by remember(currentPageIndex) { mutableIntStateOf(currentPageIndex) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(scrubbing, previewPage) {
        if (scrubbing) {
            previewBitmap = thumbnailLoader(previewPage)
        }
    }

    Column(
        modifier = modifier.widthIn(min = 280.dp, max = 560.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (scrubbing) {
            val chapter = remember(tocEntries, previewPage) { findActiveTocTitle(tocEntries, previewPage) }
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shadowElevation = 10.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
            ) {
                Column(
                    modifier = Modifier.padding(10.dp).width(148.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(0.72f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.White)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        val bmp = previewBitmap
                        if (bmp != null && !bmp.isRecycled) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Text("${previewPage + 1}", style = MaterialTheme.typography.titleLarge, color = Color.Gray)
                        }
                    }
                    Text(
                        text = strings.common.pageOf(previewPage + 1, pageCount),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (!chapter.isNullOrBlank()) {
                        Text(
                            text = chapter,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
            tonalElevation = 4.dp,
            shadowElevation = 8.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (returnTargetPageIndex != null && returnTargetPageIndex != currentPageIndex) {
                    TextButton(onClick = onReturnToPrevious) {
                        Text(
                            text = strings.reader.nav.scrubberReturnMarker(returnTargetPageIndex + 1),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
                Text(
                    text = "${previewPage + 1}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Slider(
                    value = previewPage.toFloat(),
                    onValueChange = { raw ->
                        scrubbing = true
                        previewPage = raw.roundToInt().coerceIn(0, pageCount - 1)
                    },
                    onValueChangeFinished = {
                        scrubbing = false
                        onScrubCommit(previewPage)
                    },
                    valueRange = 0f..(pageCount - 1).toFloat(),
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "$pageCount",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                IconButton(onClick = onClose, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Default.Close, contentDescription = strings.common.close, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

/**
 * Adjustable Reading Ruler / Line Focus Overlay.
 *
 * Paints translucent dim bands above and below a clear reading window. Only the compact
 * edge handle intercepts touch gestures so scrolling, text selection, and S Pen ink inside
 * the reading band stay completely unobstructed. Optionally tracks S Pen hover Y smoothly.
 */
@Composable
fun ReadingRulerOverlay(
    enabled: Boolean,
    bandHeightDp: Float,
    dimAlpha: Float,
    followHover: Boolean,
    hoverY: Float?,
    hoverActive: Boolean = false,
    autoScrollEnabled: Boolean = true,
    autoScrollPref: Boolean = true,
    onHeightChange: (Float) -> Unit,
    onDimAlphaChange: (Float) -> Unit,
    onFollowHoverChange: (Boolean) -> Unit,
    onAutoScrollChange: (Boolean) -> Unit = {},
    onEdgeAutoScroll: (deltaPx: Int) -> Unit = {},
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!enabled) return
    val strings = LocalAppStrings.current
    val density = LocalDensity.current
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var centerYFraction by remember { mutableFloatStateOf(0.45f) }
    var showControls by remember { mutableStateOf(false) }
    var isDraggingHandle by remember { mutableStateOf(false) }
    val edgeScrollController = remember { ReadingRulerEdgeScrollController() }
    var activeEdge by remember { mutableStateOf(ReadingRulerEdgeScrollController.EdgeDirection.NONE) }

    LaunchedEffect(hoverY, followHover, containerSize.height) {
        if (followHover && hoverY != null && containerSize.height > 0) {
            centerYFraction = (hoverY / containerSize.height.toFloat()).coerceIn(0.06f, 0.94f)
        }
    }

    val bandHeightPx = with(density) { bandHeightDp.coerceIn(40f, 180f).dp.toPx() }
    val clampedAlpha = dimAlpha.coerceIn(0.10f, 0.70f)

    LaunchedEffect(enabled, autoScrollEnabled, followHover, hoverActive, isDraggingHandle, containerSize.height, bandHeightPx) {
        val inputActive = (followHover && hoverActive) || isDraggingHandle
        if (!autoScrollEnabled || !inputActive || containerSize.height <= 0) {
            edgeScrollController.reset()
            activeEdge = ReadingRulerEdgeScrollController.EdgeDirection.NONE
            return@LaunchedEffect
        }
        while (true) {
            val step = edgeScrollController.evaluateTick(
                enabled = true,
                activeInputPresent = true,
                centerYFraction = centerYFraction,
                viewportHeightPx = containerSize.height.toFloat(),
                bandHeightPx = bandHeightPx,
                nowMs = SystemClock.uptimeMillis(),
            )
            activeEdge = edgeScrollController.activeEdge
            if (step != null) {
                onEdgeAutoScroll(step.deltaPx.roundToInt())
            }
            delay(50L)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it },
    ) {
        val centerY = (containerSize.height * centerYFraction)
            .coerceIn(bandHeightPx / 2f, (containerSize.height - bandHeightPx / 2f).coerceAtLeast(bandHeightPx / 2f))
        val bandTop = (centerY - bandHeightPx / 2f).coerceAtLeast(0f)
        val bandBottom = (centerY + bandHeightPx / 2f).coerceAtMost(containerSize.height.toFloat())

        // Pointer-transparent dimmed bands + crisp hairline focus border
        Canvas(modifier = Modifier.fillMaxSize()) {
            val dimColor = Color.Black.copy(alpha = clampedAlpha)
            if (bandTop > 0f) {
                drawRect(color = dimColor, topLeft = Offset.Zero, size = Size(size.width, bandTop))
            }
            if (bandBottom < size.height) {
                drawRect(
                    color = dimColor,
                    topLeft = Offset(0f, bandBottom),
                    size = Size(size.width, (size.height - bandBottom).coerceAtLeast(0f)),
                )
            }
            val guideColor = Color(0x994DA3FF)
            val activeEdgeColor = Color(0xEE38BDF8)
            val topHighlight = activeEdge == ReadingRulerEdgeScrollController.EdgeDirection.UP
            val bottomHighlight = activeEdge == ReadingRulerEdgeScrollController.EdgeDirection.DOWN
            drawLine(
                color = if (topHighlight) activeEdgeColor else guideColor,
                start = Offset(0f, bandTop),
                end = Offset(size.width, bandTop),
                strokeWidth = if (topHighlight) 2.5.dp.toPx() else 1.5.dp.toPx(),
            )
            drawLine(
                color = if (bottomHighlight) activeEdgeColor else guideColor,
                start = Offset(0f, bandBottom),
                end = Offset(size.width, bandBottom),
                strokeWidth = if (bottomHighlight) 2.5.dp.toPx() else 1.5.dp.toPx(),
            )
        }

        if (activeEdge != ReadingRulerEdgeScrollController.EdgeDirection.NONE) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f),
                shadowElevation = 4.dp,
                modifier = Modifier
                    .align(
                        if (activeEdge == ReadingRulerEdgeScrollController.EdgeDirection.UP) {
                            Alignment.TopCenter
                        } else {
                            Alignment.BottomCenter
                        },
                    )
                    .padding(vertical = 10.dp),
            ) {
                Icon(
                    imageVector = if (activeEdge == ReadingRulerEdgeScrollController.EdgeDirection.UP) {
                        Icons.Default.KeyboardArrowUp
                    } else {
                        Icons.Default.KeyboardArrowDown
                    },
                    contentDescription = strings.reader.nav.readingRulerAutoScrollLabel,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(4.dp).size(20.dp),
                )
            }
        }

        // Right-edge draggable handle pill
        if (containerSize.height > 0) {
            val handleHeightPx = with(density) { 44.dp.toPx() }
            val handleTop = (centerY - handleHeightPx / 2f)
                .coerceIn(8f, (containerSize.height - handleHeightPx - 8f).coerceAtLeast(8f))
            Surface(
                shape = RoundedCornerShape(topStart = 14.dp, bottomStart = 14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
                shadowElevation = 6.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset { IntOffset(0, handleTop.roundToInt()) }
                    .pointerInput(containerSize.height) {
                        detectDragGestures(
                            onDragStart = { isDraggingHandle = true },
                            onDragEnd = { isDraggingHandle = false },
                            onDragCancel = { isDraggingHandle = false },
                        ) { change, dragAmount ->
                            change.consume()
                            if (containerSize.height > 0) {
                                centerYFraction = (centerYFraction + dragAmount.y / containerSize.height.toFloat())
                                    .coerceIn(0.06f, 0.94f)
                            }
                        }
                    },
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.DragIndicator,
                        contentDescription = strings.reader.nav.readingRulerLabel,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    IconButton(onClick = { showControls = !showControls }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                    IconButton(onClick = onClose, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Close, contentDescription = strings.common.close, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        if (showControls) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shadowElevation = 10.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 12.dp, end = 12.dp)
                    .width(264.dp),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            strings.reader.nav.readingRulerLabel,
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { showControls = false }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.Close, contentDescription = strings.common.close, modifier = Modifier.size(16.dp))
                        }
                    }
                    Text(
                        "${strings.reader.nav.readingRulerHeightLabel}: ${bandHeightDp.roundToInt()}dp",
                        style = MaterialTheme.typography.labelSmall,
                    )
                    Slider(
                        value = bandHeightDp,
                        onValueChange = onHeightChange,
                        valueRange = 40f..180f,
                    )
                    Text(
                        "${strings.reader.nav.readingRulerOpacityLabel}: ${(dimAlpha * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                    )
                    Slider(
                        value = dimAlpha,
                        onValueChange = onDimAlphaChange,
                        valueRange = 0.10f..0.70f,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            strings.reader.nav.readingRulerFollowHoverLabel,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(checked = followHover, onCheckedChange = onFollowHoverChange)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            strings.reader.nav.readingRulerAutoScrollLabel,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(checked = autoScrollPref, onCheckedChange = onAutoScrollChange)
                    }
                }
            }
        }
    }
}

/**
 * High-DPI 90-degree rotatable page inspection dialog for sideways academic tables and wide charts.
 * Always renders the original unfiltered PDF page bitmap with pinch-to-zoom and pan support.
 */
@Composable
fun RotatedPageInspectDialog(
    pageIndex: Int,
    bitmapLoader: suspend (Int) -> Bitmap?,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    var bitmap by remember(pageIndex) { mutableStateOf<Bitmap?>(null) }
    var loading by remember(pageIndex) { mutableStateOf(true) }
    var rotationDegrees by remember(pageIndex) { mutableFloatStateOf(90f) }
    var scale by remember(pageIndex) { mutableFloatStateOf(1f) }
    var offset by remember(pageIndex) { mutableStateOf(Offset.Zero) }

    LaunchedEffect(pageIndex) {
        loading = true
        bitmap = bitmapLoader(pageIndex)
        loading = false
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = strings.reader.nav.rotatedInspectTitle(pageIndex + 1),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    IconButton(onClick = { rotationDegrees = (rotationDegrees - 90f + 360f) % 360f }) {
                        Icon(Icons.AutoMirrored.Filled.RotateLeft, contentDescription = strings.reader.nav.rotateLeftDesc)
                    }
                    IconButton(onClick = { rotationDegrees = (rotationDegrees + 90f) % 360f }) {
                        Icon(Icons.AutoMirrored.Filled.RotateRight, contentDescription = strings.reader.nav.rotateRightDesc)
                    }
                    IconButton(onClick = { scale = 1f; offset = Offset.Zero }) {
                        Icon(Icons.Default.Refresh, contentDescription = strings.reader.nav.resetZoomDesc)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = strings.common.close)
                    }
                }
                HorizontalDivider()
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xFF181C22))
                        .pointerInput(Unit) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val nextScale = (scale * zoom).coerceIn(1f, 5f)
                                scale = nextScale
                                offset = if (nextScale <= 1.01f) {
                                    Offset.Zero
                                } else {
                                    offset + pan
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    val bmp = bitmap
                    when {
                        loading -> CircularProgressIndicator()
                        bmp != null && !bmp.isRecycled -> {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = strings.reader.nav.rotatedInspectTitle(pageIndex + 1),
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(16.dp)
                                    .graphicsLayer {
                                        rotationZ = rotationDegrees
                                        scaleX = scale
                                        scaleY = scale
                                        translationX = offset.x
                                        translationY = offset.y
                                    },
                            )
                        }
                        else -> Text(strings.reader.nav.columnSnapNoContent, color = Color.White)
                    }
                }
            }
        }
    }
}
