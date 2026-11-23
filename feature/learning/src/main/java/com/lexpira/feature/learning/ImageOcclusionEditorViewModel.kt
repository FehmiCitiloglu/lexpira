package com.lexpira.feature.learning

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lexpira.core.annotation.model.FigureExcerpt
import com.lexpira.core.annotation.model.FigureExcerptId
import com.lexpira.core.annotation.repository.FigureExcerptRepository
import com.lexpira.core.annotation.repository.TagRepository
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.i18n.currentStrings
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.dictionary.domain.LexicalProvenance
import com.lexpira.core.learning.domain.CardFrontConfig
import com.lexpira.core.learning.domain.CardTemplateRepository
import com.lexpira.core.learning.domain.CardType
import com.lexpira.core.learning.domain.DeckRepository
import com.lexpira.core.learning.domain.LearningDeck
import com.lexpira.core.learning.domain.LearningNote
import com.lexpira.core.learning.domain.LearningNoteKind
import com.lexpira.core.learning.domain.LearningNoteRepository
import com.lexpira.core.learning.domain.NoteExtractionSource
import com.lexpira.core.learning.domain.OcclusionRect
import com.lexpira.core.learning.domain.StudyCard
import com.lexpira.core.learning.domain.StudyCardRepository
import com.lexpira.core.learning.scheduler.StudyDayClock
import com.lexpira.core.learning.templates.BuiltInCardTemplates
import com.lexpira.core.learning.templates.CardGenerationService
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.UUID
import javax.inject.Inject

data class ImageOcclusionEditorUiState(
    val loading: Boolean = true,
    val existingNoteId: String? = null,
    val availableExcerpts: List<FigureExcerpt> = emptyList(),
    val selectedExcerpt: FigureExcerpt? = null,
    val imageFile: File? = null,
    val title: String = "",
    val extraNotes: String = "",
    val decks: List<LearningDeck> = emptyList(),
    val selectedDeckId: String = LearningDeck.DEFAULT_DECK_ID,
    val availableTags: List<String> = emptyList(),
    val tagsText: String = "",
    val hideAllMode: Boolean = true,
    val masks: List<OcclusionRect> = emptyList(),
    val selectedMaskId: String? = null,
    val saving: Boolean = false,
    val savedCardCount: Int? = null,
    val message: String? = null,
) {
    val selectedMask: OcclusionRect? get() = masks.firstOrNull { it.id == selectedMaskId }
    val uniqueCardGroupCount: Int get() = masks.map { it.effectiveGroupKey }.distinct().size
}

