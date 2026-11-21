package com.lexpira.feature.dictionary

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.lexpira.core.common.i18n.SupportedLanguages
import com.lexpira.core.designsystem.LanguageSelectorDialog
import com.lexpira.core.designsystem.LocalAppStrings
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
    val strings = LocalAppStrings.current
    val snackbar = remember { SnackbarHostState() }
    var deleting by remember { mutableStateOf<VocabularyCapture?>(null) }
    var removingPack by remember { mutableStateOf<DictionaryPack?>(null) }
    var updating by rememberSaveable { mutableStateOf<String?>(null) }
    var reviewing by rememberSaveable { mutableStateOf(false) }
    var showMlKitConsent by remember { mutableStateOf(false) }
    var showAddModelPicker by remember { mutableStateOf(false) }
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
        topBar = { TopAppBar(title = { Text(strings.vocabulary.title) }, navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, strings.common.back) }
        }) },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                val due = state.words.count { (state.reviews[it.id]?.dueAt ?: 0) <= state.now }
                Text(strings.vocabulary.dailyReviewDue(due), style = MaterialTheme.typography.titleLarge)
                Button(onClick = { reviewing = !reviewing }, enabled = due > 0 || reviewing) {
                    Text(if (reviewing) strings.vocabulary.closeReview else strings.vocabulary.reviewFlashcards)
                }
                speechMessage?.let { Text(it) }
            }
            if (reviewing) item {
                val card = state.words.firstOrNull { (state.reviews[it.id]?.dueAt ?: 0) <= state.now }
                if (card == null) Text(strings.vocabulary.allDueComplete)
                else ReviewCard(card, state.grading, onSpeak = {
                    speechMessage = speech.speak(card.surfaceForm, card.sourceLanguage, strings.dictionary)
                }, onGrade = { viewModel.grade(card.id, it) })
            }
            item {
                Text(strings.vocabulary.languageToolsTitle, style = MaterialTheme.typography.titleLarge)
                Text(strings.vocabulary.languageToolsIntro)
                TextButton(onClick = { if (state.mlKitEnabled) viewModel.setMlKitEnabled(false) else showMlKitConsent = true }) {
                    Text(if (state.mlKitEnabled) strings.vocabulary.disableGoogleTools else strings.vocabulary.enableGoogleTools)
                }
                if (!state.mlKitEnabled) Text(strings.vocabulary.toolsDisabledNote)
                Row { Checkbox(state.autoDetect, viewModel::setAutoDetect); Text(strings.vocabulary.autoDetectCheckbox) }
                Row { Checkbox(state.wifiOnly, viewModel::setWifiOnly); Text(strings.vocabulary.wifiOnlyCheckbox) }
                Text(strings.vocabulary.modelsInfoNote)
                Text(
                    text = strings.vocabulary.offlineModelsSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (state.modelBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                val modelLanguages = remember(state.models) {
                    (listOf("en", "tr", "de", "fr", "es", "it", "ru", "ar") + state.models.sorted()).distinct()
                }
                modelLanguages.forEach { id ->
                    val label = when (id) {
                        "en" -> strings.vocabulary.languageNameEn
                        "tr" -> strings.vocabulary.languageNameTr
                        else -> SupportedLanguages.displayName(id, strings.language)
                    }
                    val statusText = when {
                        id == "en" -> strings.vocabulary.modelStatusBuiltIn
                        id in state.models -> strings.vocabulary.modelStatusDownloaded
                        else -> strings.vocabulary.modelStatusNotDownloaded
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("$label · $statusText", Modifier.weight(1f))
                        TextButton(
                            onClick = { if (id in state.models) viewModel.removeModel(id) else viewModel.downloadModel(id) },
                            enabled = state.mlKitEnabled && !state.modelBusy && id != "en",
                        ) {
                            Text(if (id in state.models) strings.vocabulary.deleteModel else strings.vocabulary.downloadModel)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { showAddModelPicker = true },
                        enabled = state.mlKitEnabled && !state.modelBusy,
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.vocabulary.addLanguageModelBtn)
                    }
                    TextButton(onClick = viewModel::clearLanguageCache, enabled = !state.modelBusy) { Text(strings.vocabulary.clearOcrCache) }
                }
            }
            item {
                Text(strings.vocabulary.dictionaryPacksTitle, style = MaterialTheme.typography.titleLarge)
                Text(strings.vocabulary.dictionaryPacksIntro)
                Button(onClick = { updating = null; importLauncher.launch(arrayOf("*/*")) }, enabled = !state.importing) {
                    Text(if (state.importing) strings.vocabulary.importing else strings.vocabulary.importDictionaryPack)
                }
                if (state.importing) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (state.packs.isEmpty()) Text(strings.vocabulary.noPacksInstalled, style = MaterialTheme.typography.bodySmall)
            }
            items(state.packs, key = { "pack-${it.id.value}" }) { pack ->
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(pack.displayName, style = MaterialTheme.typography.titleMedium)
                        Text("${pack.sourceLanguage} · ${pack.version} · ${pack.licenseId}")
                        Text(pack.attribution, style = MaterialTheme.typography.bodySmall)
                        Row {
                            TextButton(onClick = { updating = pack.id.value; importLauncher.launch(arrayOf("*/*")) }, enabled = !state.importing) { Text(strings.vocabulary.updatePack) }
                            TextButton(onClick = { removingPack = pack }) { Text(strings.vocabulary.removePack) }
                        }
                    }
                }
            }
            item {
                HorizontalDivider()
                Text(strings.vocabulary.savedWordsTitle, style = MaterialTheme.typography.titleLarge)
                OutlinedTextField(value = state.query, onValueChange = viewModel::search,
                    label = { Text(strings.vocabulary.searchWordsLabel) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            val words = filteredVocabulary(state.words, state.query)
            if (!state.loading && words.isEmpty()) item {
                Text(if (state.words.isEmpty()) strings.vocabulary.savedWordsEmpty else strings.vocabulary.savedWordsNoMatch)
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
                            IconButton(onClick = { deleting = word }) { Icon(Icons.Default.Delete, strings.vocabulary.removeWordDesc(word.surfaceForm)) }
                        }
                        if (!word.lemma.equals(word.surfaceForm, ignoreCase = true)) {
                            Text(strings.vocabulary.lemmaPrefix(word.lemma), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                        Text(word.contextualMeaning, style = MaterialTheme.typography.titleMedium)
                        if (word.alternativeMeanings.isNotEmpty()) {
                            Text(
                                strings.vocabulary.otherMeaningsPrefix(word.alternativeMeanings.joinToString(" · ")),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (word.selectedSynonyms.isNotEmpty()) {
                            Text(
                                strings.vocabulary.synonymsPrefix(word.selectedSynonyms.joinToString(", ")),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        HorizontalDivider()
                        Text(strings.vocabulary.contextSentencePrefix(word.sourceSentence), style = MaterialTheme.typography.bodyMedium)
                        word.translatedSentence?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        }
                        TextButton(onClick = { speechMessage = speech.speak(word.surfaceForm, word.sourceLanguage, strings.dictionary) }) { Text(strings.dictionary.pronounce) }
                        word.providerProvenance.forEach { ProvenanceLabel(it) }
                        val document = state.documents[word.documentId]
                        Text("${document?.title ?: strings.vocabulary.sourceDocRemoved} · ${strings.common.pageNumber(word.pageIndex + 1)}",
                            style = MaterialTheme.typography.labelMedium)
                        TextButton(onClick = { onOpenSource(word.documentId, word.pageIndex, word.id) },
                            enabled = document != null && !document.accessRevoked) { Text(strings.vocabulary.openSourcePassage) }
                    }
                }
            }
        }
    }
    deleting?.let { word ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text(strings.vocabulary.removeWordTitle) },
            text = { Text(strings.vocabulary.removeWordBody(word.surfaceForm)) },
            confirmButton = { TextButton(onClick = { viewModel.delete(word.id); deleting = null }) { Text(strings.common.remove) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(strings.common.cancel) } })
    }
    removingPack?.let { pack -> AlertDialog(onDismissRequest = { removingPack = null }, title = { Text(strings.vocabulary.removePackTitle) },
        text = { Text(strings.vocabulary.removePackBody(pack.displayName)) },
        confirmButton = { TextButton(onClick = { viewModel.removePack(pack.id); removingPack = null }) { Text(strings.common.remove) } },
        dismissButton = { TextButton(onClick = { removingPack = null }) { Text(strings.common.cancel) } }) }
    if (showMlKitConsent) {
        val uri = androidx.compose.ui.platform.LocalUriHandler.current
        AlertDialog(onDismissRequest = { showMlKitConsent = false }, title = { Text(strings.vocabulary.googleToolsDialogTitle) },
            text = { Column {
                Text(strings.vocabulary.googleToolsDialogBody)
                TextButton(onClick = { uri.openUri("https://developers.google.com/ml-kit/terms#privacy") }) { Text(strings.vocabulary.googlePrivacyLink) }
            } },
            confirmButton = { TextButton(onClick = { viewModel.setMlKitEnabled(true); showMlKitConsent = false }) { Text(strings.vocabulary.agreeEnable) } },
            dismissButton = { TextButton(onClick = { showMlKitConsent = false }) { Text(strings.vocabulary.keepDisabled) } })
    }
    if (showAddModelPicker) {
        LanguageSelectorDialog(
            title = strings.vocabulary.addLanguageModelBtn,
            selectedCode = null,
            onSelect = { code ->
                showAddModelPicker = false
                if (!code.isNullOrBlank()) viewModel.downloadModel(code)
            },
            onDismiss = { showAddModelPicker = false },
            allowAuto = false,
            appLanguage = strings.language,
        )
    }
}

