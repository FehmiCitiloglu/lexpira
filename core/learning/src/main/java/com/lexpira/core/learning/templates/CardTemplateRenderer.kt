package com.lexpira.core.learning.templates

import com.lexpira.core.learning.domain.CardBackConfig
import com.lexpira.core.learning.domain.CardFrontConfig
import com.lexpira.core.learning.domain.CardTemplate
import com.lexpira.core.learning.domain.CardType
import com.lexpira.core.learning.domain.LearningNote
import com.lexpira.core.learning.domain.LearningNoteKind
import com.lexpira.core.learning.domain.NoteExtractionSource
import com.lexpira.core.learning.domain.OcclusionRect
import com.lexpira.core.learning.domain.StudyCard
import java.util.UUID

/**
 * Rendered front/back payload for a [StudyCard], strictly decoupled from Compose UI
 * and from FSRS scheduler state (Section 15).
 */
data class RenderedCardFace(
    val title: String,
    val promptLabel: String,
    val primaryText: String,
    val secondaryText: String? = null,
    val contextSentence: String? = null,
    val translatedSentence: String? = null,
    val ipa: String? = null,
    val partOfSpeech: String? = null,
    val alternativeMeanings: List<String> = emptyList(),
    val synonyms: List<String> = emptyList(),
    val grammarNote: String? = null,
    val requiresAudioFront: Boolean = false,
    val ocrUncertaintyWarning: Boolean = false,
    /** Non-null on [CardType.FORMULA_RECALL] faces displaying a LaTeX formula. */
    val formulaLatex: String? = null,
    /** Non-null on [CardType.IMAGE_OCCLUSION_ONE] / [CardType.IMAGE_OCCLUSION_ALL] faces. */
    val imageExcerptId: String? = null,
    val occlusionMasks: List<OcclusionRect> = emptyList(),
    /** Effective mask id or groupId tested on this card. */
    val activeOcclusionTargetId: String? = null,
    /** True for IMAGE_OCCLUSION_ALL (all masks hidden), false for IMAGE_OCCLUSION_ONE. */
    val hideOtherOcclusionMasks: Boolean = false,
    /** False on front face (masked), true on back face (revealed). */
    val revealActiveOcclusionMask: Boolean = false,
    /** Active cloze index for [CardType.MULTI_CLOZE_PASSAGE]. */
    val activeClozeIndex: Int? = null,
)

data class RenderedStudyCard(
    val cardId: String,
    val cardType: CardType,
    val front: RenderedCardFace,
    val back: RenderedCardFace,
)

interface CardTemplateRenderer {
    fun render(card: StudyCard, note: LearningNote, template: CardTemplate? = null): RenderedStudyCard
}

object BuiltInCardTemplates {
    const val ID_WORD_RECOGNITION = "tpl-word-recognition"
    const val ID_REVERSE_TRANSLATION = "tpl-reverse-translation"
    const val ID_CONTEXTUAL_CLOZE = "tpl-contextual-cloze"
    const val ID_LISTENING_RECOGNITION = "tpl-listening-recognition"
    const val ID_MEANING_DISAMBIGUATION = "tpl-meaning-disambiguation"
    const val ID_SYNONYM_RECOGNITION = "tpl-synonym-recognition"
    const val ID_CONCEPT_QA = "tpl-concept-qa"
    const val ID_MULTI_CLOZE_PASSAGE = "tpl-multi-cloze-passage"
    const val ID_FORMULA_RECALL = "tpl-formula-recall"
    const val ID_IMAGE_OCCLUSION_ONE = "tpl-image-occlusion-one"
    const val ID_IMAGE_OCCLUSION_ALL = "tpl-image-occlusion-all"

