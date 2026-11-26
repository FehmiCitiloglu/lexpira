package com.lexpira.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import com.lexpira.core.database.entity.CardSchedulingStateEntity
import com.lexpira.core.database.entity.CardTemplateEntity
import com.lexpira.core.database.entity.IncrementalReadingItemEntity
import com.lexpira.core.database.entity.LearningDeckEntity
import com.lexpira.core.database.entity.LearningNoteEntity
import com.lexpira.core.database.entity.LearningNoteTagEntity
import com.lexpira.core.database.entity.LearningSettingsEntity
import com.lexpira.core.database.entity.PracticeAttemptEntity
import com.lexpira.core.database.entity.ReviewEventEntity
import com.lexpira.core.database.entity.SchedulerPresetEntity
import com.lexpira.core.database.entity.StudyCardEntity
import com.lexpira.core.database.entity.StudySessionEntity
import com.lexpira.core.database.entity.TagEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SchedulerPresetDao {
    @Query("SELECT * FROM scheduler_presets ORDER BY isDefault DESC, name ASC")
    fun observeAll(): Flow<List<SchedulerPresetEntity>>

    @Query("SELECT * FROM scheduler_presets ORDER BY isDefault DESC, name ASC")
    suspend fun all(): List<SchedulerPresetEntity>

    @Query("SELECT * FROM scheduler_presets WHERE presetId = :presetId")
    suspend fun byId(presetId: String): SchedulerPresetEntity?

    @Upsert
    suspend fun upsert(preset: SchedulerPresetEntity)

    @Upsert
    suspend fun upsertAll(presets: List<SchedulerPresetEntity>)

    @Query("DELETE FROM scheduler_presets WHERE presetId = :presetId AND isDefault = 0")
    suspend fun deleteNonDefault(presetId: String)

    @Query("DELETE FROM scheduler_presets")
    suspend fun deleteAll()
}

@Dao
interface LearningDeckDao {
    @Query("SELECT * FROM learning_decks ORDER BY isDefault DESC, archived ASC, title ASC")
    fun observeAll(): Flow<List<LearningDeckEntity>>

    @Query("SELECT * FROM learning_decks ORDER BY isDefault DESC, archived ASC, title ASC")
    suspend fun all(): List<LearningDeckEntity>

    @Query("SELECT * FROM learning_decks WHERE deckId = :deckId")
    suspend fun byId(deckId: String): LearningDeckEntity?

    @Query("SELECT * FROM learning_decks WHERE documentId = :documentId LIMIT 1")
    suspend fun byDocumentId(documentId: String): LearningDeckEntity?

    @Upsert
    suspend fun upsert(deck: LearningDeckEntity)

    @Upsert
    suspend fun upsertAll(decks: List<LearningDeckEntity>)

    @Query("DELETE FROM learning_decks WHERE deckId = :deckId AND isDefault = 0")
    suspend fun deleteNonDefault(deckId: String)

    @Query("DELETE FROM learning_decks")
    suspend fun deleteAll()
}

@Dao
interface LearningNoteDao {
    @Query("SELECT * FROM learning_notes ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<LearningNoteEntity>>

    @Query("SELECT * FROM learning_notes ORDER BY updatedAt DESC")
    suspend fun all(): List<LearningNoteEntity>

    @Query("SELECT * FROM learning_notes WHERE noteId = :noteId")
    suspend fun byId(noteId: String): LearningNoteEntity?

    @Query("SELECT * FROM learning_notes WHERE sourceVocabularyCaptureId = :captureId LIMIT 1")
    suspend fun bySourceCaptureId(captureId: String): LearningNoteEntity?

    @Query("SELECT sourceVocabularyCaptureId FROM learning_notes WHERE sourceVocabularyCaptureId IS NOT NULL")
    suspend fun migratedCaptureIds(): List<String>

    @Query("SELECT * FROM learning_notes WHERE normalizedLemma = :normalizedLemma ORDER BY updatedAt DESC")
    suspend fun byNormalizedLemma(normalizedLemma: String): List<LearningNoteEntity>

    @Query("SELECT * FROM learning_notes WHERE documentId = :documentId ORDER BY pageIndex ASC, updatedAt DESC")
    suspend fun byDocumentId(documentId: String): List<LearningNoteEntity>

    @Query("SELECT * FROM learning_notes WHERE sourceAnnotationId = :annotationId ORDER BY updatedAt DESC")
    suspend fun bySourceAnnotationId(annotationId: String): List<LearningNoteEntity>

    @Query("SELECT * FROM learning_notes WHERE noteKind = :noteKind ORDER BY updatedAt DESC")
    suspend fun byNoteKind(noteKind: String): List<LearningNoteEntity>

    @Query("SELECT COUNT(*) FROM learning_notes")
    suspend fun count(): Int

    @Upsert
    suspend fun upsert(note: LearningNoteEntity)

    @Upsert
    suspend fun upsertAll(notes: List<LearningNoteEntity>)

    @Query("DELETE FROM learning_notes WHERE noteId = :noteId")
    suspend fun delete(noteId: String)

    @Query("DELETE FROM learning_notes")
    suspend fun deleteAll()
}

@Dao
interface CardTemplateDao {
    @Query("SELECT * FROM learning_card_templates ORDER BY sortOrder ASC")
    fun observeAll(): Flow<List<CardTemplateEntity>>

