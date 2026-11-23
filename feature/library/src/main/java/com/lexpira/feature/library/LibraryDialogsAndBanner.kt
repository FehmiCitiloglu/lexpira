package com.lexpira.feature.library

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lexpira.core.annotation.export.AcademicCitationStyles
import com.lexpira.core.annotation.export.CitationStyleId
import com.lexpira.core.common.timer.FocusTimerState
import com.lexpira.core.designsystem.FocusTimerPill
import com.lexpira.core.designsystem.LocalAppStrings
import com.lexpira.core.designsystem.formatCalmDuration
import com.lexpira.core.document.LibraryDocument
import com.lexpira.core.document.bibliography.BibImportMatchReport
import com.lexpira.core.document.bibliography.BibMatchReason
import com.lexpira.core.document.bibliography.BibliographicMetadata
import com.lexpira.core.document.bibliography.LibraryReadingSummary
import com.lexpira.core.document.bibliography.LibraryShelf
import com.lexpira.core.document.bibliography.ReadingStatus

private val SHELF_SWATCHES = listOf(
    0xFF3949AB.toInt(), // Indigo
    0xFF00897B.toInt(), // Teal
    0xFF5E35B1.toInt(), // Deep Purple
    0xFF1E88E5.toInt(), // Blue
    0xFF43A047.toInt(), // Green
    0xFFFB8C00.toInt(), // Amber
    0xFFD81B60.toInt(), // Rose
    0xFF546E7A.toInt(), // Slate
)

@Composable
fun ReadingAnalyticsBanner(
    summary: LibraryReadingSummary,
    focusTimerState: FocusTimerState,
    onOpenFocusTimer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalAppStrings.current
    val v2 = strings.library.v2

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Schedule,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                val readTimeText = if (summary.totalReadingMs >= 60_000L) {
                    v2.analyticsTotalRead(formatCalmDuration(summary.totalReadingMs, strings.language))
                } else {
                    v2.analyticsBannerTitle
                }
                Text(
                    text = readTimeText,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = v2.analyticsStatusCounts(
                        summary.readingCount,
                        summary.completedCount,
                        summary.toReadCount,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            FocusTimerPill(
                state = focusTimerState,
                onClick = onOpenFocusTimer,
            )
        }
    }
}

@Composable
fun ShelfEditorDialog(
    existing: LibraryShelf?,
    onSave: (name: String, description: String?, colorArgb: Int?) -> Unit,
    onDelete: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val v2 = strings.library.v2
    var name by remember(existing) { mutableStateOf(existing?.name.orEmpty()) }
    var description by remember(existing) { mutableStateOf(existing?.description.orEmpty()) }
    var colorArgb by remember(existing) { mutableStateOf(existing?.colorArgb ?: SHELF_SWATCHES.first()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) v2.shelfDialogCreateTitle else v2.shelfDialogEditTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(v2.shelfNameLabel) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text(v2.shelfDescriptionLabel) },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 4.dp),
                ) {
                    SHELF_SWATCHES.forEach { swatch ->
                        val selected = colorArgb == swatch
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(Color(swatch), CircleShape)
                                .border(
                                    width = if (selected) 2.5.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                                    shape = CircleShape,
                                )
                                .clickable { colorArgb = swatch },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (selected) {
                                Icon(
                                    Icons.Default.Check,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank(),
                onClick = { onSave(name.trim(), description.trim().takeIf { it.isNotEmpty() }, colorArgb) },
            ) {
                Text(strings.common.save)
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (existing != null && onDelete != null) {
                    TextButton(
                        onClick = onDelete,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(v2.deleteShelfAction)
                    }
                }
                TextButton(onClick = onDismiss) { Text(strings.common.cancel) }
            }
        },
    )
}

