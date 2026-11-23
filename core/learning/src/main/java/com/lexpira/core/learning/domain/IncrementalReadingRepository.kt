package com.lexpira.core.learning.domain

import androidx.room.withTransaction
import com.lexpira.core.annotation.model.AnnotationPayload
import com.lexpira.core.annotation.model.NoteType
import com.lexpira.core.annotation.model.RefType
import com.lexpira.core.annotation.model.RelationType
import com.lexpira.core.annotation.repository.ResearchLinkRepository
import com.lexpira.core.annotation.repository.impl.AnnotationMappers
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.dictionary.domain.LexicalProvenance
import com.lexpira.core.learning.scheduler.LearningState
import com.lexpira.core.learning.scheduler.RecallGrade
import com.lexpira.core.learning.scheduler.SchedulerConfiguration
import com.lexpira.core.learning.scheduler.SchedulerInput
import com.lexpira.core.learning.scheduler.SchedulerMemoryState
import com.lexpira.core.learning.scheduler.SpacedRepetitionScheduler
import com.lexpira.core.learning.scheduler.StudyDayClock
import com.lexpira.core.learning.templates.CardGenerationService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToLong

interface IncrementalReadingRepository {
    fun observeAll(): Flow<List<IncrementalReadingItem>>
    fun observeActive(): Flow<List<IncrementalReadingItem>>
    suspend fun all(): List<IncrementalReadingItem>
    suspend fun byId(itemId: String): IncrementalReadingItem?
    suspend fun countDueNow(): Int

    /** Pulls active `TO_REVIEW` / `QUESTION` research annotations not yet queued. */
    suspend fun syncFromResearchAnnotations(): AppResult<Int>

    suspend fun addPassage(
        documentId: String?,
        documentTitle: String,
        annotationId: String? = null,
        pageIndex: Int = 0,
        excerptText: String,
        priority: Int = 50,
    ): AppResult<IncrementalReadingItem>

    suspend fun updatePriority(itemId: String, priority: Int): AppResult<IncrementalReadingItem>

    /** Schedules next reading pass using FSRS-6 DSR math modulated by item priority. */
    suspend fun reviewItem(itemId: String, grade: RecallGrade): AppResult<IncrementalReadingItem>

    /** Extracts a focused sub-quote into its own queue item; optionally marks parent EXTRACTED. */
    suspend fun extractSubExcerpt(
        parentItemId: String,
        subExcerptText: String,
        priority: Int? = null,
        markParentExtracted: Boolean = false,
    ): AppResult<IncrementalReadingItem>

    /** Converts an incremental reading passage or sub-quote directly into FSRS-6 study card(s). */
    suspend fun convertToFlashcard(
        itemId: String,
        promptFront: String,
        answerBack: String,
        noteKind: LearningNoteKind = LearningNoteKind.CONCEPT_QA,
        formulaLatex: String? = null,
        deckId: String? = null,
        markItemDone: Boolean = false,
    ): AppResult<Pair<LearningNote, List<StudyCard>>>

    suspend fun markDone(itemId: String): AppResult<Unit>
    suspend fun reopen(itemId: String): AppResult<Unit>
    suspend fun delete(itemId: String): AppResult<Unit>
}

