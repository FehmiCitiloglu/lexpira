package com.lexpira.feature.reader

import com.lexpira.core.document.GotoLink
import com.lexpira.core.document.PageRect
import com.lexpira.core.document.PageSize
import com.lexpira.core.document.PageTextBlock
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CitationPeekResolverTest {

    @Test
    fun `detectPattern recognizes numeric, author-year, figure, table and equation references`() {
        val single = CitationPeekResolver.detectPattern("as shown in [14]") as? DetectedReference.NumericCitation
        assertNotNull(single)
        assertEquals(listOf(14), single?.numbers)

        val multi = CitationPeekResolver.detectPattern("[3, 7-9]") as? DetectedReference.NumericCitation
        assertNotNull(multi)
        assertEquals(listOf(3, 7, 8, 9), multi?.numbers)

        val authorYear = CitationPeekResolver.detectPattern("(Vaswani et al., 2017)") as? DetectedReference.AuthorYearCitation
        assertNotNull(authorYear)
        assertEquals("Vaswani", authorYear?.firstAuthorSurname)
        assertEquals(2017, authorYear?.year)

        val fig = CitationPeekResolver.detectPattern("See Fig. 3a for architecture") as? DetectedReference.VisualReference
        assertNotNull(fig)
        assertEquals(PeekTargetKind.FIGURE, fig?.kind)
        assertEquals("3a", fig?.identifier)

        val tbl = CitationPeekResolver.detectPattern("Table 2 summarizes ablations") as? DetectedReference.VisualReference
        assertNotNull(tbl)
        assertEquals(PeekTargetKind.TABLE, tbl?.kind)
        assertEquals("2", tbl?.identifier)

        val eq = CitationPeekResolver.detectPattern("substituting into Eq. (7)") as? DetectedReference.VisualReference
        assertNotNull(eq)
        assertEquals(PeekTargetKind.EQUATION, eq?.kind)
        assertEquals("7", eq?.identifier)

        assertNull(CitationPeekResolver.detectPattern("plain prose with no reference token"))
    }

    @Test
    fun `resolveFromText resolves numeric citation from References section`() = runTest {
        val pages = listOf(
            "1. Introduction\nAttention mechanisms [14] enable parallel sequence modeling.",
            "2. Method\nDetails of scaled dot-product attention.",
            """
            References
            [13] Hochreiter, S. and Schmidhuber, J. Long short-term memory. Neural Computation, 1997.
            [14] Vaswani, A., Shazeer, N., Parmar, N. Attention Is All You Need. NeurIPS, 2017.
            [15] Devlin, J. et al. BERT: Pre-training of Deep Bidirectional Transformers. NAACL, 2019.
            """.trimIndent(),
        )

        val target = CitationPeekResolver.resolveFromText(
            referenceText = "[14]",
            pageCount = pages.size,
            currentPageIndex = 0,
            pageTextProvider = { p -> pages.getOrNull(p) },
        )

        assertNotNull(target)
        assertEquals(PeekTargetKind.REFERENCE, target?.kind)
        assertEquals(2, target?.targetPageIndex)
        assertTrue(target!!.excerptText.contains("Attention Is All You Need"))
        assertTrue(target.excerptText.contains("Vaswani"))
    }

    @Test
    fun `resolveFromText resolves author-year citation from bibliography`() = runTest {
        val pages = listOf(
            "Prior work (Vaswani et al., 2017) introduced self-attention.",
            """
            References
            Devlin, J. (2019). BERT: Pre-training of Deep Bidirectional Transformers. NAACL.
            Vaswani, A., Shazeer, N. (2017). Attention Is All You Need. Advances in Neural Information Processing Systems.
            """.trimIndent(),
        )

        val target = CitationPeekResolver.resolveFromText(
            referenceText = "(Vaswani et al., 2017)",
            pageCount = pages.size,
            currentPageIndex = 0,
            pageTextProvider = { p -> pages.getOrNull(p) },
        )

        assertNotNull(target)
        assertEquals(PeekTargetKind.REFERENCE, target?.kind)
        assertEquals(1, target?.targetPageIndex)
        assertTrue(target!!.excerptText.contains("Attention Is All You Need"))
    }

    @Test
    fun `resolveFromText resolves Figure and Table captions with accurate targetPageIndex and crop direction`() = runTest {
        val pageSize = PageSize(widthPoints = 612f, heightPoints = 792f)
        val pages = listOf(
            "Introduction referencing Fig. 3 and Table 2.",
            "Body text without captions.",
            "Figure 3: Scaled dot-product attention architecture across multiple heads.",
            "Table 2: BLEU score comparison on WMT 2014 English-to-German translation.",
        )
        val blocksByPage = mapOf(
            2 to listOf(
                PageTextBlock(
                    text = "Figure 3: Scaled dot-product attention architecture across multiple heads.",
                    bounds = listOf(PageRect(72f, 440f, 540f, 468f)),
                ),
            ),
            3 to listOf(
                PageTextBlock(
                    text = "Table 2: BLEU score comparison on WMT 2014 English-to-German translation.",
                    bounds = listOf(PageRect(72f, 180f, 540f, 208f)),
                ),
            ),
        )

        val figTarget = CitationPeekResolver.resolveFromText(
            referenceText = "Fig. 3",
            pageCount = pages.size,
            currentPageIndex = 0,
            pageTextProvider = { p -> pages.getOrNull(p) },
            pageBlocksProvider = { p -> blocksByPage[p].orEmpty() },
            pageSizeProvider = { pageSize },
        )
        assertNotNull(figTarget)
        assertEquals(PeekTargetKind.FIGURE, figTarget?.kind)
        assertEquals(2, figTarget?.targetPageIndex)
        val figCrop = figTarget?.cropRectPoints
        assertNotNull(figCrop)
        // Figure crops extend upward above the caption
        assertTrue("Figure crop top should be well above caption top (440)", figCrop!!.top < 300f)
        assertTrue("Figure crop bottom should include caption bottom (468)", figCrop.bottom >= 468f)

        val tableTarget = CitationPeekResolver.resolveFromText(
            referenceText = "Table 2",
            pageCount = pages.size,
            currentPageIndex = 0,
            pageTextProvider = { p -> pages.getOrNull(p) },
            pageBlocksProvider = { p -> blocksByPage[p].orEmpty() },
            pageSizeProvider = { pageSize },
        )
        assertNotNull(tableTarget)
        assertEquals(PeekTargetKind.TABLE, tableTarget?.kind)
        assertEquals(3, tableTarget?.targetPageIndex)
        val tableCrop = tableTarget?.cropRectPoints
        assertNotNull(tableCrop)
        // Table crops extend downward below the caption
        assertTrue("Table crop top should start near caption top (180)", tableCrop!!.top <= 180f)
        assertTrue("Table crop bottom should extend below caption bottom (208)", tableCrop.bottom > 350f)
    }

    @Test
    fun `resolveFromGotoLink returns target for references and null for ordinary section links`() = runTest {
        val pages = listOf(
            "Contents\n1. Introduction\n2. Related Work",
            "2. Related Work\nThis section discusses prior models.",
            "References\n[1] LeCun, Y. Gradient-based learning applied to document recognition. 1998.",
        )

        // Ordinary TOC/Section link -> null (normal GoTo jump proceeds)
        val sectionLink = GotoLink(
            bounds = listOf(PageRect(50f, 100f, 200f, 120f)),
            destinationPage = 1,
            destinationX = 0f,
            destinationY = 72f,
        )
        val sectionPeek = CitationPeekResolver.resolveFromGotoLink(
            link = sectionLink,
            sourceContextText = "2. Related Work",
            pageCount = pages.size,
            pageTextProvider = { p -> pages.getOrNull(p) },
        )
        assertNull(sectionPeek)

        // Reference link -> CitationPeekTarget
        val refLink = GotoLink(
            bounds = listOf(PageRect(180f, 220f, 200f, 236f)),
            destinationPage = 2,
            destinationX = 0f,
            destinationY = 120f,
        )
        val refPeek = CitationPeekResolver.resolveFromGotoLink(
            link = refLink,
            sourceContextText = "[1]",
            pageCount = pages.size,
            pageTextProvider = { p -> pages.getOrNull(p) },
        )
        assertNotNull(refPeek)
        assertEquals(PeekTargetKind.REFERENCE, refPeek?.kind)
        assertEquals(2, refPeek?.targetPageIndex)
        assertTrue(refPeek!!.excerptText.contains("LeCun"))
    }
}
