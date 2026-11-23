package com.lexpira.feature.research

import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.model.AnnotationId
import com.lexpira.core.annotation.model.AnnotationPayload
import com.lexpira.core.annotation.model.AnnotationType
import com.lexpira.core.annotation.model.CategoryId
import com.lexpira.core.annotation.model.CollectionId
import com.lexpira.core.annotation.model.DocumentTextAnchor
import com.lexpira.core.annotation.model.ExtractionMethod
import com.lexpira.core.annotation.model.NoteCategory
import com.lexpira.core.annotation.model.NoteType
import com.lexpira.core.annotation.model.ResearchFilter
import com.lexpira.core.annotation.model.ResearchSortOrder
import com.lexpira.core.annotation.model.TagId
import com.lexpira.core.annotation.repository.ResearchNotebookRepository
import com.lexpira.core.common.AppResult
import com.lexpira.core.document.DocumentId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fixture builders shared by the reducer tests. */
private fun anchor(page: Int, quote: String) = DocumentTextAnchor(
    id = com.lexpira.core.annotation.model.AnchorId("anchor-$page"),
    documentId = DocumentId("doc"),
    documentRevision = 1,
    startPageIndex = page,
    endPageIndex = page,
    selectedText = quote,
    exactTextHash = "hash",
    prefixText = "",
    suffixText = "",
    startTextOffset = 0,
    endTextOffset = quote.length,
    pageGeometry = emptyList(),
    extractionMethod = ExtractionMethod.USER_SELECTED_REGION,
    extractionVersion = 1,
)

private fun note(
    id: String,
    documentId: String = "doc-1",
    page: Int = 0,
    type: AnnotationType = AnnotationType.RESEARCH_REFERENCE,
    noteType: NoteType = NoteType.GENERAL,
    content: String = "body of $id",
    quote: String = "quote of $id",
    createdAt: Long = 0L,
    updatedAt: Long = 0L,
) = Annotation(
    id = AnnotationId(id),
    documentId = DocumentId(documentId),
    documentRevision = 1,
    type = type,
    anchors = listOf(anchor(page, quote)),
    authorLocalId = "local",
    colorArgb = 0xFF000000,
    opacity = 1f,
    title = NoteTitles.deriveTitle(content),
    content = content,
    payload = AnnotationPayload.ResearchNote(noteType = noteType),
    createdAt = createdAt,
    updatedAt = updatedAt,
    deletedAt = null,
)

/**
 * In-memory [ResearchNotebookRepository] whose `query` applies the reducer's
 * filter + sort rules — the same rules the production repository applies in SQL.
 */
private class FakeResearchNotebookRepository(
    private val notes: List<Annotation>,
    private val tagIdsByAnnotation: Map<String, Set<TagId>> = emptyMap(),
    private val collectionIdsByAnnotation: Map<String, Set<CollectionId>> = emptyMap(),
) : ResearchNotebookRepository {

    override suspend fun query(filter: ResearchFilter, sort: ResearchSortOrder): List<Annotation> {
        val matching = notes.filter {
            NotebookReducer.matchesFilter(
                annotation = it,
                filter = filter,
                tagIds = tagIdsByAnnotation[it.id.value].orEmpty(),
                collectionIds = collectionIdsByAnnotation[it.id.value].orEmpty(),
            )
        }
        val byId = matching.associateBy { it.id.value }
        return NotebookReducer
            .sortRows(matching.map { NotebookReducer.toRow(it, it.documentId?.value ?: "Synthesis", emptyList()) }, sort)
            .mapNotNull { byId[it.annotationId.value] }
    }

    override suspend fun noteTypesInUse(): Set<NoteType> =
        notes.mapNotNull { (it.payload as? AnnotationPayload.ResearchNote)?.noteType }.toSet()

    override suspend fun categories(): List<NoteCategory> = emptyList()

    override suspend fun upsertCategory(category: NoteCategory): AppResult<NoteCategory> =
        AppResult.ok(category)

    override suspend fun deleteCategory(id: CategoryId): AppResult<Unit> = AppResult.ok(Unit)
}

/** Sort/filter reducer tests driven over a fake [ResearchNotebookRepository]. */
class NotebookReducerTest {

    @Test
    fun `filter by note type only keeps matching notes`() {
        val repo = FakeResearchNotebookRepository(
            listOf(
                note("a", noteType = NoteType.QUESTION),
                note("b", noteType = NoteType.INSIGHT),
            ),
        )
        val result = runBlocking {
            repo.query(ResearchFilter(noteTypes = setOf(NoteType.QUESTION)), ResearchSortOrder.BY_DATE_DESC)
        }
        assertEquals(listOf("a"), result.map { it.id.value })
    }

    @Test
    fun `filter by tag uses OR semantics across selected tags`() {
        val repo = FakeResearchNotebookRepository(
            notes = listOf(note("a"), note("b"), note("c")),
            tagIdsByAnnotation = mapOf(
                "a" to setOf(TagId("t1")),
                "b" to setOf(TagId("t2")),
                "c" to setOf(TagId("t3")),
            ),
        )
        val result = runBlocking {
            repo.query(ResearchFilter(tagIds = setOf(TagId("t1"), TagId("t2"))), ResearchSortOrder.BY_DATE_DESC)
        }
        assertEquals(setOf("a", "b"), result.map { it.id.value }.toSet())
    }

