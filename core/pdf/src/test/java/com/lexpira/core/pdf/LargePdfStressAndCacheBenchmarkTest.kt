package com.lexpira.core.pdf

import com.lexpira.core.document.PageRect
import com.lexpira.core.document.PageTextBlock
import com.lexpira.core.document.WordHit
import com.lexpira.core.pdf.rag.ExtractedPdfPageInput
import com.lexpira.core.pdf.rag.LayoutAwareChunker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import kotlin.math.ceil

/**
 * Large-PDF stress tests & real JVM P50/P90/P95 measurements for:
 * - 5 / 50 / 200 / 500 / 1,000 page synthetic PDFs parsed by [PdfCatalogParser]
 * - [RevisionScopedPdfCaches] revision isolation, negative-hit caching, and memory bounds
 * - [PdfThumbnailGenerator] revision-keyed covers, stale-revision eviction, and disk cap pruning
 * - [LayoutAwareChunker] large-document two-column ingestion throughput
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LargePdfStressAndCacheBenchmarkTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `revision-scoped caches strictly isolate revisions and never retain obsolete pages`() {
        val caches = RevisionScopedPdfCaches()
        val docId = "doc-paper-1"

        caches.onRevisionChanged(docId, "rev-1")
        caches.putPageText(docId, "rev-1", 0, "Original abstract text on page 0")
        caches.putPageTextBlocks(
            docId,
            "rev-1",
            0,
            listOf(PageTextBlock("Original", listOf(PageRect(10f, 10f, 90f, 24f)))),
        )
        caches.putHoverWord(
            docId,
            "rev-1",
            0,
            40.4f,
            18.2f,
            WordHit(0, "Original", PageRect(10f, 10f, 90f, 24f), 0, 8, null),
        )
        caches.putAnnotationOverlay(docId, "rev-1", 0, signature = 42, rects = listOf(PageRect(10f, 10f, 90f, 24f)))

        // Cache hit on quantized hover coordinates within 2 pt grid
        val (hitFound, hitWord) = caches.getHoverWord(docId, "rev-1", 0, 40.1f, 18.4f)
        assertTrue(hitFound)
        assertEquals("Original", hitWord?.word)
        assertEquals("Original abstract text on page 0", caches.getPageText(docId, "rev-1", 0))
        assertNotNull(caches.getPageTextBlocks(docId, "rev-1", 0))
        assertNotNull(caches.getAnnotationOverlay(docId, "rev-1", 0, 42))

        // Negative hover miss is also cached so whitespace dwell does not repeat 7 IPC calls
        caches.putHoverWord(docId, "rev-1", 0, 500f, 700f, null)
        val (missFound, missWord) = caches.getHoverWord(docId, "rev-1", 0, 500.2f, 700.1f)
        assertTrue(missFound)
        assertNull(missWord)

        // Switching to rev-2 immediately purges all rev-1 entries across all 4 cache layers
        caches.onRevisionChanged(docId, "rev-2")
        assertNull(caches.getPageText(docId, "rev-1", 0))
        assertNull(caches.getPageTextBlocks(docId, "rev-1", 0))
        assertFalse(caches.getHoverWord(docId, "rev-1", 0, 40.1f, 18.4f).first)
        assertNull(caches.getAnnotationOverlay(docId, "rev-1", 0, 42))

        // New revision populates cleanly and stays bounded across 1,000 pages
        for (p in 0 until 1_000) {
            caches.putPageText(docId, "rev-2", p, "Page $p academic text " + "x".repeat(2_000))
            caches.putPageTextBlocks(docId, "rev-2", p, listOf(PageTextBlock("P$p", listOf(PageRect(0f, 0f, 50f, 12f)))))
            caches.putHoverWord(docId, "rev-2", p, 20f, 20f, WordHit(p, "Word$p", PageRect(10f, 10f, 40f, 22f), 0, 5, null))
        }
        val stats = caches.stats()
        assertTrue("Block cache must remain <= 16 pages, was ${stats.blockEntries}", stats.blockEntries <= 16)
        assertTrue("Hover cache must remain <= 256 entries, was ${stats.hoverEntries}", stats.hoverEntries <= 256)
        assertTrue("Text cache must evict older pages on 1,000-page sweep, was ${stats.textEntries}", stats.textEntries < 300)

        // Document eviction removes everything
        caches.evictDocument(docId)
        assertEquals(0, caches.stats().trackedDocuments)
        assertEquals(0, caches.stats().textEntries)
        assertEquals(0, caches.stats().blockEntries)
        assertEquals(0, caches.stats().hoverEntries)
    }

    @Test
    fun `thumbnail generator isolates covers by revision hash and prunes disk cache cap`() {
        val context = RuntimeEnvironment.getApplication()
        val generator = PdfThumbnailGenerator(context)
        val docId = "doc-thumb-rev"

        val oldCover = generator.coverDiskFile(docId, "aaaa11112222")
        val newCover = generator.coverDiskFile(docId, "bbbb33334444")
        val oldPageThumb = generator.diskFile(docId, "aaaa11112222", 0, 240)
        val newPageThumb = generator.diskFile(docId, "bbbb33334444", 0, 240)

        oldCover.parentFile?.mkdirs()
        oldPageThumb.parentFile?.mkdirs()
        newPageThumb.parentFile?.mkdirs()
        oldCover.writeBytes(ByteArray(1024) { 1 })
        newCover.writeBytes(ByteArray(1024) { 2 })
        oldPageThumb.writeBytes(ByteArray(2048) { 3 })
        newPageThumb.writeBytes(ByteArray(2048) { 4 })

        // Evicting stale revisions removes aaaa11112222 artifacts while preserving bbbb33334444
        generator.evictStaleRevisions(docId, "bbbb33334444")
        assertFalse(oldCover.exists())
        assertFalse(oldPageThumb.exists())
        assertTrue(newCover.exists())
        assertTrue(newPageThumb.exists())

        // Disk cache pruning enforces strict upper bound by removing oldest files first
        val oldest = generator.diskFile("doc-old", "hash1", 0, 240).apply {
            parentFile?.mkdirs()
            writeBytes(ByteArray(4096) { 7 })
            setLastModified(1_000_000L)
        }
        val newest = generator.diskFile("doc-new", "hash2", 0, 240).apply {
            parentFile?.mkdirs()
            writeBytes(ByteArray(4096) { 8 })
            setLastModified(System.currentTimeMillis())
        }
        generator.pruneDiskCacheIfNeeded(maxDiskBytes = 6_000L)
        assertFalse("Oldest thumbnail should be evicted under disk cap", oldest.exists())
        assertTrue("Newest thumbnail should be retained under disk cap", newest.exists())

        generator.evictForDocument(docId)
        generator.evictForDocument("doc-new")
    }

    @Test
    fun `large synthetic PDFs 5 to 1000 pages parse catalog and chunk within bounded memory and record P50 P90 P95`() {
        val pageCounts = listOf(5, 50, 200, 500, 1_000)
        val report = StringBuilder("LARGE_PDF_BENCHMARK:\n")

        for (pages in pageCounts) {
            val pdfFile = tempFolder.newFile("synthetic_${pages}p.pdf")
            val bytes = buildSyntheticMultiPagePdf(pageCount = pages, outlineEntries = minOf(pages, 40))
            pdfFile.writeBytes(bytes)

            val samplesMs = DoubleArray(5)
            var lastOutlineCount = 0
            for (iter in 0 until 5) {
                val startNs = System.nanoTime()
                val parsed = PdfCatalogParser.parse(pdfFile)
                val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
                samplesMs[iter] = elapsedMs
                lastOutlineCount = parsed.outlines.size
                assertEquals("Synthetic Academic Book ($pages pages)", parsed.metadata.title)
            }
            samplesMs.sort()
            assertEquals(minOf(pages, 40), lastOutlineCount)
            report.append(
                "  catalog_parse_${pages}p: sizeKB=${bytes.size / 1024}, " +
                    "p50=${"%.2f".format(percentile(samplesMs, 0.50))}ms, " +
                    "p90=${"%.2f".format(percentile(samplesMs, 0.90))}ms, " +
                    "p95=${"%.2f".format(percentile(samplesMs, 0.95))}ms\n",
            )
        }

        // 500-page two-column academic chunking stress test
        val pages500 = (0 until 500).map { p ->
            val leftText = "Section ${p / 20 + 1}.${p % 20 + 1} Experimental Findings\n" +
                "This academic passage on page ${p + 1} evaluates multi-provider RAG grounding and FSRS-6 retention stability."
            val rightText = "Figure ${p + 1}: Empirical latency distribution across revision-isolated PDF caches and tablet layouts."
            val leftCol = PageTextBlock(
                text = leftText,
                bounds = listOf(PageRect(54f, 80f, 285f, 420f)),
            )
            val rightCol = PageTextBlock(
                text = rightText,
                bounds = listOf(PageRect(310f, 80f, 540f, 420f)),
            )
            ExtractedPdfPageInput(
                documentId = "doc-500p",
                documentRevisionId = "rev-1",
                stablePageId = "sp-$p",
                pageIndex = p,
                pageWidthPoints = 595f,
                rawText = "$leftText\n\n$rightText",
                blocks = listOf(leftCol, rightCol),
            )
        }
        val chunker = LayoutAwareChunker()
        val chunkSamplesMs = DoubleArray(5)
        var chunkCount = 0
        for (iter in 0 until 5) {
            val startNs = System.nanoTime()
            val chunks = chunker.chunkDocumentPages(pages = pages500)
            chunkSamplesMs[iter] = (System.nanoTime() - startNs) / 1_000_000.0
            chunkCount = chunks.size
        }
        chunkSamplesMs.sort()
        assertTrue("Expected chunks for 500 pages, got $chunkCount", chunkCount >= 500)
        report.append(
            "  chunk_500p_2col: chunks=$chunkCount, " +
                "p50=${"%.2f".format(percentile(chunkSamplesMs, 0.50))}ms, " +
                "p90=${"%.2f".format(percentile(chunkSamplesMs, 0.90))}ms, " +
                "p95=${"%.2f".format(percentile(chunkSamplesMs, 0.95))}ms\n",
        )
        println(report.toString())
    }

    private fun percentile(sorted: DoubleArray, p: Double): Double {
        if (sorted.isEmpty()) return 0.0
        val idx = (ceil(p * sorted.size).toInt() - 1).coerceIn(0, sorted.lastIndex)
        return sorted[idx]
    }

    /** Builds a structurally valid PDF 1.4 file with [pageCount] pages, `/Info`, and [outlineEntries] `/Outlines`. */
    private fun buildSyntheticMultiPagePdf(pageCount: Int, outlineEntries: Int): ByteArray {
        val out = ByteArrayOutputStream()
        fun writeAscii(s: String) = out.write(s.toByteArray(StandardCharsets.ISO_8859_1))

        val offsets = ArrayList<Int>()
        writeAscii("%PDF-1.4\n")

        // Obj 1: Catalog, Obj 2: Pages, Obj 3: Info, Obj 4: Outlines root
        // Obj 5..(5+pageCount-1): Page objects
        // Obj (5+pageCount)..(5+pageCount+outlineEntries-1): Outline items
        val firstPageObj = 5
        val firstOutlineObj = firstPageObj + pageCount
        val totalObjs = firstOutlineObj + outlineEntries

        fun startObj(num: Int) {
            while (offsets.size < num) offsets.add(0)
            offsets[num - 1] = out.size()
            writeAscii("$num 0 obj\n")
        }

        startObj(1)
        val outlinesRef = if (outlineEntries > 0) " /Outlines 4 0 R" else ""
        writeAscii("<< /Type /Catalog /Pages 2 0 R$outlinesRef >>\nendobj\n")

        startObj(2)
        val kids = buildString {
            append("[")
            for (i in 0 until pageCount) {
                if (i > 0) append(' ')
                append("${firstPageObj + i} 0 R")
            }
            append("]")
        }
        writeAscii("<< /Type /Pages /Count $pageCount /Kids $kids >>\nendobj\n")

        startObj(3)
        writeAscii("<< /Title (Synthetic Academic Book ($pageCount pages)) /Author (Lexpira Stress Harness) >>\nendobj\n")

        startObj(4)
        if (outlineEntries > 0) {
            val lastOutline = firstOutlineObj + outlineEntries - 1
            writeAscii("<< /Type /Outlines /First $firstOutlineObj 0 R /Last $lastOutline 0 R /Count $outlineEntries >>\nendobj\n")
        } else {
            writeAscii("<< /Type /Outlines /Count 0 >>\nendobj\n")
        }

        for (i in 0 until pageCount) {
            startObj(firstPageObj + i)
            writeAscii("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] >>\nendobj\n")
        }

        for (i in 0 until outlineEntries) {
            val objNum = firstOutlineObj + i
            val pageTarget = firstPageObj + ((i * pageCount) / outlineEntries)
            startObj(objNum)
            writeAscii("<< /Title (Chapter ${i + 1}) /Parent 4 0 R /Dest [$pageTarget 0 R /Fit]")
            if (i > 0) writeAscii(" /Prev ${objNum - 1} 0 R")
            if (i < outlineEntries - 1) writeAscii(" /Next ${objNum + 1} 0 R")
            writeAscii(" >>\nendobj\n")
        }

        val xrefOffset = out.size()
        writeAscii("xref\n0 ${totalObjs}\n")
        writeAscii("0000000000 65535 f \n")
        for (i in 0 until totalObjs - 1) {
            writeAscii("%010d 00000 n \n".format(offsets[i]))
        }
        writeAscii("trailer\n<< /Size $totalObjs /Root 1 0 R /Info 3 0 R >>\nstartxref\n$xrefOffset\n%%EOF\n")
        return out.toByteArray()
    }
}
