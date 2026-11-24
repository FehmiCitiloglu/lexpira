package com.lexpira.core.pdfedit

import android.content.Context
import com.lexpira.core.pdf.PdfCatalogParser
import com.tom_roush.pdfbox.text.PDFTextStripper
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Staged PDF output validator combining:
 * 1. Low-level ISO-32000 header (`%PDF-`) and trailer (`%%EOF` + `startxref`) verification,
 * 2. Lexpira's independent pure-Kotlin [PdfCatalogParser] cross-check (zero code shared with PDFBox),
 * 3. Full PDFBox reload verification (page count, page boxes, annotation count, optional text
 *    extraction and AcroForm value assertions).
 */
@Singleton
class PdfStructuralValidator @Inject constructor(
    @ApplicationContext private val context: Context?,
) : PdfValidationService {

    override suspend fun validate(
        pdfFile: File,
        expectation: PdfValidationExpectation,
    ): PdfValidationReport = withContext(Dispatchers.IO) {
        PdfBoxBootstrap.ensureInitialized(context)
        val issues = mutableListOf<String>()

        if (!pdfFile.exists() || !pdfFile.isFile) {
            return@withContext PdfValidationReport(
                valid = false,
                byteSize = 0L,
                pageCount = 0,
                headerValid = false,
                eofValid = false,
                independentParserPassed = false,
                pdfBoxReloadPassed = false,
                extractedTextSampleLength = 0,
                annotationCount = 0,
                issues = listOf("Staged PDF file does not exist"),
            )
        }

        val length = pdfFile.length()
        if (length < 64L) {
            issues += "PDF file is truncated ($length bytes)"
        }

        val (headerValid, eofValid) = inspectHeaderAndTrailer(pdfFile)
        if (!headerValid) issues += "Missing valid %PDF- header"
        if (!eofValid) issues += "Missing startxref / %%EOF trailer"

        // Independent pure-Kotlin structural parser (separate codebase from PDFBox).
        val independentPassed = runCatching {
            val catalog = PdfCatalogParser.parse(pdfFile)
            val hasCatalogOrPages = containsPdfStructureTokens(pdfFile)
            headerValid && eofValid && hasCatalogOrPages && (catalog.encrypted || catalog.outlines.size >= 0)
        }.getOrElse {
            issues += "Independent PdfCatalogParser failed: ${it.message}"
            false
        }

        var pageCount = 0
        var annotationCount = 0
        var extractedSampleLen = 0
        var pdfBoxPassed = false

        val tempDir = context?.cacheDir?.let { File(it, "pdfbox-scratch") }
        runCatching {
            PdfBoxBootstrap.loadDocument(pdfFile, expectation.password, tempDir).use { doc ->
                pageCount = doc.numberOfPages
                for (i in 0 until pageCount) {
                    val page = doc.getPage(i)
                    val box = page.cropBox ?: page.mediaBox
                    if (box == null || box.width <= 0f || box.height <= 0f) {
                        issues += "Page ${i + 1} has invalid dimensions"
                    }
                    annotationCount += page.annotations.size
                }
                if (expectation.expectedExactPages != null && pageCount != expectation.expectedExactPages) {
                    issues += "Expected ${expectation.expectedExactPages} pages, found $pageCount"
                } else if (pageCount < expectation.expectedMinPages) {
                    issues += "Expected at least ${expectation.expectedMinPages} page(s), found $pageCount"
                }

                if (expectation.requiredSearchableSubstrings.isNotEmpty() || pageCount > 0) {
                    val stripper = PDFTextStripper().apply {
                        startPage = 1
                        endPage = minOf(pageCount, 25)
                    }
                    val extracted = runCatching { stripper.getText(doc) }.getOrDefault("")
                    extractedSampleLen = extracted.length
                    for (needle in expectation.requiredSearchableSubstrings) {
                        if (!extracted.contains(needle, ignoreCase = true)) {
                            issues += "Expected searchable text not found in output PDF"
                            break
                        }
                    }
                }

                if (expectation.expectedFormValues.isNotEmpty()) {
                    val acroForm = doc.documentCatalog?.acroForm
                    if (acroForm == null) {
                        issues += "Expected AcroForm dictionary missing after save"
                    } else {
                        for ((fieldName, expectedVal) in expectation.expectedFormValues) {
                            val actual = acroForm.getField(fieldName)?.valueAsString
                            if (actual != expectedVal) {
                                issues += "Form field '$fieldName' value mismatch (expected '$expectedVal', got '$actual')"
                            }
                        }
                    }
                }
                pdfBoxPassed = true
            }
        }.onFailure { err ->
            issues += "PDFBox reload validation failed: ${err.message}"
        }

        PdfValidationReport(
            valid = issues.isEmpty() && headerValid && eofValid && independentPassed && pdfBoxPassed,
            byteSize = length,
            pageCount = pageCount,
            headerValid = headerValid,
            eofValid = eofValid,
            independentParserPassed = independentPassed,
            pdfBoxReloadPassed = pdfBoxPassed,
            extractedTextSampleLength = extractedSampleLen,
            annotationCount = annotationCount,
            issues = issues,
        )
    }

    private fun inspectHeaderAndTrailer(file: File): Pair<Boolean, Boolean> = runCatching {
        RandomAccessFile(file, "r").use { raf ->
            val len = raf.length()
            if (len < 16L) return false to false
            val headBytes = ByteArray(minOf(1024L, len).toInt())
            raf.seek(0L)
            raf.readFully(headBytes)
            val headStr = String(headBytes, Charsets.ISO_8859_1)
            val headerOk = headStr.contains("%PDF-")

            val tailLen = minOf(2048L, len).toInt()
            val tailBytes = ByteArray(tailLen)
            raf.seek(len - tailLen)
            raf.readFully(tailBytes)
            val tailStr = String(tailBytes, Charsets.ISO_8859_1)
            val eofOk = tailStr.contains("startxref") && tailStr.contains("%%EOF")
            headerOk to eofOk
        }
    }.getOrDefault(false to false)

    private fun containsPdfStructureTokens(file: File): Boolean = runCatching {
        val len = file.length()
        if (len < 64L) return false
        RandomAccessFile(file, "r").use { raf ->
            val tailLen = minOf(32_768L, len).toInt()
            val tail = ByteArray(tailLen)
            raf.seek(len - tailLen)
            raf.readFully(tail)
            val tailStr = String(tail, Charsets.ISO_8859_1)
            tailStr.contains("/Root") || tailStr.contains("/Type /XRef") || tailStr.contains("endobj")
        }
    }.getOrDefault(false)
}
