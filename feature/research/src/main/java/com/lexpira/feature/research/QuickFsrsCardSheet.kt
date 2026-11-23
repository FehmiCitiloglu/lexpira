package com.lexpira.feature.research

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lexpira.core.designsystem.LocalAppStrings
import com.lexpira.core.dictionary.domain.LexicalProvenance
import com.lexpira.core.learning.ai.AiCardSuggestionPreview
import com.lexpira.core.learning.ai.AiCardSuggestionResult
import com.lexpira.core.learning.ai.ProposedCardItem
import com.lexpira.core.learning.bridge.QuickCardRequest
import com.lexpira.core.learning.domain.LearningDeck
import com.lexpira.core.learning.domain.LearningNoteKind
import com.lexpira.core.learning.domain.NoteExtractionSource
import com.lexpira.core.learning.templates.ClozeEngine
import com.lexpira.core.learning.templates.MathFormulaFormatter

/**
 * Seed payload passed from Reader or Research Notebook into [QuickFsrsCardSheet].
 */
data class QuickFsrsCardSeed(
    val promptFront: String,
    val answerBack: String = "",
    val sourceSentence: String = "",
    val formulaLatex: String = "",
    val documentId: String? = null,
    val documentTitle: String? = null,
    val documentAnchorId: String? = null,
    val sourceAnnotationId: String? = null,
    val pageIndex: Int = 0,
    val tags: List<String> = emptyList(),
    val defaultKind: LearningNoteKind = LearningNoteKind.CONCEPT_QA,
    val extractionMethod: NoteExtractionSource = NoteExtractionSource.USER_SELECTION,
)

/**
 * Consent-gated optional AI proposal state inside [QuickFsrsCardSheet].
 */
data class QuickCardAiUiState(
    val loading: Boolean = false,
    val preview: AiCardSuggestionPreview? = null,
    val result: AiCardSuggestionResult? = null,
    val error: String? = null,
)

