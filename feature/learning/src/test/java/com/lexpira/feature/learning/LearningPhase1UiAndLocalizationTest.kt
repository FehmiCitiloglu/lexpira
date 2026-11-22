package com.lexpira.feature.learning

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.pressKey
import androidx.room.Room
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.preferences.AiPreferences
import com.lexpira.core.common.preferences.AppLanguage
import com.lexpira.core.common.preferences.LibrarySort
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.common.preferences.UserPreferences
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.designsystem.LexpiraTheme
import com.lexpira.core.dictionary.domain.AcademicDomain
import com.lexpira.core.dictionary.morphology.DefaultWordNormalizer
import com.lexpira.core.document.DocumentId
import com.lexpira.core.document.DocumentRepository
import com.lexpira.core.document.DocumentSource
import com.lexpira.core.document.LibraryDocument
import com.lexpira.core.document.ReadingPosition
import com.lexpira.core.learning.domain.CardFrontConfig
import com.lexpira.core.learning.domain.CardType
import com.lexpira.core.learning.domain.DeckSummary
import com.lexpira.core.learning.domain.DifficultCardSummary
import com.lexpira.core.learning.domain.LearningAnalyticsSnapshot
import com.lexpira.core.learning.domain.LearningDeck
import com.lexpira.core.learning.domain.LearningNote
import com.lexpira.core.learning.domain.PracticeMode
import com.lexpira.core.learning.domain.RoomDeckRepository
import com.lexpira.core.learning.domain.RoomLearningNoteRepository
import com.lexpira.core.learning.domain.RoomLearningSettingsRepository
import com.lexpira.core.learning.domain.RoomStudyCardRepository
import com.lexpira.core.learning.domain.StudyCard
import com.lexpira.core.learning.domain.StudyCardWithDetails
import com.lexpira.core.learning.domain.StudySession
import com.lexpira.core.learning.domain.StudySessionMode
import com.lexpira.core.learning.domain.StudySessionStatus
import com.lexpira.core.learning.evaluation.DefaultAnswerEvaluationEngine
import com.lexpira.core.learning.review.DefaultLearningSessionManager
import com.lexpira.core.learning.scheduler.FixedStudyDayClock
import com.lexpira.core.learning.scheduler.Fsrs6Scheduler
import com.lexpira.core.learning.scheduler.RecallGrade
import com.lexpira.core.learning.scheduler.SchedulerMemoryState
import com.lexpira.core.learning.templates.DefaultCardTemplateRenderer
import com.lexpira.feature.learning.ui.StudySessionContent
import com.lexpira.feature.learning.ui.VocabularyStudioContent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

