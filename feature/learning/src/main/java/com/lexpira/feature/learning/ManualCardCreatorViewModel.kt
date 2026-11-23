package com.lexpira.feature.learning

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lexpira.core.annotation.repository.TagRepository
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.i18n.currentStrings
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.dictionary.domain.AcademicDomain
import com.lexpira.core.dictionary.domain.LexicalProvenance
import com.lexpira.core.dictionary.domain.PartOfSpeech
import com.lexpira.core.learning.domain.CardTemplateRepository
import com.lexpira.core.learning.domain.DeckRepository
import com.lexpira.core.learning.domain.LearningDeck
import com.lexpira.core.learning.domain.LearningNote
import com.lexpira.core.learning.domain.LearningNoteKind
import com.lexpira.core.learning.domain.LearningNoteRepository
import com.lexpira.core.learning.domain.NoteExtractionSource
import com.lexpira.core.learning.domain.StudyCardRepository
import com.lexpira.core.learning.scheduler.StudyDayClock
import com.lexpira.core.learning.templates.CardGenerationService
import com.lexpira.core.learning.templates.ClozeEngine
import com.lexpira.core.learning.templates.MathFormulaFormatter
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID
import javax.inject.Inject

data class ManualCardCreatorUiState(
    val noteKind: LearningNoteKind = LearningNoteKind.CONCEPT_QA,
    val decks: List<LearningDeck> = emptyList(),
    val selectedDeckId: String = LearningDeck.DEFAULT_DECK_ID,
    val availableTags: List<String> = emptyList(),
    // Form fields
    val termOrTitle: String = "",
    val promptFront: String = "",
    val answerBack: String = "",
    val formulaLatex: String = "",
    val contextSentence: String = "",
    val sourceLanguage: String = "en",
    val targetLanguage: String = "tr",
    val partOfSpeech: PartOfSpeech? = null,
    val academicDomain: AcademicDomain? = null,
    val tagsText: String = "",
    val saving: Boolean = false,
    val createdCardCount: Int? = null,
    val message: String? = null,
) {
    val clozeIndicesCount: Int
        get() = if (noteKind == LearningNoteKind.PASSAGE_CLOZE) {
            ClozeEngine.distinctMultiClozeIndices(promptFront).size
        } else {
            0
        }

    val nextClozeIndex: Int
        get() = (ClozeEngine.distinctMultiClozeIndices(promptFront).maxOrNull() ?: 0) + 1

    val formattedFormulaPreview: String
        get() = MathFormulaFormatter.format(formulaLatex)

    val canSave: Boolean
        get() = when (noteKind) {
            LearningNoteKind.VOCABULARY -> termOrTitle.isNotBlank() && answerBack.isNotBlank()
            LearningNoteKind.CONCEPT_QA -> promptFront.isNotBlank() && answerBack.isNotBlank()
            LearningNoteKind.PASSAGE_CLOZE -> promptFront.isNotBlank() && clozeIndicesCount > 0
            LearningNoteKind.FORMULA -> promptFront.isNotBlank() && formulaLatex.isNotBlank()
            LearningNoteKind.IMAGE_OCCLUSION -> false
        }
}

