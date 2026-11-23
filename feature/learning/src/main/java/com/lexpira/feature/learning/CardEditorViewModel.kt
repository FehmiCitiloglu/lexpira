package com.lexpira.feature.learning

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.i18n.currentStrings
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.dictionary.domain.AcademicDomain
import com.lexpira.core.dictionary.domain.PartOfSpeech
import com.lexpira.core.learning.ai.AiCardAssistRequest
import com.lexpira.core.learning.ai.AiCardAssistTask
import com.lexpira.core.learning.ai.AiCardSuggestionPreview
import com.lexpira.core.learning.ai.AiCardSuggestionResult
import com.lexpira.core.learning.ai.AiCardSuggestionService
import com.lexpira.core.learning.domain.CardFrontConfig
import com.lexpira.core.learning.domain.CardTemplateRepository
import com.lexpira.core.learning.domain.CardType
import com.lexpira.core.learning.domain.DeckRepository
import com.lexpira.core.learning.domain.DuplicateCandidate
import com.lexpira.core.learning.domain.LearningDeck
import com.lexpira.core.learning.domain.LearningNote
import com.lexpira.core.learning.domain.LearningNoteRepository
import com.lexpira.core.learning.domain.NoteExtractionSource
import com.lexpira.core.learning.domain.StudyCard
import com.lexpira.core.learning.domain.StudyCardRepository
import com.lexpira.core.learning.scheduler.SchedulerMemoryState
import com.lexpira.core.learning.scheduler.StudyDayClock
import com.lexpira.core.learning.templates.BuiltInCardTemplates
import com.lexpira.core.learning.templates.CardGenerationService
import com.lexpira.core.learning.templates.ClozeEngine
import com.lexpira.core.learning.templates.ClozeResolution
import com.lexpira.core.learning.templates.ClozeSpan
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID
import javax.inject.Inject

data class CardEditorUiState(
    val loading: Boolean = true,
    val note: LearningNote? = null,
    val cards: List<StudyCard> = emptyList(),
    val schedulingByCardId: Map<String, SchedulerMemoryState> = emptyMap(),
    val decks: List<LearningDeck> = emptyList(),
    val duplicates: List<DuplicateCandidate> = emptyList(),
    // Editable form fields
    val contextualMeaning: String = "",
    val alternativeMeaningsText: String = "",
    val synonymsText: String = "",
    val translatedSentence: String = "",
    val grammarNote: String = "",
    val tagsText: String = "",
    val partOfSpeech: PartOfSpeech? = null,
    val academicDomain: AcademicDomain? = null,
    val sourceSentenceUnlocked: Boolean = false,
    val sourceSentenceDraft: String = "",
    // Phase 6 non-lexical editable fields
    val promptFront: String = "",
    val answerBack: String = "",
    val formulaLatex: String = "",
    // Cloze resolution preview
    val clozeResolution: ClozeResolution? = null,
    // Optional EVREN AI assist state
    val aiPreview: AiCardSuggestionPreview? = null,
    val aiResult: AiCardSuggestionResult? = null,
    val aiBusy: Boolean = false,
    val saving: Boolean = false,
    val message: String? = null,
)

