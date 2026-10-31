package com.lexpira.core.annotation.history

import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.model.AnnotationId
import com.lexpira.core.annotation.model.AnnotationPayload
import com.lexpira.core.annotation.model.AnnotationType
import com.lexpira.core.annotation.model.Comment
import com.lexpira.core.annotation.model.CommentDraft
import com.lexpira.core.annotation.model.CommentId
import com.lexpira.core.annotation.model.CommentStatus
import com.lexpira.core.annotation.model.CommentThread
import com.lexpira.core.annotation.model.DocumentTextAnchor
import com.lexpira.core.annotation.model.ExtractionMethod
import com.lexpira.core.annotation.model.Tag
import com.lexpira.core.annotation.model.TagId
import com.lexpira.core.annotation.repository.AnnotationRepository
import com.lexpira.core.annotation.repository.CommentThreadRepository
import com.lexpira.core.annotation.repository.TagRepository
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.document.DocumentId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Undo/redo semantics for annotation commands over in-memory fakes: exactly the
 * reversible operations listed in the Phase 3 spec, including delete-then-undo
 * restoration and the divergent-edit rule (redo cleared on new command).
 */
class AnnotationHistoryTest {

    private val repo = FakeAnnotationRepository()
    private val threads = FakeCommentThreadRepository()
    private val tags = FakeTagRepository()
    private val history = AnnotationHistoryManager(capacity = 3)

    private fun annotation(id: String = "a1", type: AnnotationType = AnnotationType.TEXT_HIGHLIGHT) = Annotation(
        id = AnnotationId(id),
        documentId = DocumentId("doc-1"),
        documentRevision = 0,
        type = type,
        anchors = listOf(
            DocumentTextAnchor(
                id = com.lexpira.core.annotation.model.AnchorId("anchor-$id"),
                documentId = DocumentId("doc-1"),
                documentRevision = 0,
                startPageIndex = 2,
                endPageIndex = 2,
                selectedText = "a quote",
                exactTextHash = "h",
                prefixText = "pre",
                suffixText = "suf",
                startTextOffset = 1,
                endTextOffset = 8,
                pageGeometry = emptyList(),
                extractionMethod = ExtractionMethod.EMBEDDED_PDF_TEXT,
                extractionVersion = 1,
            )
        ),
        authorLocalId = "me",
        colorArgb = 0xFFFFE066,
        opacity = 1f,
        title = null,
        content = "note",
        payload = AnnotationPayload.TextMark(),
        createdAt = 1,
        updatedAt = 1,
        deletedAt = null,
    )

    @Test
    fun `create highlight then undo removes it and redo restores it`() = runTest {
        val created = annotation()
        assertTrue(history.perform(CreateAnnotationCommand(repo, created)).isSuccess)
        assertEquals(1, repo.store.size)

        assertTrue(history.undo())
        assertTrue(repo.store["a1"]!!.isDeleted)
        assertTrue(history.redo())
        assertNull(repo.store["a1"]!!.deletedAt)
    }

    @Test
    fun `delete note then undo restores anchors and does not touch other data`() = runTest {
        val target = annotation("a1")
        val other = annotation("a2", AnnotationType.MARGIN_NOTE)
        repo.store["a1"] = target
        repo.store["a2"] = other

        assertTrue(history.perform(DeleteAnnotationCommand(repo, target)).isSuccess)
        assertTrue(repo.store["a1"]!!.isDeleted)
        assertEquals(1, repo.store["a1"]!!.anchors.size)

        assertTrue(history.undo())
        assertNull(repo.store["a1"]!!.deletedAt)
        assertEquals(1, repo.store["a1"]!!.anchors.size)
        assertNull(repo.store["a2"]!!.deletedAt)
    }

    @Test
    fun `change highlight color is reversible`() = runTest {
        val before = annotation()
        val after = before.copy(colorArgb = 0xFF66B2FF)
        repo.store["a1"] = before

        assertTrue(history.perform(ChangeHighlightColorCommand(repo, before, after)).isSuccess)
        assertEquals(0xFF66B2FF, repo.store["a1"]!!.colorArgb)

        assertTrue(history.undo())
        assertEquals(0xFFFFE066, repo.store["a1"]!!.colorArgb)
    }

    @Test
    fun `reanchor is reversible and preserves annotation identity`() = runTest {
        val before = annotation().anchors
        val after = before.map { it.copy(selectedText = "new quote", startTextOffset = 10, endTextOffset = 19) }
        repo.store["a1"] = annotation()

        assertTrue(history.perform(MoveOrReanchorNoteCommand(repo, AnnotationId("a1"), before, after)).isSuccess)
        assertEquals("new quote", repo.store["a1"]!!.anchors.single().selectedText)

        assertTrue(history.undo())
        assertEquals("a quote", repo.store["a1"]!!.anchors.single().selectedText)
        assertEquals(AnnotationId("a1"), repo.store["a1"]!!.id)
    }