@HiltViewModel
class ManualCardCreatorViewModel @Inject constructor(
    private val noteRepository: LearningNoteRepository,
    private val cardRepository: StudyCardRepository,
    private val deckRepository: DeckRepository,
    private val templateRepository: CardTemplateRepository,
    private val cardGenerator: CardGenerationService,
    private val tagRepository: TagRepository,
    private val preferencesSource: UserPreferenceSource,
    private val clock: StudyDayClock,
) : ViewModel() {

    private val _state = MutableStateFlow(ManualCardCreatorUiState())
    val state: StateFlow<ManualCardCreatorUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val (defaultDeck, _) = deckRepository.ensureDefaults()
            templateRepository.ensureDefaultTemplates()
            val decks = deckRepository.allDecks().filter { !it.archived }
            val tags = tagRepository.all().map { it.name }
            _state.update {
                it.copy(
                    decks = decks,
                    selectedDeckId = defaultDeck.id,
                    availableTags = tags,
                )
            }
        }
    }

    fun selectNoteKind(kind: LearningNoteKind) = _state.update { it.copy(noteKind = kind, message = null) }
    fun selectDeck(deckId: String) = _state.update { it.copy(selectedDeckId = deckId) }
    fun updateTermOrTitle(v: String) = _state.update { it.copy(termOrTitle = v) }
    fun updatePromptFront(v: String) = _state.update { it.copy(promptFront = v) }
    fun updateAnswerBack(v: String) = _state.update { it.copy(answerBack = v) }
    fun updateFormulaLatex(v: String) = _state.update { it.copy(formulaLatex = v) }
    fun updateContextSentence(v: String) = _state.update { it.copy(contextSentence = v) }
    fun updateSourceLanguage(v: String) = _state.update { it.copy(sourceLanguage = v) }
    fun updateTargetLanguage(v: String) = _state.update { it.copy(targetLanguage = v) }
    fun setPartOfSpeech(pos: PartOfSpeech?) = _state.update { it.copy(partOfSpeech = pos) }
    fun setAcademicDomain(domain: AcademicDomain?) = _state.update { it.copy(academicDomain = domain) }
    fun updateTags(v: String) = _state.update { it.copy(tagsText = v) }

    fun toggleTagChip(tagName: String) {
        val list = splitTags(_state.value.tagsText).toMutableList()
        val idx = list.indexOfFirst { it.equals(tagName, ignoreCase = true) }
        if (idx >= 0) list.removeAt(idx) else list.add(tagName)
        _state.update { it.copy(tagsText = list.joinToString(", ")) }
    }

    fun save() {
        val s = _state.value
        if (!s.canSave || s.saving) return
        viewModelScope.launch {
            _state.update { it.copy(saving = true, message = null) }
            val strings = preferencesSource.currentStrings()
            val now = clock.nowMillis()
            val (defaultDeck, defaultPreset) = deckRepository.ensureDefaults()
            val targetDeck = deckRepository.deckById(s.selectedDeckId) ?: defaultDeck
            val activeTemplates = templateRepository.ensureDefaultTemplates()
            val tags = splitTags(s.tagsText)

            val surface = when (s.noteKind) {
                LearningNoteKind.VOCABULARY -> s.termOrTitle.trim()
                LearningNoteKind.CONCEPT_QA -> s.promptFront.trim().take(120)
                LearningNoteKind.PASSAGE_CLOZE -> s.termOrTitle.trim().ifBlank {
                    ClozeEngine.stripMultiClozeMarkup(s.promptFront).take(90)
                }
                LearningNoteKind.FORMULA -> s.promptFront.trim().take(120)
                LearningNoteKind.IMAGE_OCCLUSION -> s.termOrTitle.trim()
            }
            val meaning = when (s.noteKind) {
                LearningNoteKind.VOCABULARY, LearningNoteKind.CONCEPT_QA -> s.answerBack.trim()
                LearningNoteKind.PASSAGE_CLOZE -> s.answerBack.trim().ifBlank {
                    ClozeEngine.parseMultiCloze(s.promptFront).joinToString(" · ") { it.answer }
                }
                LearningNoteKind.FORMULA -> s.answerBack.trim().ifBlank { s.formattedFormulaPreview }
                LearningNoteKind.IMAGE_OCCLUSION -> s.answerBack.trim()
            }
            val sourceSentence = when (s.noteKind) {
                LearningNoteKind.PASSAGE_CLOZE -> s.promptFront.trim()
                else -> s.contextSentence.trim().ifBlank { surface }
            }

            val note = LearningNote(
                id = "note-manual-${UUID.randomUUID()}",
                lemma = surface,
                normalizedLemma = surface.lowercase(Locale.ROOT),
                surfaceForm = surface,
                sourceLanguage = s.sourceLanguage.trim().ifBlank { "en" },
                targetLanguage = s.targetLanguage.trim().ifBlank { "tr" },
                partOfSpeech = if (s.noteKind == LearningNoteKind.VOCABULARY) s.partOfSpeech else null,
                contextualMeaning = meaning,
                sourceSentence = sourceSentence,
                academicDomain = s.academicDomain ?: targetDeck.academicDomain,
                tags = tags,
                providerProvenance = listOf(LexicalProvenance.UserAuthored(now)),
                extractionMethod = NoteExtractionSource.MANUAL,
                createdAt = now,
                updatedAt = now,
                noteKind = s.noteKind,
                promptFront = s.promptFront.trim().takeIf { it.isNotEmpty() },
                answerBack = s.answerBack.trim().takeIf { it.isNotEmpty() },
                formulaLatex = if (s.noteKind == LearningNoteKind.FORMULA) s.formulaLatex.trim() else null,
            )

            val savedNote = noteRepository.upsert(note)
            if (savedNote is AppResult.Err) {
                _state.update { it.copy(saving = false, message = savedNote.error.displayMessage(strings)) }
                return@launch
            }

            val report = cardGenerator.generateCards(
                note = (savedNote as AppResult.Ok).value,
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

            _state.update {
                it.copy(
                    saving = false,
                    createdCardCount = report.cards.size,
                    termOrTitle = "",
                    promptFront = "",
                    answerBack = "",
                    formulaLatex = "",
                    contextSentence = "",
                    message = strings.learning.ecosystem.fsrsCardCreatedToast(report.cards.size),
                )
            }
        }
    }

    fun clearMessage() = _state.update { it.copy(message = null) }

    private fun splitTags(raw: String): List<String> =
        raw.split(",", ";", "\n").map { it.trim() }.filter { it.isNotEmpty() }.distinct()
}
