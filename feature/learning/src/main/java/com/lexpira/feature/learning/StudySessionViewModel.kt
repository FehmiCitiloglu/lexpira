package com.lexpira.feature.learning

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lexpira.core.annotation.model.FigureExcerptId
import com.lexpira.core.annotation.repository.FigureExcerptRepository
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.i18n.currentStrings
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.document.DocumentRepository
import com.lexpira.core.learning.domain.CardType
import com.lexpira.core.learning.domain.LearningSettings
import com.lexpira.core.learning.domain.LearningSettingsRepository
import com.lexpira.core.learning.domain.StudyCardWithDetails
import com.lexpira.core.learning.domain.StudySession
import com.lexpira.core.learning.domain.StudySessionStatus
import com.lexpira.core.learning.evaluation.AnswerEvaluationEngine
import com.lexpira.core.learning.evaluation.AnswerEvaluationResult
import com.lexpira.core.learning.review.LearningSessionManager
import com.lexpira.core.learning.scheduler.IntervalPreview
import com.lexpira.core.learning.scheduler.RecallGrade
import com.lexpira.core.learning.scheduler.StudyDayClock
import com.lexpira.core.learning.templates.CardTemplateRenderer
import com.lexpira.core.learning.templates.RenderedStudyCard
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

data class StudySessionUiState(
    val loading: Boolean = true,
    val session: StudySession? = null,
    val currentCard: StudyCardWithDetails? = null,
    val renderedCard: RenderedStudyCard? = null,
    val intervalPreviews: Map<RecallGrade, IntervalPreview> = emptyMap(),
    val revealed: Boolean = false,
    val grading: Boolean = false,
    val canUndo: Boolean = false,
    val sourceDocumentAvailable: Boolean = false,
    val sourceDocumentTitle: String? = null,
    val showHandwritingPad: Boolean = false,
    val distractionFreeMode: Boolean = false,
    val showKeyboardShortcuts: Boolean = false,
    val showGradingOnboarding: Boolean = false,
    val typedAnswer: String = "",
    val typedEvaluation: AnswerEvaluationResult? = null,
    val settings: LearningSettings = LearningSettings(),
    val pendingEventId: String = UUID.randomUUID().toString(),
    val cardShownAtMillis: Long = 0L,
    val message: String? = null,
    val currentImageFile: java.io.File? = null,
) {
    val isComplete: Boolean
        get() = session != null && (session.status == StudySessionStatus.COMPLETED || session.status == StudySessionStatus.TERMINATED || currentCard == null)
}

private data class StudySessionMediaServices(
    val figureExcerptRepository: FigureExcerptRepository? = null,
)

