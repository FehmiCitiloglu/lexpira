package com.lexpira.core.pdfedit

import android.graphics.Bitmap
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.OcrPageCacheEntity
import com.lexpira.core.dictionary.language.LanguageTools
import com.lexpira.core.dictionary.language.OcrPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class BatchOcrProgress(
    val running: Boolean = false,
    val documentId: String? = null,
    val completedPages: Int = 0,
    val totalPages: Int = 0,
    val currentPageIndex: Int = -1,
    val failedPages: Map<Int, String> = emptyMap(),
    val cancelled: Boolean = false,
)

data class CachedOcrPageResult(
    val documentId: String,
    val revisionId: String,
    val stablePageId: String?,
    val pageIndex: Int,
    val languageTag: String,
    val readingOrderMode: OcrReadingOrderMode,
    val extractedText: String,
    val words: List<OcrWordBox>,
    val averageConfidence: Float?,
    val userCorrected: Boolean,
    val updatedAt: Long,
)

/**
 * Coordinates document-level batch OCR over selected or all pages, revision-scoped Room
 * caching (`ocr_page_cache`), two-column academic reading-order sorting, user OCR correction
 * (never modifying scanned imagery or silently remapping saved vocabulary), and searchable PDF
 * text-layer generation via [PdfOcrLayerWriter].
 */