    fun defaults(nowMillis: Long = 0L): List<CardTemplate> = listOf(
        CardTemplate(
            id = ID_WORD_RECOGNITION,
            cardType = CardType.WORD_RECOGNITION,
            name = "Word Recognition",
            frontTemplate = "{{surfaceForm}}",
            backTemplate = "{{contextualMeaning}}\n{{sourceSentence}}",
            enabled = true,
            isBuiltIn = true,
            sortOrder = 0,
            updatedAt = nowMillis,
        ),
        CardTemplate(
            id = ID_REVERSE_TRANSLATION,
            cardType = CardType.REVERSE_TRANSLATION,
            name = "Reverse Translation",
            frontTemplate = "{{contextualMeaning}}",
            backTemplate = "{{surfaceForm}} ({{lemma}})\n{{sourceSentence}}",
            enabled = true,
            isBuiltIn = true,
            sortOrder = 1,
            updatedAt = nowMillis,
        ),
        CardTemplate(
            id = ID_CONTEXTUAL_CLOZE,
            cardType = CardType.CONTEXTUAL_CLOZE,
            name = "Contextual Cloze",
            frontTemplate = "{{clozeSentence}}",
            backTemplate = "{{clozeAnswer}} — {{contextualMeaning}}",
            enabled = true,
            isBuiltIn = true,
            sortOrder = 2,
            updatedAt = nowMillis,
        ),
        CardTemplate(
            id = ID_LISTENING_RECOGNITION,
            cardType = CardType.LISTENING_RECOGNITION,
            name = "Listening Recognition",
            frontTemplate = "[Audio: {{surfaceForm}}]",
            backTemplate = "{{surfaceForm}} · {{contextualMeaning}}\n{{sourceSentence}}",
            enabled = true,
            isBuiltIn = true,
            sortOrder = 3,
            updatedAt = nowMillis,
        ),
        CardTemplate(
            id = ID_MEANING_DISAMBIGUATION,
            cardType = CardType.MEANING_DISAMBIGUATION,
            name = "Meaning Disambiguation",
            frontTemplate = "{{surfaceForm}}\n{{sourceSentence}}",
            backTemplate = "{{contextualMeaning}}",
            enabled = true,
            isBuiltIn = true,
            sortOrder = 4,
            updatedAt = nowMillis,
        ),
        CardTemplate(
            id = ID_SYNONYM_RECOGNITION,
            cardType = CardType.SYNONYM_RECOGNITION,
            name = "Synonym Recognition",
            frontTemplate = "{{surfaceForm}} ({{contextualMeaning}})",
            backTemplate = "{{synonyms}}",
            enabled = true,
            isBuiltIn = true,
            sortOrder = 5,
            updatedAt = nowMillis,
        ),
        CardTemplate(
            id = ID_CONCEPT_QA,
            cardType = CardType.CONCEPT_QA,
            name = "Concept Q&A",
            frontTemplate = "{{promptFront}}",
            backTemplate = "{{answerBack}}",
            enabled = true,
            isBuiltIn = true,
            sortOrder = 6,
            updatedAt = nowMillis,
        ),
        CardTemplate(
            id = ID_MULTI_CLOZE_PASSAGE,
            cardType = CardType.MULTI_CLOZE_PASSAGE,
            name = "Multi-Cloze Passage",
            frontTemplate = "{{multiClozeFront}}",
            backTemplate = "{{multiClozeBack}}",
            enabled = true,
            isBuiltIn = true,
            sortOrder = 7,
            updatedAt = nowMillis,
        ),
        CardTemplate(
            id = ID_FORMULA_RECALL,
            cardType = CardType.FORMULA_RECALL,
            name = "Formula Recall",
            frontTemplate = "{{promptFront}}",
            backTemplate = "{{formulaLatex}}\n{{answerBack}}",
            enabled = true,
            isBuiltIn = true,
            sortOrder = 8,
            updatedAt = nowMillis,
        ),
        CardTemplate(
            id = ID_IMAGE_OCCLUSION_ONE,
            cardType = CardType.IMAGE_OCCLUSION_ONE,
            name = "Image Occlusion (Hide One)",
            frontTemplate = "{{imageOcclusionOne}}",
            backTemplate = "{{imageOcclusionReveal}}",
            enabled = true,
            isBuiltIn = true,
            sortOrder = 9,
            updatedAt = nowMillis,
        ),
        CardTemplate(
            id = ID_IMAGE_OCCLUSION_ALL,
            cardType = CardType.IMAGE_OCCLUSION_ALL,
            name = "Image Occlusion (Hide All)",
            frontTemplate = "{{imageOcclusionAll}}",
            backTemplate = "{{imageOcclusionReveal}}",
            enabled = true,
            isBuiltIn = true,
            sortOrder = 10,
            updatedAt = nowMillis,
        ),
    )

    fun templateIdFor(type: CardType): String = when (type) {
        CardType.WORD_RECOGNITION -> ID_WORD_RECOGNITION
        CardType.REVERSE_TRANSLATION -> ID_REVERSE_TRANSLATION
        CardType.CONTEXTUAL_CLOZE -> ID_CONTEXTUAL_CLOZE
        CardType.LISTENING_RECOGNITION -> ID_LISTENING_RECOGNITION
        CardType.MEANING_DISAMBIGUATION -> ID_MEANING_DISAMBIGUATION
        CardType.SYNONYM_RECOGNITION -> ID_SYNONYM_RECOGNITION
        CardType.CONCEPT_QA -> ID_CONCEPT_QA
        CardType.MULTI_CLOZE_PASSAGE -> ID_MULTI_CLOZE_PASSAGE
        CardType.FORMULA_RECALL -> ID_FORMULA_RECALL
        CardType.IMAGE_OCCLUSION_ONE -> ID_IMAGE_OCCLUSION_ONE
        CardType.IMAGE_OCCLUSION_ALL -> ID_IMAGE_OCCLUSION_ALL
    }
}

