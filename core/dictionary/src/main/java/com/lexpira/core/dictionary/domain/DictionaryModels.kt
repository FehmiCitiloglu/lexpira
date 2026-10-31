package com.lexpira.core.dictionary.domain

import kotlinx.serialization.Serializable

/**
 * Sense-based dictionary domain (Phase 4). FROZEN CONTRACT — implement against it,
 * do not edit without orchestrator approval.
 *
 * Design rules encoded here:
 * - One lexical entry has MANY senses; one word occurrence maps to one or more
 *   plausible senses (never one string-to-one translation).
 * - Surface form, lemma, senses, occurrence and the SELECTED contextual meaning are
 *   distinct concepts.
 * - Every piece of lexical content carries provenance ([LexicalProvenance]) so the UI
 *   can always distinguish published dictionary data from AI-generated interpretation
 *   and from user-authored content. AI text is NEVER stored as a dictionary fact.
 * - Uncertainty is expressed with [SenseCertainty] labels, never fabricated numeric
 *   confidence scores.
 */

@JvmInline
@Serializable
value class EntryId(val value: String)

@JvmInline
@Serializable
value class SenseId(val value: String)

@JvmInline
@Serializable
value class PackId(val value: String)

@Serializable
enum class PartOfSpeech {
    NOUN, VERB, ADJECTIVE, ADVERB, PRONOUN, PREPOSITION, CONJUNCTION,
    DETERMINER, INTERJECTION, NUMERAL, PHRASE, ABBREVIATION, OTHER,
}

/** Where a piece of lexical content came from. Content is typed, not opaque JSON. */
@Serializable
sealed interface LexicalProvenance {
    /** Published lexical dataset (WordNet, Wiktionary extract, ...). */
    @Serializable
    data class Dataset(
        val sourceId: String,
        val sourceVersion: String,
        val licenseId: String,
        val attribution: String,
    ) : LexicalProvenance

    /** AI-generated interpretation (EVREN etc.) — never a verified dictionary fact. */
    @Serializable
    data class AiGenerated(
        val providerId: String,
        val modelId: String?,
        val generatedAt: Long,
    ) : LexicalProvenance

    /** User-authored or user-edited content. */
    @Serializable
    data class UserAuthored(val editedAt: Long) : LexicalProvenance

    /** Offline machine translation output (ML Kit etc.). */
    @Serializable
    data class MachineTranslated(
        val engineId: String,
        val engineVersion: String?,
    ) : LexicalProvenance
}

/** Certainty labels used everywhere instead of invented confidence numbers. */
@Serializable
enum class SenseCertainty {
    /** Context evidence strongly indicates this sense. */
    LIKELY,
    /** Plausible given the context. */
    POSSIBLE,
    /** Listed by the dictionary but weakly supported by this context. */
    UNLIKELY,
    /** Shown when context is insufficient to discriminate. */
    UNKNOWN,
}

/**
 * One dictionary headword with all its senses. [displayForm] preserves the source's
 * presentation; [normalizedLemma] is the lookup key (see WordNormalizer).
 */
@Serializable
data class LexicalEntry(
    val id: EntryId,
    val language: String,
    val lemma: String,
    val normalizedLemma: String,
    val displayForm: String,
    val pronunciation: Pronunciation?,
    val etymology: String?,
    val forms: List<InflectedForm>,
    val senses: List<LexicalSense>,
    val provenance: LexicalProvenance,
)

@Serializable
data class Pronunciation(
    /** IPA when the dataset provides it; NEVER fabricated. */
    val ipa: String?,
    /** Audio is synthesized via TTS unless a sourced asset exists (none ship in v4). */
    val hasSourcedAudio: Boolean = false,
)

@Serializable
data class InflectedForm(
    val form: String,
    val normalizedForm: String,
    val partOfSpeech: PartOfSpeech?,
    /** e.g. "past tense", "plural", "comparative". */
    val tag: String?,
)

/** One meaning of one entry. Synonyms/antonyms are SENSE-scoped, never merged. */
@Serializable
data class LexicalSense(
    val id: SenseId,
    val lexicalEntryId: EntryId,
    val partOfSpeech: PartOfSpeech?,
    val gloss: String,
    val translatedGlosses: List<TranslatedGloss>,
    val domain: AcademicDomain?,
    val usageLabels: List<String>,
    val synonyms: List<SenseRelation>,
    val antonyms: List<SenseRelation>,
    val examples: List<SenseExample>,
    val provenance: LexicalProvenance,
    val sourceSenseId: String?,
)

@Serializable
data class TranslatedGloss(
    val targetLanguage: String,
    val text: String,
    val provenance: LexicalProvenance,
)

/**
 * A synonym/antonym RELATED to a specific sense. [relationKind] distinguishes true
 * synonyms from broader semantic relatives (hypernyms etc. are NOT called synonyms).
 */
@Serializable
data class SenseRelation(
    val text: String,
    val targetSenseId: SenseId?,
    val relationKind: RelationKind,
    val usageNote: String?,
    val provenance: LexicalProvenance,
)

@Serializable
enum class RelationKind { SYNONYM, ANTONYM, HYPERNYM, HYPONYM, RELATED_TERM }

@Serializable
data class SenseExample(
    val text: String,
    val translation: String?,
    val provenance: LexicalProvenance,
)

/** Academic/technical domains that shift translations (spec §18). */
@Serializable
enum class AcademicDomain {
    COMPUTER_SCIENCE, SOFTWARE_ENGINEERING, ARTIFICIAL_INTELLIGENCE, MATHEMATICS,
    PHYSICS, BIOLOGY, MEDICINE, ECONOMICS, LAW, GENERAL_ACADEMIC, OTHER,
}

/**
 * A word OCCURRENCED in a document — distinct from the lexical entry it may map to.
 * Anchored with the Phase 3 anchor machinery; source text is preserved verbatim.
 */
@Serializable
data class WordOccurrence(
    val documentId: String,
    val documentRevision: Int,
    val pageIndex: Int,
    /** Exact source text as it appears in the document (verbatim). */
    val surfaceForm: String,
    val lemma: String,
    val language: String,
    val sourceSentence: String,
    val paragraphContext: String?,
    /** Phase 3 anchor id (stable link into `text_anchors`), when captured. */
    val documentAnchorId: String?,
    val extractionMethod: OccurrenceExtractionMethod,
) {
    companion object {
        /** Context window captured around the sentence (chars) for AI requests. */
        const val PARAGRAPH_CONTEXT_CHARS = 400
    }
}

@Serializable
enum class OccurrenceExtractionMethod {
    EMBEDDED_PDF_TEXT,
    OCR_TEXT,
    USER_SELECTION,
}

/**
 * The result of looking a word up: entry candidates + per-sense contextual ranking.
 * NEVER a single forced answer — ambiguous language stays ambiguous.
 */
@Serializable
data class WordLookupResult(
    val occurrence: WordOccurrence,
    val candidates: List<SenseCandidate>,
    /** Normalization alternatives when the lemma was ambiguous (spec §8). */
    val lemmaAlternatives: List<String>,
    val dictionaryAvailable: Boolean,
    val packIdsUsed: List<PackId>,
)

/**
 * One candidate sense for the current occurrence, with the evidence that ranked it.
 */
@Serializable
data class SenseCandidate(
    val sense: LexicalSense,
    val entryLemma: String,
    val certainty: SenseCertainty,
    /** Human-readable ranking evidence; empty when nothing beyond listing. */
    val evidenceNotes: List<String>,
    /** True when this candidate's gloss came from AI, not a dataset. */
    val aiInterpretation: Boolean = false,
)