@Singleton
class PdfDocumentOcrCoordinator @Inject constructor(
    private val languageTools: LanguageTools,
    private val database: LexpiraDatabase,
    private val ocrLayerWriter: PdfOcrLayerWriter,
    private val validator: PdfValidationService,
    private val timeProvider: TimeProvider,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _progress = MutableStateFlow(BatchOcrProgress())
    val progress: StateFlow<BatchOcrProgress> = _progress.asStateFlow()

    /**
     * Runs bounded on-device OCR across [pageIndices] using [renderPage] to rasterize one page at
     * a time (never keeping multiple full-page bitmaps resident in memory).
     */
    suspend fun runBatchOcr(
        documentId: String,
        revisionId: String,
        pageIndices: List<Int>,
        languageTag: String = "en",
        renderPage: suspend (pageIndex: Int) -> Triple<Bitmap, Float, Float>?,
    ): AppResult<List<CachedOcrPageResult>> = withContext(Dispatchers.IO) {
        val uniquePages = pageIndices.distinct().sorted()
        if (uniquePages.isEmpty()) {
            return@withContext AppResult.Err(AppError.Storage("Select at least one page for OCR"))
        }

        val identitiesByPage = database.pdfEditDao()
            .activePageIdentities(documentId, revisionId)
            .associateBy { it.currentPageIndex }
        val results = mutableListOf<CachedOcrPageResult>()
        val failed = LinkedHashMap<Int, String>()

        _progress.value = BatchOcrProgress(
            running = true,
            documentId = documentId,
            completedPages = 0,
            totalPages = uniquePages.size,
            currentPageIndex = uniquePages.first(),
        )

        try {
            for ((idx, pageIndex) in uniquePages.withIndex()) {
                currentCoroutineContext().ensureActive()
                _progress.value = _progress.value.copy(
                    currentPageIndex = pageIndex,
                    completedPages = idx,
                )

                // Reuse cached revision-scoped OCR result when available.
                val existing = database.pdfEditDao().ocrPage(documentId, revisionId, pageIndex)
                if (existing != null) {
                    results += entityToResult(existing)
                    continue
                }

                val rendered = renderPage(pageIndex)
                if (rendered == null) {
                    failed[pageIndex] = "Could not render page ${pageIndex + 1} for OCR"
                    continue
                }
                val (bitmap, widthPts, heightPts) = rendered
                try {
                    val cacheKey = "$documentId:$revisionId:$pageIndex:$languageTag"
                    val ocrPage: OcrPage = languageTools.recognize(bitmap, widthPts, heightPts, cacheKey)
                    currentCoroutineContext().ensureActive()
                    val rawWords = ocrPage.words.mapIndexed { wi, w ->
                        OcrWordBox(
                            text = w.text,
                            rect = PdfPageRectDto(w.left, w.top, w.right, w.bottom),
                            confidence = null,
                            lineIndex = wi,
                        )
                    }
                    val sorted = AcademicOcrReadingOrder.sort(rawWords, widthPts)
                    val text = sorted.reconstructedText.ifBlank { ocrPage.text }
                    val now = timeProvider.nowMillis()
                    val stablePageId = identitiesByPage[pageIndex]?.stablePageId
                    val entity = OcrPageCacheEntity(
                        cacheKey = cacheKey,
                        documentId = documentId,
                        revisionId = revisionId,
                        stablePageId = stablePageId,
                        pageIndex = pageIndex,
                        languageTag = languageTag,
                        extractedText = text,
                        wordsJson = json.encodeToString(sorted.orderedWords),
                        averageConfidence = null,
                        readingOrderMode = sorted.readingOrderMode.name,
                        userCorrected = false,
                        updatedAt = now,
                    )
                    database.pdfEditDao().upsertOcrPage(entity)
                    results += entityToResult(entity)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failed[pageIndex] = e.message ?: "OCR recognition failed"
                } finally {
                    if (!bitmap.isRecycled) bitmap.recycle()
                }
            }

            _progress.value = BatchOcrProgress(
                running = false,
                documentId = documentId,
                completedPages = uniquePages.size,
                totalPages = uniquePages.size,
                currentPageIndex = -1,
                failedPages = failed,
                cancelled = false,
            )
            AppResult.Ok(results)
        } catch (e: CancellationException) {
            _progress.value = _progress.value.copy(running = false, cancelled = true, failedPages = failed)
            throw e
        }
    }

    /**
     * Saves user-corrected OCR text for a scanned page without modifying the scanned image
     * and without silently remapping saved vocabulary captures to different words.
     */
    suspend fun saveUserCorrection(
        documentId: String,
        revisionId: String,
        pageIndex: Int,
        correctedText: String,
        languageTag: String = "en",
    ): AppResult<CachedOcrPageResult> = withContext(Dispatchers.IO) {
        val existing = database.pdfEditDao().ocrPage(documentId, revisionId, pageIndex)
        val cacheKey = existing?.cacheKey ?: "$documentId:$revisionId:$pageIndex:$languageTag"
        val existingWords = existing?.let {
            runCatching { json.decodeFromString<List<OcrWordBox>>(it.wordsJson) }.getOrDefault(emptyList())
        }.orEmpty()

        // Reconcile corrected tokens onto existing bounding boxes if token counts match; otherwise
        // clear stale per-word boxes so the searchable layer uses corrected plain text honestly.
        val correctedTokens = correctedText.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val updatedWords = if (existingWords.isNotEmpty() && existingWords.size == correctedTokens.size) {
            existingWords.mapIndexed { i, w -> w.copy(text = correctedTokens[i]) }
        } else {
            emptyList()
        }

        val updated = OcrPageCacheEntity(
            cacheKey = cacheKey,
            documentId = documentId,
            revisionId = revisionId,
            stablePageId = existing?.stablePageId,
            pageIndex = pageIndex,
            languageTag = existing?.languageTag ?: languageTag,
            extractedText = correctedText,
            wordsJson = json.encodeToString(updatedWords),
            averageConfidence = existing?.averageConfidence,
            readingOrderMode = existing?.readingOrderMode ?: OcrReadingOrderMode.SINGLE_COLUMN.name,
            userCorrected = true,
            updatedAt = timeProvider.nowMillis(),
        )
        database.pdfEditDao().upsertOcrPage(updated)
        AppResult.Ok(entityToResult(updated))
    }

    suspend fun cachedPagesForRevision(
        documentId: String,
        revisionId: String,
    ): List<CachedOcrPageResult> = database.pdfEditDao()
        .ocrPagesForRevision(documentId, revisionId)
        .map { entityToResult(it) }

    /**
     * Exports a verified searchable PDF containing an invisible selectable text layer (`3 Tr`)
     * derived from cached/corrected OCR pages, validated with [PdfValidationService].
     */
    suspend fun exportSearchablePdf(
        documentId: String,
        revisionId: String,
        sourceFile: File,
        outputFile: File,
        forceEvenIfEmbeddedTextExists: Boolean = false,
        password: String? = null,
    ): AppResult<Pair<OcrLayerWriteReport, PdfValidationReport>> = withContext(Dispatchers.IO) {
        val cached = cachedPagesForRevision(documentId, revisionId)
        if (cached.isEmpty()) {
            return@withContext AppResult.Err(AppError.Storage("Run OCR on at least one page before exporting a searchable PDF"))
        }
        val inputs = cached.map { page ->
            OcrPageLayerInput(
                pageIndex = page.pageIndex,
                languageTag = page.languageTag,
                readingOrderMode = page.readingOrderMode,
                words = page.words,
                fullText = page.extractedText,
                forceEvenIfEmbeddedTextExists = forceEvenIfEmbeddedTextExists,
            )
        }
        val writeRes = ocrLayerWriter.writeSearchableTextLayers(sourceFile, outputFile, inputs, password)
        val report = when (writeRes) {
            is AppResult.Ok -> writeRes.value
            is AppResult.Err -> return@withContext writeRes
        }
        val sampleSubstrings = cached
            .flatMap { it.extractedText.split(Regex("\\s+")) }
            .filter { it.length >= 4 && it.all(Char::isLetterOrDigit) }
            .take(3)
        val validation = validator.validate(
            outputFile,
            PdfValidationExpectation(
                expectedMinPages = 1,
                requiredSearchableSubstrings = if (report.pagesWritten > 0) sampleSubstrings else emptyList(),
                password = password,
            ),
        )
        if (!validation.valid) {
            return@withContext AppResult.Err(
                AppError.Storage("Searchable PDF output failed verification: ${validation.issues.joinToString("; ")}"),
            )
        }
        AppResult.Ok(report to validation)
    }

    private fun entityToResult(e: OcrPageCacheEntity): CachedOcrPageResult {
        val words = runCatching { json.decodeFromString<List<OcrWordBox>>(e.wordsJson) }.getOrDefault(emptyList())
        val mode = runCatching { OcrReadingOrderMode.valueOf(e.readingOrderMode) }
            .getOrDefault(OcrReadingOrderMode.SINGLE_COLUMN)
        return CachedOcrPageResult(
            documentId = e.documentId,
            revisionId = e.revisionId,
            stablePageId = e.stablePageId,
            pageIndex = e.pageIndex,
            languageTag = e.languageTag,
            readingOrderMode = mode,
            extractedText = e.extractedText,
            words = words,
            averageConfidence = e.averageConfidence,
            userCorrected = e.userCorrected,
            updatedAt = e.updatedAt,
        )
    }
}
