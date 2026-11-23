package com.lexpira.feature.learning.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.lexpira.core.common.i18n.AppStrings
import com.lexpira.core.designsystem.LocalAppStrings
import com.lexpira.core.learning.audio.AndroidPronunciationService
import com.lexpira.core.common.audio.SpeechOutcome
import com.lexpira.core.learning.domain.CardType
import com.lexpira.core.learning.domain.LearningNote
import com.lexpira.core.learning.domain.OcclusionRect
import com.lexpira.core.learning.domain.StudySessionStatus
import com.lexpira.core.learning.scheduler.RecallGrade
import com.lexpira.feature.learning.LearningFormatters
import com.lexpira.feature.learning.StudyHandwritingPad
import com.lexpira.feature.learning.StudySessionUiState
import com.lexpira.feature.learning.StudySessionViewModel

@Composable
fun StudySessionScreen(
    deckId: String? = null,
    resumeExisting: Boolean = true,
    onBack: () -> Unit,
    onOpenSource: (documentId: String, pageIndex: Int, captureId: String) -> Unit,
    onEditNote: (noteId: String) -> Unit,
    viewModel: StudySessionViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    val speech = remember(context) { AndroidPronunciationService(context) }
    DisposableEffect(speech) { onDispose { speech.shutdown() } }

    var speechRate by remember(state.settings.ttsSpeechRate) { mutableFloatStateOf(state.settings.ttsSpeechRate) }
    var speechFeedback by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(deckId, resumeExisting) {
        viewModel.startOrResume(deckId = deckId, resumeExisting = resumeExisting)
    }
    LaunchedEffect(speechRate, state.settings.ttsPreferredVoiceEn, state.settings.ttsPreferredVoiceTr) {
        speech.setSpeechRate(speechRate)
        speech.setPreferredVoice("en", state.settings.ttsPreferredVoiceEn)
        speech.setPreferredVoice("tr", state.settings.ttsPreferredVoiceTr)
    }

    StudySessionContent(
        state = state,
        speechRate = speechRate,
        speechFeedback = speechFeedback,
        onBack = onBack,
        onReveal = viewModel::revealAnswer,
        onGrade = viewModel::grade,
        onUndo = viewModel::undoLastGrade,
        onTogglePause = viewModel::togglePause,
        onTerminate = viewModel::terminateSession,
        onToggleHandwriting = viewModel::toggleHandwritingPad,
        onToggleFullscreen = viewModel::toggleDistractionFreeMode,
        onShowShortcuts = { viewModel.setShowKeyboardShortcuts(true) },
        onDismissShortcuts = { viewModel.setShowKeyboardShortcuts(false) },
        onDismissOnboarding = viewModel::dismissGradingOnboarding,
        onTypedAnswerChange = viewModel::updateTypedAnswer,
        onClearMessage = viewModel::clearMessage,
        onSpeakWord = {
            val note = state.currentCard?.note ?: return@StudySessionContent
            val out = speech.speakWord(note.surfaceForm, note.sourceLanguage)
            speechFeedback = (out as? SpeechOutcome.Unavailable)?.reason
        },
        onSpeakSentence = {
            val note = state.currentCard?.note ?: return@StudySessionContent
            val out = speech.speakSentence(note.sourceSentence, note.sourceLanguage)
            speechFeedback = (out as? SpeechOutcome.Unavailable)?.reason
        },
        onRepeatSpeech = {
            val out = speech.repeatLast()
            speechFeedback = (out as? SpeechOutcome.Unavailable)?.reason
        },
        onCycleSpeechRate = {
            speechRate = when {
                speechRate < 0.85f -> 1.0f
                speechRate < 1.15f -> 1.25f
                else -> 0.75f
            }
        },
        onOpenSource = {
            val note = state.currentCard?.note ?: return@StudySessionContent
            val docId = note.documentId ?: return@StudySessionContent
            onOpenSource(docId, note.pageIndex, note.sourceVocabularyCaptureId ?: note.id)
        },
        onEditNote = {
            state.currentCard?.note?.id?.let(onEditNote)
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun StudySessionContent(
    state: StudySessionUiState,
    speechRate: Float = 1.0f,
    speechFeedback: String? = null,
    onBack: () -> Unit,
    onReveal: () -> Unit,
    onGrade: (RecallGrade) -> Unit,
    onUndo: () -> Unit,
    onTogglePause: () -> Unit,
    onTerminate: () -> Unit,
    onToggleHandwriting: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onShowShortcuts: () -> Unit,
    onDismissShortcuts: () -> Unit,
    onDismissOnboarding: () -> Unit,
    onTypedAnswerChange: (String) -> Unit,
    onClearMessage: () -> Unit,
    onSpeakWord: () -> Unit,
    onSpeakSentence: () -> Unit,
    onRepeatSpeech: () -> Unit,
    onCycleSpeechRate: () -> Unit,
    onOpenSource: () -> Unit,
    onEditNote: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val s = strings.learning.session
    val st = strings.learning.studio
    val snackbar = remember { SnackbarHostState() }
    var isAnswerFieldFocused by remember { mutableStateOf(false) }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            onClearMessage()
        }
    }
    LaunchedEffect(state.revealed, state.currentCard?.card?.id) {
        if (state.revealed) isAnswerFieldFocused = false
    }

    val keyModifier = Modifier.onPreviewKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        // When typing into the answer field, suppress single-key shortcuts so letters/spaces/digits type normally.
        if (isAnswerFieldFocused) {
            return@onPreviewKeyEvent if (event.key == Key.Enter && !state.revealed && state.currentCard != null) {
                onReveal()
                true
            } else {
                false
            }
        }
        when {
            event.isCtrlPressed && event.key == Key.Z -> {
                onUndo(); true
            }
            event.key == Key.Spacebar || event.key == Key.Enter -> {
                if (!state.revealed && state.currentCard != null) {
                    onReveal(); true
                } else {
                    false
                }
            }
            state.revealed && event.key == Key.One -> { onGrade(RecallGrade.AGAIN); true }
            state.revealed && event.key == Key.Two -> { onGrade(RecallGrade.HARD); true }
            state.revealed && event.key == Key.Three -> { onGrade(RecallGrade.GOOD); true }
            state.revealed && event.key == Key.Four -> { onGrade(RecallGrade.EASY); true }
            event.key == Key.U && state.canUndo -> { onUndo(); true }
            event.key == Key.R -> { onSpeakWord(); true }
            event.key == Key.H -> { onToggleHandwriting(); true }
            event.key == Key.F -> { onToggleFullscreen(); true }
            event.key == Key.Slash -> { onShowShortcuts(); true }
            else -> false
        }
    }

    Scaffold(
        modifier = keyModifier,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            if (!state.distractionFreeMode) {
                TopAppBar(
                    title = {
                        val session = state.session
                        Text(
                            if (session == null) {
                                s.studySessionTitle
                            } else {
                                s.studySessionProgressTitle(session.reviewsCompleted, session.remainingCount)
                            },
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = strings.common.back)
                        }
                    },
                    actions = {
                        IconButton(onClick = onUndo, enabled = state.canUndo && !state.grading) {
                            Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = s.undoLastRatingDesc)
                        }
                        IconButton(onClick = onToggleHandwriting) {
                            Icon(Icons.Default.Draw, contentDescription = s.toggleHandwritingDesc)
                        }
                        IconButton(onClick = onTogglePause, enabled = state.session != null && !state.isComplete) {
                            val paused = state.session?.status == StudySessionStatus.PAUSED
                            Icon(
                                if (paused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                contentDescription = if (paused) s.resumeSessionDesc else s.pauseSessionDesc,
                            )
                        }
                        IconButton(onClick = onToggleFullscreen) {
                            Icon(Icons.Default.Fullscreen, contentDescription = s.distractionFreeDesc)
                        }
                        IconButton(onClick = onShowShortcuts) {
                            Icon(Icons.Default.Keyboard, contentDescription = s.keyboardShortcutsDesc)
                        }
                    },
                )
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter,
        ) {
            if (state.loading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            } else if (state.isComplete) {
                SessionSummaryPanel(
                    state = state,
                    onDone = onBack,
                    onUndo = onUndo,
                )
            } else {
                val details = state.currentCard ?: return@Box
                val rendered = state.renderedCard ?: return@Box
                val session = state.session
                val isPaused = session?.status == StudySessionStatus.PAUSED

                Column(
                    modifier = Modifier
                        .widthIn(max = 880.dp)
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (state.distractionFreeMode) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = s.studySessionCompactProgress(
                                    session?.reviewsCompleted ?: 0,
                                    session?.remainingCount ?: 0,
                                ),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row {
                                IconButton(onClick = onToggleHandwriting) {
                                    Icon(Icons.Default.Draw, contentDescription = s.toggleHandwritingDesc)
                                }
                                IconButton(onClick = onToggleFullscreen) {
                                    Icon(Icons.Default.FullscreenExit, contentDescription = s.exitFullscreenDesc)
                                }
                            }
                        }
                    }

                    if (session != null && session.totalCount > 0) {
                        val progress = (session.currentIndex.toFloat() / session.totalCount.toFloat()).coerceIn(0f, 1f)
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    if (state.showGradingOnboarding) {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = s.gradingOnboardingTitle,
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                    Text(
                                        text = s.gradingOnboardingBody,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                TextButton(onClick = onDismissOnboarding) { Text(s.gotItBtn) }
                            }
                        }
                    }

                    if (isPaused) {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(s.sessionPausedTitle, style = MaterialTheme.typography.headlineSmall)
                                Text(
                                    s.sessionPausedBody,
                                    textAlign = TextAlign.Center,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Button(onClick = onTogglePause) { Text(s.resumeSessionBtn) }
                                    OutlinedButton(onClick = onTerminate) { Text(s.endSessionBtn) }
                                }
                            }
                        }
                        return@Column
                    }

                    // Question Card
                    ElevatedCard(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.elevatedCardColors(),
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                AssistChip(
                                    onClick = {},
                                    label = { Text(LearningFormatters.cardTypeLabel(details.card.cardType, strings)) },
                                )
                                details.deck?.let { deck ->
                                    AssistChip(onClick = {}, label = { Text(deck.title) })
                                }
                                AssistChip(
                                    onClick = {},
                                    label = { Text(LearningFormatters.learningStateLabel(details.schedulingState.learningState, strings)) },
                                )
                                if (rendered.front.ocrUncertaintyWarning) {
                                    AssistChip(onClick = {}, label = { Text(s.ocrSourceWarningChip) })
                                }
                            }

                            Text(
                                text = localizedFrontPrompt(details.card.cardType, details.note, rendered.front.activeClozeIndex, strings),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )

                            Text(
                                text = if (rendered.front.requiresAudioFront) {
                                    "${s.playAudioPromptBtn} (${details.note.sourceLanguage.uppercase(strings.locale)})"
                                } else {
                                    rendered.front.primaryText
                                },
                                style = if (details.card.cardType == CardType.MULTI_CLOZE_PASSAGE ||
                                    details.card.cardType == CardType.CONCEPT_QA
                                ) {
                                    MaterialTheme.typography.headlineSmall
                                } else {
                                    MaterialTheme.typography.headlineLarge
                                },
                                modifier = Modifier.semantics { heading() },
                            )

                            // Image Occlusion diagram canvas (front = occluded, back = revealed)
                            if (details.card.cardType == CardType.IMAGE_OCCLUSION_ONE ||
                                details.card.cardType == CardType.IMAGE_OCCLUSION_ALL
                            ) {
                                val face = if (state.revealed) rendered.back else rendered.front
                                ImageOcclusionStudyCanvas(
                                    imageFile = state.currentImageFile,
                                    masks = face.occlusionMasks,
                                    activeTargetKey = face.activeOcclusionTargetId,
                                    hideOthers = face.hideOtherOcclusionMasks,
                                    revealed = state.revealed,
                                    fallbackMessage = strings.learning.ecosystem.imageUnavailableFallback,
                                )
                            }

                            rendered.front.ipa?.let { ipa ->
                                Text(
                                    text = ipa,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            if (!rendered.front.requiresAudioFront) {
                                rendered.front.secondaryText?.let { sec ->
                                    Text(
                                        text = sec,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }

                            rendered.front.contextSentence?.let { ctx ->
                                Surface(
                                    shape = MaterialTheme.shapes.medium,
                                    tonalElevation = 1.dp,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = "\"$ctx\"",
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontStyle = FontStyle.Italic,
                                        modifier = Modifier.padding(14.dp),
                                    )
                                }
                            }

                            // Offline Audio Playback Bar
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                FilledTonalButton(onClick = onSpeakWord) {
                                    Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null)
                                    Text(
                                        if (rendered.front.requiresAudioFront) s.playAudioPromptBtn else s.pronounceWordBtn,
                                        modifier = Modifier.padding(start = 6.dp),
                                    )
                                }
                                if (details.note.sourceSentence.isNotBlank() && details.note.sourceSentence != details.note.surfaceForm && !rendered.front.requiresAudioFront) {
                                    OutlinedButton(onClick = onSpeakSentence) {
                                        Text(s.playSentenceBtn)
                                    }
                                }
                                OutlinedButton(onClick = onRepeatSpeech) {
                                    Icon(Icons.Default.Replay, contentDescription = null)
                                    Text(s.repeatAudioBtn, modifier = Modifier.padding(start = 4.dp))
                                }
                                OutlinedButton(onClick = onCycleSpeechRate) {
                                    Text(s.speechSpeedBtn(speechRate.toString()))
                                }
                            }
                            speechFeedback?.let { fb ->
                                Text(
                                    text = fb,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }

                            // Optional typed recall box (for Listening / Cloze / Reverse / Concept / Formula / Multi-Cloze cards before reveal)
                            if (!state.revealed && (details.card.cardType == CardType.CONTEXTUAL_CLOZE ||
                                    details.card.cardType == CardType.MULTI_CLOZE_PASSAGE ||
                                    details.card.cardType == CardType.LISTENING_RECOGNITION ||
                                    details.card.cardType == CardType.REVERSE_TRANSLATION ||
                                    details.card.cardType == CardType.CONCEPT_QA ||
                                    details.card.cardType == CardType.FORMULA_RECALL)
                            ) {
                                OutlinedTextField(
                                    value = state.typedAnswer,
                                    onValueChange = onTypedAnswerChange,
                                    label = { Text(s.optionalTypedAnswerLabel) },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .onFocusChanged { isAnswerFieldFocused = it.isFocused },
                                )
                            }
                        }
                    }

                    // Ephemeral S Pen Handwriting Pad (local session only!)
                    if (state.showHandwritingPad) {
                        StudyHandwritingPad(
                            resetKey = "${details.card.id}-${session?.reviewsCompleted ?: 0}",
                            initialStylusOnly = state.settings.spenStylusOnlyDefault,
                        )
                    }

                    if (!state.revealed) {
                        Button(
                            onClick = onReveal,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp),
                        ) {
                            Text(st.revealAnswerBtn, style = MaterialTheme.typography.titleMedium)
                        }
                    } else {
                        // Answer Panel
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = localizedBackPrompt(details.card.cardType, details.note, strings),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = rendered.back.primaryText,
                                    style = if (rendered.back.formulaLatex != null) {
                                        MaterialTheme.typography.headlineMedium.copy(fontFamily = FontFamily.Serif)
                                    } else {
                                        MaterialTheme.typography.headlineMedium
                                    },
                                )
                                rendered.back.formulaLatex?.takeIf { it.isNotBlank() && it != rendered.back.primaryText }?.let { rawLatex ->
                                    Surface(
                                        shape = MaterialTheme.shapes.small,
                                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(
                                            text = rawLatex,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(10.dp),
                                        )
                                    }
                                }
                                rendered.back.secondaryText?.let { sec ->
                                    Text(text = sec, style = MaterialTheme.typography.titleMedium)
                                }
                                state.typedEvaluation?.let { eval ->
                                    Surface(
                                        shape = MaterialTheme.shapes.small,
                                        color = if (eval.isDetectedMatch) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surfaceVariant
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp)) {
                                            Text(
                                                text = s.typedCheckLabel(LearningFormatters.matchKindLabel(eval.matchKind, strings)),
                                                style = MaterialTheme.typography.labelLarge,
                                            )
                                            Text(
                                                text = s.typedCheckHint(eval.matchingRuleExplanation),
                                                style = MaterialTheme.typography.bodySmall,
                                            )
                                        }
                                    }
                                }
                                if (rendered.back.alternativeMeanings.isNotEmpty()) {
                                    Text(
                                        text = s.alternativeMeaningsLine(rendered.back.alternativeMeanings.joinToString(" · ")),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (rendered.back.synonyms.isNotEmpty()) {
                                    Text(
                                        text = s.synonymsLine(rendered.back.synonyms.joinToString(", ")),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                rendered.back.contextSentence?.takeIf { it.isNotBlank() }?.let { sent ->
                                    HorizontalDivider()
                                    Text(
                                        text = s.sourcePassageLine(sent),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                                rendered.back.translatedSentence?.takeIf { it.isNotBlank() }?.let { tr ->
                                    Text(
                                        text = tr,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                rendered.back.grammarNote?.takeIf { it.isNotBlank() }?.let { gn ->
                                    Text(
                                        text = s.grammarNoteLine(gn),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }

                                // Source document provenance & safe navigation
                                HorizontalDivider()
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = if (state.sourceDocumentAvailable) {
                                                st.sourceDocPageLabel(
                                                    state.sourceDocumentTitle ?: s.sourcePdfFallback,
                                                    details.note.pageIndex + 1,
                                                )
                                            } else {
                                                st.sourceDocUnavailableLabel(
                                                    state.sourceDocumentTitle ?: s.originalPdfRemovedFallback,
                                                    details.note.pageIndex + 1,
                                                )
                                            },
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        TextButton(onClick = onEditNote) { Text(s.editCardBtn) }
                                        TextButton(
                                            onClick = onOpenSource,
                                            enabled = state.sourceDocumentAvailable,
                                        ) {
                                            Icon(Icons.Default.MenuBook, contentDescription = null)
                                            Text(st.openSourceBtn, modifier = Modifier.padding(start = 4.dp))
                                        }
                                    }
                                }
                            }
                        }

                        // Four FSRS Recall Grade Buttons with live interval previews
                        Text(
                            text = s.rateYourRecallHeading,
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            RecallGrade.entries.forEach { grade ->
                                val preview = state.intervalPreviews[grade]
                                val previewText = preview?.let { LearningFormatters.formatInterval(it.intervalMs, strings) } ?: "—"
                                val colors = when (grade) {
                                    RecallGrade.AGAIN -> ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.errorContainer,
                                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                    )
                                    RecallGrade.HARD -> ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                    )
                                    RecallGrade.GOOD -> ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary,
                                    )
                                    RecallGrade.EASY -> ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                }
                                Button(
                                    onClick = { onGrade(grade) },
                                    enabled = !state.grading,
                                    colors = colors,
                                    contentPadding = PaddingValues(vertical = 14.dp, horizontal = 8.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            text = LearningFormatters.gradeLabel(grade, strings),
                                            style = MaterialTheme.typography.titleMedium,
                                        )
                                        Text(
                                            text = previewText,
                                            style = MaterialTheme.typography.labelMedium,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }

    if (state.showKeyboardShortcuts) {
        AlertDialog(
            onDismissRequest = onDismissShortcuts,
            title = { Text(s.shortcutsDialogTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(s.shortcutReveal)
                    Text(s.shortcutAgain)
                    Text(s.shortcutHard)
                    Text(s.shortcutGood)
                    Text(s.shortcutEasy)
                    Text(s.shortcutUndo)
                    Text(s.shortcutPronounce)
                    Text(s.shortcutHandwriting)
                    Text(s.shortcutFullscreen)
                    Text(s.shortcutHelp)
                }
            },
            confirmButton = {
                TextButton(onClick = onDismissShortcuts) { Text(strings.common.close) }
            },
        )
    }
}

private fun localizedFrontPrompt(
    cardType: CardType,
    note: LearningNote,
    activeClozeIndex: Int?,
    strings: AppStrings,
): String {
    val s = strings.learning.session
    val eco = strings.learning.ecosystem
    return when (cardType) {
        CardType.WORD_RECOGNITION -> s.promptWordRecognitionFront
        CardType.REVERSE_TRANSLATION -> s.promptReverseFront(note.sourceLanguage.uppercase(strings.locale))
        CardType.CONTEXTUAL_CLOZE -> s.promptClozeFront
        CardType.LISTENING_RECOGNITION -> s.promptListeningFront
        CardType.MEANING_DISAMBIGUATION -> s.promptDisambiguationFront(note.surfaceForm)
        CardType.SYNONYM_RECOGNITION -> s.promptSynonymFront
        CardType.CONCEPT_QA -> eco.promptConceptFront
        CardType.MULTI_CLOZE_PASSAGE -> eco.promptMultiClozeFront(activeClozeIndex ?: 1)
        CardType.FORMULA_RECALL -> eco.promptFormulaFront
        CardType.IMAGE_OCCLUSION_ONE -> eco.promptImageOcclusionOneFront
        CardType.IMAGE_OCCLUSION_ALL -> eco.promptImageOcclusionAllFront
    }
}

private fun localizedBackPrompt(
    cardType: CardType,
    note: LearningNote,
    strings: AppStrings,
): String {
    val s = strings.learning.session
    val eco = strings.learning.ecosystem
    return when (cardType) {
        CardType.WORD_RECOGNITION -> s.promptWordRecognitionBack(note.targetLanguage.uppercase(strings.locale))
        CardType.REVERSE_TRANSLATION -> s.promptReverseBack(note.sourceLanguage.uppercase(strings.locale))
        CardType.CONTEXTUAL_CLOZE -> s.promptClozeBack
        CardType.LISTENING_RECOGNITION -> s.promptListeningBack
        CardType.MEANING_DISAMBIGUATION -> s.promptDisambiguationBack
        CardType.SYNONYM_RECOGNITION -> s.promptSynonymBack
        CardType.CONCEPT_QA -> eco.promptConceptBack
        CardType.MULTI_CLOZE_PASSAGE -> eco.promptMultiClozeBack
        CardType.FORMULA_RECALL -> eco.promptFormulaBack
        CardType.IMAGE_OCCLUSION_ONE, CardType.IMAGE_OCCLUSION_ALL -> eco.promptImageOcclusionBack
    }
}

@Composable
internal fun ImageOcclusionStudyCanvas(
    imageFile: java.io.File?,
    masks: List<OcclusionRect>,
    activeTargetKey: String?,
    hideOthers: Boolean,
    revealed: Boolean,
    fallbackMessage: String,
    modifier: Modifier = Modifier,
) {
    val bitmap = remember(imageFile?.absolutePath, imageFile?.lastModified()) {
        imageFile?.takeIf { it.isFile }?.let {
            runCatching { BitmapFactory.decodeFile(it.absolutePath) }.getOrNull()
        }
    }
    if (bitmap == null) {
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = modifier.fillMaxWidth(),
        ) {
            Text(
                text = fallbackMessage,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        }
        return
    }
    val aspect = (bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1).toFloat()).coerceIn(0.4f, 2.5f)
    val activeFill = Color(0xFFE65100)
    val activeStroke = Color(0xFFFFB300)
    val revealedStroke = Color(0xFF2E7D32)
    val otherFill = Color(0xFF455A64)

    Surface(
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 380.dp)
            .aspectRatio(aspect),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize(),
            )
            Canvas(modifier = Modifier.fillMaxSize()) {
                for (mask in masks) {
                    val isTarget = mask.effectiveGroupKey == activeTargetKey
                    val left = (mask.x.coerceIn(0f, 1f)) * size.width
                    val top = (mask.y.coerceIn(0f, 1f)) * size.height
                    val w = (mask.width.coerceIn(0.01f, 1f - mask.x.coerceIn(0f, 0.99f))) * size.width
                    val h = (mask.height.coerceIn(0.01f, 1f - mask.y.coerceIn(0f, 0.99f))) * size.height
                    val topLeft = Offset(left, top)
                    val rectSize = Size(w, h)

                    if (isTarget) {
                        if (!revealed) {
                            drawRect(color = activeFill.copy(alpha = 0.92f), topLeft = topLeft, size = rectSize)
                            drawRect(color = activeStroke, topLeft = topLeft, size = rectSize, style = Stroke(width = 4f))
                        } else {
                            drawRect(color = revealedStroke.copy(alpha = 0.20f), topLeft = topLeft, size = rectSize)
                            drawRect(color = revealedStroke, topLeft = topLeft, size = rectSize, style = Stroke(width = 4f))
                        }
                    } else if (hideOthers) {
                        drawRect(color = otherFill.copy(alpha = 0.88f), topLeft = topLeft, size = rectSize)
                        drawRect(color = Color.White.copy(alpha = 0.5f), topLeft = topLeft, size = rectSize, style = Stroke(width = 2f))
                    } else {
                        // Hide One mode: leave other regions visible with subtle dashed/thin guide outline
                        drawRect(color = otherFill.copy(alpha = 0.25f), topLeft = topLeft, size = rectSize, style = Stroke(width = 1.5f))
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionSummaryPanel(
    state: StudySessionUiState,
    onDone: () -> Unit,
    onUndo: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val s = strings.learning.session
    val session = state.session
    Card(
        modifier = Modifier
            .widthIn(max = 600.dp)
            .padding(24.dp),
    ) {
        Column(
            modifier = Modifier.padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = if (session?.reviewsCompleted == 0) s.noCardsDueTitle else s.sessionCompleteTitle,
                style = MaterialTheme.typography.headlineMedium,
            )
            if (session != null && session.reviewsCompleted > 0) {
                Text(
                    text = s.sessionCompleteStats(session.reviewsCompleted, session.newCardsSeen),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = s.sessionGradesLine(session.againCount, session.hardCount, session.goodCount, session.easyCount),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    text = s.noCardsDueBody,
                    textAlign = TextAlign.Center,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (state.canUndo) {
                    OutlinedButton(onClick = onUndo) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null)
                        Text(s.undoLastBtn, modifier = Modifier.padding(start = 6.dp))
                    }
                }
                Button(onClick = onDone) {
                    Icon(Icons.Default.Close, contentDescription = null)
                    Text(s.backToStudioBtn, modifier = Modifier.padding(start = 6.dp))
                }
            }
        }
    }
}
