package com.lexpira.feature.dictionary

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.lexpira.core.common.audio.AndroidOfflineSpeechEngine
import com.lexpira.core.common.audio.SpeechOutcome
import com.lexpira.core.common.i18n.SupportedLanguages
import com.lexpira.core.designsystem.LanguageSelectorDialog
import com.lexpira.core.designsystem.LanguageSelectorPill
import com.lexpira.core.designsystem.LocalAppStrings
import com.lexpira.core.dictionary.domain.LexicalProvenance

@OptIn(ExperimentalLayoutApi::class)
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
    val userPrefs by viewModel.userPreferences.collectAsState()
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val speech = remember(context) { AndroidOfflineSpeechEngine(context) }
    var speechMessage by remember { mutableStateOf<String?>(null) }
    var rememberConsentChecked by remember(request, state.language) { mutableStateOf(false) }
    var showTargetPicker by remember { mutableStateOf(false) }
    var showMlKitConsentDialog by remember { mutableStateOf(false) }
    LaunchedEffect(userPrefs.ttsSpeechRate, userPrefs.ttsPreferredVoiceEn, userPrefs.ttsPreferredVoiceTr) {
        speech.setSpeechRate(userPrefs.ttsSpeechRate)
        speech.setPreferredVoice("en", userPrefs.ttsPreferredVoiceEn)
        speech.setPreferredVoice("tr", userPrefs.ttsPreferredVoiceTr)
    }
    DisposableEffect(speech) { onDispose { speech.shutdown() } }
    LaunchedEffect(request, state.language) { viewModel.reset() }
    LaunchedEffect(state.autoTranslateNonce) {
        if (state.autoTranslateNonce > 0) {
            viewModel.autoTranslateSelection(
                request = request,
                source = state.language,
                lookup = state.lookup,
                isPassage = state.isPassageSelection,
            )
        }
    }

    val effectiveSource = translation.detectedSourceLanguage
        ?: state.detectedLanguage
        ?: state.language
    val sourceDisplayLabel = if (effectiveSource == "auto") {
        strings.dictionary.langAuto
    } else {
        SupportedLanguages.displayName(effectiveSource, strings.language)
    }
    val targetDisplayLabel = SupportedLanguages.displayName(translation.aiTargetLanguage, strings.language)

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            FlowRow(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                ) {
                    Text(
                        text = if (state.language == "auto" && effectiveSource != "auto") {
                            "${strings.dictionary.langAuto} ($sourceDisplayLabel)"
                        } else {
                            sourceDisplayLabel
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LanguageSelectorPill(
                    label = strings.dictionary.targetLanguageChip(targetDisplayLabel),
                    onClick = { showTargetPicker = true },
                    highlighted = true,
                )
                FilterChip(
                    selected = translation.webSearchEnabled,
                    onClick = {
                        viewModel.setWebSearchEnabled(
                            enabled = !translation.webSearchEnabled,
                            request = request,
                            source = state.language,
                            lookup = state.lookup,
                            isPassage = state.isPassageSelection,
                        )
                    },
                    label = { Text(strings.dictionary.webSearchChipLabel, style = MaterialTheme.typography.labelMedium) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Public,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                        )
                    },
                )
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            FilledTonalButton(
                onClick = {
                    viewModel.requestAiTranslation(
                        request = request,
                        source = state.language,
                        lookup = state.lookup,
                        isPassage = state.isPassageSelection,
                    )
                },
                enabled = !translation.busy,
            ) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(strings.dictionary.translateWithAi)
            }
            OutlinedButton(
                onClick = {
                    viewModel.searchWebAndTranslate(
                        request = request,
                        source = state.language,
                        lookup = state.lookup,
                        isPassage = state.isPassageSelection,
                    )
                },
                enabled = !translation.busy,
            ) {
                Icon(Icons.Default.TravelExplore, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(strings.dictionary.translateWithWebBtn)
            }
            TextButton(
                onClick = {
                    viewModel.offline(
                        request = request,
                        source = state.language,
                        isPassage = state.isPassageSelection,
                    )
                },
                enabled = !translation.busy,
            ) { Text(strings.dictionary.translateOffline) }
            TextButton(
                onClick = {
                    val speakLang = effectiveSource.takeUnless { it == "auto" } ?: "en"
                    speechMessage = when (val out = speech.speak(request.word, speakLang)) {
                        SpeechOutcome.Spoken -> null
                        is SpeechOutcome.Unavailable -> out.reason
                    }
                },
            ) { Text(strings.dictionary.pronounce) }
            TextButton(
                onClick = {
                    val ok = SystemTranslateLauncher.launch(
                        context = context,
                        text = request.word,
                        chooserTitle = strings.dictionary.systemTranslateBtn,
                    )
                    if (!ok) {
                        viewModel.showMessage(strings.dictionary.noSystemTranslateApp)
                    }
                },
            ) { Text(strings.dictionary.systemTranslateBtn) }
        }
        speechMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        if (translation.busy || translation.downloadingMlKit) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                if (translation.busy) {
                    Text(
                        text = strings.dictionary.translatingSelection,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        translation.canEnableCloudProviderName?.let { providerName ->
            FilledTonalButton(
                onClick = {
                    viewModel.enableCloudAndTranslate(
                        request = request,
                        source = state.language,
                        lookup = state.lookup,
                        rememberConsent = false,
                        isPassage = state.isPassageSelection,
                    )
                },
                enabled = !translation.busy,
            ) {
                Text(strings.dictionary.enableAiTranslateAction(providerName))
            }
        }
        if (translation.needsMlKitDownload) {
            val dlLabel = SupportedLanguages.displayName(translation.offlineTargetLanguage, strings.language)
            OutlinedButton(
                onClick = {
                    if (translation.mlKitEnabled) {
                        viewModel.enableAndDownloadMlKit(
                            request = request,
                            source = state.language,
                            isPassage = state.isPassageSelection,
                        )
                    } else {
                        showMlKitConsentDialog = true
                    }
                },
                enabled = !translation.busy && !translation.downloadingMlKit,
            ) {
                Text(strings.dictionary.enableMlKitAndDownloadLang(dlLabel))
            }
        }
        translation.message?.let { message ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                if ((translation.needsAiSetup || translation.canEnableCloudProviderName != null) && onOpenAiSettings != null) {
                    TextButton(onClick = onOpenAiSettings) { Text(strings.reader.openAiSettings) }
                }
            }
        }
        translation.ai?.let { result ->
            val interp = result.interpretation
            val cacheTag = if (result.fromCache) strings.reader.cacheTag else ""
            val pairBadge = "${SupportedLanguages.compactLabel(translation.detectedSourceLanguage ?: effectiveSource)} → ${SupportedLanguages.compactLabel(translation.aiTargetLanguage)}"
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            strings.dictionary.aiInterpretationHeader(result.providerName, result.model) + cacheTag,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                        ) {
                            Text(
                                text = pairBadge,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    val meta = listOfNotNull(
                        interp.lemma?.takeIf { !it.equals(request.word, ignoreCase = true) }?.let { "($it)" },
                        interp.partOfSpeech?.let { "[${strings.partOfSpeechLabel(it)}]" },
                        interp.ipa,
                    ).joinToString(" · ")
                    if (meta.isNotBlank()) {
                        Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(
                        interp.wordMeaning,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (interp.alternativeMeanings.isNotEmpty()) {
                        Text(
                            strings.dictionary.otherMeaningsInline(interp.alternativeMeanings.joinToString(" · ")),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (interp.synonyms.isNotEmpty()) {
                        Text(
                            strings.dictionary.synonymsPrefix(interp.synonyms.joinToString(", ")),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    interp.sentenceTranslation
                        ?.takeIf { it.trim() != interp.wordMeaning.trim() }
                        ?.let {
                            HorizontalDivider(Modifier.padding(vertical = 2.dp))
                            Text(it, style = MaterialTheme.typography.bodyMedium)
                        }
                    Text(
                        strings.dictionary.contextPrefix(strings.certaintyLabel(interp.certainty), ""),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (translation.webSources.isNotEmpty()) {
                        HorizontalDivider(Modifier.padding(vertical = 2.dp))
                        Text(
                            text = strings.dictionary.webSourcesLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            translation.webSources.forEach { src ->
                                AssistChip(
                                    onClick = { runCatching { uriHandler.openUri(src.url) } },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp),
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = "${src.provider} · ${src.title}",
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                )
                            }
                        }
                    }
                    TextButton(
                        onClick = {
                            dictionary.saveInterpretation(
                                meaning = interp.wordMeaning,
                                sentenceTranslation = interp.sentenceTranslation,
                                provenance = LexicalProvenance.AiGenerated(
                                    result.providerName,
                                    result.model,
                                    result.generatedAt,
                                ),
                                lemma = interp.lemma,
                                ipa = interp.ipa,
                                alternativeMeanings = interp.alternativeMeanings,
                                synonyms = interp.synonyms,
                                targetLanguageOverride = translation.aiTargetLanguage,
                                selectedSenseId = interp.selectedSenseId,
                                sourceLanguageOverride = translation.detectedSourceLanguage,
                            )
                        },
                        enabled = !state.saved && !state.saving,
                    ) {
                        Text(if (state.saved) strings.common.savedWithCheck else strings.dictionary.saveAiInterpretation)
                    }
                }
            }
        }
        translation.offlineText?.let { text ->
            val offlinePairBadge = "${SupportedLanguages.compactLabel(translation.detectedSourceLanguage ?: effectiveSource)} → ${SupportedLanguages.compactLabel(translation.offlineTargetLanguage)}"
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GoogleTranslateAttribution()
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Text(
                                text = offlinePairBadge,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    translation.offlineMeaning?.takeIf { it.trim() != text.trim() }?.let {
                        Text(it, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    }
                    Text(text, style = MaterialTheme.typography.bodyMedium)
                    TextButton(
                        onClick = {
                            dictionary.saveInterpretation(
                                meaning = translation.offlineMeaning ?: text,
                                sentenceTranslation = text,
                                provenance = LexicalProvenance.MachineTranslated("mlkit", "17.0.3"),
                                targetLanguageOverride = translation.offlineTargetLanguage,
                                sourceLanguageOverride = translation.detectedSourceLanguage,
                            )
                        },
                        enabled = !state.saved && !state.saving,
                    ) {
                        Text(strings.dictionary.saveMachineTranslation)
                    }
                }
            }
        }
    }

    if (showTargetPicker) {
        LanguageSelectorDialog(
            title = strings.dictionary.pickTargetLanguage,
            selectedCode = translation.targetLanguagePreference,
            onSelect = { selected ->
                showTargetPicker = false
                viewModel.setTargetLanguage(
                    code = selected,
                    request = request,
                    source = state.language,
                    lookup = state.lookup,
                    isPassage = state.isPassageSelection,
                )
            },
            onDismiss = { showTargetPicker = false },
            allowAuto = true,
            autoOptionTitle = strings.dictionary.langAuto,
            autoOptionSubtitle = strings.reader.languagePickerAutoSubtitle,
            appLanguage = strings.language,
        )
    }

    translation.preview?.let { preview ->
        AlertDialog(
            onDismissRequest = viewModel::dismissPreview,
            title = { Text(strings.dictionary.sendTextDialogTitle) },
            text = {
                Column(
                    Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(strings.dictionary.onlyFollowingDataSent)
                    Text(
                        com.lexpira.core.ai.domain.TranslationPrompt.payload(preview),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Checkbox(
                            checked = rememberConsentChecked,
                            onCheckedChange = { rememberConsentChecked = it },
                        )
                        Text(
                            strings.dictionary.rememberAiConsentLabel,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.confirm(request.documentId, rememberChoice = rememberConsentChecked)
                    },
                ) {
                    Text(strings.dictionary.sendAndTranslate)
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissPreview) { Text(strings.common.cancel) }
            },
        )
    }

    if (showMlKitConsentDialog) {
        AlertDialog(
            onDismissRequest = { showMlKitConsentDialog = false },
            title = { Text(strings.vocabulary.googleToolsDialogTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(strings.vocabulary.googleToolsDialogBody)
                    TextButton(
                        onClick = {
                            runCatching { uriHandler.openUri("https://developers.google.com/ml-kit/terms#privacy") }
                        },
                    ) {
                        Text(strings.vocabulary.googlePrivacyLink)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showMlKitConsentDialog = false
                        viewModel.enableAndDownloadMlKit(
                            request = request,
                            source = state.language,
                            isPassage = state.isPassageSelection,
                        )
                    },
                ) {
                    Text(strings.vocabulary.agreeEnable)
                }
            },
            dismissButton = {
                TextButton(onClick = { showMlKitConsentDialog = false }) {
                    Text(strings.vocabulary.keepDisabled)
                }
            },
        )
    }
}
