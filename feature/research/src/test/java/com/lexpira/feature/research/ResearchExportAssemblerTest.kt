package com.lexpira.feature.research

import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.model.AnnotationId
import com.lexpira.core.annotation.model.AnnotationPayload
import com.lexpira.core.annotation.model.AnnotationRelation
import com.lexpira.core.annotation.model.AnnotationType
import com.lexpira.core.annotation.model.AnchorId
import com.lexpira.core.annotation.model.Collection
import com.lexpira.core.annotation.model.CollectionId
import com.lexpira.core.annotation.model.Comment
import com.lexpira.core.annotation.model.CommentId
import com.lexpira.core.annotation.model.CommentStatus
import com.lexpira.core.annotation.model.CommentThread
import com.lexpira.core.annotation.model.DocumentTextAnchor
import com.lexpira.core.annotation.model.ExtractionMethod
import com.lexpira.core.annotation.model.NoteType
import com.lexpira.core.annotation.model.PageGeometry
import com.lexpira.core.annotation.model.RefType
import com.lexpira.core.annotation.model.RelationType
import com.lexpira.core.annotation.model.SourceReference
import com.lexpira.core.annotation.model.Tag
import com.lexpira.core.annotation.model.TagId
import com.lexpira.core.annotation.model.TextQuad
import com.lexpira.core.annotation.model.ThreadId
import com.lexpira.core.common.AppResult
import com.lexpira.core.document.DocumentId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unit tests for the deterministic export assembler and the fallback export API. */
class ResearchExportAssemblerTest {

    private fun anchor(id: String, page: Int, quote: String) = DocumentTextAnchor(
        id = AnchorId(id),
        documentId = DocumentId("doc-1"),
        documentRevision = 2,
        startPageIndex = page,
        endPageIndex = page,
        selectedText = quote,
        exactTextHash = AnchorHashing.sha256Hex(quote),
        prefixText = "pre",
        suffixText = "suf",
        startTextOffset = 0,
        endTextOffset = quote.length,
        pageGeometry = listOf(
            PageGeometry(pageIndex = page, quads = listOf(TextQuad(1f, 2f, 3f, 4.5f))),
        ),
        extractionMethod = ExtractionMethod.USER_SELECTED_REGION,
        extractionVersion = 1,
        createdAt = 10L,
        updatedAt = 20L,
    )

    private fun annotation(id: String, page: Int = 0) = Annotation(
        id = AnnotationId(id),
        documentId = DocumentId("doc-1"),
        documentRevision = 2,
        type = AnnotationType.RESEARCH_REFERENCE,
        anchors = listOf(anchor("anchor-$id", page, "quote $id")),
        authorLocalId = "local",
        colorArgb = 0xFF123456,
        opacity = 0.7f,
        title = "Title $id",
        content = "Body of $id",
        payload = AnnotationPayload.ResearchNote(
            noteType = NoteType.INSIGHT,
            categoryId = "cat-1",
            isAiGenerated = false,
            aiProvenance = null,
        ),
        createdAt = 100L,
        updatedAt = 200L,
        deletedAt = null,
    )

    private val thread = CommentThread(
        id = ThreadId("thread-1"),
        annotationId = AnnotationId("note-1"),
        rootCommentId = CommentId("comment-1"),
        comments = listOf(
            Comment(
                id = CommentId("comment-1"),
                threadId = ThreadId("thread-1"),
                parentCommentId = null,
                body = "A comment",
                status = CommentStatus.ACTIVE,
                createdAt = 5L,
                updatedAt = 6L,
            ),
        ),
        createdAt = 5L,
        updatedAt = 6L,
    )

    private val tags = listOf(
        Tag(TagId("tag-b"), "Beta", "beta", 0xFF00FF00, 1L),
        Tag(TagId("tag-a"), "Alpha", "alpha", null, 2L),
    )

    private val collections = listOf(
        Collection(CollectionId("col-a"), "Papers", "desc", 3L),
    )

