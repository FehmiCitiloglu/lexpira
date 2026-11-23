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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.lexpira.core.designsystem.LocalAppStrings
import com.lexpira.core.dictionary.domain.AcademicDomain
import com.lexpira.core.dictionary.domain.PartOfSpeech
import com.lexpira.core.learning.domain.LearningNoteKind
import com.lexpira.feature.learning.LearningFormatters
import com.lexpira.feature.learning.ManualCardCreatorUiState
import com.lexpira.feature.learning.ManualCardCreatorViewModel

/**
 * PDF-independent manual FSRS-6 card creator (Phase 6.2 & 6.3).
 * Supports Vocabulary, Concept Q&A, Multi-Cloze Passage (`{{c1::...}}`), Formula Recall,
 * unified tags, and direct entry into the S Pen Image Occlusion Editor.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ManualCardCreatorScreen(
    onBack: () -> Unit,
    onOpenImageOcclusion: () -> Unit,
    viewModel: ManualCardCreatorViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    ManualCardCreatorContent(
        state = state,
        onBack = onBack,
        onOpenImageOcclusion = onOpenImageOcclusion,
        onSelectNoteKind = viewModel::selectNoteKind,
        onSelectDeck = viewModel::selectDeck,
        onTermOrTitleChange = viewModel::updateTermOrTitle,
        onPromptFrontChange = viewModel::updatePromptFront,
        onAnswerBackChange = viewModel::updateAnswerBack,
        onFormulaLatexChange = viewModel::updateFormulaLatex,
        onContextSentenceChange = viewModel::updateContextSentence,
        onPartOfSpeechChange = viewModel::setPartOfSpeech,
        onAcademicDomainChange = viewModel::setAcademicDomain,
        onTagsChange = viewModel::updateTags,
        onToggleTagChip = viewModel::toggleTagChip,
        onSave = viewModel::save,
        onClearMessage = viewModel::clearMessage,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ManualCardCreatorContent(
    state: ManualCardCreatorUiState,
    onBack: () -> Unit,
    onOpenImageOcclusion: () -> Unit,
    onSelectNoteKind: (LearningNoteKind) -> Unit,
    onSelectDeck: (String) -> Unit,
    onTermOrTitleChange: (String) -> Unit,
    onPromptFrontChange: (String) -> Unit,
    onAnswerBackChange: (String) -> Unit,
    onFormulaLatexChange: (String) -> Unit,
    onContextSentenceChange: (String) -> Unit,
    onPartOfSpeechChange: (PartOfSpeech?) -> Unit,
    onAcademicDomainChange: (AcademicDomain?) -> Unit,
    onTagsChange: (String) -> Unit,
    onToggleTagChip: (String) -> Unit,
    onSave: () -> Unit,
    onClearMessage: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val eco = strings.learning.ecosystem
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            onClearMessage()
        }
    }

    var clozeFieldValue by remember(state.noteKind) {
        mutableStateOf(TextFieldValue(state.promptFront))
    }
    LaunchedEffect(state.promptFront) {
        if (state.promptFront != clozeFieldValue.text) {
            clozeFieldValue = TextFieldValue(state.promptFront, TextRange(state.promptFront.length))
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(eco.manualCreatorTitle) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = strings.common.back)
                    }
                },
                actions = {
                    Button(
                        onClick = onSave,
                        enabled = state.canSave && !state.saving,
                        modifier = Modifier.padding(end = 8.dp),
                    ) {
                        Icon(Icons.Default.Save, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(eco.createCardsBtn)
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Card kind selector + Image Occlusion launcher
            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(eco.cardKindSectionTitle, style = MaterialTheme.typography.titleMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(
                                LearningNoteKind.CONCEPT_QA,
                                LearningNoteKind.PASSAGE_CLOZE,
                                LearningNoteKind.FORMULA,
                                LearningNoteKind.VOCABULARY,
                            ).forEach { kind ->
                                FilterChip(
                                    selected = state.noteKind == kind,
                                    onClick = { onSelectNoteKind(kind) },
                                    label = { Text(LearningFormatters.noteKindLabel(kind, strings)) },
                                )
                            }
                        }
                        FilledTonalButton(onClick = onOpenImageOcclusion) {
                            Icon(Icons.Default.Crop, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(eco.openImageOcclusionBtn)
                        }
                    }
                }
            }

            // Main content fields by note kind
            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        when (state.noteKind) {
                            LearningNoteKind.VOCABULARY -> {
                                OutlinedTextField(
                                    value = state.termOrTitle,
                                    onValueChange = onTermOrTitleChange,
                                    label = { Text(eco.wordOrTermLabel) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                OutlinedTextField(
                                    value = state.answerBack,
                                    onValueChange = onAnswerBackChange,
                                    label = { Text(strings.learning.editor.contextualMeaningLabel) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                OutlinedTextField(
                                    value = state.contextSentence,
                                    onValueChange = onContextSentenceChange,
                                    label = { Text(strings.learning.editor.verbatimSentenceHeading) },
                                    modifier = Modifier.fillMaxWidth(),
                                    minLines = 2,
                                )
                                Text(strings.learning.editor.partOfSpeechHeading, style = MaterialTheme.typography.labelLarge)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    FilterChip(
                                        selected = state.partOfSpeech == null,
                                        onClick = { onPartOfSpeechChange(null) },
                                        label = { Text(strings.learning.editor.unassignedChip) },
                                    )
                                    PartOfSpeech.entries.take(8).forEach { pos ->
                                        FilterChip(
                                            selected = state.partOfSpeech == pos,
                                            onClick = { onPartOfSpeechChange(pos) },
                                            label = { Text(strings.partOfSpeechLabel(pos.name)) },
                                        )
                                    }
                                }
                            }

                            LearningNoteKind.CONCEPT_QA -> {
                                OutlinedTextField(
                                    value = state.promptFront,
                                    onValueChange = onPromptFrontChange,
                                    label = { Text(eco.promptFrontLabel) },
                                    modifier = Modifier.fillMaxWidth(),
                                    minLines = 2,
                                )
                                OutlinedTextField(
                                    value = state.answerBack,
                                    onValueChange = onAnswerBackChange,
                                    label = { Text(eco.answerBackLabel) },
                                    modifier = Modifier.fillMaxWidth(),
                                    minLines = 3,
                                )
                                OutlinedTextField(
                                    value = state.contextSentence,
                                    onValueChange = onContextSentenceChange,
                                    label = { Text(strings.learning.editor.verbatimSentenceHeading) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }

                            LearningNoteKind.PASSAGE_CLOZE -> {
                                OutlinedTextField(
                                    value = state.termOrTitle,
                                    onValueChange = onTermOrTitleChange,
                                    label = { Text(eco.wordOrTermLabel) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    val nextIdx = state.nextClozeIndex
                                    FilledTonalButton(
                                        onClick = {
                                            val sel = clozeFieldValue.selection
                                            val text = clozeFieldValue.text
                                            val start = minOf(sel.start, sel.end).coerceIn(0, text.length)
                                            val end = maxOf(sel.start, sel.end).coerceIn(start, text.length)
                                            val updated = if (end > start) {
                                                val chosen = text.substring(start, end)
                                                text.substring(0, start) + "{{c$nextIdx::$chosen}}" + text.substring(end)
                                            } else {
                                                val prefix = if (text.isEmpty() || text.endsWith(" ")) "" else " "
                                                "$text$prefix{{c$nextIdx::term}}"
                                            }
                                            clozeFieldValue = TextFieldValue(updated, TextRange(updated.length))
                                            onPromptFrontChange(updated)
                                        },
                                    ) {
                                        Icon(Icons.Default.Add, contentDescription = null)
                                        Spacer(Modifier.width(4.dp))
                                        Text(eco.insertClozeTagBtn(nextIdx))
                                    }
                                    if (nextIdx > 1) {
                                        OutlinedButton(
                                            onClick = {
                                                val sel = clozeFieldValue.selection
                                                val text = clozeFieldValue.text
                                                val start = minOf(sel.start, sel.end).coerceIn(0, text.length)
                                                val end = maxOf(sel.start, sel.end).coerceIn(start, text.length)
                                                val sameIdx = (nextIdx - 1).coerceAtLeast(1)
                                                val updated = if (end > start) {
                                                    val chosen = text.substring(start, end)
                                                    text.substring(0, start) + "{{c$sameIdx::$chosen}}" + text.substring(end)
                                                } else {
                                                    val prefix = if (text.isEmpty() || text.endsWith(" ")) "" else " "
                                                    "$text$prefix{{c$sameIdx::term}}"
                                                }
                                                clozeFieldValue = TextFieldValue(updated, TextRange(updated.length))
                                                onPromptFrontChange(updated)
                                            },
                                        ) {
                                            Text(eco.insertClozeTagBtn((nextIdx - 1).coerceAtLeast(1)))
                                        }
                                    }
                                }
                                OutlinedTextField(
                                    value = clozeFieldValue,
                                    onValueChange = {
                                        clozeFieldValue = it
                                        onPromptFrontChange(it.text)
                                    },
                                    label = { Text(eco.passageWithClozeLabel) },
                                    modifier = Modifier.fillMaxWidth(),
                                    minLines = 4,
                                )
                                Text(
                                    text = eco.clozeCardsPreviewCount(state.clozeIndicesCount),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (state.clozeIndicesCount > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                OutlinedTextField(
                                    value = state.answerBack,
                                    onValueChange = onAnswerBackChange,
                                    label = { Text(eco.answerBackLabel) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }

                            LearningNoteKind.FORMULA -> {
                                OutlinedTextField(
                                    value = state.promptFront,
                                    onValueChange = onPromptFrontChange,
                                    label = { Text(eco.promptFrontLabel) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                OutlinedTextField(
                                    value = state.formulaLatex,
                                    onValueChange = onFormulaLatexChange,
                                    label = { Text(eco.formulaLatexLabel) },
                                    modifier = Modifier.fillMaxWidth(),
                                    minLines = 2,
                                )
                                if (state.formattedFormulaPreview.isNotBlank()) {
                                    Surface(
                                        shape = MaterialTheme.shapes.small,
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(eco.formulaPreviewLabel, style = MaterialTheme.typography.labelSmall)
                                            Text(
                                                text = state.formattedFormulaPreview,
                                                style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Serif),
                                            )
                                        }
                                    }
                                }
                                OutlinedTextField(
                                    value = state.answerBack,
                                    onValueChange = onAnswerBackChange,
                                    label = { Text(eco.answerBackLabel) },
                                    modifier = Modifier.fillMaxWidth(),
                                    minLines = 2,
                                )
                            }

                            LearningNoteKind.IMAGE_OCCLUSION -> Unit
                        }
                    }
                }
            }

            // Deck, Domain & Unified Tags
            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(eco.selectDeckLabel, style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            state.decks.forEach { deck ->
                                FilterChip(
                                    selected = state.selectedDeckId == deck.id,
                                    onClick = { onSelectDeck(deck.id) },
                                    label = { Text(deck.title) },
                                )
                            }
                        }
                        OutlinedTextField(
                            value = state.tagsText,
                            onValueChange = onTagsChange,
                            label = { Text(strings.learning.editor.tagsInputLabel) },
                            supportingText = { Text(eco.unifiedTagsHint) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (state.availableTags.isNotEmpty()) {
                            val activeSet = state.tagsText.split(",", ";").map { it.trim().lowercase() }.toSet()
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                state.availableTags.take(15).forEach { tag ->
                                    FilterChip(
                                        selected = tag.lowercase() in activeSet,
                                        onClick = { onToggleTagChip(tag) },
                                        label = { Text("#$tag") },
                                    )
                                }
                            }
                        }
                        Text(strings.learning.editor.academicDomainHeading, style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            FilterChip(
                                selected = state.academicDomain == null,
                                onClick = { onAcademicDomainChange(null) },
                                label = { Text(strings.learning.editor.unassignedChip) },
                            )
                            AcademicDomain.entries.forEach { domain ->
                                FilterChip(
                                    selected = state.academicDomain == domain,
                                    onClick = { onAcademicDomainChange(domain) },
                                    label = { Text(domain.name.lowercase().replace('_', ' ')) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
