package com.lexpira.core.dictionary.repository

import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.dictionary.domain.DictionaryDataProvider
import com.lexpira.core.dictionary.domain.DictionaryPack
import com.lexpira.core.dictionary.domain.DictionaryPackManager
import com.lexpira.core.dictionary.domain.EntryId
import com.lexpira.core.dictionary.domain.InflectedForm
import com.lexpira.core.dictionary.domain.LexicalEntry
import com.lexpira.core.dictionary.domain.LexicalProvenance
import com.lexpira.core.dictionary.domain.LexicalSense
import com.lexpira.core.dictionary.domain.PackCapability
import com.lexpira.core.dictionary.domain.PackId
import com.lexpira.core.dictionary.domain.PackSource
import com.lexpira.core.dictionary.domain.Pronunciation
import com.lexpira.core.dictionary.domain.RelationKind
import com.lexpira.core.dictionary.domain.SenseRelation
import com.lexpira.core.dictionary.provider.DictionaryDataProviderFactory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [DefaultDictionaryRepository] merge/dedup/pack-missing behavior over in-memory fake
 * providers (pure JUnit, no SQLite): the repository logic is tested independently of
 * the storage layer, with SYNTHETIC hand-built domain objects.
 */
class DefaultDictionaryRepositoryTest {

    // ---- synthetic in-memory fakes ---------------------------------------

    private fun pack(
        id: String,
        sourceLanguage: String = "en",
        targetLanguage: String? = "tr",
        sourceId: String = "source-$id",
    ) = DictionaryPack(
        id = PackId(id),
        sourceLanguage = sourceLanguage,
        targetLanguage = targetLanguage,
        version = "1.0",
        formatVersion = 1,
        licenseId = "CC0-1.0",
        attribution = "SYNTHETIC TEST FIXTURE",
        checksumSha256 = "0".repeat(64),
        installedAt = 1L,
        sizeBytes = 1L,
        capabilities = emptyList(),
        sourceId = sourceId,
        displayName = id,
    )

    private fun sense(
        id: String,
        entryId: String,
        sourceSenseId: String? = null,
        gloss: String = "gloss of $id",
    ) = LexicalSense(
        id = com.lexpira.core.dictionary.domain.SenseId(id),
        lexicalEntryId = EntryId(entryId),
        partOfSpeech = null,
        gloss = gloss,
        translatedGlosses = emptyList(),
        domain = null,
        usageLabels = emptyList(),
        synonyms = emptyList(),
        antonyms = emptyList(),
        examples = emptyList(),
        provenance = LexicalProvenance.Dataset("synthetic", "1", "CC0-1.0", "SYNTHETIC TEST FIXTURE"),
        sourceSenseId = sourceSenseId,
    )

    private fun entry(
        id: String,
        lemma: String,
        normalizedLemma: String = lemma,
        senses: List<LexicalSense> = emptyList(),
    ) = LexicalEntry(
        id = EntryId(id),
        language = "en",
        lemma = lemma,
        normalizedLemma = normalizedLemma,
        displayForm = lemma,
        pronunciation = Pronunciation(ipa = null),
        etymology = null,
        forms = listOf(InflectedForm(lemma, normalizedLemma, null, null)),
        senses = senses,
        provenance = LexicalProvenance.Dataset("synthetic", "1", "CC0-1.0", "SYNTHETIC TEST FIXTURE"),
    )

    private class FakeProvider(
        override val pack: DictionaryPack,
        private val byLemma: Map<String, List<LexicalEntry>> = emptyMap(),
        private val sensesByEntry: Map<EntryId, List<LexicalSense>> = emptyMap(),
    ) : DictionaryDataProvider {
        var closed = false

        override fun entriesFor(normalizedLemma: String): List<LexicalEntry> = byLemma[normalizedLemma].orEmpty()

        override fun search(query: String, limit: Int): List<LexicalEntry> =
            byLemma.values.flatten().filter { it.lemma.contains(query, ignoreCase = true) }.take(limit)

        override fun sensesFor(entryId: EntryId): List<LexicalSense> = sensesByEntry[entryId].orEmpty()

        override fun relationsFor(senseId: com.lexpira.core.dictionary.domain.SenseId, kind: RelationKind): List<SenseRelation> =
            emptyList()

        override fun close() {
            closed = true
        }
    }

    private open class FakePackManager(var packs: List<DictionaryPack>) : DictionaryPackManager {
        override suspend fun availableCapabilities(): List<PackCapability> = emptyList()
        override open suspend fun installed(): List<DictionaryPack> = packs
        override suspend fun install(source: PackSource): AppResult<DictionaryPack> =
            AppResult.err(AppError.Unknown("unused in repository tests"))
        override suspend fun update(packId: PackId, source: PackSource): AppResult<DictionaryPack> =
            AppResult.err(AppError.Unknown("unused in repository tests"))
        override suspend fun remove(packId: PackId): AppResult<Unit> =
            AppResult.err(AppError.Unknown("unused in repository tests"))
        override fun observeInstalled(): Flow<List<DictionaryPack>> = flowOf(packs)
    }