class DefaultCardTemplateRenderer : CardTemplateRenderer {

    override fun render(card: StudyCard, note: LearningNote, template: CardTemplate?): RenderedStudyCard {
        val posLabel = note.partOfSpeech?.name?.lowercase()?.replace('_', ' ')
        val ipa = if (card.frontConfig.showIpa) note.pronunciationMetadata.ipa else null
        val ocrWarn = card.frontConfig.ocrUncertain || note.extractionMethod == NoteExtractionSource.OCR_TEXT
        val alternatives = if (card.backConfig.showAlternativeMeanings) note.alternativeMeanings else emptyList()
        val synonyms = if (card.backConfig.showSynonyms) note.synonyms else emptyList()
        val sourceSentence = if (card.backConfig.showSourceSentence) note.sourceSentence else null
        val translatedSentence = if (card.backConfig.showTranslatedSentence) note.translatedSentence else null
        val grammarNote = if (card.backConfig.showGrammarNote) note.grammarNote else null

        val front: RenderedCardFace
        val back: RenderedCardFace

        when (card.cardType) {
            CardType.WORD_RECOGNITION -> {
                front = RenderedCardFace(
                    title = template?.name ?: "Word Recognition",
                    promptLabel = "Recall the contextual meaning",
                    primaryText = note.surfaceForm,
                    secondaryText = note.lemma.takeUnless { it.equals(note.surfaceForm, ignoreCase = true) }?.let { "Lemma: $it" },
                    contextSentence = if (card.frontConfig.showContextHint) note.sourceSentence.takeIf { it.isNotBlank() && it != note.surfaceForm } else null,
                    ipa = ipa,
                    partOfSpeech = posLabel,
                    ocrUncertaintyWarning = ocrWarn,
                )
                back = RenderedCardFace(
                    title = "Answer",
                    promptLabel = "Contextual Meaning (${note.targetLanguage.uppercase()})",
                    primaryText = note.contextualMeaning,
                    secondaryText = note.surfaceForm,
                    contextSentence = sourceSentence,
                    translatedSentence = translatedSentence,
                    ipa = note.pronunciationMetadata.ipa,
                    partOfSpeech = posLabel,
                    alternativeMeanings = alternatives,
                    synonyms = synonyms,
                    grammarNote = grammarNote,
                    ocrUncertaintyWarning = ocrWarn,
                )
            }

            CardType.REVERSE_TRANSLATION -> {
                front = RenderedCardFace(
                    title = template?.name ?: "Reverse Translation",
                    promptLabel = "Recall the ${note.sourceLanguage.uppercase()} expression",
                    primaryText = note.contextualMeaning,
                    secondaryText = posLabel?.let { "Part of speech: $it" },
                    contextSentence = if (card.frontConfig.showContextHint) note.translatedSentence else null,
                    partOfSpeech = posLabel,
                )
                back = RenderedCardFace(
                    title = "Answer",
                    promptLabel = "${note.sourceLanguage.uppercase()} Expression",
                    primaryText = note.surfaceForm,
                    secondaryText = note.lemma.takeUnless { it.equals(note.surfaceForm, ignoreCase = true) }?.let { "Lemma: $it" },
                    contextSentence = sourceSentence,
                    translatedSentence = translatedSentence,
                    ipa = note.pronunciationMetadata.ipa,
                    partOfSpeech = posLabel,
                    alternativeMeanings = alternatives,
                    synonyms = synonyms,
                    grammarNote = grammarNote,
                )
            }

            CardType.CONTEXTUAL_CLOZE -> {
                val start = card.frontConfig.clozeStartOffset
                val end = card.frontConfig.clozeEndOffset
                val promptSentence = if (start != null && end != null && start in 0 until end && end <= note.sourceSentence.length) {
                    ClozeEngine.renderPrompt(note.sourceSentence, start, end)
                } else {
                    when (val res = ClozeEngine.generate(note.sourceSentence, note.surfaceForm, note.lemma, note.sourceLanguage, note.extractionMethod)) {
                        is ClozeResolution.Resolved -> res.promptSentence
                        else -> note.sourceSentence
                    }
                }
                val answerExpr = card.frontConfig.clozeTargetText?.takeIf { it.isNotBlank() } ?: note.surfaceForm
                front = RenderedCardFace(
                    title = template?.name ?: "Contextual Cloze",
                    promptLabel = "Complete the missing expression",
                    primaryText = promptSentence,
                    secondaryText = if (card.frontConfig.showContextHint) "Meaning hint: ${note.contextualMeaning}" else null,
                    partOfSpeech = posLabel,
                    ocrUncertaintyWarning = ocrWarn,
                )
                back = RenderedCardFace(
                    title = "Answer",
                    promptLabel = "Missing Expression & Meaning",
                    primaryText = answerExpr,
                    secondaryText = note.contextualMeaning,
                    contextSentence = sourceSentence,
                    translatedSentence = translatedSentence,
                    ipa = note.pronunciationMetadata.ipa,
                    partOfSpeech = posLabel,
                    synonyms = synonyms,
                    grammarNote = grammarNote,
                    ocrUncertaintyWarning = ocrWarn,
                )
            }

            CardType.LISTENING_RECOGNITION -> {
                front = RenderedCardFace(
                    title = template?.name ?: "Listening Recognition",
                    promptLabel = "Listen and identify the word and meaning",
                    primaryText = "Play audio prompt (${note.sourceLanguage.uppercase()})",
                    secondaryText = if (card.frontConfig.showContextHint && note.translatedSentence != null) {
                        "Context hint available after reveal"
                    } else {
                        null
                    },
                    partOfSpeech = posLabel,
                    requiresAudioFront = true,
                )
                back = RenderedCardFace(
                    title = "Answer",
                    promptLabel = "Word & Contextual Meaning",
                    primaryText = note.surfaceForm,
                    secondaryText = note.contextualMeaning,
                    contextSentence = sourceSentence,
                    translatedSentence = translatedSentence,
                    ipa = note.pronunciationMetadata.ipa,
                    partOfSpeech = posLabel,
                    alternativeMeanings = alternatives,
                    synonyms = synonyms,
                    grammarNote = grammarNote,
                )
            }

            CardType.MEANING_DISAMBIGUATION -> {
                front = RenderedCardFace(
                    title = template?.name ?: "Meaning Disambiguation",
                    promptLabel = "What does '${note.surfaceForm}' mean in this exact passage?",
                    primaryText = note.surfaceForm,
                    contextSentence = note.sourceSentence,
                    ipa = ipa,
                    partOfSpeech = posLabel,
                    ocrUncertaintyWarning = ocrWarn,
                )
                back = RenderedCardFace(
                    title = "Answer",
                    promptLabel = "Sense in Context",
                    primaryText = note.contextualMeaning,
                    secondaryText = if (alternatives.isNotEmpty()) {
                        "Other senses (not active here): ${alternatives.joinToString(" · ")}"
                    } else {
                        null
                    },
                    contextSentence = sourceSentence,
                    translatedSentence = translatedSentence,
                    synonyms = synonyms,
                    grammarNote = grammarNote,
                )
            }

            CardType.SYNONYM_RECOGNITION -> {
                front = RenderedCardFace(
                    title = template?.name ?: "Synonym Recognition",
                    promptLabel = "Recall a sense-specific synonym for this meaning",
                    primaryText = note.surfaceForm,
                    secondaryText = "Sense: ${note.contextualMeaning}",
                    contextSentence = if (card.frontConfig.showContextHint) note.sourceSentence.takeIf { it != note.surfaceForm } else null,
                    partOfSpeech = posLabel,
                )
                back = RenderedCardFace(
                    title = "Answer",
                    promptLabel = "Sense-Specific Synonyms",
                    primaryText = note.synonyms.joinToString(", ").ifBlank { note.contextualMeaning },
                    secondaryText = "${note.surfaceForm} — ${note.contextualMeaning}",
                    contextSentence = sourceSentence,
                    translatedSentence = translatedSentence,
                    grammarNote = grammarNote,
                )
            }

            CardType.CONCEPT_QA -> {
                val question = note.promptFront?.takeIf { it.isNotBlank() } ?: note.surfaceForm
                val answer = note.answerBack?.takeIf { it.isNotBlank() } ?: note.contextualMeaning
                front = RenderedCardFace(
                    title = template?.name ?: "Concept Q&A",
                    promptLabel = "Answer the conceptual question",
                    primaryText = question,
                    contextSentence = if (card.frontConfig.showContextHint && note.sourceSentence.isNotBlank() && note.sourceSentence != question) {
                        note.sourceSentence
                    } else {
                        null
                    },
                    ocrUncertaintyWarning = ocrWarn,
                )
                back = RenderedCardFace(
                    title = "Answer",
                    promptLabel = "Conceptual Answer",
                    primaryText = answer,
                    secondaryText = question.takeIf { it != answer },
                    contextSentence = sourceSentence?.takeIf { it != question && it != answer },
                    translatedSentence = translatedSentence,
                    grammarNote = grammarNote,
                    ocrUncertaintyWarning = ocrWarn,
                )
            }

            CardType.MULTI_CLOZE_PASSAGE -> {
                val rawPassage = note.promptFront?.takeIf { it.isNotBlank() } ?: note.sourceSentence
                val activeIdx = card.frontConfig.clozeIndex
                    ?: ClozeEngine.distinctMultiClozeIndices(rawPassage).firstOrNull()
                    ?: 1
                val renderedCloze = ClozeEngine.renderMultiCloze(rawPassage, activeIdx)
                val answersSummary = renderedCloze.answers.joinToString(" · ")
                    .ifBlank { card.frontConfig.clozeTargetText ?: note.answerBack ?: note.contextualMeaning }
                front = RenderedCardFace(
                    title = template?.name ?: "Multi-Cloze Passage",
                    promptLabel = "Complete cloze deletion c$activeIdx",
                    primaryText = renderedCloze.frontPrompt,
                    secondaryText = note.lemma.takeIf { it.isNotBlank() && it != rawPassage && it != renderedCloze.frontPrompt },
                    ocrUncertaintyWarning = ocrWarn,
                    activeClozeIndex = activeIdx,
                )
                back = RenderedCardFace(
                    title = "Answer",
                    promptLabel = "Completed Passage",
                    primaryText = answersSummary,
                    secondaryText = note.answerBack?.takeIf { it.isNotBlank() && it != answersSummary }
                        ?: note.contextualMeaning.takeIf { it.isNotBlank() && it != answersSummary },
                    contextSentence = renderedCloze.backFullPassage,
                    translatedSentence = translatedSentence,
                    grammarNote = grammarNote,
                    ocrUncertaintyWarning = ocrWarn,
                    activeClozeIndex = activeIdx,
                )
            }

            CardType.FORMULA_RECALL -> {
                val prompt = note.promptFront?.takeIf { it.isNotBlank() } ?: note.surfaceForm
                val rawLatex = note.formulaLatex?.takeIf { it.isNotBlank() }
                    ?: note.answerBack?.takeIf { it.isNotBlank() }
                    ?: note.contextualMeaning
                val prettyFormula = MathFormulaFormatter.format(rawLatex).ifBlank { rawLatex }
                front = RenderedCardFace(
                    title = template?.name ?: "Formula Recall",
                    promptLabel = "Recall the mathematical formula",
                    primaryText = prompt,
                    contextSentence = if (card.frontConfig.showContextHint && note.sourceSentence.isNotBlank() && note.sourceSentence != prompt) {
                        note.sourceSentence
                    } else {
                        null
                    },
                    ocrUncertaintyWarning = ocrWarn,
                )
                back = RenderedCardFace(
                    title = "Answer",
                    promptLabel = "Formula & Explanation",
                    primaryText = prettyFormula,
                    secondaryText = note.answerBack?.takeIf { it.isNotBlank() && it != rawLatex }
                        ?: note.contextualMeaning.takeIf { it.isNotBlank() && it != rawLatex },
                    contextSentence = sourceSentence?.takeIf { it != prompt },
                    grammarNote = grammarNote,
                    formulaLatex = rawLatex,
                    ocrUncertaintyWarning = ocrWarn,
                )
            }

            CardType.IMAGE_OCCLUSION_ONE, CardType.IMAGE_OCCLUSION_ALL -> {
                val hideAll = card.cardType == CardType.IMAGE_OCCLUSION_ALL
                val targetKey = card.frontConfig.occlusionMaskGroupId
                    ?: note.occlusionMasks.firstOrNull()?.effectiveGroupKey
                val targetMasks = note.occlusionMasks.filter { it.effectiveGroupKey == targetKey }
                val answerLabels = targetMasks.mapNotNull { it.label.trim().takeIf { l -> l.isNotEmpty() } }
                    .distinct()
                    .joinToString(" · ")
                    .ifBlank { note.answerBack?.takeIf { it.isNotBlank() } ?: note.contextualMeaning }
                val titleText = note.promptFront?.takeIf { it.isNotBlank() } ?: note.surfaceForm
                front = RenderedCardFace(
                    title = template?.name ?: if (hideAll) "Image Occlusion (Hide All)" else "Image Occlusion (Hide One)",
                    promptLabel = if (hideAll) {
                        "Identify the highlighted masked region (Hide All, Guess One)"
                    } else {
                        "Identify the masked region (Hide One, Guess One)"
                    },
                    primaryText = titleText,
                    secondaryText = if (targetMasks.size > 1) "${targetMasks.size} grouped regions" else null,
                    imageExcerptId = note.imageExcerptId,
                    occlusionMasks = note.occlusionMasks,
                    activeOcclusionTargetId = targetKey,
                    hideOtherOcclusionMasks = hideAll,
                    revealActiveOcclusionMask = false,
                    ocrUncertaintyWarning = ocrWarn,
                )
                back = RenderedCardFace(
                    title = "Answer",
                    promptLabel = "Revealed Region",
                    primaryText = answerLabels,
                    secondaryText = note.answerBack?.takeIf { it.isNotBlank() && it != answerLabels },
                    contextSentence = sourceSentence?.takeIf { it.isNotBlank() && it != titleText },
                    grammarNote = grammarNote,
                    imageExcerptId = note.imageExcerptId,
                    occlusionMasks = note.occlusionMasks,
                    activeOcclusionTargetId = targetKey,
                    hideOtherOcclusionMasks = hideAll,
                    revealActiveOcclusionMask = true,
                    ocrUncertaintyWarning = ocrWarn,
                )
            }
        }

        return RenderedStudyCard(
            cardId = card.id,
            cardType = card.cardType,
            front = front,
            back = back,
        )
    }
}

