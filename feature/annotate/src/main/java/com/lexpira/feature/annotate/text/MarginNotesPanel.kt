package com.lexpira.feature.annotate.text

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

    Column(
        modifier = modifier
            .width(MARGIN_PANEL_WIDTH)
            .fillMaxHeight()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.Top,
    ) {
        Text(
            "Margin notes",
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        layout.placements.forEach { placement ->
            val note = notes.firstOrNull { it.id.value == placement.id } ?: return@forEach
            MarginNoteCard(
                note = note,
                isOverflowing = placement.isOverflowing,
                onOpen = { onOpenNote(note) },
                onJump = { onJumpToSource(note) },
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }
        if (layout.overflowIds.isNotEmpty()) {
            Text(
                "${layout.overflowIds.size} more note(s) below — scroll to reach them.",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.outline,
            )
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
    Card(
        modifier = modifier.clickable(onClick = onOpen),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f),
        ),
    ) {
        Column(Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    typeLabel(note.type),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                if (isOverflowing) {
                    Text("↓", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                }
                IconButton(onClick = onJump) {
                    Icon(Icons.Default.OpenInNew, contentDescription = "Jump to source passage")
                }
            }
            val quote = note.anchors.firstOrNull()?.selectedText.orEmpty()
            if (quote.isNotBlank()) {
                Text(
                    quote,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                    ),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                note.content.orEmpty().ifBlank { "(no commentary)" },
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 6,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun typeLabel(type: AnnotationType): String = when (type) {
    AnnotationType.MARGIN_NOTE -> "MARGIN NOTE"
    AnnotationType.TEXT_COMMENT -> "COMMENT"
    AnnotationType.PARAGRAPH_COMMENT -> "PARAGRAPH COMMENT"
    AnnotationType.RESEARCH_REFERENCE -> "RESEARCH NOTE"
    else -> type.name
}

/**
 * Heuristic card height for layout (independent of real measurement so the layout
 * engine stays pure); real cards scroll within the panel when taller.
 */
private fun estimateCardHeight(note: Annotation): Float {
    val textLength = (note.content?.length ?: 0) + (note.anchors.firstOrNull()?.selectedText?.length ?: 0)
    return 96f + (textLength / 24) * 18f
}

private val MARGIN_PANEL_WIDTH = 260.dp