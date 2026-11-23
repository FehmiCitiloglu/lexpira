package com.lexpira.feature.learning

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lexpira.core.annotation.repository.TagRepository
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.i18n.currentStrings
import com.lexpira.core.common.preferences.LibrarySort
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.dictionary.domain.AcademicDomain
import com.lexpira.core.dictionary.domain.VocabularyCapture
import com.lexpira.core.dictionary.domain.VocabularyCaptureRepository
import com.lexpira.core.document.DocumentRepository
import com.lexpira.core.document.LibraryDocument
import com.lexpira.core.learning.domain.AnswerMatchKind
import com.lexpira.core.learning.domain.CardTemplate
import com.lexpira.core.learning.domain.CardTemplateRepository
import com.lexpira.core.learning.domain.CardType
import com.lexpira.core.learning.domain.DeckExportResult
import com.lexpira.core.learning.domain.DeckExportService
import com.lexpira.core.learning.domain.DeckImportService
import com.lexpira.core.learning.domain.DeckRepository
import com.lexpira.core.learning.domain.DeckSummary
import com.lexpira.core.learning.domain.ExportFormat
import com.lexpira.core.learning.domain.IncrementalReadingItem
import com.lexpira.core.learning.domain.IncrementalReadingRepository
import com.lexpira.core.learning.domain.LearningAnalyticsSnapshot
import com.lexpira.core.learning.domain.LearningDeck
import com.lexpira.core.learning.domain.LearningNote
import com.lexpira.core.learning.domain.LearningNoteKind
import com.lexpira.core.learning.domain.LearningNoteRepository
import com.lexpira.core.learning.domain.LearningRepository
import com.lexpira.core.learning.domain.LearningSettings
import com.lexpira.core.learning.domain.LearningSettingsRepository
import com.lexpira.core.learning.domain.LearningStatisticsRepository
import com.lexpira.core.learning.domain.LearningStatusFilter
import com.lexpira.core.learning.domain.PracticeMode
import com.lexpira.core.learning.domain.StudyCard
import com.lexpira.core.learning.domain.StudyCardRepository
import com.lexpira.core.learning.domain.StudySession
import com.lexpira.core.learning.evaluation.AnswerEvaluationResult
import com.lexpira.core.learning.evaluation.PracticeEngine
import com.lexpira.core.learning.evaluation.PracticeQuestion
import com.lexpira.core.learning.interoperability.backup.BackupValidationReport
import com.lexpira.core.learning.interoperability.backup.LearningBackupService
import com.lexpira.core.learning.interoperability.backup.RestoreConflictPolicy
import com.lexpira.core.learning.reminders.StudyReminderManager
import com.lexpira.core.learning.review.LearningSessionManager
import com.lexpira.core.learning.scheduler.LearningState
import com.lexpira.core.learning.scheduler.RecallGrade
import com.lexpira.core.learning.scheduler.SchedulerMemoryState
import com.lexpira.core.learning.scheduler.SchedulerPreset
import com.lexpira.core.learning.scheduler.StudyDayClock
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

enum class StudioTab {
    TODAY,
    MY_VOCABULARY,
    DECKS,
    INCREMENTAL_READING,
    PRACTICE,
    INSIGHTS,
}

data class PracticeSessionUiState(
    val mode: PracticeMode? = null,
    val questions: List<PracticeQuestion> = emptyList(),
    val currentIndex: Int = 0,
    val typedResponse: String = "",
    val selectedChoiceId: String? = null,
    val evaluation: AnswerEvaluationResult? = null,
    val revealed: Boolean = false,
    val completedCount: Int = 0,
    val correctCount: Int = 0,
) {
    val currentQuestion: PracticeQuestion? get() = questions.getOrNull(currentIndex)
    val isFinished: Boolean get() = mode != null && currentIndex >= questions.size
}

