package com.lexpira.feature.learning.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Quiz
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Today
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.lexpira.core.designsystem.LocalAppStrings
import com.lexpira.core.dictionary.domain.AcademicDomain
import com.lexpira.core.dictionary.domain.VocabularyCapture
import com.lexpira.core.learning.audio.AndroidPronunciationService
import com.lexpira.core.common.audio.SpeechOutcome
import com.lexpira.core.learning.domain.DeckSummary
import com.lexpira.core.learning.domain.LearningDeck
import com.lexpira.core.learning.domain.LearningNote
import com.lexpira.core.learning.domain.LearningNoteKind
import com.lexpira.core.learning.domain.LearningStatusFilter
import com.lexpira.core.learning.domain.PracticeMode
import com.lexpira.core.learning.scheduler.LearningState
import com.lexpira.core.learning.scheduler.RecallGrade
import com.lexpira.core.learning.scheduler.SchedulerPreset
import com.lexpira.feature.learning.LearningFormatters
import com.lexpira.feature.learning.PracticeSessionUiState
import com.lexpira.feature.learning.StudioTab
import com.lexpira.feature.learning.StudyHandwritingPad
import com.lexpira.feature.learning.VocabularyStudioUiState
import com.lexpira.feature.learning.VocabularyStudioViewModel

