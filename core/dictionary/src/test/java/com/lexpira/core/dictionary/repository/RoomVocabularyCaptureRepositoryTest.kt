package com.lexpira.core.dictionary.repository

import androidx.room.Room
import com.lexpira.core.annotation.anchor.AnchorBuilder
import com.lexpira.core.annotation.anchor.SelectedPageSegment
import com.lexpira.core.annotation.model.ExtractionMethod
import com.lexpira.core.annotation.repository.impl.ResearchIndexer
import com.lexpira.core.common.AppResult
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.DocumentEntity
import com.lexpira.core.dictionary.domain.*
import com.lexpira.core.dictionary.morphology.DefaultWordNormalizer
import com.lexpira.core.document.DocumentId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RoomVocabularyCaptureRepositoryTest {
    private lateinit var db: LexpiraDatabase
    private lateinit var repository: RoomVocabularyCaptureRepository
    @Before fun setup() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), LexpiraDatabase::class.java)
            .allowMainThreadQueries().build()
        repository = RoomVocabularyCaptureRepository(db, DefaultWordNormalizer(), ResearchIndexer(db.researchFtsDao(), db.documentDao()))
        db.documentDao().upsert(DocumentEntity("doc", "Paper", "content://paper", "COPIED", "paper.pdf",
            10, 5, "application/pdf", "hash", 0, 1, 1))
    }
    @After fun close() = db.close()
    private fun capture(id: String = "one") = VocabularyCapture(
        id, "Banks", "bank", "en", "tr", SenseId("finance"), "finans kurumu",
        "Banks lend money.", null, "doc", 0, 0, null,
        listOf("river bank"), listOf("lender"), Pronunciation("bæŋk"),
        listOf(LexicalProvenance.Dataset("fixture", "1", "CC0", "Synthetic test data")), 100,
    )
    private fun anchor(document: String = "doc") = AnchorBuilder({ "selection" }, { 100 }).build(
        DocumentId(document), 0,
        listOf(SelectedPageSegment(0, "Banks lend money.", 0, 5, listOf(com.lexpira.core.annotation.model.TextQuad(10f, 20f, 40f, 30f)), "", " lend money.")),
        ExtractionMethod.USER_SELECTED_REGION,
    )

    @Test fun `capture survives a repository recreation with its provenance and source intact`() = runBlocking {
        val word = capture()
        assertTrue(repository.save(word) is AppResult.Ok)
        val reopened = RoomVocabularyCaptureRepository(db, DefaultWordNormalizer(), ResearchIndexer(db.researchFtsDao(), db.documentDao()))
        assertEquals(word, reopened.all().single())
        assertEquals(listOf(word), reopened.observeAll().first())
        assertEquals(listOf(word), reopened.forDocument("doc"))
    }
    @Test fun `two occurrences of a lemma survive and duplicate ids cannot replace them`() = runBlocking {
        repository.save(capture("one"))
        repository.save(capture("two").copy(sourceSentence = "A different sentence."))
        assertTrue(repository.save(capture("one").copy(contextualMeaning = "replacement")) is AppResult.Err)
        assertEquals(2, repository.forLemma("BANK").size)
        assertEquals("finans kurumu", repository.all().first { it.id == "one" }.contextualMeaning)
    }
    @Test fun `anchor and research reference are stored and searchable atomically`() = runBlocking {
        val saved = repository.saveWithAnchor(capture(), anchor()).getOrNull()!!
        val stored = db.annotationDao().anchorById(saved.documentAnchorId!!)!!
        assertEquals("Banks", stored.selectedText)
        assertEquals("doc", stored.documentId)
        assertNotNull(db.annotationDao().byId(stored.annotationId))
        assertEquals(1, db.researchFtsDao().matchAnnotationIds("Banks", 10).size)
        assertTrue(repository.saveWithAnchor(capture(), anchor().copy(selectedText = "changed")) is AppResult.Err)
        assertEquals("Banks", db.annotationDao().anchorById(saved.documentAnchorId!!)!!.selectedText)
    }
    @Test fun `failed source reference rolls back vocabulary insert`() = runBlocking {
        val result = repository.saveWithAnchor(capture().copy(documentId = "missing"), anchor("missing"))
        assertTrue(result is AppResult.Err)
        assertTrue(repository.all().isEmpty())
        assertTrue(db.annotationDao().anchorsForDocument("missing").isEmpty())
    }
    @Test fun `dangling anchor ids are rejected and deleting a word retains its research note`() = runBlocking {
        assertTrue(repository.save(capture().copy(documentAnchorId = "missing")) is AppResult.Err)
        val saved = repository.saveWithAnchor(capture(), anchor()).getOrNull()!!
        repository.delete(saved.id)
        assertTrue(repository.observeAll().first().isEmpty())
        assertNotNull(db.annotationDao().anchorById(saved.documentAnchorId!!))
    }
    @Test fun `Turkish lemma lookup respects dotted and dotless i`() = runBlocking {
        repository.save(capture().copy(lemma = "IŞIK", sourceLanguage = "tr"))
        assertEquals(1, repository.forLemma("ışık").size)
        assertTrue(repository.forLemma("işik").isEmpty())
    }
    private fun resolver(): VocabularySourceResolver {
        val indexer = ResearchIndexer(db.researchFtsDao(), db.documentDao())
        val annotations = com.lexpira.core.annotation.repository.impl.DefaultAnnotationRepository(db, db.annotationDao(), db.tagDao(), indexer)
        return VocabularySourceResolver(db, annotations, DefaultWordNormalizer(), object : com.lexpira.core.common.TimeProvider { override fun nowMillis() = 200L })
    }
    @Test fun `saved source resolves original geometry and changed text requests repair`() = runBlocking {
        repository.saveWithAnchor(capture(), anchor())
        val exact = resolver().resolve("one", "doc", 5,
            com.lexpira.core.dictionary.extraction.FakeTextSelectionProvider(mapOf(0 to "Banks lend money.")))!!
        assertFalse(exact.needsRepair); assertEquals(20f, exact.quad!!.top)
        val changed = resolver().resolve("one", "doc", 5,
            com.lexpira.core.dictionary.extraction.FakeTextSelectionProvider(mapOf(0 to "The page was replaced.")))!!
        assertTrue(changed.needsRepair); assertNull(changed.quad)
    }
    @Test fun `reanchoring verifies original word and keeps an audit history`() = runBlocking {
        val saved = repository.saveWithAnchor(capture(), anchor()).getOrNull()!!
        assertTrue(runCatching { resolver().reanchor("one", anchor().copy(selectedText = "Wrong")) }.isFailure)
        resolver().reanchor("one", anchor().copy(startPageIndex = 1, endPageIndex = 1))
        assertEquals(1, repository.all().single().pageIndex)
        assertEquals(1, db.annotationDao().historyFor(saved.documentAnchorId!!).size)
    }
    @Test fun `study grades survive recreation and cannot be recorded twice before due`() = runBlocking {
        repository.save(capture())
        val time = object : com.lexpira.core.common.TimeProvider { override fun nowMillis() = 1000L }
        val study = com.lexpira.core.dictionary.study.VocabularyStudyRepository(db, time)
        study.grade("one", com.lexpira.core.dictionary.study.RecallGrade.GOOD)
        assertTrue(runCatching { study.grade("one", com.lexpira.core.dictionary.study.RecallGrade.GOOD) }.isFailure)
        val reopened = com.lexpira.core.dictionary.study.VocabularyStudyRepository(db, time)
        assertEquals(1, reopened.observeStates().first().single().intervalDays)
        repository.delete("one")
        assertTrue(reopened.observeStates().first().isEmpty())
    }
}
