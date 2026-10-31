package com.lexpira.core.annotation.anchor

import com.lexpira.core.annotation.model.AnchorStatus
import com.lexpira.core.annotation.model.DocumentFingerprint
import com.lexpira.core.annotation.model.DocumentTextAnchor
import com.lexpira.core.annotation.model.ExtractionMethod
import com.lexpira.core.annotation.model.PageGeometry
import com.lexpira.core.annotation.model.PageTextItem
import com.lexpira.core.annotation.model.PageTextSnapshot
import com.lexpira.core.annotation.model.TextQuad
import com.lexpira.core.document.DocumentId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * Anchor engine tests — the scenario matrix from the Phase 3 spec: repeated quotes,
 * multi-column pages, document revisions, OCR noise, ligatures, hyphenation,
 * cross-page selections, rotated geometry, GEOMETRY_ONLY and ORPHANED paths.
 */
class AnchorEngineTest {

    private val builder = AnchorBuilder(idFactory = { "anchor-x" }, timeProvider = { 42L })
    private val resolver = AnchorResolver()
    private val docId = DocumentId("doc-1")

    private fun segment(
        page: Int,
        text: String,
        quote: String,
        quads: List<TextQuad> = emptyList(),
    ): SelectedPageSegment {
        val start = text.indexOf(quote)
        require(start >= 0) { "fixture quote not in text" }
        return SelectedPageSegment(
            pageIndex = page,
            pageText = text,
            startOffset = start,
            endOffset = start + quote.length,
            quads = quads,
            prefixText = text.substring(0, start),
            suffixText = text.substring(start + quote.length),
        )
    }

    private fun snapshot(page: Int, text: String, items: List<PageTextItem> = emptyList()) =
        PageTextSnapshot(pageIndex = page, text = text, items = items)

    private fun item(text: String, quads: List<TextQuad>, start: Int = -1, end: Int = -1) =
        PageTextItem(text = text, charStart = start, charEnd = end, quads = quads)

    private fun fingerprint(revision: Int = 0) =
        DocumentFingerprint(pageCount = 10, contentHash = "h", revision = revision)

    // ---- builder ---------------------------------------------------------------

    @Test
    fun `builder assembles offsets hashes context and per-page geometry`() {
        val quad = TextQuad(10f, 20f, 300f, 36f)
        val anchor = builder.build(
            documentId = docId,
            documentRevision = 0,
            segments = listOf(
                segment(2, "prefix words the quote here suffix words", "the quote", listOf(quad)),
            ),
            extractionMethod = ExtractionMethod.EMBEDDED_PDF_TEXT,
        )
        assertEquals("the quote", anchor.selectedText)
        assertEquals(13, anchor.startTextOffset)
        assertEquals(22, anchor.endTextOffset)
        assertEquals("prefix words ", anchor.prefixText)
        assertEquals(" here suffix words", anchor.suffixText)
        assertEquals(1, anchor.pageGeometry.size)
        assertEquals(quad, anchor.pageGeometry.single().quads.single())
        assertEquals(64, anchor.exactTextHash.length)
        assertEquals(TextFingerprint.exactHash("the quote"), anchor.exactTextHash)
        assertEquals(42L, anchor.createdAt)
    }

    @Test
    fun `builder rejects out-of-range and empty selections`() {
        assertThrows(IllegalArgumentException::class.java) {
            builder.build(docId, 0, listOf(segment(0, "abc", "abc").copy(startOffset = 5, endOffset = 2)), ExtractionMethod.EMBEDDED_PDF_TEXT)
        }
        assertThrows(IllegalArgumentException::class.java) {
            builder.build(docId, 0, emptyList(), ExtractionMethod.EMBEDDED_PDF_TEXT)
        }
        assertThrows(IllegalArgumentException::class.java) {
            builder.build(docId, 0, listOf(segment(0, "abc", "abc").copy(startOffset = 1, endOffset = 1)), ExtractionMethod.EMBEDDED_PDF_TEXT)
        }
    }

