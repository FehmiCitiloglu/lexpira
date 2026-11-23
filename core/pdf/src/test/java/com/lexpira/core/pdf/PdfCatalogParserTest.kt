package com.lexpira.core.pdf

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.Deflater

class PdfCatalogParserTest {

    @Test
    fun `parses classic xref pdf with hierarchical outlines, GoTo action, UTF-16BE title, and Info metadata`() {
        val pdfBytes = buildClassicPdfWithOutlines()
        val result = PdfCatalogParser.parse(pdfBytes)

        assertFalse(result.encrypted)
        assertEquals("Academic Monograph", result.metadata.title)
        assertEquals("Dr. Ada Lovelace", result.metadata.author)
        assertEquals("Computer Science", result.metadata.subject)
        assertTrue(result.metadata.xmpRaw?.contains("dc:title") == true)

        assertEquals(2, result.outlines.size)
        val ch1 = result.outlines[0]
        assertEquals("1. Introduction", ch1.title)
        assertEquals(0, ch1.pageIndex)
        assertEquals(0, ch1.level)
        assertEquals(1, ch1.children.size)

        val sec11 = ch1.children[0]
        assertEquals("1.1 Özet & Yöntem", sec11.title)
        assertEquals(1, sec11.pageIndex)
        assertEquals(1, sec11.level)

        val ch2 = result.outlines[1]
        assertEquals("2. Conclusion", ch2.title)
        assertEquals(2, ch2.pageIndex)
        assertEquals(0, ch2.level)
    }

    @Test
    fun `parses PDF 1_5 XRef stream with PNG predictor and ObjStm compressed outlines`() {
        val pdfBytes = buildPdf15CompressedOutlines()
        val result = PdfCatalogParser.parse(pdfBytes)

        assertFalse(result.encrypted)
        assertEquals(1, result.outlines.size)
        assertEquals("Compressed Chapter", result.outlines[0].title)
        assertEquals(1, result.outlines[0].pageIndex)
    }

    @Test
    fun `returns encrypted flag and empty outlines cleanly for encrypted trailer`() {
        val pdfBytes = buildMinimalEncryptedPdf()
        val result = PdfCatalogParser.parse(pdfBytes)
        assertTrue(result.encrypted)
        assertTrue(result.outlines.isEmpty())
    }

    @Test
    fun `handles corrupt and truncated inputs safely without throwing`() {
        assertTrue(PdfCatalogParser.parse(ByteArray(0)).outlines.isEmpty())
        assertTrue(PdfCatalogParser.parse("not a pdf at all".toByteArray()).outlines.isEmpty())
        assertTrue(PdfCatalogParser.parse("%PDF-1.7\nstartxref\n999999\n%%EOF".toByteArray()).outlines.isEmpty())
    }

    @Test
    fun `heuristic toc extractor detects numbered sections and canonical academic headings`() = runTest {
        val pages = listOf(
            "Title of Paper\nAbstract\nWe study distributed systems.\n1. Introduction\nThis paper explores...",
            "1.1 Motivation\nHere is why it matters.\n2. Methods\nWe describe the pipeline.\n2.1 Data Collection\nDetails follow.",
            "3. Results\nEverything worked well.\nReferences\n[1] Smith et al.",
        )
        val toc = HeuristicTocExtractor.extract(pageCount = pages.size) { idx -> pages[idx] }
        assertTrue("Expected top-level sections, got $toc", toc.size >= 4)
        assertEquals("Abstract", toc[0].title)
        assertEquals(0, toc[0].pageIndex)

        val intro = toc.first { it.title == "1 Introduction" }
        assertEquals(0, intro.pageIndex)
        assertEquals(1, intro.children.size)
        assertEquals("1.1 Motivation", intro.children[0].title)
        assertEquals(1, intro.children[0].pageIndex)

        val methods = toc.first { it.title == "2 Methods" }
        assertEquals(1, methods.children.size)
        assertEquals("2.1 Data Collection", methods.children[0].title)

        assertTrue(toc.any { it.title == "References" && it.pageIndex == 2 })
    }

