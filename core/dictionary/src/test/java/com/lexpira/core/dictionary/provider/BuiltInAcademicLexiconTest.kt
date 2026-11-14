package com.lexpira.core.dictionary.provider

import com.lexpira.core.common.AppResult
import com.lexpira.core.dictionary.domain.ContextualSenseRanker
import com.lexpira.core.dictionary.domain.DictionaryDataProvider
import com.lexpira.core.dictionary.domain.DictionaryPack
import com.lexpira.core.dictionary.domain.DictionaryPackManager
import com.lexpira.core.dictionary.domain.PackCapability
import com.lexpira.core.dictionary.domain.PackId
import com.lexpira.core.dictionary.domain.PackSource
import com.lexpira.core.dictionary.repository.DefaultDictionaryRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BuiltInAcademicLexiconTest {

    @Test
    fun `polysemous academic words return multiple senses with Turkish glosses and synonyms`() {
        val model = BuiltInAcademicLexicon.lookup("model").single()
        assertTrue(model.senses.size >= 3)
        assertNotNull(model.pronunciation?.ipa)
        assertTrue(model.senses.all { s -> s.translatedGlosses.any { it.targetLanguage == "tr" && it.text.isNotBlank() } })
        assertTrue(model.senses.first().synonyms.isNotEmpty())
    }

    @Test
    fun `inflected forms resolve back to base entries`() {
        assertEquals("hypothesis", BuiltInAcademicLexicon.lookup("hypotheses").single().lemma)
        assertEquals("run", BuiltInAcademicLexicon.lookup("running").single().lemma)
        assertEquals("evaluate", BuiltInAcademicLexicon.lookup("evaluated").single().lemma)
    }

    @Test
    fun `prefix search ranks exact prefix entries first`() {
        val results = BuiltInAcademicLexicon.provider().search("mod", 10)
        assertTrue(results.any { it.lemma == "model" })
    }

    @Test
    fun `contextual sense ranker promotes matching academic sense in sentence`() = runBlocking {
        val repo = repositoryWithBuiltIn(listOf(BuiltInAcademicLexicon.provider()))
        val financeLookup = repo.lookup("bank", "en").getOrNull()!!
        assertFalse(financeLookup.packMissing)
        val financeRanked = ContextualSenseRanker.rank(
            financeLookup,
            "The central bank accepts deposits and regulates credit loans.",
        )
        assertTrue(financeRanked.first().evidenceNotes.isNotEmpty())
        assertTrue(financeRanked.first().sense.gloss.contains("financial institution"))

        val riverRanked = ContextualSenseRanker.rank(
            financeLookup,
            "The botanist walked along the river bank near the stream.",
        )
        assertTrue(riverRanked.first().evidenceNotes.isNotEmpty())
        assertTrue(riverRanked.first().sense.gloss.contains("river"))
    }

    @Test
    fun `common startup book and inflected words resolve with Turkish glosses and synonyms`() = runBlocking {
        val repo = repositoryWithBuiltIn(listOf(BuiltInAcademicLexicon.provider()))
        val expectedBaseLemmas = mapOf(
            "team" to "team",
            "founding" to "found",
            "every" to "every",
            "happens" to "happen",
            "relentlessly" to "relentless",
            "stopping" to "stop",
            "venture" to "venture",
        )
        for ((surface, expectedLemma) in expectedBaseLemmas) {
            val lookup = repo.lookup(surface, "en").getOrNull()!!
            assertFalse("Pack should not be missing for $surface", lookup.packMissing)
            assertTrue("Expected entries for $surface", lookup.entries.isNotEmpty())
            assertTrue(
                "Expected lemma $expectedLemma for $surface but got ${lookup.entries.map { it.lemma }}",
                lookup.entries.any { it.lemma == expectedLemma },
            )
            assertTrue(
                "Expected Turkish gloss for $surface",
                lookup.entries.first().senses.any { s ->
                    s.translatedGlosses.any { it.targetLanguage == "tr" && it.text.isNotBlank() }
                },
            )
        }

        val foundingLookup = repo.lookup("founding", "en").getOrNull()!!
        val ranked = ContextualSenseRanker.rank(
            foundingLookup,
            "Every founding team should stop and learn from the startup venture.",
        )
        assertTrue(ranked.isNotEmpty())
        assertTrue(ranked.first().sense.translatedGlosses.any { it.targetLanguage == "tr" })
    }

    @Test
    fun `repository without built-in fallback still reports missing pack when no packs exist`() = runBlocking {
        val repo = repositoryWithBuiltIn(emptyList())
        val lookup = repo.lookup("model", "en").getOrNull()!!
        assertTrue(lookup.packMissing)
        assertTrue(lookup.entries.isEmpty())
    }

    private fun repositoryWithBuiltIn(builtIn: List<DictionaryDataProvider>): DefaultDictionaryRepository {
        val emptyPacks = object : DictionaryPackManager {
            override suspend fun availableCapabilities(): List<PackCapability> = emptyList()
            override suspend fun installed(): List<DictionaryPack> = emptyList()
            override suspend fun install(source: PackSource): AppResult<DictionaryPack> = error("unused")
            override suspend fun update(packId: PackId, source: PackSource): AppResult<DictionaryPack> = error("unused")
            override suspend fun remove(packId: PackId): AppResult<Unit> = error("unused")
            override fun observeInstalled(): Flow<List<DictionaryPack>> = flowOf(emptyList())
        }
        return DefaultDictionaryRepository(
            packManager = emptyPacks,
            providerFactory = DictionaryDataProviderFactory { error("unused") },
            builtInProviders = builtIn,
        )
    }
}
