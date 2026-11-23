package com.lexpira.core.document.bibliography

import com.lexpira.core.document.DocumentId
import com.lexpira.core.document.LibraryDocument
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BibTexRisCodecTest {

    private val sampleDoc = LibraryDocument(
        id = DocumentId("doc-attn"),
        title = "Attention Is All You Need",
        pageCount = 15,
        sizeBytes = 2_000_000,
        addedAt = 1000L,
        lastOpenedAt = 2000L,
        progress = 0.5f,
        appearanceOverrideId = null,
        accessRevoked = false,
    )

    private val sampleMeta = BibliographicMetadata(
        documentId = DocumentId("doc-attn"),
        displayTitle = "Attention Is All You Need",
        authors = listOf(
            AuthorName("Vaswani", "Ashish"),
            AuthorName("Shazeer", "Noam"),
        ),
        publicationYear = 2017,
        venue = "Advances in Neural Information Processing Systems (NeurIPS)",
        volume = "30",
        pages = "5998-6008",
        doi = "10.48550/arXiv.1706.03762",
        arxivId = "1706.03762",
        citekey = "vaswani2017attention",
        abstractText = "We propose a new simple network architecture, the Transformer.",
        readingStatus = ReadingStatus.READING,
        metadataSource = MetadataSource.ARXIV,
        updatedAt = 3000L,
    )

    @Test
    fun `BibTeX export and parse round-trip preserves bibliographic fields`() {
        val bib = BibTexRisCodec.exportBibTex(listOf(sampleDoc to sampleMeta))
        assertTrue(bib.startsWith("@inproceedings{vaswani2017attention,"))
        assertTrue(bib.contains("author = {Vaswani, Ashish and Shazeer, Noam}"))
        assertTrue(bib.contains("doi = {10.48550/arXiv.1706.03762}"))
        assertTrue(bib.contains("eprint = {1706.03762}"))

        val parsed = BibTexRisCodec.parseBibTex(bib)
        assertEquals(1, parsed.size)
        val entry = parsed.first()
        assertEquals("vaswani2017attention", entry.citekey)
        assertEquals("Attention Is All You Need", entry.title)
        assertEquals(2017, entry.publicationYear)
        assertEquals(2, entry.authors.size)
        assertEquals(AuthorName("Vaswani", "Ashish"), entry.authors[0])
        assertEquals("10.48550/arXiv.1706.03762", entry.doi)
        assertEquals("1706.03762", entry.arxivId)
    }

    @Test
    fun `RIS export contains standard tags and start-end page split`() {
        val ris = BibTexRisCodec.exportRis(listOf(sampleDoc to sampleMeta))
        assertTrue(ris.contains("TY  - CONF"))
        assertTrue(ris.contains("TI  - Attention Is All You Need"))
        assertTrue(ris.contains("AU  - Vaswani, Ashish"))
        assertTrue(ris.contains("AU  - Shazeer, Noam"))
        assertTrue(ris.contains("PY  - 2017"))
        assertTrue(ris.contains("SP  - 5998"))
        assertTrue(ris.contains("EP  - 6008"))
        assertTrue(ris.contains("DO  - 10.48550/arXiv.1706.03762"))
        assertTrue(ris.contains("ER  - "))
    }

    @Test
    fun `Zotero bib import decodes LaTeX diacritics and matches library docs by DOI and title`() {
        val zoteroBib = """
            @article{muller2022cognitive,
              title = {{Cognitive Load in {\c{C}}a{\u{g}}da{\c{s}} Reading Environments}},
              author = {M{\"u}ller, Hans and {\c{C}}elik, Ay{\c{s}}e},
              year = {2022},
              journal = {Journal of Educational Psychology},
              volume = {114},
              number = {3},
              pages = {410--425},
              doi = {10.1037/edu0000701}
            }
            @inproceedings{vaswani_zotero,
              title = {Attention is All You Need},
              author = {Vaswani, Ashish and Shazeer, Noam},
              year = {2017},
              booktitle = {NeurIPS}
            }
            @article{unmatched2025,
              title = {Completely Different Paper},
              author = {Doe, Jane},
              year = {2025}
            }
        """.trimIndent()

        val entries = BibTexRisCodec.parseBibTex(zoteroBib)
        assertEquals(3, entries.size)
        assertEquals("Müller", entries[0].authors[0].family)
        assertEquals("Çelik", entries[0].authors[1].family)
        assertEquals("Ayşe", entries[0].authors[1].given)
        assertEquals("410-425", entries[0].pages)

        val docByDoi = sampleDoc.copy(id = DocumentId("doc-2"), title = "unrelated_filename.pdf")
        val metaByDoi = BibliographicMetadata(documentId = DocumentId("doc-2"), doi = "10.1037/edu0000701")

        val report = BibTexRisCodec.matchImportedEntries(
            entries = entries,
            documents = listOf(sampleDoc, docByDoi),
            existingMetadata = mapOf("doc-2" to metaByDoi),
        )
        assertEquals(2, report.matches.size)
        assertEquals(1, report.unmatchedEntries.size)
        assertEquals(BibMatchReason.DOI, report.matches.first { it.document.id.value == "doc-2" }.reason)
        assertEquals(BibMatchReason.TITLE, report.matches.first { it.document.id.value == "doc-attn" }.reason)
    }

    @Test
    fun `ReadingStatsCalculator computes honest per-document pace and remaining time`() {
        val sessions = listOf(
            ReadingSessionRecord("s1", "doc-attn", 0L, 600_000L, 600_000L, pagesRead = 5, startPage = 0, endPage = 4),
        )
        val summary = ReadingStatsCalculator.compute(
            documents = listOf(sampleDoc),
            metadataByDocId = mapOf("doc-attn" to sampleMeta),
            sessions = sessions,
        )
        assertEquals(600_000L, summary.totalReadingMs)
        assertEquals(1, summary.readingCount)
        val stats = summary.perDocument["doc-attn"]
        assertNotNull(stats)
        assertEquals(120_000L, stats!!.averageMsPerPage) // 2 min/page
        // 50% of 15 pages => ceil(7.5) = 8 remaining pages * 2 min = 16 min = 960_000ms
        assertEquals(960_000L, stats.estimatedRemainingMs)
    }
}