@HiltViewModel
class StudySessionViewModel private constructor(
    private val sessionManager: LearningSessionManager,
    private val renderer: CardTemplateRenderer,
    private val evaluator: AnswerEvaluationEngine,
    private val documentRepository: DocumentRepository,
    private val settingsRepository: LearningSettingsRepository,
    private val preferencesSource: UserPreferenceSource,
    private val clock: StudyDayClock,
    private val mediaServices: StudySessionMediaServices,
) : ViewModel() {

    private val figureExcerptRepository: FigureExcerptRepository? get() = mediaServices.figureExcerptRepository

    @Inject
    constructor(
        sessionManager: LearningSessionManager,
        renderer: CardTemplateRenderer,
        evaluator: AnswerEvaluationEngine,
        documentRepository: DocumentRepository,
        settingsRepository: LearningSettingsRepository,
        preferencesSource: UserPreferenceSource,
        clock: StudyDayClock,
        figureExcerptRepository: FigureExcerptRepository,
    ) : this(
        sessionManager = sessionManager,
        renderer = renderer,
        evaluator = evaluator,
        documentRepository = documentRepository,
        settingsRepository = settingsRepository,
        preferencesSource = preferencesSource,
        clock = clock,
        mediaServices = StudySessionMediaServices(figureExcerptRepository),
    )

    constructor(
        sessionManager: LearningSessionManager,
        renderer: CardTemplateRenderer,
        evaluator: AnswerEvaluationEngine,
        documentRepository: DocumentRepository,
        settingsRepository: LearningSettingsRepository,
        preferencesSource: UserPreferenceSource,
        clock: StudyDayClock,
    ) : this(
        sessionManager = sessionManager,
        renderer = renderer,
        evaluator = evaluator,
        documentRepository = documentRepository,
        settingsRepository = settingsRepository,
        preferencesSource = preferencesSource,
        clock = clock,
        mediaServices = StudySessionMediaServices(null),
    )

    private val _state = MutableStateFlow(StudySessionUiState())
    val state: StateFlow<StudySessionUiState> = _state.asStateFlow()

    private var initializedKey: String? = null

    fun startOrResume(deckId: String? = null, resumeExisting: Boolean = true) {
        val key = "${deckId.orEmpty()}:$resumeExisting"
        if (initializedKey == key && _state.value.session != null) return
        initializedKey = key

        viewModelScope.launch {
            _state.update { it.copy(loading = true, message = null) }
            val settings = settingsRepository.getSettings()
            val open = if (resumeExisting) {
                sessionManager.getOpenSession()?.takeIf { it.deckId == deckId || deckId == null }
            } else {
                null
            }

            val session = if (open != null) {
                if (open.status == StudySessionStatus.PAUSED) {
                    (sessionManager.resumeSession(open.id) as? AppResult.Ok)?.value ?: open
                } else {
                    open
                }
            } else {
                when (val started = sessionManager.startSession(deckId = deckId)) {
                    is AppResult.Ok -> started.value
                    is AppResult.Err -> {
                        val strings = preferencesSource.currentStrings()
                        _state.update {
                            it.copy(
                                loading = false,
                                settings = settings,
                                message = started.error.displayMessage(strings),
                            )
                        }
                        return@launch
                    }
                }
            }
            loadCurrentCardForSession(session, settings)
        }
    }

    private suspend fun loadCurrentCardForSession(
        session: StudySession,
        settings: LearningSettings = _state.value.settings,
    ) {
        val details = sessionManager.currentCard(session.id)
        val rendered = details?.let { renderer.render(it.card, it.note) }
        val previews = if (details != null) sessionManager.previewIntervalsForCurrentCard(session.id) else emptyMap()
        val doc = details?.note?.documentId?.let { documentRepository.get(com.lexpira.core.document.DocumentId(it)).getOrNull() }
        val docAvailable = doc != null && !doc.accessRevoked
        val docTitle = doc?.title ?: details?.note?.documentTitleSnapshot
        val figRepo = figureExcerptRepository
        val imageFile = details?.note?.imageExcerptId?.takeIf { it.isNotBlank() }?.let { excerptId ->
            figRepo?.get(FigureExcerptId(excerptId))?.let { excerpt ->
                figRepo.resolveImageFile(excerpt)
            }
        }

        _state.update {
            it.copy(
                loading = false,
                session = session,
                currentCard = details,
                renderedCard = rendered,
                intervalPreviews = previews,
                revealed = false,
                grading = false,
                canUndo = session.reviewsCompleted > 0,
                sourceDocumentAvailable = docAvailable,
                sourceDocumentTitle = docTitle,
                currentImageFile = imageFile,
                typedAnswer = "",
                typedEvaluation = null,
                settings = settings,
                showGradingOnboarding = !settings.gradingOnboardingSeen && details != null,
                pendingEventId = UUID.randomUUID().toString(),
                cardShownAtMillis = clock.nowMillis(),
            )
        }
    }

    fun revealAnswer() {
        val current = _state.value
        if (current.revealed || current.currentCard == null) return
        val typed = current.typedAnswer.trim()
        val eval = if (typed.isNotEmpty()) {
            val details = current.currentCard
            val note = details.note
            val card = details.card
            val (expected, alts, answerLanguage) = when (card.cardType) {
                CardType.CONTEXTUAL_CLOZE -> Triple(
                    card.frontConfig.clozeTargetText?.takeIf { it.isNotBlank() } ?: note.surfaceForm,
                    (card.frontConfig.acceptedAnswers + listOf(note.surfaceForm, note.lemma)).distinct(),
                    note.sourceLanguage,
                )
                CardType.REVERSE_TRANSLATION, CardType.LISTENING_RECOGNITION -> Triple(
                    note.surfaceForm,
                    (card.frontConfig.acceptedAnswers + listOf(note.lemma)).distinct(),
                    note.sourceLanguage,
                )
                CardType.SYNONYM_RECOGNITION -> Triple(
                    note.synonyms.firstOrNull() ?: note.surfaceForm,
                    (card.frontConfig.acceptedAnswers + note.synonyms).distinct(),
                    note.sourceLanguage,
                )
                CardType.WORD_RECOGNITION, CardType.MEANING_DISAMBIGUATION -> Triple(
                    current.renderedCard?.back?.primaryText ?: note.contextualMeaning,
                    (card.frontConfig.acceptedAnswers + note.alternativeMeanings).distinct(),
                    note.targetLanguage,
                )
                CardType.CONCEPT_QA -> Triple(
                    note.answerBack?.takeIf { it.isNotBlank() } ?: note.contextualMeaning,
                    card.frontConfig.acceptedAnswers,
                    note.targetLanguage,
                )
                CardType.MULTI_CLOZE_PASSAGE -> Triple(
                    card.frontConfig.acceptedAnswers.firstOrNull()
                        ?: card.frontConfig.clozeTargetText
                        ?: current.renderedCard?.back?.primaryText
                        ?: note.contextualMeaning,
                    card.frontConfig.acceptedAnswers,
                    note.sourceLanguage,
                )
                CardType.FORMULA_RECALL -> Triple(
                    note.formulaLatex?.takeIf { it.isNotBlank() }
                        ?: current.renderedCard?.back?.primaryText
                        ?: note.contextualMeaning,
                    (card.frontConfig.acceptedAnswers + listOfNotNull(note.formulaLatex, current.renderedCard?.back?.primaryText)).distinct(),
                    "en",
                )
                CardType.IMAGE_OCCLUSION_ONE, CardType.IMAGE_OCCLUSION_ALL -> Triple(
                    current.renderedCard?.back?.primaryText ?: note.answerBack ?: note.contextualMeaning,
                    card.frontConfig.acceptedAnswers,
                    note.targetLanguage,
                )
            }
            evaluator.evaluate(typed, expected, alts, answerLanguage)
        } else {
            null
        }
        _state.update { it.copy(revealed = true, typedEvaluation = eval) }
    }

    fun updateTypedAnswer(text: String) {
        _state.update { it.copy(typedAnswer = text) }
    }

    fun grade(grade: RecallGrade) {
        val snap = _state.value
        val session = snap.session ?: return
        val details = snap.currentCard ?: return
        if (!snap.revealed || snap.grading) return

        val durationMs = (clock.nowMillis() - snap.cardShownAtMillis).coerceAtLeast(0L)
        _state.update { it.copy(grading = true, message = null) }

        viewModelScope.launch {
            val res = sessionManager.submitGrade(
                sessionId = session.id,
                cardId = details.card.id,
                grade = grade,
                responseDurationMs = durationMs,
                eventId = snap.pendingEventId,
            )
            when (res) {
                is AppResult.Ok -> loadCurrentCardForSession(res.value.session)
                is AppResult.Err -> {
                    val strings = preferencesSource.currentStrings()
                    _state.update { it.copy(grading = false, message = res.error.displayMessage(strings)) }
                }
            }
        }
    }

    fun undoLastGrade() {
        val snap = _state.value
        val session = snap.session ?: return
        if (snap.grading || !snap.canUndo) return
        _state.update { it.copy(grading = true, message = null) }
        viewModelScope.launch {
            val strings = preferencesSource.currentStrings()
            when (val res = sessionManager.undoLastGrade(session.id)) {
                is AppResult.Ok -> {
                    loadCurrentCardForSession(res.value.session)
                    _state.update { it.copy(message = strings.learning.common.msgUndidLastRating) }
                }
                is AppResult.Err -> _state.update { it.copy(grading = false, message = res.error.displayMessage(strings)) }
            }
        }
    }

    fun togglePause() {
        val session = _state.value.session ?: return
        viewModelScope.launch {
            val res = if (session.status == StudySessionStatus.PAUSED) {
                sessionManager.resumeSession(session.id)
            } else {
                sessionManager.pauseSession(session.id)
            }
            if (res is AppResult.Ok) {
                _state.update { it.copy(session = res.value) }
            }
        }
    }

    fun terminateSession() {
        val session = _state.value.session ?: return
        viewModelScope.launch {
            val res = sessionManager.terminateSession(session.id)
            if (res is AppResult.Ok) {
                _state.update { it.copy(session = res.value, currentCard = null, renderedCard = null) }
            }
        }
    }

    fun toggleHandwritingPad() {
        _state.update { it.copy(showHandwritingPad = !it.showHandwritingPad) }
    }

    fun toggleDistractionFreeMode() {
        _state.update { it.copy(distractionFreeMode = !it.distractionFreeMode) }
    }

    fun setShowKeyboardShortcuts(show: Boolean) {
        _state.update { it.copy(showKeyboardShortcuts = show) }
    }

    fun dismissGradingOnboarding() {
        _state.update { it.copy(showGradingOnboarding = false) }
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(gradingOnboardingSeen = true) }
        }
    }

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }
}
