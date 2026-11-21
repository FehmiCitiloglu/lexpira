package com.lexpira.feature.learning.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import com.lexpira.core.learning.audio.AndroidPronunciationService
import com.lexpira.core.learning.audio.SpeechOutcome
import com.lexpira.core.learning.domain.CardType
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
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            onClearMessage()
        }
    }

    val keyModifier = Modifier.onPreviewKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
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
                                "Study Session"
                            } else {
                                val done = session.reviewsCompleted
                                val remaining = session.remainingCount
                                "Study · $done reviewed · $remaining left"
                            },
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    actions = {
                        IconButton(onClick = onUndo, enabled = state.canUndo && !state.grading) {
                            Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo last rating")
                        }
                        IconButton(onClick = onToggleHandwriting) {
                            Icon(Icons.Default.Draw, contentDescription = "Toggle S Pen handwriting pad")
                        }
                        IconButton(onClick = onTogglePause, enabled = state.session != null && !state.isComplete) {
                            val paused = state.session?.status == StudySessionStatus.PAUSED
                            Icon(
                                if (paused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                contentDescription = if (paused) "Resume session" else "Pause session",
                            )
                        }
                        IconButton(onClick = onToggleFullscreen) {
                            Icon(Icons.Default.Fullscreen, contentDescription = "Distraction-free mode")
                        }
                        IconButton(onClick = onShowShortcuts) {
                            Icon(Icons.Default.Keyboard, contentDescription = "Keyboard shortcuts")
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
                                text = "${session?.reviewsCompleted ?: 0} reviewed · ${session?.remainingCount ?: 0} left",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row {
                                IconButton(onClick = onToggleHandwriting) {
                                    Icon(Icons.Default.Draw, contentDescription = "Toggle handwriting")
                                }
                                IconButton(onClick = onToggleFullscreen) {
                                    Icon(Icons.Default.FullscreenExit, contentDescription = "Exit fullscreen")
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
                                        text = "How FSRS grading works",
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                    Text(
                                        text = "Choose Again whenever you could not recall the answer. Use Hard only when you remembered it with high effort, Good for normal recall, and Easy for effortless recall.",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                TextButton(onClick = onDismissOnboarding) { Text("Got it") }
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
                                Text("Session Paused", style = MaterialTheme.typography.headlineSmall)
                                Text(
                                    "Your completed reviews are saved. Resume whenever you are ready, or end the session without grading the current card.",
                                    textAlign = TextAlign.Center,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Button(onClick = onTogglePause) { Text("Resume Session") }
                                    OutlinedButton(onClick = onTerminate) { Text("End Session") }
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
                                    label = { Text(LearningFormatters.cardTypeLabel(details.card.cardType)) },
                                )
                                details.deck?.let { deck ->
                                    AssistChip(onClick = {}, label = { Text(deck.title) })
                                }
                                AssistChip(
                                    onClick = {},
                                    label = { Text(LearningFormatters.learningStateLabel(details.schedulingState.learningState)) },
                                )
                                if (rendered.front.ocrUncertaintyWarning) {
                                    AssistChip(onClick = {}, label = { Text("OCR Source — verify text") })
                                }
                            }

                            Text(
                                text = rendered.front.promptLabel,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )

                            Text(
                                text = rendered.front.primaryText,
                                style = MaterialTheme.typography.headlineLarge,
                                modifier = Modifier.semantics { heading() },
                            )

                            rendered.front.ipa?.let { ipa ->
                                Text(
                                    text = ipa,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            rendered.front.secondaryText?.let { sec ->
                                Text(
                                    text = sec,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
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
                                        if (rendered.front.requiresAudioFront) "Play Audio Prompt" else "Pronounce Word",
                                        modifier = Modifier.padding(start = 6.dp),
                                    )
                                }
                                if (details.note.sourceSentence.isNotBlank() && details.note.sourceSentence != details.note.surfaceForm && !rendered.front.requiresAudioFront) {
                                    OutlinedButton(onClick = onSpeakSentence) {
                                        Text("Play Sentence")
                                    }
                                }
                                OutlinedButton(onClick = onRepeatSpeech) {
                                    Icon(Icons.Default.Replay, contentDescription = null)
                                    Text("Repeat", modifier = Modifier.padding(start = 4.dp))
                                }
                                OutlinedButton(onClick = onCycleSpeechRate) {
                                    Text("Speed ${speechRate}x")
                                }
                            }
                            speechFeedback?.let { fb ->
                                Text(
                                    text = fb,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }

                            // Optional typed recall box (for Listening / Cloze / Reverse cards before reveal)
                            if (!state.revealed && (details.card.cardType == CardType.CONTEXTUAL_CLOZE ||
                                    details.card.cardType == CardType.LISTENING_RECOGNITION ||
                                    details.card.cardType == CardType.REVERSE_TRANSLATION)
                            ) {
                                OutlinedTextField(
                                    value = state.typedAnswer,
                                    onValueChange = onTypedAnswerChange,
                                    label = { Text("Optional: type your answer before revealing") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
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
                            Text("Reveal Answer", style = MaterialTheme.typography.titleMedium)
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
                                    text = rendered.back.promptLabel,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = rendered.back.primaryText,
                                    style = MaterialTheme.typography.headlineMedium,
                                )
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
                                                text = "Typed check: ${eval.matchKind.name.replace('_', ' ')}",
                                                style = MaterialTheme.typography.labelLarge,
                                            )
                                            Text(
                                                text = "${eval.matchingRuleExplanation} Choose your honest recall rating below.",
                                                style = MaterialTheme.typography.bodySmall,
                                            )
                                        }
                                    }
                                }
                                if (rendered.back.alternativeMeanings.isNotEmpty()) {
                                    Text(
                                        text = "Alternative meanings: ${rendered.back.alternativeMeanings.joinToString(" · ")}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (rendered.back.synonyms.isNotEmpty()) {
                                    Text(
                                        text = "Synonyms: ${rendered.back.synonyms.joinToString(", ")}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                rendered.back.contextSentence?.takeIf { it.isNotBlank() }?.let { sent ->
                                    HorizontalDivider()
                                    Text(
                                        text = "Source passage: \"$sent\"",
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
                                        text = "Grammar note: $gn",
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
                                                "${state.sourceDocumentTitle ?: "Source PDF"} · Page ${details.note.pageIndex + 1}"
                                            } else {
                                                "Source document unavailable (${state.sourceDocumentTitle ?: "original PDF removed"})"
                                            },
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        TextButton(onClick = onEditNote) { Text("Edit Card") }
                                        TextButton(
                                            onClick = onOpenSource,
                                            enabled = state.sourceDocumentAvailable,
                                        ) {
                                            Icon(Icons.Default.MenuBook, contentDescription = null)
                                            Text("Open Source", modifier = Modifier.padding(start = 4.dp))
                                        }
                                    }
                                }
                            }
                        }

                        // Four FSRS Recall Grade Buttons with live interval previews
                        Text(
                            text = "Rate your recall (FSRS-6)",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            RecallGrade.entries.forEach { grade ->
                                val preview = state.intervalPreviews[grade]
                                val previewText = preview?.let { LearningFormatters.formatInterval(it.intervalMs) } ?: "—"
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
                                            text = LearningFormatters.gradeLabel(grade),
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
            title = { Text("Study Keyboard Shortcuts") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Space / Enter — Reveal answer")
                    Text("1 — Grade: Again (forgot)")
                    Text("2 — Grade: Hard (recalled with effort)")
                    Text("3 — Grade: Good (normal recall)")
                    Text("4 — Grade: Easy (effortless)")
                    Text("U or Ctrl+Z — Undo last rating")
                    Text("R — Pronounce word (offline TTS)")
                    Text("H — Toggle S Pen handwriting pad")
                    Text("F — Toggle distraction-free mode")
                    Text("/ — Show shortcuts")
                }
            },
            confirmButton = {
                TextButton(onClick = onDismissShortcuts) { Text("Close") }
            },
        )
    }
}

@Composable
private fun SessionSummaryPanel(
    state: StudySessionUiState,
    onDone: () -> Unit,
    onUndo: () -> Unit,
) {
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
                text = if (session?.reviewsCompleted == 0) "No Cards Due Right Now" else "Session Complete",
                style = MaterialTheme.typography.headlineMedium,
            )
            if (session != null && session.reviewsCompleted > 0) {
                Text(
                    text = "Completed ${session.reviewsCompleted} review(s) (${session.newCardsSeen} new).",
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = "Again: ${session.againCount} · Hard: ${session.hardCount} · Good: ${session.goodCount} · Easy: ${session.easyCount}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    text = "You have finished all currently due cards for this session. Come back later or try an ungraded Practice mode.",
                    textAlign = TextAlign.Center,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (state.canUndo) {
                    OutlinedButton(onClick = onUndo) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null)
                        Text("Undo Last", modifier = Modifier.padding(start = 6.dp))
                    }
                }
                Button(onClick = onDone) {
                    Icon(Icons.Default.Close, contentDescription = null)
                    Text("Back to Studio", modifier = Modifier.padding(start = 6.dp))
                }
            }
        }
    }
}
