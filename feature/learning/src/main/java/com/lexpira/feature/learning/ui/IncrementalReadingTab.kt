package com.lexpira.feature.learning.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lexpira.core.designsystem.LocalAppStrings
import com.lexpira.core.learning.domain.IncrementalReadingItem
import com.lexpira.core.learning.domain.IncrementalReadingStatus
import com.lexpira.core.learning.domain.LearningDeck
import com.lexpira.core.learning.domain.LearningNoteKind
import com.lexpira.core.learning.scheduler.RecallGrade
import com.lexpira.feature.learning.LearningFormatters
import kotlin.math.roundToInt

/**
 * Incremental Reading Queue Tab inside Learning Studio (Phase 6.4).
 *
 * Schedules PDF excerpts and synced `TO_REVIEW` / `QUESTION` research annotations with
 * priority-weighted FSRS-6 intervals, enabling sub-quote extraction and 1-tap conversion
 * into active recall flashcards.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun IncrementalReadingTab(
    items: List<IncrementalReadingItem>,
    decks: List<LearningDeck>,
    nowMillis: Long,
    onSyncResearchNotes: () -> Unit,
    onAddPassage: (title: String, excerpt: String, priority: Int) -> Unit,
    onReviewItem: (itemId: String, grade: RecallGrade) -> Unit,
    onUpdatePriority: (itemId: String, priority: Int) -> Unit,
    onExtractSubQuote: (parentId: String, subQuote: String, markParentExtracted: Boolean) -> Unit,
    onConvertToCard: (
        itemId: String,
        front: String,
        back: String,
        kind: LearningNoteKind,
        deckId: String?,
        markDone: Boolean,
    ) -> Unit,
    onMarkDone: (String) -> Unit,
    onReopen: (String) -> Unit,
    onDelete: (String) -> Unit,
    onOpenSource: (documentId: String, pageIndex: Int, captureId: String) -> Unit,
) {
    val strings = LocalAppStrings.current
    val eco = strings.learning.ecosystem

    var showAddDialog by remember { mutableStateOf(false) }
    var newTitle by remember { mutableStateOf("") }
    var newExcerpt by remember { mutableStateOf("") }
    var newPriority by remember { mutableFloatStateOf(60f) }

    var extractingItem by remember { mutableStateOf<IncrementalReadingItem?>(null) }
    var subQuoteText by remember { mutableStateOf("") }

    var convertingItem by remember { mutableStateOf<IncrementalReadingItem?>(null) }
    var cardFront by remember { mutableStateOf("") }
    var cardBack by remember { mutableStateOf("") }
    var cardKind by remember { mutableStateOf(LearningNoteKind.CONCEPT_QA) }
    var selectedDeckId by remember(decks) { mutableStateOf(decks.firstOrNull { it.isDefault }?.id ?: decks.firstOrNull()?.id) }

    val sortedItems = remember(items, nowMillis) {
        items.sortedWith(
            compareBy<IncrementalReadingItem> { it.status == IncrementalReadingStatus.DONE }
                .thenBy { it.dueAtMillis > nowMillis }
                .thenByDescending { it.priority }
                .thenBy { it.dueAtMillis },
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(eco.incrementalReadingTitle, style = MaterialTheme.typography.headlineSmall)
                    Text(
                        text = eco.incrementalReadingSubtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(onClick = onSyncResearchNotes) {
                            Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(eco.syncResearchQueueBtn)
                        }
                        OutlinedButton(onClick = { showAddDialog = true }) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(eco.addPassageBtn)
                        }
                    }
                }
            }
        }

        if (sortedItems.isEmpty()) {
            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = eco.irEmptyState,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(20.dp),
                    )
                }
            }
        } else {
            items(sortedItems, key = { it.id }) { item ->
                val isDue = item.status != IncrementalReadingStatus.DONE && item.dueAtMillis <= nowMillis
                val statusLabel = when (item.status) {
                    IncrementalReadingStatus.ACTIVE -> eco.irStatusActive
                    IncrementalReadingStatus.EXTRACTED -> eco.irStatusExtracted
                    IncrementalReadingStatus.DONE -> eco.irStatusDone
                }
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = item.documentTitleSnapshot.ifBlank { eco.incrementalReadingTitle },
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                )
                                Text(
                                    text = buildString {
                                        append(statusLabel)
                                        append(" · ")
                                        append(eco.priorityLabel(item.priority))
                                        if (item.documentId != null) {
                                            append(" · ")
                                            append(strings.common.pageNumber(item.pageIndex + 1))
                                        }
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isDue) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = if (isDue) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                            ) {
                                val dueText = if (item.status == IncrementalReadingStatus.DONE) {
                                    eco.irStatusDone
                                } else if (isDue) {
                                    eco.irDueNow
                                } else {
                                    eco.irNextReviewIn(
                                        LearningFormatters.formatInterval((item.dueAtMillis - nowMillis).coerceAtLeast(0L), strings),
                                    )
                                }
                                Text(
                                    text = dueText,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                        }

                        Text(
                            text = item.excerptText,
                            style = MaterialTheme.typography.bodyMedium,
                        )

                        // Priority quick adjustment
                        if (item.status != IncrementalReadingStatus.DONE) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(eco.priorityLabel(item.priority), style = MaterialTheme.typography.labelSmall)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    listOf(25, 50, 75, 95).forEach { p ->
                                        FilterChip(
                                            selected = item.priority == p,
                                            onClick = { onUpdatePriority(item.id, p) },
                                            label = { Text("$p") },
                                        )
                                    }
                                }
                            }

                            HorizontalDivider()
                            Text(eco.irReviewNowHeading, style = MaterialTheme.typography.labelMedium)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                RecallGrade.entries.forEach { grade ->
                                    FilledTonalButton(
                                        onClick = { onReviewItem(item.id, grade) },
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    ) {
                                        Text(LearningFormatters.gradeLabel(grade, strings))
                                    }
                                }
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (item.status != IncrementalReadingStatus.DONE) {
                                AssistChip(
                                    onClick = {
                                        extractingItem = item
                                        subQuoteText = item.excerptText
                                    },
                                    leadingIcon = { Icon(Icons.Default.ContentCut, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                    label = { Text(eco.irExtractSubQuoteBtn) },
                                )
                                AssistChip(
                                    onClick = {
                                        convertingItem = item
                                        cardFront = item.excerptText.take(240)
                                        cardBack = ""
                                        cardKind = LearningNoteKind.CONCEPT_QA
                                    },
                                    leadingIcon = { Icon(Icons.Default.School, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                    label = { Text(eco.irConvertToCardBtn) },
                                )
                                AssistChip(
                                    onClick = { onMarkDone(item.id) },
                                    leadingIcon = { Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                    label = { Text(eco.irMarkDoneBtn) },
                                )
                            } else {
                                AssistChip(
                                    onClick = { onReopen(item.id) },
                                    leadingIcon = { Icon(Icons.Default.Replay, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                    label = { Text(eco.irReopenBtn) },
                                )
                            }
                            val sourceDocId = item.documentId
                            if (sourceDocId != null) {
                                AssistChip(
                                    onClick = { onOpenSource(sourceDocId, item.pageIndex, item.annotationId ?: item.id) },
                                    leadingIcon = { Icon(Icons.Default.MenuBook, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                    label = { Text(strings.learning.studio.openSourceBtn) },
                                )
                            }
                            IconButton(onClick = { onDelete(item.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = strings.common.delete)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text(eco.addPassageDialogTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newTitle,
                        onValueChange = { newTitle = it },
                        label = { Text(strings.learning.studio.deckTitleLabel) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = newExcerpt,
                        onValueChange = { newExcerpt = it },
                        label = { Text(eco.passageExcerptLabel) },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(eco.priorityLabel(newPriority.roundToInt()), style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = newPriority,
                        onValueChange = { newPriority = it },
                        valueRange = 1f..100f,
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = newExcerpt.isNotBlank(),
                    onClick = {
                        onAddPassage(newTitle.trim(), newExcerpt.trim(), newPriority.roundToInt())
                        newTitle = ""
                        newExcerpt = ""
                        showAddDialog = false
                    },
                ) { Text(strings.common.save) }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text(strings.common.cancel) }
            },
        )
    }

    extractingItem?.let { parent ->
        AlertDialog(
            onDismissRequest = { extractingItem = null },
            title = { Text(eco.irExtractDialogTitle) },
            text = {
                OutlinedTextField(
                    value = subQuoteText,
                    onValueChange = { subQuoteText = it },
                    label = { Text(eco.passageExcerptLabel) },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    enabled = subQuoteText.isNotBlank(),
                    onClick = {
                        onExtractSubQuote(parent.id, subQuoteText.trim(), true)
                        extractingItem = null
                    },
                ) { Text(eco.irExtractSubQuoteBtn) }
            },
            dismissButton = {
                TextButton(onClick = { extractingItem = null }) { Text(strings.common.cancel) }
            },
        )
    }

    convertingItem?.let { item ->
        AlertDialog(
            onDismissRequest = { convertingItem = null },
            title = { Text(eco.irConvertToCardBtn) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            LearningNoteKind.CONCEPT_QA to eco.noteKindConceptQa,
                            LearningNoteKind.PASSAGE_CLOZE to eco.noteKindPassageCloze,
                        ).forEach { (k, label) ->
                            FilterChip(
                                selected = cardKind == k,
                                onClick = { cardKind = k },
                                label = { Text(label) },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = cardFront,
                        onValueChange = { cardFront = it },
                        label = { Text(if (cardKind == LearningNoteKind.PASSAGE_CLOZE) eco.passageWithClozeLabel else eco.promptFrontLabel) },
                        minLines = 2,
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = cardBack,
                        onValueChange = { cardBack = it },
                        label = { Text(eco.answerBackLabel) },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (decks.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            decks.filterNot { it.archived }.forEach { deck ->
                                FilterChip(
                                    selected = selectedDeckId == deck.id,
                                    onClick = { selectedDeckId = deck.id },
                                    label = { Text(deck.title) },
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                val ready = cardFront.isNotBlank() && (cardKind == LearningNoteKind.PASSAGE_CLOZE || cardBack.isNotBlank())
                Button(
                    enabled = ready,
                    onClick = {
                        onConvertToCard(item.id, cardFront.trim(), cardBack.trim(), cardKind, selectedDeckId, false)
                        convertingItem = null
                    },
                ) { Text(eco.createCardsBtn) }
            },
            dismissButton = {
                TextButton(onClick = { convertingItem = null }) { Text(strings.common.cancel) }
            },
        )
    }
}
