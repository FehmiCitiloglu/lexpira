package com.lexpira.core.dictionary.repository

import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.DefaultDispatcherProvider
import com.lexpira.core.common.DispatcherProvider
import com.lexpira.core.dictionary.domain.DictionaryDataProvider
import com.lexpira.core.dictionary.domain.DictionaryLookup
import com.lexpira.core.dictionary.domain.DictionaryPack
import com.lexpira.core.dictionary.domain.DictionaryPackManager
import com.lexpira.core.dictionary.domain.DictionaryRepository
import com.lexpira.core.dictionary.domain.LexicalEntry
import com.lexpira.core.dictionary.domain.LexicalSense
import com.lexpira.core.dictionary.provider.DictionaryDataProviderFactory
import kotlinx.coroutines.withContext
import java.text.Normalizer
import java.util.Locale

/**
 * Lemma CANDIDATES for a surface form, best-first (spec §8). Injected so the repository
 * never implements morphology itself — the language-specific morphology module owns
 * that. The default is identity: the form is its own only lemma candidate.
 */
fun interface LemmaLookup {
    fun lemmas(form: String, language: String): List<String>
}

/**
 * Produces the stable lookup key for a surface form (NFKC + casing). The default is a
 * minimal placeholder; inject the morphology module's normalizer for locale-correct
 * casing (e.g. Turkish dotted/dotless i).
 */
fun interface FormNormalizer {
    fun normalize(form: String, language: String): String
}

/**
 * [DictionaryRepository] over a [DictionaryPackManager] and per-pack
 * [DictionaryDataProvider]s.
 *
 * Behavior contract:
 *  - [lookup] normalizes the surface form, expands lemma candidates via [LemmaLookup],
 *    queries every installed pack whose source OR target language matches, and merges
 *    the entries. Entries are deduplicated by (pack source id, entry id); senses by
 *    (pack source id, source sense id) so two packs shipping the same dataset do not
 *    double-list its content.
 *  - NEVER fabricates content: an empty entry list means "not in any pack"; when no pack
 *    matches the language at all [DictionaryLookup.packMissing] is true so the UI can
 *    offer pack installation.
 *  - All IO runs on [dispatchers].io; open providers are cached in a bounded LRU keyed
 *    by (pack id, checksum) and closed on eviction, so a replaced pack can never be
 *    read through a stale handle.
 */