@Composable
fun AssignShelvesDialog(
    shelves: List<LibraryShelf>,
    initialAssignedShelfIds: Set<String>,
    onConfirm: (Set<String>) -> Unit,
    onCreateNewShelf: () -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val v2 = strings.library.v2
    var selected by remember(initialAssignedShelfIds) { mutableStateOf(initialAssignedShelfIds) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(v2.assignShelvesTitle) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (shelves.isEmpty()) {
                    Text(
                        text = v2.noShelvesYet,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    shelves.forEach { shelf ->
                        val checked = shelf.shelfId in selected
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selected = if (checked) selected - shelf.shelfId else selected + shelf.shelfId
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { next ->
                                    selected = if (next) selected + shelf.shelfId else selected - shelf.shelfId
                                },
                            )
                            shelf.colorArgb?.let { argb ->
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(Color(argb)),
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(shelf.name, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                TextButton(onClick = onCreateNewShelf) {
                    Text(v2.newShelfChip)
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(selected) }) { Text(strings.common.apply) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.common.cancel) }
        },
    )
}

@Composable
fun RenameDocumentDialog(
    currentTitle: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val v2 = strings.library.v2
    var value by remember(currentTitle) { mutableStateOf(currentTitle) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(v2.renameDialogTitle) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(v2.renameFieldLabel) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Button(
                enabled = value.isNotBlank(),
                onClick = { onConfirm(value.trim()) },
            ) {
                Text(strings.common.save)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.common.cancel) }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CitationCopyDialog(
    document: LibraryDocument,
    metadata: BibliographicMetadata?,
    onCopied: () -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val v2 = strings.library.v2
    val clipboard = LocalClipboardManager.current
    var selectedStyle by remember { mutableStateOf(CitationStyleId.APA7) }
    val formatted = remember(document, metadata, selectedStyle) {
        AcademicCitationStyles.formatReference(
            documentId = document.id.value,
            fallbackTitle = document.title,
            bibliography = metadata,
            styleId = selectedStyle,
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(v2.copyCitationTitle) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(v2.citationStyleLabel, style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    AcademicCitationStyles.all.forEach { style ->
                        FilterChip(
                            selected = selectedStyle == style,
                            onClick = { selectedStyle = style },
                            label = { Text(style.label) },
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = formatted,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    clipboard.setText(AnnotatedString(formatted))
                    onCopied()
                    onDismiss()
                },
            ) {
                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(strings.common.copy)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.common.close) }
        },
    )
}

@Composable
fun BibImportPreviewDialog(
    report: BibImportMatchReport,
    onApply: () -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val v2 = strings.library.v2

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(v2.bibImportTitle) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (report.matches.isEmpty()) {
                    Text(v2.bibImportNoMatches, style = MaterialTheme.typography.bodyMedium)
                } else {
                    Text(
                        v2.bibImportSummary(report.matches.size, report.unmatchedEntries.size),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    HorizontalDivider()
                    report.matches.forEach { match ->
                        val reasonLabel = when (match.reason) {
                            BibMatchReason.DOI -> v2.bibMatchReasonDoi
                            BibMatchReason.ARXIV -> v2.bibMatchReasonArxiv
                            BibMatchReason.CITEKEY -> v2.bibMatchReasonCitekey
                            BibMatchReason.TITLE -> v2.bibMatchReasonTitle
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = match.entry.title ?: match.document.title,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "@${match.entry.citekey} · $reasonLabel → ${match.document.title}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (report.matches.isNotEmpty()) {
                Button(onClick = onApply) { Text(strings.common.apply) }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.common.close) }
        },
    )
}

@Composable
fun StatusPickerDialog(
    current: ReadingStatus?,
    onSelect: (ReadingStatus) -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val v2 = strings.library.v2
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(v2.readingStatusAction) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    ReadingStatus.TO_READ to v2.statusToRead,
                    ReadingStatus.READING to v2.statusReading,
                    ReadingStatus.COMPLETED to v2.statusCompleted,
                ).forEach { (status, label) ->
                    Surface(
                        onClick = {
                            onSelect(status)
                            onDismiss()
                        },
                        shape = RoundedCornerShape(10.dp),
                        color = if (current == status) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            if (current == status) {
                                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.common.cancel) }
        },
    )
}
