package com.lexpira.core.annotation.export

import com.lexpira.core.annotation.model.AnchorId
import com.lexpira.core.annotation.model.SourceReference
import com.lexpira.core.common.AppResult
import com.lexpira.core.document.DocumentId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Export-layer tests: deterministic Markdown, versioned JSON backup/restore with
 * referential-integrity validation, size limits, and the exact citation shape.
 */
class ExportLayerTest {

    private fun bundle(): ResearchExportBundle = ResearchExportBundle(
        documents = listOf(
            BackupDocument("doc-1", "Cognitive Learning Theory", "cog.pdf", 0),
        ),
        annotations = listOf(
            BackupAnnotation(
                annotationId = "ann-1", documentId = "doc-1", type = "PARAGRAPH_COMMENT",
                title = "Relates to retrieval practice", content = "Strong finding.",
                noteType = "INSIGHT", createdAt = 100, updatedAt = 100,
            ),
            BackupAnnotation(
                annotationId = "ann-2", documentId = "doc-1", type = "TEXT_HIGHLIGHT",
                title = null, content = null, createdAt = 200, updatedAt = 200,
            ),
        ),
        anchors = listOf(
            BackupAnchor(
                anchorId = "anchor-1", annotationId = "ann-1", documentId = "doc-1",
                startPageIndex = 41,
                endPageIndex = 41,
                selectedText = "Contextual understanding significantly improves long-term retention.",
                quads = listOf(BackupQuad(41, 10f, 20f, 300f, 36f)),
            ),
        ),
        threads = listOf(BackupThread("th-1", "ann-1", "cm-1", 100, 100)),
        comments = listOf(
            BackupComment("cm-1", "th-1", null, "Interesting", createdAt = 100),
            BackupComment("cm-2", "th-1", "cm-1", "Agreed", createdAt = 200),
        ),
        tags = listOf(BackupTag("tag-1", "Learning", "learning")),
        tagAssignments = listOf(BackupTagAssignment("ann-1", "tag-1")),
        collections = listOf(BackupCollection("col-1", "Thesis Research", null, 1)),
        collectionItems = listOf(BackupCollectionItem("col-1", "ann-1")),
        relations = listOf(BackupRelation("rel-1", "ANNOTATION", "ann-1", "REFERENCES", "DOCUMENT", "doc-1", 1)),
        categories = listOf(BackupCategory("cat-1", "Insight", null, 0)),
    )

    // ---- Markdown --------------------------------------------------------------

    @Test
    fun `markdown export is deterministic`() {
        val a = MarkdownExporter.export(bundle())
        val b = MarkdownExporter.export(bundle())
        assertEquals(a, b)
        assertFalse(a.contains("\r"))
    }

    @Test
    fun `markdown contains summary sources quotes and tags`() {
        val md = MarkdownExporter.export(bundle())
        assertTrue(md.startsWith("# Lexpira Research Export"))
        assertTrue(md.contains("## Summary"))
        assertTrue(md.contains("## Cognitive Learning Theory"))
        assertTrue(md.contains("> Contextual understanding significantly improves long-term retention."))
        assertTrue(md.contains("- Source: [Cognitive Learning Theory, p. 42]"))
        assertTrue(md.contains("#Learning"))
        assertTrue(md.contains("Strong finding."))
        assertTrue(md.contains("## Collections"))
        assertTrue(md.contains("## Relationships"))
    }

    @Test
    fun `markdown escapes line-leading markup only`() {
        assertTrue(MarkdownExporter.escapeLine("# not a heading") == "\\# not a heading")
        assertTrue(MarkdownExporter.escapeLine("mid # hash") == "mid # hash")
        assertTrue(MarkdownExporter.escapeLine("1. not a list") == "\\1. not a list")
        assertTrue(MarkdownExporter.escapeLine("plain text") == "plain text")
    }

    @Test
    fun `comment threads render as nested bullets`() {
        val md = MarkdownExporter.export(bundle())
        assertTrue(md.contains("- Interesting"))
        assertTrue(md.contains("  - Agreed"))
    }

    // ---- JSON backup -----------------------------------------------------------

    @Test
    fun `json backup round-trips through parse and toBundle`() {
        val service = JsonBackupService()
        val original = bundle()
        val text = service.toJson(original, exportedAt = 1234)
        val parsed = (service.parse(text) as AppResult.Ok).value
        assertEquals(1234, parsed.exportedAt)
        val restored = (service.toBundle(parsed) as AppResult.Ok).value
        assertEquals(original, restored)
    }

