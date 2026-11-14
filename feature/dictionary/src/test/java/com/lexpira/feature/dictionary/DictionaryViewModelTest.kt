package com.lexpira.feature.dictionary

import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import com.lexpira.core.annotation.repository.impl.ResearchIndexer
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.dictionary.domain.*
import com.lexpira.core.dictionary.morphology.DefaultWordNormalizer
import com.lexpira.core.dictionary.repository.RoomVocabularyCaptureRepository
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DictionaryViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private lateinit var db: LexpiraDatabase
    private lateinit var vocabulary: RoomVocabularyCaptureRepository
    private val store = ViewModelStore()
    private val provenance = LexicalProvenance.Dataset("fixture", "1", "CC0", "SYNTHETIC TEST DATA")
    private val sense = LexicalSense(SenseId("finance"), EntryId("bank"), PartOfSpeech.NOUN,
        "a financial institution", listOf(TranslatedGloss("tr", "finans kurumu", provenance)),
        null, emptyList(), emptyList(), emptyList(), emptyList(), provenance, "finance")
    private val entry = LexicalEntry(EntryId("bank"), "en", "bank", "bank", "bank",
        null, null, emptyList(), listOf(sense), provenance)
    @Before fun setup() {
        Dispatchers.setMain(dispatcher)
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), LexpiraDatabase::class.java)
            .allowMainThreadQueries().build()
        vocabulary = RoomVocabularyCaptureRepository(db, DefaultWordNormalizer(), ResearchIndexer(db.researchFtsDao(), db.documentDao()))
    }
    @After fun close() { store.clear(); db.close(); Dispatchers.resetMain() }
    private fun result(word: String) = DictionaryLookup(word, word, listOf(word), listOf(entry), false)
    private fun model(lookup: suspend (String) -> AppResult<DictionaryLookup> = { AppResult.ok(result(it)) }): DictionaryViewModel {
        val repository = object : DictionaryRepository {
            override suspend fun lookup(surfaceForm: String, language: String) = lookup(surfaceForm)
            override suspend fun installedPacks() = emptyList<DictionaryPack>()
            override suspend fun search(query: String, language: String, limit: Int) = AppResult.ok(emptyList<LexicalEntry>())
            override suspend fun sensesFor(normalizedLemma: String, language: String) = emptyList<LexicalSense>()
        }
        return DictionaryViewModel(repository, vocabulary, object : TimeProvider { override fun nowMillis() = 123L },
            FakeLanguageTools(), com.lexpira.core.dictionary.language.LanguagePreferences(RuntimeEnvironment.getApplication()))
            .also { store.put("test", it) }
    }
    @Test fun `selected dictionary sense saves once with actual entry language and translation provenance`() = runTest(dispatcher) {
        val vm = model()
        vm.lookup(DictionaryRequest("doc", 3, "Banks", "Banks lend money."), "tr")
        vm.save(entry, sense)
        vm.save(entry, sense)
        vm.state.first { it.saved }
        val saved = vocabulary.all().single()
        assertEquals("Banks lend money.", saved.sourceSentence)
        assertEquals("en", saved.sourceLanguage)
        assertEquals("tr", saved.targetLanguage)
        assertEquals("finans kurumu", saved.contextualMeaning)
        assertEquals(sense.id, saved.selectedSenseId)
        assertEquals(listOf(provenance), saved.providerProvenance)
        assertEquals(3, saved.pageIndex)
    }
    @Test fun `cannot save a sense absent from the displayed lookup`() = runTest(dispatcher) {
        val vm = model()
        vm.lookup(DictionaryRequest("doc", 0, "bank", "bank"))
        vm.save(entry, sense.copy(id = SenseId("unrelated")))
        assertTrue(vocabulary.all().isEmpty())
        assertFalse(vm.state.value.saving)
    }
    @Test fun `late cancelled lookup cannot replace a newer word or reopen a dismissed sheet`() = runTest(dispatcher) {
        val pending = CompletableDeferred<AppResult<DictionaryLookup>>()
        val vm = model { word -> if (word == "old") withContext(NonCancellable) { pending.await() }
            else AppResult.ok(result(word)) }
        vm.lookup(DictionaryRequest("doc", 0, "old", "old"))
        vm.lookup(DictionaryRequest("doc", 0, "new", "new"))
        assertEquals("new", vm.state.value.lookup!!.surfaceForm)
        vm.dismiss()
        pending.complete(AppResult.ok(result("old")))
        assertNull(vm.state.value.request)
        assertNull(vm.state.value.lookup)
    }
}
