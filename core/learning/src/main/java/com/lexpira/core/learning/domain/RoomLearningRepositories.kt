package com.lexpira.core.learning.domain

import androidx.room.withTransaction
import com.lexpira.core.annotation.repository.TagNormalizer
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.LearningNoteTagEntity
import com.lexpira.core.database.entity.TagEntity
import com.lexpira.core.dictionary.domain.LexicalProvenance
import com.lexpira.core.dictionary.domain.PartOfSpeech
import com.lexpira.core.dictionary.domain.VocabularyCapture
import com.lexpira.core.dictionary.domain.VocabularyCaptureRepository
import com.lexpira.core.dictionary.domain.WordNormalizer
import com.lexpira.core.dictionary.provider.BuiltInAcademicLexicon
import com.lexpira.core.learning.scheduler.HistoricalReviewRecord
import com.lexpira.core.learning.scheduler.LearningState
import com.lexpira.core.learning.scheduler.SchedulerConfiguration
import com.lexpira.core.learning.scheduler.SchedulerMemoryState
import com.lexpira.core.learning.scheduler.SchedulerPreset
import com.lexpira.core.learning.scheduler.SchedulerVersion
import com.lexpira.core.learning.scheduler.SpacedRepetitionScheduler
import com.lexpira.core.learning.scheduler.StudyDayClock
import com.lexpira.core.learning.templates.BuiltInCardTemplates
import com.lexpira.core.learning.templates.CardGenerationService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

