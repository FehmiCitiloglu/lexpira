package com.lexpira.feature.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.pdf.PdfPoint
import com.lexpira.core.document.PageRect
import com.lexpira.core.pdf.PdfReaderView
import com.lexpira.core.designsystem.LocalAppStrings

private val SPEED_STEPS = listOf(0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)

/**
 * Compact bottom Read-Aloud mini player bar.
 */
@Composable
internal fun ReadAloudMiniPlayer(
    state: ReadAloudState,
    onPlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onChangeSpeed: (Float) -> Unit,
    onToggleSkipCitations: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!state.isActive) return
    val strings = LocalAppStrings.current

    Surface(
        modifier = modifier.widthIn(min = 300.dp, max = 560.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 6.dp,
        shadowElevation = 10.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(onClick = onPrevious, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.SkipPrevious, contentDescription = strings.reader.nav.readAloudPrevDesc)
                }
                IconButton(onClick = onPlayPause, modifier = Modifier.size(40.dp)) {
                    Icon(
                        imageVector = if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (state.isPlaying) strings.reader.nav.readAloudPauseDesc else strings.reader.nav.readAloudPlayDesc,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
                IconButton(onClick = onNext, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.SkipNext, contentDescription = strings.reader.nav.readAloudNextDesc)
                }

                Column(modifier = Modifier.weight(1f).padding(horizontal = 4.dp)) {
                    Text(
                        text = strings.reader.nav.readAloudSentenceCounter(
                            state.pageIndex + 1,
                            (state.sentenceIndex + 1).coerceAtMost(state.totalSentencesOnPage.coerceAtLeast(1)),
                            state.totalSentencesOnPage.coerceAtLeast(1),
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    if (state.currentSentence.isNotBlank()) {
                        Text(
                            text = state.currentSentence,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                TextButton(
                    onClick = {
                        val nextIdx = (SPEED_STEPS.indexOfFirst { kotlin.math.abs(it - state.speechRate) < 0.06f } + 1) % SPEED_STEPS.size
                        onChangeSpeed(SPEED_STEPS[nextIdx])
                    },
                ) {
                    Text(
                        text = "${String.format(strings.locale, "%.2f", state.speechRate).trimEnd('0').trimEnd('.')}x",
                        style = MaterialTheme.typography.labelMedium,
                    )
                }

                FilterChip(
                    selected = state.stripCitations,
                    onClick = onToggleSkipCitations,
                    label = { Text(strings.reader.nav.readAloudSkipCitations, style = MaterialTheme.typography.labelSmall) },
                )

                IconButton(onClick = onStop, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Default.Close, contentDescription = strings.reader.nav.readAloudStopDesc)
                }
            }
            state.errorMessage?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
    }
}

/**
 * Pointer-transparent overlay that softly highlights the PDF text blocks corresponding to
 * the sentence currently being spoken by [ReadAloudController].
 */
@Composable
internal fun ReadAloudHighlightOverlay(
    state: ReadAloudState,
    readerView: PdfReaderView?,
    viewportTick: Int,
    modifier: Modifier = Modifier,
) {
    if (!state.isActive || state.activeHighlightBounds.isEmpty() || readerView == null) return
    if (!readerView.isPageVisible(state.pageIndex)) return

    val fill = Color(0x3B1E88E5)
    Canvas(modifier = modifier.fillMaxSize()) {
        @Suppress("UNUSED_VARIABLE")
        val tick = viewportTick
        val cornerPx = 3.dp.toPx()
        for (rect: PageRect in state.activeHighlightBounds) {
            val tl = readerView.pdfToView(PdfPoint(state.pageIndex, rect.left, rect.top)) ?: continue
            val br = readerView.pdfToView(PdfPoint(state.pageIndex, rect.right, rect.bottom)) ?: continue
            val left = minOf(tl.x, br.x)
            val top = minOf(tl.y, br.y)
            val w = kotlin.math.abs(br.x - tl.x)
            val h = kotlin.math.abs(br.y - tl.y)
            if (w > 1f && h > 1f) {
                drawRoundRect(
                    color = fill,
                    topLeft = Offset(left, top),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(cornerPx, cornerPx),
                )
            }
        }
    }
}