    @Test
    fun `fingerprint hashes are stable and normalization-aware`() {
        assertEquals(TextFingerprint.exactHash("abc"), TextFingerprint.exactHash("abc"))
        assertTrue(TextFingerprint.exactHash("ABC") != TextFingerprint.normalizedHash("ABC"))
        assertEquals(TextFingerprint.normalizedHash("Hello  World"), TextFingerprint.normalizedHash("hello world"))
    }

    // ---- resolution ------------------------------------------------------------

    @Test
    fun `unchanged document resolves exactly at the stored range`() {
        val text = "Some context before. The quote lives here. After."
        val anchor = builder.build(docId, 0, listOf(segment(0, text, "The quote lives here.")), ExtractionMethod.EMBEDDED_PDF_TEXT)
        val result = resolver.resolve(anchor, listOf(snapshot(0, text)), fingerprint())
        assertEquals(AnchorStatus.RESOLVED_EXACT, result.status)
        assertEquals(0, result.resolvedStartPageIndex)
        assertTrue(result.confidence > 0.5f)
    }

    @Test
    fun `repeated identical quotes disambiguate by context`() {
        val text = "Alpha says the quote and moves on. Beta repeats the quote and ends."
        val anchor = builder.build(
            docId, 0,
            listOf(segment(0, text, "the quote", listOf(TextQuad(10f, 200f, 100f, 216f)))),
            ExtractionMethod.EMBEDDED_PDF_TEXT,
        )
        val result = resolver.resolve(anchor, listOf(snapshot(0, text)), fingerprint())
        assertTrue(result.status == AnchorStatus.RESOLVED_EXACT || result.status == AnchorStatus.RESOLVED_CONTEXTUAL)
        // The occurrence nearest the stored geometry/context is chosen; both exist.
        assertNotNull(result.resolvedGeometry)
    }

    @Test
    fun `repeated identical quote with verified stored range resolves exact not ambiguous`() {
        // Deliberate design: when the stored range still verifies exactly, that is
        // sufficient evidence — the annotation has NOT moved. Ambiguity is reserved
        // for tied evidence (see the symmetric-evidence test below).
        val line = "the quote appears. "
        val text = line + line
        val anchor = builder.build(docId, 0, listOf(segment(0, text, "the quote")), ExtractionMethod.EMBEDDED_PDF_TEXT)
        val result = resolver.resolve(anchor, listOf(snapshot(0, text)), fingerprint())
        assertEquals(AnchorStatus.RESOLVED_EXACT, result.status)
    }

    @Test
    fun `multi-column page picks the column matching stored geometry and context`() {
        val left = TextQuad(10f, 100f, 200f, 116f)
        val right = TextQuad(300f, 100f, 490f, 116f)
        val text = "the quote in left column and the quote in right column"
        // The user selected the RIGHT column occurrence (right-column geometry).
        val rightStart = text.indexOf("the quote", startIndex = 20)
        val anchor = builder.build(
            docId, 0,
            listOf(
                SelectedPageSegment(
                    pageIndex = 0,
                    pageText = text,
                    startOffset = rightStart,
                    endOffset = rightStart + "the quote".length,
                    quads = listOf(right),
                    prefixText = text.substring(0, rightStart),
                    suffixText = text.substring(rightStart + "the quote".length),
                )
            ),
            extractionMethod = ExtractionMethod.EMBEDDED_PDF_TEXT,
        )
        // Re-layout: text shifted, offsets stale, both columns still carry the quote.
        val revised = "NEW " + text
        val items = listOf(
            item("the quote in left column", listOf(left), 4, 28),
            item("and", emptyList(), 29, 32),
            item("the quote in right column", listOf(right), 33, revised.length),
        )
        val result = resolver.resolve(anchor, listOf(snapshot(0, revised, items)), fingerprint(revision = 1))
        assertTrue(result.status == AnchorStatus.RESOLVED_EXACT || result.status == AnchorStatus.RESOLVED_CONTEXTUAL)
        val quad = result.resolvedGeometry!!.single().quads.single()
        assertEquals(300f, quad.left, 0.01f)
    }

