package com.lexpira.feature.learning

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import com.lexpira.core.annotation.repository.impl.ResearchIndexer
import com.lexpira.core.common.AppResult
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.DocumentEntity
import com.lexpira.core.dictionary.domain.VocabularyCapture
import com.lexpira.core.dictionary.morphology.DefaultWordNormalizer
import com.lexpira.core.dictionary.repository.RoomVocabularyCaptureRepository
import com.lexpira.core.learning.domain.CardType
import com.lexpira.core.learning.domain.DefaultLearningRepository
import com.lexpira.core.learning.domain.LearningNote
import com.lexpira.core.learning.domain.RoomCardTemplateRepository
import com.lexpira.core.learning.domain.RoomDeckRepository
import com.lexpira.core.learning.domain.RoomLearningNoteRepository
import com.lexpira.core.learning.domain.RoomLearningSettingsRepository
import com.lexpira.core.learning.domain.RoomStudyCardRepository
import com.lexpira.core.learning.review.DefaultLearningSessionManager
import com.lexpira.core.learning.scheduler.FixedStudyDayClock
import com.lexpira.core.learning.scheduler.Fsrs6Scheduler
import com.lexpira.core.learning.scheduler.LearningState
import com.lexpira.core.learning.templates.DefaultCardGenerationService
import com.lexpira.core.learning.templates.DefaultCardTemplateRenderer
import com.lexpira.feature.learning.ui.StudySessionContent
import com.lexpira.feature.learning.ui.VocabularyStudioContent
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1280dp-h800dp")
class VocabularyStudioAndReviewUiTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `end-to-end PDF capture to study cards, reveal, S Pen pad, grade, persist across restart, and open source passage`() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val dbFile = context.getDatabasePath("phase5-e2e-ui-test.db")
        dbFile.delete()
        dbFile.parentFile?.mkdirs()

        val clock = FixedStudyDayClock(Instant.parse("2026-11-20T12:00:00Z"), ZoneId.of("UTC"))
        val scheduler = Fsrs6Scheduler(randomUnitDouble = { 0.5 })
        val normalizer = DefaultWordNormalizer()
        val renderer = DefaultCardTemplateRenderer()

        val db1 = Room.databaseBuilder(context, LexpiraDatabase::class.java, dbFile.path)
            .allowMainThreadQueries()
            .build()
        var convertedCardId = ""
        var openedDocId = ""
        var openedPage = -1

        try {
            db1.documentDao().upsert(
                DocumentEntity(
                    documentId = "doc-neuro",
                    title = "Memory Consolidation Review",
                    sourceUri = "content://doc-neuro",
                    storageMode = "COPIED",
                    localFileName = "doc-neuro.pdf",
                    sizeBytes = 4096,
                    pageCount = 15,
                    mimeType = "application/pdf",
                    contentHash = "hash-neuro",
                    documentRevision = 1,
                    addedAt = 1000L,
                    lastOpenedAt = 1000L,
                ),
            )
            val vocabRepo = RoomVocabularyCaptureRepository(
                db1,
                normalizer,
                ResearchIndexer(db1.researchFtsDao(), db1.documentDao()),
            )
            val capture = VocabularyCapture(
                id = "cap-consolidation",
                surfaceForm = "retention",
                lemma = "retention",
                sourceLanguage = "en",
                targetLanguage = "tr",
                selectedSenseId = null,
                contextualMeaning = "akılda tutma",
                sourceSentence = "Repeated exposure improves retention.",
                translatedSentence = "Tekrarlı maruz kalma akılda tutmayı geliştirir.",
                documentId = "doc-neuro",
                documentRevision = 1,
                pageIndex = 4,
                documentAnchorId = null,
                alternativeMeanings = emptyList(),
                selectedSynonyms = listOf("recall"),
                pronunciation = null,
                providerProvenance = emptyList(),
                savedAt = clock.nowMillis(),
            )
            vocabRepo.save(capture)

            val noteRepo = RoomLearningNoteRepository(db1, normalizer, clock)
            val cardRepo = RoomStudyCardRepository(db1, clock)
            val deckRepo = RoomDeckRepository(db1, scheduler, clock)
            val templateRepo = RoomCardTemplateRepository(db1, clock)
            val settingsRepo = RoomLearningSettingsRepository(db1, clock)
            val learningRepo = DefaultLearningRepository(
                db1, vocabRepo, noteRepo, cardRepo, deckRepo, templateRepo,
                settingsRepo, DefaultCardGenerationService(), normalizer, clock,
            )
            val sessionManager = DefaultLearningSessionManager(db1, deckRepo, scheduler, clock)

            val activeSessionUi = mutableStateOf<StudySessionUiState?>(null)
            var convertedCount = 0

            compose.setContent {
                MaterialTheme(colorScheme = darkColorScheme()) {
                    val sessionState = activeSessionUi.value
                    if (sessionState == null) {
                        VocabularyStudioContent(
                            state = VocabularyStudioUiState(
                                selectedTab = StudioTab.TODAY,
                                loading = false,
                                unmigratedCaptures = listOf(capture),
                                nowMillis = clock.nowMillis(),
                            ),
                            filteredNotes = emptyList(),
                            onBack = {},
                            onSelectTab = {},
                            onStartReview = { _, _ -> },
                            onEditNote = {},
                            onOpenSettingsAndExport = {},
                            onOpenDictionaryPacks = {},
                            onOpenSource = { _, _, _ -> },
                            onConvertCapture = { c ->
                                runBlocking {
                                    val res = learningRepo.convertCaptureToNoteAndCards(
                                        c,
                                        selectedCardTypes = setOf(CardType.WORD_RECOGNITION),
                                    ) as AppResult.Ok
                                    convertedCardId = res.value.second.first().id
                                    convertedCount++
                                    val sess = (sessionManager.startSession() as AppResult.Ok).value
                                    val details = sessionManager.currentCard(sess.id)!!
                                    activeSessionUi.value = StudySessionUiState(
                                        loading = false,
                                        session = sess,
                                        currentCard = details,
                                        renderedCard = renderer.render(details.card, details.note),
                                        intervalPreviews = sessionManager.previewIntervalsForCurrentCard(sess.id),
                                        revealed = false,
                                        sourceDocumentAvailable = true,
                                        sourceDocumentTitle = "Memory Consolidation Review",
                                    )
                                }
                            },
                            onConvertAllCaptures = {},
                            onSearchQuery = {},
                            onFilterDeck = {},
                            onFilterDocument = {},
                            onFilterStatus = {},
                            onClearFilters = {},
                            onCreateDeck = { _, _ -> },
                            onRenameDeck = { _, _ -> },
                            onDeleteDeck = {},
                            onDeleteNote = {},
                            onSpeak = { _, _ -> },
                            onStartPractice = {},
                            onPracticeTypedChange = {},
                            onPracticeCheckTyped = {},
                            onPracticeSelectChoice = {},
                            onPracticeReveal = {},
                            onPracticeSelfConfirm = {},
                            onPracticeNext = {},
                            onPracticeExit = {},
                            onClearMessage = {},
                        )
                    } else {
                        StudySessionContent(
                            state = sessionState,
                            onBack = {},
                            onReveal = { activeSessionUi.value = sessionState.copy(revealed = true) },
                            onGrade = { g ->
                                runBlocking {
                                    val s = sessionState.session!!
                                    val c = sessionState.currentCard!!
                                    val sub = (sessionManager.submitGrade(s.id, c.card.id, g, 900L) as AppResult.Ok).value
                                    activeSessionUi.value = sessionState.copy(
                                        session = sub.session,
                                        currentCard = null,
                                        canUndo = true,
                                    )
                                }
                            },
                            onUndo = {},
                            onTogglePause = {},
                            onTerminate = {},
                            onToggleHandwriting = {
                                activeSessionUi.value = sessionState.copy(showHandwritingPad = !sessionState.showHandwritingPad)
                            },
                            onToggleFullscreen = {},
                            onShowShortcuts = {},
                            onDismissShortcuts = {},
                            onDismissOnboarding = {},
                            onTypedAnswerChange = {},
                            onClearMessage = {},
                            onSpeakWord = {},
                            onSpeakSentence = {},
                            onRepeatSpeech = {},
                            onCycleSpeechRate = {},
                            onOpenSource = {
                                val note = sessionState.currentCard!!.note
                                openedDocId = note.documentId!!
                                openedPage = note.pageIndex
                            },
                            onEditNote = {},
                        )
                    }
                }
            }

            // 1. In Vocabulary Studio (tablet layout), scroll to and click "Create Study Cards"
            compose.onNode(hasScrollAction()).performScrollToNode(hasText("Create Study Cards"))
            compose.onNodeWithText("Create Study Cards").performClick()
            assertEquals(1, convertedCount)
            assertTrue(convertedCardId.isNotBlank())

            // 2. Study Session opens in dark mode: verify question, toggle S Pen pad
            compose.onNodeWithText("retention").assertIsDisplayed()
            compose.onNodeWithContentDescription("Toggle S Pen handwriting pad").performClick()
            compose.onNodeWithText("S Pen Answer Pad (Local Scratchpad)").performScrollTo().assertIsDisplayed()

            // 3. Reveal answer, open source passage, then grade Easy
            compose.onNodeWithText("Reveal Answer").performScrollTo().performClick()
            compose.onNodeWithText("akılda tutma").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Open Source").performScrollTo().assertIsEnabled().performClick()
            assertEquals("doc-neuro", openedDocId)
            assertEquals(4, openedPage)

            compose.onNodeWithText("Easy").performScrollTo().performClick()
            compose.onNodeWithText("Session Complete").assertIsDisplayed()
        } finally {
            db1.close()
        }

        // 4. Close and reopen database (app restart) -> verify FSRS review state survived!
        val db2 = Room.databaseBuilder(context, LexpiraDatabase::class.java, dbFile.path)
            .allowMainThreadQueries()
            .build()
        try {
            val persistedState = db2.cardSchedulingStateDao().byCardId(convertedCardId)
            assertNotNull(persistedState)
            assertEquals(LearningState.REVIEW.name, persistedState!!.learningState)
            assertTrue("Due date must advance after Easy grade", persistedState.dueAt > clock.nowMillis())
            assertEquals(1, db2.reviewEventDao().forCardActive(convertedCardId).size)
        } finally {
            db2.close()
            dbFile.delete()
        }
    }

    @Test
    fun `deleted source PDF shows Source document unavailable and keeps Open Source disabled while preserving note`() {
        val note = LearningNote(
            id = "n-orphan",
            lemma = "retention",
            normalizedLemma = "retention",
            surfaceForm = "retention",
            sourceLanguage = "en",
            targetLanguage = "tr",
            contextualMeaning = "akılda tutma",
            sourceSentence = "Repeated exposure improves retention.",
            documentId = "removed-doc",
            documentTitleSnapshot = "Deleted Paper",
            pageIndex = 2,
            createdAt = 1000L,
            updatedAt = 1000L,
        )
        compose.setContent {
            MaterialTheme {
                VocabularyStudioContent(
                    state = VocabularyStudioUiState(
                        selectedTab = StudioTab.MY_VOCABULARY,
                        loading = false,
                        notes = listOf(note),
                        documents = emptyMap(),
                        nowMillis = 2000L,
                    ),
                    filteredNotes = listOf(note),
                    onBack = {},
                    onSelectTab = {},
                    onStartReview = { _, _ -> },
                    onEditNote = {},
                    onOpenSettingsAndExport = {},
                    onOpenDictionaryPacks = {},
                    onOpenSource = { _, _, _ -> },
                    onConvertCapture = {},
                    onConvertAllCaptures = {},
                    onSearchQuery = {},
                    onFilterDeck = {},
                    onFilterDocument = {},
                    onFilterStatus = {},
                    onClearFilters = {},
                    onCreateDeck = { _, _ -> },
                    onRenameDeck = { _, _ -> },
                    onDeleteDeck = {},
                    onDeleteNote = {},
                    onSpeak = { _, _ -> },
                    onStartPractice = {},
                    onPracticeTypedChange = {},
                    onPracticeCheckTyped = {},
                    onPracticeSelectChoice = {},
                    onPracticeReveal = {},
                    onPracticeSelfConfirm = {},
                    onPracticeNext = {},
                    onPracticeExit = {},
                    onClearMessage = {},
                )
            }
        }
        compose.onNodeWithText("Source document unavailable (Deleted Paper) · p. 3").assertIsDisplayed()
        compose.onNodeWithText("Open Source").assertIsNotEnabled()
    }
}
