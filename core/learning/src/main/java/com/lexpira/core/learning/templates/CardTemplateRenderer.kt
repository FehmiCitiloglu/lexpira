package com.lexpira.core.learning.templates

import com.lexpira.core.learning.domain.CardBackConfig
import com.lexpira.core.learning.domain.CardFrontConfig
import com.lexpira.core.learning.domain.CardTemplate
import com.lexpira.core.learning.domain.CardType
import com.lexpira.core.learning.domain.LearningNote
import com.lexpira.core.learning.domain.NoteExtractionSource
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
    )

    fun templateIdFor(type: CardType): String = when (type) {
        CardType.WORD_RECOGNITION -> ID_WORD_RECOGNITION
        CardType.REVERSE_TRANSLATION -> ID_REVERSE_TRANSLATION
        CardType.CONTEXTUAL_CLOZE -> ID_CONTEXTUAL_CLOZE
        CardType.LISTENING_RECOGNITION -> ID_LISTENING_RECOGNITION
        CardType.MEANING_DISAMBIGUATION -> ID_MEANING_DISAMBIGUATION
        CardType.SYNONYM_RECOGNITION -> ID_SYNONYM_RECOGNITION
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
        val targetTypes = requestedTypes ?: templateByType.keys.ifEmpty {
            setOf(CardType.WORD_RECOGNITION, CardType.CONTEXTUAL_CLOZE)
        }

        val generated = mutableListOf<StudyCard>()
        val skipped = mutableMapOf<CardType, String>()
        var ambiguousCloze: ClozeResolution.Ambiguous? = null

        for (type in targetTypes) {
            if (type in existingCardTypes) continue
            val template = templateByType[type]
            if (requestedTypes == null && template == null) continue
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
            }
        }

        // Guarantee at least one recognition card if all automatic templates were skipped.
        if (generated.isEmpty() && CardType.WORD_RECOGNITION !in existingCardTypes && requestedTypes == null) {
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