@OptIn(ExperimentalCoroutinesApi::class, ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1280dp-h800dp")
class LearningPhase1UiAndLocalizationTest {

    @get:Rule
    val compose = createComposeRule()

    private class FakePreferences(lang: AppLanguage = AppLanguage.ENGLISH) : UserPreferenceSource {
        val state = MutableStateFlow(UserPreferences(appLanguage = lang))
        override val preferences: Flow<UserPreferences> = state
        override suspend fun updateAi(transform: (AiPreferences) -> AiPreferences) {
            state.value = state.value.copy(ai = transform(state.value.ai))
        }
    }

    private class StubDocumentRepo : DocumentRepository {
        override fun observeLibrary(sort: LibrarySort): Flow<List<LibraryDocument>> = flowOf(emptyList())
        override fun search(query: String): Flow<List<LibraryDocument>> = flowOf(emptyList())
        override fun observe(id: DocumentId): Flow<LibraryDocument?> = flowOf(null)
        override suspend fun get(id: DocumentId): AppResult<LibraryDocument> = AppResult.Err(AppError.NotFound("not found"))
        override suspend fun importFromUri(uri: Uri, copyToStorage: Boolean): AppResult<LibraryDocument> = error("unused")
        override suspend fun resolveSource(id: DocumentId): AppResult<DocumentSource> = AppResult.Err(AppError.NotFound("not found"))
        override suspend fun markOpened(id: DocumentId, timestampMillis: Long) = Unit
        override suspend fun saveReadingPosition(id: DocumentId, position: ReadingPosition) = Unit
        override suspend fun readingPosition(id: DocumentId): ReadingPosition? = null
        override suspend fun setAppearanceOverride(id: DocumentId, appearanceId: String?) = Unit
        override suspend fun delete(id: DocumentId): AppResult<Unit> = AppResult.Ok(Unit)
    }

    private fun sampleNote(
        id: String = "note-1",
        surfaceForm: String = "consolidation",
        lemma: String = "consolidation",
        sourceLanguage: String = "en",
        targetLanguage: String = "tr",
        meaning: String = "pekişme",
        sentence: String = "Sleep supports memory consolidation across cortical areas.",
    ) = LearningNote(
        id = id,
        lemma = lemma,
        normalizedLemma = lemma.lowercase(),
        surfaceForm = surfaceForm,
        sourceLanguage = sourceLanguage,
        targetLanguage = targetLanguage,
        contextualMeaning = meaning,
        alternativeMeanings = listOf("sağlamlaştırma"),
        synonyms = listOf("stabilization"),
        sourceSentence = sentence,
        translatedSentence = "Uyku bellek pekişmesini destekler.",
        documentId = "doc-1",
        documentTitleSnapshot = "Sleep Paper",
        pageIndex = 2,
        academicDomain = AcademicDomain.BIOLOGY,
        tags = listOf("memory"),
        createdAt = 1000L,
        updatedAt = 1000L,
    )

    private fun sampleDetails(
        note: LearningNote = sampleNote(),
        cardType: CardType = CardType.CONTEXTUAL_CLOZE,
    ): StudyCardWithDetails {
        val card = StudyCard(
            id = "card-${note.id}-${cardType.name}",
            learningNoteId = note.id,
            cardType = cardType,
            templateId = "tpl-1",
            deckId = "deck-default",
            siblingGroupId = note.id,
            frontConfig = CardFrontConfig(),
            createdAt = 1000L,
            updatedAt = 1000L,
        )
        val sched = SchedulerMemoryState(dueAtMillis = 1000L, updatedAtMillis = 1000L)
        return StudyCardWithDetails(card = card, note = note, schedulingState = sched, deck = null)
    }

    private fun sampleSession(id: String, cardId: String) = StudySession(
        id = id,
        deckId = "deck-default",
        mode = StudySessionMode.SCHEDULED_REVIEW,
        status = StudySessionStatus.ACTIVE,
        studyDay = "2026-11-20",
        timeZoneId = "UTC",
        queueCardIds = listOf(cardId),
        currentIndex = 0,
        newCardsLimit = 20,
        reviewCardsLimit = 100,
        reviewsCompleted = 0,
        newCardsSeen = 0,
        againCount = 0,
        hardCount = 0,
        goodCount = 0,
        easyCount = 0,
        startedAt = 1000L,
        updatedAt = 1000L,
    )

    @Test
    fun `StudySessionViewModel evaluates REVERSE_TRANSLATION typed answers in sourceLanguage`() = runBlocking {
        val dispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(dispatcher)
        val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), LexpiraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val clock = FixedStudyDayClock(Instant.parse("2026-11-20T12:00:00Z"), ZoneId.of("UTC"))
            val scheduler = Fsrs6Scheduler(randomUnitDouble = { 0.5 })
            val normalizer = DefaultWordNormalizer()
            val noteRepo = RoomLearningNoteRepository(db, normalizer, clock)
            val cardRepo = RoomStudyCardRepository(db, clock)
            val deckRepo = RoomDeckRepository(db, scheduler, clock)
            val settingsRepo = RoomLearningSettingsRepository(db, clock)
            val sessionManager = DefaultLearningSessionManager(db, deckRepo, scheduler, clock)
            val (defaultDeck, defaultPreset) = deckRepo.ensureDefaults()

            // Reverse translation note where SOURCE language is Turkish ("İletişim" -> "communication").
            val trNote = sampleNote(
                id = "note-tr",
                surfaceForm = "İletişim",
                lemma = "iletişim",
                sourceLanguage = "tr",
                targetLanguage = "en",
                meaning = "communication",
                sentence = "Akademik iletişim açık ve tutarlı olmalıdır.",
            )
            noteRepo.upsert(trNote)
            val revCard = StudyCard(
                id = "card-rev-tr",
                learningNoteId = trNote.id,
                cardType = CardType.REVERSE_TRANSLATION,
                templateId = "tpl-rev",
                deckId = defaultDeck.id,
                siblingGroupId = trNote.id,
                createdAt = clock.nowMillis(),
                updatedAt = clock.nowMillis(),
            )
            cardRepo.createCardWithInitialState(revCard, defaultPreset.id)

            val vm = StudySessionViewModel(
                sessionManager = sessionManager,
                renderer = DefaultCardTemplateRenderer(),
                evaluator = DefaultAnswerEvaluationEngine(),
                documentRepository = StubDocumentRepo(),
                settingsRepository = settingsRepo,
                preferencesSource = FakePreferences(AppLanguage.TURKISH),
                clock = clock,
            )
            vm.startOrResume(deckId = defaultDeck.id, resumeExisting = false)
            withTimeout(5_000) { vm.state.first { !it.loading && it.currentCard != null } }

            // Turkish lowercase "iletişim" matches "İletişim" when evaluated in sourceLanguage ("tr")!
            vm.updateTypedAnswer("iletişim")
            vm.revealAnswer()
            val trMatchEval = vm.state.value.typedEvaluation
            assertNotNull(trMatchEval)
            assertTrue("Expected Turkish source-language match for 'iletişim' vs 'İletişim'", trMatchEval!!.isDetectedMatch)

            // Target-language meaning ("communication") must NOT falsely match a REVERSE_TRANSLATION card.
            val vmWrong = StudySessionViewModel(
                sessionManager = sessionManager,
                renderer = DefaultCardTemplateRenderer(),
                evaluator = DefaultAnswerEvaluationEngine(),
                documentRepository = StubDocumentRepo(),
                settingsRepository = settingsRepo,
                preferencesSource = FakePreferences(AppLanguage.TURKISH),
                clock = clock,
            )
            vmWrong.startOrResume(deckId = defaultDeck.id, resumeExisting = true)
            withTimeout(5_000) { vmWrong.state.first { !it.loading && it.currentCard != null } }
            vmWrong.updateTypedAnswer("communication")
            vmWrong.revealAnswer()
            val wrongEval = vmWrong.state.value.typedEvaluation
            assertNotNull(wrongEval)
            assertFalse("Target meaning must not match REVERSE_TRANSLATION source prompt", wrongEval!!.isDetectedMatch)
        } finally {
            db.close()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `StudySessionContent suppresses single-key shortcuts while answer field is focused and reveals on Enter`() {
        val details = sampleDetails(cardType = CardType.CONTEXTUAL_CLOZE)
        val rendered = DefaultCardTemplateRenderer().render(details.card, details.note)
        val session = sampleSession("sess-1", details.card.id)
        var speakCalls = 0
        var handwritingCalls = 0
        var undoCalls = 0
        var revealCalls = 0
        var uiState by mutableStateOf(
            StudySessionUiState(
                loading = false,
                session = session,
                currentCard = details,
                renderedCard = rendered,
                revealed = false,
                canUndo = true,
            )
        )

        compose.setContent {
            LexpiraTheme(appLanguage = AppLanguage.ENGLISH) {
                StudySessionContent(
                    state = uiState,
                    onBack = {},
                    onReveal = { revealCalls++ },
                    onGrade = {},
                    onUndo = { undoCalls++ },
                    onTogglePause = {},
                    onTerminate = {},
                    onToggleHandwriting = { handwritingCalls++ },
                    onToggleFullscreen = {},
                    onShowShortcuts = {},
                    onDismissShortcuts = {},
                    onDismissOnboarding = {},
                    onTypedAnswerChange = { uiState = uiState.copy(typedAnswer = it) },
                    onClearMessage = {},
                    onSpeakWord = { speakCalls++ },
                    onSpeakSentence = {},
                    onRepeatSpeech = {},
                    onCycleSpeechRate = {},
                    onOpenSource = {},
                    onEditNote = {},
                )
            }
        }

        val answerField = compose.onNodeWithText("Optional: type your answer before revealing")
        answerField.assertIsDisplayed().performClick()

        answerField.performKeyInput {
            pressKey(Key.R)
            pressKey(Key.H)
            pressKey(Key.U)
            pressKey(Key.Spacebar)
        }
        assertEquals(0, speakCalls)
        assertEquals(0, handwritingCalls)
        assertEquals(0, undoCalls)
        assertEquals(0, revealCalls)

        answerField.performKeyInput { pressKey(Key.Enter) }
        assertEquals(1, revealCalls)
    }

    @Test
    fun `Learning Studio screens localize completely in Turkish and English without leaking English strings in Turkish mode`() {
        val note = sampleNote()
        val noteSecondPair = sampleNote(
            id = "note-2",
            surfaceForm = "pekişme",
            lemma = "pekişme",
            sourceLanguage = "tr",
            targetLanguage = "en",
            meaning = "consolidation",
        )
        val details = sampleDetails(note = note, cardType = CardType.CONTEXTUAL_CLOZE)
        val deck = LearningDeck(
            id = "deck-1",
            title = "Nörobilim",
            description = "Uyku ve bellek",
            academicDomain = AcademicDomain.BIOLOGY,
            createdAt = 1000L,
            updatedAt = 1000L,
        )
        val analytics = LearningAnalyticsSnapshot(
            generatedAtMillis = 1000L,
            studyDay = "2026-11-20",
            totalLearningNotes = 1,
            totalActiveCards = 2,
            totalSuspendedCards = 0,
            newCardsCount = 1,
            learningCardsCount = 0,
            dueReviewCardsCount = 1,
            relearningCardsCount = 0,
            reviewStateCardsCount = 1,
            totalCompletedReviews = 5,
            reviewsToday = 2,
            gradeDistribution = mapOf(RecallGrade.GOOD to 4, RecallGrade.AGAIN to 1),
            observedRecallSuccessRate = 0.8,
            isSampleSizeLimited = true,
            meanEstimatedRetrievability = 0.9,
            reviewedActiveCardsCount = 1,
            upcomingWorkload14Days = emptyList(),
            hardestCards = listOf(
                DifficultCardSummary("c1", note.id, "consolidation", "pekişme", CardType.WORD_RECOGNITION, 7.2, 1.5, 3, 5)
            ),
            frequentLapseCards = listOf(
                DifficultCardSummary("c1", note.id, "consolidation", "pekişme", CardType.WORD_RECOGNITION, 7.2, 1.5, 3, 5)
            ),
            notesByDomain = mapOf("BIOLOGY" to 1),
            notesByDocument = mapOf("Sleep Paper" to 1),
            totalPracticeAttempts = 3,
            practiceAttemptsByMode = mapOf(PracticeMode.CONTEXT_COMPLETION to 3),
        )
        var currentLang by mutableStateOf(AppLanguage.TURKISH)
        var currentTab by mutableStateOf(StudioTab.TODAY)

        compose.setContent {
            LexpiraTheme(appLanguage = currentLang) {
                VocabularyStudioContent(
                    state = VocabularyStudioUiState(
                        selectedTab = currentTab,
                        loading = false,
                        notes = listOf(note, noteSecondPair),
                        cards = listOf(details.card),
                        schedulingStates = mapOf(details.card.id to details.schedulingState),
                        decks = listOf(deck),
                        deckSummaries = listOf(
                            DeckSummary(
                                deck = deck,
                                totalCards = 1,
                                activeCards = 1,
                                suspendedCards = 0,
                                newCards = 1,
                                learningCards = 0,
                                dueReviewCards = 0,
                                relearningCards = 0,
                            )
                        ),
                        analytics = analytics,
                    ),
                    filteredNotes = listOf(note, noteSecondPair),
                    onBack = {},
                    onSelectTab = { currentTab = it },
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

        // Turkish mode: Tab 1 (Today)
        compose.onNodeWithText("Kelime Stüdyosu").assertIsDisplayed()
        compose.onNodeWithText("Bugünün Çalışma Planı").assertIsDisplayed()
        compose.onNodeWithText("Tekrara Başla").assertIsDisplayed()
        compose.onNodeWithText("Vocabulary Studio").assertDoesNotExist()
        compose.onNodeWithText("Start Review").assertDoesNotExist()

        // Tab 2 (My Vocabulary): check new filter chips localized in Turkish
        currentTab = StudioTab.MY_VOCABULARY
        compose.onNodeWithText("Tüm Belgeler").assertIsDisplayed()
        compose.onNodeWithText("Tüm Diller").assertIsDisplayed()
        compose.onNodeWithText("Tüm Alanlar").assertIsDisplayed()
        compose.onNodeWithText("Tüm Etiketler").assertIsDisplayed()

        // Tab 3 (Decks): check Archive button localized in Turkish
        currentTab = StudioTab.DECKS
        compose.onNodeWithText("Yeni Deste").assertIsDisplayed()
        compose.onNodeWithText("Arşivle").assertIsDisplayed()

        // Tab 4 (Practice)
        currentTab = StudioTab.PRACTICE
        compose.onNodeWithText("Aktif Pratik Modları").assertIsDisplayed()

        // Tab 5 (Insights): check newly exposed frequentLapseCards & practiceAttemptsByMode in Turkish
        currentTab = StudioTab.INSIGHTS
        compose.onNodeWithText("Öğrenme Analizi").assertIsDisplayed()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Modlara göre pratik denemeleri"))
        compose.onNodeWithText("Modlara göre pratik denemeleri").assertIsDisplayed()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Sık unutulanlar"))
        compose.onNodeWithText("Sık unutulanlar").assertIsDisplayed()

        // Switch to English mode and verify English labels appear cleanly
        currentLang = AppLanguage.ENGLISH
        currentTab = StudioTab.TODAY
        compose.onNodeWithText("Vocabulary Studio").assertIsDisplayed()
        compose.onNodeWithText("Start Review").assertIsDisplayed()
    }

    @Test
    fun `StudySessionContent and StudyHandwritingPad render Turkish labels with no English leakage`() {
        val details = sampleDetails(cardType = CardType.CONTEXTUAL_CLOZE)
        val rendered = DefaultCardTemplateRenderer().render(details.card, details.note)
        val session = sampleSession("sess-tr", details.card.id)

        compose.setContent {
            LexpiraTheme(appLanguage = AppLanguage.TURKISH) {
                StudySessionContent(
                    state = StudySessionUiState(
                        loading = false,
                        session = session,
                        currentCard = details,
                        renderedCard = rendered,
                        revealed = false,
                        showHandwritingPad = true,
                    ),
                    onBack = {},
                    onReveal = {},
                    onGrade = {},
                    onUndo = {},
                    onTogglePause = {},
                    onTerminate = {},
                    onToggleHandwriting = {},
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
                    onOpenSource = {},
                    onEditNote = {},
                )
            }
        }

        compose.onNodeWithText("Eksik ifadeyi tamamlayın").assertIsDisplayed()
        compose.onNodeWithText("İsteğe bağlı: cevabı açmadan önce yazın").assertIsDisplayed()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("S Pen Cevap Alanı (Yerel Karalama)"))
        compose.onNodeWithText("S Pen Cevap Alanı (Yerel Karalama)").assertIsDisplayed()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Cevabı Göster"))
        compose.onNodeWithText("Cevabı Göster").assertIsDisplayed()

        compose.onNodeWithText("Reveal Answer").assertDoesNotExist()
        compose.onNodeWithText("S Pen Answer Pad (Local Scratchpad)").assertDoesNotExist()
        compose.onNodeWithText("Fill in the missing term").assertDoesNotExist()
    }
}