private suspend fun <T> safeDb(message: String, block: suspend () -> T): AppResult<T> = try {
    AppResult.ok(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    AppResult.err(AppError.Storage(message, e))
}

@Singleton
class RoomLearningNoteRepository @Inject constructor(
    private val db: LexpiraDatabase,
    private val normalizer: WordNormalizer,
    private val clock: StudyDayClock,
) : LearningNoteRepository {

    override fun observeAll(): Flow<List<LearningNote>> = combine(
        db.learningNoteDao().observeAll(),
        db.learningNoteTagDao().observeAllMappings(),
        db.tagDao().observeAll(),
    ) { rows, mappings, allTags ->
        val tagNameById = allTags.associate { it.tagId to it.normalizedName }
        val tagsByNoteId = mappings.groupBy({ it.noteId }) { tagNameById[it.tagId] }
            .mapValues { (_, list) -> list.filterNotNull().distinct().sorted() }
        val useFallbackJson = mappings.isEmpty() && allTags.isEmpty()
        rows.map { row ->
            val joinedTags = tagsByNoteId[row.noteId]
            if (joinedTags != null) {
                LearningEntityMappers.toDomain(row, unifiedTagNames = joinedTags)
            } else if (useFallbackJson) {
                LearningEntityMappers.toDomain(row)
            } else {
                LearningEntityMappers.toDomain(row, unifiedTagNames = emptyList())
            }
        }
    }

    override suspend fun all(): List<LearningNote> {
        val rows = db.learningNoteDao().all()
        val tagNameById = db.tagDao().all().associate { it.tagId to it.normalizedName }
        val tagsByNoteId = db.learningNoteTagDao().allMappings()
            .groupBy({ it.noteId }) { tagNameById[it.tagId] }
            .mapValues { (_, list) -> list.filterNotNull().distinct().sorted() }
        return rows.map { row ->
            val joined = tagsByNoteId[row.noteId]
            if (joined != null) {
                LearningEntityMappers.toDomain(row, unifiedTagNames = joined)
            } else {
                LearningEntityMappers.toDomain(row)
            }
        }
    }

    override suspend fun byId(noteId: String): LearningNote? {
        val row = db.learningNoteDao().byId(noteId) ?: return null
        val unified = db.learningNoteTagDao().tagsForNote(noteId).map { it.normalizedName }.distinct()
        return if (unified.isNotEmpty()) {
            LearningEntityMappers.toDomain(row, unifiedTagNames = unified)
        } else {
            LearningEntityMappers.toDomain(row)
        }
    }

    override suspend fun bySourceCaptureId(captureId: String): LearningNote? =
        db.learningNoteDao().bySourceCaptureId(captureId)?.let { byId(it.noteId) }

    override suspend fun byNormalizedLemma(normalizedLemma: String): List<LearningNote> =
        db.learningNoteDao().byNormalizedLemma(normalizedLemma).map(LearningEntityMappers::toDomain)

    override suspend fun byDocumentId(documentId: String): List<LearningNote> =
        db.learningNoteDao().byDocumentId(documentId).map(LearningEntityMappers::toDomain)

    override suspend fun upsert(note: LearningNote): AppResult<LearningNote> = safeDb("Could not save learning note") {
        require(note.id.isNotBlank())
        val effectiveSurface = note.surfaceForm.trim()
            .ifBlank { note.promptFront?.trim().orEmpty() }
            .ifBlank { note.lemma.trim() }
        val effectiveLemma = note.lemma.trim().ifBlank { effectiveSurface }
        val effectiveMeaning = note.contextualMeaning.trim()
            .ifBlank { note.answerBack?.trim().orEmpty() }
            .ifBlank { note.formulaLatex?.trim().orEmpty() }
            .ifBlank { note.occlusionMasks.mapNotNull { it.label.trim().takeIf { l -> l.isNotEmpty() } }.joinToString(" · ") }
            .ifBlank { if (note.noteKind == LearningNoteKind.IMAGE_OCCLUSION) "Image Occlusion" else "" }
        require(effectiveLemma.isNotBlank() && effectiveSurface.isNotBlank())
        require(effectiveMeaning.isNotBlank())
        val normalized = normalizer.normalize(effectiveLemma, note.sourceLanguage)
        val now = clock.nowMillis()
        val displayTags = note.tags.map { TagNormalizer.displayName(it) }.filter { it.isNotEmpty() }
        val normalizedTags = displayTags.map { TagNormalizer.normalize(it) }.distinct()
        val clean = note.copy(
            lemma = effectiveLemma,
            surfaceForm = effectiveSurface,
            contextualMeaning = effectiveMeaning,
            normalizedLemma = normalized,
            tags = normalizedTags,
            updatedAt = now,
        )
        db.withTransaction {
            db.learningNoteDao().upsert(LearningEntityMappers.toEntity(clean))
            syncUnifiedTags(noteId = clean.id, displayTags = displayTags, nowMillis = now)
        }
        clean
    }

    private suspend fun syncUnifiedTags(noteId: String, displayTags: List<String>, nowMillis: Long) {
        val tagDao = db.tagDao()
        val noteTagDao = db.learningNoteTagDao()
        noteTagDao.clearForNote(noteId)
        val seenNormalized = HashSet<String>()
        for (display in displayTags) {
            val norm = TagNormalizer.normalize(display)
            if (norm.isEmpty() || !seenNormalized.add(norm)) continue
            val existing = tagDao.byNormalizedName(norm)
            val tagId = if (existing != null) {
                existing.tagId
            } else {
                val newId = "tag-${UUID.randomUUID()}"
                tagDao.insertIgnore(
                    TagEntity(
                        tagId = newId,
                        name = display,
                        normalizedName = norm,
                        colorArgb = null,
                        createdAt = nowMillis,
                    ),
                )
                tagDao.byNormalizedName(norm)?.tagId ?: newId
            }
            noteTagDao.assign(LearningNoteTagEntity(noteId = noteId, tagId = tagId))
        }
    }

    override suspend fun delete(noteId: String): AppResult<Unit> = safeDb("Could not delete learning note") {
        db.learningNoteDao().delete(noteId)
    }

    /**
     * Sense-aware duplicate detection (Section 7).
     * Never silently merges distinct lexical senses; reports exact match reasons so
     * the user chooses whether to reuse, add an example, create a new sense, or keep separate.
     */
    override suspend fun detectDuplicates(candidate: LearningNote): List<DuplicateCandidate> {
        val norm = normalizer.normalize(candidate.lemma, candidate.sourceLanguage)
        val sameLemma = db.learningNoteDao().byNormalizedLemma(norm)
            .map(LearningEntityMappers::toDomain)
            .filter {
                it.id != candidate.id &&
                    it.sourceLanguage.equals(candidate.sourceLanguage, ignoreCase = true) &&
                    it.targetLanguage.equals(candidate.targetLanguage, ignoreCase = true)
            }
        if (sameLemma.isEmpty()) return emptyList()

        val result = mutableListOf<DuplicateCandidate>()
        for (existing in sameLemma) {
            val reasons = mutableSetOf<DuplicateMatchReason>()
            val sameSenseId = candidate.lexicalSenseId != null &&
                existing.lexicalSenseId != null &&
                candidate.lexicalSenseId == existing.lexicalSenseId
            val sameMeaning = existing.contextualMeaning.trim()
                .equals(candidate.contextualMeaning.trim(), ignoreCase = true)
            val sameContext = candidate.sourceSentence.isNotBlank() &&
                existing.sourceSentence.trim().equals(candidate.sourceSentence.trim(), ignoreCase = true)

            if (sameSenseId) reasons += DuplicateMatchReason.SAME_LEMMA_AND_SENSE
            if (sameMeaning) reasons += DuplicateMatchReason.SAME_LEMMA_SAME_MEANING
            if (!sameSenseId && !sameMeaning) reasons += DuplicateMatchReason.SAME_LEMMA_DIFFERENT_SENSE
            if (sameContext) reasons += DuplicateMatchReason.SAME_SOURCE_CONTEXT

            val existingCards = db.studyCardDao().forNote(existing.id).map(LearningEntityMappers::toDomain)
            result += DuplicateCandidate(
                existingNote = existing,
                reasons = reasons,
                existingCardTypes = existingCards.map { it.cardType }.toSet(),
                existingDeckIds = existingCards.map { it.deckId }.toSet(),
            )
        }
        return result
    }

    /**
     * Intentionally merges [sourceNoteId] into [targetNoteId] without destroying review history (Section 7):
     * - Preserves verbatim [targetNote.sourceSentence] untouched.
     * - Appends [sourceNote.sourceSentence] as an [AdditionalExample] when distinct.
     * - Re-points all study cards (and therefore all their review events & scheduling states) to [targetNoteId].
     * - Merges alternative meanings, synonyms, tags, and provenance non-destructively.
     */
    override suspend fun mergeNotes(sourceNoteId: String, targetNoteId: String): AppResult<MergeNotesResult> =
        safeDb("Could not merge learning notes") {
            require(sourceNoteId != targetNoteId) { "Cannot merge a note into itself." }
            db.withTransaction {
                val sourceEntity = db.learningNoteDao().byId(sourceNoteId)
                    ?: error("Source learning note not found")
                val targetEntity = db.learningNoteDao().byId(targetNoteId)
                    ?: error("Target learning note not found")
                val source = LearningEntityMappers.toDomain(sourceEntity)
                val target = LearningEntityMappers.toDomain(targetEntity)
                val now = clock.nowMillis()

                val sourceCards = db.studyCardDao().forNote(sourceNoteId)
                var preservedEvents = 0
                for (c in sourceCards) {
                    preservedEvents += db.reviewEventDao().forCardActive(c.cardId).size
                }

                // Reassign cards BEFORE deleting source note so FK CASCADE never removes cards or reviews.
                db.studyCardDao().reassignCardsToNote(sourceNoteId, targetNoteId, now)

                val extraExamples = target.additionalExamples.toMutableList()
                var addedExamples = 0
                val existingSentences = (listOf(target.sourceSentence) + extraExamples.map { it.sentence })
                    .map { it.trim().lowercase(Locale.ROOT) }.toSet()

                if (source.sourceSentence.isNotBlank() &&
                    source.sourceSentence.trim().lowercase(Locale.ROOT) !in existingSentences
                ) {
                    extraExamples += AdditionalExample(
                        id = UUID.randomUUID().toString(),
                        sentence = source.sourceSentence,
                        translation = source.translatedSentence,
                        documentId = source.documentId,
                        documentTitle = source.documentTitleSnapshot,
                        pageIndex = source.pageIndex,
                        provenance = source.providerProvenance.firstOrNull()
                            ?: LexicalProvenance.UserAuthored(now),
                        createdAt = source.createdAt,
                    )
                    addedExamples++
                }
                for (ex in source.additionalExamples) {
                    if (ex.sentence.trim().lowercase(Locale.ROOT) !in existingSentences) {
                        extraExamples += ex
                        addedExamples++
                    }
                }

                val mergedTarget = target.copy(
                    alternativeMeanings = (target.alternativeMeanings + source.alternativeMeanings +
                        listOfNotNull(
                            source.contextualMeaning.takeUnless {
                                it.equals(target.contextualMeaning, ignoreCase = true)
                            },
                        )).distinctBy { it.lowercase(Locale.ROOT) },
                    synonyms = (target.synonyms + source.synonyms).distinctBy { it.lowercase(Locale.ROOT) },
                    additionalExamples = extraExamples,
                    tags = (target.tags + source.tags).distinct(),
                    providerProvenance = (target.providerProvenance + source.providerProvenance).distinct(),
                    updatedAt = now,
                )

                db.learningNoteDao().upsert(LearningEntityMappers.toEntity(mergedTarget))
                syncUnifiedTags(mergedTarget.id, mergedTarget.tags, now)
                db.learningNoteDao().delete(sourceNoteId)

                MergeNotesResult(
                    targetNote = mergedTarget,
                    movedCardIds = sourceCards.map { it.cardId },
                    preservedReviewEventCount = preservedEvents,
                    addedExamplesCount = addedExamples,
                )
            }
        }
}

@Singleton
class RoomStudyCardRepository @Inject constructor(
    private val db: LexpiraDatabase,
    private val clock: StudyDayClock,
) : StudyCardRepository {

    override fun observeAll(): Flow<List<StudyCard>> =
        db.studyCardDao().observeAll().map { it.map(LearningEntityMappers::toDomain) }

    override fun observeSchedulingStates(): Flow<Map<String, SchedulerMemoryState>> =
        db.cardSchedulingStateDao().observeAll().map { rows ->
            rows.associate { it.cardId to LearningEntityMappers.toDomain(it) }
        }

    override fun observeForNote(noteId: String): Flow<List<StudyCard>> =
        db.studyCardDao().observeForNote(noteId).map { it.map(LearningEntityMappers::toDomain) }

    override suspend fun all(): List<StudyCard> =
        db.studyCardDao().all().map(LearningEntityMappers::toDomain)

    override suspend fun byId(cardId: String): StudyCard? =
        db.studyCardDao().byId(cardId)?.let(LearningEntityMappers::toDomain)

    override suspend fun forNote(noteId: String): List<StudyCard> =
        db.studyCardDao().forNote(noteId).map(LearningEntityMappers::toDomain)

    override suspend fun forDeck(deckId: String): List<StudyCard> =
        db.studyCardDao().forDeck(deckId).map(LearningEntityMappers::toDomain)

    override suspend fun schedulingState(cardId: String): SchedulerMemoryState? =
        db.cardSchedulingStateDao().byCardId(cardId)?.let(LearningEntityMappers::toDomain)

    override suspend fun createCardWithInitialState(card: StudyCard, presetId: String): AppResult<StudyCard> =
        safeDb("Could not create study card") {
            val now = clock.nowMillis()
            val preset = db.schedulerPresetDao().byId(presetId)?.let(LearningEntityMappers::toDomain)
            val versionId = preset?.configuration?.schedulerVersion?.id ?: SchedulerVersion.FSRS_6_1_0.id
            val initialState = SchedulerMemoryState(
                stability = null,
                difficulty = null,
                learningState = LearningState.NEW,
                learningStep = null,
                lastReviewAtMillis = null,
                dueAtMillis = now,
                scheduledIntervalMs = 0L,
                reviewCount = 0,
                lapseCount = 0,
                schedulerVersion = versionId,
                schedulerPresetId = presetId,
                updatedAtMillis = now,
            )
            db.withTransaction {
                db.studyCardDao().upsert(LearningEntityMappers.toEntity(card))
                db.cardSchedulingStateDao().upsert(LearningEntityMappers.toEntity(card.id, initialState))
            }
            card
        }

    override suspend fun updateCard(card: StudyCard): AppResult<StudyCard> = safeDb("Could not update study card") {
        val updated = card.copy(updatedAt = clock.nowMillis())
        db.studyCardDao().upsert(LearningEntityMappers.toEntity(updated))
        updated
    }

    override suspend fun moveCardToDeck(cardId: String, targetDeckId: String): AppResult<Unit> =
        safeDb("Could not move card to deck") {
            db.withTransaction {
                val deck = db.learningDeckDao().byId(targetDeckId) ?: error("Target deck not found")
                val now = clock.nowMillis()
                db.studyCardDao().moveCardToDeck(cardId, targetDeckId, now)
                // Keep existing FSRS memory state & review history intact; associate future reviews with the target deck's preset.
                val state = db.cardSchedulingStateDao().byCardId(cardId)
                if (state != null) {
                    db.cardSchedulingStateDao().upsert(
                        state.copy(schedulerPresetId = deck.schedulerPresetId, updatedAt = now),
                    )
                }
            }
        }

    override suspend fun setSuspended(cardId: String, suspended: Boolean): AppResult<Unit> =
        safeDb("Could not update card suspension") {
            db.studyCardDao().setSuspended(cardId, suspended, clock.nowMillis())
        }

    override suspend fun resetScheduling(cardId: String, confirmed: Boolean): AppResult<SchedulerMemoryState> =
        safeDb("Could not reset card schedule") {
            require(confirmed) { "Explicit confirmation is required before resetting card scheduling state." }
            val now = clock.nowMillis()
            val existing = db.cardSchedulingStateDao().byCardId(cardId)
            val reset = SchedulerMemoryState(
                stability = null,
                difficulty = null,
                learningState = LearningState.NEW,
                learningStep = null,
                lastReviewAtMillis = null,
                dueAtMillis = now,
                scheduledIntervalMs = 0L,
                reviewCount = 0,
                lapseCount = 0,
                schedulerVersion = existing?.schedulerVersion ?: SchedulerVersion.FSRS_6_1_0.id,
                schedulerPresetId = existing?.schedulerPresetId ?: SchedulerPreset.DEFAULT_PRESET_ID,
                schedulerSpecificState = mapOf("manualResetAt" to now.toString()),
                updatedAtMillis = now,
            )
            db.cardSchedulingStateDao().upsert(LearningEntityMappers.toEntity(cardId, reset))
            reset
        }

    override suspend fun deleteCard(cardId: String): AppResult<Unit> = safeDb("Could not delete card") {
        db.studyCardDao().delete(cardId)
    }
}

@Singleton
class RoomReviewHistoryRepository @Inject constructor(
    private val db: LexpiraDatabase,
) : ReviewHistoryRepository {

    override fun observeActiveEvents(): Flow<List<ReviewEvent>> =
        db.reviewEventDao().observeActive().map { it.map(LearningEntityMappers::toDomain) }

    override suspend fun allActiveEvents(): List<ReviewEvent> =
        db.reviewEventDao().allActive().map(LearningEntityMappers::toDomain)

    override suspend fun eventsForCard(cardId: String): List<ReviewEvent> =
        db.reviewEventDao().forCardActive(cardId).map(LearningEntityMappers::toDomain)

    override suspend fun latestEventForSession(sessionId: String): ReviewEvent? =
        db.reviewEventDao().latestForSession(sessionId)?.let(LearningEntityMappers::toDomain)

    override suspend fun countReviewsForStudyDay(studyDay: String): Int =
        db.reviewEventDao().countForStudyDay(studyDay)
}

@Singleton
class RoomDeckRepository @Inject constructor(
    private val db: LexpiraDatabase,
    private val scheduler: SpacedRepetitionScheduler,
    private val clock: StudyDayClock,
) : DeckRepository {

    override fun observeDecks(): Flow<List<LearningDeck>> =
        db.learningDeckDao().observeAll().map { it.map(LearningEntityMappers::toDomain) }

    override fun observePresets(): Flow<List<SchedulerPreset>> =
        db.schedulerPresetDao().observeAll().map { it.map(LearningEntityMappers::toDomain) }

    override suspend fun allDecks(): List<LearningDeck> =
        db.learningDeckDao().all().map(LearningEntityMappers::toDomain)

    override suspend fun deckById(deckId: String): LearningDeck? =
        db.learningDeckDao().byId(deckId)?.let(LearningEntityMappers::toDomain)

    override suspend fun ensureDefaults(): Pair<LearningDeck, SchedulerPreset> {
        val now = clock.nowMillis()
        val existingPreset = db.schedulerPresetDao().byId(SchedulerPreset.DEFAULT_PRESET_ID)
        val preset = if (existingPreset != null) {
            LearningEntityMappers.toDomain(existingPreset)
        } else {
            val defaultPreset = SchedulerPreset(
                id = SchedulerPreset.DEFAULT_PRESET_ID,
                name = "FSRS-6 Standard (90% retention)",
                configuration = SchedulerConfiguration(),
                isDefault = true,
                createdAt = now,
                updatedAt = now,
            )
            db.schedulerPresetDao().upsert(LearningEntityMappers.toEntity(defaultPreset))
            defaultPreset
        }

        val existingDeck = db.learningDeckDao().byId(LearningDeck.DEFAULT_DECK_ID)
        val deck = if (existingDeck != null) {
            LearningEntityMappers.toDomain(existingDeck)
        } else {
            val defaultDeck = LearningDeck(
                id = LearningDeck.DEFAULT_DECK_ID,
                title = "Academic Vocabulary",
                description = "Default deck for vocabulary saved from academic PDFs.",
                schedulerPresetId = preset.id,
                isDefault = true,
                createdAt = now,
                updatedAt = now,
            )
            db.learningDeckDao().upsert(LearningEntityMappers.toEntity(defaultDeck))
            defaultDeck
        }
        return deck to preset
    }

    override suspend fun saveDeck(deck: LearningDeck): AppResult<LearningDeck> = safeDb("Could not save deck") {
        require(deck.id.isNotBlank() && deck.title.isNotBlank())
        val updated = deck.copy(updatedAt = clock.nowMillis())
        db.learningDeckDao().upsert(LearningEntityMappers.toEntity(updated))
        updated
    }

    override suspend fun deleteDeckPreservingNotes(deckId: String, fallbackDeckId: String): AppResult<Int> =
        safeDb("Could not delete deck") {
            require(deckId != fallbackDeckId) { "Cannot delete the default deck." }
            db.withTransaction {
                ensureDefaults()
                val deck = db.learningDeckDao().byId(deckId) ?: return@withTransaction 0
                require(!deck.isDefault) { "Default deck cannot be deleted." }
                val fallback = db.learningDeckDao().byId(fallbackDeckId)
                    ?: error("Fallback deck not found")
                val movedCount = db.studyCardDao().forDeck(deckId).size
                val now = clock.nowMillis()
                db.studyCardDao().moveAllCardsBetweenDecks(deckId, fallback.deckId, now)
                db.cardSchedulingStateDao().updatePresetForDeck(fallback.deckId, fallback.schedulerPresetId, now)
                db.learningDeckDao().deleteNonDefault(deckId)
                movedCount
            }
        }

    override suspend fun allPresets(): List<SchedulerPreset> =
        db.schedulerPresetDao().all().map(LearningEntityMappers::toDomain)

    override suspend fun presetById(presetId: String): SchedulerPreset? =
        db.schedulerPresetDao().byId(presetId)?.let(LearningEntityMappers::toDomain)

    override suspend fun savePreset(preset: SchedulerPreset): AppResult<SchedulerPreset> =
        safeDb("Invalid or unsaveable scheduler preset") {
            scheduler.validateConfiguration(preset.configuration).getOrThrow()
            val updated = preset.copy(updatedAt = clock.nowMillis())
            db.schedulerPresetDao().upsert(LearningEntityMappers.toEntity(updated))
            updated
        }

    override suspend fun deleteNonDefaultPreset(presetId: String): AppResult<Unit> =
        safeDb("Could not delete scheduler preset") {
            db.withTransaction {
                val target = db.schedulerPresetDao().byId(presetId) ?: return@withTransaction
                require(!target.isDefault) { "Default scheduler preset cannot be deleted." }
                val (_, defaultPreset) = ensureDefaults()
                val now = clock.nowMillis()
                // Reassign any decks using this preset back to the default preset cleanly.
                val decksUsing = db.learningDeckDao().all().filter { it.schedulerPresetId == presetId }
                for (d in decksUsing) {
                    db.learningDeckDao().upsert(d.copy(schedulerPresetId = defaultPreset.id, updatedAt = now))
                    db.cardSchedulingStateDao().updatePresetForDeck(d.deckId, defaultPreset.id, now)
                }
                db.schedulerPresetDao().deleteNonDefault(presetId)
            }
        }

    override suspend fun assignPresetToDeck(
        deckId: String,
        presetId: String,
        replayHistory: Boolean,
    ): AppResult<Int> = safeDb("Could not assign preset to deck") {
        db.withTransaction {
            val deck = db.learningDeckDao().byId(deckId) ?: error("Deck not found")
            val presetEntity = db.schedulerPresetDao().byId(presetId) ?: error("Preset not found")
            val preset = LearningEntityMappers.toDomain(presetEntity)
            scheduler.validateConfiguration(preset.configuration).getOrThrow()
            val now = clock.nowMillis()
            db.learningDeckDao().upsert(deck.copy(schedulerPresetId = presetId, updatedAt = now))

            val cards = db.studyCardDao().forDeck(deckId)
            if (replayHistory) {
                for (card in cards) {
                    val events = db.reviewEventDao().forCardActive(card.cardId)
                    val records = events.map {
                        HistoricalReviewRecord(
                            grade = LearningEntityMappers.toDomain(it).grade,
                            reviewedAtMillis = it.reviewedAt,
                        )
                    }
                    val replayed = scheduler.replayHistory(
                        cardId = card.cardId,
                        createdAt = Instant.ofEpochMilli(card.createdAt),
                        reviews = records,
                        configuration = preset.configuration,
                        presetId = presetId,
                    )
                    db.cardSchedulingStateDao().upsert(LearningEntityMappers.toEntity(card.cardId, replayed))
                }
            } else {
                db.cardSchedulingStateDao().updatePresetForDeck(deckId, presetId, now)
            }
            cards.size
        }
    }
}

@Singleton
class RoomCardTemplateRepository @Inject constructor(
    private val db: LexpiraDatabase,
    private val clock: StudyDayClock,
) : CardTemplateRepository {

    override fun observeTemplates(): Flow<List<CardTemplate>> =
        db.cardTemplateDao().observeAll().map { it.map(LearningEntityMappers::toDomain) }

    override suspend fun allTemplates(): List<CardTemplate> =
        db.cardTemplateDao().all().map(LearningEntityMappers::toDomain)

    override suspend fun ensureDefaultTemplates(): List<CardTemplate> {
        val existing = db.cardTemplateDao().all()
        val existingIds = existing.mapTo(HashSet(existing.size)) { it.templateId }
        val defaults = BuiltInCardTemplates.defaults(clock.nowMillis())
        val missing = defaults.filter { it.id !in existingIds }
        if (missing.isNotEmpty()) {
            db.cardTemplateDao().upsertAll(missing.map(LearningEntityMappers::toEntity))
            return (existing.map(LearningEntityMappers::toDomain) + missing).sortedBy { it.sortOrder }
        }
        return existing.map(LearningEntityMappers::toDomain)
    }

    override suspend fun setTemplateEnabled(templateId: String, enabled: Boolean): AppResult<Unit> =
        safeDb("Could not update template") {
            val row = db.cardTemplateDao().byId(templateId) ?: error("Template not found")
            db.cardTemplateDao().upsert(row.copy(enabled = enabled, updatedAt = clock.nowMillis()))
        }

    override suspend fun saveTemplate(template: CardTemplate): AppResult<CardTemplate> =
        safeDb("Could not save template") {
            val updated = template.copy(updatedAt = clock.nowMillis())
            db.cardTemplateDao().upsert(LearningEntityMappers.toEntity(updated))
            updated
        }
}

@Singleton
class RoomLearningSettingsRepository @Inject constructor(
    private val db: LexpiraDatabase,
    private val clock: StudyDayClock,
) : LearningSettingsRepository {

    override fun observeSettings(): Flow<LearningSettings> =
        db.learningSettingsDao().observe().map { entity ->
            entity?.let(LearningEntityMappers::toDomain) ?: LearningSettings()
        }

    override suspend fun getSettings(): LearningSettings =
        db.learningSettingsDao().get()?.let(LearningEntityMappers::toDomain) ?: LearningSettings()

    override suspend fun updateSettings(transform: (LearningSettings) -> LearningSettings): LearningSettings {
        val current = getSettings()
        val updated = transform(current).copy(updatedAt = clock.nowMillis())
        db.learningSettingsDao().upsert(LearningEntityMappers.toEntity(updated))
        return updated
    }
}

@Singleton
class DefaultLearningRepository @Inject constructor(
    private val db: LexpiraDatabase,
    private val vocabularyCaptures: VocabularyCaptureRepository,
    private val notes: LearningNoteRepository,
    private val cards: StudyCardRepository,
    private val decks: DeckRepository,
    private val templates: CardTemplateRepository,
    private val settings: LearningSettingsRepository,
    private val cardGenerator: CardGenerationService,
    private val normalizer: WordNormalizer,
    private val clock: StudyDayClock,
) : LearningRepository {

    override suspend fun ensureInitialized() {
        decks.ensureDefaults()
        templates.ensureDefaultTemplates()
        if (db.learningSettingsDao().get() == null) {
            settings.updateSettings { it }
        }
    }

    override suspend fun unmigratedCaptures(): List<VocabularyCapture> {
        val migrated = db.learningNoteDao().migratedCaptureIds().toHashSet()
        return vocabularyCaptures.all().filter { it.id !in migrated }
    }

    /**
     * Converts a Phase 4 [VocabularyCapture] into a Phase 5 [LearningNote] and 1..N [StudyCard]s,
     * preserving verbatim source sentence, document anchor, document title snapshot, dictionary/AI
     * provenance, and sense identity (Sections 5, 6, 7).
     *
     * Never fabricates FSRS review logs from legacy SM-2 `vocabulary_reviews` rows; if a legacy
     * review state existed, its provenance is recorded in `schedulerSpecificState` while starting
     * clean FSRS-6 tracking.
     */
    override suspend fun convertCaptureToNoteAndCards(
        capture: VocabularyCapture,
        deckId: String?,
        selectedCardTypes: Set<CardType>?,
        duplicateAction: DuplicateResolutionAction,
        targetExistingNoteId: String?,
    ): AppResult<Pair<LearningNote, List<StudyCard>>> = safeDb("Could not convert vocabulary capture to study cards") {
        ensureInitialized()
        val (defaultDeck, defaultPreset) = decks.ensureDefaults()
        val targetDeck = deckId?.let { decks.deckById(it) } ?: defaultDeck
        val activeTemplates = templates.ensureDefaultTemplates()
        val now = clock.nowMillis()

        // If already migrated, return existing note + its cards (optionally generating missing requested types).
        db.learningNoteDao().bySourceCaptureId(capture.id)?.let { existingEntity ->
            val existingNote = LearningEntityMappers.toDomain(existingEntity)
            val existingCards = cards.forNote(existingNote.id)
            val report = cardGenerator.generateCards(
                note = existingNote,
                deckId = targetDeck.id,
                enabledTemplates = activeTemplates,
                requestedTypes = selectedCardTypes,
                existingCardTypes = existingCards.map { it.cardType }.toSet(),
                nowMillis = now,
            )
            if (report.cards.isNotEmpty()) {
                val presetId = targetDeck.schedulerPresetId.ifBlank { defaultPreset.id }
                report.cards.forEach { cards.createCardWithInitialState(it, presetId) }
            }
            return@safeDb existingNote to (existingCards + report.cards)
        }

        val docTitle = db.documentDao().getById(capture.documentId)?.title
        val existingTargetNote = targetExistingNoteId?.let { notes.byId(it) }

        if (existingTargetNote != null &&
            (duplicateAction == DuplicateResolutionAction.REUSE_EXISTING_NOTE ||
                duplicateAction == DuplicateResolutionAction.ADD_EXAMPLE_TO_EXISTING ||
                duplicateAction == DuplicateResolutionAction.ADD_TO_DIFFERENT_DECK)
        ) {
            val updatedNote = if (duplicateAction == DuplicateResolutionAction.ADD_EXAMPLE_TO_EXISTING &&
                capture.sourceSentence.isNotBlank() &&
                !capture.sourceSentence.equals(existingTargetNote.sourceSentence, ignoreCase = true)
            ) {
                val extra = AdditionalExample(
                    id = UUID.randomUUID().toString(),
                    sentence = capture.sourceSentence,
                    translation = capture.translatedSentence,
                    documentId = capture.documentId,
                    documentTitle = docTitle,
                    pageIndex = capture.pageIndex,
                    provenance = capture.providerProvenance.firstOrNull() ?: LexicalProvenance.UserAuthored(now),
                    createdAt = capture.savedAt,
                )
                existingTargetNote.copy(
                    additionalExamples = existingTargetNote.additionalExamples + extra,
                    updatedAt = now,
                ).also { notes.upsert(it) }
            } else {
                existingTargetNote
            }

            val existingCards = cards.forNote(updatedNote.id)
            val existingTypesInTargetDeck = existingCards
                .filter { it.deckId == targetDeck.id }
                .map { it.cardType }
                .toSet()
            val report = cardGenerator.generateCards(
                note = updatedNote,
                deckId = targetDeck.id,
                enabledTemplates = activeTemplates,
                requestedTypes = selectedCardTypes,
                existingCardTypes = existingTypesInTargetDeck,
                nowMillis = now,
            )
            val presetId = targetDeck.schedulerPresetId.ifBlank { defaultPreset.id }
            report.cards.forEach { cards.createCardWithInitialState(it, presetId) }
            return@safeDb updatedNote to (existingCards + report.cards)
        }

        val anchorEntity = capture.documentAnchorId?.let { db.annotationDao().anchorById(it) }
        val extractionMethod = when (anchorEntity?.extractionMethod) {
            "OCR_TEXT" -> NoteExtractionSource.OCR_TEXT
            "USER_SELECTED_REGION" -> NoteExtractionSource.USER_SELECTION
            else -> NoteExtractionSource.EMBEDDED_PDF_TEXT
        }
        val resolvedPos: PartOfSpeech? = capture.partOfSpeech ?: run {
            val entries = BuiltInAcademicLexicon.lookup(capture.lemma)
                .ifEmpty { BuiltInAcademicLexicon.lookup(capture.surfaceForm) }
            val allSenses = entries.flatMap { it.senses }
            val matchedSense = capture.selectedSenseId?.let { id ->
                allSenses.firstOrNull { it.id == id }
            } ?: allSenses.firstOrNull { sense ->
                sense.gloss.equals(capture.contextualMeaning.trim(), ignoreCase = true) ||
                    sense.translatedGlosses.any { it.text.equals(capture.contextualMeaning.trim(), ignoreCase = true) }
            } ?: allSenses.singleOrNull()
            matchedSense?.partOfSpeech
        }

        val note = LearningNote(
            id = "note-${capture.id}",
            sourceVocabularyCaptureId = capture.id,
            lemma = capture.lemma,
            normalizedLemma = normalizer.normalize(capture.lemma, capture.sourceLanguage),
            surfaceForm = capture.surfaceForm,
            sourceLanguage = capture.sourceLanguage,
            targetLanguage = capture.targetLanguage,
            partOfSpeech = resolvedPos,
            lexicalSenseId = capture.selectedSenseId?.value,
            contextualMeaning = capture.contextualMeaning,
            alternativeMeanings = capture.alternativeMeanings,
            synonyms = capture.selectedSynonyms,
            sourceSentence = capture.sourceSentence,
            translatedSentence = capture.translatedSentence,
            additionalExamples = emptyList(),
            grammarNote = null,
            pronunciationMetadata = PronunciationMetadata(
                ipa = capture.pronunciation?.ipa,
                preferredLocaleTag = capture.sourceLanguage,
                hasSourcedAudio = capture.pronunciation?.hasSourcedAudio ?: false,
            ),
            documentId = capture.documentId,
            documentTitleSnapshot = docTitle,
            documentRevision = capture.documentRevision,
            documentAnchorId = capture.documentAnchorId,
            pageIndex = capture.pageIndex,
            academicDomain = targetDeck.academicDomain,
            tags = emptyList(),
            providerProvenance = capture.providerProvenance,
            userEditedFields = emptySet(),
            extractionMethod = extractionMethod,
            createdAt = capture.savedAt,
            updatedAt = now,
        )

        val report = cardGenerator.generateCards(
            note = note,
            deckId = targetDeck.id,
            enabledTemplates = activeTemplates,
            requestedTypes = selectedCardTypes,
            existingCardTypes = emptySet(),
            nowMillis = now,
        )

        val legacyReview = db.vocabularyReviewDao().get(capture.id)
        val presetId = targetDeck.schedulerPresetId.ifBlank { defaultPreset.id }
        val versionId = decks.presetById(presetId)?.configuration?.schedulerVersion?.id
            ?: SchedulerVersion.FSRS_6_1_0.id

        db.withTransaction {
            db.learningNoteDao().upsert(LearningEntityMappers.toEntity(note))
            for (card in report.cards) {
                db.studyCardDao().upsert(LearningEntityMappers.toEntity(card))
                val specific = if (legacyReview != null) {
                    mapOf(
                        "migratedFromLegacySm2" to "true",
                        "legacyRepetitions" to legacyReview.repetitions.toString(),
                        "legacyLapses" to legacyReview.lapses.toString(),
                    )
                } else {
                    emptyMap()
                }
                val initial = SchedulerMemoryState(
                    stability = null,
                    difficulty = null,
                    learningState = LearningState.NEW,
                    learningStep = null,
                    lastReviewAtMillis = null,
                    dueAtMillis = now,
                    scheduledIntervalMs = 0L,
                    reviewCount = 0,
                    lapseCount = 0,
                    schedulerVersion = versionId,
                    schedulerPresetId = presetId,
                    schedulerSpecificState = specific,
                    updatedAtMillis = now,
                )
                db.cardSchedulingStateDao().upsert(LearningEntityMappers.toEntity(card.id, initial))
            }
        }
        note to report.cards
    }

    override suspend fun migrateAllPendingCaptures(deckId: String?): AppResult<Int> =
        safeDb("Could not migrate vocabulary captures") {
            ensureInitialized()
            val pending = unmigratedCaptures()
            var count = 0
            for (capture in pending) {
                val res = convertCaptureToNoteAndCards(capture, deckId = deckId)
                if (res is AppResult.Ok) count++
            }
            count
        }

    override fun observeDeckSummaries(): Flow<List<DeckSummary>> = combine(
        decks.observeDecks(),
        cards.observeAll(),
        cards.observeSchedulingStates(),
        decks.observePresets(),
    ) { deckList, cardList, states, presetList ->
        val presetsById = presetList.associateBy { it.id }
        val nowMillis = clock.nowMillis()
        val cardsByDeck = cardList.groupBy { it.deckId }
        deckList.map { deck ->
            val preset = presetsById[deck.schedulerPresetId]
            val dayStartHour = preset?.configuration?.dayStartHour ?: SchedulerConfiguration.DEFAULT_DAY_START_HOUR
            val today = clock.studyDayFor(dayStartHour = dayStartHour).toString()
            val deckCards = cardsByDeck[deck.id].orEmpty()
            var active = 0
            var suspended = 0
            var newCount = 0
            var learning = 0
            var dueReview = 0
            var relearning = 0
            for (card in deckCards) {
                if (card.suspended) {
                    suspended++
                    continue
                }
                if (!card.active) continue
                active++
                if (card.buriedUntilStudyDay != null && card.buriedUntilStudyDay >= today) continue
                val st = states[card.id]
                when (st?.learningState ?: LearningState.NEW) {
                    LearningState.NEW -> newCount++
                    LearningState.LEARNING -> if ((st?.dueAtMillis ?: 0L) <= nowMillis) learning++
                    LearningState.REVIEW -> if ((st?.dueAtMillis ?: 0L) <= nowMillis) dueReview++
                    LearningState.RELEARNING -> if ((st?.dueAtMillis ?: 0L) <= nowMillis) relearning++
                }
            }
            DeckSummary(
                deck = deck,
                totalCards = deckCards.size,
                activeCards = active,
                suspendedCards = suspended,
                newCards = newCount,
                learningCards = learning,
                dueReviewCards = dueReview,
                relearningCards = relearning,
            )
        }
    }

    override suspend fun cardWithDetails(cardId: String): StudyCardWithDetails? {
        val card = cards.byId(cardId) ?: return null
        val note = notes.byId(card.learningNoteId) ?: return null
        val state = cards.schedulingState(cardId) ?: SchedulerMemoryState(dueAtMillis = card.createdAt)
        val deck = decks.deckById(card.deckId)
        return StudyCardWithDetails(card, note, state, deck)
    }
}