    @Test
    fun `attach and detach tag are reversible`() = runTest {
        tags.tags["t1"] = Tag(TagId("t1"), "Learning", "learning", null, 1)
        repo.store["a1"] = annotation()

        assertTrue(history.perform(AttachTagCommand(tags, AnnotationId("a1"), TagId("t1"))).isSuccess)
        assertTrue(tags.assignments["a1"]!!.contains("t1"))
        assertTrue(history.undo())
        assertTrue(tags.assignments["a1"]!!.isEmpty())

        tags.assignments["a1"] = mutableSetOf("t1")
        assertTrue(history.perform(DetachTagCommand(tags, AnnotationId("a1"), TagId("t1"))).isSuccess)
        assertTrue(tags.assignments["a1"]!!.isEmpty())
        assertTrue(history.undo())
        assertTrue(tags.assignments["a1"]!!.contains("t1"))
    }

    @Test
    fun `create comment then undo soft-deletes every comment`() = runTest {
        repo.store["a1"] = annotation("a1", AnnotationType.PARAGRAPH_COMMENT)
        val command = CreateCommentCommand(
            threads, AnnotationId("a1"),
            CommentDraft("Interesting", 5), deletedAt = 6,
        )
        assertTrue(history.perform(command).isSuccess)
        assertEquals(1, threads.comments.size)

        assertTrue(history.undo())
        assertTrue(threads.comments.values.all { it.status == CommentStatus.DELETED })
    }

    @Test
    fun `edit comment is reversible`() = runTest {
        threads.comments["c1"] = Comment(CommentId("c1"), com.lexpira.core.annotation.model.ThreadId("th1"), null, "v1", CommentStatus.ACTIVE, 1, 1)
        threads.threadList["th1"] = "a1"
        assertTrue(history.perform(EditCommentCommand(threads, CommentId("c1"), "v1", "v2", 2)).isSuccess)
        assertEquals("v2", threads.comments["c1"]!!.body)
        assertTrue(history.undo())
        assertEquals("v1", threads.comments["c1"]!!.body)
    }

    @Test
    fun `delete comment undo reactivates the comment`() = runTest {
        threads.comments["c1"] = Comment(CommentId("c1"), com.lexpira.core.annotation.model.ThreadId("th1"), null, "body", CommentStatus.ACTIVE, 1, 1)
        threads.threadList["th1"] = "a1"
        assertTrue(history.perform(DeleteCommentCommand(threads, CommentId("c1"), "body", 9)).isSuccess)
        assertEquals(CommentStatus.DELETED, threads.comments["c1"]!!.status)

        assertTrue(history.undo())
        assertEquals(CommentStatus.ACTIVE, threads.comments["c1"]!!.status)
        assertEquals("body", threads.comments["c1"]!!.body)
    }

    @Test
    fun `failed command never enters history`() = runTest {
        val failing = object : AnnotationCommand {
            override val label = "boom"
            override suspend fun execute(): AppResult<Unit> = AppResult.Err(AppError.Unknown("boom"))
            override suspend fun undo(): AppResult<Unit> = AppResult.Ok(Unit)
        }
        assertTrue(history.perform(failing).isFailure)
        assertFalse(history.canUndo.value)
        assertFalse(history.undo())
    }

    @Test
    fun `divergent edit clears redo`() = runTest {
        repo.store["a1"] = annotation()
        repo.store["a2"] = annotation("a2")
        assertTrue(history.perform(CreateAnnotationCommand(repo, annotation())).isSuccess)
        assertTrue(history.undo())
        assertTrue(history.canRedo.value)

        assertTrue(history.perform(CreateAnnotationCommand(repo, annotation("a2"))).isSuccess)
        assertFalse(history.canRedo.value)
    }

    @Test
    fun `history is bounded and oldest entries drop`() = runTest {
        repeat(5) { i ->
            assertTrue(history.perform(CreateAnnotationCommand(repo, annotation("a$i"))).isSuccess)
        }
        // Capacity 3: only the newest 3 commands are undoable (a2, a3, a4).
        repeat(3) { assertTrue(history.undo()) }
        assertFalse(history.undo())
    }
}

// ---- in-memory fakes -------------------------------------------------------

private class FakeAnnotationRepository : AnnotationRepository {
    val store = mutableMapOf<String, Annotation>()

    override suspend fun upsert(annotation: Annotation): AppResult<Annotation> {
        store[annotation.id.value] = annotation
        return AppResult.Ok(annotation)
    }

    override suspend fun get(id: AnnotationId): AppResult<Annotation?> = AppResult.Ok(store[id.value])

    override suspend fun softDelete(id: AnnotationId): AppResult<Unit> {
        val current = store[id.value] ?: return AppResult.Err(AppError.NotFound("missing"))
        store[id.value] = current.copy(deletedAt = 99)
        return AppResult.Ok(Unit)
    }

    override suspend fun forDocument(documentId: DocumentId, includeDeleted: Boolean): List<Annotation> =
        store.values.filter { it.documentId == documentId && (includeDeleted || !it.isDeleted) }

    override suspend fun forDocumentPage(documentId: DocumentId, pageIndex: Int, includeDeleted: Boolean): List<Annotation> =
        forDocument(documentId, includeDeleted)