class DefaultDictionaryRepository(
    private val packManager: DictionaryPackManager,
    private val providerFactory: DictionaryDataProviderFactory,
    private val lemmaLookup: LemmaLookup = LemmaLookup { form, _ -> listOf(form) },
    private val formNormalizer: FormNormalizer = FormNormalizer { form, language -> defaultNormalize(form, language) },
    private val dispatchers: DispatcherProvider = DefaultDispatcherProvider,
    maxOpenProviders: Int = DEFAULT_MAX_OPEN_PROVIDERS,
    private val builtInProviders: List<DictionaryDataProvider> = emptyList(),
) : DictionaryRepository {

    /** Access-ordered LRU of open providers; eldest entry is closed on overflow. */
    private val providers = object : LinkedHashMap<String, DictionaryDataProvider>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, DictionaryDataProvider>): Boolean {
            val evict = size > maxOpenProviders
            if (evict) runCatching { eldest.value.close() }
            return evict
        }
    }

    override suspend fun installedPacks(): List<DictionaryPack> = withContext(dispatchers.io) {
        packManager.installed().sortedWith(compareBy({ it.sourceLanguage }, { it.id.value }))
    }

    override suspend fun lookup(surfaceForm: String, language: String): AppResult<DictionaryLookup> =
        withContext(dispatchers.io) {
            try {
                val packs = packsFor(language)
                val normalized = formNormalizer.normalize(surfaceForm, language)
                val candidates = buildList {
                    if (normalized.isNotBlank()) add(normalized)
                    lemmaLookup.lemmas(surfaceForm, language).forEach { candidate ->
                        val normalizedCandidate = formNormalizer.normalize(candidate, language)
                        if (normalizedCandidate.isNotBlank()) add(normalizedCandidate)
                    }
                }.distinct()
                val merged = LinkedHashMap<MergeKey, LexicalEntry>()
                for (pack in packs) {
                    val provider = providerFor(pack) ?: continue
                    for (candidate in candidates) {
                        for (entry in provider.entriesFor(candidate)) {
                            mergeEntry(merged, pack.sourceId, entry)
                        }
                    }
                }
                for (provider in builtInProvidersFor(language)) {
                    for (candidate in candidates) {
                        for (entry in provider.entriesFor(candidate)) {
                            mergeEntry(merged, provider.pack.sourceId, entry)
                        }
                    }
                }
                AppResult.ok(
                    DictionaryLookup(
                        surfaceForm = surfaceForm,
                        normalizedForm = normalized,
                        lemmas = candidates,
                        entries = merged.values.toList(),
                        packMissing = packs.isEmpty() && merged.isEmpty(),
                    ),
                )
            } catch (e: Exception) {
                AppResult.err(AppError.Storage("Dictionary lookup failed: ${e.message}", e))
            }
        }

    override suspend fun search(query: String, language: String, limit: Int): AppResult<List<LexicalEntry>> =
        withContext(dispatchers.io) {
            try {
                if (limit <= 0) return@withContext AppResult.ok(emptyList())
                val seen = mutableSetOf<MergeKey>()
                val out = mutableListOf<LexicalEntry>()
                for (pack in packsFor(language)) {
                    if (out.size >= limit) break
                    val provider = providerFor(pack) ?: continue
                    for (entry in provider.search(query, limit)) {
                        if (out.size >= limit) break
                        if (seen.add(MergeKey(pack.sourceId, entry.id.value))) out += entry
                    }
                }
                for (provider in builtInProvidersFor(language)) {
                    if (out.size >= limit) break
                    for (entry in provider.search(query, limit)) {
                        if (out.size >= limit) break
                        if (seen.add(MergeKey(provider.pack.sourceId, entry.id.value))) out += entry
                    }
                }
                AppResult.ok(out)
            } catch (e: Exception) {
                AppResult.err(AppError.Storage("Dictionary search failed: ${e.message}", e))
            }
        }

    override suspend fun sensesFor(normalizedLemma: String, language: String): List<LexicalSense> =
        withContext(dispatchers.io) {
            try {
                val seen = mutableSetOf<SenseKey>()
                val out = mutableListOf<LexicalSense>()
                for (pack in packsFor(language)) {
                    val provider = providerFor(pack) ?: continue
                    for (entry in provider.entriesFor(normalizedLemma)) {
                        for (sense in provider.sensesFor(entry.id)) {
                            val key = SenseKey(pack.sourceId, sense.sourceSenseId ?: sense.id.value)
                            if (seen.add(key)) out += sense
                        }
                    }
                }
                for (provider in builtInProvidersFor(language)) {
                    for (entry in provider.entriesFor(normalizedLemma)) {
                        for (sense in provider.sensesFor(entry.id)) {
                            val key = SenseKey(provider.pack.sourceId, sense.sourceSenseId ?: sense.id.value)
                            if (seen.add(key)) out += sense
                        }
                    }
                }
                out
            } catch (e: Exception) {
                // sensesFor has no AppResult channel; an exhausted/corrupt pack must
                // never crash the reader. Real failures surface via lookup()/search().
                emptyList()
            }
        }

    // ---- pack selection & provider pooling --------------------------------

    private fun builtInProvidersFor(language: String): List<DictionaryDataProvider> =
        builtInProviders.filter { provider ->
            provider.pack.sourceLanguage.equals(language, ignoreCase = true) ||
                provider.pack.targetLanguage?.equals(language, ignoreCase = true) == true
        }

    /** Installed packs whose source OR target language matches [language]. */
    private suspend fun packsFor(language: String): List<DictionaryPack> {
        val packs = packManager.installed()
        prune(packs)
        return packs.filter { pack ->
            pack.sourceLanguage.equals(language, ignoreCase = true) ||
                pack.targetLanguage?.equals(language, ignoreCase = true) == true
        }
    }

    private fun providerFor(pack: DictionaryPack): DictionaryDataProvider? {
        val key = cacheKey(pack)
        synchronized(providers) {
            providers[key]?.let { return it }
            // Same pack id with a different checksum = replaced pack: drop the stale handle.
            providers.keys
                .filter { it.substringBefore('|') == pack.id.value && it != key }
                .forEach { stale -> providers.remove(stale)?.let { runCatching { it.close() } } }
            val opened = when (val result = providerFactory.open(pack)) {
                is AppResult.Ok -> result.value
                is AppResult.Err -> return null
            }
            providers[key] = opened
            return opened
        }
    }

    /** Closes providers whose pack was removed or replaced. */
    private fun prune(installed: List<DictionaryPack>) {
        val live = installed.mapTo(mutableSetOf()) { cacheKey(it) }
        synchronized(providers) {
            providers.keys
                .filterNot { it in live }
                .forEach { stale -> providers.remove(stale)?.let { runCatching { it.close() } } }
        }
    }

    private fun cacheKey(pack: DictionaryPack): String = "${pack.id.value}|${pack.checksumSha256}"

    // ---- merging -----------------------------------------------------------

    private fun mergeEntry(merged: MutableMap<MergeKey, LexicalEntry>, sourceId: String, entry: LexicalEntry) {
        val key = MergeKey(sourceId, entry.id.value)
        val existing = merged[key]
        if (existing == null) {
            merged[key] = entry
            return
        }
        val seenSenses = existing.senses.mapTo(mutableSetOf()) { it.sourceSenseId ?: it.id.value }
        val seenForms = existing.forms.mapTo(mutableSetOf()) { it.normalizedForm to it.form }
        val extraSenses = entry.senses.filter { seenSenses.add(it.sourceSenseId ?: it.id.value) }
        val extraForms = entry.forms.filter { seenForms.add(it.normalizedForm to it.form) }
        if (extraSenses.isNotEmpty() || extraForms.isNotEmpty()) {
            merged[key] = existing.copy(
                senses = existing.senses + extraSenses,
                forms = existing.forms + extraForms,
            )
        }
    }

    private data class MergeKey(val sourceId: String, val entryId: String)

    private data class SenseKey(val sourceId: String, val senseKey: String)

    companion object {
        const val DEFAULT_MAX_OPEN_PROVIDERS = 4
    }
}

/**
 * Placeholder normalization: NFKC + trim + root-locale lowercase. NOT morphology —
 * inject a real [FormNormalizer] (from the morphology module) for language-correct
 * casing such as Turkish dotted/dotless i.
 */
fun defaultNormalize(form: String, language: String): String =
    Normalizer.normalize(form, Normalizer.Form.NFKC).trim().lowercase(Locale.ROOT)