    @Query("SELECT * FROM learning_card_templates ORDER BY sortOrder ASC")
    suspend fun all(): List<CardTemplateEntity>

    @Query("SELECT * FROM learning_card_templates WHERE templateId = :templateId")
    suspend fun byId(templateId: String): CardTemplateEntity?

    @Upsert
    suspend fun upsert(template: CardTemplateEntity)

    @Upsert
    suspend fun upsertAll(templates: List<CardTemplateEntity>)
}

@Dao
interface StudyCardDao {
    @Query("SELECT * FROM study_cards ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<StudyCardEntity>>

    @Query("SELECT * FROM study_cards ORDER BY createdAt DESC")
    suspend fun all(): List<StudyCardEntity>

    @Query("SELECT * FROM study_cards WHERE cardId = :cardId")
    suspend fun byId(cardId: String): StudyCardEntity?

    @Query("SELECT * FROM study_cards WHERE learningNoteId = :noteId ORDER BY createdAt ASC")
    suspend fun forNote(noteId: String): List<StudyCardEntity>

    @Query("SELECT * FROM study_cards WHERE learningNoteId = :noteId ORDER BY createdAt ASC")
    fun observeForNote(noteId: String): Flow<List<StudyCardEntity>>

    @Query("SELECT * FROM study_cards WHERE deckId = :deckId ORDER BY createdAt DESC")
    suspend fun forDeck(deckId: String): List<StudyCardEntity>

    @Query("SELECT * FROM study_cards WHERE siblingGroupId = :siblingGroupId AND cardId != :excludeCardId")
    suspend fun siblingsOf(siblingGroupId: String, excludeCardId: String): List<StudyCardEntity>

    @Query("SELECT COUNT(*) FROM study_cards")
    suspend fun count(): Int

    @Upsert
    suspend fun upsert(card: StudyCardEntity)

    @Upsert
    suspend fun upsertAll(cards: List<StudyCardEntity>)

    @Query("UPDATE study_cards SET deckId = :targetDeckId, updatedAt = :updatedAt WHERE deckId = :fromDeckId")
    suspend fun moveAllCardsBetweenDecks(fromDeckId: String, targetDeckId: String, updatedAt: Long)

    @Query("UPDATE study_cards SET deckId = :targetDeckId, updatedAt = :updatedAt WHERE cardId = :cardId")
    suspend fun moveCardToDeck(cardId: String, targetDeckId: String, updatedAt: Long)

    @Query("UPDATE study_cards SET learningNoteId = :targetNoteId, siblingGroupId = :targetNoteId, updatedAt = :updatedAt WHERE learningNoteId = :sourceNoteId")
    suspend fun reassignCardsToNote(sourceNoteId: String, targetNoteId: String, updatedAt: Long)

    @Query("UPDATE study_cards SET suspended = :suspended, updatedAt = :updatedAt WHERE cardId = :cardId")
    suspend fun setSuspended(cardId: String, suspended: Boolean, updatedAt: Long)

    @Query("UPDATE study_cards SET buriedUntilStudyDay = :studyDay, updatedAt = :updatedAt WHERE cardId IN (:cardIds)")
    suspend fun setBuriedUntil(cardIds: List<String>, studyDay: String?, updatedAt: Long)

    @Query("DELETE FROM study_cards WHERE cardId = :cardId")
    suspend fun delete(cardId: String)
}

@Dao
interface CardSchedulingStateDao {
    @Query("SELECT * FROM card_scheduling_states")
    fun observeAll(): Flow<List<CardSchedulingStateEntity>>

    @Query("SELECT * FROM card_scheduling_states")
    suspend fun all(): List<CardSchedulingStateEntity>

    @Query("SELECT * FROM card_scheduling_states WHERE cardId = :cardId")
    suspend fun byCardId(cardId: String): CardSchedulingStateEntity?