/**
 * Quality-guarded card generator (Sections 15 & 16).
 *
 * Rules enforced:
 * - Always generates [CardType.WORD_RECOGNITION] when enabled.
 * - Generates [CardType.REVERSE_TRANSLATION] only when contextual meaning is concise and distinct
 *   from the source expression (avoids nonsensical reverse cards for whole-paragraph definitions).
 * - Generates [CardType.CONTEXTUAL_CLOZE] ONLY when [ClozeEngine] unambiguously resolves a span;
 *   ambiguous passages are reported in [CardGenerationReport.skippedReasons] for manual confirmation.
 * - Generates [CardType.SYNONYM_RECOGNITION] ONLY when verified sense-specific synonyms exist.
 * - Generates [CardType.MEANING_DISAMBIGUATION] when alternative senses or a multi-word source sentence exist.
 * - Supports [CardType.LISTENING_RECOGNITION] for single words / concise phrases.
 */
data class CardGenerationReport(
    val cards: List<StudyCard>,
    val skippedReasons: Map<CardType, String> = emptyMap(),
    val ambiguousCloze: ClozeResolution.Ambiguous? = null,
)

interface CardGenerationService {
    fun generateCards(
        note: LearningNote,
        deckId: String,
        enabledTemplates: List<CardTemplate>,
        requestedTypes: Set<CardType>? = null,
        existingCardTypes: Set<CardType> = emptySet(),
        nowMillis: Long,
        idFactory: () -> String = { UUID.randomUUID().toString() },
    ): CardGenerationReport
}

