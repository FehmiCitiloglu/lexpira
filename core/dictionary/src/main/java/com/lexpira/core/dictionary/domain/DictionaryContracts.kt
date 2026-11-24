package com.lexpira.core.dictionary.domain

import com.lexpira.core.common.AppResult
import kotlinx.serialization.Serializable

/**
 * Dictionary PACK contract (spec §7) and the provider/repository seams. FROZEN.
 *
 * A pack is a read-only, versioned, checksummed SQLite database plus a serialized
 * manifest. Packs are installed/imported by the user; the base APK carries at most
 * one small attributed pack (sourcing decision: docs/research/dictionary-data-sources.md).
 * The on-disk pack schema (tables `entries`, `senses`, `sense_relations`, `examples`,
 * `forms`) is owned by the pack builder and read only through [DictionaryDataProvider],
 * so datasets with different shapes (WordNet vs Wiktionary extracts) all conform here.
 */

@Serializable
data class DictionaryPack(
    val id: PackId,
    val sourceLanguage: String,
    val targetLanguage: String?,
    val version: String,
    val formatVersion: Int,
    val licenseId: String,
    val attribution: String,
    val checksumSha256: String,
    val installedAt: Long?,
    val sizeBytes: Long,
    val capabilities: List<PackCapability>,
    val sourceId: String,
    val displayName: String,
) {
    companion object {
        const val CURRENT_FORMAT_VERSION = 1
    }
}

@Serializable
enum class PackCapability {
    // Legacy EN/TR-specific values preserved for serialized manifest compatibility
    EN_DEFINITIONS, EN_SYNONYMS, EN_ANTONYMS, EN_EXAMPLES, EN_IPA, EN_FORMS,
    TR_GLOSSES, TR_EXAMPLES,
    // Generalized language-agnostic capabilities for all SupportedLanguages
    DEFINITIONS, SYNONYMS, ANTONYMS, EXAMPLES, IPA, FORMS,
    TRANSLATION_GLOSSES, TRANSLATED_EXAMPLES,
}

/**
 * Read-only access to one installed pack's SQLite database. Implementations must be
 * thread-safe and cheap to open (pooled connections); all methods are main-thread
 * safe only via the repository's dispatcher policy — callers use suspend wrappers.
 */
interface DictionaryDataProvider {
    val pack: DictionaryPack

    /** Exact lookup by normalized lemma. */
    fun entriesFor(normalizedLemma: String): List<LexicalEntry>

    /** Prefix/contains search for the dictionary search UI (bounded). */
    fun search(query: String, limit: Int): List<LexicalEntry>

    /** Senses of one entry, ordered as the dataset defines. */
    fun sensesFor(entryId: EntryId): List<LexicalSense>

    /** Sense-level relations (synonyms/antonyms/etc.). */
    fun relationsFor(senseId: SenseId, kind: RelationKind): List<SenseRelation>

    fun close()
}

/**
 * Aggregate repository over ALL installed packs. The single entry point the UI and
 * the disambiguation pipeline use. Offline-only by contract.
 */
interface DictionaryRepository {
    /** Installed packs (sorted by source language then id). */
    suspend fun installedPacks(): List<DictionaryPack>

    /**
     * Full lookup for a surface form: normalization → lemma candidates → entries
     * across packs. Never fabricates entries; empty result means "not in any pack".
     */
    suspend fun lookup(surfaceForm: String, language: String): AppResult<DictionaryLookup>

    suspend fun search(query: String, language: String, limit: Int = 25): AppResult<List<LexicalEntry>>

    /** All senses for a lemma (across packs, deduplicated by source sense id). */
    suspend fun sensesFor(normalizedLemma: String, language: String): List<LexicalSense>
}

@Serializable
data class DictionaryLookup(
    val surfaceForm: String,
    val normalizedForm: String,
    val lemmas: List<String>,
    val entries: List<LexicalEntry>,
    /** True when a pack for [language] is missing entirely (UI shows install help). */
    val packMissing: Boolean,
)