    override fun observeDocument(documentId: DocumentId): Flow<List<Annotation>> = flowOf(emptyList())

    override suspend fun replaceAnchors(annotationId: AnnotationId, anchors: List<DocumentTextAnchor>): AppResult<Unit> {
        val current = store[annotationId.value] ?: return AppResult.Err(AppError.NotFound("missing"))
        store[annotationId.value] = current.copy(anchors = anchors)
        return AppResult.Ok(Unit)
    }
}

private class FakeCommentThreadRepository : CommentThreadRepository {
    val comments = mutableMapOf<String, Comment>()
    val threadList = mutableMapOf<String, String>() // threadId -> annotationId

    override suspend fun createThread(annotationId: AnnotationId, draft: CommentDraft): AppResult<CommentThread> {
        val threadId = com.lexpira.core.annotation.model.ThreadId("th${threadList.size + 1}")
        val comment = Comment(CommentId("c${comments.size + 1}"), threadId, null, draft.body, CommentStatus.ACTIVE, draft.createdAt, draft.createdAt)
        threadList[threadId.value] = annotationId.value
        comments[comment.id.value] = comment
        return AppResult.Ok(
            CommentThread(threadId, annotationId, comment.id, listOf(comment), draft.createdAt, draft.createdAt)
        )
    }

    override suspend fun reply(threadId: String, parentCommentId: CommentId, body: String, createdAt: Long): AppResult<Comment> {
        val comment = Comment(CommentId("c${comments.size + 1}"), com.lexpira.core.annotation.model.ThreadId(threadId), parentCommentId, body, CommentStatus.ACTIVE, createdAt, createdAt)
        comments[comment.id.value] = comment
        return AppResult.Ok(comment)
    }

    override suspend fun edit(commentId: CommentId, body: String, updatedAt: Long): AppResult<Comment> {
        val current = comments[commentId.value] ?: return AppResult.Err(AppError.NotFound("missing"))
        // Reactivation semantic: editing a soft-deleted comment restores it.
        val updated = current.copy(body = body, status = CommentStatus.ACTIVE, updatedAt = updatedAt)
        comments[commentId.value] = updated
        return AppResult.Ok(updated)
    }

    override suspend fun delete(commentId: CommentId, deletedAt: Long): AppResult<Unit> {
        val current = comments[commentId.value] ?: return AppResult.Err(AppError.NotFound("missing"))
        comments[commentId.value] = current.copy(status = CommentStatus.DELETED, updatedAt = deletedAt)
        return AppResult.Ok(Unit)
    }

    override suspend fun threadFor(annotationId: AnnotationId): CommentThread? {
        val entry = threadList.entries.firstOrNull { it.value == annotationId.value } ?: return null
        val threadComments = comments.values.filter { it.threadId.value == entry.key }
        val root = threadComments.firstOrNull { it.parentCommentId == null } ?: return null
        return CommentThread(
            com.lexpira.core.annotation.model.ThreadId(entry.key), annotationId, root.id,
            threadComments.sortedBy { it.createdAt }, 1, 1,
        )
    }

    override suspend fun threadsForDocument(documentId: DocumentId): List<CommentThread> = emptyList()

    override fun observeDocument(documentId: DocumentId): Flow<List<CommentThread>> = flowOf(emptyList())
}

private class FakeTagRepository : TagRepository {
    val tags = mutableMapOf<String, Tag>()
    val assignments = mutableMapOf<String, MutableSet<String>>()

    override suspend fun create(name: String, colorArgb: Long?, createdAt: Long): AppResult<Tag> {
        val tag = Tag(TagId("t${tags.size + 1}"), name, name.lowercase(), colorArgb, createdAt)
        tags[tag.id.value] = tag
        return AppResult.Ok(tag)
    }

    override suspend fun rename(tagId: TagId, newName: String): AppResult<Tag> = AppResult.Ok(tags[tagId.value]!!)

    override suspend fun setColor(tagId: TagId, colorArgb: Long?): AppResult<Tag> = AppResult.Ok(tags[tagId.value]!!)

    override suspend fun delete(tagId: TagId): AppResult<Unit> {
        tags.remove(tagId.value)
        return AppResult.Ok(Unit)
    }

    override suspend fun attach(annotationId: AnnotationId, tagId: TagId): AppResult<Unit> {
        assignments.getOrPut(annotationId.value) { mutableSetOf() }.add(tagId.value)
        return AppResult.Ok(Unit)
    }

    override suspend fun detach(annotationId: AnnotationId, tagId: TagId): AppResult<Unit> {
        assignments.getOrPut(annotationId.value) { mutableSetOf() }.remove(tagId.value)
        return AppResult.Ok(Unit)
    }

    override suspend fun tagsFor(annotationId: AnnotationId): List<Tag> =
        assignments[annotationId.value].orEmpty().mapNotNull { tags[it] }

    override suspend fun all(): List<Tag> = tags.values.toList()

    override suspend fun searchByName(prefix: String): List<Tag> = all()

    override fun observeAll(): Flow<List<Tag>> = flowOf(emptyList())
}