@HiltViewModel
class CardEditorViewModel @Inject constructor(
    private val noteRepository: LearningNoteRepository,
    private val cardRepository: StudyCardRepository,
    private val deckRepository: DeckRepository,
    private val templateRepository: CardTemplateRepository,
    private val cardGenerator: CardGenerationService,
    private val aiSuggestionService: AiCardSuggestionService,
    private val preferencesSource: UserPreferenceSource,
    private val clock: StudyDayClock,
) : ViewModel() {

    private val _state = MutableStateFlow(CardEditorUiState())
    val state: StateFlow<CardEditorUiState> = _state.asStateFlow()

    fun load(noteId: String) {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, message = null) }
            val note = noteRepository.byId(noteId)
            if (note == null) {
                val strings = preferencesSource.currentStrings()
                _state.update { it.copy(loading = false, message = strings.learning.common.msgNoteNotFound) }
                return@launch
            }
            val cards = cardRepository.forNote(noteId)
            val states = cards.mapNotNull { c -> cardRepository.schedulingState(c.id)?.let { c.id to it } }.toMap()
            val decks = deckRepository.allDecks()
            val duplicates = noteRepository.detectDuplicates(note)
            val clozeRes = ClozeEngine.generate(
                sourceSentence = note.sourceSentence,
                surfaceForm = note.surfaceForm,
                lemma = note.lemma,
                language = note.sourceLanguage,
                extractionMethod = note.extractionMethod,
            )
            _state.update {
                it.copy(
                    loading = false,
                    note = note,
                    cards = cards,
                    schedulingByCardId = states,
                    decks = decks,
                    duplicates = duplicates,
                    contextualMeaning = note.contextualMeaning,
                    alternativeMeaningsText = note.alternativeMeanings.joinToString(", "),
                    synonymsText = note.synonyms.joinToString(", "),
                    translatedSentence = note.translatedSentence.orEmpty(),
                    grammarNote = note.grammarNote.orEmpty(),
                    tagsText = note.tags.joinToString(", "),
                    partOfSpeech = note.partOfSpeech,
                    academicDomain = note.academicDomain,
                    sourceSentenceDraft = note.sourceSentence,
                    sourceSentenceUnlocked = false,
                    promptFront = note.promptFront.orEmpty(),
                    answerBack = note.answerBack.orEmpty(),
                    formulaLatex = note.formulaLatex.orEmpty(),
                    clozeResolution = clozeRes,
                )
            }
        }
    }

    fun updateContextualMeaning(value: String) = _state.update { it.copy(contextualMeaning = value) }
    fun updateAlternativeMeanings(value: String) = _state.update { it.copy(alternativeMeaningsText = value) }
    fun updateSynonyms(value: String) = _state.update { it.copy(synonymsText = value) }
    fun updateTranslatedSentence(value: String) = _state.update { it.copy(translatedSentence = value) }
    fun updateGrammarNote(value: String) = _state.update { it.copy(grammarNote = value) }
    fun updateTags(value: String) = _state.update { it.copy(tagsText = value) }
    fun setPartOfSpeech(pos: PartOfSpeech?) = _state.update { it.copy(partOfSpeech = pos) }
    fun setAcademicDomain(domain: AcademicDomain?) = _state.update { it.copy(academicDomain = domain) }
    fun unlockSourceSentence() = _state.update { it.copy(sourceSentenceUnlocked = true) }
    fun updateSourceSentenceDraft(value: String) = _state.update { it.copy(sourceSentenceDraft = value) }
    fun updatePromptFront(value: String) = _state.update { it.copy(promptFront = value) }
    fun updateAnswerBack(value: String) = _state.update { it.copy(answerBack = value) }
    fun updateFormulaLatex(value: String) = _state.update { it.copy(formulaLatex = value) }

    /**
     * Saves edits to the [LearningNote] without EVER losing card scheduling states or review history!
     */
    fun saveNoteChanges() {
        val s = _state.value
        val existing = s.note ?: return
        val cleanMeaning = s.contextualMeaning.trim()
        if (cleanMeaning.isEmpty()) {
            viewModelScope.launch {
                val strings = preferencesSource.currentStrings()
                _state.update { it.copy(message = strings.learning.common.msgMeaningEmpty) }
            }
            return
        }
        val edited = existing.userEditedFields.toMutableSet()
        if (cleanMeaning != existing.contextualMeaning) edited += "contextualMeaning"
        val alts = splitCsvList(s.alternativeMeaningsText)
        val syns = splitCsvList(s.synonymsText)
        val tags = splitCsvList(s.tagsText).map { it.lowercase(Locale.ROOT) }.distinct()
        val trans = s.translatedSentence.trim().takeIf { it.isNotEmpty() }
        val grammar = s.grammarNote.trim().takeIf { it.isNotEmpty() }
        val sentence = if (s.sourceSentenceUnlocked && s.sourceSentenceDraft.isNotBlank()) {
            if (s.sourceSentenceDraft.trim() != existing.sourceSentence) edited += "sourceSentence"
            s.sourceSentenceDraft.trim()
        } else {
            existing.sourceSentence
        }

        val updated = existing.copy(
            contextualMeaning = cleanMeaning,
            alternativeMeanings = alts,
            synonyms = syns,
            translatedSentence = trans,
            grammarNote = grammar,
            tags = tags,
            partOfSpeech = s.partOfSpeech,
            academicDomain = s.academicDomain,
            sourceSentence = sentence,
            promptFront = s.promptFront.trim().takeIf { it.isNotEmpty() },
            answerBack = s.answerBack.trim().takeIf { it.isNotEmpty() },
            formulaLatex = s.formulaLatex.trim().takeIf { it.isNotEmpty() },
            userEditedFields = edited,
            updatedAt = clock.nowMillis(),
        )
        viewModelScope.launch {
            _state.update { it.copy(saving = true) }
            val res = noteRepository.upsert(updated)
            val strings = preferencesSource.currentStrings()
            _state.update {
                it.copy(
                    saving = false,
                    note = (res as? AppResult.Ok)?.value ?: existing,
                    message = if (res is AppResult.Ok) strings.learning.common.msgNoteSaved else strings.learning.common.msgNoteSaveFailed,
                )
            }
            load(existing.id)
        }
    }

    fun addCardType(type: CardType, deckId: String, explicitClozeSpan: ClozeSpan? = null) {
        val note = _state.value.note ?: return
        viewModelScope.launch {
            val strings = preferencesSource.currentStrings()
            val templates = templateRepository.ensureDefaultTemplates()
            val deck = deckRepository.deckById(deckId) ?: deckRepository.ensureDefaults().first
            val now = clock.nowMillis()
            val report = cardGenerator.generateCards(
                note = note,
                deckId = deck.id,
                enabledTemplates = templates,
                requestedTypes = setOf(type),
                existingCardTypes = emptySet(),
                nowMillis = now,
            )
            val cardToCreate = if (type == CardType.CONTEXTUAL_CLOZE && explicitClozeSpan != null) {
                val base = report.cards.firstOrNull() ?: StudyCard(
                    id = UUID.randomUUID().toString(),
                    learningNoteId = note.id,
                    cardType = CardType.CONTEXTUAL_CLOZE,
                    templateId = BuiltInCardTemplates.ID_CONTEXTUAL_CLOZE,
                    deckId = deck.id,
                    siblingGroupId = note.id,
                    createdAt = now,
                    updatedAt = now,
                )
                base.copy(
                    frontConfig = CardFrontConfig(
                        clozeStartOffset = explicitClozeSpan.startIndex,
                        clozeEndOffset = explicitClozeSpan.endIndex,
                        clozeTargetText = explicitClozeSpan.matchedText,
                        acceptedAnswers = listOf(explicitClozeSpan.matchedText, note.surfaceForm, note.lemma).distinct(),
                    ),
                )
            } else {
                report.cards.firstOrNull()
            }

            if (cardToCreate == null) {
                val reason = report.skippedReasons[type]
                    ?: strings.learning.common.msgCardTypeAddFailed(LearningFormatters.cardTypeLabel(type, strings))
                _state.update { it.copy(message = reason) }
                return@launch
            }
            cardRepository.createCardWithInitialState(cardToCreate, deck.schedulerPresetId)
            load(note.id)
            _state.update {
                it.copy(message = strings.learning.common.msgCardTypeAdded(LearningFormatters.cardTypeLabel(type, strings)))
            }
        }
    }

    fun toggleSuspend(card: StudyCard) {
        val noteId = _state.value.note?.id ?: return
        viewModelScope.launch {
            cardRepository.setSuspended(card.id, !card.suspended)
            load(noteId)
        }
    }

    fun moveCardToDeck(cardId: String, deckId: String) {
        val noteId = _state.value.note?.id ?: return
        viewModelScope.launch {
            val strings = preferencesSource.currentStrings()
            cardRepository.moveCardToDeck(cardId, deckId)
            load(noteId)
            _state.update { it.copy(message = strings.learning.common.msgCardMoved) }
        }
    }

    fun resetCardSchedule(cardId: String) {
        val noteId = _state.value.note?.id ?: return
        viewModelScope.launch {
            val strings = preferencesSource.currentStrings()
            cardRepository.resetScheduling(cardId, confirmed = true)
            load(noteId)
            _state.update { it.copy(message = strings.learning.common.msgScheduleReset) }
        }
    }

    fun deleteCard(cardId: String) {
        val noteId = _state.value.note?.id ?: return
        viewModelScope.launch {
            cardRepository.deleteCard(cardId)
            load(noteId)
        }
    }

    fun mergeDuplicateIntoCurrent(duplicateNoteId: String) {
        val currentId = _state.value.note?.id ?: return
        viewModelScope.launch {
            val strings = preferencesSource.currentStrings()
            val res = noteRepository.mergeNotes(sourceNoteId = duplicateNoteId, targetNoteId = currentId)
            when (res) {
                is AppResult.Ok -> {
                    load(currentId)
                    _state.update {
                        it.copy(
                            message = strings.learning.common.msgMergedDuplicate(
                                res.value.movedCardIds.size,
                                res.value.preservedReviewEventCount,
                            ),
                        )
                    }
                }
                is AppResult.Err -> _state.update { it.copy(message = res.error.displayMessage(strings)) }
            }
        }
    }

    // ---- Optional EVREN AI Card Assistant (explicit user action + preview + validation + approval) ----

    fun prepareAiAssistPreview(task: AiCardAssistTask) {
        val note = _state.value.note ?: return
        viewModelScope.launch {
            val req = AiCardAssistRequest(
                task = task,
                noteId = note.id,
                targetWord = note.surfaceForm,
                lemma = note.lemma,
                sourceLanguage = note.sourceLanguage,
                targetLanguage = note.targetLanguage,
                currentMeaning = note.contextualMeaning,
                sourceSentence = note.sourceSentence,
                alternativeMeaningToCompare = note.alternativeMeanings.firstOrNull(),
                knownSenseId = note.lexicalSenseId,
            )
            val preview = aiSuggestionService.preview(req)
            _state.update { it.copy(aiPreview = preview, aiResult = null) }
        }
    }

    fun cancelAiAssist() {
        _state.update { it.copy(aiPreview = null, aiResult = null, aiBusy = false) }
    }

    fun sendApprovedAiAssistRequest() {
        val preview = _state.value.aiPreview ?: return
        val note = _state.value.note ?: return
        viewModelScope.launch {
            _state.update { it.copy(aiBusy = true, message = null) }
            val strings = preferencesSource.currentStrings()
            val res = aiSuggestionService.requestSuggestion(
                request = preview.boundedRequest,
                documentId = note.documentId,
                explicitConsent = true,
            )
            _state.update {
                when (res) {
                    is AppResult.Ok -> it.copy(aiBusy = false, aiPreview = null, aiResult = res.value)
                    is AppResult.Err -> it.copy(aiBusy = false, aiPreview = null, message = res.error.displayMessage(strings))
                }
            }
        }
    }

    fun approveAiSuggestion(
        applyDefinition: Boolean,
        applyExample: Boolean,
        applyGrammar: Boolean,
        applySimplified: Boolean = false,
        applySenseDifference: Boolean = false,
        applyCloze: Boolean = false,
        applyDistractors: Boolean = false,
        applyProposedCards: Boolean = false,
    ) {
        val note = _state.value.note ?: return
        val aiRes = _state.value.aiResult ?: return
        viewModelScope.launch {
            val strings = preferencesSource.currentStrings()
            val updated = aiSuggestionService.applyApprovedSuggestion(
                note = note,
                approved = aiRes.suggestion,
                provenance = aiRes.provenance,
                applyClearerDefinition = applyDefinition,
                applyExample = applyExample,
                applyGrammarNote = applyGrammar,
                applySimplifiedExplanation = applySimplified,
                applySenseDifference = applySenseDifference,
                applyClozeExample = applyCloze,
            )
            noteRepository.upsert(updated)

            val now = clock.nowMillis()
            val currentCards = cardRepository.forNote(note.id)
            val targetDeckId = currentCards.firstOrNull()?.deckId ?: deckRepository.ensureDefaults().first.id
            val targetDeck = deckRepository.deckById(targetDeckId) ?: deckRepository.ensureDefaults().first

            if (applyCloze && !aiRes.suggestion.clozeAnswer.isNullOrBlank()) {
                val clozeAnswer = aiRes.suggestion.clozeAnswer!!.trim()
                val existingCloze = currentCards.firstOrNull { it.cardType == CardType.CONTEXTUAL_CLOZE }
                if (existingCloze != null) {
                    cardRepository.updateCard(
                        existingCloze.copy(
                            frontConfig = existingCloze.frontConfig.copy(
                                clozeTargetText = clozeAnswer,
                                acceptedAnswers = (existingCloze.frontConfig.acceptedAnswers + clozeAnswer).distinct(),
                            ),
                        ),
                    )
                } else {
                    val clozeCard = StudyCard(
                        id = UUID.randomUUID().toString(),
                        learningNoteId = note.id,
                        cardType = CardType.CONTEXTUAL_CLOZE,
                        templateId = BuiltInCardTemplates.ID_CONTEXTUAL_CLOZE,
                        deckId = targetDeck.id,
                        siblingGroupId = note.id,
                        frontConfig = CardFrontConfig(
                            clozeTargetText = clozeAnswer,
                            acceptedAnswers = listOf(clozeAnswer, note.surfaceForm, note.lemma).distinct(),
                        ),
                        createdAt = now,
                        updatedAt = now,
                    )
                    cardRepository.createCardWithInitialState(clozeCard, targetDeck.schedulerPresetId)
                }
            }

            if (applyDistractors && aiRes.suggestion.distractors.isNotEmpty()) {
                val distractors = aiRes.suggestion.distractors.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                val targetCards = currentCards.filter {
                    it.cardType == CardType.MEANING_DISAMBIGUATION || it.cardType == CardType.WORD_RECOGNITION
                }
                for (card in targetCards) {
                    cardRepository.updateCard(
                        card.copy(frontConfig = card.frontConfig.copy(customDistractors = distractors)),
                    )
                }
            }

            var createdProposedCount = 0
            if (applyProposedCards && aiRes.suggestion.proposedCardNotes.isNotEmpty()) {
                val templates = templateRepository.ensureDefaultTemplates()
                for (item in aiRes.suggestion.proposedCardNotes) {
                    val word = item.word.trim()
                    val meaning = item.meaning.trim()
                    if (word.isEmpty() || meaning.isEmpty()) continue
                    val proposedNote = LearningNote(
                        id = "note-ai-${UUID.randomUUID()}",
                        lemma = word,
                        normalizedLemma = word.lowercase(Locale.ROOT),
                        surfaceForm = word,
                        sourceLanguage = note.sourceLanguage,
                        targetLanguage = note.targetLanguage,
                        contextualMeaning = meaning,
                        sourceSentence = item.exampleSentence?.trim().orEmpty(),
                        documentId = note.documentId,
                        documentTitleSnapshot = note.documentTitleSnapshot,
                        documentRevision = note.documentRevision,
                        pageIndex = note.pageIndex,
                        academicDomain = note.academicDomain,
                        tags = note.tags,
                        providerProvenance = listOf(aiRes.provenance),
                        extractionMethod = NoteExtractionSource.MANUAL,
                        createdAt = now,
                        updatedAt = now,
                    )
                    if (noteRepository.upsert(proposedNote) is AppResult.Ok) {
                        val gen = cardGenerator.generateCards(
                            note = proposedNote,
                            deckId = targetDeck.id,
                            enabledTemplates = templates,
                            requestedTypes = setOf(CardType.WORD_RECOGNITION),
                            existingCardTypes = emptySet(),
                            nowMillis = now,
                        )
                        gen.cards.forEach { cardRepository.createCardWithInitialState(it, targetDeck.schedulerPresetId) }
                        createdProposedCount++
                    }
                }
            }

            val feedback = if (createdProposedCount > 0) {
                strings.learning.common.msgProposedCardsCreated(createdProposedCount)
            } else {
                strings.learning.common.msgAppliedAiSuggestion
            }
            _state.update { it.copy(aiResult = null, message = feedback) }
            load(note.id)
        }
    }

    fun clearMessage() = _state.update { it.copy(message = null) }

    private fun splitCsvList(raw: String): List<String> =
        raw.split(",", ";", "\n").map { it.trim() }.filter { it.isNotEmpty() }.distinct()
}
