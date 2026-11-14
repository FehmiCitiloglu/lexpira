package com.lexpira.feature.dictionary

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lexpira.core.dictionary.domain.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DictionarySheet(
    state: DictionaryUiState,
    onLanguage: (String) -> Unit,
    onSave: (LexicalEntry, LexicalSense) -> Unit,
    onOpenVocabulary: () -> Unit,
    onDismiss: () -> Unit,
    languageContent: @Composable () -> Unit = {},
    onSaveCustom: (meaning: String, synonyms: String, alternatives: String) -> Unit = { _, _, _ -> },
) {
    val request = state.request ?: return
    var showCustomComposer by remember(request.word, request.pageIndex) { mutableStateOf(false) }
    var customMeaning by remember(request.word, request.pageIndex) { mutableStateOf("") }
    var customSynonyms by remember(request.word, request.pageIndex) { mutableStateOf("") }
    var customAlternatives by remember(request.word, request.pageIndex) { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 650.dp), contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text(request.word, style = MaterialTheme.typography.headlineSmall)
                Text("Offline dictionary · Tureng & Academic", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = state.language == "en", onClick = { onLanguage("en") }, label = { Text("English") })
                    FilterChip(selected = state.language == "tr", onClick = { onLanguage("tr") }, label = { Text("Türkçe") })
                }
                Text(request.sentence, style = MaterialTheme.typography.bodyMedium)
                Text("Choose the meaning that fits this passage.", style = MaterialTheme.typography.bodySmall)
                state.detectedLanguage?.let { Text("Detected language: $it") }
            }
            item { languageContent() }
            if (state.loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            state.message?.let { message -> item { Text(message) } }
            if (!state.loading && state.lookup == null && state.message != null) item {
                TextButton(onClick = { onLanguage(state.language) }) { Text("Retry lookup") }
            }
            val lookup = state.lookup
            if (lookup != null && lookup.entries.isEmpty()) item {
                Text(if (lookup.packMissing) "No dictionary pack is installed for this language. Import a Lexpira dictionary pack in Vocabulary."
                    else "This word or phrase was not found in the installed packs.")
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
                                    sense.partOfSpeech?.let { Text(it.name.lowercase(), style = MaterialTheme.typography.labelMedium) }
                                    sense.domain?.takeIf {
                                        it != AcademicDomain.GENERAL_ACADEMIC && it != AcademicDomain.OTHER
                                    }?.let { dom ->
                                        Text(dom.name.lowercase().replace('_', ' '), style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.tertiary)
                                    }
                                }
                                sense.translatedGlosses.filter { it.targetLanguage == "tr" }.forEach {
                                    Text("Türkçe: ${it.text}", style = MaterialTheme.typography.titleSmall)
                                }
                                Text(sense.gloss)
                                state.rankedSenses.firstOrNull { it.sense.id == sense.id }?.let { candidate ->
                                    Text("Context: ${candidate.certainty.name.lowercase()}" +
                                        candidate.evidenceNotes.joinToString(prefix = if (candidate.evidenceNotes.isEmpty()) "" else " · "),
                                        style = MaterialTheme.typography.labelSmall)
                                }
                                if (sense.synonyms.isNotEmpty()) Text("Synonyms: " + sense.synonyms
                                    .filter { it.relationKind == RelationKind.SYNONYM }.joinToString { it.text })
                                sense.examples.take(2).forEach { ex ->
                                    Text("• ${ex.text}", style = MaterialTheme.typography.bodySmall)
                                    ex.translation?.let { trEx ->
                                        Text("  → $trEx", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                                TextButton(onClick = { onSave(entry, sense) }, enabled = !state.saving && !state.saved) {
                                    Text(if (state.saved) "Saved" else if (state.saving) "Saving…" else "Save this meaning")
                                }
                            }
                        }
                    }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = onOpenVocabulary) { Text("Open vocabulary & dictionary packs") }
                    if (lookup != null && !showCustomComposer) {
                        OutlinedButton(onClick = { showCustomComposer = true }) {
                            Text("+ Özel kelime kartı ekle (bağlam + eş anlamlı)")
                        }
                    }
                    if (showCustomComposer) {
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Özel Kelime Kartı Oluştur", style = MaterialTheme.typography.titleSmall)
                                OutlinedTextField(
                                    value = customMeaning,
                                    onValueChange = { customMeaning = it },
                                    label = { Text("Bağlamsal Türkçe / akademik anlamı") },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                OutlinedTextField(
                                    value = customSynonyms,
                                    onValueChange = { customSynonyms = it },
                                    label = { Text("Eş anlamlılar (virgülle ayırın)") },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                )
                                OutlinedTextField(
                                    value = customAlternatives,
                                    onValueChange = { customAlternatives = it },
                                    label = { Text("Diğer anlamlar (opsiyonel, virgülle)") },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Button(
                                    onClick = { onSaveCustom(customMeaning, customSynonyms, customAlternatives) },
                                    enabled = customMeaning.isNotBlank() && !state.saving && !state.saved,
                                ) {
                                    Text(if (state.saved) "Kart kaydedildi ✓" else "Kelime Kartı Olarak Kaydet")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ProvenanceLabel(provenance: LexicalProvenance) {
    Text(when (provenance) {
        is LexicalProvenance.Dataset -> "${provenance.sourceId} ${provenance.sourceVersion} · ${provenance.licenseId}\n${provenance.attribution}"
        is LexicalProvenance.AiGenerated -> "AI-generated · ${provenance.providerId}"
        is LexicalProvenance.MachineTranslated -> "Machine translation · ${if (provenance.engineId == "mlkit") "Google Translate" else provenance.engineId}"
        is LexicalProvenance.UserAuthored -> "User-authored"
    }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (provenance is LexicalProvenance.MachineTranslated && provenance.engineId == "mlkit") GoogleTranslateAttribution()
}
