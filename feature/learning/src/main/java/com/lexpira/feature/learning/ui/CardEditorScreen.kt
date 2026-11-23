package com.lexpira.feature.learning.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.lexpira.core.designsystem.LocalAppStrings
import com.lexpira.core.dictionary.domain.AcademicDomain
import com.lexpira.core.dictionary.domain.LexicalProvenance
import com.lexpira.core.dictionary.domain.PartOfSpeech
import com.lexpira.core.learning.ai.AiCardAssistTask
import com.lexpira.core.learning.domain.CardType
import com.lexpira.core.learning.domain.LearningDeck
import com.lexpira.core.learning.domain.LearningNoteKind
import com.lexpira.core.learning.domain.StudyCard
import com.lexpira.core.learning.scheduler.LearningState
import com.lexpira.core.learning.templates.ClozeResolution
import com.lexpira.feature.learning.CardEditorViewModel
import com.lexpira.feature.learning.LearningFormatters

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CardEditorScreen(
    noteId: String,
    onBack: () -> Unit,
    onEditImageOcclusion: (String) -> Unit = {},
    viewModel: CardEditorViewModel = hiltViewModel(),
) {
    val strings = LocalAppStrings.current
    val e = strings.learning.editor
    val state by viewModel.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    var resettingCard by remember { mutableStateOf<StudyCard?>(null) }
    var movingCard by remember { mutableStateOf<StudyCard?>(null) }

    LaunchedEffect(noteId) {
        viewModel.load(noteId)
    }
    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Text(state.note?.surfaceForm?.let { e.editNoteTitle(it) } ?: e.cardEditorFallbackTitle)
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = strings.common.back)
                    }
                },
                actions = {
                    Button(
                        onClick = viewModel::saveNoteChanges,
                        enabled = !state.saving && state.note != null,
                        modifier = Modifier.padding(end = 8.dp),
                    ) {
                        Icon(Icons.Default.Save, contentDescription = null)
                        Text(strings.common.save, modifier = Modifier.padding(start = 6.dp))
                    }
                },
            )
        },
    ) { padding ->
        if (state.loading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(padding))
            return@Scaffold
        }
        val note = state.note ?: return@Scaffold
        val defaultDeckId = state.cards.firstOrNull()?.deckId ?: LearningDeck.DEFAULT_DECK_ID

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = e.editPreservesHistoryBanner,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            // Core lexical note fields
            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = e.noteHeaderMeta(
                                note.surfaceForm,
                                note.lemma,
                                note.sourceLanguage.uppercase(strings.locale),
                                note.targetLanguage.uppercase(strings.locale),
                            ),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        if (note.noteKind != LearningNoteKind.VOCABULARY) {
                            AssistChip(
                                onClick = {},
                                label = { Text(LearningFormatters.noteKindLabel(note.noteKind, strings)) },
                            )
                            OutlinedTextField(
                                value = state.promptFront,
                                onValueChange = viewModel::updatePromptFront,
                                label = { Text(strings.learning.ecosystem.promptFrontLabel) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = state.answerBack,
                                onValueChange = viewModel::updateAnswerBack,
                                label = { Text(strings.learning.ecosystem.answerBackLabel) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            if (note.noteKind == LearningNoteKind.FORMULA) {
                                OutlinedTextField(
                                    value = state.formulaLatex,
                                    onValueChange = viewModel::updateFormulaLatex,
                                    label = { Text(strings.learning.ecosystem.formulaLatexLabel) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            if (note.noteKind == LearningNoteKind.IMAGE_OCCLUSION) {
                                OutlinedButton(onClick = { onEditImageOcclusion(note.id) }) {
                                    Text(strings.learning.ecosystem.editImageOcclusionBtn)
                                }
                            }
                        }
                        OutlinedTextField(
                            value = state.contextualMeaning,
                            onValueChange = viewModel::updateContextualMeaning,
                            label = { Text(e.contextualMeaningLabel) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = state.alternativeMeaningsText,
                            onValueChange = viewModel::updateAlternativeMeanings,
                            label = { Text(e.alternativeMeaningsInputLabel) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = state.synonymsText,
                            onValueChange = viewModel::updateSynonyms,
                            label = { Text(e.synonymsInputLabel) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = state.translatedSentence,
                            onValueChange = viewModel::updateTranslatedSentence,
                            label = { Text(e.translatedSentenceLabel) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = state.grammarNote,
                            onValueChange = viewModel::updateGrammarNote,
                            label = { Text(e.grammarNoteInputLabel) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = state.tagsText,
                            onValueChange = viewModel::updateTags,
                            label = { Text(e.tagsInputLabel) },
                            modifier = Modifier.fillMaxWidth(),
                        )

                        // Part of speech selector
                        Text(e.partOfSpeechHeading, style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = state.partOfSpeech == null,
                                onClick = { viewModel.setPartOfSpeech(null) },
                                label = { Text(e.unassignedChip) },
                            )
                            PartOfSpeech.entries.forEach { pos ->
                                FilterChip(
                                    selected = state.partOfSpeech == pos,
                                    onClick = { viewModel.setPartOfSpeech(pos) },
                                    label = { Text(strings.partOfSpeechLabel(pos.name)) },
                                )
                            }
                        }

                        // Academic domain selector
                        Text(e.academicDomainHeading, style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = state.academicDomain == null,
                                onClick = { viewModel.setAcademicDomain(null) },
                                label = { Text(e.unassignedChip) },
                            )
                            AcademicDomain.entries.forEach { domain ->
                                FilterChip(
                                    selected = state.academicDomain == domain,
                                    onClick = { viewModel.setAcademicDomain(domain) },
                                    label = { Text(strings.academicDomainLabel(domain.name)) },
                                )
                            }
                        }

                        HorizontalDivider()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(e.verbatimSentenceHeading, style = MaterialTheme.typography.titleSmall)
                            if (!state.sourceSentenceUnlocked) {
                                TextButton(onClick = viewModel::unlockSourceSentence) {
                                    Icon(Icons.Default.LockOpen, contentDescription = null)
                                    Text(e.unlockEditBtn, modifier = Modifier.padding(start = 4.dp))
                                }
                            }
                        }
                        if (!state.sourceSentenceUnlocked) {
                            Text(
                                text = "\"${note.sourceSentence}\"",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            OutlinedTextField(
                                value = state.sourceSentenceDraft,
                                onValueChange = viewModel::updateSourceSentenceDraft,
                                label = { Text(e.sourceSentenceOverrideLabel) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        if (note.additionalExamples.isNotEmpty()) {
                            HorizontalDivider()
                            Text(e.additionalExamplesHeading(note.additionalExamples.size), style = MaterialTheme.typography.titleSmall)
                            note.additionalExamples.forEach { ex ->
                                val badge = when (val prov = ex.provenance) {
                                    is LexicalProvenance.AiGenerated -> e.provenanceAiLabel(prov.providerId)
                                    is LexicalProvenance.Dataset -> prov.sourceId
                                    is LexicalProvenance.MachineTranslated -> e.provenanceMachineLabel
                                    is LexicalProvenance.UserAuthored -> e.provenanceUserLabel
                                }
                                Text("• ${ex.sentence} [$badge]", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }

            // Ambiguous Cloze Span Selector
            val cloze = state.clozeResolution
            if (cloze is ClozeResolution.Ambiguous) {
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(e.disambiguateClozeTitle, style = MaterialTheme.typography.titleMedium)
                            Text(cloze.reason, style = MaterialTheme.typography.bodySmall)
                            cloze.candidateSpans.forEachIndexed { idx, span ->
                                OutlinedButton(
                                    onClick = { viewModel.addCardType(CardType.CONTEXTUAL_CLOZE, defaultDeckId, span) },
                                ) {
                                    Text(e.useOccurrenceBtn(idx + 1, span.startIndex, span.endIndex, span.matchedText))
                                }
                            }
                        }
                    }
                }
            }

            // Study Cards derived from this LearningNote
            item {
                Text(e.derivedStudyCardsHeading(state.cards.size), style = MaterialTheme.typography.titleLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(top = 8.dp),
                ) {
                    CardType.entries.forEach { type ->
                        OutlinedButton(onClick = { viewModel.addCardType(type, defaultDeckId) }) {
                            Icon(Icons.Default.Add, contentDescription = null)
                            Text(LearningFormatters.cardTypeLabel(type, strings), modifier = Modifier.padding(start = 4.dp))
                        }
                    }
                }
            }

            items(state.cards, key = { it.id }) { card ->
                val sched = state.schedulingByCardId[card.id]
                val deckTitle = state.decks.firstOrNull { it.id == card.deckId }?.title ?: card.deckId
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = LearningFormatters.cardTypeLabel(card.cardType, strings),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            AssistChip(
                                onClick = {},
                                label = {
                                    Text(
                                        if (card.suspended) e.suspendedLabel
                                        else LearningFormatters.learningStateLabel(sched?.learningState ?: LearningState.NEW, strings),
                                    )
                                },
                            )
                        }
                        Text(
                            text = e.cardStatsLine(
                                deckTitle,
                                sched?.reviewCount ?: 0,
                                sched?.lapseCount ?: 0,
                                sched?.stability?.let { String.format(strings.locale, "%.1f", it) },
                                sched?.difficulty?.let { String.format(strings.locale, "%.2f", it) },
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { viewModel.toggleSuspend(card) }) {
                                Icon(if (card.suspended) Icons.Default.PlayCircle else Icons.Default.PauseCircle, contentDescription = null)
                                Text(if (card.suspended) e.unsuspendBtn else e.suspendBtn, modifier = Modifier.padding(start = 4.dp))
                            }
                            TextButton(onClick = { movingCard = card }) { Text(e.moveDeckBtn) }
                            TextButton(onClick = { resettingCard = card }) {
                                Icon(Icons.Default.RestartAlt, contentDescription = null)
                                Text(e.resetFsrsBtn, modifier = Modifier.padding(start = 4.dp))
                            }
                            TextButton(onClick = { viewModel.deleteCard(card.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = null)
                                Text(strings.common.delete, modifier = Modifier.padding(start = 4.dp))
                            }
                        }
                    }
                }
            }

            // Optional EVREN AI Card Assistant (all 8 AiCardAssistTask options)
            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text(e.aiAssistantTitle, style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            text = e.aiAssistantSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (state.aiBusy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = { viewModel.prepareAiAssistPreview(AiCardAssistTask.CLEARER_DEFINITION) }) { Text(e.aiTaskClearerDefinition) }
                            OutlinedButton(onClick = { viewModel.prepareAiAssistPreview(AiCardAssistTask.CONTEXTUAL_EXAMPLE) }) { Text(e.aiTaskContextualExample) }
                            OutlinedButton(onClick = { viewModel.prepareAiAssistPreview(AiCardAssistTask.GRAMMAR_NOTE) }) { Text(e.aiTaskGrammarNote) }
                            OutlinedButton(onClick = { viewModel.prepareAiAssistPreview(AiCardAssistTask.MEANING_DIFFERENCE) }) { Text(e.aiTaskCompareSenses) }
                            OutlinedButton(onClick = { viewModel.prepareAiAssistPreview(AiCardAssistTask.SIMPLIFY_EXPLANATION) }) { Text(e.aiTaskSimplify) }
                            OutlinedButton(onClick = { viewModel.prepareAiAssistPreview(AiCardAssistTask.CLOZE_SUGGESTION) }) { Text(e.aiTaskClozeSuggestion) }
                            OutlinedButton(onClick = { viewModel.prepareAiAssistPreview(AiCardAssistTask.PLAUSIBLE_DISTRACTORS) }) { Text(e.aiTaskPlausibleDistractors) }
                            OutlinedButton(onClick = { viewModel.prepareAiAssistPreview(AiCardAssistTask.PROPOSE_CARDS_FROM_NOTE) }) { Text(e.aiTaskProposeCards) }
                        }
                    }
                }
            }

            // Sense-Aware Duplicate Check & Intentional Non-Destructive Merge
            if (state.duplicates.isNotEmpty()) {
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(e.relatedNotesHeading(note.lemma, state.duplicates.size), style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = e.relatedNotesHint,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            state.duplicates.forEach { dup ->
                                HorizontalDivider()
                                Text("${dup.existingNote.surfaceForm} — ${dup.existingNote.contextualMeaning}", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = e.matchReasonLine(dup.reasons.joinToString { it.name.lowercase().replace('_', ' ') }),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                                TextButton(onClick = { viewModel.mergeDuplicateIntoCurrent(dup.existingNote.id) }) {
                                    Icon(Icons.Default.MergeType, contentDescription = null)
                                    Text(e.mergeIntoNoteBtn, modifier = Modifier.padding(start = 4.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Confirm FSRS schedule reset
    resettingCard?.let { card ->
        AlertDialog(
            onDismissRequest = { resettingCard = null },
            title = { Text(e.resetScheduleDialogTitle) },
            text = { Text(e.resetScheduleDialogBody(LearningFormatters.cardTypeLabel(card.cardType, strings))) },
            confirmButton = {
                TextButton(onClick = { viewModel.resetCardSchedule(card.id); resettingCard = null }) { Text(e.resetBtn) }
            },
            dismissButton = { TextButton(onClick = { resettingCard = null }) { Text(strings.common.cancel) } },
        )
    }

    // Move deck dialog
    movingCard?.let { card ->
        AlertDialog(
            onDismissRequest = { movingCard = null },
            title = { Text(e.moveCardDialogTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    state.decks.filterNot { it.archived }.forEach { deck ->
                        TextButton(onClick = { viewModel.moveCardToDeck(card.id, deck.id); movingCard = null }) {
                            Text(deck.title)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { movingCard = null }) { Text(strings.common.close) } },
        )
    }

    // EVREN exact payload preview dialog
    state.aiPreview?.let { preview ->
        AlertDialog(
            onDismissRequest = viewModel::cancelAiAssist,
            title = { Text(e.aiPreviewDialogTitle(preview.providerName)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(e.aiPreviewDialogBody, style = MaterialTheme.typography.bodySmall)
                    Surface(tonalElevation = 2.dp, shape = MaterialTheme.shapes.small) {
                        Text(preview.exactJsonPayload, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
                    }
                }
            },
            confirmButton = {
                Button(onClick = viewModel::sendApprovedAiAssistRequest) { Text(e.sendRequestBtn) }
            },
            dismissButton = { TextButton(onClick = viewModel::cancelAiAssist) { Text(strings.common.cancel) } },
        )
    }

    // Validated AI suggestion approval dialog (supports all 8 task outputs)
    state.aiResult?.let { aiRes ->
        val payload = aiRes.suggestion
        var applyDef by remember(aiRes) { mutableStateOf(!payload.clearerDefinition.isNullOrBlank()) }
        var applyEx by remember(aiRes) { mutableStateOf(!payload.exampleSentence.isNullOrBlank()) }
        var applyGram by remember(aiRes) { mutableStateOf(!payload.grammarNote.isNullOrBlank()) }
        var applySimp by remember(aiRes) { mutableStateOf(!payload.simplifiedExplanation.isNullOrBlank()) }
        var applyDiff by remember(aiRes) { mutableStateOf(!payload.senseDifferenceExplanation.isNullOrBlank()) }
        var applyCloze by remember(aiRes) { mutableStateOf(!payload.clozeSentence.isNullOrBlank() || !payload.clozeAnswer.isNullOrBlank()) }
        var applyDist by remember(aiRes) { mutableStateOf(payload.distractors.isNotEmpty()) }
        var applyProposed by remember(aiRes) { mutableStateOf(payload.proposedCardNotes.isNotEmpty()) }

        AlertDialog(
            onDismissRequest = viewModel::cancelAiAssist,
            title = { Text(e.aiSuggestionDialogTitle(aiRes.provenance.providerId)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    payload.clearerDefinition?.let { def ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = applyDef, onCheckedChange = { applyDef = it })
                            Text(e.aiFieldDefinition(def), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    payload.exampleSentence?.let { ex ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = applyEx, onCheckedChange = { applyEx = it })
                            Text(e.aiFieldExample(ex), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    payload.grammarNote?.let { gn ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = applyGram, onCheckedChange = { applyGram = it })
                            Text(e.aiFieldGrammar(gn), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    payload.simplifiedExplanation?.let { simp ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = applySimp, onCheckedChange = { applySimp = it })
                            Text(e.aiFieldSimplified(simp), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    payload.senseDifferenceExplanation?.let { diff ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = applyDiff, onCheckedChange = { applyDiff = it })
                            Text(e.aiFieldSenseDiff(diff), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (!payload.clozeSentence.isNullOrBlank() || !payload.clozeAnswer.isNullOrBlank()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = applyCloze, onCheckedChange = { applyCloze = it })
                            Text(
                                e.aiFieldCloze(payload.clozeSentence.orEmpty(), payload.clozeAnswer.orEmpty()),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    if (payload.distractors.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = applyDist, onCheckedChange = { applyDist = it })
                            Text(
                                e.aiFieldDistractors(payload.distractors.joinToString(", ")),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    if (payload.proposedCardNotes.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = applyProposed, onCheckedChange = { applyProposed = it })
                            Text(
                                e.aiFieldProposedCards(payload.proposedCardNotes.size),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        payload.proposedCardNotes.forEach { item ->
                            Text("• ${item.word} — ${item.meaning}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.approveAiSuggestion(
                            applyDefinition = applyDef,
                            applyExample = applyEx,
                            applyGrammar = applyGram,
                            applySimplified = applySimp,
                            applySenseDifference = applyDiff,
                            applyCloze = applyCloze,
                            applyDistractors = applyDist,
                            applyProposedCards = applyProposed,
                        )
                    },
                ) {
                    Text(e.approveAndApplyBtn)
                }
            },
            dismissButton = { TextButton(onClick = viewModel::cancelAiAssist) { Text(e.discardBtn) } },
        )
    }
}