@Composable
private fun ReviewCard(word: VocabularyCapture, busy: Boolean, onSpeak: () -> Unit, onGrade: (RecallGrade) -> Unit) {
    val strings = LocalAppStrings.current
    var revealed by remember(word.id) { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(word.surfaceForm, style = MaterialTheme.typography.headlineMedium)
        word.pronunciation?.ipa?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Text(word.sourceSentence)
        TextButton(onClick = onSpeak) { Text(strings.dictionary.pronounce) }
        if (!revealed) Button(onClick = { revealed = true }) { Text(strings.vocabulary.revealMeaning) }
        else {
            Text(word.contextualMeaning, style = MaterialTheme.typography.titleLarge)
            if (word.alternativeMeanings.isNotEmpty()) {
                Text(strings.vocabulary.otherMeaningsPrefix(word.alternativeMeanings.joinToString(" · ")), style = MaterialTheme.typography.bodySmall)
            }
            if (word.selectedSynonyms.isNotEmpty()) {
                Text(strings.vocabulary.synonymsPrefix(word.selectedSynonyms.joinToString(", ")), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
            word.translatedSentence?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            word.providerProvenance.forEach { ProvenanceLabel(it) }
            Text(strings.vocabulary.howWellRecalled)
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RecallGrade.entries.forEach { grade ->
                    Button(onClick = { onGrade(grade) }, enabled = !busy) { Text(strings.recallGradeLabel(grade.name)) }
                }
            }
        }
    } }
}