    @Query("SELECT * FROM card_scheduling_states WHERE cardId IN (:cardIds)")
    suspend fun byCardIds(cardIds: List<String>): List<CardSchedulingStateEntity>

    @Query("SELECT COUNT(*) FROM card_scheduling_states s INNER JOIN study_cards c ON c.cardId = s.cardId WHERE c.active = 1 AND c.suspended = 0 AND (c.buriedUntilStudyDay IS NULL OR c.buriedUntilStudyDay < :todayStudyDay) AND s.learningState != 'NEW' AND s.dueAt <= :nowMillis")
    suspend fun countDueReviews(nowMillis: Long, todayStudyDay: String): Int

    @Upsert
    suspend fun upsert(state: CardSchedulingStateEntity)

    @Upsert
    suspend fun upsertAll(states: List<CardSchedulingStateEntity>)

    @Query("UPDATE card_scheduling_states SET schedulerPresetId = :presetId, updatedAt = :updatedAt WHERE cardId IN (SELECT cardId FROM study_cards WHERE deckId = :deckId)")
    suspend fun updatePresetForDeck(deckId: String, presetId: String, updatedAt: Long)
}

@Dao
interface ReviewEventDao {
    @Query("SELECT * FROM review_events WHERE undone = 0 ORDER BY reviewedAt DESC")
    fun observeActive(): Flow<List<ReviewEventEntity>>

    @Query("SELECT * FROM review_events WHERE undone = 0 ORDER BY reviewedAt ASC")
    suspend fun allActive(): List<ReviewEventEntity>

    @Query("SELECT * FROM review_events ORDER BY reviewedAt ASC")
    suspend fun allIncludingUndone(): List<ReviewEventEntity>

    @Query("SELECT * FROM review_events WHERE eventId = :eventId")
    suspend fun byId(eventId: String): ReviewEventEntity?

    @Query("SELECT * FROM review_events WHERE cardId = :cardId AND undone = 0 ORDER BY reviewedAt ASC")
    suspend fun forCardActive(cardId: String): List<ReviewEventEntity>

    @Query("SELECT * FROM review_events WHERE sessionId = :sessionId AND undone = 0 ORDER BY reviewedAt DESC LIMIT 1")
    suspend fun latestForSession(sessionId: String): ReviewEventEntity?

    @Query("SELECT COUNT(*) FROM review_events WHERE undone = 0 AND studyDay = :studyDay")
    suspend fun countForStudyDay(studyDay: String): Int

    @Query("SELECT * FROM review_events WHERE undone = 0 AND studyDay = :studyDay")
    suspend fun forStudyDayActive(studyDay: String): List<ReviewEventEntity>

    @Query(
        """
        SELECT e.* FROM review_events e
        INNER JOIN study_cards c ON c.cardId = e.cardId
        WHERE e.undone = 0 AND e.studyDay = :studyDay AND c.deckId = :deckId
        """
    )
    suspend fun forStudyDayAndDeckActive(studyDay: String, deckId: String): List<ReviewEventEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(event: ReviewEventEntity)

    @Upsert
    suspend fun upsertAll(events: List<ReviewEventEntity>)

    @Query("UPDATE review_events SET undone = 1 WHERE eventId = :eventId")
    suspend fun markUndone(eventId: String)
}

@Dao
interface StudySessionDao {
    @Query("SELECT * FROM study_sessions WHERE status IN ('ACTIVE', 'PAUSED') ORDER BY updatedAt DESC LIMIT 1")
    suspend fun latestOpen(): StudySessionEntity?

    @Query("SELECT * FROM study_sessions WHERE status IN ('ACTIVE', 'PAUSED') ORDER BY updatedAt DESC LIMIT 1")
    fun observeLatestOpen(): Flow<StudySessionEntity?>

    @Query("SELECT * FROM study_sessions WHERE sessionId = :sessionId")
    suspend fun byId(sessionId: String): StudySessionEntity?

    @Query("SELECT * FROM study_sessions ORDER BY startedAt DESC LIMIT :limit")
    suspend fun recent(limit: Int): List<StudySessionEntity>

    @Query("SELECT * FROM study_sessions ORDER BY startedAt ASC")
    suspend fun all(): List<StudySessionEntity>

    @Upsert
    suspend fun upsertAll(sessions: List<StudySessionEntity>)

    @Query("DELETE FROM study_sessions")
    suspend fun deleteAll()

    @Upsert
    suspend fun upsert(session: StudySessionEntity)
}

@Dao
interface PracticeAttemptDao {
    @Query("SELECT * FROM practice_attempts ORDER BY attemptedAt DESC")
    fun observeAll(): Flow<List<PracticeAttemptEntity>>

