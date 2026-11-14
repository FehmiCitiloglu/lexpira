package com.lexpira.feature.dictionary

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.lexpira.core.dictionary.domain.VocabularyCapture
import com.lexpira.core.dictionary.domain.PackId
import com.lexpira.core.dictionary.domain.DictionaryPack
import com.lexpira.core.dictionary.study.RecallGrade
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VocabularyScreen(
    onBack: () -> Unit,
    onOpenSource: (String, Int, String) -> Unit,
    viewModel: VocabularyViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    var deleting by remember { mutableStateOf<VocabularyCapture?>(null) }
    var removingPack by remember { mutableStateOf<DictionaryPack?>(null) }
    var updating by rememberSaveable { mutableStateOf<String?>(null) }
    var reviewing by rememberSaveable { mutableStateOf(false) }
    var showMlKitConsent by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val speech = remember(context) { LocalSpeech(context) }
    DisposableEffect(speech) { onDispose { speech.close() } }
    var speechMessage by remember { mutableStateOf<String?>(null) }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.importPack(it, updating?.let(::PackId)) }; updating = null
    }
    LaunchedEffect(state.message) {
        state.message?.let { snackbar.showSnackbar(it); viewModel.clearMessage() }
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = { TopAppBar(title = { Text("Vocabulary") }, navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
        }) },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                val due = state.words.count { (state.reviews[it.id]?.dueAt ?: 0) <= state.now }
                Text("Daily review · $due due", style = MaterialTheme.typography.titleLarge)
                Button(onClick = { reviewing = !reviewing }, enabled = due > 0 || reviewing) { Text(if (reviewing) "Close review" else "Review flashcards") }
                speechMessage?.let { Text(it) }
            }
            if (reviewing) item {
                val card = state.words.firstOrNull { (state.reviews[it.id]?.dueAt ?: 0) <= state.now }
                if (card == null) Text("All due cards are complete. New words and due reviews will appear here.")
                else ReviewCard(card, state.grading, onSpeak = { speechMessage = speech.speak(card.surfaceForm, card.sourceLanguage) },
                    onGrade = { viewModel.grade(card.id, it) })
            }
            item {
                Text("Language tools", style = MaterialTheme.typography.titleLarge)
                Text("Google language tools are optional. Document text and page images are processed on this device; Google's SDK sends usage/performance diagnostics and may contact Google for model updates. This is separate from EVREN cloud AI.")
                TextButton(onClick = { if (state.mlKitEnabled) viewModel.setMlKitEnabled(false) else showMlKitConsent = true }) {
                    Text(if (state.mlKitEnabled) "Disable Google language tools" else "Review and enable Google language tools")
                }
                if (!state.mlKitEnabled) Text("Automatic language detection, OCR and offline translation are disabled. Dictionary packs, speech and flashcards still work.")
                Row { Checkbox(state.autoDetect, viewModel::setAutoDetect); Text("Detect English/Turkish from passage text") }
                Row { Checkbox(state.wifiOnly, viewModel::setWifiOnly); Text("Download translation models over Wi-Fi only") }
                Text("Google Translate powers on-device translation. Download the Turkish model first; English is built in. OCR includes its Latin-script model.")
                if (state.modelBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                listOf("en" to "English", "tr" to "Turkish").forEach { (id, label) ->
                    Row {
                        Text("$label · ${if (id == "en") "built in" else if (id in state.models) "downloaded" else "not downloaded"}", Modifier.weight(1f))
                        TextButton(onClick = { if (id in state.models) viewModel.removeModel(id) else viewModel.downloadModel(id) }, enabled = state.mlKitEnabled && !state.modelBusy && id != "en") {
                            Text(if (id in state.models) "Delete model" else "Download model")
                        }
                    }
                }
                TextButton(onClick = viewModel::clearLanguageCache, enabled = !state.modelBusy) { Text("Clear OCR and translation cache") }
            }
            item {
                Text("Dictionary packs", style = MaterialTheme.typography.titleLarge)
                Text("Import a Lexpira .db pack for offline definitions. English packs provide English meanings; Turkish translations appear only when included in a pack.")
                Button(onClick = { updating = null; importLauncher.launch(arrayOf("*/*")) }, enabled = !state.importing) {
                    Text(if (state.importing) "Importing…" else "Import dictionary pack")
                }
                if (state.importing) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (state.packs.isEmpty()) Text("No packs installed", style = MaterialTheme.typography.bodySmall)
            }
            items(state.packs, key = { "pack-${it.id.value}" }) { pack ->
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(pack.displayName, style = MaterialTheme.typography.titleMedium)
                        Text("${pack.sourceLanguage} · ${pack.version} · ${pack.licenseId}")
                        Text(pack.attribution, style = MaterialTheme.typography.bodySmall)
                        Row {
                            TextButton(onClick = { updating = pack.id.value; importLauncher.launch(arrayOf("*/*")) }, enabled = !state.importing) { Text("Update pack") }
                            TextButton(onClick = { removingPack = pack }) { Text("Remove pack") }
                        }
                    }
                }
            }
            item {
                HorizontalDivider()
                Text("Saved words", style = MaterialTheme.typography.titleLarge)
                OutlinedTextField(value = state.query, onValueChange = viewModel::search,
                    label = { Text("Search words, meanings or sentences") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            val words = filteredVocabulary(state.words, state.query)
            if (!state.loading && words.isEmpty()) item {
                Text(if (state.words.isEmpty()) "Select a word in a PDF, open Dictionary and save the meaning you want to learn."
                    else "No saved words match your search.")
            }
            items(words, key = { "word-${it.id}" }) { word ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(word.surfaceForm, style = MaterialTheme.typography.titleLarge)
                                word.pronunciation?.ipa?.let { ipa ->
                                    Text(ipa, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            IconButton(onClick = { deleting = word }) { Icon(Icons.Default.Delete, "Remove ${word.surfaceForm}") }
                        }
                        if (!word.lemma.equals(word.surfaceForm, ignoreCase = true)) {
                            Text("Lemma: ${word.lemma}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                        Text(word.contextualMeaning, style = MaterialTheme.typography.titleMedium)
                        if (word.alternativeMeanings.isNotEmpty()) {
                            Text(
                                "Diğer anlamlar: ${word.alternativeMeanings.joinToString(" · ")}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (word.selectedSynonyms.isNotEmpty()) {
                            Text(
                                "Eş anlamlılar: ${word.selectedSynonyms.joinToString(", ")}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        HorizontalDivider()
                        Text("Bağlam: ${word.sourceSentence}", style = MaterialTheme.typography.bodyMedium)
                        word.translatedSentence?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        }
                        TextButton(onClick = { speechMessage = speech.speak(word.surfaceForm, word.sourceLanguage) }) { Text("Pronounce") }
                        word.providerProvenance.forEach { ProvenanceLabel(it) }
                        val document = state.documents[word.documentId]
                        Text("${document?.title ?: "Source document removed"} · Page ${word.pageIndex + 1}",
                            style = MaterialTheme.typography.labelMedium)
                        TextButton(onClick = { onOpenSource(word.documentId, word.pageIndex, word.id) },
                            enabled = document != null && !document.accessRevoked) { Text("Open source passage") }
                    }
                }
            }
        }
    }
    deleting?.let { word ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("Remove saved word?") },
            text = { Text("Remove “${word.surfaceForm}” from Vocabulary? Its research reference will stay in the notebook.") },
            confirmButton = { TextButton(onClick = { viewModel.delete(word.id); deleting = null }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } })
    }
    removingPack?.let { pack -> AlertDialog(onDismissRequest = { removingPack = null }, title = { Text("Remove dictionary pack?") },
        text = { Text("Remove ${pack.displayName}? Saved vocabulary is kept.") },
        confirmButton = { TextButton(onClick = { viewModel.removePack(pack.id); removingPack = null }) { Text("Remove") } },
        dismissButton = { TextButton(onClick = { removingPack = null }) { Text("Cancel") } }) }
    if (showMlKitConsent) {
        val uri = androidx.compose.ui.platform.LocalUriHandler.current
        AlertDialog(onDismissRequest = { showMlKitConsent = false }, title = { Text("Enable Google language tools?") },
            text = { Column {
                Text("OCR, language identification and translation run on-device. Text, page images and results are not sent to Google by these APIs. The SDK sends usage/performance diagnostics and can contact Google for model updates. Translation-model downloads use your selected Wi-Fi preference. Disabling tools prevents new operations; diagnostics from an already initialized SDK may continue independently.")
                TextButton(onClick = { uri.openUri("https://developers.google.com/ml-kit/terms#privacy") }) { Text("Google ML Kit privacy details") }
            } },
            confirmButton = { TextButton(onClick = { viewModel.setMlKitEnabled(true); showMlKitConsent = false }) { Text("I agree · enable") } },
            dismissButton = { TextButton(onClick = { showMlKitConsent = false }) { Text("Keep disabled") } })
    }
}

@Composable
private fun ReviewCard(word: VocabularyCapture, busy: Boolean, onSpeak: () -> Unit, onGrade: (RecallGrade) -> Unit) {
    var revealed by remember(word.id) { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(word.surfaceForm, style = MaterialTheme.typography.headlineMedium)
        word.pronunciation?.ipa?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Text(word.sourceSentence)
        TextButton(onClick = onSpeak) { Text("Pronounce") }
        if (!revealed) Button(onClick = { revealed = true }) { Text("Reveal meaning") }
        else {
            Text(word.contextualMeaning, style = MaterialTheme.typography.titleLarge)
            if (word.alternativeMeanings.isNotEmpty()) {
                Text("Diğer anlamlar: ${word.alternativeMeanings.joinToString(" · ")}", style = MaterialTheme.typography.bodySmall)
            }
            if (word.selectedSynonyms.isNotEmpty()) {
                Text("Eş anlamlılar: ${word.selectedSynonyms.joinToString(", ")}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
            word.translatedSentence?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            word.providerProvenance.forEach { ProvenanceLabel(it) }
            Text("How well did you recall it?")
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RecallGrade.entries.forEach { grade -> Button(onClick = { onGrade(grade) }, enabled = !busy) { Text(grade.name.lowercase().replaceFirstChar { it.uppercase() }) } }
            }
        }
    } }
}
