package com.lexpira.core.document.bibliography

import com.lexpira.core.document.PdfCatalogMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IdentifierExtractorTest {

    @Test
    fun `extracts DOI, arXiv, and valid ISBN from first two pages offline`() {
        val page1 = """
            Attention Is All You Need
            arXiv:1706.03762v7 [cs.CL] 2 Aug 2023
            Published in Advances in Neural Information Processing Systems (2017).
            DOI: https://doi.org/10.48550/arXiv.1706.03762.
        """.trimIndent()
        val page2 = """
            Printed edition ISBN-13: 978-0-262-03561-3
            Invalid ISBN: 978-0-262-03561-9
        """.trimIndent()

        val result = IdentifierExtractor.extract(listOf(page1, page2))
        assertEquals("10.48550/arXiv.1706.03762", result.doi)
        assertEquals("1706.03762v7", result.arxivId)
        assertEquals("9780262035613", result.isbn)
        assertEquals(2017, result.suggestedYear)
        assertTrue(result.hasAnyIdentifier)
    }

    @Test
    fun `prefers XMP and PDF Info metadata over noisy page text`() {
        val xmp = """
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
              <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
                <rdf:Description xmlns:dc="http://purl.org/dc/elements/1.1/"
                                 xmlns:prism="http://prismstandard.org/namespaces/basic/2.0/">
                  <dc:title><rdf:Alt><rdf:li xml:lang="x-default">Deep Residual Learning for Image Recognition</rdf:li></rdf:Alt></dc:title>
                  <dc:creator><rdf:Seq><rdf:li>Kaiming He</rdf:li><rdf:li>Xiangyu Zhang</rdf:li></rdf:Seq></dc:creator>
                  <prism:doi>10.1109/CVPR.2016.90</prism:doi>
                  <prism:publicationName>CVPR</prism:publicationName>
                  <prism:coverDate>2016-06-27</prism:coverDate>
                </rdf:Description>
              </rdf:RDF>
            </x:xmpmeta>
        """.trimIndent()
        val catalog = PdfCatalogMetadata(
            title = "fallback.pdf",
            author = "Ignored Author",
            xmpRaw = xmp,
        )
        val result = IdentifierExtractor.extract(
            firstPagesText = listOf("Reference to another paper doi:10.9999/other.123"),
            catalogMetadata = catalog,
        )
        assertEquals("10.1109/CVPR.2016.90", result.doi)
        assertEquals("Deep Residual Learning for Image Recognition", result.suggestedTitle)
        assertEquals(2, result.suggestedAuthors.size)
        assertEquals(AuthorName(family = "He", given = "Kaiming"), result.suggestedAuthors[0])
        assertEquals(AuthorName(family = "Zhang", given = "Xiangyu"), result.suggestedAuthors[1])
        assertEquals(2016, result.suggestedYear)
        assertEquals("CVPR", result.suggestedVenue)
    }

    @Test
    fun `preserves balanced parentheses in Elsevier-style DOIs and strips trailing punctuation`() {
        val raw = "(see doi: 10.1016/S0140-6736(19)31146-8)."
        assertEquals("10.1016/S0140-6736(19)31146-8", IdentifierExtractor.extractDoi(raw))
    }

    @Test
    fun `validates ISBN-10 and rejects invalid check digits`() {
        assertEquals("0262033844", IdentifierExtractor.extractIsbn("ISBN: 0-262-03384-4"))
        assertEquals("0306406152", IdentifierExtractor.extractIsbn("ISBN-10 0-306-40615-2"))
        assertNull(IdentifierExtractor.extractIsbn("ISBN: 0-262-03384-9"))
    }

    @Test
    fun `extracts legacy arXiv identifiers`() {
        assertEquals("hep-th/9901001v2", IdentifierExtractor.extractArxiv("Preprint arXiv:hep-th/9901001v2"))
    }
}
