package com.lexpira.core.learning.bridge

import com.lexpira.core.annotation.model.RefType
import com.lexpira.core.annotation.model.RelationType
import com.lexpira.core.annotation.repository.ResearchLinkRepository
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.dictionary.domain.AcademicDomain
import com.lexpira.core.dictionary.domain.LexicalProvenance
import com.lexpira.core.learning.ai.AiCardAssistRequest
import com.lexpira.core.learning.ai.AiCardAssistTask
import com.lexpira.core.learning.ai.AiCardSuggestionPreview
import com.lexpira.core.learning.ai.AiCardSuggestionResult
import com.lexpira.core.learning.ai.AiCardSuggestionService
import com.lexpira.core.learning.ai.ProposedCardItem
import com.lexpira.core.learning.domain.CardTemplateRepository
import com.lexpira.core.learning.domain.CardType
import com.lexpira.core.learning.domain.DeckRepository
import com.lexpira.core.learning.domain.IncrementalReadingItem
import com.lexpira.core.learning.domain.IncrementalReadingRepository
import com.lexpira.core.learning.domain.LearningDeck
import com.lexpira.core.learning.domain.LearningNote
import com.lexpira.core.learning.domain.LearningNoteKind
import com.lexpira.core.learning.domain.LearningNoteRepository
import com.lexpira.core.learning.domain.NoteExtractionSource
import com.lexpira.core.learning.domain.StudyCard
import com.lexpira.core.learning.domain.StudyCardRepository
import com.lexpira.core.learning.scheduler.StudyDayClock
import com.lexpira.core.learning.templates.CardGenerationService
import com.lexpira.core.learning.templates.ClozeEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Source payload passed from Reader (highlight, margin note, comment, AI explanation, region OCR)
 * or Research Notebook into [LearningCaptureBridge] to create FSRS-6 study card(s) in one tap.
 */
data class QuickCardRequest(
    val noteKind: LearningNoteKind = LearningNoteKind.CONCEPT_QA,
    val promptFront: String,
    val answerBack: String,
    val formulaLatex: String? = null,
    val sourceSentence: String = "",
    val deckId: String? = null,
    val documentId: String? = null,
    val documentTitle: String? = null,
    val documentAnchorId: String? = null,
    val sourceAnnotationId: String? = null,
    val pageIndex: Int = 0,
    val sourceLanguage: String = "en",
    val targetLanguage: String = "en",
    val academicDomain: AcademicDomain? = null,
    val tags: List<String> = emptyList(),
    val extractionMethod: NoteExtractionSource = NoteExtractionSource.USER_SELECTION,
    val provenance: List<LexicalProvenance> = emptyList(),
)

data class QuickCardResult(
    val note: LearningNote,
    val cards: List<StudyCard>,
)

/**
 * Unified one-click bridge from Reader, Annotate, Research Notebook, and Dictionary into
 * the FSRS-6 Learning Studio (Phase 6.2).
 */
interface LearningCaptureBridge {
    fun observeDecks(): Flow<List<LearningDeck>>
    suspend fun availableDecks(): List<LearningDeck>

    suspend fun createQuickCard(request: QuickCardRequest): AppResult<QuickCardResult>

    suspend fun previewAiProposals(
        sourceText: String,
        title: String,
        sourceLanguage: String = "en",
        targetLanguage: String = "en",
    ): AiCardSuggestionPreview

    suspend fun requestAiProposals(
        preview: AiCardSuggestionPreview,
        documentId: String?,
        explicitConsent: Boolean = true,
    ): AppResult<AiCardSuggestionResult>

    suspend fun createCardsFromAiProposals(
        proposals: List<ProposedCardItem>,
        deckId: String?,
        documentId: String?,
        documentTitle: String?,
        pageIndex: Int,
        sourceAnnotationId: String?,
        sourceLanguage: String,
        targetLanguage: String,
        provenance: LexicalProvenance.AiGenerated,
    ): AppResult<Int>

    suspend fun addToIncrementalReading(
        documentId: String?,
        documentTitle: String,
        annotationId: String?,
        pageIndex: Int,
        excerptText: String,
        priority: Int = 60,
    ): AppResult<IncrementalReadingItem>
}

