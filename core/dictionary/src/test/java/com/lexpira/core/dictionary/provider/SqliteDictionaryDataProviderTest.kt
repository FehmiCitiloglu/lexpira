package com.lexpira.core.dictionary.provider

import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.dictionary.domain.DictionaryPack
import com.lexpira.core.dictionary.domain.EntryId
import com.lexpira.core.dictionary.domain.LexicalProvenance
import com.lexpira.core.dictionary.domain.PackId
import com.lexpira.core.dictionary.domain.RelationKind
import com.lexpira.core.dictionary.domain.SenseId
import com.lexpira.core.dictionary.pack.PackFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * [SqliteDictionaryDataProvider] against REAL tiny SQLite pack files built from
 * SYNTHETIC fixture rows ([PackFixtures]): row mapping, tolerant JSON handling, FTS and
 * LIKE search paths, query-injection shaped input, and typed open failures.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SqliteDictionaryDataProviderTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val openProviders = mutableListOf<SqliteDictionaryDataProvider>()

    /** Independent of PackValidator: provider tests must not depend on install checks. */
    private fun testPack(packId: String = "pack") = DictionaryPack(
        id = PackId(packId),
        sourceLanguage = "en",
        targetLanguage = "tr",
        version = "1.0",
        formatVersion = 1,
        licenseId = "CC0-1.0",
        attribution = PackFixtures.SYNTHETIC_ATTRIBUTION,
        checksumSha256 = "0".repeat(64),
        installedAt = null,
        sizeBytes = 0,
        capabilities = emptyList(),
        sourceId = "synthetic-source",
        displayName = "Synthetic pack",
    )

    private fun openProvider(dbFile: File): SqliteDictionaryDataProvider {
        val result = SqliteDictionaryDataProvider.open(testPack(), dbFile)
        val provider = result.getOrNull()
        assertNotNull("expected Ok, got ${result.errorOrNull()}", provider)
        openProviders += provider!!
        return provider
    }

    private fun standardPack(
        fts: PackFixtures.FtsMode = PackFixtures.FtsMode.VIRTUAL,
        insert: (android.database.sqlite.SQLiteDatabase) -> Unit = {},
    ): File = PackFixtures.writePack(
        directory = tmp.root,
        packId = "pack",
        fts = fts,
        insert = { db ->
            PackFixtures.insertStandardRows(db)
            if (fts != PackFixtures.FtsMode.NONE) PackFixtures.insertStandardFtsRows(db)
            insert(db)
        },
    )

    @org.junit.After
    fun tearDown() {
        openProviders.forEach { it.close() }
        openProviders.clear()
    }

    // ---- open & schema validation -----------------------------------------

    @Test
    fun `open rejects a pack database with missing tables with a typed error`() {
        val dbFile = PackFixtures.writePack(tmp.root, "pack", omitTables = setOf("forms"))
        val result = SqliteDictionaryDataProvider.open(testPack(), dbFile)
        val error = result.errorOrNull()
        assertTrue("expected DocumentCorrupted, got $error", error is AppError.DocumentCorrupted)
        assertTrue((error as AppError.DocumentCorrupted).message.contains("forms"))
    }

    @Test
    fun `open rejects a non-sqlite file as document corrupted`() {
        val garbage = File(tmp.root, "garbage.db").apply { writeText("definitely not sqlite") }
        val result = SqliteDictionaryDataProvider.open(testPack(), garbage)
        assertTrue(result.errorOrNull() is AppError.DocumentCorrupted)
    }

    @Test
    fun `open reports a missing file as not found`() {
        val result = SqliteDictionaryDataProvider.open(testPack(), File(tmp.root, "absent.db"))
        assertTrue(result.errorOrNull() is AppError.NotFound)
    }

    // ---- entriesFor -------------------------------------------------------

    @Test
    fun `entriesFor returns exact normalized lemma match with all fields mapped`() {
        val provider = openProvider(standardPack())
        val entries = provider.entriesFor("run")
        assertEquals(1, entries.size)
        val entry = entries.single()
        assertEquals(EntryId("e-run"), entry.id)
        assertEquals("en", entry.language)
        assertEquals("run", entry.lemma)
        assertEquals("run", entry.normalizedLemma)
        assertEquals("run", entry.displayForm)
        assertEquals("/rʌn/", entry.pronunciation?.ipa)
        assertEquals(false, entry.pronunciation?.hasSourcedAudio)
        assertEquals("synthetic fixture entry", entry.etymology)
        assertEquals("VERB", entry.forms.firstOrNull()?.partOfSpeech?.name)
        val provenance = entry.provenance as LexicalProvenance.Dataset
        assertEquals("synthetic-source", provenance.sourceId)
        assertEquals(PackFixtures.SYNTHETIC_ATTRIBUTION, provenance.attribution)
    }

    @Test
    fun `entriesFor resolves an inflected form and merges forms into the entry`() {
        val provider = openProvider(standardPack())
        // "ran" only exists in the forms table; it must resolve to its headword "run".
        val entries = provider.entriesFor("ran")
        assertEquals(1, entries.size)
        val entry = entries.single()
        assertEquals("run", entry.lemma)
        // The matched entry arrives with its FULL forms list so the UI can show why.
        assertEquals(listOf("ran", "runs"), entry.forms.map { it.form })
        assertEquals("past tense", entry.forms[0].tag)
        assertEquals("3rd person singular", entry.forms[1].tag)
    }

    @Test
    fun `entriesFor returns empty for unknown and blank input`() {
        val provider = openProvider(standardPack())
        assertTrue(provider.entriesFor("definitely-absent").isEmpty())
        assertTrue(provider.entriesFor("").isEmpty())
        assertTrue(provider.entriesFor("   ").isEmpty())
    }

    @Test
    fun `blank display form falls back to the lemma and blank ipa maps to null pronunciation`() {
        val dbFile = PackFixtures.writePack(tmp.root, "pack") { db ->
            PackFixtures.insertEntry(db, "e-x", lemma = "xray", displayForm = "", ipa = "")
        }
        val entry = openProvider(dbFile).entriesFor("xray").single()
        assertEquals("xray", entry.displayForm)
        assertNull(entry.pronunciation)
    }

    // ---- senses / relations / examples ------------------------------------

    @Test
    fun `sensesFor maps senses with translations examples and labels in dataset order`() {
        val provider = openProvider(standardPack())
        val senses = provider.sensesFor(EntryId("e-run"))
        assertEquals(listOf("s-run-1", "s-run-2"), senses.map { it.id.value })

        val first = senses[0]
        assertEquals(EntryId("e-run"), first.lexicalEntryId)
        assertEquals("VERB", first.partOfSpeech?.name)
        assertEquals("to move quickly on foot", first.gloss)
        assertEquals("GENERAL_ACADEMIC", first.domain?.name)
        assertEquals(listOf("informal", "synthetic"), first.usageLabels)
        assertEquals("syn:run:1", first.sourceSenseId)

        val translation = first.translatedGlosses.single()
        assertEquals("tr", translation.targetLanguage)
        assertEquals("koşmak", translation.text)
        // Row-level provenance JSON wins over pack-level provenance.
        val provenance = translation.provenance as LexicalProvenance.Dataset
        assertEquals("translation-source", provenance.sourceId)

        val example = first.examples.single()
        assertEquals("I run every morning.", example.text)
        assertEquals("Her sabah koşarım.", example.translation)
        // Rows without their own provenance are pack-level.
        assertEquals("synthetic-source", (example.provenance as LexicalProvenance.Dataset).sourceId)

        // Second sense: no translation, no examples, blank domain.
        assertEquals(emptyList<String>(), senses[1].translatedGlosses.map { it.text })
        assertNull(senses[1].domain)
    }

    @Test
    fun `senses map only true synonyms and antonyms into their lists`() {
        val provider = openProvider(standardPack())
        val sense = provider.sensesFor(EntryId("e-run")).first()
        assertEquals(listOf("sprint"), sense.synonyms.map { it.text })
        assertEquals(listOf("walk"), sense.antonyms.map { it.text })
        // The hypernym "move" must NOT be smuggled into either list.
        assertTrue("move" !in (sense.synonyms + sense.antonyms).map { it.text })
    }

    @Test
    fun `relationsFor filters by kind and keeps targets and usage notes`() {
        val provider = openProvider(standardPack())
        val synonyms = provider.relationsFor(SenseId("s-run-1"), RelationKind.SYNONYM)
        assertEquals(listOf("sprint"), synonyms.map { it.text })
        assertEquals(SenseId("syn:sprint:1"), synonyms.single().targetSenseId)
        assertEquals("faster than running", synonyms.single().usageNote)

        val antonyms = provider.relationsFor(SenseId("s-run-1"), RelationKind.ANTONYM)
        assertEquals(listOf("walk"), antonyms.map { it.text })
        assertNull(antonyms.single().targetSenseId)

        val hypernyms = provider.relationsFor(SenseId("s-run-1"), RelationKind.HYPERNYM)
        assertEquals(listOf("move"), hypernyms.map { it.text })
        assertEquals(SenseId("syn:move:1"), hypernyms.single().targetSenseId)

        assertTrue(provider.relationsFor(SenseId("s-run-1"), RelationKind.HYPONYM).isEmpty())
    }

    // ---- tolerant JSON handling -------------------------------------------

    @Test
    fun `malformed usage labels json degrades to an empty list`() {
        val dbFile = PackFixtures.writePack(tmp.root, "pack") { db ->
            PackFixtures.insertEntry(db, "e-x", lemma = "xray")
            PackFixtures.insertSense(db, "s-x", "e-x", gloss = "gloss", usageLabels = "not-json{{")
        }
        val sense = openProvider(dbFile).sensesFor(EntryId("e-x")).single()
        assertEquals(emptyList<String>(), sense.usageLabels)
    }

    @Test
    fun `malformed translation provenance json falls back to pack provenance`() {
        val dbFile = PackFixtures.writePack(tmp.root, "pack") { db ->
            PackFixtures.insertEntry(db, "e-x", lemma = "xray")
            PackFixtures.insertSense(db, "s-x", "e-x", gloss = "gloss")
            PackFixtures.insertTranslation(db, "s-x", "tr", "metin", provenance = "{{{broken")
        }
        val translation = openProvider(dbFile).sensesFor(EntryId("e-x")).single().translatedGlosses.single()
        val provenance = translation.provenance as LexicalProvenance.Dataset
        assertEquals("synthetic-source", provenance.sourceId)
    }

    @Test
    fun `short type name provenance json is accepted`() {
        val shortNameJson =
            """{"type":"Dataset","sourceId":"short-name","sourceVersion":"9","licenseId":"CC0-1.0","attribution":"x"}"""
        val dbFile = PackFixtures.writePack(tmp.root, "pack") { db ->
            PackFixtures.insertEntry(db, "e-x", lemma = "xray")
            PackFixtures.insertSense(db, "s-x", "e-x", gloss = "gloss")
            PackFixtures.insertTranslation(db, "s-x", "tr", "metin", provenance = shortNameJson)
        }
        val translation = openProvider(dbFile).sensesFor(EntryId("e-x")).single().translatedGlosses.single()
        val provenance = translation.provenance as LexicalProvenance.Dataset
        assertEquals("short-name", provenance.sourceId)
        assertEquals("9", provenance.sourceVersion)
    }

    @Test
    fun `unknown pos and domain values map to null instead of crashing`() {
        val dbFile = PackFixtures.writePack(tmp.root, "pack") { db ->
            PackFixtures.insertEntry(db, "e-x", lemma = "xray", pos = "XYZZY")
            PackFixtures.insertSense(db, "s-x", "e-x", gloss = "gloss", pos = "ALSO-WEIRD", domain = "ALCHEMISTRY")
            PackFixtures.insertRelation(db, "s-x", kind = "NOT-A-KIND", text = "weird")
        }
        val provider = openProvider(dbFile)
        val sense = provider.sensesFor(EntryId("e-x")).single()
        assertNull(sense.partOfSpeech)
        assertNull(sense.domain)
        // Unknown relation kinds fall back to RELATED_TERM and never crash.
        assertEquals(
            listOf("weird"),
            provider.relationsFor(SenseId("s-x"), RelationKind.RELATED_TERM).map { it.text },
        )
        assertTrue(sense.synonyms.isEmpty())
        assertTrue(sense.antonyms.isEmpty())
    }

    // ---- search ------------------------------------------------------------

    @Test
    fun `search finds entries through the fts index when present`() {
        val dbFile = standardPack()
        val probe = android.database.sqlite.SQLiteDatabase.openDatabase(dbFile.absolutePath, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY)
        val ftsAvailable = PackFixtures.isFtsVirtual(probe)
        probe.close()
        Assume.assumeTrue("SQLite build lacks fts4; covered by the LIKE fallback tests", ftsAvailable)

        val provider = openProvider(dbFile)
        assertEquals(listOf("e-run"), provider.search("run", 10).map { it.id.value })
        // Prefix matching through the quoted-term* sanitizer.
        assertEquals(listOf("e-run"), provider.search("ru", 10).map { it.id.value })
        // Multi-token FTS is an AND over the indexed content.
        assertEquals(listOf("e-bank"), provider.search("bank river", 10).map { it.id.value })
        // Gloss text is searchable.
        assertEquals(listOf("e-run"), provider.search("quickly", 10).map { it.id.value })
    }

    @Test
    fun `search falls back to like matching when no fts table exists`() {
        val provider = openProvider(standardPack(fts = PackFixtures.FtsMode.NONE))
        assertEquals(listOf("e-run"), provider.search("run", 10).map { it.id.value })
        assertEquals(listOf("e-bank"), provider.search("river", 10).map { it.id.value })
        // Contains semantics on the LIKE path.
        assertEquals(listOf("e-run"), provider.search("qui", 10).map { it.id.value })
    }

    @Test
    fun `search treats a non-virtual entries_fts table as absent and uses like`() {
        val dbFile = PackFixtures.writePack(tmp.root, "pack", fts = PackFixtures.FtsMode.PLAIN_TABLE) { db ->
            PackFixtures.insertStandardRows(db)
        }
        val provider = openProvider(dbFile)
        assertEquals(listOf("e-run"), provider.search("run", 10).map { it.id.value })
    }

    @Test
    fun `search is bounded by its limit`() {
        val provider = openProvider(standardPack(fts = PackFixtures.FtsMode.NONE))
        val results = provider.search("a", 1)
        assertEquals(1, results.size)
        assertTrue(provider.search("a", 0).isEmpty())
    }

    @Test
    fun `search with sql injection shaped input neither crashes nor leaks rows`() {
        val provider = openProvider(standardPack(fts = PackFixtures.FtsMode.NONE))
        val injection = "run' OR '1'='1"
        val results = provider.search(injection, 10)
        // Every returned row must be a real entry from the fixture.
        assertTrue(results.all { it.id.value in setOf("e-run", "e-bank") })
        // The entries table must be fully intact afterwards.
        assertEquals(2, provider.search("bank", 10).size + provider.search("run", 10).size)
    }

    @Test
    fun `search with fts injection shaped input is inert data`() {
        val dbFile = standardPack()
        val probe = android.database.sqlite.SQLiteDatabase.openDatabase(dbFile.absolutePath, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY)
        val ftsAvailable = PackFixtures.isFtsVirtual(probe)
        probe.close()
        Assume.assumeTrue("SQLite build lacks fts4; covered by the LIKE fallback tests", ftsAvailable)

        val provider = openProvider(dbFile)
        // Quotes/operators are stripped, so the MATCH expression cannot be hijacked.
        assertTrue(provider.search("run\" OR \"1\"=\"1", 10).isEmpty())
        assertTrue(provider.search("'; DROP TABLE entries; --", 10).isEmpty())
        // Data is still there: the injection did not execute.
        assertEquals(listOf("e-run"), provider.search("run", 10).map { it.id.value })
    }

    @Test
    fun `empty and whitespace-only queries return empty results`() {
        val provider = openProvider(standardPack())
        assertTrue(provider.search("", 10).isEmpty())
        assertTrue(provider.search("   ", 10).isEmpty())
        assertTrue(provider.search("\"\" --", 10).isEmpty())
    }

    @Test
    fun `fts query sanitization quotes terms and strips operator characters`() {
        assertEquals("\"foo*\" \"bar*\"", SqliteDictionaryDataProvider.sanitizeFtsQuery("foo bar"))
        assertEquals("\"foo*\"", SqliteDictionaryDataProvider.sanitizeFtsQuery("foo\""))
        assertEquals("\"run*\"", SqliteDictionaryDataProvider.sanitizeFtsQuery("(run*"))
        assertEquals("", SqliteDictionaryDataProvider.sanitizeFtsQuery("***"))
    }

    @Test
    fun `like metacharacters are escaped not interpreted`() {
        assertEquals("100\\%", SqliteDictionaryDataProvider.escapeLike("100%"))
        assertEquals("a\\_b\\\\c", SqliteDictionaryDataProvider.escapeLike("a_b\\c"))
    }

    // ---- lifecycle --------------------------------------------------------

    @Test
    fun `close is idempotent and queries after close return empty`() {
        val provider = openProvider(standardPack())
        provider.close()
        provider.close()
        assertTrue(provider.entriesFor("run").isEmpty())
        assertTrue(provider.search("run", 10).isEmpty())
        assertTrue(provider.sensesFor(EntryId("e-run")).isEmpty())
    }

    @Test
    fun `pack identity is exposed on the provider`() {
        val provider = openProvider(standardPack())
        assertEquals(testPack().id, provider.pack.id)
        assertEquals("synthetic-source", provider.pack.sourceId)
    }
}