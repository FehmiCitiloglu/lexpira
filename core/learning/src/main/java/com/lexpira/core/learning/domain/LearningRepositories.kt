package com.lexpira.core.learning.domain

import com.lexpira.core.common.AppResult
import com.lexpira.core.dictionary.domain.VocabularyCapture
import com.lexpira.core.learning.scheduler.SchedulerMemoryState
import com.lexpira.core.learning.scheduler.SchedulerPreset
import kotlinx.coroutines.flow.Flow

/**
 * Required conceptual repository and service contracts for Phase 5 (Section 4).
 */

interface LearningNoteRepository {
    fun observeAll(): Flow<List<LearningNote>>
    suspend fun all(): List<LearningNote>
    suspend fun byId(noteId: String): LearningNote?
    suspend fun bySourceCaptureId(captureId: String): LearningNote?
    suspend fun byNormalizedLemma(normalizedLemma: String): List<LearningNote>
    suspend fun byDocumentId(documentId: String): List<LearningNote>
    suspend fun upsert(note: LearningNote): AppResult<LearningNote>
    suspend fun delete(noteId: String): AppResult<Unit>
    suspend fun detectDuplicates(candidate: LearningNote): List<DuplicateCandidate>
    /** Non-destructively merges [sourceNoteId] into [targetNoteId], keeping all cards and review history. */
    suspend fun mergeNotes(sourceNoteId: String, targetNoteId: String): AppResult<MergeNotesResult>
}

interface StudyCardRepository {
    fun observeAll(): Flow<List<StudyCard>>
    fun observeSchedulingStates(): Flow<Map<String, SchedulerMemoryState>>
    fun observeForNote(noteId: String): Flow<List<StudyCard>>
    suspend fun all(): List<StudyCard>
    suspend fun byId(cardId: String): StudyCard?
    suspend fun forNote(noteId: String): List<StudyCard>
    suspend fun forDeck(deckId: String): List<StudyCard>
    suspend fun schedulingState(cardId: String): SchedulerMemoryState?
    suspend fun createCardWithInitialState(card: StudyCard, presetId: String): AppResult<StudyCard>
    suspend fun updateCard(card: StudyCard): AppResult<StudyCard>
    suspend fun moveCardToDeck(cardId: String, targetDeckId: String): AppResult<Unit>
    suspend fun setSuspended(cardId: String, suspended: Boolean): AppResult<Unit>
    /** Resets a card's scheduling state back to NEW only with explicit confirmation flag. */
    suspend fun resetScheduling(cardId: String, confirmed: Boolean): AppResult<SchedulerMemoryState>
    suspend fun deleteCard(cardId: String): AppResult<Unit>
}

interface ReviewHistoryRepository {
    fun observeActiveEvents(): Flow<List<ReviewEvent>>
    suspend fun allActiveEvents(): List<ReviewEvent>
    suspend fun eventsForCard(cardId: String): List<ReviewEvent>
    suspend fun latestEventForSession(sessionId: String): ReviewEvent?
    suspend fun countReviewsForStudyDay(studyDay: String): Int
}

interface DeckRepository {
    fun observeDecks(): Flow<List<LearningDeck>>
    fun observePresets(): Flow<List<SchedulerPreset>>
    suspend fun allDecks(): List<LearningDeck>
    suspend fun deckById(deckId: String): LearningDeck?
    suspend fun ensureDefaults(): Pair<LearningDeck, SchedulerPreset>
    suspend fun saveDeck(deck: LearningDeck): AppResult<LearningDeck>
    /**
     * Deletes a non-default deck WITHOUT destroying learning notes or review history:
     * all cards in the deleted deck are moved safely to [fallbackDeckId].
     */
    suspend fun deleteDeckPreservingNotes(
        deckId: String,
        fallbackDeckId: String = LearningDeck.DEFAULT_DECK_ID,
    ): AppResult<Int>

    suspend fun allPresets(): List<SchedulerPreset>
    suspend fun presetById(presetId: String): SchedulerPreset?
    suspend fun savePreset(preset: SchedulerPreset): AppResult<SchedulerPreset>
    suspend fun deleteNonDefaultPreset(presetId: String): AppResult<Unit>
    suspend fun assignPresetToDeck(deckId: String, presetId: String, replayHistory: Boolean = false): AppResult<Int>
}

interface CardTemplateRepository {
    fun observeTemplates(): Flow<List<CardTemplate>>
    suspend fun allTemplates(): List<CardTemplate>
    suspend fun ensureDefaultTemplates(): List<CardTemplate>
    suspend fun setTemplateEnabled(templateId: String, enabled: Boolean): AppResult<Unit>
    suspend fun saveTemplate(template: CardTemplate): AppResult<CardTemplate>
}

interface LearningSettingsRepository {
    fun observeSettings(): Flow<LearningSettings>
    suspend fun getSettings(): LearningSettings
    suspend fun updateSettings(transform: (LearningSettings) -> LearningSettings): LearningSettings
}

interface LearningStatisticsRepository {
    suspend fun computeAnalytics(deckId: String? = null): LearningAnalyticsSnapshot
    fun observeAnalytics(deckId: String? = null): Flow<LearningAnalyticsSnapshot>
}

/**
 * High-level facade coordinating Phase 4 capture migration, note/card creation,
 * deck summaries, and defaults initialization.
 */
interface LearningRepository {
    suspend fun ensureInitialized()
    suspend fun unmigratedCaptures(): List<VocabularyCapture>
    suspend fun convertCaptureToNoteAndCards(
        capture: VocabularyCapture,
        deckId: String? = null,
        selectedCardTypes: Set<CardType>? = null,
        duplicateAction: DuplicateResolutionAction = DuplicateResolutionAction.CREATE_NEW_SENSE,
        targetExistingNoteId: String? = null,
    ): AppResult<Pair<LearningNote, List<StudyCard>>>

    suspend fun migrateAllPendingCaptures(deckId: String? = null): AppResult<Int>
    fun observeDeckSummaries(): Flow<List<DeckSummary>>
    suspend fun cardWithDetails(cardId: String): StudyCardWithDetails?
}

enum class ExportFormat {
    CSV,
    TSV,
    ANKI_TEXT_BASIC,
    ANKI_TEXT_REVERSED,
    ANKI_TEXT_CLOZE,
    ANKI_APKG,
    JSON_BACKUP,
}

data class DeckExportResult(
    val format: ExportFormat,
    val suggestedFileName: String,
    val mimeType: String,
    val content: String,
    val noteCount: Int,
    val cardCount: Int,
    val warnings: List<String> = emptyList(),
    val binaryContent: ByteArray? = null,
    val mediaCount: Int = 0,
)

data class DeckImportResult(
    val importedNotes: Int,
    val importedCards: Int,
    val skippedDuplicates: Int,
    val warnings: List<String> = emptyList(),
)

interface DeckExportService {
    suspend fun export(format: ExportFormat, deckId: String? = null): AppResult<DeckExportResult>
}

interface DeckImportService {
    suspend fun importDelimited(
        content: String,
        delimiter: Char,
        targetDeckId: String,
    ): AppResult<DeckImportResult>

    suspend fun importApkg(
        archiveBytes: ByteArray,
        targetDeckId: String,
    ): AppResult<DeckImportResult>

    suspend fun importAnkiHeaderedTsv(
        content: String,
        targetDeckId: String,
    ): AppResult<DeckImportResult>
}
