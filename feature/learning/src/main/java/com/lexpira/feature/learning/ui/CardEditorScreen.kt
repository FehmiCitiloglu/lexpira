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
import com.lexpira.core.dictionary.domain.AcademicDomain
import com.lexpira.core.dictionary.domain.LexicalProvenance
import com.lexpira.core.learning.ai.AiCardAssistTask
import com.lexpira.core.learning.domain.CardType
import com.lexpira.core.learning.domain.LearningDeck
import com.lexpira.core.learning.domain.StudyCard
import com.lexpira.core.learning.templates.ClozeResolution
import com.lexpira.feature.learning.CardEditorViewModel
import com.lexpira.feature.learning.LearningFormatters

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CardEditorScreen(
    noteId: String,
    onBack: () -> Unit,
    viewModel: CardEditorViewModel = hiltViewModel(),
) {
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
                title = { Text(state.note?.surfaceForm?.let { "Edit Note · $it" } ?: "Card & Note Editor") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    Button(
                        onClick = viewModel::saveNoteChanges,
                        enabled = !state.saving && state.note != null,
                        modifier = Modifier.padding(end = 8.dp),
                    ) {
                        Icon(Icons.Default.Save, contentDescription = null)
                        Text("Save", modifier = Modifier.padding(start = 6.dp))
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
                        text = "Editing a learning note updates its cards while preserving all FSRS scheduling states and review history.",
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
                            text = "${note.surfaceForm} (lemma: ${note.lemma}) · ${note.sourceLanguage.uppercase()} → ${note.targetLanguage.uppercase()}",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        OutlinedTextField(
                            value = state.contextualMeaning,
                            onValueChange = viewModel::updateContextualMeaning,
                            label = { Text("Contextual meaning") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = state.alternativeMeaningsText,
                            onValueChange = viewModel::updateAlternativeMeanings,
                            label = { Text("Alternative meanings (comma separated)") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = state.synonymsText,
                            onValueChange = viewModel::updateSynonyms,
                            label = { Text("Sense-specific synonyms (comma separated)") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = state.translatedSentence,
                            onValueChange = viewModel::updateTranslatedSentence,
                            label = { Text("Translated sentence") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = state.grammarNote,
                            onValueChange = viewModel::updateGrammarNote,
                            label = { Text("Grammar / usage note") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = state.tagsText,
                            onValueChange = viewModel::updateTags,
                            label = { Text("Tags (comma separated)") },
                            modifier = Modifier.fillMaxWidth(),
                        )

                        Text("Academic domain", style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = state.academicDomain == null,
                                onClick = { viewModel.setAcademicDomain(null) },
                                label = { Text("Unassigned") },
                            )
                            AcademicDomain.entries.forEach { domain ->
                                FilterChip(
                                    selected = state.academicDomain == domain,
                                    onClick = { viewModel.setAcademicDomain(domain) },
                                    label = { Text(domain.name.lowercase().replace('_', ' ')) },
                                )
                            }
                        }

                        HorizontalDivider()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Verbatim Source Sentence", style = MaterialTheme.typography.titleSmall)
                            if (!state.sourceSentenceUnlocked) {
                                TextButton(onClick = viewModel::unlockSourceSentence) {
                                    Icon(Icons.Default.LockOpen, contentDescription = null)
                                    Text("Unlock edit", modifier = Modifier.padding(start = 4.dp))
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
                                label = { Text("Source sentence (editing overrides original PDF quote)") },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        if (note.additionalExamples.isNotEmpty()) {
                            HorizontalDivider()
                            Text("Additional Examples (${note.additionalExamples.size})", style = MaterialTheme.typography.titleSmall)
                            note.additionalExamples.forEach { ex ->
                                val badge = when (val prov = ex.provenance) {
                                    is LexicalProvenance.AiGenerated -> "AI-generated (${prov.providerId})"
                                    is LexicalProvenance.Dataset -> prov.sourceId
                                    is LexicalProvenance.MachineTranslated -> "Machine translated"
                                    is LexicalProvenance.UserAuthored -> "Document / user example"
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
                            Text("Disambiguate Cloze Target", style = MaterialTheme.typography.titleMedium)
                            Text(cloze.reason, style = MaterialTheme.typography.bodySmall)
                            cloze.candidateSpans.forEachIndexed { idx, span ->
                                OutlinedButton(
                                    onClick = { viewModel.addCardType(CardType.CONTEXTUAL_CLOZE, defaultDeckId, span) },
                                ) {
                                    Text("Use occurrence #${idx + 1} (chars ${span.startIndex}..${span.endIndex}): '${span.matchedText}'")
                                }
                            }
                        }
                    }
                }
            }

            // Study Cards derived from this LearningNote
            item {
                Text("Derived Study Cards (${state.cards.size})", style = MaterialTheme.typography.titleLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(top = 8.dp),
                ) {
                    CardType.entries.forEach { type ->
                        OutlinedButton(onClick = { viewModel.addCardType(type, defaultDeckId) }) {
                            Icon(Icons.Default.Add, contentDescription = null)
                            Text(LearningFormatters.cardTypeLabel(type), modifier = Modifier.padding(start = 4.dp))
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
                                text = LearningFormatters.cardTypeLabel(card.cardType),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            AssistChip(
                                onClick = {},
                                label = {
                                    Text(
                                        if (card.suspended) "Suspended"
                                        else LearningFormatters.learningStateLabel(sched?.learningState ?: com.lexpira.core.learning.scheduler.LearningState.NEW),
                                    )
                                },
                            )
                        }
                        Text(
                            text = "Deck: $deckTitle · Reviews: ${sched?.reviewCount ?: 0} · Lapses: ${sched?.lapseCount ?: 0}" +
                                (sched?.stability?.let { " · S=${"%.1f".format(it)}d" } ?: "") +
                                (sched?.difficulty?.let { " · D=${"%.2f".format(it)}" } ?: ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { viewModel.toggleSuspend(card) }) {
                                Icon(if (card.suspended) Icons.Default.PlayCircle else Icons.Default.PauseCircle, contentDescription = null)
                                Text(if (card.suspended) "Unsuspend" else "Suspend", modifier = Modifier.padding(start = 4.dp))
                            }
                            TextButton(onClick = { movingCard = card }) { Text("Move Deck") }
                            TextButton(onClick = { resettingCard = card }) {
                                Icon(Icons.Default.RestartAlt, contentDescription = null)
                                Text("Reset FSRS", modifier = Modifier.padding(start = 4.dp))
                            }
                            TextButton(onClick = { viewModel.deleteCard(card.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = null)
                                Text("Delete", modifier = Modifier.padding(start = 4.dp))
                            }
                        }
                    }
                }
            }

            // Optional EVREN AI Card Assistant
            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("Optional EVREN Study Assistant", style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            text = "Runs only when explicitly requested. Shows exact JSON payload before sending, validates output, and labels applied content AI-generated without modifying your original PDF quote.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (state.aiBusy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = { viewModel.prepareAiAssistPreview(AiCardAssistTask.CLEARER_DEFINITION) }) { Text("Clearer Definition") }
                            OutlinedButton(onClick = { viewModel.prepareAiAssistPreview(AiCardAssistTask.CONTEXTUAL_EXAMPLE) }) { Text("Contextual Example") }
                            OutlinedButton(onClick = { viewModel.prepareAiAssistPreview(AiCardAssistTask.GRAMMAR_NOTE) }) { Text("Grammar Note") }
                            OutlinedButton(onClick = { viewModel.prepareAiAssistPreview(AiCardAssistTask.MEANING_DIFFERENCE) }) { Text("Compare Senses") }
                            OutlinedButton(onClick = { viewModel.prepareAiAssistPreview(AiCardAssistTask.SIMPLIFY_EXPLANATION) }) { Text("Simplify") }
                        }
                    }
                }
            }

            // Sense-Aware Duplicate Check & Intentional Non-Destructive Merge
            if (state.duplicates.isNotEmpty()) {
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Related Notes for '${note.lemma}' (${state.duplicates.size})", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Different senses are kept separate automatically. You may intentionally merge true duplicates without losing any review history.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            state.duplicates.forEach { dup ->
                                HorizontalDivider()
                                Text("${dup.existingNote.surfaceForm} — ${dup.existingNote.contextualMeaning}", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "Match: ${dup.reasons.joinToString { it.name.lowercase().replace('_', ' ') }}",
                                    style = MaterialTheme.typography.labelSmall,
                                )
                                TextButton(onClick = { viewModel.mergeDuplicateIntoCurrent(dup.existingNote.id) }) {
                                    Icon(Icons.Default.MergeType, contentDescription = null)
                                    Text("Merge into this note (keep review history)", modifier = Modifier.padding(start = 4.dp))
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
            title = { Text("Reset Card Scheduling?") },
            text = { Text("This resets the FSRS stability and difficulty of this ${LearningFormatters.cardTypeLabel(card.cardType)} card back to New. Historical review logs remain audited.") },
            confirmButton = {
                TextButton(onClick = { viewModel.resetCardSchedule(card.id); resettingCard = null }) { Text("Reset") }
            },
            dismissButton = { TextButton(onClick = { resettingCard = null }) { Text("Cancel") } },
        )
    }

    // Move deck dialog
    movingCard?.let { card ->
        AlertDialog(
            onDismissRequest = { movingCard = null },
            title = { Text("Move Card to Deck") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    state.decks.filterNot { it.archived }.forEach { deck ->
                        TextButton(onClick = { viewModel.moveCardToDeck(card.id, deck.id); movingCard = null }) {
                            Text(deck.title)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { movingCard = null }) { Text("Close") } },
        )
    }

    // EVREN exact payload preview dialog
    state.aiPreview?.let { preview ->
        AlertDialog(
            onDismissRequest = viewModel::cancelAiAssist,
            title = { Text("Review Data Sent to ${preview.providerName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Only the following bounded JSON payload will be sent:", style = MaterialTheme.typography.bodySmall)
                    Surface(tonalElevation = 2.dp, shape = MaterialTheme.shapes.small) {
                        Text(preview.exactJsonPayload, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
                    }
                }
            },
            confirmButton = {
                Button(onClick = viewModel::sendApprovedAiAssistRequest) { Text("Send Request") }
            },
            dismissButton = { TextButton(onClick = viewModel::cancelAiAssist) { Text("Cancel") } },
        )
    }

    // Validated AI suggestion approval dialog
    state.aiResult?.let { aiRes ->
        val payload = aiRes.suggestion
        var applyDef by remember(aiRes) { mutableStateOf(!payload.clearerDefinition.isNullOrBlank()) }
        var applyEx by remember(aiRes) { mutableStateOf(!payload.exampleSentence.isNullOrBlank()) }
        var applyGram by remember(aiRes) { mutableStateOf(!payload.grammarNote.isNullOrBlank()) }

        AlertDialog(
            onDismissRequest = viewModel::cancelAiAssist,
            title = { Text("AI-Generated Suggestion (${aiRes.provenance.providerId})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    payload.clearerDefinition?.let { def ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = applyDef, onCheckedChange = { applyDef = it })
                            Text("Definition: $def", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    payload.exampleSentence?.let { ex ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = applyEx, onCheckedChange = { applyEx = it })
                            Text("Additional AI Example: $ex", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    payload.grammarNote?.let { gn ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = applyGram, onCheckedChange = { applyGram = it })
                            Text("Grammar Note: $gn", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    payload.simplifiedExplanation?.let { Text("Simplified: $it", style = MaterialTheme.typography.bodySmall) }
                    payload.senseDifferenceExplanation?.let { Text("Sense difference: $it", style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = {
                Button(onClick = { viewModel.approveAiSuggestion(applyDef, applyEx, applyGram) }) {
                    Text("Approve & Apply")
                }
            },
            dismissButton = { TextButton(onClick = viewModel::cancelAiAssist) { Text("Discard") } },
        )
    }
}