    private val relations = listOf(
        AnnotationRelation(
            id = "rel-1",
            fromType = RefType.ANNOTATION,
            fromId = "note-1",
            relation = RelationType.SUPPORTS,
            toType = RefType.ANNOTATION,
            toId = "note-2",
            createdAt = 9L,
        ),
    )

    private fun bundle(annotations: List<Annotation> = listOf(annotation("note-2"), annotation("note-1"))) =
        ResearchExportAssembler.assemble(
            annotations = annotations,
            commentThreads = listOf(thread),
            tags = tags,
            collections = collections,
            relations = relations,
            documents = listOf(BundleDocument(DocumentId("doc-1"), "Paper")),
            exportedAt = 1_234L,
        )

    @Test
    fun `same data in any input order assembles to an equal bundle`() {
        val first = bundle(
            annotations = listOf(annotation("note-1"), annotation("note-2")),
            )
        val second = bundle(
            annotations = listOf(annotation("note-2"), annotation("note-1")),
        )
        assertEquals(first, second)
    }

    @Test
    fun `assembly orders lists deterministically by id`() {
        val assembled = bundle()
        assertEquals(listOf("note-1", "note-2"), assembled.annotations.map { it.id.value })
        assertEquals(listOf("tag-a", "tag-b"), assembled.tags.map { it.id.value })
    }

    @Test
    fun `changing data changes the bundle`() {
        assertNotEquals(bundle(), bundle(annotations = listOf(annotation("note-1"))))
    }

    @Test
    fun `json backup roundtrips through parse and toBundle`() {
        val original = bundle()
        val json = FallbackResearchExportApi.toJson(original)
        val parsed = FallbackResearchExportApi.parseBackup(json)
        assertTrue(parsed is AppResult.Ok)
        val backup = parsed.getOrNull()!!
        val converted = FallbackResearchExportApi.toBundle(backup)
        assertTrue(converted is AppResult.Ok)
        assertEquals(original, converted.getOrNull()!!)
    }

    @Test
    fun `malformed json backup is rejected`() {
        val result = FallbackResearchExportApi.parseBackup("{not valid json")
        assertTrue(result is AppResult.Err)
    }

    @Test
    fun `toBundle rejects threads pointing at missing annotations`() {
        val backup = ResearchExportAssembler.toBackup(bundle(annotations = emptyList()))
        val result = FallbackResearchExportApi.toBundle(backup)
        assertTrue(result is AppResult.Err)
    }

    @Test
    fun `markdown export contains sections, quote block and page label`() {
        val markdown = FallbackResearchExportApi.exportMarkdown(bundle())
        assertTrue(markdown.contains("# Lexpira Research Export"))
        assertTrue(markdown.contains("## Notes"))
        assertTrue(markdown.contains("> quote note-1"))
        assertTrue(markdown.contains("p. 1"))
        assertTrue(markdown.contains("## Tags"))
    }

    @Test
    fun `citation formats title, page and quote`() {
        val reference = SourceReference(
            documentId = DocumentId("doc-1"),
            documentTitle = "Paper",
            originalFileName = null,
            pageIndex = 4,
            quote = "a quoted line",
            documentRevision = 2,
            anchorId = AnchorId("anchor-1"),
            sourceAuthor = null,
            sourceMetadataUncertain = true,
        )
        val citation = FallbackResearchExportApi.formatCitation(reference, "my note")
        assertTrue(citation.contains("Paper"))
        assertTrue(citation.contains("p. 5"))
        assertTrue(citation.contains("a quoted line"))
        assertTrue(citation.contains("my note"))
        assertEquals("Paper, p. 5", FallbackResearchExportApi.formatShort(reference))
    }

    @Test
    fun `sha256 of the quote is stable and matches the known digest`() {
        // SHA-256("abc") — published NIST test vector.
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            AnchorHashing.sha256Hex("abc"),
        )
        assertEquals(AnchorHashing.sha256Hex("quote"), AnchorHashing.sha256Hex("quote"))
    }
}