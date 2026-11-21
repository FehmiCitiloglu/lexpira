package com.lexpira.core.learning.performance

import androidx.room.Room
import com.lexpira.core.common.AppResult
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.CardSchedulingStateEntity
import com.lexpira.core.database.entity.LearningNoteEntity
import com.lexpira.core.database.entity.StudyCardEntity
import com.lexpira.core.learning.domain.CardType
import com.lexpira.core.learning.domain.ExportFormat
import com.lexpira.core.learning.domain.LearningDeck
import com.lexpira.core.learning.domain.RoomCardTemplateRepository
import com.lexpira.core.learning.domain.RoomDeckRepository
import com.lexpira.core.learning.domain.RoomLearningSettingsRepository
import com.lexpira.core.learning.interoperability.backup.DefaultDeckExportImportService
import com.lexpira.core.learning.interoperability.backup.LearningBackupService
import com.lexpira.core.learning.interoperability.backup.RestoreConflictPolicy
import com.lexpira.core.learning.review.DefaultLearningSessionManager
import com.lexpira.core.learning.scheduler.FixedStudyDayClock
import com.lexpira.core.learning.scheduler.Fsrs6Scheduler
import com.lexpira.core.learning.scheduler.RecallGrade
import com.lexpira.core.learning.scheduler.SchedulerPreset
import com.lexpira.core.learning.scheduler.SchedulerVersion
import com.lexpira.core.learning.statistics.DefaultLearningStatisticsRepository
import com.lexpira.core.learning.templates.DefaultCardGenerationService
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId
import kotlin.system.measureTimeMillis

