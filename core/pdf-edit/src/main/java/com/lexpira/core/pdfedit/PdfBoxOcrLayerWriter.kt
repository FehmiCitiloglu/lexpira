package com.lexpira.core.pdfedit

import android.content.Context
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.util.Matrix
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.PI

/**
 * Writes a real, standards-compliant invisible selectable/searchable text layer (`3 Tr` /
 * [RenderingMode.NEITHER]) onto scanned PDF pages using `PDFBox-Android 2.0.27.0`.
 *
 * Guarantees (Master Prompt §21):
 * - Preserves original scanned page imagery pixel-for-pixel (appends invisible text stream only).
 * - Positions recognized words accurately in PDF page coordinates, honoring `/CropBox` & `/Rotate`.
 * - Uses embedded subset Unicode TTF (`PDType0Font`) whenever available so Turkish & Latin-Extended
 *   words extract accurately with independent PDF text extractors (`PDFTextStripper`).
 * - Avoids duplicating text on pages that already contain embedded digital text unless explicitly forced.
 * - Preserves two-column academic reading order supplied by [AcademicOcrReadingOrder].
 */
@Singleton
class PdfBoxOcrLayerWriter @Inject constructor(
    @ApplicationContext private val context: Context?,
) : PdfOcrLayerWriter {

    private val scratchDir: File? get() = context?.cacheDir?.let { File(it, "pdfbox-scratch") }

    override suspend fun writeSearchableTextLayers(
        sourceFile: File,
        outputFile: File,
        pages: List<OcrPageLayerInput>,
        password: String?,
    ): AppResult<OcrLayerWriteReport> = withContext(Dispatchers.IO) {
        PdfBoxBootstrap.ensureInitialized(context)
        if (runCatching { sourceFile.canonicalPath == outputFile.canonicalPath }.getOrDefault(false)) {
            return@withContext AppResult.Err(AppError.Storage("OCR searchable PDF output must differ from source file"))
        }
        if (pages.isEmpty()) {
            return@withContext AppResult.Err(AppError.Storage("No OCR page data provided"))
        }

        runCatching {
            PdfBoxBootstrap.loadDocument(sourceFile, password, scratchDir).use { doc ->
                if (doc.isEncrypted && doc.currentAccessPermission?.canModify() == false) {
                    return@withContext AppResult.Err(
                        AppError.DocumentProtected("Document permissions do not allow adding a searchable text layer."),
                    )
                }

                val combinedSample = pages.joinToString(" ") { p ->
                    p.words.joinToString(" ") { it.text }.ifBlank { p.fullText }
                }
                val resolvedFont = PdfBoxBootstrap.resolveFont(
                    doc = doc,
                    context = context,
                    choice = PdfFontChoice.UNICODE_SANS,
                    sampleText = combinedSample,
                )

                val warnings = mutableListOf<String>()
                if (resolvedFont.substituted && resolvedFont.substitutionNote != null) {
                    warnings += resolvedFont.substitutionNote
                }

                var pagesWritten = 0
                var pagesSkippedExisting = 0
                var totalWordsWritten = 0

                for (layer in pages) {
                    if (layer.pageIndex !in 0 until doc.numberOfPages) continue
                    val page = doc.getPage(layer.pageIndex)

                    if (!layer.forceEvenIfEmbeddedTextExists && hasSubstantialEmbeddedText(doc, layer.pageIndex)) {
                        pagesSkippedExisting++
                        continue
                    }

                    val box = PdfCoordinateTransform.boxInfoFor(page)
                    val ordered = if (layer.words.isNotEmpty()) {
                        AcademicOcrReadingOrder.sort(layer.words, box.visualWidth).orderedWords
                    } else {
                        synthesizeWordsFromPlainText(layer.fullText, box.visualWidth, box.visualHeight)
                    }
                    if (ordered.isEmpty()) continue

                    val writtenOnPage = writeInvisibleWordsToPage(
                        doc = doc,
                        page = page,
                        box = box,
                        words = ordered,
                        resolvedFont = resolvedFont,
                    )
                    if (writtenOnPage > 0) {
                        pagesWritten++
                        totalWordsWritten += writtenOnPage
                    }
                }

                outputFile.parentFile?.mkdirs()
                val staging = File(outputFile.parentFile, ".${outputFile.name}.${System.nanoTime()}.tmp")
                try {
                    if (doc.isEncrypted) doc.isAllSecurityToBeRemoved = true
                    doc.save(staging)
                    if (outputFile.exists()) outputFile.delete()
                    if (!staging.renameTo(outputFile)) {
                        staging.copyTo(outputFile, overwrite = true)
                        staging.delete()
                    }
                } catch (e: Exception) {
                    runCatching { staging.delete() }
                    throw e
                }

                AppResult.Ok(
                    OcrLayerWriteReport(
                        pagesProcessed = pages.size,
                        pagesWritten = pagesWritten,
                        pagesSkippedExistingText = pagesSkippedExisting,
                        wordsWritten = totalWordsWritten,
                        fontEmbeddedUnicode = resolvedFont.isEmbeddedUnicode,
                        warnings = warnings,
                    ),
                )
            }
        }.getOrElse { err ->
            AppResult.Err(AppError.Storage("Failed to write searchable OCR text layer: ${err.message}", err))
        }
    }

    private fun hasSubstantialEmbeddedText(doc: PDDocument, pageIndex: Int): Boolean {
        val text = runCatching {
            PDFTextStripper().apply {
                startPage = pageIndex + 1
                endPage = pageIndex + 1
            }.getText(doc)
        }.getOrDefault("")
        return text.count { it.isLetterOrDigit() } >= EXISTING_TEXT_THRESHOLD_CHARS
    }

    private fun writeInvisibleWordsToPage(
        doc: PDDocument,
        page: PDPage,
        box: PdfCoordinateTransform.PageBoxInfo,
        words: List<OcrWordBox>,
        resolvedFont: PdfBoxBootstrap.ResolvedFont,
    ): Int {
        var count = 0
        PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
            cs.saveGraphicsState()
            // Invisible text rendering mode (`3 Tr` in PDF ISO-32000 §9.3.6): selectable & searchable
            // without painting visible glyphs over the underlying scanned image.
            cs.setRenderingMode(RenderingMode.NEITHER)

            for (word in words) {
                val safeWord = sanitizeWordForFont(word.text.trim(), resolvedFont.font)
                if (safeWord.isEmpty()) continue
                val r = word.rect
                val visualHeight = (r.bottom - r.top).coerceIn(4f, 120f)
                val visualWidth = (r.right - r.left).coerceAtLeast(2f)
                val fontSize = (visualHeight * 0.85f).coerceIn(4f, 96f)

                val measuredWidth = runCatching {
                    resolvedFont.font.getStringWidth(safeWord) / 1000f * fontSize
                }.getOrDefault(visualWidth).coerceAtLeast(1f)
                val hScalePercent = ((visualWidth / measuredWidth) * 100f).coerceIn(30f, 300f)

                // Anchor baseline slightly above bottom of the word bounding box in visual space.
                val baselineVisualY = r.bottom - visualHeight * 0.15f
                val (pdfX, pdfY) = PdfCoordinateTransform.visualToPdfPoint(box, r.left, baselineVisualY)

                cs.beginText()
                cs.setFont(resolvedFont.font, fontSize)
                cs.setHorizontalScaling(hScalePercent)
                val textMatrix = when (box.rotationDegrees) {
                    90 -> Matrix.getRotateInstance(PI / 2.0, pdfX, pdfY)
                    180 -> Matrix.getRotateInstance(PI, pdfX, pdfY)
                    270 -> Matrix.getRotateInstance(3.0 * PI / 2.0, pdfX, pdfY)
                    else -> Matrix.getTranslateInstance(pdfX, pdfY)
                }
                cs.setTextMatrix(textMatrix)
                cs.showText("$safeWord ")
                cs.endText()
                count++
            }
            cs.restoreGraphicsState()
        }
        return count
    }

    private fun sanitizeWordForFont(raw: String, font: com.tom_roush.pdfbox.pdmodel.font.PDFont): String {
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            if (ch.isISOControl()) continue
            val ok = runCatching { font.encode(ch.toString()) }.isSuccess
            if (ok) sb.append(ch)
        }
        return sb.toString()
    }

    private fun synthesizeWordsFromPlainText(text: String, pageW: Float, pageH: Float): List<OcrWordBox> {
        val lines = text.lines().filter { it.isNotBlank() }
        if (lines.isEmpty()) return emptyList()
        val marginX = 36f
        val lineH = ((pageH - 72f) / lines.size.coerceAtLeast(1)).coerceIn(10f, 18f)
        val out = mutableListOf<OcrWordBox>()
        for ((li, line) in lines.withIndex()) {
            val tokens = line.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            val stepX = ((pageW - marginX * 2f) / tokens.size.coerceAtLeast(1)).coerceAtLeast(24f)
            val top = (36f + li * lineH).coerceAtMost(pageH - 18f)
            for ((ti, tok) in tokens.withIndex()) {
                val left = (marginX + ti * stepX).coerceAtMost(pageW - 24f)
                val right = (left + stepX * 0.9f).coerceAtMost(pageW - marginX)
                out += OcrWordBox(
                    text = tok,
                    rect = PdfPageRectDto(left, top, right.coerceAtLeast(left + 8f), top + lineH * 0.85f),
                    lineIndex = li,
                )
            }
        }
        return out
    }

    companion object {
        private const val EXISTING_TEXT_THRESHOLD_CHARS = 24
    }
}