@Singleton
class DefaultLearningCaptureBridge @Inject constructor(
    private val noteRepository: LearningNoteRepository,
    private val cardRepository: StudyCardRepository,
    private val deckRepository: DeckRepository,
    private val templateRepository: CardTemplateRepository,
    private val cardGenerator: CardGenerationService,
    private val aiSuggestionService: AiCardSuggestionService,
    private val researchLinkRepository: ResearchLinkRepository,
    private val incrementalReadingRepository: IncrementalReadingRepository,
    private val clock: StudyDayClock,
) : LearningCaptureBridge {

    override fun observeDecks(): Flow<List<LearningDeck>> = deckRepository.observeDecks()

    override suspend fun availableDecks(): List<LearningDeck> {
        deckRepository.ensureDefaults()
        return deckRepository.allDecks().filter { !it.archived }
    }

    override suspend fun createQuickCard(request: QuickCardRequest): AppResult<QuickCardResult> = try {
        val (defaultDeck, defaultPreset) = deckRepository.ensureDefaults()
        val targetDeck = request.deckId?.let { deckRepository.deckById(it) } ?: defaultDeck
        val activeTemplates = templateRepository.ensureDefaultTemplates()
        val now = clock.nowMillis()

        val cleanFront = request.promptFront.trim()
        val cleanBack = request.answerBack.trim()
        val cleanLatex = request.formulaLatex?.trim()?.takeIf { it.isNotEmpty() }

        require(cleanFront.isNotEmpty()) { "Card prompt cannot be empty." }
        if (request.noteKind == LearningNoteKind.PASSAGE_CLOZE) {
            require(ClozeEngine.distinctMultiClozeIndices(cleanFront).isNotEmpty()) {
                "Cloze passage must include at least one {{c1::...}} deletion."
            }
        } else if (request.noteKind == LearningNoteKind.FORMULA) {
            require(!cleanLatex.isNullOrBlank()) { "Formula LaTeX cannot be empty." }
        } else {
            require(cleanBack.isNotEmpty()) { "Card answer cannot be empty." }
        }

        val surface = when (request.noteKind) {
            LearningNoteKind.PASSAGE_CLOZE -> ClozeEngine.stripMultiClozeMarkup(cleanFront).take(120)
            else -> cleanFront.take(120)
        }
        val effectiveMeaning = when (request.noteKind) {
            LearningNoteKind.PASSAGE_CLOZE -> cleanBack.ifBlank {
                ClozeEngine.parseMultiCloze(cleanFront).joinToString(" · ") { it.answer }
            }
            LearningNoteKind.FORMULA -> cleanBack.ifBlank { cleanLatex.orEmpty() }
            else -> cleanBack
        }
        val effectiveSentence = when (request.noteKind) {
            LearningNoteKind.PASSAGE_CLOZE -> cleanFront
            else -> request.sourceSentence.trim().ifBlank { cleanFront }
        }

        val note = LearningNote(
            id = "note-bridge-${UUID.randomUUID()}",
            lemma = surface.take(100),
            normalizedLemma = surface.take(100).lowercase(Locale.ROOT),
            surfaceForm = surface,
            sourceLanguage = request.sourceLanguage.ifBlank { "en" },
            targetLanguage = request.targetLanguage.ifBlank { "en" },
            contextualMeaning = effectiveMeaning,
            sourceSentence = effectiveSentence,
            documentId = request.documentId,
            documentTitleSnapshot = request.documentTitle?.takeIf { it.isNotBlank() },
            documentAnchorId = request.documentAnchorId,
            pageIndex = request.pageIndex.coerceAtLeast(0),
            academicDomain = request.academicDomain ?: targetDeck.academicDomain,
            tags = request.tags,
            providerProvenance = request.provenance.ifEmpty { listOf(LexicalProvenance.UserAuthored(now)) },
            extractionMethod = request.extractionMethod,
            createdAt = now,
            updatedAt = now,
            noteKind = request.noteKind,
            promptFront = cleanFront,
            answerBack = cleanBack.takeIf { it.isNotEmpty() },
            formulaLatex = cleanLatex,
            sourceAnnotationId = request.sourceAnnotationId,
        )

        val savedNote = when (val res = noteRepository.upsert(note)) {
            is AppResult.Ok -> res.value
            is AppResult.Err -> return res
        }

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

        if (request.sourceAnnotationId != null) {
            researchLinkRepository.link(
                fromType = RefType.LEARNING_NOTE,
                fromId = savedNote.id,
                relation = RelationType.DERIVED_FROM,
                toType = RefType.ANNOTATION,
                toId = request.sourceAnnotationId,
                createdAt = now,
            )
        }

        AppResult.ok(QuickCardResult(savedNote, report.cards))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppResult.err(AppError.Storage(e.message ?: "Could not create FSRS study card", e))
    }

    override suspend fun previewAiProposals(
        sourceText: String,
        title: String,
        sourceLanguage: String,
        targetLanguage: String,
    ): AiCardSuggestionPreview {
        val cleanTitle = title.trim().ifBlank { sourceText.trim().take(60) }
        val req = AiCardAssistRequest(
            task = AiCardAssistTask.PROPOSE_CARDS_FROM_NOTE,
            noteId = "bridge-preview",
            targetWord = cleanTitle,
            lemma = cleanTitle,
            sourceLanguage = sourceLanguage,
            targetLanguage = targetLanguage,
            currentMeaning = sourceText.trim().take(300),
            sourceSentence = sourceText.trim().take(500),
            researchNoteExcerpt = sourceText.trim().take(800),
        )
        return aiSuggestionService.preview(req)
    }

    override suspend fun requestAiProposals(
        preview: AiCardSuggestionPreview,
        documentId: String?,
        explicitConsent: Boolean,
    ): AppResult<AiCardSuggestionResult> =
        aiSuggestionService.requestSuggestion(
            request = preview.boundedRequest,
            documentId = documentId,
            explicitConsent = explicitConsent,
        )

    override suspend fun createCardsFromAiProposals(
        proposals: List<ProposedCardItem>,
        deckId: String?,
        documentId: String?,
        documentTitle: String?,
        pageIndex: Int,
        sourceAnnotationId: String?,
        sourceLanguage: String,
        targetLanguage: String,
        provenance: LexicalProvenance.AiGenerated,
    ): AppResult<Int> = try {
        val (defaultDeck, defaultPreset) = deckRepository.ensureDefaults()
        val targetDeck = deckId?.let { deckRepository.deckById(it) } ?: defaultDeck
        val activeTemplates = templateRepository.ensureDefaultTemplates()
        val presetId = targetDeck.schedulerPresetId.ifBlank { defaultPreset.id }
        val now = clock.nowMillis()
        var createdCards = 0

        for (proposal in proposals) {
            val front = proposal.word.trim()
            val back = proposal.meaning.trim()
            if (front.isEmpty() || back.isEmpty()) continue
            val isConcept = front.contains('?') || front.split(Regex("\\s+")).size > 4
            val noteKind = if (isConcept) LearningNoteKind.CONCEPT_QA else LearningNoteKind.VOCABULARY
            val note = LearningNote(
                id = "note-ai-bridge-${UUID.randomUUID()}",
                lemma = front.take(100),
                normalizedLemma = front.take(100).lowercase(Locale.ROOT),
                surfaceForm = front.take(120),
                sourceLanguage = sourceLanguage.ifBlank { "en" },
                targetLanguage = targetLanguage.ifBlank { "en" },
                contextualMeaning = back,
                sourceSentence = proposal.exampleSentence?.trim().orEmpty().ifBlank { front },
                documentId = documentId,
                documentTitleSnapshot = documentTitle?.takeIf { it.isNotBlank() },
                pageIndex = pageIndex.coerceAtLeast(0),
                academicDomain = targetDeck.academicDomain,
                providerProvenance = listOf(provenance),
                extractionMethod = NoteExtractionSource.MANUAL,
                createdAt = now,
                updatedAt = now,
                noteKind = noteKind,
                promptFront = if (isConcept) front else null,
                answerBack = if (isConcept) back else null,
                sourceAnnotationId = sourceAnnotationId,
            )
            if (noteRepository.upsert(note) is AppResult.Ok) {
                val requested = if (isConcept) setOf(CardType.CONCEPT_QA) else setOf(CardType.WORD_RECOGNITION)
                val gen = cardGenerator.generateCards(
                    note = note,
                    deckId = targetDeck.id,
                    enabledTemplates = activeTemplates,
                    requestedTypes = requested,
                    existingCardTypes = emptySet(),
                    nowMillis = now,
                )
                for (card in gen.cards) {
                    cardRepository.createCardWithInitialState(card, presetId)
                    createdCards++
                }
                if (sourceAnnotationId != null) {
                    researchLinkRepository.link(
                        fromType = RefType.LEARNING_NOTE,
                        fromId = note.id,
                        relation = RelationType.DERIVED_FROM,
                        toType = RefType.ANNOTATION,
                        toId = sourceAnnotationId,
                        createdAt = now,
                    )
                }
            }
        }
        AppResult.ok(createdCards)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppResult.err(AppError.Storage("Could not create AI proposed cards", e))
    }

    override suspend fun addToIncrementalReading(
        documentId: String?,
        documentTitle: String,
        annotationId: String?,
        pageIndex: Int,
        excerptText: String,
        priority: Int,
    ): AppResult<IncrementalReadingItem> = incrementalReadingRepository.addPassage(
        documentId = documentId,
        documentTitle = documentTitle,
        annotationId = annotationId,
        pageIndex = pageIndex,
        excerptText = excerptText,
        priority = priority,
    )
}