data class VocabularyStudioUiState(
    val selectedTab: StudioTab = StudioTab.TODAY,
    val loading: Boolean = true,
    val notes: List<LearningNote> = emptyList(),
    val cards: List<StudyCard> = emptyList(),
    val schedulingStates: Map<String, SchedulerMemoryState> = emptyMap(),
    val decks: List<LearningDeck> = emptyList(),
    val deckSummaries: List<DeckSummary> = emptyList(),
    val presets: List<SchedulerPreset> = emptyList(),
    val templates: List<CardTemplate> = emptyList(),
    val documents: Map<String, LibraryDocument> = emptyMap(),
    val unmigratedCaptures: List<VocabularyCapture> = emptyList(),
    val openSession: StudySession? = null,
    val analytics: LearningAnalyticsSnapshot? = null,
    val settings: LearningSettings = LearningSettings(),
    // Vocabulary filters
    val searchQuery: String = "",
    val filterDeckId: String? = null,
    val filterDocumentId: String? = null,
    val filterLanguagePair: String? = null,
    val filterStatus: LearningStatusFilter = LearningStatusFilter.ALL,
    val filterDomain: AcademicDomain? = null,
    val filterTag: String? = null,
    // Practice sub-state
    val practice: PracticeSessionUiState = PracticeSessionUiState(),
    // Export / backup feedback
    val latestExport: DeckExportResult? = null,
    val pendingRestoreValidation: Pair<String, BackupValidationReport>? = null,
    val busy: Boolean = false,
    val message: String? = null,
    val nowMillis: Long = 0L,
    val unifiedTags: List<String> = emptyList(),
    val incrementalReadingItems: List<IncrementalReadingItem> = emptyList(),
)