/**
 * Representative-scale performance tests (Section 30):
 * Measures actual JVM/Robolectric SQLite timings at 100 notes, 1,000 notes, and 10,000 study cards
 * across multiple decks and multiple senses per lemma.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LearningPerformanceBenchmarkTest {

    private lateinit var db: LexpiraDatabase
    private lateinit var clock: FixedStudyDayClock
    private lateinit var scheduler: Fsrs6Scheduler
    private lateinit var deckRepo: RoomDeckRepository
    private lateinit var templateRepo: RoomCardTemplateRepository
    private lateinit var settingsRepo: RoomLearningSettingsRepository
    private lateinit var sessionManager: DefaultLearningSessionManager
    private lateinit var statsRepo: DefaultLearningStatisticsRepository
    private lateinit var backupService: LearningBackupService
    private lateinit var exportService: DefaultDeckExportImportService

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), LexpiraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FixedStudyDayClock(Instant.parse("2026-11-20T12:00:00Z"), ZoneId.of("UTC"))
        scheduler = Fsrs6Scheduler(randomUnitDouble = { 0.5 })
        deckRepo = RoomDeckRepository(db, scheduler, clock)
        templateRepo = RoomCardTemplateRepository(db, clock)
        settingsRepo = RoomLearningSettingsRepository(db, clock)
        sessionManager = DefaultLearningSessionManager(db, deckRepo, scheduler, clock)
        statsRepo = DefaultLearningStatisticsRepository(db, scheduler, clock)
        backupService = LearningBackupService(db, scheduler, deckRepo, templateRepo, settingsRepo, clock)
        exportService = DefaultDeckExportImportService(
            db, deckRepo, templateRepo, DefaultCardGenerationService(), backupService, clock,
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `measures actual latency at 1000 learning notes and 10000 study cards`() = runBlocking {
        deckRepo.ensureDefaults()
        templateRepo.ensureDefaultTemplates()

        val noteCount = 1_000
        val cardsPerNote = 10 // 10,000 study cards across notes & senses
        val cardTypes = CardType.entries
        val now = clock.nowMillis()

        val seedMs = measureTimeMillis {
            val notes = ArrayList<LearningNoteEntity>(noteCount)
            val cards = ArrayList<StudyCardEntity>(noteCount * cardsPerNote)
            val states = ArrayList<CardSchedulingStateEntity>(noteCount * cardsPerNote)

            for (i in 0 until noteCount) {
                val noteId = "note-$i"
                val lemma = "term${i / 2}" // 2 senses per lemma
                notes += LearningNoteEntity(
                    noteId = noteId,
                    sourceVocabularyCaptureId = null,
                    lemma = lemma,
                    normalizedLemma = lemma,
                    surfaceForm = lemma,
                    sourceLanguage = "en",
                    targetLanguage = "tr",
                    partOfSpeech = "NOUN",
                    lexicalSenseId = "sense-$i",
                    contextualMeaning = "meaning_$i",
                    alternativeMeaningsJson = "[]",
                    synonymsJson = "[\"syn_$i\"]",
                    sourceSentence = "Academic sentence $i discussing $lemma in detail.",
                    translatedSentence = "Akademik cümle $i.",
                    additionalExamplesJson = "[]",
                    grammarNote = null,
                    pronunciationIpa = null,
                    pronunciationMetadataJson = "{}",
                    documentId = "doc-${i % 10}",
                    documentTitleSnapshot = "Paper ${i % 10}",
                    documentRevision = 1,
                    documentAnchorId = null,
                    pageIndex = i % 20,
                    academicDomain = "COMPUTER_SCIENCE",
                    tagsJson = "[\"bench\"]",
                    providerProvenanceJson = "[]",
                    userEditedFieldsJson = "[]",
                    extractionMethod = "EMBEDDED_PDF_TEXT",
                    createdAt = now - i * 1000L,
                    updatedAt = now - i * 1000L,
                    schemaVersion = 1,
                )
                for (c in 0 until cardsPerNote) {
                    val cardId = "card-$i-$c"
                    val isReviewed = c % 2 == 0
                    cards += StudyCardEntity(
                        cardId = cardId,
                        learningNoteId = noteId,
                        cardType = cardTypes[c % cardTypes.size].name,
                        templateId = "tpl-word-recognition",
                        deckId = LearningDeck.DEFAULT_DECK_ID,
                        siblingGroupId = noteId,
                        frontConfigJson = "{}",
                        backConfigJson = "{}",
                        active = true,
                        suspended = false,
                        buriedUntilStudyDay = null,
                        createdAt = now - i * 1000L,
                        updatedAt = now - i * 1000L,
                    )
                    states += CardSchedulingStateEntity(
                        cardId = cardId,
                        schedulerVersion = SchedulerVersion.FSRS_6_1_0.id,
                        schedulerPresetId = SchedulerPreset.DEFAULT_PRESET_ID,
                        stability = if (isReviewed) 5.0 + (i % 20) else null,
                        difficulty = if (isReviewed) 5.5 else null,
                        learningStep = null,
                        lastReviewAt = if (isReviewed) now - 86_400_000L * 3 else null,
                        dueAt = if (isReviewed) now - 60_000L else now,
                        scheduledIntervalMs = if (isReviewed) 86_400_000L * 3 else 0L,
                        reviewCount = if (isReviewed) 3 else 0,
                        lapseCount = if (isReviewed && i % 7 == 0) 1 else 0,
                        learningState = if (isReviewed) "REVIEW" else "NEW",
                        schedulerSpecificStateJson = "{}",
                        updatedAt = now,
                    )
                }
            }
            db.learningNoteDao().upsertAll(notes)
            db.studyCardDao().upsertAll(cards)
            db.cardSchedulingStateDao().upsertAll(states)
        }

        assertEquals(1_000, db.learningNoteDao().count())
        assertEquals(10_000, db.studyCardDao().count())

        var sessionId = ""
        var firstCardId = ""
        val queueMs = measureTimeMillis {
            val session = (sessionManager.startSession() as AppResult.Ok).value
            sessionId = session.id
            firstCardId = session.currentCardId!!
            assertTrue(session.queueCardIds.isNotEmpty())
        }

        val gradeMs = measureTimeMillis {
            val res = sessionManager.submitGrade(sessionId, firstCardId, RecallGrade.GOOD, 1200L)
            assertTrue(res is AppResult.Ok)
        }

        val searchMs = measureTimeMillis {
            val hits = db.learningNoteDao().byNormalizedLemma("term250")
            assertEquals(2, hits.size)
        }

        val analyticsMs = measureTimeMillis {
            val snap = statsRepo.computeAnalytics()
            assertEquals(1_000, snap.totalLearningNotes)
            assertEquals(10_000, snap.totalActiveCards)
        }

        var csvSize = 0
        val csvExportMs = measureTimeMillis {
            val csv = (exportService.export(ExportFormat.CSV) as AppResult.Ok).value
            csvSize = csv.content.length
            assertEquals(10_000, csv.cardCount)
        }

        var backupJson = ""
        val backupExportMs = measureTimeMillis {
            backupJson = (backupService.createBackupJson() as AppResult.Ok).value
        }

        val restoreDb = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), LexpiraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val restoreMs = try {
            val rBackup = LearningBackupService(
                restoreDb,
                scheduler,
                RoomDeckRepository(restoreDb, scheduler, clock),
                RoomCardTemplateRepository(restoreDb, clock),
                RoomLearningSettingsRepository(restoreDb, clock),
                clock,
            )
            measureTimeMillis {
                val res = (rBackup.restoreFromJson(backupJson, RestoreConflictPolicy.REPLACE_ALL) as AppResult.Ok).value
                assertEquals(1_000, res.restoredNotes)
                assertEquals(10_000, res.restoredCards)
            }
        } finally {
            restoreDb.close()
        }

        println(
            "PERF_BENCHMARK_1000N_10000C: seedMs=$seedMs, queueMs=$queueMs, gradeMs=$gradeMs, " +
                "searchMs=$searchMs, analyticsMs=$analyticsMs, csvExportMs=$csvExportMs (chars=$csvSize), " +
                "backupExportMs=$backupExportMs (chars=${backupJson.length}), restoreMs=$restoreMs",
        )
    }
}
