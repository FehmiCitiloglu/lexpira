package com.lexpira.core.pdf

import android.graphics.Bitmap
import android.graphics.Rect
import androidx.annotation.WorkerThread
import androidx.pdf.ExperimentalPdfApi
import androidx.pdf.ocr.OcrProvider
import androidx.pdf.ocr.OcrResult
import androidx.pdf.ocr.OcrText
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Pixel-space recognized word returned by an on-device OCR backend.
 * Decouples `:core:pdf` from ML Kit directly while remaining trivial to wire from
 * `:feature:reader` via `LanguageTools.recognize(...)`.
 */
data class RecognizedOcrToken(
    val text: String,
    val boundsPx: Rect,
)

/**
 * Consent-gated `androidx.pdf.ocr.OcrProvider` bridge for `PdfView.setOcrProvider(...)`.
 *
 * Guarantees:
 * - Never initializes or executes OCR unless [isConsentGranted] returns `true` at call time.
 * - Returns `null` immediately when consent is revoked or the provider is closed.
 * - Produces spatial [OcrResult] supporting full-text selection, word hit-testing,
 *   range selection, and case-insensitive search highlights on scanned PDFs.
 */
@OptIn(ExperimentalPdfApi::class)
class ConsentGatedPdfOcrProvider(
    private val isConsentGranted: () -> Boolean,
    private val recognizeBitmap: suspend (Bitmap) -> List<RecognizedOcrToken>,
) : OcrProvider {

    @Volatile
    private var closed: Boolean = false

    override suspend fun recognizeText(image: Bitmap): OcrResult? {
        if (closed || !isConsentGranted()) return null
        if (image.isRecycled || image.width <= 0 || image.height <= 0) return null
        val tokens = runCatching { recognizeBitmap(image) }.getOrNull().orEmpty()
        if (closed || !isConsentGranted() || tokens.isEmpty()) return null
        return SpatialOcrResult(tokens)
    }

    override fun close() {
        closed = true
    }
}

@OptIn(ExperimentalPdfApi::class)
internal class SpatialOcrResult(
    private val tokens: List<RecognizedOcrToken>,
) : OcrResult {

    private val orderedTokens: List<RecognizedOcrToken> = tokens.sortedWith(
        compareBy<RecognizedOcrToken> { it.boundsPx.top / LINE_BUCKET_PX }
            .thenBy { it.boundsPx.left },
    )

    private val fullText: String
    private val tokenSpans: List<TokenSpan>

    init {
        val sb = StringBuilder()
        val spans = ArrayList<TokenSpan>(orderedTokens.size)
        orderedTokens.forEachIndexed { idx, token ->
            if (idx > 0) sb.append(' ')
            val start = sb.length
            sb.append(token.text)
            spans += TokenSpan(token, start, sb.length)
        }
        fullText = sb.toString()
        tokenSpans = spans
    }

    override fun getAllText(): OcrText =
        OcrText(fullText, mergeLineBounds(orderedTokens.map { it.boundsPx }))

    override fun getText(startX: Int, startY: Int, endX: Int, endY: Int): OcrText {
        if (orderedTokens.isEmpty()) return OcrText("", emptyList())
        val startIdx = nearestTokenIndex(startX, startY)
        val endIdx = nearestTokenIndex(endX, endY)
        val low = min(startIdx, endIdx)
        val high = max(startIdx, endIdx)
        val slice = orderedTokens.subList(low, high + 1)
        val text = slice.joinToString(" ") { it.text }
        return OcrText(text, mergeLineBounds(slice.map { it.boundsPx }))
    }

    override fun getWordAt(x: Int, y: Int): OcrText? {
        val direct = orderedTokens.firstOrNull { it.boundsPx.contains(x, y) }
            ?: orderedTokens.firstOrNull { rect ->
                x in (rect.boundsPx.left - HIT_SLOP_PX)..(rect.boundsPx.right + HIT_SLOP_PX) &&
                    y in (rect.boundsPx.top - HIT_SLOP_PX)..(rect.boundsPx.bottom + HIT_SLOP_PX)
            }
            ?: return null
        return OcrText(direct.text, listOf(Rect(direct.boundsPx)))
    }

    @WorkerThread
    override fun getSearchBounds(searchTerm: String, ignoreCase: Boolean): List<List<Rect>> {
        val needle = searchTerm.trim()
        if (needle.isEmpty() || fullText.isEmpty()) return emptyList()
        val matches = mutableListOf<List<Rect>>()
        var searchFrom = 0
        while (searchFrom < fullText.length) {
            val foundAt = fullText.indexOf(needle, startIndex = searchFrom, ignoreCase = ignoreCase)
            if (foundAt < 0) break
            val foundEnd = foundAt + needle.length
            val overlapping = tokenSpans
                .filter { it.end > foundAt && it.start < foundEnd }
                .map { Rect(it.token.boundsPx) }
            if (overlapping.isNotEmpty()) {
                matches += mergeLineBounds(overlapping)
            }
            searchFrom = foundAt + max(1, needle.length)
        }
        return matches
    }

    private fun nearestTokenIndex(x: Int, y: Int): Int {
        var bestIdx = 0
        var bestDist = Long.MAX_VALUE
        orderedTokens.forEachIndexed { idx, token ->
            val cx = (token.boundsPx.left + token.boundsPx.right) / 2
            val cy = (token.boundsPx.top + token.boundsPx.bottom) / 2
            val dx = (cx - x).toLong()
            val dy = (cy - y).toLong() * 3L // prefer same visual line
            val dist = dx * dx + dy * dy
            if (dist < bestDist) {
                bestDist = dist
                bestIdx = idx
            }
        }
        return bestIdx
    }

    private fun mergeLineBounds(rects: List<Rect>): List<Rect> {
        if (rects.size <= 1) return rects.map { Rect(it) }
        val merged = mutableListOf<Rect>()
        rects.forEach { r ->
            val last = merged.lastOrNull()
            if (last != null && abs(last.centerY() - r.centerY()) <= LINE_BUCKET_PX && r.left >= last.left - 8) {
                last.union(r)
            } else {
                merged += Rect(r)
            }
        }
        return merged
    }

    private data class TokenSpan(
        val token: RecognizedOcrToken,
        val start: Int,
        val end: Int,
    )

    private companion object {
        const val LINE_BUCKET_PX = 18
        const val HIT_SLOP_PX = 6
    }
}