    private class FakeFactory(
        private val providers: Map<String, DictionaryDataProvider>,
        private val failing: Set<String> = emptySet(),
    ) : DictionaryDataProviderFactory {
        override fun open(pack: DictionaryPack): AppResult<DictionaryDataProvider> {
            if (pack.id.value in failing) return AppResult.err(AppError.Storage("fake open failure"))
            return AppResult.ok(
                providers[pack.id.value] ?: error("no fake provider configured for ${pack.id.value}"),
            )
        }
    }

    // ---- lookup ------------------------------------------------------------

    @Test
    fun `lookup returns entries from packs matching the source language`() = runBlocking {
        val provider = FakeProvider(pack("p1"), mapOf("run" to listOf(entry("e1", "run"))))
        val repository = DefaultDictionaryRepository(
            FakePackManager(listOf(pack("p1"))),
            FakeFactory(mapOf("p1" to provider)),
        )
        val lookup = repository.lookup("run", "en").getOrNull()
        assertNotNull(lookup)
        assertEquals(listOf("e1"), lookup!!.entries.map { it.id.value })
        assertEquals("run", lookup.normalizedForm)
        assertEquals(listOf("run"), lookup.lemmas)
        assertFalse(lookup.packMissing)
    }

    @Test
    fun `lookup matches packs by target language too`() = runBlocking {
        val provider = FakeProvider(pack("p1"), mapOf("koşmak" to listOf(entry("e1", "koşmak"))))
        val repository = DefaultDictionaryRepository(
            FakePackManager(listOf(pack("p1"))),
            FakeFactory(mapOf("p1" to provider)),
        )
        val lookup = repository.lookup("koşmak", "tr").getOrNull()
        assertEquals(listOf("e1"), lookup!!.entries.map { it.id.value })
        assertFalse(lookup.packMissing)
    }

    @Test
    fun `lookup sets pack missing when no pack matches the language`() = runBlocking {
        val provider = FakeProvider(pack("p1"), mapOf("run" to listOf(entry("e1", "run"))))
        val repository = DefaultDictionaryRepository(
            FakePackManager(listOf(pack("p1"))),
            FakeFactory(mapOf("p1" to provider)),
        )
        val lookup = repository.lookup("run", "fr").getOrNull()
        assertTrue(lookup!!.packMissing)
        assertTrue(lookup.entries.isEmpty())
    }

    @Test
    fun `lookup with pack present but word absent returns empty entries without fabrication`() = runBlocking {
        val provider = FakeProvider(pack("p1"), mapOf("run" to listOf(entry("e1", "run"))))
        val repository = DefaultDictionaryRepository(
            FakePackManager(listOf(pack("p1"))),
            FakeFactory(mapOf("p1" to provider)),
        )
        val lookup = repository.lookup("absent", "en").getOrNull()
        assertFalse(lookup!!.packMissing)
        assertTrue(lookup.entries.isEmpty())
    }

    @Test
    fun `lookup merges entries across packs and dedupes by source and entry id`() = runBlocking {
        val sharedEntry = entry("e-shared", "run")
        val p1 = FakeProvider(pack("p1", sourceId = "src-a"), mapOf("run" to listOf(sharedEntry, entry("e1", "run"))))
        val p2 = FakeProvider(pack("p2", sourceId = "src-a"), mapOf("run" to listOf(sharedEntry, entry("e2", "run"))))
        val p3 = FakeProvider(pack("p3", sourceId = "src-b"), mapOf("run" to listOf(entry("e1", "run"))))
        val repository = DefaultDictionaryRepository(
            FakePackManager(listOf(pack("p1", sourceId = "src-a"), pack("p2", sourceId = "src-a"), pack("p3", sourceId = "src-b"))),
            FakeFactory(mapOf("p1" to p1, "p2" to p2, "p3" to p3)),
        )
        val entries = repository.lookup("run", "en").getOrNull()!!.entries
        // (src-a, e-shared) x2 and (src-a, e1) collapse; (src-a, e2) and (src-b, e1) survive.
        assertEquals(listOf("e-shared", "e1", "e2", "e1"), entries.map { it.id.value })
    }