/** Pack lifecycle management (install/import/update/remove, spec §7). */
interface DictionaryPackManager {
    suspend fun availableCapabilities(): List<PackCapability>
    suspend fun installed(): List<DictionaryPack>
    /** Validates checksum + format version BEFORE installing. */
    suspend fun install(source: PackSource): AppResult<DictionaryPack>
    /** Atomic replace keeping the old pack until the new one validates (rollback). */
    suspend fun update(packId: PackId, source: PackSource): AppResult<DictionaryPack>
    suspend fun remove(packId: PackId): AppResult<Unit>
    fun observeInstalled(): kotlinx.coroutines.flow.Flow<List<DictionaryPack>>
}

@Serializable
sealed interface PackSource {
    /** Pack file chosen by the user via SAF (import). */
    data class UserFile(val displayName: String) : PackSource
    /** Pack bundled in the APK assets (install-time). */
    data class Bundled(val assetName: String) : PackSource
}

// ---- normalization & morphology -------------------------------------------

/**
 * Word normalization (spec §8). Surface forms are PRESERVED by callers; this only
 * produces lookup keys and lemma CANDIDATES. Ambiguity is returned, never resolved
 * silently.
 */
interface WordNormalizer {
    /** Stable lookup key: NFKC + locale-correct casing + punctuation policy. */
    fun normalize(surfaceForm: String, language: String): String

    /**
     * Lemma candidates for an inflected form, best-first. Empty = no rule matched.
     * [alternatives] carries every plausible lemma when morphology is ambiguous
     * (e.g. "better" -> good/well).
     */
    fun lemmatize(surfaceForm: String, language: String): LemmaCandidates
}

@Serializable
data class LemmaCandidates(
    val primary: String?,
    val alternatives: List<String>,
    val strategy: LemmaStrategy,
)

@Serializable
enum class LemmaStrategy {
    /** Matched an explicit form table in a pack (authoritative). */
    FORM_TABLE,
    /** Rule-based morphological analysis (heuristic; alternatives preserved). */
    MORPHOLOGY_RULES,
    /** Already a lemma (no transformation). */
    IDENTITY,
    /** No strategy matched — surface form used as-is. */
    NONE,
}

/**
 * Language-specific morphology (spec §8). English and Turkish implement this
 * separately; Turkish must use Turkish casing rules (dotted/dotless i) and never
 * English suffix stripping.
 */
interface MorphologyAnalyzer {
    val language: String
    fun analyze(surfaceForm: String): MorphAnalysis
}

@Serializable
data class MorphAnalysis(
    val lemmaCandidates: List<String>,
    val tags: List<String>,
    /** True when analysis is genuinely ambiguous (UI shows candidates). */
    val ambiguous: Boolean,
)

// ---- vocabulary capture (Phase 5 foundation, spec §22) ----------------------

@Serializable
data class VocabularyCapture(
    val id: String,
    val surfaceForm: String,
    val lemma: String,
    val sourceLanguage: String,
    val targetLanguage: String,
    val selectedSenseId: SenseId?,
    val contextualMeaning: String,
    val sourceSentence: String,
    val translatedSentence: String?,
    val documentId: String,
    val documentRevision: Int,
    val pageIndex: Int,
    /** Stable Phase 3 anchor link (text_anchors row id) when available. */
    val documentAnchorId: String?,
    val alternativeMeanings: List<String>,
    val selectedSynonyms: List<String>,
    val pronunciation: Pronunciation?,
    val providerProvenance: List<LexicalProvenance>,
    val savedAt: Long,
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val partOfSpeech: PartOfSpeech? = null,
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

interface VocabularyCaptureRepository {
    suspend fun save(capture: VocabularyCapture): AppResult<VocabularyCapture>
    /** Never overwrites: the same lemma may have MANY captured occurrences. */
    suspend fun forLemma(lemma: String): List<VocabularyCapture>
    suspend fun forDocument(documentId: String): List<VocabularyCapture>
    suspend fun all(): List<VocabularyCapture>
    suspend fun delete(id: String): AppResult<Unit>
    fun observeAll(): kotlinx.coroutines.flow.Flow<List<VocabularyCapture>>
}