    @Test
    fun `future backup versions are rejected explicitly`() {
        val service = JsonBackupService()
        val future = service.toJson(bundle()).replace(
            "\"version\": 1",
            "\"version\": 99",
        )
        val result = service.parse(future)
        assertTrue(result is AppResult.Err)
    }

    @Test
    fun `malformed json is rejected without crashing`() {
        val service = JsonBackupService()
        assertTrue(service.parse("{not json") is AppResult.Err)
        assertTrue(service.parse("") is AppResult.Err)
    }

    @Test
    fun `oversized input is rejected before parsing`() {
        val service = JsonBackupService(maxBytes = 64)
        val huge = "x".repeat(200)
        val result = service.parse(huge)
        assertTrue(result is AppResult.Err)
        assertTrue((result as AppResult.Err).error.toString().contains("size limit"))
    }

    @Test
    fun `orphan comment parent invalidates restore`() {
        val service = JsonBackupService()
        val broken = bundle().copy(
            comments = bundle().comments + BackupComment("cm-3", "th-1", "cm-ghost", "orphan", createdAt = 300),
        )
        val report = service.validate(ResearchBackup(data = broken))
        assertFalse(report.valid)
        assertTrue(report.errors.any { it.contains("unknown parent") })
        assertTrue(service.toBundle(ResearchBackup(data = broken)) is AppResult.Err)
    }

    @Test
    fun `comment cycles invalidate restore`() {
        val service = JsonBackupService()
        val cyclic = bundle().copy(
            comments = listOf(
                BackupComment("cm-a", "th-1", "cm-b", "a", createdAt = 1),
                BackupComment("cm-b", "th-1", "cm-a", "b", createdAt = 2),
            ),
            threads = listOf(BackupThread("th-1", "ann-1", "cm-a", 1, 1)),
        )
        val report = service.validate(ResearchBackup(data = cyclic))
        assertFalse(report.valid)
        assertTrue(report.errors.any { it.contains("cycle") })
    }

    @Test
    fun `dangling relations are counted not rejected`() {
        val service = JsonBackupService()
        val dangling = bundle().copy(
            relations = bundle().relations +
                BackupRelation("rel-2", "ANNOTATION", "ghost", "RELATED_TO", "ANNOTATION", "ann-1", 2),
        )
        val report = service.validate(ResearchBackup(data = dangling))
        assertTrue(report.valid)
        assertEquals(1, report.danglingRelations)
    }

    @Test
    fun `serialized backup contains no credential-shaped fields`() {
        val text = JsonBackupService().toJson(bundle(), exportedAt = 1)
        listOf("apiKey", "password", "token", "secret", "authorization").forEach { forbidden ->
            assertFalse("backup must not contain '$forbidden'", text.contains(forbidden, ignoreCase = true))
        }
    }

    // ---- citations -------------------------------------------------------------

    @Test
    fun `citation formatting matches the documented shape`() {
        val ref = SourceReference(
            documentId = DocumentId("doc-1"),
            documentTitle = "Cognitive Learning Theory",
            originalFileName = "cog.pdf",
            pageIndex = 41,
            quote = "Contextual understanding\nsignificantly improves retention.",
            documentRevision = 0,
            anchorId = AnchorId("anchor-1"),
            sourceAuthor = null,
            sourceMetadataUncertain = true,
        )
        val expected = "[Cognitive Learning Theory, p. 42]\n" +
            "\"Contextual understanding significantly improves retention.\"\n\n" +
            "Research note:\n" +
            "Relates to retrieval practice."
        assertEquals(expected, CitationFormatter.formatCitation(ref, "Relates to retrieval practice."))
        assertEquals("[Cognitive Learning Theory, p. 42]", CitationFormatter.formatShort(ref))
    }

    @Test
    fun `citation without note body omits the note section`() {
        val ref = SourceReference(
            documentId = DocumentId("doc-1"),
            documentTitle = "Doc", originalFileName = null, pageIndex = 0,
            quote = "Q", documentRevision = 0, anchorId = null,
            sourceAuthor = null, sourceMetadataUncertain = true,
        )
        val text = CitationFormatter.formatCitation(ref, null)
        assertTrue(text.startsWith("[Doc, p. 1]"))
        assertFalse(text.contains("Research note:"))
    }
}