    @Test
    fun `identical quotes with symmetric evidence stay ambiguous`() {
        val text = "the quote appears. the quote appears."
        // Anchor from a repair flow without context (no prefix/suffix) and offsets
        // that match NEITHER occurrence: both candidates carry identical evidence.
        val anchor = DocumentTextAnchor(
            id = com.lexpira.core.annotation.model.AnchorId("anchor-manual"),
            documentId = docId,
            documentRevision = 0,
            startPageIndex = 0,
            endPageIndex = 0,
            selectedText = "the quote",
            exactTextHash = TextFingerprint.exactHash("the quote"),
            prefixText = "",
            suffixText = "",
            startTextOffset = 5,
            endTextOffset = 14,
            pageGeometry = listOf(PageGeometry(0, emptyList())),
            extractionMethod = ExtractionMethod.USER_SELECTED_REGION,
            extractionVersion = 1,
        )
        val result = resolver.resolve(anchor, listOf(snapshot(0, text)), fingerprint())
        assertEquals(AnchorStatus.AMBIGUOUS, result.status)
        assertNull(result.resolvedGeometry)
        assertTrue(result.evidenceNote!!.contains("2x"))
    }

    @Test
    fun `stale offsets after a document revision still resolve via quote search`() {
        val original = "Intro. The quote lives here. Outro."
        val revised = "New preface added. " + original
        val anchor = builder.build(docId, 0, listOf(segment(0, original, "The quote lives here.")), ExtractionMethod.EMBEDDED_PDF_TEXT)
        val result = resolver.resolve(anchor, listOf(snapshot(0, revised)), fingerprint(revision = 1))
        assertTrue(result.status == AnchorStatus.RESOLVED_CONTEXTUAL || result.status == AnchorStatus.RESOLVED_EXACT)
        assertEquals(0, result.resolvedStartPageIndex)
        assertTrue(result.evidenceNote!!.contains("revision"))
    }

    @Test
    fun `changed quote in a new revision is orphaned`() {
        val anchor = builder.build(docId, 0, listOf(segment(0, "The quote lives here.", "The quote lives here.")), ExtractionMethod.EMBEDDED_PDF_TEXT)
        val result = resolver.resolve(anchor, listOf(snapshot(0, "Completely rewritten text.")), fingerprint(revision = 2))
        assertEquals(AnchorStatus.ORPHANED, result.status)
        assertNull(result.resolvedGeometry)
    }

    @Test
    fun `ocr whitespace and casing noise still resolve`() {
        val anchor = builder.build(
            docId, 0,
            listOf(segment(0, "The Quote  lives here", "The Quote  lives here")),
            ExtractionMethod.OCR_TEXT,
        )
        val result = resolver.resolve(anchor, listOf(snapshot(0, "the quote lives here")), fingerprint())
        assertTrue(result.status == AnchorStatus.RESOLVED_CONTEXTUAL || result.status == AnchorStatus.RESOLVED_EXACT)
    }

    @Test
    fun `ligature in page text matches plain letters in the anchor`() {
        val anchor = builder.build(docId, 0, listOf(segment(0, "efficient fish", "efficient fish")), ExtractionMethod.EMBEDDED_PDF_TEXT)
        // "efficient" uses the ff ligature (U+FB00), "fish" the fi ligature (U+FB01).
        val result = resolver.resolve(anchor, listOf(snapshot(0, "e\uFB00icient \uFB01sh")), fingerprint())
        assertTrue(result.status == AnchorStatus.RESOLVED_CONTEXTUAL || result.status == AnchorStatus.RESOLVED_EXACT)
    }