    @Query("SELECT * FROM practice_attempts ORDER BY attemptedAt ASC")
    suspend fun all(): List<PracticeAttemptEntity>

    @Upsert
    suspend fun upsertAll(attempts: List<PracticeAttemptEntity>)

    @Query("DELETE FROM practice_attempts")
    suspend fun deleteAll()

    @Query("SELECT * FROM practice_attempts ORDER BY attemptedAt DESC LIMIT :limit")
    suspend fun recent(limit: Int): List<PracticeAttemptEntity>

    @Query("SELECT COUNT(*) FROM practice_attempts")
    suspend fun count(): Int

    @Upsert
    suspend fun upsert(attempt: PracticeAttemptEntity)
}

@Dao
interface LearningSettingsDao {
    @Query("SELECT * FROM learning_settings WHERE settingsId = 'default'")
    fun observe(): Flow<LearningSettingsEntity?>

    @Query("SELECT * FROM learning_settings WHERE settingsId = 'default'")
    suspend fun get(): LearningSettingsEntity?

    @Upsert
    suspend fun upsert(settings: LearningSettingsEntity)
}

@Dao
interface LearningNoteTagDao {
    @Query(
        """
        SELECT t.* FROM tags t
        INNER JOIN learning_note_tags lnt ON lnt.tagId = t.tagId
        WHERE lnt.noteId = :noteId
        ORDER BY t.name ASC
        """,
    )
    suspend fun tagsForNote(noteId: String): List<TagEntity>

    @Query(
        """
        SELECT t.* FROM tags t
        INNER JOIN learning_note_tags lnt ON lnt.tagId = t.tagId
        WHERE lnt.noteId = :noteId
        ORDER BY t.name ASC
        """,
    )
    fun observeTagsForNote(noteId: String): Flow<List<TagEntity>>

    @Query("SELECT * FROM learning_note_tags")
    fun observeAllMappings(): Flow<List<LearningNoteTagEntity>>

    @Query("SELECT * FROM learning_note_tags")
    suspend fun allMappings(): List<LearningNoteTagEntity>

    @Query("SELECT noteId FROM learning_note_tags WHERE tagId = :tagId")
    suspend fun noteIdsForTag(tagId: String): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun assign(mapping: LearningNoteTagEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun assignAll(mappings: List<LearningNoteTagEntity>)

    @Query("DELETE FROM learning_note_tags WHERE noteId = :noteId AND tagId = :tagId")
    suspend fun unassign(noteId: String, tagId: String)

    @Query("DELETE FROM learning_note_tags WHERE noteId = :noteId")
    suspend fun clearForNote(noteId: String)

    @Query("DELETE FROM learning_note_tags")
    suspend fun deleteAll()
}

@Dao
interface IncrementalReadingDao {
    @Query("SELECT * FROM incremental_reading_items ORDER BY CASE WHEN status = 'ACTIVE' THEN 0 WHEN status = 'EXTRACTED' THEN 1 ELSE 2 END, priority DESC, dueAt ASC")
    fun observeAll(): Flow<List<IncrementalReadingItemEntity>>

    @Query("SELECT * FROM incremental_reading_items WHERE status = 'ACTIVE' ORDER BY dueAt ASC, priority DESC")
    fun observeActive(): Flow<List<IncrementalReadingItemEntity>>

    @Query("SELECT * FROM incremental_reading_items ORDER BY priority DESC, dueAt ASC")
    suspend fun all(): List<IncrementalReadingItemEntity>

    @Query("SELECT * FROM incremental_reading_items WHERE itemId = :itemId")
    suspend fun byId(itemId: String): IncrementalReadingItemEntity?

    @Query("SELECT * FROM incremental_reading_items WHERE annotationId = :annotationId LIMIT 1")
    suspend fun byAnnotationId(annotationId: String): IncrementalReadingItemEntity?

    @Query("SELECT * FROM incremental_reading_items WHERE documentId = :documentId ORDER BY pageIndex ASC, priority DESC")
    suspend fun byDocumentId(documentId: String): List<IncrementalReadingItemEntity>

    @Query("SELECT COUNT(*) FROM incremental_reading_items WHERE status = 'ACTIVE' AND dueAt <= :nowMillis")
    suspend fun countDue(nowMillis: Long): Int

    @Upsert
    suspend fun upsert(item: IncrementalReadingItemEntity)

    @Upsert
    suspend fun upsertAll(items: List<IncrementalReadingItemEntity>)

    @Query("DELETE FROM incremental_reading_items WHERE itemId = :itemId")
    suspend fun delete(itemId: String)

    @Query("DELETE FROM incremental_reading_items")
    suspend fun deleteAll()
}
