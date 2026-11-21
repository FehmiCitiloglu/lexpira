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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Quiz
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Today
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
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
import com.lexpira.core.dictionary.domain.VocabularyCapture
import com.lexpira.core.learning.audio.AndroidPronunciationService
import com.lexpira.core.learning.audio.SpeechOutcome
import com.lexpira.core.learning.domain.DeckSummary
import com.lexpira.core.learning.domain.LearningDeck
import com.lexpira.core.learning.domain.LearningNote
import com.lexpira.core.learning.domain.LearningStatusFilter
import com.lexpira.core.learning.domain.PracticeMode
import com.lexpira.core.learning.scheduler.LearningState
import com.lexpira.core.learning.scheduler.RecallGrade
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
) {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            onClearMessage()
        }
    }

    val navItems = listOf(
        Triple(StudioTab.TODAY, "Today", Icons.Default.Today),
        Triple(StudioTab.MY_VOCABULARY, "My Vocabulary", Icons.AutoMirrored.Filled.LibraryBooks),
        Triple(StudioTab.DECKS, "Decks", Icons.Default.Folder),
        Triple(StudioTab.PRACTICE, "Practice", Icons.Default.Quiz),
        Triple(StudioTab.INSIGHTS, "Insights", Icons.Default.Analytics),
    )

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isTabletWide = maxWidth >= 840.dp

        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            topBar = {
                TopAppBar(
                    title = { Text("Vocabulary Studio") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    actions = {
                        TextButton(onClick = onOpenDictionaryPacks) {
                            Icon(Icons.Default.Translate, contentDescription = null)
                            Text("Packs & Tools", modifier = Modifier.padding(start = 4.dp))
                        }
                        IconButton(onClick = onOpenSettingsAndExport) {
                            Icon(Icons.Default.Settings, contentDescription = "Learning settings and Anki export")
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
                            onReviewDeck = { deckId -> onStartReview(deckId, false) },
                            onCreateDeck = onCreateDeck,
                            onRenameDeck = onRenameDeck,
                            onDeleteDeck = onDeleteDeck,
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
                        StudioTab.INSIGHTS -> InsightsTab(state = state)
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
                    Text("Today's Study Plan", style = MaterialTheme.typography.headlineMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetricPill("Due for review", "$dueNow")
                        MetricPill("New cards available", "$newAvailable")
                        MetricPill("Reviewed today", "${analytics?.reviewsToday ?: 0}")
                        MetricPill("Suggested session", "$suggestedTotal cards")
                    }

                    Text(
                        text = if (dueNow > 0 || newAvailable > 0) {
                            "Offline FSRS-6 scheduling is ready. Reviews continue smoothly without internet or EVREN."
                        } else {
                            "You are caught up on scheduled reviews. Save words while reading PDFs or use Practice mode."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (state.openSession != null && state.openSession.remainingCount > 0) {
                            Button(onClick = { onStartReview(state.openSession.deckId, true) }) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null)
                                Text(
                                    "Resume Session (${state.openSession.remainingCount} left)",
                                    modifier = Modifier.padding(start = 6.dp),
                                )
                            }
                        }
                        Button(
                            onClick = { onStartReview(null, false) },
                            enabled = dueNow > 0 || newAvailable > 0,
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Text("Start Review", modifier = Modifier.padding(start = 6.dp))
                        }
                        FilledTonalButton(onClick = onOpenPractice, enabled = state.notes.isNotEmpty()) {
                            Text("Ungraded Practice")
                        }
                        OutlinedButton(onClick = onOpenSettings) {
                            Text("FSRS & Anki Export")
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
                                    text = "Saved PDF Words Ready for Study (${state.unmigratedCaptures.size})",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    text = "Convert saved captures into sense-specific FSRS study cards while preserving verbatim sentences and PDF anchors.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Button(onClick = onConvertAllCaptures) {
                                Text("Convert All")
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
                                    Text("Create Study Cards")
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
                Text("Decks", style = MaterialTheme.typography.titleLarge)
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
                                text = "${summary.dueNowCount} due · ${summary.newCards} new · ${summary.totalCards} cards",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        FilledTonalButton(
                            onClick = { onStartReview(summary.deck.id, false) },
                            enabled = summary.dueNowCount > 0 || summary.newCards > 0,
                        ) {
                            Text("Study Deck")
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
    onFilterStatus: (LearningStatusFilter) -> Unit,
    onClearFilters: () -> Unit,
    onConvertCapture: (VocabularyCapture) -> Unit,
    onEditNote: (String) -> Unit,
    onDeleteNote: (String) -> Unit,
    onSpeak: (String, String) -> Unit,
    onOpenSource: (String, Int, String) -> Unit,
) {
    val cardsByNote = remember(state.cards) { state.cards.groupBy { it.learningNoteId } }
    var deletingNote by remember { mutableStateOf<LearningNote?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = onSearchQuery,
                label = { Text("Search saved words, meanings, sentences, or tags") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                LearningStatusFilter.entries.forEach { st ->
                    FilterChip(
                        selected = state.filterStatus == st,
                        onClick = { onFilterStatus(st) },
                        label = { Text(st.name.lowercase().replaceFirstChar { it.uppercase() }) },
                    )
                }
                if (state.filterDeckId != null || state.filterDocumentId != null || state.filterStatus != LearningStatusFilter.ALL || state.searchQuery.isNotBlank()) {
                    TextButton(onClick = onClearFilters) { Text("Reset filters") }
                }
            }
            if (state.decks.size > 1) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = state.filterDeckId == null,
                        onClick = { onFilterDeck(null) },
                        label = { Text("All Decks") },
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
                            Text("Saved PDF word (not yet converted into study cards)", style = MaterialTheme.typography.labelSmall)
                        }
                        Button(onClick = { onConvertCapture(cap) }) { Text("Convert to Cards") }
                    }
                }
            }
        }

        if (notes.isEmpty() && state.unmigratedCaptures.isEmpty()) {
            item {
                Text(
                    text = "No vocabulary notes match your current filter. Highlight or hover words while reading a PDF to save them here.",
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
                                text = "${note.sourceLanguage.uppercase()} → ${note.targetLanguage.uppercase()}" +
                                    (note.pronunciationMetadata.ipa?.let { " · $it" } ?: "") +
                                    " · ${noteCards.size} card(s)",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Row {
                            IconButton(onClick = { onSpeak(note.surfaceForm, note.sourceLanguage) }) {
                                Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "Pronounce ${note.surfaceForm}")
                            }
                            IconButton(onClick = { onEditNote(note.id) }) {
                                Icon(Icons.Default.Edit, contentDescription = "Edit ${note.surfaceForm}")
                            }
                            IconButton(onClick = { deletingNote = note }) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete ${note.surfaceForm}")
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
                        AssistChip(onClick = {}, label = { Text(LearningFormatters.learningStateLabel(primaryState)) })
                        AssistChip(
                            onClick = {},
                            label = { Text("Last: ${LearningFormatters.formatDate(lastReviewed)}") },
                        )
                        nextDue?.let { due ->
                            AssistChip(
                                onClick = {},
                                label = { Text("Next: ${LearningFormatters.formatDueSummary(due, state.nowMillis, primaryState)}") },
                            )
                        }
                        note.tags.take(4).forEach { tag ->
                            AssistChip(onClick = {}, label = { Text("#$tag") })
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (docAvailable) {
                                "${doc.title} · Page ${note.pageIndex + 1}"
                            } else if (note.documentId != null) {
                                "Source document unavailable (${note.documentTitleSnapshot ?: "PDF removed"}) · p. ${note.pageIndex + 1}"
                            } else {
                                "Manual / imported note"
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
                                Text("Open Source", modifier = Modifier.padding(start = 4.dp))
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
            title = { Text("Delete Learning Note?") },
            text = { Text("Delete '${note.surfaceForm}' and its derived study cards? Your original PDF document is unaffected.") },
            confirmButton = {
                TextButton(onClick = { onDeleteNote(note.id); deletingNote = null }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deletingNote = null }) { Text("Cancel") } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DecksTab(
    summaries: List<DeckSummary>,
    onReviewDeck: (String) -> Unit,
    onCreateDeck: (String, String) -> Unit,
    onRenameDeck: (LearningDeck, String) -> Unit,
    onDeleteDeck: (String) -> Unit,
) {
    var showCreate by remember { mutableStateOf(false) }
    var newTitle by remember { mutableStateOf("") }
    var newDesc by remember { mutableStateOf("") }
    var renaming by remember { mutableStateOf<LearningDeck?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf<LearningDeck?>(null) }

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
                Text("Study Decks (${summaries.size})", style = MaterialTheme.typography.headlineSmall)
                Button(onClick = { showCreate = true }) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Text("New Deck", modifier = Modifier.padding(start = 6.dp))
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
                            enabled = summary.dueNowCount > 0 || summary.newCards > 0,
                        ) {
                            Text("Review")
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        AssistChip(onClick = {}, label = { Text("${summary.totalCards} cards") })
                        AssistChip(onClick = {}, label = { Text("${summary.dueNowCount} due") })
                        AssistChip(onClick = {}, label = { Text("${summary.newCards} new") })
                        if (summary.suspendedCards > 0) {
                            AssistChip(onClick = {}, label = { Text("${summary.suspendedCards} suspended") })
                        }
                    }
                    if (!summary.deck.isDefault) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { renaming = summary.deck; renameText = summary.deck.title }) {
                                Text("Rename")
                            }
                            TextButton(onClick = { deleting = summary.deck }) {
                                Text("Delete Deck (Keep Notes)")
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
            title = { Text("Create Study Deck") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = newTitle, onValueChange = { newTitle = it }, label = { Text("Deck title") }, singleLine = true)
                    OutlinedTextField(value = newDesc, onValueChange = { newDesc = it }, label = { Text("Description (optional)") })
                }
            },
            confirmButton = {
                Button(
                    onClick = { onCreateDeck(newTitle, newDesc); newTitle = ""; newDesc = ""; showCreate = false },
                    enabled = newTitle.isNotBlank(),
                ) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Cancel") } },
        )
    }

    renaming?.let { deck ->
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Rename Deck") },
            text = { OutlinedTextField(value = renameText, onValueChange = { renameText = it }, label = { Text("New title") }, singleLine = true) },
            confirmButton = {
                Button(onClick = { onRenameDeck(deck, renameText); renaming = null }, enabled = renameText.isNotBlank()) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel") } },
        )
    }

    deleting?.let { deck ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete Deck '${deck.title}'?") },
            text = { Text("Deleting this deck will NOT delete your vocabulary notes or review history. All cards in this deck will be moved safely to Academic Vocabulary.") },
            confirmButton = {
                TextButton(onClick = { onDeleteDeck(deck.id); deleting = null }) { Text("Delete Deck") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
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
    if (practice.mode == null) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text("Active Practice Modes", style = MaterialTheme.typography.headlineSmall)
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                ) {
                    Text(
                        text = "Practice exercises are completely separate from FSRS scheduled reviews — practicing here never alters your spaced-repetition intervals.",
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
                            Text(LearningFormatters.practiceModeTitle(mode), style = MaterialTheme.typography.titleMedium)
                            Text(
                                LearningFormatters.practiceModeDescription(mode),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Button(onClick = { onStartPractice(mode) }) { Text("Start") }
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
            Text("Practice Complete", style = MaterialTheme.typography.headlineMedium)
            Text("Score: ${practice.correctCount} / ${practice.completedCount} (Ungraded — FSRS schedule unchanged)")
            Button(onClick = onExit) { Text("Back to Practice Modes") }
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
                    "${LearningFormatters.practiceModeTitle(practice.mode)} · ${practice.currentIndex + 1}/${practice.questions.size}",
                    style = MaterialTheme.typography.titleMedium,
                )
                TextButton(onClick = onExit) { Text("Exit Practice") }
            }
        }

        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(q.promptTitle, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Text(q.promptBody, style = MaterialTheme.typography.headlineSmall)
                    q.contextSentence?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (q.requiresAudio) {
                        FilledTonalButton(onClick = { onSpeak(q.note.surfaceForm, q.note.sourceLanguage) }) {
                            Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null)
                            Text("Play Spoken Word", modifier = Modifier.padding(start = 6.dp))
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
                            Text("Explanation", style = MaterialTheme.typography.titleSmall)
                            Text(q.explanation, style = MaterialTheme.typography.bodyMedium)
                            Button(onClick = onNext) { Text("Next Question") }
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
                        label = { Text("Your answer") },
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
                        Text(if (q.requiresHandwriting) "Reveal Answer" else "Check Answer")
                    }
                } else {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Expected Answer: ${q.expectedAnswer}", style = MaterialTheme.typography.titleMedium)
                            practice.evaluation?.let { eval ->
                                Text(
                                    "Detected: ${eval.matchKind.name.replace('_', ' ')} — ${eval.matchingRuleExplanation}",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            Text(q.explanation, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedButton(onClick = { onSelfConfirm(false) }) { Text("Needs More Practice") }
                                Button(onClick = { onSelfConfirm(true) }) { Text("I Got It Right") }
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
private fun InsightsTab(state: VocabularyStudioUiState) {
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
            Text("Learning Insights", style = MaterialTheme.typography.headlineSmall)
            Text(
                text = "Inventory counts, observed review outcomes, and FSRS model estimates are reported separately so saved words are never mistaken for measured mastery.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("1. Vocabulary Inventory", style = MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetricPill("Learning notes", "${snap.totalLearningNotes}")
                        MetricPill("Active cards", "${snap.totalActiveCards}")
                        MetricPill("New", "${snap.newCardsCount}")
                        MetricPill("Learning / Relearn", "${snap.learningCardsCount + snap.relearningCardsCount}")
                        MetricPill("Due review", "${snap.dueReviewCardsCount}")
                        MetricPill("Suspended", "${snap.totalSuspendedCards}")
                    }
                }
            }
        }

        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("2. Observed Review Outcomes", style = MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetricPill("Completed reviews", "${snap.totalCompletedReviews}")
                        MetricPill("Today", "${snap.reviewsToday}")
                        MetricPill(
                            "Observed recall rate",
                            snap.observedRecallSuccessRate?.let { "${"%.1f".format(it * 100)}%" } ?: "—",
                        )
                    }
                    Text(
                        text = "Grade distribution — Again: ${snap.gradeDistribution[RecallGrade.AGAIN] ?: 0} · Hard: ${snap.gradeDistribution[RecallGrade.HARD] ?: 0} · Good: ${snap.gradeDistribution[RecallGrade.GOOD] ?: 0} · Easy: ${snap.gradeDistribution[RecallGrade.EASY] ?: 0}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (snap.isSampleSizeLimited) {
                        Text(
                            text = "Note: Fewer than 20 completed reviews recorded; recall statistics remain preliminary.",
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
                    Text("3. FSRS-6 Model Estimate (Not a Direct Test Score)", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = snap.meanEstimatedRetrievability?.let {
                            "Mean estimated retrievability R(t, S): ${"%.1f".format(it * 100)}% across ${snap.reviewedActiveCardsCount} reviewed active card(s)."
                        } ?: "Complete graded reviews to compute FSRS retrievability estimates.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    HorizontalDivider()
                    Text("Separate Practice Activity: ${snap.totalPracticeAttempts} ungraded attempt(s)", style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("4. Upcoming 14-Day Workload", style = MaterialTheme.typography.titleMedium)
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
                        Text("5. Most Difficult & Frequent-Lapse Cards", style = MaterialTheme.typography.titleMedium)
                        snap.hardestCards.take(5).forEach { c ->
                            Text(
                                text = "• ${c.word} (${c.contextualMeaning}) — D=${"%.2f".format(c.difficulty)}, S=${"%.1f".format(c.stability)}d, lapses=${c.lapseCount}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }

        if (snap.notesByDocument.isNotEmpty() || snap.notesByDomain.isNotEmpty()) {
            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("6. Vocabulary by Source Document & Domain", style = MaterialTheme.typography.titleMedium)
                        snap.notesByDocument.entries.sortedByDescending { it.value }.take(6).forEach { (doc, count) ->
                            Text("• $doc: $count note(s)", style = MaterialTheme.typography.bodySmall)
                        }
                        HorizontalDivider()
                        snap.notesByDomain.entries.sortedByDescending { it.value }.forEach { (domain, count) ->
                            Text("• ${domain.lowercase().replace('_', ' ')}: $count note(s)", style = MaterialTheme.typography.bodySmall)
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
