package com.lexpira.feature.dictionary

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.lexpira.core.designsystem.LocalAppStrings
import com.lexpira.core.dictionary.domain.LexicalProvenance

@Composable
fun DictionaryLanguageActions(
    state: DictionaryUiState,
    dictionary: DictionaryViewModel,
    onOpenAiSettings: (() -> Unit)? = null,
    viewModel: TranslationViewModel = hiltViewModel(),
) {
    val request = state.request ?: return
    val strings = LocalAppStrings.current
    val translation by viewModel.state.collectAsState()
    val context = LocalContext.current
    val speech = remember(context) { LocalSpeech(context) }
    var speechMessage by remember { mutableStateOf<String?>(null) }
    DisposableEffect(speech) { onDispose { speech.close() } }
    LaunchedEffect(request, state.language) { viewModel.reset() }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlowRow {
            TextButton(
                onClick = { speechMessage = speech.speak(request.word, state.language, strings.dictionary) },
            ) { Text(strings.dictionary.pronounce) }
            TextButton(
                onClick = { viewModel.offline(request, state.language) },
                enabled = !translation.busy,
            ) { Text(strings.dictionary.translateOffline) }
            TextButton(
                onClick = { viewModel.preview(request, state.language, state.lookup) },
                enabled = !translation.busy,
            ) { Text(strings.dictionary.translateWithAi) }
        }
        speechMessage?.let { Text(it) }
        if (translation.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        translation.message?.let { message ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                if (onOpenAiSettings != null) {
                    TextButton(onClick = onOpenAiSettings) { Text(strings.reader.openAiSettings) }
                }
            }
        }
        translation.offlineText?.let { text ->
            GoogleTranslateAttribution()
            translation.offlineMeaning?.let { Text(it) }; Text(text)
            TextButton(onClick = { dictionary.saveInterpretation(translation.offlineMeaning.orEmpty(), text,
                LexicalProvenance.MachineTranslated("mlkit", "17.0.3")) }, enabled = !state.saved && !state.saving) { Text(strings.dictionary.saveMachineTranslation) }
        }
        translation.ai?.let { result ->
            Text(strings.dictionary.aiInterpretationHeader(result.provider, result.model), style = MaterialTheme.typography.labelMedium)
            Text(result.interpretation.wordMeaning)
            result.interpretation.sentenceTranslation?.let { Text(it) }
            Text(strings.dictionary.contextPrefix(strings.certaintyLabel(result.interpretation.certainty), ""))
            TextButton(onClick = { dictionary.saveInterpretation(result.interpretation.wordMeaning,
                result.interpretation.sentenceTranslation, LexicalProvenance.AiGenerated(result.provider, result.model, result.generatedAt)) },
                enabled = !state.saved && !state.saving) { Text(strings.dictionary.saveAiInterpretation) }
        }
    }
    translation.preview?.let { preview -> AlertDialog(onDismissRequest = viewModel::dismissPreview,
        title = { Text(strings.dictionary.sendTextDialogTitle) },
        text = { Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) { Text(strings.dictionary.onlyFollowingDataSent); Text(com.lexpira.core.ai.domain.TranslationPrompt.payload(preview)) } },
        confirmButton = { TextButton(onClick = { viewModel.confirm(request.documentId) }) { Text(strings.dictionary.sendAndTranslate) } },
        dismissButton = { TextButton(onClick = viewModel::dismissPreview) { Text(strings.common.cancel) } }) }
}