@HiltViewModel
class VocabularyStudioViewModel @Inject constructor(
    private val learningRepository: LearningRepository,
    private val noteRepository: LearningNoteRepository,
    private val cardRepository: StudyCardRepository,
    private val deckRepository: DeckRepository,
    private val templateRepository: CardTemplateRepository,
    private val settingsRepository: LearningSettingsRepository,
    private val statisticsRepository: LearningStatisticsRepository,
    private val sessionManager: LearningSessionManager,
    private val practiceEngine: PracticeEngine,
    private val exportService: DeckExportService,
    private val importService: DeckImportService,
    private val backupService: LearningBackupService,
    private val reminderManager: StudyReminderManager,
    private val vocabularyCaptureRepository: VocabularyCaptureRepository,
    private val documentRepository: DocumentRepository,
    private val tagRepository: TagRepository,
    private val incrementalReadingRepository: IncrementalReadingRepository,
    private val preferencesSource: UserPreferenceSource,
    private val clock: StudyDayClock,
) : ViewModel() {

    private val _state = MutableStateFlow(VocabularyStudioUiState(nowMillis = clock.nowMillis()))
    val state: StateFlow<VocabularyStudioUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            learningRepository.ensureInitialized()
            refreshUnmigratedCaptures()
        }
        viewModelScope.launch {
            combine(
                noteRepository.observeAll(),
                cardRepository.observeAll(),
                cardRepository.observeSchedulingStates(),
                deckRepository.observeDecks(),
                learningRepository.observeDeckSummaries(),
            ) { notes, cards, states, decks, summaries ->
                FiveTuple(notes, cards, states, decks, summaries)
            }.collect { (notes, cards, states, decks, summaries) ->
                _state.update {
                    it.copy(
                        loading = false,
                        notes = notes,
                        cards = cards,
                        schedulingStates = states,
                        decks = decks,
                        deckSummaries = summaries,
                        nowMillis = clock.nowMillis(),
                    )
                }
                refreshUnmigratedCaptures()
            }
        }
        viewModelScope.launch {
            vocabularyCaptureRepository.observeAll().collect {
                refreshUnmigratedCaptures()
            }
        }
        viewModelScope.launch {
            documentRepository.observeLibrary(LibrarySort.RECENTLY_OPENED).collect { docs ->
                _state.update { it.copy(documents = docs.associateBy { d -> d.id.value }) }
            }
        }
        viewModelScope.launch {
            deckRepository.observePresets().collect { presets ->
                _state.update { it.copy(presets = presets) }
            }
        }
        viewModelScope.launch {
            templateRepository.observeTemplates().collect { templates ->
                _state.update { it.copy(templates = templates) }
            }
        }
        viewModelScope.launch {
            sessionManager.observeOpenSession().collect { session ->
                _state.update { it.copy(openSession = session) }
            }
        }
        viewModelScope.launch {
            statisticsRepository.observeAnalytics().collect { snap ->
                _state.update { it.copy(analytics = snap, nowMillis = clock.nowMillis()) }
            }
        }
        viewModelScope.launch {
            settingsRepository.observeSettings().collect { settings ->
                _state.update { it.copy(settings = settings) }
            }
        }
        viewModelScope.launch {
            tagRepository.observeAll().collect { tags ->
                _state.update { it.copy(unifiedTags = tags.map { t -> t.normalizedName }.distinct().sorted()) }
            }
        }
        viewModelScope.launch {
            incrementalReadingRepository.observeAll().collect { items ->
                _state.update { it.copy(incrementalReadingItems = items, nowMillis = clock.nowMillis()) }
            }
        }
    }

    private suspend fun refreshUnmigratedCaptures() {
        val pending = runCatching { learningRepository.unmigratedCaptures() }.getOrDefault(emptyList())
        _state.update { it.copy(unmigratedCaptures = pending) }
    }

    fun selectTab(tab: StudioTab) {
        _state.update { it.copy(selectedTab = tab) }
    }

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }

    fun clearLatestExport() {
        _state.update { it.copy(latestExport = null) }
    }

    fun dismissRestoreValidation() {
        _state.update { it.copy(pendingRestoreValidation = null) }
    }

    fun updateSearchQuery(query: String) {
        _state.update { it.copy(searchQuery = query) }
    }

    fun setDeckFilter(deckId: String?) {
        _state.update { it.copy(filterDeckId = deckId) }
    }

    fun setDocumentFilter(documentId: String?) {
        _state.update { it.copy(filterDocumentId = documentId) }
    }

    fun setLanguagePairFilter(pair: String?) {
        _state.update { it.copy(filterLanguagePair = pair) }
    }

    fun setStatusFilter(status: LearningStatusFilter) {
        _state.update { it.copy(filterStatus = status) }
    }

    fun setDomainFilter(domain: AcademicDomain?) {
        _state.update { it.copy(filterDomain = domain) }
    }

    fun setTagFilter(tag: String?) {
        _state.update { it.copy(filterTag = tag) }
    }

    fun clearAllFilters() {
        _state.update {
            it.copy(
                searchQuery = "",
                filterDeckId = null,
                filterDocumentId = null,
                filterLanguagePair = null,
                filterStatus = LearningStatusFilter.ALL,
                filterDomain = null,
                filterTag = null,
            )
        }
    }

    fun convertCapture(capture: VocabularyCapture, deckId: String? = null) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            val result = learningRepository.convertCaptureToNoteAndCards(capture, deckId = deckId)
            val strings = preferencesSource.currentStrings()
            refreshUnmigratedCaptures()
            _state.update {
                it.copy(
                    busy = false,
                    message = when (result) {
                        is AppResult.Ok -> strings.learning.common.msgCreatedCardsForWord(result.value.second.size, capture.surfaceForm)
                        is AppResult.Err -> result.error.displayMessage(strings)
                    },
                )
            }
        }
    }

    fun convertAllPendingCaptures(deckId: String? = null) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            val result = learningRepository.migrateAllPendingCaptures(deckId)
            val strings = preferencesSource.currentStrings()
            refreshUnmigratedCaptures()
            _state.update {
                it.copy(
                    busy = false,
                    message = when (result) {
                        is AppResult.Ok -> strings.learning.common.msgConvertedCaptures(result.value)
                        is AppResult.Err -> result.error.displayMessage(strings)
                    },
                )
            }
        }
    }

    fun createDeck(title: String, description: String, domain: AcademicDomain? = null) {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return
        viewModelScope.launch {
            val strings = preferencesSource.currentStrings()
            val (_, defaultPreset) = deckRepository.ensureDefaults()
            val now = clock.nowMillis()
            val deck = LearningDeck(
                id = "deck-${UUID.randomUUID()}",
                title = cleanTitle,
                description = description.trim(),
                schedulerPresetId = defaultPreset.id,
                academicDomain = domain,
                createdAt = now,
                updatedAt = now,
            )
            val res = deckRepository.saveDeck(deck)
            _state.update {
                it.copy(
                    message = when (res) {
                        is AppResult.Ok -> strings.learning.common.msgDeckCreated(deck.title)
                        is AppResult.Err -> res.error.displayMessage(strings)
                    },
                )
            }
        }
    }

    fun renameDeck(deck: LearningDeck, newTitle: String) {
        val clean = newTitle.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            val strings = preferencesSource.currentStrings()
            val res = deckRepository.saveDeck(deck.copy(title = clean))
            _state.update {
                it.copy(
                    message = if (res is AppResult.Ok) strings.learning.common.msgDeckRenamed(clean) else strings.learning.common.msgDeckRenameFailed,
                )
            }
        }
    }

    fun toggleArchiveDeck(deck: LearningDeck) {
        if (deck.isDefault) return
        viewModelScope.launch {
            deckRepository.saveDeck(deck.copy(archived = !deck.archived))
        }
    }

    fun deleteDeckPreservingNotes(deckId: String) {
        viewModelScope.launch {
            val strings = preferencesSource.currentStrings()
            val res = deckRepository.deleteDeckPreservingNotes(deckId)
            _state.update {
                it.copy(
                    message = when (res) {
                        is AppResult.Ok -> strings.learning.common.msgDeckDeleted(res.value)
                        is AppResult.Err -> res.error.displayMessage(strings)
                    },
                )
            }
        }
    }

    fun deleteNote(noteId: String) {
        viewModelScope.launch {
            val strings = preferencesSource.currentStrings()
            val res = noteRepository.delete(noteId)
            _state.update {
                it.copy(
                    message = if (res is AppResult.Ok) strings.learning.common.msgNoteRemoved else strings.learning.common.msgNoteRemoveFailed,
                )
            }
        }
    }

    fun toggleCardSuspended(cardId: String, suspended: Boolean) {
        viewModelScope.launch {
            cardRepository.setSuspended(cardId, suspended)
        }
    }

    fun setTemplateEnabled(templateId: String, enabled: Boolean) {
        viewModelScope.launch {
            templateRepository.setTemplateEnabled(templateId, enabled)
        }
    }

    fun savePreset(preset: SchedulerPreset) {
        viewModelScope.launch {
            val strings = preferencesSource.currentStrings()
            val res = deckRepository.savePreset(preset)
            _state.update {
                it.copy(
                    message = when (res) {
                        is AppResult.Ok -> strings.learning.common.msgPresetSaved(preset.name)
                        is AppResult.Err -> res.error.displayMessage(strings)
                    },
                )
            }
        }
    }

    fun updateLearningSettings(transform: (LearningSettings) -> LearningSettings) {
        viewModelScope.launch {
            val updated = settingsRepository.updateSettings(transform)
            preferencesSource.setTtsSpeechRate(updated.ttsSpeechRate)
            preferencesSource.setTtsPreferredVoice("en", updated.ttsPreferredVoiceEn)
            preferencesSource.setTtsPreferredVoice("tr", updated.ttsPreferredVoiceTr)
            reminderManager.syncSchedule(updated)
        }
    }

    fun exportData(format: ExportFormat, deckId: String? = null) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            val strings = preferencesSource.currentStrings()
            val res = exportService.export(format, deckId)
            _state.update {
                when (res) {
                    is AppResult.Ok -> it.copy(
                        busy = false,
                        latestExport = res.value,
                        message = if (res.value.format == ExportFormat.ANKI_APKG) {
                            strings.learning.ecosystem.msgApkgExported(res.value.noteCount, res.value.mediaCount)
                        } else {
                            strings.learning.common.msgExportPrepared(res.value.suggestedFileName, res.value.cardCount)
                        },
                    )
                    is AppResult.Err -> it.copy(busy = false, message = res.error.displayMessage(strings))
                }
            }
        }
    }

    fun importApkg(archiveBytes: ByteArray, targetDeckId: String = LearningDeck.DEFAULT_DECK_ID) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            val strings = preferencesSource.currentStrings()
            val res = importService.importApkg(archiveBytes, targetDeckId)
            _state.update {
                it.copy(
                    busy = false,
                    message = when (res) {
                        is AppResult.Ok -> strings.learning.ecosystem.msgApkgImported(
                            res.value.importedNotes,
                            res.value.importedCards,
                            res.value.skippedDuplicates,
                        )
                        is AppResult.Err -> res.error.displayMessage(strings)
                    },
                )
            }
        }
    }

    fun assignPresetToDeck(deckId: String, presetId: String, replayHistory: Boolean) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            val strings = preferencesSource.currentStrings()
            val presetName = _state.value.presets.firstOrNull { it.id == presetId }?.name ?: presetId
            val res = deckRepository.assignPresetToDeck(deckId, presetId, replayHistory)
            _state.update {
                it.copy(
                    busy = false,
                    message = when (res) {
                        is AppResult.Ok -> strings.learning.ecosystem.presetAssignedToast(presetName, res.value)
                        is AppResult.Err -> res.error.displayMessage(strings)
                    },
                )
            }
        }
    }

    // ---- Incremental Reading Queue (Phase 6.4) ----

    fun syncIncrementalReading() {
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            val strings = preferencesSource.currentStrings()
            val res = incrementalReadingRepository.syncFromResearchAnnotations()
            _state.update {
                it.copy(
                    busy = false,
                    message = when (res) {
                        is AppResult.Ok -> strings.learning.ecosystem.irSyncedCountToast(res.value)
                        is AppResult.Err -> res.error.displayMessage(strings)
                    },
                )
            }
        }
    }

    fun addIncrementalPassage(title: String, excerpt: String, priority: Int) {
        viewModelScope.launch {
            val strings = preferencesSource.currentStrings()
            val res = incrementalReadingRepository.addPassage(
                documentId = null,
                documentTitle = title,
                annotationId = null,
                pageIndex = 0,
                excerptText = excerpt,
                priority = priority,
            )
            _state.update {
                it.copy(
                    message = when (res) {
                        is AppResult.Ok -> strings.learning.ecosystem.addedToIncrementalReadingToast
                        is AppResult.Err -> res.error.displayMessage(strings)
                    },
                )
            }
        }
    }

    fun reviewIncrementalItem(itemId: String, grade: RecallGrade) {
        viewModelScope.launch {
            incrementalReadingRepository.reviewItem(itemId, grade)
        }
    }

    fun updateIncrementalPriority(itemId: String, priority: Int) {
        viewModelScope.launch {
            incrementalReadingRepository.updatePriority(itemId, priority)
        }
    }

    fun extractIncrementalSubQuote(parentId: String, subQuote: String, markParentExtracted: Boolean) {
        viewModelScope.launch {
            val strings = preferencesSource.currentStrings()
            val res = incrementalReadingRepository.extractSubExcerpt(parentId, subQuote, markParentExtracted = markParentExtracted)
            _state.update {
                it.copy(
                    message = when (res) {
                        is AppResult.Ok -> strings.learning.ecosystem.addedToIncrementalReadingToast
                        is AppResult.Err -> res.error.displayMessage(strings)
                    },
                )
            }
        }
    }

    fun convertIncrementalToCard(
        itemId: String,
        front: String,
        back: String,
        kind: LearningNoteKind,
        deckId: String?,
        markDone: Boolean,
    ) {
        viewModelScope.launch {
            val strings = preferencesSource.currentStrings()
            val res = incrementalReadingRepository.convertToFlashcard(
                itemId = itemId,
                promptFront = front,
                answerBack = back,
                noteKind = kind,
                deckId = deckId,
                markItemDone = markDone,
            )
            _state.update {
                it.copy(
                    message = when (res) {
                        is AppResult.Ok -> strings.learning.ecosystem.fsrsCardCreatedToast(res.value.second.size)
                        is AppResult.Err -> res.error.displayMessage(strings)
                    },
                )
            }
        }
    }

    fun markIncrementalDone(itemId: String) {
        viewModelScope.launch { incrementalReadingRepository.markDone(itemId) }
    }

    fun reopenIncrementalItem(itemId: String) {
        viewModelScope.launch { incrementalReadingRepository.reopen(itemId) }
    }

    fun deleteIncrementalItem(itemId: String) {
        viewModelScope.launch { incrementalReadingRepository.delete(itemId) }
    }

    fun importDelimited(content: String, delimiter: Char, targetDeckId: String = LearningDeck.DEFAULT_DECK_ID) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            val strings = preferencesSource.currentStrings()
            val res = importService.importDelimited(content, delimiter, targetDeckId)
            _state.update {
                it.copy(
                    busy = false,
                    message = when (res) {
                        is AppResult.Ok -> strings.learning.common.msgImportedDelimited(
                            res.value.importedNotes,
                            res.value.importedCards,
                            res.value.skippedDuplicates,
                        )
                        is AppResult.Err -> res.error.displayMessage(strings)
                    },
                )
            }
        }
    }

    fun validateBackupJson(rawJson: String) {
        viewModelScope.launch {
            val strings = preferencesSource.currentStrings()
            val parsed = backupService.parse(rawJson)
            when (parsed) {
                is AppResult.Err -> _state.update { it.copy(message = parsed.error.displayMessage(strings)) }
                is AppResult.Ok -> {
                    val report = backupService.validate(parsed.value)
                    _state.update { it.copy(pendingRestoreValidation = rawJson to report) }
                }
            }
        }
    }

    fun confirmRestoreBackup(rawJson: String, policy: RestoreConflictPolicy) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true, pendingRestoreValidation = null) }
            val strings = preferencesSource.currentStrings()
            val res = backupService.restoreFromJson(rawJson, policy)
            _state.update {
                it.copy(
                    busy = false,
                    message = when (res) {
                        is AppResult.Ok -> strings.learning.common.msgRestoredBackup(
                            res.value.restoredNotes,
                            res.value.restoredCards,
                            res.value.restoredReviewEvents,
                        )
                        is AppResult.Err -> res.error.displayMessage(strings)
                    },
                )
            }
        }
    }

    // ---- Practice Mode (Strictly isolated from FSRS scheduling!) ----

    fun startPractice(mode: PracticeMode, deckId: String? = null) {
        val current = _state.value
        val candidateNotes = if (deckId != null) {
            val deckNoteIds = current.cards.filter { it.deckId == deckId }.mapTo(HashSet()) { it.learningNoteId }
            current.notes.filter { it.id in deckNoteIds }
        } else {
            current.notes
        }
        val questions = practiceEngine.generateQuestions(mode, candidateNotes, maxQuestions = 10)
        if (questions.isEmpty()) {
            viewModelScope.launch {
                val strings = preferencesSource.currentStrings()
                _state.update {
                    it.copy(
                        message = strings.learning.common.msgNotEnoughPracticeNotes(
                            LearningFormatters.practiceModeTitle(mode, strings),
                        ),
                    )
                }
            }
            return
        }
        _state.update {
            it.copy(
                selectedTab = StudioTab.PRACTICE,
                practice = PracticeSessionUiState(mode = mode, questions = questions),
            )
        }
    }

    fun updatePracticeTypedResponse(text: String) {
        _state.update { it.copy(practice = it.practice.copy(typedResponse = text)) }
    }

    fun checkPracticeTypedAnswer() {
        val p = _state.value.practice
        val q = p.currentQuestion ?: return
        val eval = practiceEngine.evaluateTypedResponse(q, p.typedResponse)
        _state.update { it.copy(practice = p.copy(evaluation = eval, revealed = true)) }
    }

    fun selectPracticeChoice(choiceId: String) {
        val p = _state.value.practice
        val q = p.currentQuestion ?: return
        val chosen = q.choices.firstOrNull { it.id == choiceId } ?: return
        val matchKind = if (chosen.isCorrect) AnswerMatchKind.EXACT else AnswerMatchKind.NO_MATCH
        viewModelScope.launch {
            try {
                practiceEngine.recordAttempt(q, chosen.label, matchKind, chosen.isCorrect)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
        _state.update {
            it.copy(
                practice = p.copy(
                    selectedChoiceId = choiceId,
                    revealed = true,
                    completedCount = p.completedCount + 1,
                    correctCount = p.correctCount + if (chosen.isCorrect) 1 else 0,
                ),
            )
        }
    }

    fun revealPracticeAnswer() {
        _state.update { it.copy(practice = it.practice.copy(revealed = true)) }
    }

    fun confirmPracticeSelfResult(userAcceptedCorrect: Boolean) {
        val p = _state.value.practice
        val q = p.currentQuestion ?: return
        val matchKind = p.evaluation?.matchKind ?: AnswerMatchKind.SELF_ASSESSED
        viewModelScope.launch {
            try {
                practiceEngine.recordAttempt(
                    question = q,
                    userResponse = p.typedResponse.takeIf { it.isNotBlank() },
                    matchKind = matchKind,
                    userAcceptedCorrect = userAcceptedCorrect,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
        _state.update {
            it.copy(
                practice = p.copy(
                    currentIndex = p.currentIndex + 1,
                    typedResponse = "",
                    selectedChoiceId = null,
                    evaluation = null,
                    revealed = false,
                    completedCount = p.completedCount + 1,
                    correctCount = p.correctCount + if (userAcceptedCorrect) 1 else 0,
                ),
            )
        }
    }

    fun nextPracticeQuestion() {
        val p = _state.value.practice
        _state.update {
            it.copy(
                practice = p.copy(
                    currentIndex = p.currentIndex + 1,
                    typedResponse = "",
                    selectedChoiceId = null,
                    evaluation = null,
                    revealed = false,
                ),
            )
        }
    }

    fun exitPractice() {
        _state.update { it.copy(practice = PracticeSessionUiState()) }
    }

    fun filteredNotes(): List<LearningNote> {
        val s = _state.value
        val cardsByNote = s.cards.groupBy { it.learningNoteId }
        val q = s.searchQuery.trim()
        return s.notes.filter { note ->
            val noteCards = cardsByNote[note.id].orEmpty()
            val matchesQuery = q.isEmpty() || listOf(
                note.surfaceForm,
                note.lemma,
                note.contextualMeaning,
                note.sourceSentence,
                note.tags.joinToString(" "),
            ).any { it.contains(q, ignoreCase = true) }

            val matchesDeck = s.filterDeckId == null || noteCards.any { it.deckId == s.filterDeckId }
            val matchesDoc = s.filterDocumentId == null || note.documentId == s.filterDocumentId
            val matchesLang = s.filterLanguagePair == null || "${note.sourceLanguage}-${note.targetLanguage}" == s.filterLanguagePair
            val matchesDomain = s.filterDomain == null || note.academicDomain == s.filterDomain
            val matchesTag = s.filterTag == null || s.filterTag in note.tags
            val matchesStatus = when (s.filterStatus) {
                LearningStatusFilter.ALL -> true
                LearningStatusFilter.SUSPENDED -> noteCards.any { it.suspended }
                LearningStatusFilter.NEW -> noteCards.any {
                    !it.suspended && (s.schedulingStates[it.id]?.learningState ?: LearningState.NEW) == LearningState.NEW
                }
                LearningStatusFilter.LEARNING -> noteCards.any {
                    val st = s.schedulingStates[it.id]?.learningState
                    !it.suspended && (st == LearningState.LEARNING || st == LearningState.RELEARNING)
                }
                LearningStatusFilter.DUE -> noteCards.any {
                    val st = s.schedulingStates[it.id]
                    !it.suspended && st != null && st.learningState != LearningState.NEW && st.dueAtMillis <= s.nowMillis
                }
                LearningStatusFilter.REVIEW -> noteCards.any {
                    !it.suspended && s.schedulingStates[it.id]?.learningState == LearningState.REVIEW
                }
            }

            matchesQuery && matchesDeck && matchesDoc && matchesLang && matchesDomain && matchesTag && matchesStatus
        }
    }

    private data class FiveTuple<A, B, C, D, E>(val a: A, val b: B, val c: C, val d: D, val e: E)
}