@Composable
fun VocabularyStudioScreen(
    onBack: () -> Unit,
    onStartReview: (deckId: String?, resumeExisting: Boolean) -> Unit,
    onEditNote: (noteId: String) -> Unit,
    onOpenSettingsAndExport: () -> Unit,
    onOpenDictionaryPacks: () -> Unit,
    onOpenSource: (documentId: String, pageIndex: Int, captureId: String) -> Unit,
    onCreateManualCard: () -> Unit = {},
    onOpenOptimizer: () -> Unit = {},
    viewModel: VocabularyStudioViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val filteredNotes = remember(
        state.notes,
        state.cards,
        state.schedulingStates,
        state.searchQuery,
        state.filterDeckId,
        state.filterDocumentId,
        state.filterLanguagePair,
        state.filterStatus,
        state.filterDomain,
        state.filterTag,
    ) {
        viewModel.filteredNotes()
    }

    val context = LocalContext.current
    val speech = remember(context) { AndroidPronunciationService(context) }
    DisposableEffect(speech) { onDispose { speech.shutdown() } }
    var speechError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(
        state.settings.ttsSpeechRate,
        state.settings.ttsPreferredVoiceEn,
        state.settings.ttsPreferredVoiceTr,
    ) {
        speech.setSpeechRate(state.settings.ttsSpeechRate)
        speech.setPreferredVoice("en", state.settings.ttsPreferredVoiceEn)
        speech.setPreferredVoice("tr", state.settings.ttsPreferredVoiceTr)
    }

    VocabularyStudioContent(
        state = state,
        filteredNotes = filteredNotes,
        speechError = speechError,
        onBack = onBack,
        onSelectTab = viewModel::selectTab,
        onStartReview = onStartReview,
        onEditNote = onEditNote,
        onOpenSettingsAndExport = onOpenSettingsAndExport,
        onOpenDictionaryPacks = onOpenDictionaryPacks,
        onOpenSource = onOpenSource,
        onConvertCapture = { viewModel.convertCapture(it) },
        onConvertAllCaptures = { viewModel.convertAllPendingCaptures() },
        onSearchQuery = viewModel::updateSearchQuery,
        onFilterDeck = viewModel::setDeckFilter,
        onFilterDocument = viewModel::setDocumentFilter,
        onFilterStatus = viewModel::setStatusFilter,
        onClearFilters = viewModel::clearAllFilters,
        onCreateDeck = { title, desc -> viewModel.createDeck(title, desc) },
        onRenameDeck = viewModel::renameDeck,
        onDeleteDeck = viewModel::deleteDeckPreservingNotes,
        onDeleteNote = viewModel::deleteNote,
        onSpeak = { text, lang ->
            val out = speech.speakWord(text, lang)
            speechError = (out as? SpeechOutcome.Unavailable)?.reason
        },
        onStartPractice = { mode -> viewModel.startPractice(mode) },
        onPracticeTypedChange = viewModel::updatePracticeTypedResponse,
        onPracticeCheckTyped = viewModel::checkPracticeTypedAnswer,
        onPracticeSelectChoice = viewModel::selectPracticeChoice,
        onPracticeReveal = viewModel::revealPracticeAnswer,
        onPracticeSelfConfirm = viewModel::confirmPracticeSelfResult,
        onPracticeNext = viewModel::nextPracticeQuestion,
        onPracticeExit = viewModel::exitPractice,
        onClearMessage = viewModel::clearMessage,
        onFilterLanguagePair = viewModel::setLanguagePairFilter,
        onFilterDomain = viewModel::setDomainFilter,
        onFilterTag = viewModel::setTagFilter,
        onToggleArchiveDeck = viewModel::toggleArchiveDeck,
        onCreateDeckWithDomain = { title, desc, domain -> viewModel.createDeck(title, desc, domain) },
        onCreateManualCard = onCreateManualCard,
        onOpenOptimizer = onOpenOptimizer,
        onAssignPresetToDeck = viewModel::assignPresetToDeck,
        onSyncIncrementalReading = viewModel::syncIncrementalReading,
        onAddIncrementalPassage = viewModel::addIncrementalPassage,
        onReviewIncrementalItem = viewModel::reviewIncrementalItem,
        onUpdateIncrementalPriority = viewModel::updateIncrementalPriority,
        onExtractIncrementalSubQuote = viewModel::extractIncrementalSubQuote,
        onConvertIncrementalToCard = viewModel::convertIncrementalToCard,
        onMarkIncrementalDone = viewModel::markIncrementalDone,
        onReopenIncrementalItem = viewModel::reopenIncrementalItem,
        onDeleteIncrementalItem = viewModel::deleteIncrementalItem,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VocabularyStudioContent(
    state: VocabularyStudioUiState,
    filteredNotes: List<LearningNote>,
    speechError: String? = null,
    onBack: () -> Unit,
    onSelectTab: (StudioTab) -> Unit,
    onStartReview: (deckId: String?, resumeExisting: Boolean) -> Unit,
    onEditNote: (noteId: String) -> Unit,
    onOpenSettingsAndExport: () -> Unit,
    onOpenDictionaryPacks: () -> Unit,
    onOpenSource: (documentId: String, pageIndex: Int, captureId: String) -> Unit,
    onConvertCapture: (VocabularyCapture) -> Unit,
    onConvertAllCaptures: () -> Unit,
    onSearchQuery: (String) -> Unit,
    onFilterDeck: (String?) -> Unit,
    onFilterDocument: (String?) -> Unit,
    onFilterStatus: (LearningStatusFilter) -> Unit,
    onClearFilters: () -> Unit,
    onCreateDeck: (title: String, description: String) -> Unit,
    onRenameDeck: (LearningDeck, String) -> Unit,
    onDeleteDeck: (String) -> Unit,
    onDeleteNote: (String) -> Unit,
    onSpeak: (text: String, language: String) -> Unit,
    onStartPractice: (PracticeMode) -> Unit,
    onPracticeTypedChange: (String) -> Unit,
    onPracticeCheckTyped: () -> Unit,
    onPracticeSelectChoice: (String) -> Unit,
    onPracticeReveal: () -> Unit,
    onPracticeSelfConfirm: (Boolean) -> Unit,
    onPracticeNext: () -> Unit,
    onPracticeExit: () -> Unit,
    onClearMessage: () -> Unit,
    onFilterLanguagePair: (String?) -> Unit = {},
    onFilterDomain: (AcademicDomain?) -> Unit = {},
    onFilterTag: (String?) -> Unit = {},
    onToggleArchiveDeck: (LearningDeck) -> Unit = {},
    onCreateDeckWithDomain: ((title: String, description: String, domain: AcademicDomain?) -> Unit)? = null,
    onCreateManualCard: () -> Unit = {},
    onOpenOptimizer: () -> Unit = {},
    onAssignPresetToDeck: (deckId: String, presetId: String, replayHistory: Boolean) -> Unit = { _, _, _ -> },
    onSyncIncrementalReading: () -> Unit = {},
    onAddIncrementalPassage: (title: String, excerpt: String, priority: Int) -> Unit = { _, _, _ -> },
    onReviewIncrementalItem: (itemId: String, grade: RecallGrade) -> Unit = { _, _ -> },
    onUpdateIncrementalPriority: (itemId: String, priority: Int) -> Unit = { _, _ -> },
    onExtractIncrementalSubQuote: (parentId: String, subQuote: String, markParentExtracted: Boolean) -> Unit = { _, _, _ -> },
    onConvertIncrementalToCard: (
        itemId: String,
        front: String,
        back: String,
        kind: LearningNoteKind,
        deckId: String?,
        markDone: Boolean,
    ) -> Unit = { _, _, _, _, _, _ -> },
    onMarkIncrementalDone: (String) -> Unit = {},
    onReopenIncrementalItem: (String) -> Unit = {},
    onDeleteIncrementalItem: (String) -> Unit = {},
) {
    val strings = LocalAppStrings.current
    val st = strings.learning.studio
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            onClearMessage()
        }
    }

    val navItems = listOf(
        Triple(StudioTab.TODAY, st.tabToday, Icons.Default.Today),
        Triple(StudioTab.MY_VOCABULARY, st.tabMyVocabulary, Icons.AutoMirrored.Filled.LibraryBooks),
        Triple(StudioTab.DECKS, st.tabDecks, Icons.Default.Folder),
        Triple(StudioTab.INCREMENTAL_READING, strings.learning.ecosystem.tabIncrementalReading, Icons.Default.AutoStories),
        Triple(StudioTab.PRACTICE, st.tabPractice, Icons.Default.Quiz),
        Triple(StudioTab.INSIGHTS, st.tabInsights, Icons.Default.Analytics),
    )

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isTabletWide = maxWidth >= 840.dp

        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            floatingActionButton = {
                if (state.selectedTab in setOf(StudioTab.TODAY, StudioTab.MY_VOCABULARY, StudioTab.DECKS)) {
                    ExtendedFloatingActionButton(
                        onClick = onCreateManualCard,
                        icon = { Icon(Icons.Default.Add, contentDescription = null) },
                        text = { Text(strings.learning.ecosystem.newCardFabLabel) },
                    )
                }
            },
            topBar = {
                TopAppBar(
                    title = { Text(st.studioTitle) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = strings.common.back)
                        }
                    },
                    actions = {
                        TextButton(onClick = onOpenDictionaryPacks) {
                            Icon(Icons.Default.Translate, contentDescription = null)
                            Text(st.packsAndToolsBtn, modifier = Modifier.padding(start = 4.dp))
                        }
                        IconButton(onClick = onOpenSettingsAndExport) {
                            Icon(Icons.Default.Settings, contentDescription = st.settingsAndExportDesc)
                        }
                    },
                )
            },
            bottomBar = {
                if (!isTabletWide) {
                    NavigationBar {
                        navItems.forEach { (tab, label, icon) ->
                            NavigationBarItem(
                                selected = state.selectedTab == tab,
                                onClick = { onSelectTab(tab) },
                                icon = { Icon(icon, contentDescription = label) },
                                label = { Text(label) },
                            )
                        }
                    }
                }
            },
        ) { padding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            ) {
                if (isTabletWide) {
                    NavigationRail(modifier = Modifier.fillMaxHeight()) {
                        Spacer(Modifier.height(12.dp))
                        navItems.forEach { (tab, label, icon) ->
                            NavigationRailItem(
                                selected = state.selectedTab == tab,
                                onClick = { onSelectTab(tab) },
                                icon = { Icon(icon, contentDescription = label) },
                                label = { Text(label) },
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    when (state.selectedTab) {
                        StudioTab.TODAY -> TodayTab(
                            state = state,
                            onStartReview = onStartReview,
                            onConvertCapture = onConvertCapture,
                            onConvertAllCaptures = onConvertAllCaptures,
                            onOpenPractice = { onSelectTab(StudioTab.PRACTICE) },
                            onOpenSettings = onOpenSettingsAndExport,
                        )
                        StudioTab.MY_VOCABULARY -> MyVocabularyTab(
                            state = state,
                            notes = filteredNotes,
                            speechError = speechError,
                            onSearchQuery = onSearchQuery,
                            onFilterDeck = onFilterDeck,
                            onFilterDocument = onFilterDocument,
                            onFilterLanguagePair = onFilterLanguagePair,
                            onFilterDomain = onFilterDomain,
                            onFilterTag = onFilterTag,
                            onFilterStatus = onFilterStatus,
                            onClearFilters = onClearFilters,
                            onConvertCapture = onConvertCapture,
                            onEditNote = onEditNote,
                            onDeleteNote = onDeleteNote,
                            onSpeak = onSpeak,
                            onOpenSource = onOpenSource,
                        )
                        StudioTab.DECKS -> DecksTab(
                            summaries = state.deckSummaries,
                            presets = state.presets,
                            onReviewDeck = { deckId -> onStartReview(deckId, false) },
                            onCreateDeck = { title, desc, domain ->
                                if (onCreateDeckWithDomain != null) {
                                    onCreateDeckWithDomain(title, desc, domain)
                                } else {
                                    onCreateDeck(title, desc)
                                }
                            },
                            onRenameDeck = onRenameDeck,
                            onToggleArchiveDeck = onToggleArchiveDeck,
                            onDeleteDeck = onDeleteDeck,
                            onAssignPreset = onAssignPresetToDeck,
                        )
                        StudioTab.INCREMENTAL_READING -> IncrementalReadingTab(
                            items = state.incrementalReadingItems,
                            decks = state.decks,
                            nowMillis = state.nowMillis,
                            onSyncResearchNotes = onSyncIncrementalReading,
                            onAddPassage = onAddIncrementalPassage,
                            onReviewItem = onReviewIncrementalItem,
                            onUpdatePriority = onUpdateIncrementalPriority,
                            onExtractSubQuote = onExtractIncrementalSubQuote,
                            onConvertToCard = onConvertIncrementalToCard,
                            onMarkDone = onMarkIncrementalDone,
                            onReopen = onReopenIncrementalItem,
                            onDelete = onDeleteIncrementalItem,
                            onOpenSource = onOpenSource,
                        )
                        StudioTab.PRACTICE -> PracticeTab(
                            practice = state.practice,
                            styluOnlyDefault = state.settings.spenStylusOnlyDefault,
                            onStartPractice = onStartPractice,
                            onTypedChange = onPracticeTypedChange,
                            onCheckTyped = onPracticeCheckTyped,
                            onSelectChoice = onPracticeSelectChoice,
                            onReveal = onPracticeReveal,
                            onSelfConfirm = onPracticeSelfConfirm,
                            onNext = onPracticeNext,
                            onExit = onPracticeExit,
                            onSpeak = onSpeak,
                        )
                        StudioTab.INSIGHTS -> InsightsTab(
                            state = state,
                            onOpenOptimizer = onOpenOptimizer,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TodayTab(
    state: VocabularyStudioUiState,
    onStartReview: (deckId: String?, resumeExisting: Boolean) -> Unit,
    onConvertCapture: (VocabularyCapture) -> Unit,
    onConvertAllCaptures: () -> Unit,
    onOpenPractice: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val st = strings.learning.studio
    val analytics = state.analytics
    val dueNow = (analytics?.learningCardsCount ?: 0) +
        (analytics?.dueReviewCardsCount ?: 0) +
        (analytics?.relearningCardsCount ?: 0)
    val newAvailable = analytics?.newCardsCount ?: 0
    val suggestedTotal = (dueNow + newAvailable.coerceAtMost(20)).coerceAtMost(35)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (state.loading || state.busy) {
            item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
        }

        // Hero Today Review Card
        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(st.todayPlanTitle, style = MaterialTheme.typography.headlineMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetricPill(st.metricDueForReview, "$dueNow")
                        MetricPill(st.metricNewAvailable, "$newAvailable")
                        MetricPill(st.metricReviewedToday, "${analytics?.reviewsToday ?: 0}")
                        MetricPill(st.metricSuggestedSession, st.cardsCountValue(suggestedTotal))
                    }

                    Text(
                        text = if (dueNow > 0 || newAvailable > 0) st.fsrsReadyMessage else st.fsrsCaughtUpMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (state.openSession != null && state.openSession.remainingCount > 0) {
                            Button(onClick = { onStartReview(state.openSession.deckId, true) }) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null)
                                Text(
                                    st.resumeSessionLeft(state.openSession.remainingCount),
                                    modifier = Modifier.padding(start = 6.dp),
                                )
                            }
                        }
                        Button(
                            onClick = { onStartReview(null, false) },
                            enabled = dueNow > 0 || newAvailable > 0,
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Text(st.startReviewBtn, modifier = Modifier.padding(start = 6.dp))
                        }
                        FilledTonalButton(onClick = onOpenPractice, enabled = state.notes.isNotEmpty()) {
                            Text(st.ungradedPracticeBtn)
                        }
                        OutlinedButton(onClick = onOpenSettings) {
                            Text(st.fsrsAndAnkiExportBtn)
                        }
                    }
                }
            }
        }

        // Unmigrated Phase 4 Vocabulary Captures ready to convert into study cards
        if (state.unmigratedCaptures.isNotEmpty()) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = st.savedPdfWordsReadyTitle(state.unmigratedCaptures.size),
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    text = st.savedPdfWordsReadySubtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Button(onClick = onConvertAllCaptures) {
                                Text(st.convertAllBtn)
                            }
                        }
                        HorizontalDivider()
                        state.unmigratedCaptures.take(6).forEach { cap ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("${cap.surfaceForm} — ${cap.contextualMeaning}", style = MaterialTheme.typography.bodyLarge)
                                    Text(
                                        text = "\"${cap.sourceSentence.take(90)}\"",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                OutlinedButton(onClick = { onConvertCapture(cap) }) {
                                    Text(st.createStudyCardsBtn)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Quick Decks Overview
        if (state.deckSummaries.isNotEmpty()) {
            item {
                Text(st.tabDecks, style = MaterialTheme.typography.titleLarge)
            }
            items(state.deckSummaries.filterNot { it.deck.archived }, key = { "today-deck-${it.deck.id}" }) { summary ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(summary.deck.title, style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = st.deckSummaryStats(summary.dueNowCount, summary.newCards, summary.totalCards),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        FilledTonalButton(
                            onClick = { onStartReview(summary.deck.id, false) },
                            enabled = summary.dueNowCount > 0 || summary.newCards > 0,
                        ) {
                            Text(st.studyDeckBtn)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MyVocabularyTab(
    state: VocabularyStudioUiState,
    notes: List<LearningNote>,
    speechError: String?,
    onSearchQuery: (String) -> Unit,
    onFilterDeck: (String?) -> Unit,
    onFilterDocument: (String?) -> Unit,
    onFilterLanguagePair: (String?) -> Unit,
    onFilterDomain: (AcademicDomain?) -> Unit,
    onFilterTag: (String?) -> Unit,
    onFilterStatus: (LearningStatusFilter) -> Unit,
    onClearFilters: () -> Unit,
    onConvertCapture: (VocabularyCapture) -> Unit,
    onEditNote: (String) -> Unit,
    onDeleteNote: (String) -> Unit,
    onSpeak: (String, String) -> Unit,
    onOpenSource: (String, Int, String) -> Unit,
) {
    val strings = LocalAppStrings.current
    val st = strings.learning.studio
    val cardsByNote = remember(state.cards) { state.cards.groupBy { it.learningNoteId } }
    var deletingNote by remember { mutableStateOf<LearningNote?>(null) }

    val documentOptions = remember(state.notes, state.documents) {
        state.notes.mapNotNull { note ->
            val docId = note.documentId ?: return@mapNotNull null
            val title = state.documents[docId]?.title ?: note.documentTitleSnapshot ?: docId
            docId to title
        }.distinctBy { it.first }.sortedBy { it.second.lowercase(strings.locale) }
    }
    val languagePairOptions = remember(state.notes) {
        state.notes.map { "${it.sourceLanguage}-${it.targetLanguage}" }.distinct().sorted()
    }
    val domainOptions = remember(state.notes) {
        state.notes.mapNotNull { it.academicDomain }.distinct().sortedBy { it.ordinal }
    }
    val tagOptions = remember(state.notes, state.unifiedTags) {
        (state.unifiedTags + state.notes.flatMap { it.tags }).distinct().sorted()
    }
    val hasActiveFilter = state.filterDeckId != null ||
        state.filterDocumentId != null ||
        state.filterLanguagePair != null ||
        state.filterDomain != null ||
        state.filterTag != null ||
        state.filterStatus != LearningStatusFilter.ALL ||
        state.searchQuery.isNotBlank()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = onSearchQuery,
                label = { Text(st.searchVocabLabel) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                LearningStatusFilter.entries.forEach { status ->
                    FilterChip(
                        selected = state.filterStatus == status,
                        onClick = { onFilterStatus(status) },
                        label = { Text(LearningFormatters.statusFilterLabel(status, strings)) },
                    )
                }
                if (hasActiveFilter) {
                    TextButton(onClick = onClearFilters) { Text(st.resetFiltersBtn) }
                }
            }

            if (state.decks.size > 1) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = state.filterDeckId == null,
                        onClick = { onFilterDeck(null) },
                        label = { Text(st.allDecksChip) },
                    )
                    state.decks.filterNot { it.archived }.forEach { deck ->
                        FilterChip(
                            selected = state.filterDeckId == deck.id,
                            onClick = { onFilterDeck(deck.id) },
                            label = { Text(deck.title) },
                        )
                    }
                }
            }

            // Document filter
            if (documentOptions.isNotEmpty()) {
                Text(st.filterDocumentLabel, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilterChip(
                        selected = state.filterDocumentId == null,
                        onClick = { onFilterDocument(null) },
                        label = { Text(st.allDocumentsChip) },
                    )
                    documentOptions.forEach { (docId, title) ->
                        FilterChip(
                            selected = state.filterDocumentId == docId,
                            onClick = { onFilterDocument(if (state.filterDocumentId == docId) null else docId) },
                            label = { Text(title.take(36)) },
                        )
                    }
                }
            }

            // Language pair filter
            if (languagePairOptions.size > 1 || state.filterLanguagePair != null) {
                Text(st.filterLanguagePairLabel, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilterChip(
                        selected = state.filterLanguagePair == null,
                        onClick = { onFilterLanguagePair(null) },
                        label = { Text(st.allLanguagesChip) },
                    )
                    languagePairOptions.forEach { pair ->
                        val parts = pair.split("-")
                        val displayPair = if (parts.size == 2) {
                            "${parts[0].uppercase(strings.locale)} → ${parts[1].uppercase(strings.locale)}"
                        } else {
                            pair.uppercase(strings.locale)
                        }
                        FilterChip(
                            selected = state.filterLanguagePair == pair,
                            onClick = { onFilterLanguagePair(if (state.filterLanguagePair == pair) null else pair) },
                            label = { Text(displayPair) },
                        )
                    }
                }
            }

            // Academic domain filter
            if (domainOptions.isNotEmpty() || state.filterDomain != null) {
                Text(st.filterDomainLabel, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilterChip(
                        selected = state.filterDomain == null,
                        onClick = { onFilterDomain(null) },
                        label = { Text(st.allDomainsChip) },
                    )
                    domainOptions.forEach { domain ->
                        FilterChip(
                            selected = state.filterDomain == domain,
                            onClick = { onFilterDomain(if (state.filterDomain == domain) null else domain) },
                            label = { Text(strings.academicDomainLabel(domain.name)) },
                        )
                    }
                }
            }

            // Tag filter
            if (tagOptions.isNotEmpty() || state.filterTag != null) {
                Text(st.filterTagLabel, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilterChip(
                        selected = state.filterTag == null,
                        onClick = { onFilterTag(null) },
                        label = { Text(st.allTagsChip) },
                    )
                    tagOptions.forEach { tag ->
                        FilterChip(
                            selected = state.filterTag == tag,
                            onClick = { onFilterTag(if (state.filterTag == tag) null else tag) },
                            label = { Text("#$tag") },
                        )
                    }
                }
            }

            speechError?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }

        if (state.unmigratedCaptures.isNotEmpty()) {
            items(state.unmigratedCaptures, key = { "unmigrated-${it.id}" }) { cap ->
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${cap.surfaceForm} — ${cap.contextualMeaning}", style = MaterialTheme.typography.titleSmall)
                            Text(st.unmigratedCaptureHint, style = MaterialTheme.typography.labelSmall)
                        }
                        Button(onClick = { onConvertCapture(cap) }) { Text(st.convertToCardsBtn) }
                    }
                }
            }
        }

        if (notes.isEmpty() && state.unmigratedCaptures.isEmpty()) {
            item {
                Text(
                    text = st.noMatchingVocab,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(top = 16.dp),
                )
            }
        }

        items(notes, key = { "note-${it.id}" }) { note ->
            val noteCards = cardsByNote[note.id].orEmpty()
            val states = noteCards.mapNotNull { state.schedulingStates[it.id] }
            val nextDue = states.minOfOrNull { it.dueAtMillis }
            val lastReviewed = states.mapNotNull { it.lastReviewAtMillis }.maxOrNull()
            val primaryState = states.firstOrNull()?.learningState ?: LearningState.NEW
            val doc = note.documentId?.let { state.documents[it] }
            val docAvailable = doc != null && !doc.accessRevoked

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(note.surfaceForm, style = MaterialTheme.typography.titleLarge)
                            Text(
                                text = "${note.sourceLanguage.uppercase(strings.locale)} → ${note.targetLanguage.uppercase(strings.locale)}" +
                                    (note.pronunciationMetadata.ipa?.let { " · $it" } ?: "") +
                                    " · ${st.cardsCountBadge(noteCards.size)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Row {
                            IconButton(onClick = { onSpeak(note.surfaceForm, note.sourceLanguage) }) {
                                Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = st.pronounceWordDesc(note.surfaceForm))
                            }
                            IconButton(onClick = { onEditNote(note.id) }) {
                                Icon(Icons.Default.Edit, contentDescription = st.editWordDesc(note.surfaceForm))
                            }
                            IconButton(onClick = { deletingNote = note }) {
                                Icon(Icons.Default.Delete, contentDescription = st.deleteWordDesc(note.surfaceForm))
                            }
                        }
                    }

                    Text(note.contextualMeaning, style = MaterialTheme.typography.titleMedium)

                    if (note.sourceSentence.isNotBlank() && note.sourceSentence != note.surfaceForm) {
                        Text(
                            text = "\"${note.sourceSentence}\"",
                            style = MaterialTheme.typography.bodyMedium,
                            fontStyle = FontStyle.Italic,
                        )
                    }

                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        AssistChip(onClick = {}, label = { Text(LearningFormatters.learningStateLabel(primaryState, strings)) })
                        AssistChip(
                            onClick = {},
                            label = { Text(st.lastReviewedChip(LearningFormatters.formatDate(lastReviewed, strings = strings))) },
                        )
                        nextDue?.let { due ->
                            AssistChip(
                                onClick = {},
                                label = { Text(st.nextDueChip(LearningFormatters.formatDueSummary(due, state.nowMillis, primaryState, strings))) },
                            )
                        }
                        note.partOfSpeech?.let { pos ->
                            AssistChip(onClick = {}, label = { Text(strings.partOfSpeechLabel(pos.name)) })
                        }
                        note.academicDomain?.let { dom ->
                            AssistChip(
                                onClick = { onFilterDomain(if (state.filterDomain == dom) null else dom) },
                                label = { Text(strings.academicDomainLabel(dom.name)) },
                            )
                        }
                        note.tags.take(4).forEach { tag ->
                            AssistChip(
                                onClick = { onFilterTag(if (state.filterTag == tag) null else tag) },
                                label = { Text("#$tag") },
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (docAvailable) {
                                st.sourceDocPageLabel(doc.title, note.pageIndex + 1)
                            } else if (note.documentId != null) {
                                st.sourceDocUnavailableLabel(
                                    note.documentTitleSnapshot ?: st.sourceDocRemovedFallback,
                                    note.pageIndex + 1,
                                )
                            } else {
                                st.manualOrImportedNote
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        if (note.documentId != null) {
                            TextButton(
                                onClick = {
                                    onOpenSource(
                                        note.documentId!!,
                                        note.pageIndex,
                                        note.sourceVocabularyCaptureId ?: note.id,
                                    )
                                },
                                enabled = docAvailable,
                            ) {
                                Icon(Icons.Default.MenuBook, contentDescription = null)
                                Text(st.openSourceBtn, modifier = Modifier.padding(start = 4.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    deletingNote?.let { note ->
        AlertDialog(
            onDismissRequest = { deletingNote = null },
            title = { Text(st.deleteNoteDialogTitle) },
            text = { Text(st.deleteNoteDialogBody(note.surfaceForm)) },
            confirmButton = {
                TextButton(onClick = { onDeleteNote(note.id); deletingNote = null }) { Text(strings.common.delete) }
            },
            dismissButton = { TextButton(onClick = { deletingNote = null }) { Text(strings.common.cancel) } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DecksTab(
    summaries: List<DeckSummary>,
    presets: List<SchedulerPreset>,
    onReviewDeck: (String) -> Unit,
    onCreateDeck: (String, String, AcademicDomain?) -> Unit,
    onRenameDeck: (LearningDeck, String) -> Unit,
    onToggleArchiveDeck: (LearningDeck) -> Unit,
    onDeleteDeck: (String) -> Unit,
    onAssignPreset: (deckId: String, presetId: String, replayHistory: Boolean) -> Unit,
) {
    val strings = LocalAppStrings.current
    val st = strings.learning.studio
    val eco = strings.learning.ecosystem
    val presetNameById = remember(presets) { presets.associate { it.id to it.name } }
    var showCreate by remember { mutableStateOf(false) }
    var newTitle by remember { mutableStateOf("") }
    var newDesc by remember { mutableStateOf("") }
    var newDomain by remember { mutableStateOf<AcademicDomain?>(null) }
    var renaming by remember { mutableStateOf<LearningDeck?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf<LearningDeck?>(null) }
    var assigningPresetDeck by remember { mutableStateOf<LearningDeck?>(null) }
    var chosenPresetId by remember { mutableStateOf<String?>(null) }
    var replayHistory by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(st.studyDecksTitle(summaries.size), style = MaterialTheme.typography.headlineSmall)
                Button(onClick = { showCreate = true }) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Text(st.newDeckBtn, modifier = Modifier.padding(start = 6.dp))
                }
            }
        }

        items(summaries, key = { it.deck.id }) { summary ->
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(summary.deck.title, style = MaterialTheme.typography.titleLarge)
                            if (summary.deck.description.isNotBlank()) {
                                Text(summary.deck.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Button(
                            onClick = { onReviewDeck(summary.deck.id) },
                            enabled = !summary.deck.archived && (summary.dueNowCount > 0 || summary.newCards > 0),
                        ) {
                            Text(st.reviewBtn)
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        AssistChip(onClick = {}, label = { Text(st.deckCardsChip(summary.totalCards)) })
                        AssistChip(onClick = {}, label = { Text(st.deckDueChip(summary.dueNowCount)) })
                        AssistChip(onClick = {}, label = { Text(st.deckNewChip(summary.newCards)) })
                        if (summary.suspendedCards > 0) {
                            AssistChip(onClick = {}, label = { Text(st.deckSuspendedChip(summary.suspendedCards)) })
                        }
                        summary.deck.academicDomain?.let { dom ->
                            AssistChip(onClick = {}, label = { Text(strings.academicDomainLabel(dom.name)) })
                        }
                        if (summary.deck.archived) {
                            AssistChip(onClick = {}, label = { Text(st.deckArchivedChip) })
                        }
                        presetNameById[summary.deck.schedulerPresetId]?.let { presetLabel ->
                            AssistChip(
                                onClick = {
                                    assigningPresetDeck = summary.deck
                                    chosenPresetId = summary.deck.schedulerPresetId
                                    replayHistory = false
                                },
                                label = { Text(eco.presetBadge(presetLabel)) },
                            )
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (presets.isNotEmpty()) {
                            TextButton(
                                onClick = {
                                    assigningPresetDeck = summary.deck
                                    chosenPresetId = summary.deck.schedulerPresetId
                                    replayHistory = false
                                },
                            ) {
                                Text(eco.assignPresetBtn)
                            }
                        }
                        if (!summary.deck.isDefault) {
                            TextButton(onClick = { renaming = summary.deck; renameText = summary.deck.title }) {
                                Text(st.renameDeckBtn)
                            }
                            TextButton(onClick = { onToggleArchiveDeck(summary.deck) }) {
                                Text(if (summary.deck.archived) st.unarchiveDeckBtn else st.archiveDeckBtn)
                            }
                            TextButton(onClick = { deleting = summary.deck }) {
                                Text(st.deleteDeckKeepNotesBtn)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreate) {
        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text(st.createDeckDialogTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = newTitle, onValueChange = { newTitle = it }, label = { Text(st.deckTitleLabel) }, singleLine = true)
                    OutlinedTextField(value = newDesc, onValueChange = { newDesc = it }, label = { Text(st.deckDescriptionLabel) })
                    Text(strings.learning.editor.academicDomainHeading, style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilterChip(
                            selected = newDomain == null,
                            onClick = { newDomain = null },
                            label = { Text(strings.learning.editor.unassignedChip) },
                        )
                        AcademicDomain.entries.take(6).forEach { dom ->
                            FilterChip(
                                selected = newDomain == dom,
                                onClick = { newDomain = dom },
                                label = { Text(strings.academicDomainLabel(dom.name)) },
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onCreateDeck(newTitle, newDesc, newDomain)
                        newTitle = ""
                        newDesc = ""
                        newDomain = null
                        showCreate = false
                    },
                    enabled = newTitle.isNotBlank(),
                ) { Text(st.createBtn) }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text(strings.common.cancel) } },
        )
    }

    renaming?.let { deck ->
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text(st.renameDeckDialogTitle) },
            text = { OutlinedTextField(value = renameText, onValueChange = { renameText = it }, label = { Text(st.newTitleLabel) }, singleLine = true) },
            confirmButton = {
                Button(onClick = { onRenameDeck(deck, renameText); renaming = null }, enabled = renameText.isNotBlank()) { Text(strings.common.save) }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text(strings.common.cancel) } },
        )
    }

    deleting?.let { deck ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(st.deleteDeckDialogTitle(deck.title)) },
            text = { Text(st.deleteDeckDialogBody) },
            confirmButton = {
                TextButton(onClick = { onDeleteDeck(deck.id); deleting = null }) { Text(st.deleteDeckConfirmBtn) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(strings.common.cancel) } },
        )
    }

    assigningPresetDeck?.let { deck ->
        AlertDialog(
            onDismissRequest = { assigningPresetDeck = null },
            title = { Text(eco.assignPresetDialogTitle(deck.title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    presets.forEach { preset ->
                        FilterChip(
                            selected = chosenPresetId == preset.id,
                            onClick = { chosenPresetId = preset.id },
                            label = { Text(preset.name) },
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = replayHistory, onCheckedChange = { replayHistory = it })
                        Text(eco.replayHistoryCheckbox, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = chosenPresetId != null,
                    onClick = {
                        chosenPresetId?.let { pid -> onAssignPreset(deck.id, pid, replayHistory) }
                        assigningPresetDeck = null
                    },
                ) { Text(strings.common.save) }
            },
            dismissButton = {
                TextButton(onClick = { assigningPresetDeck = null }) { Text(strings.common.cancel) }
            },
        )
    }
}

@Composable
private fun PracticeTab(
    practice: PracticeSessionUiState,
    styluOnlyDefault: Boolean,
    onStartPractice: (PracticeMode) -> Unit,
    onTypedChange: (String) -> Unit,
    onCheckTyped: () -> Unit,
    onSelectChoice: (String) -> Unit,
    onReveal: () -> Unit,
    onSelfConfirm: (Boolean) -> Unit,
    onNext: () -> Unit,
    onExit: () -> Unit,
    onSpeak: (String, String) -> Unit,
) {
    val strings = LocalAppStrings.current
    val st = strings.learning.studio

    if (practice.mode == null) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(st.activePracticeTitle, style = MaterialTheme.typography.headlineSmall)
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                ) {
                    Text(
                        text = st.practiceIsolationBanner,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
            items(PracticeMode.entries) { mode ->
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(LearningFormatters.practiceModeTitle(mode, strings), style = MaterialTheme.typography.titleMedium)
                            Text(
                                LearningFormatters.practiceModeDescription(mode, strings),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Button(onClick = { onStartPractice(mode) }) { Text(st.startBtn) }
                    }
                }
            }
        }
        return
    }

    if (practice.isFinished) {
        Column(
            modifier = Modifier.fillMaxSize().padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(st.practiceCompleteTitle, style = MaterialTheme.typography.headlineMedium)
            Text(st.practiceScoreSummary(practice.correctCount, practice.completedCount))
            Button(onClick = onExit) { Text(st.backToPracticeModesBtn) }
        }
        return
    }

    val q = practice.currentQuestion ?: return
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "${LearningFormatters.practiceModeTitle(practice.mode, strings)} · ${practice.currentIndex + 1}/${practice.questions.size}",
                    style = MaterialTheme.typography.titleMedium,
                )
                TextButton(onClick = onExit) { Text(st.exitPracticeBtn) }
            }
        }

        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        LearningFormatters.practiceModeTitle(practice.mode, strings),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(q.promptBody, style = MaterialTheme.typography.headlineSmall)
                    q.contextSentence?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (q.requiresAudio) {
                        FilledTonalButton(onClick = { onSpeak(q.note.surfaceForm, q.note.sourceLanguage) }) {
                            Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null)
                            Text(st.playSpokenWordBtn, modifier = Modifier.padding(start = 6.dp))
                        }
                    }
                }
            }
        }

        if (q.requiresHandwriting) {
            item {
                StudyHandwritingPad(
                    resetKey = q.id,
                    initialStylusOnly = styluOnlyDefault,
                )
            }
        }

        if (q.choices.isNotEmpty()) {
            items(q.choices, key = { it.id }) { choice ->
                val isSelected = practice.selectedChoiceId == choice.id
                OutlinedButton(
                    onClick = { if (!practice.revealed) onSelectChoice(choice.id) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    val suffix = if (practice.revealed) {
                        when {
                            choice.isCorrect -> "  ✓"
                            isSelected -> "  ✗"
                            else -> ""
                        }
                    } else ""
                    Text("${choice.label}$suffix")
                }
            }
            if (practice.revealed) {
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(st.explanationHeading, style = MaterialTheme.typography.titleSmall)
                            Text(q.explanation, style = MaterialTheme.typography.bodyMedium)
                            Button(onClick = onNext) { Text(st.nextQuestionBtn) }
                        }
                    }
                }
            }
        } else {
            item {
                if (!q.requiresHandwriting) {
                    OutlinedTextField(
                        value = practice.typedResponse,
                        onValueChange = onTypedChange,
                        label = { Text(st.yourAnswerLabel) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !practice.revealed,
                    )
                }
                Spacer(Modifier.height(8.dp))
                if (!practice.revealed) {
                    Button(
                        onClick = { if (q.requiresHandwriting) onReveal() else onCheckTyped() },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (q.requiresHandwriting) st.revealAnswerBtn else st.checkAnswerBtn)
                    }
                } else {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(st.expectedAnswerLabel(q.expectedAnswer), style = MaterialTheme.typography.titleMedium)
                            practice.evaluation?.let { eval ->
                                Text(
                                    st.detectedMatchLabel(
                                        LearningFormatters.matchKindLabel(eval.matchKind, strings),
                                        eval.matchingRuleExplanation,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            Text(q.explanation, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedButton(onClick = { onSelfConfirm(false) }) { Text(st.needsMorePracticeBtn) }
                                Button(onClick = { onSelfConfirm(true) }) { Text(st.gotItRightBtn) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InsightsTab(
    state: VocabularyStudioUiState,
    onOpenOptimizer: () -> Unit = {},
) {
    val strings = LocalAppStrings.current
    val st = strings.learning.studio
    val snap = state.analytics
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (snap == null) {
            item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
            return@LazyColumn
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(st.insightsTitle, style = MaterialTheme.typography.headlineSmall)
                FilledTonalButton(onClick = onOpenOptimizer) {
                    Icon(Icons.Default.Tune, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(strings.learning.ecosystem.openOptimizerBtn)
                }
            }
            Text(
                text = st.insightsDisclaimer,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(st.insightsInventorySection, style = MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetricPill(st.metricLearningNotes, "${snap.totalLearningNotes}")
                        MetricPill(st.metricActiveCards, "${snap.totalActiveCards}")
                        MetricPill(st.metricNew, "${snap.newCardsCount}")
                        MetricPill(st.metricLearningRelearn, "${snap.learningCardsCount + snap.relearningCardsCount}")
                        MetricPill(st.metricDueReview, "${snap.dueReviewCardsCount}")
                        MetricPill(st.metricSuspended, "${snap.totalSuspendedCards}")
                    }
                }
            }
        }

        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(st.insightsOutcomesSection, style = MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetricPill(st.metricCompletedReviews, "${snap.totalCompletedReviews}")
                        MetricPill(st.metricToday, "${snap.reviewsToday}")
                        MetricPill(
                            st.metricObservedRecallRate,
                            snap.observedRecallSuccessRate?.let { String.format(strings.locale, "%.1f%%", it * 100) } ?: "—",
                        )
                    }
                    Text(
                        text = st.gradeDistributionLine(
                            snap.gradeDistribution[RecallGrade.AGAIN] ?: 0,
                            snap.gradeDistribution[RecallGrade.HARD] ?: 0,
                            snap.gradeDistribution[RecallGrade.GOOD] ?: 0,
                            snap.gradeDistribution[RecallGrade.EASY] ?: 0,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (snap.isSampleSizeLimited) {
                        Text(
                            text = st.sampleSizeWarning,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(st.insightsModelEstimateSection, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = snap.meanEstimatedRetrievability?.let {
                            st.retrievabilityEstimateLine(
                                String.format(strings.locale, "%.1f%%", it * 100),
                                snap.reviewedActiveCardsCount,
                            )
                        } ?: st.retrievabilityEmptyHint,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    HorizontalDivider()
                    Text(st.separatePracticeActivityLine(snap.totalPracticeAttempts), style = MaterialTheme.typography.bodySmall)
                    if (snap.practiceAttemptsByMode.isNotEmpty()) {
                        Text(
                            text = st.practiceByModeHeading,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        snap.practiceAttemptsByMode.entries
                            .sortedByDescending { it.value }
                            .forEach { (mode, count) ->
                                Text(
                                    text = st.practiceModeCountLine(
                                        LearningFormatters.practiceModeTitle(mode, strings),
                                        count,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                    }
                }
            }
        }

        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(st.insightsWorkloadSection, style = MaterialTheme.typography.titleMedium)
                    val maxDue = (snap.upcomingWorkload14Days.maxOfOrNull { it.dueCardsCount } ?: 1).coerceAtLeast(1)
                    snap.upcomingWorkload14Days.forEach { pt ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(pt.studyDay.takeLast(5), style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(52.dp))
                            LinearProgressIndicator(
                                progress = { pt.dueCardsCount.toFloat() / maxDue.toFloat() },
                                modifier = Modifier.weight(1f),
                            )
                            Text("${pt.dueCardsCount}", style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(36.dp))
                        }
                    }
                }
            }
        }

        if (snap.hardestCards.isNotEmpty() || snap.frequentLapseCards.isNotEmpty()) {
            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(st.insightsDifficultSection, style = MaterialTheme.typography.titleMedium)
                        if (snap.hardestCards.isNotEmpty()) {
                            Text(
                                text = st.hardestCardsHeading,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            snap.hardestCards.take(5).forEach { c ->
                                Text(
                                    text = st.difficultCardLine(
                                        c.word,
                                        c.contextualMeaning,
                                        String.format(strings.locale, "%.2f", c.difficulty),
                                        String.format(strings.locale, "%.1f", c.stability),
                                        c.lapseCount,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                        if (snap.frequentLapseCards.isNotEmpty()) {
                            if (snap.hardestCards.isNotEmpty()) HorizontalDivider()
                            Text(
                                text = st.frequentLapsesHeading,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.error,
                            )
                            snap.frequentLapseCards.take(5).forEach { c ->
                                Text(
                                    text = st.difficultCardLine(
                                        c.word,
                                        c.contextualMeaning,
                                        String.format(strings.locale, "%.2f", c.difficulty),
                                        String.format(strings.locale, "%.1f", c.stability),
                                        c.lapseCount,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (snap.notesByDocument.isNotEmpty() || snap.notesByDomain.isNotEmpty()) {
            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(st.insightsBreakdownSection, style = MaterialTheme.typography.titleMedium)
                        snap.notesByDocument.entries.sortedByDescending { it.value }.take(6).forEach { (doc, count) ->
                            Text(st.docNoteCountLine(doc, count), style = MaterialTheme.typography.bodySmall)
                        }
                        if (snap.notesByDocument.isNotEmpty() && snap.notesByDomain.isNotEmpty()) {
                            HorizontalDivider()
                        }
                        snap.notesByDomain.entries.sortedByDescending { it.value }.forEach { (domain, count) ->
                            Text(
                                st.domainNoteCountLine(strings.academicDomainLabel(domain), count),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricPill(label: String, value: String) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        tonalElevation = 2.dp,
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(value, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