    @Test
    fun `filter by collection and document`() {
        val repo = FakeResearchNotebookRepository(
            notes = listOf(
                note("a", documentId = "doc-1"),
                note("b", documentId = "doc-2"),
            ),
            collectionIdsByAnnotation = mapOf("a" to setOf(CollectionId("col-1"))),
        )
        val byCollection = runBlocking {
            repo.query(ResearchFilter(collectionId = CollectionId("col-1")), ResearchSortOrder.BY_DATE_DESC)
        }
        assertEquals(listOf("a"), byCollection.map { it.id.value })

        val byDocument = runBlocking {
            repo.query(ResearchFilter(documentId = DocumentId("doc-2")), ResearchSortOrder.BY_DATE_DESC)
        }
        assertEquals(listOf("b"), byDocument.map { it.id.value })
    }

    @Test
    fun `filter by created date range`() {
        val repo = FakeResearchNotebookRepository(
            listOf(
                note("old", createdAt = 1_000L),
                note("new", createdAt = 9_000L),
            ),
        )
        val result = runBlocking {
            repo.query(ResearchFilter(createdAfter = 5_000L), ResearchSortOrder.BY_DATE_DESC)
        }
        assertEquals(listOf("new"), result.map { it.id.value })
    }

    @Test
    fun `sort by date desc and asc`() {
        val rows = listOf(
            NotebookReducer.toRow(note("a", updatedAt = 10L), "Doc", emptyList()),
            NotebookReducer.toRow(note("b", updatedAt = 30L), "Doc", emptyList()),
            NotebookReducer.toRow(note("c", updatedAt = 20L), "Doc", emptyList()),
        )
        assertEquals(
            listOf("b", "c", "a"),
            NotebookReducer.sortRows(rows, ResearchSortOrder.BY_DATE_DESC).map { it.annotationId.value },
        )
        assertEquals(
            listOf("a", "c", "b"),
            NotebookReducer.sortRows(rows, ResearchSortOrder.BY_DATE_ASC).map { it.annotationId.value },
        )
    }

    @Test
    fun `sort by page orders document then page`() {
        val rows = listOf(
            NotebookReducer.toRow(note("z", documentId = "doc-b", page = 2), "doc-b", emptyList()),
            NotebookReducer.toRow(note("y", documentId = "doc-a", page = 5), "doc-a", emptyList()),
            NotebookReducer.toRow(note("x", documentId = "doc-a", page = 1), "doc-a", emptyList()),
        )
        assertEquals(
            listOf("x", "y", "z"),
            NotebookReducer.sortRows(rows, ResearchSortOrder.BY_PAGE).map { it.annotationId.value },
        )
    }

    @Test
    fun `grouping by document builds sorted sections and flat keeps one`() {
        val rows = NotebookReducer.sortRows(
            listOf(
                NotebookReducer.toRow(note("a", documentId = "doc-2"), "Zeta", emptyList()),
                NotebookReducer.toRow(note("b", documentId = "doc-1"), "Alpha", emptyList()),
            ),
            ResearchSortOrder.BY_DOCUMENT,
        )
        val sections = NotebookReducer.groupRows(rows, NotebookGrouping.BY_DOCUMENT)
        assertEquals(listOf("Alpha", "Zeta"), sections.map { it.title })

        val flat = NotebookReducer.groupRows(rows, NotebookGrouping.FLAT)
        assertEquals(1, flat.size)
        assertEquals(null, flat[0].title)
        assertEquals(2, flat[0].rows.size)
    }

    @Test
    fun `unanswered questions are question notes oldest first`() {
        val rows = listOf(
            NotebookReducer.toRow(note("late", noteType = NoteType.QUESTION, createdAt = 500L), "Doc", emptyList()),
            NotebookReducer.toRow(note("not-a-question", noteType = NoteType.INSIGHT, createdAt = 100L), "Doc", emptyList()),
            NotebookReducer.toRow(note("early", noteType = NoteType.QUESTION, createdAt = 200L), "Doc", emptyList()),
        )
        assertEquals(
            listOf("early", "late"),
            NotebookReducer.unansweredQuestions(rows).map { it.annotationId.value },
        )
    }

    @Test
    fun `row snippet flattens newlines and prefers body over quote`() {
        val row = NotebookReducer.toRow(
            note("a", content = "line1\nline2", quote = "the quote"),
            "Doc",
            emptyList(),
        )
        assertEquals("line1 line2", row.snippet)
        assertEquals(0, row.pageIndex)

        val quoteOnly = NotebookReducer.toRow(
            note("b", content = "  ", quote = "just the quote"),
            "Doc",
            emptyList(),
        )
        assertEquals("just the quote", quoteOnly.snippet)
    }

    @Test
    fun `matchesFilter rejects a note without the required note type payload`() {
        val plain = note("a").copy(payload = AnnotationPayload.None())
        assertFalse(
            NotebookReducer.matchesFilter(plain, ResearchFilter(noteTypes = setOf(NoteType.INSIGHT))),
        )
        assertTrue(
            NotebookReducer.matchesFilter(note("b", noteType = NoteType.INSIGHT), ResearchFilter()),
        )
    }
}