package com.lexpira.feature.annotate.text

import com.lexpira.core.annotation.model.AnchorId
import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.model.AnnotationId
import com.lexpira.core.annotation.model.AnnotationPayload
import com.lexpira.core.annotation.model.AnnotationType
import com.lexpira.core.annotation.model.Comment
import com.lexpira.core.annotation.model.CommentDraft
import com.lexpira.core.annotation.model.CommentId
import com.lexpira.core.annotation.model.CommentThread
import com.lexpira.core.annotation.model.DocumentTextAnchor
import com.lexpira.core.annotation.model.ExtractionMethod
import com.lexpira.core.annotation.model.HighlightSemantic
import com.lexpira.core.annotation.model.PageGeometry
import com.lexpira.core.annotation.model.Tag
import com.lexpira.core.annotation.model.TagId
import com.lexpira.core.annotation.model.TextQuad
import com.lexpira.core.annotation.repository.AnnotationRepository
import com.lexpira.core.annotation.repository.CommentThreadRepository
import com.lexpira.core.annotation.repository.TagRepository
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.document.DocumentId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TextAnnotationViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class FakeAnnotationRepository : AnnotationRepository {
        private val items = MutableStateFlow<LinkedHashMap<String, Annotation>>(linkedMapOf())
        var failNextUpsert: Boolean = false

        val stored: List<Annotation>
            get() = items.value.values.toList()

        override suspend fun upsert(annotation: Annotation): AppResult<Annotation> {
            if (failNextUpsert) {
                failNextUpsert = false
                return AppResult.Err(AppError.Unknown("Disk write error"))
            }
            val next = LinkedHashMap(items.value)
            next[annotation.id.value] = annotation
            items.value = next
            return AppResult.Ok(annotation)
        }

        override suspend fun get(id: AnnotationId): AppResult<Annotation?> =
            AppResult.Ok(items.value[id.value])

        override suspend fun softDelete(id: AnnotationId): AppResult<Unit> {
            val existing = items.value[id.value] ?: return AppResult.Ok(Unit)
            val next = LinkedHashMap(items.value)
            next[id.value] = existing.copy(deletedAt = 1L)
            items.value = next
            return AppResult.Ok(Unit)
        }

        override suspend fun forDocument(documentId: DocumentId, includeDeleted: Boolean): List<Annotation> =
            items.value.values.filter {
                it.documentId == documentId && (includeDeleted || it.deletedAt == null)
            }

        override suspend fun forDocumentPage(
            documentId: DocumentId,
            pageIndex: Int,
            includeDeleted: Boolean,
        ): List<Annotation> = forDocument(documentId, includeDeleted).filter { ann ->
            ann.anchors.any { it.startPageIndex <= pageIndex && it.endPageIndex >= pageIndex }
        }

        override fun observeDocument(documentId: DocumentId): Flow<List<Annotation>> =
            items.map { map ->
                map.values.filter { it.documentId == documentId && it.deletedAt == null }
            }

        override suspend fun replaceAnchors(
            annotationId: AnnotationId,
            anchors: List<DocumentTextAnchor>,
        ): AppResult<Unit> = AppResult.Ok(Unit)
    }

    private class FakeThreadRepository : CommentThreadRepository {
        override suspend fun createThread(annotationId: AnnotationId, draft: CommentDraft): AppResult<CommentThread> =
            AppResult.Err(AppError.Unknown("unused"))

        override suspend fun reply(
            threadId: String,
            parentCommentId: CommentId,
            body: String,
            createdAt: Long,
        ): AppResult<Comment> = AppResult.Err(AppError.Unknown("unused"))

        override suspend fun edit(commentId: CommentId, body: String, updatedAt: Long): AppResult<Comment> =
            AppResult.Err(AppError.Unknown("unused"))

        override suspend fun delete(commentId: CommentId, deletedAt: Long): AppResult<Unit> = AppResult.Ok(Unit)
        override suspend fun threadFor(annotationId: AnnotationId): CommentThread? = null
        override suspend fun threadsForDocument(documentId: DocumentId): List<CommentThread> = emptyList()
        override fun observeDocument(documentId: DocumentId): Flow<List<CommentThread>> = flowOf(emptyList())
    }

    private class FakeTagRepository : TagRepository {
        override suspend fun create(name: String, colorArgb: Long?, createdAt: Long): AppResult<Tag> =
            AppResult.Err(AppError.Unknown("unused"))

        override suspend fun rename(tagId: TagId, newName: String): AppResult<Tag> =
            AppResult.Err(AppError.Unknown("unused"))

        override suspend fun setColor(tagId: TagId, colorArgb: Long?): AppResult<Tag> = AppResult.Ok(
            Tag(tagId, "tag", "tag", colorArgb, 0L),
        )

        override suspend fun delete(tagId: TagId): AppResult<Unit> = AppResult.Ok(Unit)
        override suspend fun attach(annotationId: AnnotationId, tagId: TagId): AppResult<Unit> = AppResult.Ok(Unit)
        override suspend fun detach(annotationId: AnnotationId, tagId: TagId): AppResult<Unit> = AppResult.Ok(Unit)
        override suspend fun tagsFor(annotationId: AnnotationId): List<Tag> = emptyList()
        override suspend fun all(): List<Tag> = emptyList()
        override suspend fun searchByName(prefix: String): List<Tag> = emptyList()
        override fun observeAll(): Flow<List<Tag>> = flowOf(emptyList())
    }

    private fun sampleAnchor(id: String = "orig-anchor", docId: String = "doc-1", pageIndex: Int = 4): DocumentTextAnchor =
        DocumentTextAnchor(
            id = AnchorId(id),
            documentId = DocumentId(docId),
            documentRevision = 0,
            startPageIndex = pageIndex,
            endPageIndex = pageIndex,
            selectedText = "In business, a 'lean' enterprise is sustainable efficiency in action.",
            exactTextHash = "hash-1",
            prefixText = "",
            suffixText = "",
            startTextOffset = 0,
            endTextOffset = 65,
            pageGeometry = listOf(PageGeometry(pageIndex, listOf(TextQuad(10f, 20f, 110f, 40f)))),
            extractionMethod = ExtractionMethod.USER_SELECTED_REGION,
            extractionVersion = 1,
            createdAt = 1000L,
            updatedAt = 1000L,
        )

    private fun createViewModel(repo: FakeAnnotationRepository): TextAnnotationViewModel =
        TextAnnotationViewModel(
            annotationRepository = repo,
            commentThreadRepository = FakeThreadRepository(),
            tagRepository = FakeTagRepository(),
            timeProvider = object : TimeProvider {
                override fun nowMillis(): Long = 5000L
            },
        )

    @Test
    fun `saveResearchNote persists RESEARCH_REFERENCE even when selection was cleared before saving`() = runTest {
        val repo = FakeAnnotationRepository()
        val vm = createViewModel(repo)
        vm.onDocumentOpened("doc-1")
        advanceUntilIdle()

        val capturedAnchor = sampleAnchor(id = "captured-anchor-1", pageIndex = 4)
        vm.clearSelection()
        assertNull(vm.uiState.value.selection)

        var callbackResult: Boolean? = null
        vm.saveResearchNote(
            body = "Lean describes efficiency by minimizing waste.",
            title = "AI explanation: lean",
            anchor = capturedAnchor,
            fallbackQuote = "lean",
            fallbackPageIndex = 4,
            isAiGenerated = true,
            aiProvenance = "EVREN · qwen3-vl-30b-a3b",
            onResult = { callbackResult = it },
        )
        advanceUntilIdle()

        assertEquals(true, callbackResult)
        assertEquals("Research note saved", vm.uiState.value.message)
        assertEquals(1, repo.stored.size)
        val saved = repo.stored.single()
        assertEquals(AnnotationType.RESEARCH_REFERENCE, saved.type)
        assertTrue(saved.type.isNoteBearing)
        assertEquals("AI explanation: lean", saved.title)
        assertEquals("Lean describes efficiency by minimizing waste.", saved.content)
        val payload = saved.payload as AnnotationPayload.ResearchNote
        assertTrue(payload.isAiGenerated)
        assertEquals("EVREN · qwen3-vl-30b-a3b", payload.aiProvenance)
        assertEquals(1, saved.anchors.size)
        assertNotEquals(capturedAnchor.id, saved.anchors.single().id)
        assertEquals(capturedAnchor.selectedText, saved.anchors.single().selectedText)
        assertEquals(4, saved.anchors.single().startPageIndex)
    }

    @Test
    fun `saveResearchNote builds fallback quote anchor when both selection and explicit anchor are absent`() = runTest {
        val repo = FakeAnnotationRepository()
        val vm = createViewModel(repo)
        vm.onDocumentOpened("doc-1")
        advanceUntilIdle()

        var callbackResult: Boolean? = null
        vm.saveResearchNote(
            body = "Hover explanation without geometry bounds",
            title = "AI explanation: sustainable",
            anchor = null,
            fallbackQuote = "sustainable",
            fallbackPageIndex = 4,
            isAiGenerated = true,
            aiProvenance = "EVREN · qwen3",
            onResult = { callbackResult = it },
        )
        advanceUntilIdle()

        assertEquals(true, callbackResult)
        val saved = repo.stored.single()
        assertEquals(1, saved.anchors.size)
        val builtAnchor = saved.anchors.single()
        assertEquals("sustainable", builtAnchor.selectedText)
        assertEquals(4, builtAnchor.startPageIndex)
        assertEquals(4, builtAnchor.endPageIndex)
    }

    @Test
    fun `saveResearchNote assigns distinct AnchorIds across repeated saves using the same captured anchor`() = runTest {
        val repo = FakeAnnotationRepository()
        val vm = createViewModel(repo)
        vm.onDocumentOpened("doc-1")
        advanceUntilIdle()

        val sharedAnchor = sampleAnchor(id = "shared-anchor")
        vm.saveResearchNote(body = "First note", title = "Note 1", anchor = sharedAnchor)
        vm.saveResearchNote(body = "Second note", title = "Note 2", anchor = sharedAnchor)
        advanceUntilIdle()

        assertEquals(2, repo.stored.size)
        val anchorIds = repo.stored.map { it.anchors.single().id.value }.toSet()
        assertEquals(2, anchorIds.size)
    }

    @Test
    fun `saveResearchNote reports failure when document is unloaded or repository write fails`() = runTest {
        val repo = FakeAnnotationRepository()
        val vm = createViewModel(repo)

        var unloadedResult: Boolean? = null
        vm.saveResearchNote(
            body = "Should not drop silently",
            title = "Test",
            fallbackQuote = "quote",
            onResult = { unloadedResult = it },
        )
        assertEquals(false, unloadedResult)
        assertTrue(vm.uiState.value.message?.contains("Could not save") == true)

        vm.onDocumentOpened("doc-1")
        advanceUntilIdle()
        repo.failNextUpsert = true

        var failedResult: Boolean? = null
        vm.saveResearchNote(
            body = "Write failure case",
            title = "Test",
            fallbackQuote = "quote",
            onResult = { failedResult = it },
        )
        advanceUntilIdle()
        assertEquals(false, failedResult)
        assertTrue(vm.uiState.value.message?.contains("Disk write error") == true)
        assertTrue(repo.stored.isEmpty())
    }

    @Test
    fun `research note uses dedicated highlight color while vocabulary captures remain unmarked`() = runTest {
        val repo = FakeAnnotationRepository()
        val vm = createViewModel(repo)
        vm.onDocumentOpened("doc-1")
        advanceUntilIdle()

        val anchor = sampleAnchor(id = "a-rn", pageIndex = 4)
        vm.saveResearchNote(
            body = "Paragraph note",
            title = "Note",
            anchor = anchor,
            isAiGenerated = true,
            aiProvenance = "EVREN",
        )
        val vocabCapture = Annotation(
            id = AnnotationId("ann-vocab"),
            documentId = DocumentId("doc-1"),
            documentRevision = 0,
            type = AnnotationType.RESEARCH_REFERENCE,
            anchors = listOf(anchor.copy(id = AnchorId("a-vocab"))),
            authorLocalId = TextAnnotationViewModel.LOCAL_AUTHOR,
            colorArgb = 0xFF7ED98C,
            opacity = 1f,
            title = "lean",
            content = null,
            payload = AnnotationPayload.None(),
            createdAt = 2000L,
            updatedAt = 2000L,
            deletedAt = null,
        )
        repo.upsert(vocabCapture)
        advanceUntilIdle()

        val savedNote = repo.stored.first { it.id.value != "ann-vocab" }
        assertEquals(TextAnnotationViewModel.RESEARCH_NOTE_COLOR_ARGB, savedNote.colorArgb)
        assertTrue(savedNote.hasVisibleTextMark())
        assertFalse(vocabCapture.hasVisibleTextMark())

        val pageMarks = vm.uiState.value.marksForPage(4)
        assertEquals(listOf(savedNote.id), pageMarks.map { it.id })
    }

    @Test
    fun `removeMarks deletes text highlight, preserves research note record, and undo restores both`() = runTest {
        val repo = FakeAnnotationRepository()
        val vm = createViewModel(repo)
        vm.onDocumentOpened("doc-1")
        advanceUntilIdle()

        val baseAnchor = sampleAnchor(id = "base", pageIndex = 2)
        val highlight = Annotation(
            id = AnnotationId("ann-hl"),
            documentId = DocumentId("doc-1"),
            documentRevision = 0,
            type = AnnotationType.TEXT_HIGHLIGHT,
            anchors = listOf(baseAnchor.copy(id = AnchorId("a-hl"))),
            authorLocalId = TextAnnotationViewModel.LOCAL_AUTHOR,
            colorArgb = HighlightSemantic.IMPORTANT.defaultArgb,
            opacity = 1f,
            title = null,
            content = null,
            payload = AnnotationPayload.TextMark(HighlightSemantic.IMPORTANT),
            createdAt = 100L,
            updatedAt = 100L,
            deletedAt = null,
        )
        val researchNote = Annotation(
            id = AnnotationId("ann-rn"),
            documentId = DocumentId("doc-1"),
            documentRevision = 0,
            type = AnnotationType.RESEARCH_REFERENCE,
            anchors = listOf(baseAnchor.copy(id = AnchorId("a-rn"))),
            authorLocalId = TextAnnotationViewModel.LOCAL_AUTHOR,
            colorArgb = TextAnnotationViewModel.RESEARCH_NOTE_COLOR_ARGB,
            opacity = 1f,
            title = "Research note",
            content = "Important finding",
            payload = AnnotationPayload.ResearchNote(isAiGenerated = true),
            createdAt = 200L,
            updatedAt = 200L,
            deletedAt = null,
        )
        repo.upsert(highlight)
        repo.upsert(researchNote)
        advanceUntilIdle()

        val hits = findMarksAtPoint(vm.uiState.value.annotations, pageIndex = 2, pdfX = 50f, pdfY = 30f)
        assertEquals(listOf(researchNote.id, highlight.id), hits.map { it.id })

        vm.removeMarks(hits)
        advanceUntilIdle()

        assertTrue(vm.uiState.value.marksForPage(2).isEmpty())
        assertTrue(repo.forDocument(DocumentId("doc-1")).none { it.id == highlight.id })
        val keptNote = repo.forDocument(DocumentId("doc-1")).single { it.id == researchNote.id }
        assertNull(keptNote.deletedAt)
        assertEquals(0L, keptNote.colorArgb)
        assertFalse(keptNote.hasVisibleTextMark())

        vm.undo()
        advanceUntilIdle()
        val restoredMarks = vm.uiState.value.marksForPage(2).map { it.id }.toSet()
        assertEquals(setOf(highlight.id, researchNote.id), restoredMarks)
    }

    @Test
    fun `changeHighlightSemantic updates mark color with undo and selection overlap ignores adjacent lines`() = runTest {
        val repo = FakeAnnotationRepository()
        val vm = createViewModel(repo)
        vm.onDocumentOpened("doc-1")
        advanceUntilIdle()

        val line1Anchor = sampleAnchor(id = "a-l1", pageIndex = 1).copy(
            pageGeometry = listOf(PageGeometry(1, listOf(TextQuad(10f, 100f, 150f, 120f)))),
        )
        val highlight = Annotation(
            id = AnnotationId("ann-hl-1"),
            documentId = DocumentId("doc-1"),
            documentRevision = 0,
            type = AnnotationType.TEXT_HIGHLIGHT,
            anchors = listOf(line1Anchor),
            authorLocalId = TextAnnotationViewModel.LOCAL_AUTHOR,
            colorArgb = HighlightSemantic.IMPORTANT.defaultArgb,
            opacity = 1f,
            title = null,
            content = null,
            payload = AnnotationPayload.TextMark(HighlightSemantic.IMPORTANT),
            createdAt = 100L,
            updatedAt = 100L,
            deletedAt = null,
        )
        repo.upsert(highlight)
        advanceUntilIdle()

        val adjacentLineSelection = TextAnnotationViewModel.SelectionSnapshot(
            text = "Next line text",
            regions = listOf(
                TextAnnotationViewModel.SelectionRegion(
                    pageIndex = 1,
                    quads = listOf(TextQuad(10f, 120f, 150f, 140f)),
                ),
            ),
            anchor = null,
        )
        assertTrue(findMarksOverlappingSelection(vm.uiState.value.annotations, adjacentLineSelection).isEmpty())

        val overlappingSelection = TextAnnotationViewModel.SelectionSnapshot(
            text = "lean enterprise",
            regions = listOf(
                TextAnnotationViewModel.SelectionRegion(
                    pageIndex = 1,
                    quads = listOf(TextQuad(20f, 102f, 90f, 118f)),
                ),
            ),
            anchor = null,
        )
        assertEquals(
            listOf(highlight.id),
            findMarksOverlappingSelection(vm.uiState.value.annotations, overlappingSelection).map { it.id },
        )

        vm.changeHighlightSemantic(highlight, HighlightSemantic.DEFINITION)
        advanceUntilIdle()
        val updated = repo.get(highlight.id).getOrNull()!!
        assertEquals(HighlightSemantic.DEFINITION.defaultArgb, updated.colorArgb)
        assertEquals(
            HighlightSemantic.DEFINITION,
            (updated.payload as AnnotationPayload.TextMark).semantic,
        )

        vm.undo()
        advanceUntilIdle()
        val reverted = repo.get(highlight.id).getOrNull()!!
        assertEquals(HighlightSemantic.IMPORTANT.defaultArgb, reverted.colorArgb)
    }
}