    // ---- Synthetic valid PDF builders ------------------------------------------

    private fun buildClassicPdfWithOutlines(): ByteArray {
        val utf16TitleHex = buildString {
            append("FEFF")
            for (ch in "1.1 Özet & Yöntem") {
                append(String.format("%04X", ch.code))
            }
        }
        val xmp = """<?xpacket begin="" id="W5M0MpCehiHzreSzNTczkc9d"?><x:xmpmeta><rdf:RDF><dc:title>Academic Monograph</dc:title></rdf:RDF></x:xmpmeta>"""

        val objects = listOf(
            1 to "<< /Type /Catalog /Pages 2 0 R /Outlines 6 0 R /Metadata 11 0 R /Names << /Dests << /Names [(sec2) [5 0 R /Fit]] >> >> >>",
            2 to "<< /Type /Pages /Kids [3 0 R 4 0 R 5 0 R] /Count 3 >>",
            3 to "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] >>",
            4 to "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] >>",
            5 to "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] >>",
            6 to "<< /Type /Outlines /First 7 0 R /Last 9 0 R /Count 3 >>",
            7 to "<< /Title (1. Introduction) /Parent 6 0 R /Next 9 0 R /First 8 0 R /Last 8 0 R /Dest [3 0 R /XYZ 0 792 0] >>",
            8 to "<< /Title <$utf16TitleHex> /Parent 7 0 R /A << /S /GoTo /D [4 0 R /Fit] >> >>",
            9 to "<< /Title (2. Conclusion) /Parent 6 0 R /Prev 7 0 R /Dest (sec2) >>",
            10 to "<< /Title (Academic Monograph) /Author (Dr. Ada Lovelace) /Subject (Computer Science) >>",
            11 to "<< /Type /Metadata /Subtype /XML /Length ${xmp.toByteArray(StandardCharsets.UTF_8).size} >>\nstream\n$xmp\nendstream",
        )

        val out = ByteArrayOutputStream()
        fun writeAscii(s: String) = out.write(s.toByteArray(StandardCharsets.ISO_8859_1))

        writeAscii("%PDF-1.7\n")
        val offsets = LinkedHashMap<Int, Int>()
        for ((num, body) in objects) {
            offsets[num] = out.size()
            writeAscii("$num 0 obj\n$body\nendobj\n")
        }
        val xrefOffset = out.size()
        writeAscii("xref\n0 ${objects.size + 1}\n")
        writeAscii("0000000000 65535 f \n")
        for ((num, _) in objects) {
            writeAscii(String.format("%010d 00000 n \n", offsets[num]!!))
        }
        writeAscii("trailer\n<< /Size ${objects.size + 1} /Root 1 0 R /Info 10 0 R >>\n")
        writeAscii("startxref\n$xrefOffset\n%%EOF\n")
        return out.toByteArray()
    }