@HiltViewModel
class ImageOcclusionEditorViewModel @Inject constructor(
    private val noteRepository: LearningNoteRepository,
    private val cardRepository: StudyCardRepository,
    private val deckRepository: DeckRepository,
    private val templateRepository: CardTemplateRepository,
    private val cardGenerator: CardGenerationService,
    private val figureExcerptRepository: FigureExcerptRepository,
    private val tagRepository: TagRepository,
    private val preferencesSource: UserPreferenceSource,
    private val clock: StudyDayClock,
) : ViewModel() {

    private val _state = MutableStateFlow(ImageOcclusionEditorUiState())
    val state: StateFlow<ImageOcclusionEditorUiState> = _state.asStateFlow()

    fun load(noteId: String? = null, excerptId: String? = null) {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, message = null, savedCardCount = null) }
            val (defaultDeck, _) = deckRepository.ensureDefaults()
            templateRepository.ensureDefaultTemplates()
            val decks = deckRepository.allDecks().filter { !it.archived }
            val excerpts = figureExcerptRepository.all()
            val allTags = tagRepository.all().map { it.name }

            val existingNote = noteId?.takeIf { it.isNotBlank() }?.let { noteRepository.byId(it) }
            val resolvedExcerpt = existingNote?.imageExcerptId?.let { id ->
                excerpts.firstOrNull { it.id.value == id } ?: figureExcerptRepository.get(FigureExcerptId(id))
            } ?: excerptId?.takeIf { it.isNotBlank() }?.let { id ->
                excerpts.firstOrNull { it.id.value == id } ?: figureExcerptRepository.get(FigureExcerptId(id))
            } ?: excerpts.firstOrNull()

            val existingCards = existingNote?.let { cardRepository.forNote(it.id) }.orEmpty()
            val hideAll = existingCards.none { it.cardType == CardType.IMAGE_OCCLUSION_ONE }
            val deckId = existingCards.firstOrNull()?.deckId ?: defaultDeck.id
            val file = resolvedExcerpt?.let { figureExcerptRepository.resolveImageFile(it) }

            _state.update {
                it.copy(
                    loading = false,
                    existingNoteId = existingNote?.id,
                    availableExcerpts = excerpts,
                    selectedExcerpt = resolvedExcerpt,
                    imageFile = file,
                    title = existingNote?.promptFront?.takeIf { t -> t.isNotBlank() }
                        ?: existingNote?.surfaceForm
                        ?: resolvedExcerpt?.caption.orEmpty(),
                    extraNotes = existingNote?.answerBack.orEmpty(),
                    decks = decks,
                    selectedDeckId = deckId,
                    availableTags = allTags,
                    tagsText = existingNote?.tags?.joinToString(", ").orEmpty(),
                    hideAllMode = hideAll,
                    masks = existingNote?.occlusionMasks.orEmpty(),
                    selectedMaskId = existingNote?.occlusionMasks?.firstOrNull()?.id,
                )
            }
        }
    }

    fun selectExcerpt(excerpt: FigureExcerpt) {
        val file = figureExcerptRepository.resolveImageFile(excerpt)
        _state.update {
            it.copy(
                selectedExcerpt = excerpt,
                imageFile = file,
                title = it.title.ifBlank { excerpt.caption },
            )
        }
    }

    fun importGalleryBitmap(bitmap: Bitmap, label: String = "Diagram") {
        viewModelScope.launch {
            val pngBytes = withContext(Dispatchers.Default) {
                val scaled = scaleDownIfNeeded(bitmap, maxDim = 1600)
                ByteArrayOutputStream().use { out ->
                    scaled.compress(Bitmap.CompressFormat.PNG, 100, out)
                    out.toByteArray()
                }
            }
            val saved = figureExcerptRepository.saveExcerpt(
                documentId = null,
                documentTitleSnapshot = label,
                pageIndex = 0,
                cropRect = null,
                pngBytes = pngBytes,
                caption = label,
                ocrText = null,
                createdAt = clock.nowMillis(),
            )
            when (saved) {
                is AppResult.Ok -> {
                    val updatedList = figureExcerptRepository.all()
                    val file = figureExcerptRepository.resolveImageFile(saved.value)
                    _state.update {
                        it.copy(
                            availableExcerpts = updatedList,
                            selectedExcerpt = saved.value,
                            imageFile = file,
                            title = it.title.ifBlank { saved.value.caption },
                        )
                    }
                }
                is AppResult.Err -> {
                    val strings = preferencesSource.currentStrings()
                    _state.update { it.copy(message = saved.error.displayMessage(strings)) }
                }
            }
        }
    }

    fun updateTitle(value: String) = _state.update { it.copy(title = value) }
    fun updateExtraNotes(value: String) = _state.update { it.copy(extraNotes = value) }
    fun selectDeck(deckId: String) = _state.update { it.copy(selectedDeckId = deckId) }
    fun updateTags(value: String) = _state.update { it.copy(tagsText = value) }
    fun setHideAllMode(hideAll: Boolean) = _state.update { it.copy(hideAllMode = hideAll) }

    fun addMask(x: Float, y: Float, width: Float, height: Float) {
        val clampedX = x.coerceIn(0f, 0.97f)
        val clampedY = y.coerceIn(0f, 0.97f)
        val clampedW = width.coerceIn(0.025f, 1f - clampedX)
        val clampedH = height.coerceIn(0.025f, 1f - clampedY)
        val nextNum = _state.value.masks.size + 1
        val mask = OcclusionRect(
            id = "mask-${UUID.randomUUID()}",
            x = clampedX,
            y = clampedY,
            width = clampedW,
            height = clampedH,
            label = "Region $nextNum",
            groupId = null,
        )
        _state.update {
            it.copy(
                masks = it.masks + mask,
                selectedMaskId = mask.id,
            )
        }
    }

    fun selectMask(maskId: String?) = _state.update { it.copy(selectedMaskId = maskId) }

    fun updateSelectedMaskLabel(label: String) {
        val targetId = _state.value.selectedMaskId ?: return
        _state.update { s ->
            s.copy(masks = s.masks.map { if (it.id == targetId) it.copy(label = label) else it })
        }
    }

    fun setSelectedMaskGroup(groupId: String?) {
        val targetId = _state.value.selectedMaskId ?: return
        _state.update { s ->
            s.copy(masks = s.masks.map { if (it.id == targetId) it.copy(groupId = groupId) else it })
        }
    }

    fun deleteSelectedMask() {
        val targetId = _state.value.selectedMaskId ?: return
        _state.update { s ->
            val remaining = s.masks.filterNot { it.id == targetId }
            s.copy(masks = remaining, selectedMaskId = remaining.lastOrNull()?.id)
        }
    }

    fun toggleTagChip(tagName: String) {
        val current = splitTags(_state.value.tagsText).toMutableList()
        val existingIdx = current.indexOfFirst { it.equals(tagName, ignoreCase = true) }
        if (existingIdx >= 0) current.removeAt(existingIdx) else current.add(tagName)
        _state.update { it.copy(tagsText = current.joinToString(", ")) }
    }

    fun save() {
        val s = _state.value
        val excerpt = s.selectedExcerpt ?: return
        if (s.masks.isEmpty() || s.saving) return

        viewModelScope.launch {
            _state.update { it.copy(saving = true, message = null) }
            val strings = preferencesSource.currentStrings()
            val now = clock.nowMillis()
            val (defaultDeck, defaultPreset) = deckRepository.ensureDefaults()
            val targetDeck = deckRepository.deckById(s.selectedDeckId) ?: defaultDeck
            val activeTemplates = templateRepository.ensureDefaultTemplates()

            val cleanTitle = s.title.trim().ifBlank { excerpt.caption.ifBlank { "Image Occlusion" } }
            val labelsSummary = s.masks.mapNotNull { it.label.trim().takeIf { l -> l.isNotEmpty() } }
                .distinct()
                .joinToString(" · ")
                .ifBlank { cleanTitle }
            val tags = splitTags(s.tagsText)

            val existing = s.existingNoteId?.let { noteRepository.byId(it) }
            val noteId = existing?.id ?: "note-occ-${UUID.randomUUID()}"
            val note = LearningNote(
                id = noteId,
                sourceVocabularyCaptureId = existing?.sourceVocabularyCaptureId,
                lemma = cleanTitle,
                normalizedLemma = cleanTitle.lowercase(Locale.ROOT),
                surfaceForm = cleanTitle,
                sourceLanguage = existing?.sourceLanguage ?: "en",
                targetLanguage = existing?.targetLanguage ?: "en",
                contextualMeaning = s.extraNotes.trim().ifBlank { labelsSummary },
                sourceSentence = existing?.sourceSentence?.takeIf { it.isNotBlank() }
                    ?: excerpt.ocrText?.takeIf { it.isNotBlank() }
                    ?: excerpt.caption,
                documentId = excerpt.documentId?.value ?: existing?.documentId,
                documentTitleSnapshot = excerpt.documentTitleSnapshot.ifBlank { existing?.documentTitleSnapshot.orEmpty() }
                    .takeIf { it.isNotBlank() },
                pageIndex = excerpt.pageIndex,
                academicDomain = targetDeck.academicDomain ?: existing?.academicDomain,
                tags = tags,
                providerProvenance = existing?.providerProvenance?.ifEmpty { listOf(LexicalProvenance.UserAuthored(now)) }
                    ?: listOf(LexicalProvenance.UserAuthored(now)),
                extractionMethod = NoteExtractionSource.MANUAL,
                createdAt = existing?.createdAt ?: now,
                updatedAt = now,
                noteKind = LearningNoteKind.IMAGE_OCCLUSION,
                promptFront = cleanTitle,
                answerBack = s.extraNotes.trim().takeIf { it.isNotEmpty() },
                imageExcerptId = excerpt.id.value,
                occlusionMasks = s.masks,
                sourceAnnotationId = existing?.sourceAnnotationId,
            )

            val upsertResult = noteRepository.upsert(note)
            if (upsertResult is AppResult.Err) {
                _state.update { it.copy(saving = false, message = upsertResult.error.displayMessage(strings)) }
                return@launch
            }

            val cardType = if (s.hideAllMode) CardType.IMAGE_OCCLUSION_ALL else CardType.IMAGE_OCCLUSION_ONE
            val presetId = targetDeck.schedulerPresetId.ifBlank { defaultPreset.id }
            val existingCards = cardRepository.forNote(noteId)
            val existingByGroup = existingCards.associateBy { it.frontConfig.occlusionMaskGroupId }
            val desiredGroupKeys = s.masks.map { it.effectiveGroupKey }.distinct()

            var totalActiveCards = 0
            if (existingCards.isEmpty()) {
                val report = cardGenerator.generateCards(
                    note = note,
                    deckId = targetDeck.id,
                    enabledTemplates = activeTemplates,
                    requestedTypes = setOf(cardType),
                    existingCardTypes = emptySet(),
                    nowMillis = now,
                )
                for (card in report.cards) {
                    cardRepository.createCardWithInitialState(card, presetId)
                    totalActiveCards++
                }
            } else {
                // Preserve FSRS review history for existing group cards; create new cards for new groups; suspend removed groups.
                for (groupKey in desiredGroupKeys) {
                    val labels = s.masks.filter { it.effectiveGroupKey == groupKey }
                        .mapNotNull { it.label.trim().takeIf { l -> l.isNotEmpty() } }
                        .distinct()
                    val existingCard = existingByGroup[groupKey]
                    if (existingCard != null) {
                        cardRepository.updateCard(
                            existingCard.copy(
                                cardType = cardType,
                                templateId = BuiltInCardTemplates.templateIdFor(cardType),
                                deckId = targetDeck.id,
                                frontConfig = existingCard.frontConfig.copy(
                                    occlusionMaskGroupId = groupKey,
                                    acceptedAnswers = labels,
                                ),
                                active = true,
                                updatedAt = now,
                            ),
                        )
                    } else {
                        val newCard = StudyCard(
                            id = UUID.randomUUID().toString(),
                            learningNoteId = noteId,
                            cardType = cardType,
                            templateId = BuiltInCardTemplates.templateIdFor(cardType),
                            deckId = targetDeck.id,
                            siblingGroupId = noteId,
                            frontConfig = CardFrontConfig(
                                occlusionMaskGroupId = groupKey,
                                acceptedAnswers = labels,
                            ),
                            createdAt = now,
                            updatedAt = now,
                        )
                        cardRepository.createCardWithInitialState(newCard, presetId)
                    }
                    totalActiveCards++
                }
                for (card in existingCards) {
                    val key = card.frontConfig.occlusionMaskGroupId
                    if (key != null && key !in desiredGroupKeys) {
                        cardRepository.setSuspended(card.id, true)
                    }
                }
            }

            _state.update {
                it.copy(
                    saving = false,
                    existingNoteId = noteId,
                    savedCardCount = totalActiveCards,
                    message = strings.learning.ecosystem.occlusionSavedToast(totalActiveCards),
                )
            }
        }
    }

    fun clearMessage() = _state.update { it.copy(message = null) }

    private fun splitTags(raw: String): List<String> =
        raw.split(",", ";", "\n").map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    private fun scaleDownIfNeeded(src: Bitmap, maxDim: Int): Bitmap {
        val maxSide = maxOf(src.width, src.height)
        if (maxSide <= maxDim) return src
        val ratio = maxDim.toFloat() / maxSide.toFloat()
        return Bitmap.createScaledBitmap(
            src,
            (src.width * ratio).toInt().coerceAtLeast(1),
            (src.height * ratio).toInt().coerceAtLeast(1),
            true,
        )
    }
}
