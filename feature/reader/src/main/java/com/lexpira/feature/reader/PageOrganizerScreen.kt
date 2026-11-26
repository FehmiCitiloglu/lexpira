package com.lexpira.feature.reader

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.RotateLeft
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CallSplit
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lexpira.core.designsystem.LocalAppStrings
import com.lexpira.core.pdfedit.PageDeletionImpact

/**
 * Tablet-first `PAGES` Mode Page Organizer (Phase 7.3 / Master Prompt §9).
 *
 * Uses lazy grid rendering with bounded thumbnail loading so 500+ page academic PDFs stay smooth,
 * supporting multi-select, keyboard shortcuts (`Ctrl+Z`, `Ctrl+Y`, `Ctrl+A`, `Delete`), S Pen /
 * touch / mouse reordering, rotate left/right, duplicate, delete with impact warning, insert blank
 * page, insert image as page, import pages from another PDF, and Merge/Split.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PageOrganizerScreen(
    uiState: PdfEditUiState,
    loadThumbnail: suspend (pageIndex: Int) -> Bitmap?,
    onToggleSelect: (Int) -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onMovePage: (fromIndex: Int, toIndex: Int) -> Unit,
    onRotateLeft: () -> Unit,
    onRotateRight: () -> Unit,
    onDuplicatePage: (Int) -> Unit,
    onRequestDelete: () -> Unit,
    onConfirmDelete: () -> Unit,
    onCancelDelete: () -> Unit,
    onAddBlankPage: (insertAtIndex: Int) -> Unit,
    onAddImagePage: (insertAtIndex: Int) -> Unit,
    onImportPdfPages: (insertAtIndex: Int) -> Unit,
    onOpenMergeSplit: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onSaveRevision: () -> Unit,
    onSaveAsCopy: () -> Unit,
    onDiscard: () -> Unit,
    onOpenPageInReader: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalAppStrings.current
    val pe = strings.reader.pdfEdit
    val selected = uiState.selectedPageIndices
    val insertPos = (selected.maxOrNull()?.plus(1)) ?: uiState.pageItems.size

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val ctrl = ev.isCtrlPressed || ev.isMetaPressed
                val shift = ev.isShiftPressed
                when {
                    ctrl && shift && ev.key == Key.Z -> { onRedo(); true }
                    ctrl && ev.key == Key.Z -> { onUndo(); true }
                    ctrl && ev.key == Key.Y -> { onRedo(); true }
                    ctrl && shift && ev.key == Key.S -> { onSaveAsCopy(); true }
                    ctrl && ev.key == Key.S -> { if (uiState.hasUnsavedChanges) { onSaveRevision(); true } else false }
                    ctrl && ev.key == Key.A -> { onSelectAll(); true }
                    ev.key == Key.Delete || ev.key == Key.Backspace -> {
                        if (selected.isNotEmpty()) { onRequestDelete(); true } else false
                    }
                    else -> false
                }
            },
    ) {
        // Action toolbar
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "${pe.pageOrganizerTitle} (${uiState.pageItems.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (uiState.hasUnsavedChanges) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                        ) {
                            Text(
                                text = pe.unsavedChangesBadge(uiState.pendingCount),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = onUndo, enabled = uiState.canUndo && !uiState.isBusy) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = strings.common.undo)
                    }
                    IconButton(onClick = onRedo, enabled = uiState.canRedo && !uiState.isBusy) {
                        Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = strings.common.redo)
                    }
                    if (uiState.hasUnsavedChanges) {
                        TextButton(onClick = onDiscard, enabled = !uiState.isBusy) {
                            Text(pe.discardChangesBtn)
                        }
                        OutlinedButton(onClick = onSaveRevision, enabled = !uiState.isBusy) {
                            Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(pe.saveWorkingBtn)
                        }
                    }
                    Button(onClick = onSaveAsCopy, enabled = !uiState.isBusy) {
                        Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(pe.saveAsCopyBtn)
                    }
                }

                Spacer(Modifier.height(6.dp))

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    AssistChip(
                        onClick = { onAddBlankPage(insertPos) },
                        enabled = !uiState.isBusy,
                        leadingIcon = { Icon(Icons.Default.NoteAdd, null, Modifier.size(16.dp)) },
                        label = { Text(pe.addBlankPageAction) },
                    )
                    AssistChip(
                        onClick = { onAddImagePage(insertPos) },
                        enabled = !uiState.isBusy,
                        leadingIcon = { Icon(Icons.Default.Image, null, Modifier.size(16.dp)) },
                        label = { Text(pe.addImagePageAction) },
                    )
                    AssistChip(
                        onClick = { onImportPdfPages(insertPos) },
                        enabled = !uiState.isBusy,
                        leadingIcon = { Icon(Icons.Default.Add, null, Modifier.size(16.dp)) },
                        label = { Text(pe.importPagesAction) },
                    )
                    AssistChip(
                        onClick = onOpenMergeSplit,
                        enabled = !uiState.isBusy,
                        leadingIcon = { Icon(Icons.Default.CallSplit, null, Modifier.size(16.dp)) },
                        label = { Text(pe.mergeSplitBtn) },
                    )

                    if (selected.isNotEmpty()) {
                        AssistChip(
                            onClick = onRotateLeft,
                            enabled = !uiState.isBusy,
                            leadingIcon = { Icon(Icons.AutoMirrored.Filled.RotateLeft, null, Modifier.size(16.dp)) },
                            label = { Text(pe.rotateLeftAction) },
                        )
                        AssistChip(
                            onClick = onRotateRight,
                            enabled = !uiState.isBusy,
                            leadingIcon = { Icon(Icons.AutoMirrored.Filled.RotateRight, null, Modifier.size(16.dp)) },
                            label = { Text(pe.rotateRightAction) },
                        )
                        if (selected.size == 1) {
                            val idx = selected.first()
                            AssistChip(
                                onClick = { onDuplicatePage(idx) },
                                enabled = !uiState.isBusy,
                                leadingIcon = { Icon(Icons.Default.ContentCopy, null, Modifier.size(16.dp)) },
                                label = { Text(pe.duplicatePageAction) },
                            )
                        }
                        AssistChip(
                            onClick = onRequestDelete,
                            enabled = !uiState.isBusy && selected.size < uiState.pageItems.size,
                            leadingIcon = {
                                Icon(
                                    Icons.Default.Delete,
                                    null,
                                    Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            },
                            label = { Text("${pe.deletePagesAction} (${selected.size})") },
                        )
                        TextButton(onClick = onClearSelection) {
                            Text(strings.common.clear)
                        }
                    } else if (uiState.pageItems.isNotEmpty()) {
                        TextButton(onClick = onSelectAll) {
                            Text(pe.selectAllPagesAction)
                        }
                    }
                }
            }
        }

        if (uiState.isBusy) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics {
                        liveRegion = LiveRegionMode.Polite
                        contentDescription = pe.organizerBusyAnnouncement
                    },
            )
        }
        HorizontalDivider()

        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 168.dp),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            items(uiState.pageItems, key = { it.stablePageId }) { page ->
                PageOrganizerTile(
                    item = page,
                    totalPages = uiState.pageItems.size,
                    isSelected = page.pageIndex in selected,
                    loadThumbnail = loadThumbnail,
                    onToggleSelect = { onToggleSelect(page.pageIndex) },
                    onOpenPage = { onOpenPageInReader(page.pageIndex) },
                    onMovePrev = {
                        if (page.pageIndex > 0) onMovePage(page.pageIndex, page.pageIndex - 1)
                    },
                    onMoveNext = {
                        if (page.pageIndex < uiState.pageItems.lastIndex) onMovePage(page.pageIndex, page.pageIndex + 1)
                    },
                )
            }
        }
    }

    uiState.pendingDeletionImpact?.let { impact ->
        DeletePageImpactDialog(
            impact = impact,
            onConfirm = onConfirmDelete,
            onDismiss = onCancelDelete,
        )
    }
}

@Composable
private fun PageOrganizerTile(
    item: OrganizerPageItem,
    totalPages: Int,
    isSelected: Boolean,
    loadThumbnail: suspend (Int) -> Bitmap?,
    onToggleSelect: () -> Unit,
    onOpenPage: () -> Unit,
    onMovePrev: () -> Unit,
    onMoveNext: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val pe = strings.reader.pdfEdit
    var bitmap by remember(item.stablePageId, item.pageIndex) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(item.stablePageId, item.pageIndex) {
        bitmap = loadThumbnail(item.pageIndex)
    }

    Card(
        shape = RoundedCornerShape(12.dp),
        border = if (isSelected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
            else MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = pe.pageTileDesc(item.pageIndex + 1) },
    ) {
        Column(modifier = Modifier.padding(8.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.75f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .clickable(onClick = onOpenPage),
                contentAlignment = Alignment.Center,
            ) {
                val bmp = bitmap
                if (bmp != null && !bmp.isRecycled) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = pe.thumbnailPageDesc(item.pageIndex + 1),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { rotationZ = item.rotationDegrees.toFloat() },
                    )
                } else {
                    Text(
                        text = "${item.pageIndex + 1}",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = onToggleSelect,
                    modifier = Modifier.align(Alignment.TopEnd).size(48.dp),
                ) {
                    Icon(
                        imageVector = if (isSelected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                        contentDescription = pe.selectPageDesc(item.pageIndex + 1),
                        tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(onClick = onMovePrev, enabled = item.pageIndex > 0, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = pe.movePageEarlierDesc, modifier = Modifier.size(20.dp))
                }
                Text(
                    text = if (item.rotationDegrees != 0) "${item.pageIndex + 1} (${item.rotationDegrees}°)" else "${item.pageIndex + 1}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                )
                IconButton(onClick = onMoveNext, enabled = item.pageIndex < totalPages - 1, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = pe.movePageLaterDesc, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

@Composable
private fun DeletePageImpactDialog(
    impact: PageDeletionImpact,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val pe = strings.reader.pdfEdit
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(pe.deleteImpactTitle(impact.pageIndices.size)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    pe.deleteImpactBody(
                        impact.affectedTextAnnotationsCount,
                        impact.affectedInkStrokesCount,
                        impact.affectedVocabularyCapturesCount,
                        impact.affectedLearningNotesCount,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
            ) {
                Text(pe.deletePagesAction)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.common.cancel) }
        },
    )
}