    @Test
    fun `lookup dedupes senses by source sense id across packs`() = runBlocking {
        val senses1 = listOf(sense("s-a1", "e1", sourceSenseId = "shared:1"), sense("s-a2", "e1", sourceSenseId = "unique-a"))
        val senses2 = listOf(sense("s-b1", "e1", sourceSenseId = "shared:1"), sense("s-b2", "e1", sourceSenseId = "unique-b"))
        val p1 = FakeProvider(pack("p1", sourceId = "same"), mapOf("run" to listOf(entry("e1", "run", senses = senses1))))
        val p2 = FakeProvider(pack("p2", sourceId = "same"), mapOf("run" to listOf(entry("e1", "run", senses = senses2))))
        val repository = DefaultDictionaryRepository(
            FakePackManager(listOf(pack("p1", sourceId = "same"), pack("p2", sourceId = "same"))),
            FakeFactory(mapOf("p1" to p1, "p2" to p2)),
        )
        val entries = repository.lookup("run", "en").getOrNull()!!.entries
        assertEquals(1, entries.size)
        assertEquals(
            listOf("shared:1", "unique-a", "unique-b"),
            entries.single().senses.map { it.sourceSenseId },
        )
    }

    @Test
    fun `lookup uses injected lemma lookup candidates`() = runBlocking {
        val provider = FakeProvider(pack("p1"), mapOf("run" to listOf(entry("e1", "run"))))
        val repository = DefaultDictionaryRepository(
            FakePackManager(listOf(pack("p1"))),
            FakeFactory(mapOf("p1" to provider)),
            lemmaLookup = LemmaLookup { form, _ -> if (form == "running") listOf("run") else emptyList() },
        )
        val lookup = repository.lookup("running", "en").getOrNull()
        assertEquals(listOf("running", "run"), lookup!!.lemmas)
        assertEquals(listOf("e1"), lookup.entries.map { it.id.value })
    }

    @Test
    fun `default lemma lookup is identity and the normalized form is reported`() = runBlocking {
        val provider = FakeProvider(pack("p1"), mapOf("café" to listOf(entry("e1", "café"))))
        val repository = DefaultDictionaryRepository(
            FakePackManager(listOf(pack("p1"))),
            FakeFactory(mapOf("p1" to provider)),
        )
        val lookup = repository.lookup("  Café  ", "en").getOrNull()
        assertEquals("café", lookup!!.normalizedForm)
        assertEquals(listOf("café"), lookup.lemmas)
        assertEquals(listOf("e1"), lookup.entries.map { it.id.value })
    }

    @Test
    fun `lookup uses the injected form normalizer`() = runBlocking {
        val provider = FakeProvider(pack("p1"), mapOf("RUN" to listOf(entry("e1", "RUN"))))
        val repository = DefaultDictionaryRepository(
            FakePackManager(listOf(pack("p1"))),
            FakeFactory(mapOf("p1" to provider)),
            formNormalizer = FormNormalizer { form, _ -> form.uppercase() },
        )
        val lookup = repository.lookup("run", "en").getOrNull()
        assertEquals("RUN", lookup!!.normalizedForm)
        assertEquals(listOf("RUN"), lookup.lemmas)
        assertEquals(listOf("e1"), lookup.entries.map { it.id.value })
    }

    @Test
    fun `lookup surfaces typed errors from unexpected failures`() = runBlocking {
        val manager = object : FakePackManager(emptyList()) {
            override suspend fun installed(): List<DictionaryPack> = throw IllegalStateException("disk gone")
        }
        val repository = DefaultDictionaryRepository(manager, FakeFactory(emptyMap()))
        val result = repository.lookup("run", "en")
        assertTrue(result is AppResult.Err)
        assertTrue(result.errorOrNull() is AppError.Storage)
    }

    // ---- sensesFor / search / installedPacks ------------------------------

    @Test
    fun `sensesFor merges across packs and dedupes by source sense id`() = runBlocking {
        val senses1 = listOf(sense("s-a1", "e1", sourceSenseId = "shared:1"), sense("s-a2", "e1", sourceSenseId = "unique-a"))
        val senses2 = listOf(sense("s-b1", "e1", sourceSenseId = "shared:1"), sense("s-b2", "e1", sourceSenseId = "unique-b"))
        val p1 = FakeProvider(
            pack("p1", sourceId = "same"),
            mapOf("run" to listOf(entry("e1", "run"))),
            mapOf(EntryId("e1") to senses1),
        )
        val p2 = FakeProvider(
            pack("p2", sourceId = "same"),
            mapOf("run" to listOf(entry("e1", "run"))),
            mapOf(EntryId("e1") to senses2),
        )
        val repository = DefaultDictionaryRepository(
            FakePackManager(listOf(pack("p1", sourceId = "same"), pack("p2", sourceId = "same"))),
            FakeFactory(mapOf("p1" to p1, "p2" to p2)),
        )
        val senses = repository.sensesFor("run", "en")
        assertEquals(listOf("shared:1", "unique-a", "unique-b"), senses.map { it.sourceSenseId })
    }

