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
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.lexpira.core.annotation.geometry.MarginNoteLayoutEngine
import com.lexpira.core.annotation.model.AnchorStatus
import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.designsystem.LocalAppStrings
import kotlin.math.roundToInt

/**
 * Academic margin notes panel (Phase 3 §11). Cards on visible pages are laid out by
 * [MarginNoteLayoutEngine] against their anchor's vertical position (`placement.top`
 * and `placement.isVirtual`), guarding against non-finite (`Float.NaN`) off-screen
 * coordinates. Off-screen page notes remain listed below so every note stays reachable.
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
    viewportTick: Int = 0,
    anchorStatuses: Map<String, AnchorStatus> = emptyMap(),
    hasActiveSelection: Boolean = false,
    onReanchorNote: ((Annotation) -> Unit)? = null,
    onCreateStudyCard: ((Annotation) -> Unit)? = null,
) {
    val safeViewportTop = if (viewportTop.isFinite()) viewportTop else 0f
    val safeViewportHeight = if (viewportHeight.isFinite() && viewportHeight > 0f) viewportHeight else 600f
    val notesById = remember(notes) { notes.associateBy { it.id.value } }

    val (visibleRequests, offscreenNotes) = remember(notes, safeViewportTop, safeViewportHeight, viewportTick) {
        val visible = ArrayList<MarginNoteLayoutEngine.MarginCardRequest>()
        val offscreen = ArrayList<Annotation>()
        notes.forEach { note ->
            val rawY = anchorYFor(note)
            if (rawY.isFinite()) {
                visible += MarginNoteLayoutEngine.MarginCardRequest(
                    id = note.id.value,
                    anchorY = rawY,
                    measuredHeight = estimateCardHeight(note),
                    expanded = true,
                )
            } else {
                offscreen += note
            }
        }
        visible to offscreen
    }

    val layout = remember(visibleRequests, safeViewportTop, safeViewportHeight) {
        MarginNoteLayoutEngine.layout(
            cards = visibleRequests,
            viewportTop = safeViewportTop,
            viewportBottom = safeViewportTop + safeViewportHeight,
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
                val physicalPlacements = layout.placements.filterNot { it.isVirtual }
                val virtualCount = layout.placements.size - physicalPlacements.size
                val density = LocalDensity.current
                val gapPx = with(density) { 8.dp.roundToPx() }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (physicalPlacements.isNotEmpty()) {
                        Layout(
                            modifier = Modifier.fillMaxWidth(),
                            content = {
                                physicalPlacements.forEach { placement ->
                                    val note = notesById[placement.id] ?: return@forEach
                                    MarginNoteCard(
                                        note = note,
                                        isOverflowing = placement.isOverflowing,
                                        anchorStatus = anchorStatuses[note.id.value],
                                        hasActiveSelection = hasActiveSelection,
                                        onOpen = { onOpenNote(note) },
                                        onJump = { onJumpToSource(note) },
                                        onReanchor = onReanchorNote?.let { cb -> { cb(note) } },
                                        onCreateStudyCard = onCreateStudyCard?.let { cb -> { cb(note) } },
                                    )
                                }
                            },
                        ) { measurables, constraints ->
                            val childConstraints = Constraints(
                                minWidth = constraints.maxWidth,
                                maxWidth = constraints.maxWidth,
                                minHeight = 0,
                                maxHeight = Constraints.Infinity,
                            )
                            val placeables = measurables.map { it.measure(childConstraints) }
                            val yCoords = IntArray(placeables.size)
                            var prevBottom = 0
                            placeables.forEachIndexed { index, placeable ->
                                val desiredTop = (physicalPlacements[index].top - safeViewportTop)
                                    .coerceAtLeast(0f)
                                    .roundToInt()
                                val y = maxOf(desiredTop, prevBottom)
                                yCoords[index] = y
                                prevBottom = y + placeable.height + gapPx
                            }
                            val contentHeight = maxOf(
                                prevBottom,
                                (layout.totalContentHeight - safeViewportTop).coerceAtLeast(0f).roundToInt(),
                            )
                            layout(constraints.maxWidth, contentHeight) {
                                placeables.forEachIndexed { index, placeable ->
                                    placeable.placeRelative(0, yCoords[index])
                                }
                            }
                        }
                    }

                    val hiddenCount = virtualCount + layout.overflowIds.size
                    if (hiddenCount > 0) {
                        Text(
                            strings.annotate.moreNotesOverflow(hiddenCount),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.outline,
                        )
                    }

                    if (offscreenNotes.isNotEmpty()) {
                        if (physicalPlacements.isNotEmpty()) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        }
                        offscreenNotes.forEach { note ->
                            MarginNoteCard(
                                note = note,
                                isOverflowing = false,
                                anchorStatus = anchorStatuses[note.id.value],
                                hasActiveSelection = hasActiveSelection,
                                onOpen = { onOpenNote(note) },
                                onJump = { onJumpToSource(note) },
                                onReanchor = onReanchorNote?.let { cb -> { cb(note) } },
                                onCreateStudyCard = onCreateStudyCard?.let { cb -> { cb(note) } },
                            )
                        }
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
    anchorStatus: AnchorStatus?,
    hasActiveSelection: Boolean,
    onOpen: () -> Unit,
    onJump: () -> Unit,
    onReanchor: (() -> Unit)?,
    onCreateStudyCard: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val strings = LocalAppStrings.current
    val needsRepair = anchorStatus == AnchorStatus.ORPHANED || anchorStatus == AnchorStatus.AMBIGUOUS
    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        ),
        border = BorderStroke(
            width = if (needsRepair) 1.25.dp else 1.dp,
            color = if (needsRepair) {
                MaterialTheme.colorScheme.error.copy(alpha = 0.65f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
            },
        ),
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
                val pageNum = note.anchors.firstOrNull()?.startPageIndex?.plus(1)
                if (pageNum != null) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        strings.common.pageNumber(pageNum),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                if (onCreateStudyCard != null) {
                    IconButton(
                        onClick = onCreateStudyCard,
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            Icons.Default.School,
                            contentDescription = strings.learning.ecosystem.createFsrsCardAction,
                            modifier = Modifier.size(16.dp),
                        )
                    }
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
            if (needsRepair) {
                Spacer(Modifier.height(6.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                Icons.Default.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = if (anchorStatus == AnchorStatus.ORPHANED) {
                                    strings.reader.anchorStatusOrphaned
                                } else {
                                    strings.reader.anchorStatusAmbiguous
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                        if (onReanchor != null) {
                            if (hasActiveSelection) {
                                TextButton(
                                    onClick = onReanchor,
                                    modifier = Modifier.padding(top = 2.dp),
                                ) {
                                    Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(strings.reader.reanchorAction, style = MaterialTheme.typography.labelSmall)
                                }
                            } else {
                                Text(
                                    strings.reader.anchorReanchorPrompt,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                        }
                    }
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