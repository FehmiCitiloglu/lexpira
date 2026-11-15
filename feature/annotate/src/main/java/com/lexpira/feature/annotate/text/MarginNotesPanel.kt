package com.lexpira.feature.annotate.text

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import com.lexpira.core.designsystem.LocalAppStrings
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lexpira.core.annotation.geometry.MarginNoteLayoutEngine
import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.model.AnnotationType

/**
 * Academic margin notes panel (Phase 3 §11). Cards are laid out by the real
 * [MarginNoteLayoutEngine] algorithm against their anchor's vertical position —
 * never absolute positioning — so long notes never overlap and overflow cards stay
 * reachable (virtualized + overflow jump list). Note positions derive from stored
 * page/anchor coordinates, so they follow the document under scroll/zoom.
 */
@Composable
fun MarginNotesPanel(
    notes: List<Annotation>,
    viewportTop: Float,
    viewportHeight: Float,
    /** Anchor Y in viewport coordinates for a note (page-space -> viewport mapper). */
    anchorYFor: (Annotation) -> Float,
    onOpenNote: (Annotation) -> Unit,
    onJumpToSource: (Annotation) -> Unit,
    modifier: Modifier = Modifier,
    onClose: (() -> Unit)? = null,
) {
    val requests = remember(notes, viewportTop, viewportHeight) {
        notes.map { note ->
            MarginNoteLayoutEngine.MarginCardRequest(
                id = note.id.value,
                anchorY = anchorYFor(note),
                measuredHeight = estimateCardHeight(note),
                expanded = true,
            )
        }
    }
    val layout = remember(requests, viewportTop, viewportHeight) {
        MarginNoteLayoutEngine.layout(
            cards = requests,
            viewportTop = viewportTop,
            viewportBottom = viewportTop + viewportHeight,
        )
    }

    Surface(
        modifier = modifier
            .width(MARGIN_PANEL_WIDTH)
            .fillMaxHeight(),
        shape = RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 4.dp,
        shadowElevation = 8.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            val strings = LocalAppStrings.current
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    strings.annotate.marginNotesTitle,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                if (notes.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Text(
                            "${notes.size}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
                if (onClose != null) {
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = strings.annotate.closeMarginNotesDesc,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            if (notes.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(20.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        strings.annotate.noMarginNotesYet,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp),
                    verticalArrangement = Arrangement.Top,
                ) {
                    layout.placements.forEach { placement ->
                        val note = notes.firstOrNull { it.id.value == placement.id } ?: return@forEach
                        MarginNoteCard(
                            note = note,
                            isOverflowing = placement.isOverflowing,
                            onOpen = { onOpenNote(note) },
                            onJump = { onJumpToSource(note) },
                            modifier = Modifier.padding(bottom = 10.dp),
                        )
                    }
                    if (layout.overflowIds.isNotEmpty()) {
                        Text(
                            strings.annotate.moreNotesOverflow(layout.overflowIds.size),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.outline,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MarginNoteCard(
    note: Annotation,
    isOverflowing: Boolean,
    onOpen: () -> Unit,
    onJump: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalAppStrings.current
    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Text(
                        strings.annotationTypeLabel(note.type.name),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                Spacer(Modifier.weight(1f))
                if (isOverflowing) {
                    Text(
                        "↓",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.padding(end = 4.dp),
                    )
                }
                IconButton(
                    onClick = onJump,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = strings.annotate.jumpToSourceDesc,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            val quote = note.anchors.firstOrNull()?.selectedText.orEmpty()
            if (quote.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "“$quote”",
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontStyle = FontStyle.Italic,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                note.content.orEmpty().ifBlank { strings.annotate.noCommentaryPlaceholder },
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 6,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Heuristic card height for layout (independent of real measurement so the layout
 * engine stays pure); real cards scroll within the panel when taller.
 */
private fun estimateCardHeight(note: Annotation): Float {
    val textLength = (note.content?.length ?: 0) + (note.anchors.firstOrNull()?.selectedText?.length ?: 0)
    return 96f + (textLength / 24) * 18f
}

private val MARGIN_PANEL_WIDTH = 288.dp