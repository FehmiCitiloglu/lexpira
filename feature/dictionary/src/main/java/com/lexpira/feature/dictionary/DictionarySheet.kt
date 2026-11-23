package com.lexpira.feature.dictionary

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lexpira.core.common.i18n.SupportedLanguages
import com.lexpira.core.designsystem.LanguageSelectorDialog
import com.lexpira.core.designsystem.LanguageSelectorPill
import com.lexpira.core.designsystem.LocalAppStrings
import com.lexpira.core.dictionary.domain.*

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DictionarySheet(
    state: DictionaryUiState,
    onLanguage: (String) -> Unit,
    onSave: (LexicalEntry, LexicalSense) -> Unit,
    onOpenVocabulary: () -> Unit,
    onDismiss: () -> Unit,
    languageContent: @Composable () -> Unit = {},
    onSaveCustom: (meaning: String, synonyms: String, alternatives: String) -> Unit = { _, _, _ -> },
    onToggleDirectFsrs: ((Boolean) -> Unit)? = null,
) {
    val request = state.request ?: return
    val strings = LocalAppStrings.current
    var showCustomComposer by remember(request.word, request.pageIndex) { mutableStateOf(false) }
    var customMeaning by remember(request.word, request.pageIndex) { mutableStateOf("") }
    var customSynonyms by remember(request.word, request.pageIndex) { mutableStateOf("") }
    var customAlternatives by remember(request.word, request.pageIndex) { mutableStateOf("") }
    var showSourcePicker by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 650.dp), contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = request.word,
                        style = if (state.isPassageSelection) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall,
                        maxLines = if (state.isPassageSelection) 5 else 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (state.preferTranslationView) strings.dictionary.contextTranslationHeader else strings.dictionary.subtitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilterChip(
                            selected = state.language == "auto",
                            onClick = { onLanguage("auto") },
                            label = { Text(strings.dictionary.langAuto) },
                        )
                        FilterChip(
                            selected = state.language == "en",
                            onClick = { onLanguage("en") },
                            label = { Text(strings.dictionary.langEnglish) },
                        )
                        FilterChip(
                            selected = state.language == "tr",
                            onClick = { onLanguage("tr") },
                            label = { Text(strings.dictionary.langTurkish) },
                        )
                        val customSourceLabel = if (state.language !in setOf("auto", "en", "tr")) {
                            SupportedLanguages.displayName(state.language, strings.language)
                        } else {
                            strings.dictionary.pickSourceLanguage
                        }
                        LanguageSelectorPill(
                            label = customSourceLabel,
                            onClick = { showSourcePicker = true },
                            highlighted = state.language !in setOf("auto", "en", "tr"),
                        )
                    }
                    if (request.sentence.isNotBlank() && request.sentence.trim() != request.word.trim()) {
                        Text(request.sentence, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (!state.isPassageSelection) {
                        Text(strings.dictionary.chooseMeaningHint, style = MaterialTheme.typography.bodySmall)
                    }
                    state.detectedLanguage?.let { detected ->
                        val label = SupportedLanguages.displayName(detected, strings.language)
                        Text(
                            text = if (state.language == "auto") {
                                strings.dictionary.langAutoDetected(label)
                            } else {
                                strings.dictionary.detectedLanguage(label)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            item { languageContent() }
            if (state.loading && !state.isPassageSelection) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            state.message?.let { message -> item { Text(message) } }
            if (!state.loading && state.lookup == null && state.message != null && !state.isPassageSelection) item {
                TextButton(onClick = { onLanguage(state.language) }) { Text(strings.dictionary.retryLookup) }
            }
            val lookup = state.lookup
            if (lookup != null && lookup.entries.isEmpty() && !state.isPassageSelection && !state.preferTranslationView) item {
                Text(if (lookup.packMissing) strings.dictionary.packMissing else strings.dictionary.wordNotFound)
            }
            lookup?.entries?.forEach { entry ->
                item {
                    Text(entry.displayForm, style = MaterialTheme.typography.titleLarge)
                    entry.pronunciation?.ipa?.let { Text(it) }
                    ProvenanceLabel(entry.provenance)
                }
                val orderedSenses = if (state.rankedSenses.isNotEmpty()) {
                    state.rankedSenses.mapNotNull { cand ->
                        entry.senses.firstOrNull { it.id == cand.sense.id }
                    }.ifEmpty { entry.senses }
                } else entry.senses
                orderedSenses.forEachIndexed { idx, sense ->
                    item {
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("#${idx + 1}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                    sense.partOfSpeech?.let { Text(strings.partOfSpeechLabel(it.name), style = MaterialTheme.typography.labelMedium) }
                                    sense.domain?.takeIf {
                                        it != AcademicDomain.GENERAL_ACADEMIC && it != AcademicDomain.OTHER
                                    }?.let { dom ->
                                        Text(dom.name.lowercase().replace('_', ' '), style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.tertiary)
                                    }
                                }
                                sense.translatedGlosses.filter { it.targetLanguage == "tr" }.forEach {
                                    Text(strings.dictionary.turkishPrefix(it.text), style = MaterialTheme.typography.titleSmall)
                                }
                                Text(sense.gloss)
                                state.rankedSenses.firstOrNull { it.sense.id == sense.id }?.let { candidate ->
                                    val notes = candidate.evidenceNotes.joinToString(
                                        prefix = if (candidate.evidenceNotes.isEmpty()) "" else " · ",
                                    )
                                    Text(
                                        strings.dictionary.contextPrefix(strings.certaintyLabel(candidate.certainty.name), notes),
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                }
                                if (sense.synonyms.isNotEmpty()) {
                                    Text(
                                        strings.dictionary.synonymsPrefix(
                                            sense.synonyms.filter { it.relationKind == RelationKind.SYNONYM }.joinToString { it.text },
                                        ),
                                    )
                                }
                                sense.examples.take(2).forEach { ex ->
                                    Text("• ${ex.text}", style = MaterialTheme.typography.bodySmall)
                                    ex.translation?.let { trEx ->
                                        Text("  → $trEx", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                                TextButton(onClick = { onSave(entry, sense) }, enabled = !state.saving && !state.saved) {
                                    Text(
                                        when {
                                            state.saved -> strings.dictionary.savedMeaning
                                            state.saving -> strings.common.saving
                                            else -> strings.dictionary.saveThisMeaning
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (onToggleDirectFsrs != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = strings.learning.ecosystem.directFsrsToggleLabel,
                                    style = MaterialTheme.typography.labelLarge,
                                )
                                Text(
                                    text = strings.learning.ecosystem.directFsrsToggleSubtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = state.createFsrsCardDirectly,
                                onCheckedChange = onToggleDirectFsrs,
                            )
                        }
                    }
                    TextButton(onClick = onOpenVocabulary) { Text(strings.dictionary.openVocabularyAndPacks) }
                    if (lookup != null && !showCustomComposer) {
                        OutlinedButton(onClick = { showCustomComposer = true }) {
                            Text(strings.dictionary.addCustomCardToggle)
                        }
                    }
                    if (showCustomComposer) {
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(strings.dictionary.createCustomCardTitle, style = MaterialTheme.typography.titleSmall)
                                OutlinedTextField(
                                    value = customMeaning,
                                    onValueChange = { customMeaning = it },
                                    label = { Text(strings.dictionary.customMeaningLabel) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                OutlinedTextField(
                                    value = customSynonyms,
                                    onValueChange = { customSynonyms = it },
                                    label = { Text(strings.dictionary.customSynonymsLabel) },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                )
                                OutlinedTextField(
                                    value = customAlternatives,
                                    onValueChange = { customAlternatives = it },
                                    label = { Text(strings.dictionary.customAlternativesLabel) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Button(
                                    onClick = { onSaveCustom(customMeaning, customSynonyms, customAlternatives) },
                                    enabled = customMeaning.isNotBlank() && !state.saving && !state.saved,
                                ) {
                                    Text(if (state.saved) strings.common.savedWithCheck else strings.dictionary.saveAsCardBtn)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (showSourcePicker) {
        LanguageSelectorDialog(
            title = strings.dictionary.pickSourceLanguage,
            selectedCode = state.language.takeUnless { it == "auto" },
            onSelect = { selected ->
                showSourcePicker = false
                onLanguage(selected ?: "auto")
            },
            onDismiss = { showSourcePicker = false },
            allowAuto = true,
            autoOptionTitle = strings.dictionary.langAuto,
            autoOptionSubtitle = strings.reader.languagePickerAutoSubtitle,
            appLanguage = strings.language,
        )
    }
}

@Composable
internal fun ProvenanceLabel(provenance: LexicalProvenance) {
    val strings = LocalAppStrings.current
    Text(when (provenance) {
        is LexicalProvenance.Dataset -> "${provenance.sourceId} ${provenance.sourceVersion} · ${provenance.licenseId}\n${provenance.attribution}"
        is LexicalProvenance.AiGenerated -> strings.dictionary.provenanceAiGenerated(provenance.providerId)
        is LexicalProvenance.MachineTranslated -> strings.dictionary.provenanceMachineTranslated(
            if (provenance.engineId == "mlkit") strings.dictionary.googleTranslate else provenance.engineId,
        )
        is LexicalProvenance.UserAuthored -> strings.dictionary.provenanceUserAuthored
    }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (provenance is LexicalProvenance.MachineTranslated && provenance.engineId == "mlkit") GoogleTranslateAttribution()
}
