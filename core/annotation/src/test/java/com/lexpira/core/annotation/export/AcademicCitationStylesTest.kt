package com.lexpira.core.annotation.export

import com.lexpira.core.annotation.model.AnchorId
import com.lexpira.core.annotation.model.SourceReference
import com.lexpira.core.document.DocumentId
import com.lexpira.core.document.bibliography.AuthorName
import com.lexpira.core.document.bibliography.BibliographicMetadata
import com.lexpira.core.document.bibliography.MetadataSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AcademicCitationStylesTest {

    private val richBib = BibliographicMetadata(
        documentId = DocumentId("doc-vaswani"),
        displayTitle = "Attention Is All You Need",
        authors = listOf(
            AuthorName("Vaswani", "Ashish"),
            AuthorName("Shazeer", "Noam"),
            AuthorName("Parmar", "Niki"),
        ),
        publicationYear = 2017,
        venue = "Advances in Neural Information Processing Systems",
        volume = "30",
        issue = "1",
        pages = "5998-6008",
        doi = "10.48550/arXiv.1706.03762",
        arxivId = "1706.03762",
        citekey = "vaswani2017attention",
        metadataSource = MetadataSource.CROSSREF,
    )

    private val richRef = SourceReference(
        documentId = DocumentId("doc-vaswani"),
        documentTitle = "Attention Is All You Need",
        originalFileName = "attention.pdf",
        pageIndex = 3, // 1-based page 4
        quote = "Self-attention relates different positions of a single sequence.",
        documentRevision = 1,
        anchorId = AnchorId("a-1"),
        sourceAuthor = "Ashish Vaswani",
        sourceMetadataUncertain = false,
        bibliography = richBib,
        tags = listOf("transformers", "nlp"),
    )

    @Test
    fun `APA 7 golden vector matches standard formatting`() {
        assertEquals(
            "(Vaswani et al., 2017, p. 4)",
            Apa7CitationStyle.formatShort(richRef),
        )
        assertEquals(
            "Vaswani, A., Shazeer, N., & Parmar, N. (2017). Attention Is All You Need. " +
                "*Advances in Neural Information Processing Systems*, *30*(1), 5998-6008. " +
                "https://doi.org/10.48550/arXiv.1706.03762",
            Apa7CitationStyle.formatEntry(richRef),
        )
    }

    @Test
    fun `IEEE golden vector matches standard formatting`() {
        assertEquals("[vaswani2017attention, p. 4]", IeeeCitationStyle.formatShort(richRef))
        assertEquals(
            "A. Vaswani, N. Shazeer, and N. Parmar, \"Attention Is All You Need,\" " +
                "*Advances in Neural Information Processing Systems*, vol. 30, no. 1, pp. 5998-6008, 2017. " +
                "doi: 10.48550/arXiv.1706.03762.",
            IeeeCitationStyle.formatEntry(richRef),
        )
    }

    @Test
    fun `MLA 9 golden vector matches standard formatting`() {
        assertEquals("(Vaswani et al. 4)", Mla9CitationStyle.formatShort(richRef))
        assertEquals(
            "Vaswani, Ashish, et al. \"Attention Is All You Need.\" " +
                "*Advances in Neural Information Processing Systems*, vol. 30, no. 1, 2017, pp. 5998-6008, " +
                "https://doi.org/10.48550/arXiv.1706.03762.",
            Mla9CitationStyle.formatEntry(richRef),
        )
    }

    @Test
    fun `Chicago golden vector matches standard formatting`() {
        assertEquals("(Vaswani et al. 2017, 4)", ChicagoCitationStyle.formatShort(richRef))
        assertEquals(
            "Vaswani, Ashish, Noam Shazeer, and Niki Parmar. 2017. \"Attention Is All You Need.\" " +
                "*Advances in Neural Information Processing Systems* 30, no. 1: 5998-6008. " +
                "https://doi.org/10.48550/arXiv.1706.03762.",
            ChicagoCitationStyle.formatEntry(richRef),
        )
    }

    @Test
    fun `Harvard golden vector matches standard formatting`() {
        assertEquals("(Vaswani et al., 2017, p. 4)", HarvardCitationStyle.formatShort(richRef))
        assertEquals(
            "Vaswani, A., Shazeer, N. and Parmar, N. (2017) 'Attention Is All You Need', " +
                "*Advances in Neural Information Processing Systems*, 30(1), pp. 5998-6008. " +
                "doi: 10.48550/arXiv.1706.03762.",
            HarvardCitationStyle.formatEntry(richRef),
        )
    }

    @Test
    fun `Vancouver golden vector matches standard formatting`() {
        assertEquals("(Vaswani 2017, p. 4)", VancouverCitationStyle.formatShort(richRef))
        assertEquals(
            "Vaswani A, Shazeer N, Parmar N. Attention Is All You Need. " +
                "Advances in Neural Information Processing Systems. 2017;30(1):5998-6008. " +
                "doi:10.48550/arXiv.1706.03762.",
            VancouverCitationStyle.formatEntry(richRef),
        )
    }

    @Test
    fun `BibTeX golden vector includes citekey and LaTeX cite command`() {
        assertEquals("\\cite[p.~4]{vaswani2017attention}", BibTeXCitationStyle.formatShort(richRef))
        val formatted = BibTeXCitationStyle.format(richRef, "Key insight.")
        assertTrue(formatted.contains("@article{vaswani2017attention,"))
        assertTrue(formatted.contains("author = {Vaswani, Ashish and Shazeer, Noam and Parmar, Niki}"))
        assertTrue(formatted.contains("note = {Cited p. 4}"))
        assertTrue(formatted.contains("% Key insight."))
    }

    @Test
    fun `Obsidian Markdown includes YAML frontmatter, wiki-links, and tomevo deep link`() {
        val md = ObsidianMarkdownStyle.format(richRef, "Compare with RNN bottlenecks.")
        assertTrue(md.startsWith("---\n"))
        assertTrue(md.contains("title: \"Attention Is All You Need\""))
        assertTrue(md.contains("citekey: \"vaswani2017attention\""))
        assertTrue(md.contains("source: \"tomevo://doc/doc-vaswani#page=4\""))
        assertTrue(md.contains("  - transformers"))
        assertTrue(md.contains("# [[Attention Is All You Need]]"))
        assertTrue(md.contains("[[vaswani2017attention]] · [Open in Tomevo (p. 4)](tomevo://doc/doc-vaswani#page=4)"))
        assertTrue(md.contains("> Self-attention relates different positions of a single sequence."))
        assertTrue(md.contains("Compare with RNN bottlenecks."))
        assertEquals(
            "[[Attention Is All You Need]] ([p. 4](tomevo://doc/doc-vaswani#page=4))",
            ObsidianMarkdownStyle.formatShort(richRef),
        )
    }

    @Test
    fun `gracefully degrades when bibliography is absent without fabricating fields`() {
        val sparseRef = SourceReference(
            documentId = DocumentId("doc-raw"),
            documentTitle = "Untitled Lecture Notes",
            originalFileName = null,
            pageIndex = 0,
            quote = "",
            documentRevision = 0,
            anchorId = null,
            sourceAuthor = null,
            sourceMetadataUncertain = true,
            bibliography = null,
        )
        assertEquals("Untitled Lecture Notes. (n.d.).", Apa7CitationStyle.formatEntry(sparseRef))
        assertEquals("(\"Untitled Lecture Notes\", n.d., p. 1)", Apa7CitationStyle.formatShort(sparseRef))
    }
}