/**
 * Shared one-click FSRS-6 study card creation modal sheet (Phase 6.2), used across
 * Reader (selections, marks, margin notes, AI explanations, region OCR) and Research Notebook.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun QuickFsrsCardSheet(
    seed: QuickFsrsCardSeed,
    decks: List<LearningDeck>,
    aiState: QuickCardAiUiState = QuickCardAiUiState(),
    onCreateCard: (QuickCardRequest) -> Unit,
    onPreviewAiProposals: ((sourceText: String, title: String) -> Unit)? = null,
    onConfirmAiProposals: ((AiCardSuggestionPreview) -> Unit)? = null,
    onDismissAiState: (() -> Unit)? = null,
    onCreateAiProposals: ((List<ProposedCardItem>, String?, LexicalProvenance.AiGenerated) -> Unit)? = null,
    onAddToIncrementalReading: ((excerptText: String) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val eco = strings.learning.ecosystem

    var selectedKind by remember(seed) { mutableStateOf(seed.defaultKind) }
    var promptFront by remember(seed) { mutableStateOf(seed.promptFront) }
    var answerBack by remember(seed) { mutableStateOf(seed.answerBack) }
    var formulaLatex by remember(seed) { mutableStateOf(seed.formulaLatex) }
    var tagsInput by remember(seed) { mutableStateOf(seed.tags.joinToString(", ")) }
    var selectedDeckId by remember(seed, decks) {
        mutableStateOf(decks.firstOrNull { it.isDefault }?.id ?: decks.firstOrNull()?.id)
    }

    val clozeIndices = remember(promptFront) { ClozeEngine.distinctMultiClozeIndices(promptFront) }
    val nextClozeIndex = (clozeIndices.maxOrNull() ?: 0) + 1
    val canCreate = when (selectedKind) {
        LearningNoteKind.PASSAGE_CLOZE -> promptFront.isNotBlank() && clozeIndices.isNotEmpty()
        LearningNoteKind.FORMULA -> promptFront.isNotBlank() && formulaLatex.isNotBlank()
        else -> promptFront.isNotBlank() && answerBack.isNotBlank()
    }

    val supportedKinds = listOf(
        LearningNoteKind.CONCEPT_QA to eco.noteKindConceptQa,
        LearningNoteKind.PASSAGE_CLOZE to eco.noteKindPassageCloze,
        LearningNoteKind.FORMULA to eco.noteKindFormula,
        LearningNoteKind.VOCABULARY to eco.noteKindVocabulary,
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Default.School, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(
                        text = eco.createFsrsCardTitle,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = strings.common.close)
                }
            }

            // Card kind chips
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                supportedKinds.forEach { (kind, label) ->
                    FilterChip(
                        selected = selectedKind == kind,
                        onClick = { selectedKind = kind },
                        label = { Text(label) },
                    )
                }
            }

            // Front / Passage field
            OutlinedTextField(
                value = promptFront,
                onValueChange = { promptFront = it },
                label = {
                    Text(
                        when (selectedKind) {
                            LearningNoteKind.PASSAGE_CLOZE -> eco.passageWithClozeLabel
                            LearningNoteKind.VOCABULARY -> eco.wordOrTermLabel
                            else -> eco.promptFrontLabel
                        },
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                minLines = if (selectedKind == LearningNoteKind.PASSAGE_CLOZE) 3 else 2,
                maxLines = 6,
            )

            if (selectedKind == LearningNoteKind.PASSAGE_CLOZE) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    OutlinedButton(
                        onClick = {
                            val trimmed = promptFront.trim()
                            promptFront = if (trimmed.isEmpty()) {
                                "{{c$nextClozeIndex::...}}"
                            } else {
                                "$trimmed {{c$nextClozeIndex::...}}"
                            }
                        },
                    ) {
                        Text(eco.insertClozeTagBtn(nextClozeIndex))
                    }
                    if (clozeIndices.isNotEmpty()) {
                        Text(
                            text = eco.clozeCardsPreviewCount(clozeIndices.size),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            if (selectedKind == LearningNoteKind.FORMULA) {
                OutlinedTextField(
                    value = formulaLatex,
                    onValueChange = { formulaLatex = it },
                    label = { Text(eco.formulaLatexLabel) },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    maxLines = 4,
                )
                if (formulaLatex.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = eco.formulaPreviewLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = MathFormulaFormatter.format(formulaLatex),
                                style = MaterialTheme.typography.titleMedium,
                                fontFamily = FontFamily.Serif,
                            )
                        }
                    }
                }
            }

            // Back / Explanation field
            OutlinedTextField(
                value = answerBack,
                onValueChange = { answerBack = it },
                label = { Text(eco.answerBackLabel) },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                maxLines = 6,
            )

            // Deck selection
            if (decks.isNotEmpty()) {
                Text(eco.selectDeckLabel, style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    decks.filter { !it.archived }.forEach { deck ->
                        FilterChip(
                            selected = selectedDeckId == deck.id,
                            onClick = { selectedDeckId = deck.id },
                            label = { Text(deck.title) },
                        )
                    }
                }
            }

            // Unified tags
            OutlinedTextField(
                value = tagsInput,
                onValueChange = { tagsInput = it },
                label = { Text(eco.unifiedTagsHint) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )

            // Primary action + optional Incremental Reading shortcut
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    enabled = canCreate,
                    onClick = {
                        val parsedTags = tagsInput.split(",", ";")
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                            .distinct()
                        onCreateCard(
                            QuickCardRequest(
                                noteKind = selectedKind,
                                promptFront = promptFront.trim(),
                                answerBack = answerBack.trim(),
                                formulaLatex = formulaLatex.trim().takeIf { it.isNotEmpty() },
                                sourceSentence = seed.sourceSentence.ifBlank { promptFront.trim() },
                                deckId = selectedDeckId,
                                documentId = seed.documentId,
                                documentTitle = seed.documentTitle,
                                documentAnchorId = seed.documentAnchorId,
                                sourceAnnotationId = seed.sourceAnnotationId,
                                pageIndex = seed.pageIndex,
                                tags = parsedTags,
                                extractionMethod = seed.extractionMethod,
                            ),
                        )
                    },
                ) {
                    Icon(Icons.Default.School, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(eco.createCardsBtn)
                }

                if (onAddToIncrementalReading != null) {
                    val excerpt = seed.sourceSentence.ifBlank { promptFront }.trim()
                    OutlinedButton(
                        enabled = excerpt.isNotEmpty(),
                        onClick = { onAddToIncrementalReading(excerpt) },
                    ) {
                        Icon(Icons.Default.AutoStories, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(eco.addToIncrementalReadingAction)
                    }
                }
            }

            // Optional consent-gated AI card proposals (PROPOSE_CARDS_FROM_NOTE)
            if (onPreviewAiProposals != null && onConfirmAiProposals != null && onCreateAiProposals != null) {
                HorizontalDivider()
                val sourceForAi = buildString {
                    if (seed.sourceSentence.isNotBlank()) appendLine(seed.sourceSentence.trim())
                    if (promptFront.isNotBlank() && promptFront.trim() != seed.sourceSentence.trim()) {
                        appendLine(promptFront.trim())
                    }
                    if (answerBack.isNotBlank()) appendLine(answerBack.trim())
                }.trim()

                if (aiState.loading) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text(strings.learning.editor.aiTaskProposeCards, style = MaterialTheme.typography.bodyMedium)
                    }
                } else if (aiState.preview != null) {
                    val preview = aiState.preview
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = strings.learning.editor.aiPreviewDialogTitle(preview.providerName),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            )
                            Text(
                                text = strings.learning.editor.aiPreviewDialogBody,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surface,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = preview.exactJsonPayload.take(700),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier.padding(8.dp),
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilledTonalButton(onClick = { onConfirmAiProposals(preview) }) {
                                    Text(strings.learning.editor.sendRequestBtn)
                                }
                                TextButton(onClick = { onDismissAiState?.invoke() }) {
                                    Text(strings.common.cancel)
                                }
                            }
                        }
                    }
                } else if (aiState.result != null) {
                    val proposals = aiState.result.suggestion.proposedCardNotes
                    var selectedIndices by remember(aiState.result) {
                        mutableStateOf(proposals.indices.toSet())
                    }
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = eco.aiProposalsHeading(proposals.size),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            )
                            proposals.forEachIndexed { idx, proposal ->
                                val checked = idx in selectedIndices
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = { isChecked ->
                                            selectedIndices = if (isChecked) selectedIndices + idx else selectedIndices - idx
                                        },
                                    )
                                    Column(Modifier.weight(1f).padding(top = 6.dp)) {
                                        Text(
                                            text = proposal.word,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                        )
                                        Text(
                                            text = proposal.meaning,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    enabled = selectedIndices.isNotEmpty(),
                                    onClick = {
                                        val picked = proposals.filterIndexed { idx, _ -> idx in selectedIndices }
                                        onCreateAiProposals(picked, selectedDeckId, aiState.result.provenance)
                                    },
                                ) {
                                    Text(eco.createSelectedProposalsBtn(selectedIndices.size))
                                }
                                TextButton(onClick = { onDismissAiState?.invoke() }) {
                                    Text(strings.common.close)
                                }
                            }
                        }
                    }
                } else {
                    OutlinedButton(
                        enabled = sourceForAi.isNotBlank(),
                        onClick = {
                            onPreviewAiProposals(
                                sourceForAi,
                                seed.documentTitle ?: promptFront.take(60),
                            )
                        },
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(eco.aiProposeFromSourceBtn)
                    }
                }

                aiState.error?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            Spacer(Modifier.height(4.dp))
        }
    }
}