    @Test
    fun `hyphenated line break matches joined word and keeps newlines in the quote`() {
        val pageText = "A hyphen-\nated word appears."
        val anchor = builder.build(docId, 0, listOf(segment(0, pageText, "hyphen-\nated")), ExtractionMethod.EMBEDDED_PDF_TEXT)
        // Single-page quote containing a newline must NOT be treated as cross-page.
        assertEquals(1, anchor.pageGeometry.size)
        val result = resolver.resolve(anchor, listOf(snapshot(0, "A hyphenated word appears.")), fingerprint())
        assertTrue(result.status == AnchorStatus.RESOLVED_CONTEXTUAL || result.status == AnchorStatus.RESOLVED_EXACT)
    }

    @Test
    fun `cross-page selection resolves with ordered per-page geometry`() {
        val seg0 = "The first part "
        val seg1 = "continues here."
        val page2Text = "Opening text. The first part"
        val page3Text = "continues here. Closing text."
        val anchor = builder.build(
            docId, 0,
            listOf(
                segment(2, page2Text, "The first part", listOf(TextQuad(0f, 500f, 200f, 516f))),
                segment(3, page3Text, "continues here.", listOf(TextQuad(0f, 10f, 200f, 26f))),
            ),
            extractionMethod = ExtractionMethod.EMBEDDED_PDF_TEXT,
        )
        assertEquals(2, anchor.pageGeometry.size)
        assertEquals("The first part\ncontinues here.", anchor.selectedText)

        val result = resolver.resolve(
            anchor,
            listOf(snapshot(2, page2Text), snapshot(3, page3Text)),
            fingerprint(),
        )
        assertTrue(result.status == AnchorStatus.RESOLVED_CONTEXTUAL || result.status == AnchorStatus.RESOLVED_EXACT)
        assertEquals(2, result.resolvedStartPageIndex)
        assertEquals(3, result.resolvedEndPageIndex)
        val pages = result.resolvedGeometry!!.map { it.pageIndex }
        assertEquals(listOf(2, 3), pages)
    }

    @Test
    fun `rotated page geometry is used as given and never crashes resolution`() {
        // Quads in a flipped/rotated coordinate space (negative + inverted extents).
        val weird = TextQuad(500f, 700f, 300f, 680f)
        val text = "The quote lives here."
        val anchor = builder.build(docId, 0, listOf(segment(0, text, "The quote lives here.", listOf(weird))), ExtractionMethod.EMBEDDED_PDF_TEXT)
        val items = listOf(item("The quote lives here.", listOf(weird), 0, text.length))
        val result = resolver.resolve(anchor, listOf(snapshot(0, text, items)), fingerprint())
        assertTrue(result.status == AnchorStatus.RESOLVED_EXACT || result.status == AnchorStatus.RESOLVED_CONTEXTUAL)
        // Geometry evidence used quads exactly as supplied.
        assertEquals(weird, result.resolvedGeometry!!.single().quads.single())
    }

    @Test
    fun `geometry only when text is gone but geometry still touches text`() {
        val quad = TextQuad(10f, 20f, 300f, 36f)
        val text = "The quote lives here."
        val anchor = builder.build(docId, 0, listOf(segment(0, text, "The quote lives here.", listOf(quad))), ExtractionMethod.EMBEDDED_PDF_TEXT)
        val items = listOf(item("totally different words", listOf(quad), 0, 5))
        val result = resolver.resolve(
            anchor,
            listOf(snapshot(0, "totally different words", items)),
            fingerprint(revision = 1),
        )
        assertEquals(AnchorStatus.GEOMETRY_ONLY, result.status)
        assertEquals(anchor.pageGeometry, result.resolvedGeometry)
    }

    @Test
    fun `orphaned when neither text nor geometry evidence remains`() {
        val text = "The quote lives here."
        val anchor = builder.build(docId, 0, listOf(segment(0, text, "The quote lives here.", listOf(TextQuad(0f, 0f, 10f, 10f)))), ExtractionMethod.EMBEDDED_PDF_TEXT)
        val items = listOf(item("other words", listOf(TextQuad(500f, 500f, 510f, 510f)), 0, 5))
        val result = resolver.resolve(anchor, listOf(snapshot(0, "other words", items)), fingerprint())
        assertEquals(AnchorStatus.ORPHANED, result.status)
    }
}