    @Test
    fun `search merges across packs and respects the limit`() = runBlocking {
        val p1 = FakeProvider(pack("p1"), mapOf("run" to listOf(entry("e1", "run"), entry("e2", "runner"))))
        val p2 = FakeProvider(pack("p2"), mapOf("run" to listOf(entry("e3", "runaway"), entry("e4", "running"))))
        val repository = DefaultDictionaryRepository(
            FakePackManager(listOf(pack("p1"), pack("p2"))),
            FakeFactory(mapOf("p1" to p1, "p2" to p2)),
        )
        val all = repository.search("run", "en", 25).getOrNull()
        assertEquals(listOf("e1", "e2", "e3", "e4"), all!!.map { it.id.value })
        val limited = repository.search("run", "en", 3).getOrNull()
        assertEquals(3, limited!!.size)
        assertTrue(repository.search("run", "en", 0).getOrNull()!!.isEmpty())
    }

    @Test
    fun `installedPacks is sorted by source language then id`() = runBlocking {
        val repository = DefaultDictionaryRepository(
            FakePackManager(listOf(pack("zz", sourceLanguage = "tr"), pack("aa", sourceLanguage = "de"), pack("bb", sourceLanguage = "de"))),
            FakeFactory(emptyMap()),
        )
        assertEquals(listOf("aa", "bb", "zz"), repository.installedPacks().map { it.id.value })
    }

    // ---- provider pooling --------------------------------------------------

    @Test
    fun `provider pool closes evicted providers and keeps the newest`() = runBlocking {
        val p1 = FakeProvider(pack("p1"), mapOf("run" to listOf(entry("e1", "run"))))
        val p2 = FakeProvider(pack("p2"), mapOf("run" to listOf(entry("e2", "run"))))
        val repository = DefaultDictionaryRepository(
            FakePackManager(listOf(pack("p1"), pack("p2"))),
            FakeFactory(mapOf("p1" to p1, "p2" to p2)),
            maxOpenProviders = 1,
        )
        repository.lookup("run", "en").getOrNull()
        assertTrue("evicted provider must be closed", p1.closed)
        assertFalse("current provider must stay open", p2.closed)
    }

    @Test
    fun `a failing provider is skipped without fabricating entries`() = runBlocking {
        val p1 = FakeProvider(pack("p1"), mapOf("run" to listOf(entry("e1", "run"))))
        val repository = DefaultDictionaryRepository(
            FakePackManager(listOf(pack("p1"), pack("p2"))),
            FakeFactory(mapOf("p1" to p1), failing = setOf("p2")),
        )
        val lookup = repository.lookup("run", "en").getOrNull()
        assertEquals(listOf("e1"), lookup!!.entries.map { it.id.value })
        assertFalse(lookup.packMissing)
    }

    @Test
    fun `packs whose provider opens are pruned after removal`() = runBlocking {
        val p1 = FakeProvider(pack("p1"), mapOf("run" to listOf(entry("e1", "run"))))
        val manager = FakePackManager(listOf(pack("p1")))
        val repository = DefaultDictionaryRepository(manager, FakeFactory(mapOf("p1" to p1)))
        repository.lookup("run", "en").getOrNull()
        assertFalse(p1.closed)
        manager.packs = emptyList()
        repository.lookup("run", "en").getOrNull()
        assertTrue("providers of removed packs must be closed", p1.closed)
    }

    @Test
    fun `a stale checksum swaps the provider instead of reusing it`() = runBlocking {
        val p1 = FakeProvider(pack("p1"), mapOf("run" to listOf(entry("e1", "run"))))
        val p1b = FakeProvider(pack("p1").copy(checksumSha256 = "1".repeat(64)), mapOf("run" to listOf(entry("e2", "run"))))
        val manager = FakePackManager(listOf(pack("p1")))
        // One factory serving BOTH checksums proves the cache keys on (id, checksum).
        val factory = object : DictionaryDataProviderFactory {
            override fun open(pack: DictionaryPack): AppResult<DictionaryDataProvider> =
                AppResult.ok(if (pack.checksumSha256.startsWith("1")) p1b else p1)
        }
        val repository = DefaultDictionaryRepository(manager, factory)
        assertEquals(listOf("e1"), repository.lookup("run", "en").getOrNull()!!.entries.map { it.id.value })
        manager.packs = listOf(pack("p1").copy(checksumSha256 = "1".repeat(64)))
        val lookup = repository.lookup("run", "en").getOrNull()
        assertEquals(listOf("e2"), lookup!!.entries.map { it.id.value })
        assertTrue("the stale provider handle must be closed", p1.closed)
        assertFalse(p1b.closed)
    }
}