class DefaultCardGenerationService : CardGenerationService {

    override fun generateCards(
        note: LearningNote,
        deckId: String,
        enabledTemplates: List<CardTemplate>,
        requestedTypes: Set<CardType>?,
        existingCardTypes: Set<CardType>,
        nowMillis: Long,
        idFactory: () -> String,
    ): CardGenerationReport {
        val templateByType = enabledTemplates.filter { it.enabled }.associateBy { it.cardType }
        val targetTypes: Set<CardType> = requestedTypes ?: when (note.noteKind) {
            LearningNoteKind.CONCEPT_QA -> setOf(CardType.CONCEPT_QA)
            LearningNoteKind.PASSAGE_CLOZE -> setOf(CardType.MULTI_CLOZE_PASSAGE)
            LearningNoteKind.FORMULA -> setOf(CardType.FORMULA_RECALL)
            LearningNoteKind.IMAGE_OCCLUSION -> setOf(CardType.IMAGE_OCCLUSION_ALL)
            LearningNoteKind.VOCABULARY -> templateByType.keys
                .filter { it in LEXICAL_CARD_TYPES }
                .toSet()
                .ifEmpty { setOf(CardType.WORD_RECOGNITION, CardType.CONTEXTUAL_CLOZE) }
        }

        val generated = mutableListOf<StudyCard>()
        val skipped = mutableMapOf<CardType, String>()
        var ambiguousCloze: ClozeResolution.Ambiguous? = null

        for (type in targetTypes) {
            val isMultiSiblingType = type == CardType.MULTI_CLOZE_PASSAGE ||
                type == CardType.IMAGE_OCCLUSION_ONE ||
                type == CardType.IMAGE_OCCLUSION_ALL
            if (!isMultiSiblingType && type in existingCardTypes) continue
            val template = templateByType[type]
            if (requestedTypes == null && note.noteKind == LearningNoteKind.VOCABULARY && template == null) continue
            val templateId = template?.id ?: BuiltInCardTemplates.templateIdFor(type)

            when (type) {
                CardType.WORD_RECOGNITION -> {
                    generated += makeCard(idFactory(), note, type, templateId, deckId, nowMillis = nowMillis)
                }

                CardType.REVERSE_TRANSLATION -> {
                    val meaning = note.contextualMeaning.trim()
                    val isDifferentLangOrDistinct = !meaning.equals(note.surfaceForm.trim(), ignoreCase = true)
                    val isConcise = meaning.length in 1..160 && !meaning.contains('\n')
                    if (!isDifferentLangOrDistinct || !isConcise) {
                        skipped[type] = "Skipped reverse card: meaning is identical to source word or too long/ambiguous for clean reverse recall."
                    } else {
                        generated += makeCard(
                            id = idFactory(),
                            note = note,
                            type = type,
                            templateId = templateId,
                            deckId = deckId,
                            frontConfig = CardFrontConfig(
                                acceptedAnswers = listOf(note.surfaceForm, note.lemma).distinct(),
                            ),
                            nowMillis = nowMillis,
                        )
                    }
                }

                CardType.CONTEXTUAL_CLOZE -> {
                    when (val cloze = ClozeEngine.generate(
                        sourceSentence = note.sourceSentence,
                        surfaceForm = note.surfaceForm,
                        lemma = note.lemma,
                        language = note.sourceLanguage,
                        extractionMethod = note.extractionMethod,
                    )) {
                        is ClozeResolution.Resolved -> {
                            generated += makeCard(
                                id = idFactory(),
                                note = note,
                                type = type,
                                templateId = templateId,
                                deckId = deckId,
                                frontConfig = CardFrontConfig(
                                    clozeStartOffset = cloze.span.startIndex,
                                    clozeEndOffset = cloze.span.endIndex,
                                    clozeTargetText = cloze.answerText,
                                    acceptedAnswers = cloze.alternativeAcceptedAnswers,
                                    ocrUncertain = cloze.ocrUncertain,
                                ),
                                nowMillis = nowMillis,
                            )
                        }
                        is ClozeResolution.Ambiguous -> {
                            ambiguousCloze = cloze
                            skipped[type] = cloze.reason
                        }
                        is ClozeResolution.Unavailable -> {
                            skipped[type] = cloze.reason
                        }
                    }
                }

                CardType.LISTENING_RECOGNITION -> {
                    val wordsCount = note.surfaceForm.trim().split(Regex("\\s+")).count { it.isNotEmpty() }
                    if (wordsCount > 6) {
                        skipped[type] = "Skipped listening card: target expression is longer than 6 words."
                    } else {
                        generated += makeCard(
                            id = idFactory(),
                            note = note,
                            type = type,
                            templateId = templateId,
                            deckId = deckId,
                            frontConfig = CardFrontConfig(
                                acceptedAnswers = listOf(note.surfaceForm, note.lemma).distinct(),
                                showIpa = false,
                            ),
                            nowMillis = nowMillis,
                        )
                    }
                }

                CardType.MEANING_DISAMBIGUATION -> {
                    val hasContext = note.sourceSentence.isNotBlank() &&
                        !note.sourceSentence.equals(note.surfaceForm, ignoreCase = true)
                    if (!hasContext) {
                        skipped[type] = "Skipped disambiguation card: no distinct source sentence context."
                    } else if (note.alternativeMeanings.isEmpty() && requestedTypes == null) {
                        skipped[type] = "Skipped automatic disambiguation card: note has only one recorded sense."
                    } else {
                        generated += makeCard(idFactory(), note, type, templateId, deckId, nowMillis = nowMillis)
                    }
                }

                CardType.SYNONYM_RECOGNITION -> {
                    val validSynonyms = note.synonyms.map { it.trim() }
                        .filter { it.isNotEmpty() && !it.equals(note.surfaceForm, ignoreCase = true) }
                    if (validSynonyms.isEmpty()) {
                        skipped[type] = "Skipped synonym card: no verified sense-specific synonyms available."
                    } else {
                        generated += makeCard(
                            id = idFactory(),
                            note = note,
                            type = type,
                            templateId = templateId,
                            deckId = deckId,
                            frontConfig = CardFrontConfig(acceptedAnswers = validSynonyms),
                            nowMillis = nowMillis,
                        )
                    }
                }

                CardType.CONCEPT_QA -> {
                    val q = note.promptFront?.trim().orEmpty().ifBlank { note.surfaceForm.trim() }
                    val a = note.answerBack?.trim().orEmpty().ifBlank { note.contextualMeaning.trim() }
                    if (q.isEmpty() || a.isEmpty()) {
                        skipped[type] = "Skipped Concept Q&A card: prompt or answer is empty."
                    } else {
                        generated += makeCard(
                            id = idFactory(),
                            note = note,
                            type = type,
                            templateId = templateId,
                            deckId = deckId,
                            frontConfig = CardFrontConfig(acceptedAnswers = listOf(a)),
                            nowMillis = nowMillis,
                        )
                    }
                }

                CardType.MULTI_CLOZE_PASSAGE -> {
                    val rawPassage = note.promptFront?.takeIf { it.isNotBlank() } ?: note.sourceSentence
                    val indices = ClozeEngine.distinctMultiClozeIndices(rawPassage)
                    if (indices.isEmpty()) {
                        skipped[type] = "Skipped Multi-Cloze card: passage contains no {{c1::...}} deletions."
                    } else {
                        for (idx in indices) {
                            val rendered = ClozeEngine.renderMultiCloze(rawPassage, idx)
                            generated += makeCard(
                                id = idFactory(),
                                note = note,
                                type = type,
                                templateId = templateId,
                                deckId = deckId,
                                frontConfig = CardFrontConfig(
                                    clozeIndex = idx,
                                    clozeTargetText = rendered.answers.joinToString(" · "),
                                    acceptedAnswers = rendered.answers.distinct(),
                                    ocrUncertain = note.extractionMethod == NoteExtractionSource.OCR_TEXT,
                                ),
                                nowMillis = nowMillis,
                            )
                        }
                    }
                }

                CardType.FORMULA_RECALL -> {
                    val latex = note.formulaLatex?.trim().orEmpty().ifBlank { note.answerBack?.trim().orEmpty() }
                    if (latex.isEmpty()) {
                        skipped[type] = "Skipped Formula Recall card: formula LaTeX is empty."
                    } else {
                        val pretty = MathFormulaFormatter.format(latex)
                        generated += makeCard(
                            id = idFactory(),
                            note = note,
                            type = type,
                            templateId = templateId,
                            deckId = deckId,
                            frontConfig = CardFrontConfig(
                                acceptedAnswers = listOf(latex, pretty).filter { it.isNotBlank() }.distinct(),
                            ),
                            nowMillis = nowMillis,
                        )
                    }
                }

                CardType.IMAGE_OCCLUSION_ONE, CardType.IMAGE_OCCLUSION_ALL -> {
                    val excerptId = note.imageExcerptId?.trim()
                    if (excerptId.isNullOrEmpty() || note.occlusionMasks.isEmpty()) {
                        skipped[type] = "Skipped Image Occlusion card: diagram image or occlusion masks are missing."
                    } else {
                        val groupedKeys = note.occlusionMasks.map { it.effectiveGroupKey }.distinct()
                        for (groupKey in groupedKeys) {
                            val labels = note.occlusionMasks
                                .filter { it.effectiveGroupKey == groupKey }
                                .mapNotNull { it.label.trim().takeIf { l -> l.isNotEmpty() } }
                                .distinct()
                            generated += makeCard(
                                id = idFactory(),
                                note = note,
                                type = type,
                                templateId = templateId,
                                deckId = deckId,
                                frontConfig = CardFrontConfig(
                                    occlusionMaskGroupId = groupKey,
                                    acceptedAnswers = labels,
                                ),
                                nowMillis = nowMillis,
                            )
                        }
                    }
                }
            }
        }

        // Guarantee at least one recognition card for lexical notes if all automatic templates were skipped.
        if (generated.isEmpty() &&
            note.noteKind == LearningNoteKind.VOCABULARY &&
            CardType.WORD_RECOGNITION !in existingCardTypes &&
            requestedTypes == null
        ) {
            generated += makeCard(
                id = idFactory(),
                note = note,
                type = CardType.WORD_RECOGNITION,
                templateId = BuiltInCardTemplates.ID_WORD_RECOGNITION,
                deckId = deckId,
                nowMillis = nowMillis,
            )
        }

        return CardGenerationReport(
            cards = generated,
            skippedReasons = skipped,
            ambiguousCloze = ambiguousCloze,
        )
    }

    companion object {
        val LEXICAL_CARD_TYPES: Set<CardType> = setOf(
            CardType.WORD_RECOGNITION,
            CardType.REVERSE_TRANSLATION,
            CardType.CONTEXTUAL_CLOZE,
            CardType.LISTENING_RECOGNITION,
            CardType.MEANING_DISAMBIGUATION,
            CardType.SYNONYM_RECOGNITION,
        )
    }

    private fun makeCard(
        id: String,
        note: LearningNote,
        type: CardType,
        templateId: String,
        deckId: String,
        frontConfig: CardFrontConfig = CardFrontConfig(),
        backConfig: CardBackConfig = CardBackConfig(),
        nowMillis: Long,
    ): StudyCard = StudyCard(
        id = id,
        learningNoteId = note.id,
        cardType = type,
        templateId = templateId,
        deckId = deckId,
        siblingGroupId = note.id,
        frontConfig = frontConfig,
        backConfig = backConfig,
        active = true,
        suspended = false,
        buriedUntilStudyDay = null,
        createdAt = nowMillis,
        updatedAt = nowMillis,
    )
}