@Singleton
class RoomIncrementalReadingRepository @Inject constructor(
    private val db: LexpiraDatabase,
    private val scheduler: SpacedRepetitionScheduler,
    private val noteRepository: LearningNoteRepository,
    private val cardRepository: StudyCardRepository,
    private val deckRepository: DeckRepository,
    private val templateRepository: CardTemplateRepository,
    private val cardGenerator: CardGenerationService,
    private val researchLinkRepository: ResearchLinkRepository,
    private val clock: StudyDayClock,
) : IncrementalReadingRepository {

    private val annotationMappers = AnnotationMappers()

    override fun observeAll(): Flow<List<IncrementalReadingItem>> =
        db.incrementalReadingDao().observeAll().map { rows -> rows.map(LearningEntityMappers::toDomain) }

    override fun observeActive(): Flow<List<IncrementalReadingItem>> =
        db.incrementalReadingDao().observeActive().map { rows -> rows.map(LearningEntityMappers::toDomain) }

    override suspend fun all(): List<IncrementalReadingItem> =
        db.incrementalReadingDao().all().map(LearningEntityMappers::toDomain)

    override suspend fun byId(itemId: String): IncrementalReadingItem? =
        db.incrementalReadingDao().byId(itemId)?.let(LearningEntityMappers::toDomain)

    override suspend fun countDueNow(): Int =
        db.incrementalReadingDao().countDue(clock.nowMillis())

    override suspend fun syncFromResearchAnnotations(): AppResult<Int> = runSafe("Could not sync research notes") {
        val now = clock.nowMillis()
        val annotations = db.annotationDao().withAnchorsAll(includeDeleted = false)
            .map { annotationMappers.toDomain(it) }
        var added = 0
        for (ann in annotations) {
            if (ann.isDeleted) continue
            val noteType = (ann.payload as? AnnotationPayload.ResearchNote)?.noteType ?: continue
            if (noteType != NoteType.TO_REVIEW && noteType != NoteType.QUESTION) continue
            if (db.incrementalReadingDao().byAnnotationId(ann.id.value) != null) continue

            val docTitle = ann.documentId?.let { db.documentDao().getById(it.value)?.title }
                ?: "Research Note"
            val pageIndex = ann.anchors.firstOrNull()?.startPageIndex ?: 0
            val excerpt = buildString {
                ann.title?.trim()?.takeIf { it.isNotEmpty() }?.let { append(it) }
                ann.content?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    if (isNotEmpty()) append("\n")
                    append(it)
                }
                ann.anchors.firstOrNull()?.selectedText?.trim()?.takeIf { it.isNotEmpty() }?.let { quote ->
                    if (isNotEmpty()) append("\n\n“").append(quote).append("”") else append(quote)
                }
            }.trim()
            if (excerpt.isEmpty()) continue

            val priority = if (noteType == NoteType.QUESTION) 75 else 65
            val item = IncrementalReadingItem(
                id = "ir-${UUID.randomUUID()}",
                documentId = ann.documentId?.value,
                documentTitleSnapshot = docTitle,
                annotationId = ann.id.value,
                pageIndex = pageIndex,
                excerptText = excerpt,
                priority = priority,
                stability = 1.0,
                difficulty = 5.0,
                dueAtMillis = now,
                lastReviewedAtMillis = null,
                status = IncrementalReadingStatus.ACTIVE,
                createdAtMillis = now,
            )
            db.incrementalReadingDao().upsert(LearningEntityMappers.toEntity(item))
            added++
        }
        added
    }

    override suspend fun addPassage(
        documentId: String?,
        documentTitle: String,
        annotationId: String?,
        pageIndex: Int,
        excerptText: String,
        priority: Int,
    ): AppResult<IncrementalReadingItem> = runSafe("Could not add passage to incremental reading") {
        val cleanText = excerptText.trim()
        require(cleanText.isNotEmpty()) { "Passage text cannot be empty." }
        if (annotationId != null) {
            db.incrementalReadingDao().byAnnotationId(annotationId)?.let { existing ->
                return@runSafe LearningEntityMappers.toDomain(existing)
            }
        }
        val now = clock.nowMillis()
        val item = IncrementalReadingItem(
            id = "ir-${UUID.randomUUID()}",
            documentId = documentId,
            documentTitleSnapshot = documentTitle.trim().ifBlank { "Reading Passage" },
            annotationId = annotationId,
            pageIndex = pageIndex.coerceAtLeast(0),
            excerptText = cleanText,
            priority = priority.coerceIn(1, 100),
            stability = 1.0,
            difficulty = 5.0,
            dueAtMillis = now,
            lastReviewedAtMillis = null,
            status = IncrementalReadingStatus.ACTIVE,
            createdAtMillis = now,
        )
        db.incrementalReadingDao().upsert(LearningEntityMappers.toEntity(item))
        item
    }

    override suspend fun updatePriority(itemId: String, priority: Int): AppResult<IncrementalReadingItem> =
        runSafe("Could not update passage priority") {
            val entity = db.incrementalReadingDao().byId(itemId) ?: error("Incremental reading item not found")
            val updated = LearningEntityMappers.toDomain(entity).copy(priority = priority.coerceIn(1, 100))
            db.incrementalReadingDao().upsert(LearningEntityMappers.toEntity(updated))
            updated
        }

    override suspend fun reviewItem(itemId: String, grade: RecallGrade): AppResult<IncrementalReadingItem> =
        runSafe("Could not schedule incremental reading review") {
            val entity = db.incrementalReadingDao().byId(itemId) ?: error("Incremental reading item not found")
            val item = LearningEntityMappers.toDomain(entity)
            val nowInstant = clock.nowInstant()
            val nowMillis = nowInstant.toEpochMilli()

            val config = SchedulerConfiguration(
                learningStepsSeconds = emptyList(),
                relearningStepsSeconds = emptyList(),
                enableFuzzing = false,
            )
            val prevState = if (item.lastReviewedAtMillis == null) {
                SchedulerMemoryState(
                    learningState = LearningState.NEW,
                    dueAtMillis = item.dueAtMillis,
                    updatedAtMillis = item.createdAtMillis,
                )
            } else {
                SchedulerMemoryState(
                    stability = item.stability.coerceAtLeast(0.1),
                    difficulty = item.difficulty.coerceIn(1.0, 10.0),
                    learningState = LearningState.REVIEW,
                    lastReviewAtMillis = item.lastReviewedAtMillis,
                    dueAtMillis = item.dueAtMillis,
                    reviewCount = 1,
                    updatedAtMillis = item.lastReviewedAtMillis,
                )
            }

            val output = scheduler.schedule(
                SchedulerInput(
                    cardId = item.id,
                    currentState = prevState,
                    grade = grade,
                    reviewedAt = nowInstant,
                    configuration = config,
                ),
            )
            // Higher priority (closer to 100) slightly shortens interval (0.75x); lower priority stretches it (1.35x).
            val priorityFactor = (1.35 - (item.priority.coerceIn(1, 100) / 100.0) * 0.60).coerceIn(0.75, 1.35)
            val minIntervalMs = if (grade == RecallGrade.AGAIN) 6 * 3_600_000L else 24 * 3_600_000L
            val modulatedMs = (output.scheduledIntervalMs * priorityFactor).roundToLong().coerceAtLeast(minIntervalMs)
            val nextDue = nowMillis + modulatedMs

            val updated = item.copy(
                stability = output.updatedState.stability ?: item.stability,
                difficulty = output.updatedState.difficulty ?: item.difficulty,
                dueAtMillis = nextDue,
                lastReviewedAtMillis = nowMillis,
                status = IncrementalReadingStatus.ACTIVE,
            )
            db.incrementalReadingDao().upsert(LearningEntityMappers.toEntity(updated))
            updated
        }

    override suspend fun extractSubExcerpt(
        parentItemId: String,
        subExcerptText: String,
        priority: Int?,
        markParentExtracted: Boolean,
    ): AppResult<IncrementalReadingItem> = runSafe("Could not extract sub-quote") {
        val cleanSub = subExcerptText.trim()
        require(cleanSub.isNotEmpty()) { "Extracted sub-quote cannot be empty." }
        db.withTransaction {
            val parentEntity = db.incrementalReadingDao().byId(parentItemId)
                ?: error("Parent incremental reading item not found")
            val parent = LearningEntityMappers.toDomain(parentEntity)
            val now = clock.nowMillis()
            val child = IncrementalReadingItem(
                id = "ir-${UUID.randomUUID()}",
                documentId = parent.documentId,
                documentTitleSnapshot = parent.documentTitleSnapshot,
                annotationId = parent.annotationId,
                pageIndex = parent.pageIndex,
                excerptText = cleanSub,
                priority = (priority ?: (parent.priority + 10)).coerceIn(1, 100),
                stability = 1.0,
                difficulty = 5.0,
                dueAtMillis = now,
                lastReviewedAtMillis = null,
                status = IncrementalReadingStatus.ACTIVE,
                createdAtMillis = now,
            )
            db.incrementalReadingDao().upsert(LearningEntityMappers.toEntity(child))
            if (markParentExtracted) {
                db.incrementalReadingDao().upsert(
                    LearningEntityMappers.toEntity(
                        parent.copy(status = IncrementalReadingStatus.EXTRACTED, lastReviewedAtMillis = now),
                    ),
                )
            }
            child
        }
    }

    override suspend fun convertToFlashcard(
        itemId: String,
        promptFront: String,
        answerBack: String,
        noteKind: LearningNoteKind,
        formulaLatex: String?,
        deckId: String?,
        markItemDone: Boolean,
    ): AppResult<Pair<LearningNote, List<StudyCard>>> = runSafe("Could not convert passage to flashcard") {
        val entity = db.incrementalReadingDao().byId(itemId) ?: error("Incremental reading item not found")
        val item = LearningEntityMappers.toDomain(entity)
        val (defaultDeck, defaultPreset) = deckRepository.ensureDefaults()
        val targetDeck = deckId?.let { deckRepository.deckById(it) } ?: defaultDeck
        val activeTemplates = templateRepository.ensureDefaultTemplates()
        val now = clock.nowMillis()

        val cleanFront = promptFront.trim().ifBlank { item.excerptText.take(120) }
        val cleanBack = answerBack.trim().ifBlank { item.excerptText }
        val note = LearningNote(
            id = "note-ir-${UUID.randomUUID()}",
            lemma = cleanFront.take(100),
            normalizedLemma = cleanFront.take(100).lowercase(Locale.ROOT),
            surfaceForm = cleanFront.take(120),
            sourceLanguage = "en",
            targetLanguage = "en",
            contextualMeaning = cleanBack,
            sourceSentence = item.excerptText,
            documentId = item.documentId,
            documentTitleSnapshot = item.documentTitleSnapshot.takeIf { it.isNotBlank() },
            pageIndex = item.pageIndex,
            academicDomain = targetDeck.academicDomain,
            providerProvenance = listOf(LexicalProvenance.UserAuthored(now)),
            extractionMethod = NoteExtractionSource.USER_SELECTION,
            createdAt = now,
            updatedAt = now,
            noteKind = noteKind,
            promptFront = cleanFront,
            answerBack = cleanBack,
            formulaLatex = formulaLatex?.trim()?.takeIf { it.isNotEmpty() },
            sourceAnnotationId = item.annotationId,
        )

        val savedNote = (noteRepository.upsert(note) as? AppResult.Ok)?.value
            ?: error("Could not persist learning note")

        val report = cardGenerator.generateCards(
            note = savedNote,
            deckId = targetDeck.id,
            enabledTemplates = activeTemplates,
            requestedTypes = null,
            existingCardTypes = emptySet(),
            nowMillis = now,
        )
        val presetId = targetDeck.schedulerPresetId.ifBlank { defaultPreset.id }
        for (card in report.cards) {
            cardRepository.createCardWithInitialState(card, presetId)
        }

        if (item.annotationId != null) {
            researchLinkRepository.link(
                fromType = RefType.LEARNING_NOTE,
                fromId = savedNote.id,
                relation = RelationType.DERIVED_FROM,
                toType = RefType.ANNOTATION,
                toId = item.annotationId,
                createdAt = now,
            )
        }

        val updatedStatus = if (markItemDone) IncrementalReadingStatus.DONE else IncrementalReadingStatus.EXTRACTED
        db.incrementalReadingDao().upsert(
            LearningEntityMappers.toEntity(item.copy(status = updatedStatus, lastReviewedAtMillis = now)),
        )
        savedNote to report.cards
    }

    override suspend fun markDone(itemId: String): AppResult<Unit> = runSafe("Could not mark passage done") {
        val entity = db.incrementalReadingDao().byId(itemId) ?: return@runSafe
        val updated = LearningEntityMappers.toDomain(entity).copy(
            status = IncrementalReadingStatus.DONE,
            lastReviewedAtMillis = clock.nowMillis(),
        )
        db.incrementalReadingDao().upsert(LearningEntityMappers.toEntity(updated))
    }

    override suspend fun reopen(itemId: String): AppResult<Unit> = runSafe("Could not reopen passage") {
        val entity = db.incrementalReadingDao().byId(itemId) ?: return@runSafe
        val now = clock.nowMillis()
        val updated = LearningEntityMappers.toDomain(entity).copy(
            status = IncrementalReadingStatus.ACTIVE,
            dueAtMillis = now,
        )
        db.incrementalReadingDao().upsert(LearningEntityMappers.toEntity(updated))
    }

    override suspend fun delete(itemId: String): AppResult<Unit> = runSafe("Could not delete passage") {
        db.incrementalReadingDao().delete(itemId)
    }

    private suspend fun <T> runSafe(message: String, block: suspend () -> T): AppResult<T> = try {
        AppResult.ok(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppResult.err(AppError.Storage(message, e))
    }
}