    private fun buildPdf15CompressedOutlines(): ByteArray {
        val out = ByteArrayOutputStream()
        fun writeAscii(s: String) = out.write(s.toByteArray(StandardCharsets.ISO_8859_1))

        writeAscii("%PDF-1.5\n")
        val offsets = HashMap<Int, Int>()

        // Uncompressed objects 1..4
        val uncompressed = listOf(
            1 to "<< /Type /Catalog /Pages 2 0 R /Outlines 5 0 R >>",
            2 to "<< /Type /Pages /Kids [3 0 R 4 0 R] /Count 2 >>",
            3 to "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] >>",
            4 to "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] >>",
        )
        for ((num, body) in uncompressed) {
            offsets[num] = out.size()
            writeAscii("$num 0 obj\n$body\nendobj\n")
        }

        // Compressed ObjStm (object 7) holding objects 5 (Outlines root) and 6 (Outline item)
        val obj5Str = "<< /Type /Outlines /First 6 0 R /Last 6 0 R /Count 1 >>"
        val obj6Str = "<< /Title (Compressed Chapter) /Parent 5 0 R /Dest [4 0 R /Fit] >>"
        val header = "5 0 6 ${obj5Str.length + 1} "
        val rawObjStm = (header + obj5Str + "\n" + obj6Str).toByteArray(StandardCharsets.ISO_8859_1)
        val compObjStm = deflate(rawObjStm)

        offsets[7] = out.size()
        writeAscii("7 0 obj\n<< /Type /ObjStm /N 2 /First ${header.length} /Filter /FlateDecode /Length ${compObjStm.size} >>\nstream\n")
        out.write(compObjStm)
        writeAscii("\nendstream\nendobj\n")

        // XRef stream (object 8) with /W [1 2 1] and PNG Up predictor (Predictor = 12, Columns = 4)
        val xrefOffset = out.size()
        val rows = listOf(
            byteArrayOf(0, 0, 0, 0), // 0: free
            xrefRow(1, offsets[1]!!, 0), // 1
            xrefRow(1, offsets[2]!!, 0), // 2
            xrefRow(1, offsets[3]!!, 0), // 3
            xrefRow(1, offsets[4]!!, 0), // 4
            xrefRow(2, 7, 0), // 5: compressed in ObjStm 7 idx 0
            xrefRow(2, 7, 1), // 6: compressed in ObjStm 7 idx 1
            xrefRow(1, offsets[7]!!, 0), // 7
            xrefRow(1, xrefOffset, 0), // 8: xref stream itself
        )
        val pngEncoded = encodePngUp(rows)
        val compXref = deflate(pngEncoded)

        writeAscii(
            "8 0 obj\n<< /Type /XRef /Size 9 /Root 1 0 R /W [1 2 1] /Filter /FlateDecode " +
                "/DecodeParms << /Predictor 12 /Columns 4 >> /Length ${compXref.size} >>\nstream\n",
        )
        out.write(compXref)
        writeAscii("\nendstream\nendobj\nstartxref\n$xrefOffset\n%%EOF\n")
        return out.toByteArray()
    }

    private fun buildMinimalEncryptedPdf(): ByteArray {
        val sb = StringBuilder()
        sb.append("%PDF-1.7\n")
        val off1 = sb.length
        sb.append("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")
        val xrefOff = sb.length
        sb.append("xref\n0 2\n0000000000 65535 f \n")
        sb.append(String.format("%010d 00000 n \n", off1))
        sb.append("trailer\n<< /Size 2 /Root 1 0 R /Encrypt << /Filter /Standard /V 2 >> >>\n")
        sb.append("startxref\n$xrefOff\n%%EOF\n")
        return sb.toString().toByteArray(StandardCharsets.ISO_8859_1)
    }

    private fun xrefRow(type: Int, field2: Int, field3: Int): ByteArray = byteArrayOf(
        type.toByte(),
        ((field2 shr 8) and 0xFF).toByte(),
        (field2 and 0xFF).toByte(),
        field3.toByte(),
    )

    private fun encodePngUp(rows: List<ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        var prev = ByteArray(rows.first().size)
        for (row in rows) {
            out.write(2) // PNG Up filter
            for (i in row.indices) {
                out.write(((row[i].toInt() - prev[i].toInt()) and 0xFF))
            }
            prev = row
        }
        return out.toByteArray()
    }

    private fun deflate(raw: ByteArray): ByteArray {
        val deflater = Deflater()
        deflater.setInput(raw)
        deflater.finish()
        val out = ByteArrayOutputStream()
        val buf = ByteArray(1024)
        while (!deflater.finished()) {
            val n = deflater.deflate(buf)
            if (n > 0) out.write(buf, 0, n)
        }
        deflater.end()
        return out.toByteArray()
    }
}
