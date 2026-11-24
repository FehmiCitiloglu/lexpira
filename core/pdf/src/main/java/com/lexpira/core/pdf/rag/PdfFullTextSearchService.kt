package com.lexpira.core.pdf.rag

import android.content.Context
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.PdfIndexStatusEntity
import com.lexpira.core.database.entity.PdfPageFtsEntity
import com.lexpira.core.database.entity.ResearchChunkEntity
import com.lexpira.core.database.entity.ResearchChunksFtsEntity
import com.lexpira.core.document.DocumentEngine
import com.lexpira.core.document.DocumentId
import com.lexpira.core.document.DocumentRepository
import com.lexpira.core.document.OpenDocumentRequest
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

data class PdfFullTextSearchHit(
    val documentId: String,
    val documentTitle: String,
    val revisionId: String,
    val stablePageId: String,
    val pageIndex: Int,
    val snippet: String,
    val matchRanges: List<IntRange>,
    val sourceType: String,
)

/**
 * 100% local, offline-first PDF & research-note indexing and full-text search service.
 *
 * - Reads digital PDF text via [DocumentEngine] and reuses cached Phase 7 `ocr_page_cache`
 *   on scanned pages without redundant OCR passes.
 * - Populates `pdf_page_fts`, `research_chunks`, `research_chunks_fts`, and `pdf_index_status`.
 * - Supports English and Turkish Unicode queries (prefix & exact phrase) with safe FTS4 escaping.
 * - Never depends on any remote AI provider.
 */
@Singleton
class PdfFullTextSearchService @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: LexpiraDatabase,
    private val documentRepository: DocumentRepository,
    private val documentEngine: DocumentEngine,
    private val timeProvider: TimeProvider,
) {
    private val chunker = LayoutAwareChunker()
    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    private var paused: Boolean = false

    fun pause() {
        paused = true
    }

    fun resume() {
        paused = false
    }

    fun isPaused(): Boolean = paused

    fun observeIndexStatuses(): Flow<List<PdfIndexStatusEntity>> =
        database.pdfSearchIndexDao().observeAllIndexStatuses()

    suspend fun indexDocument(documentId: String): AppResult<PdfIndexStatusEntity> = withContext(Dispatchers.IO) {
        val doc = database.documentDao().getById(documentId)
            ?: return@withContext AppResult.Err(com.lexpira.core.common.AppError.NotFound("Document not found: $documentId"))

        val latestRev = database.pdfEditDao().latestCommittedRevision(documentId)
        val revisionId = latestRev?.revisionId ?: "rev-orig-$documentId"
        val identities = if (latestRev != null) {
            database.pdfEditDao().activePageIdentities(documentId, latestRev.revisionId)
        } else {
            emptyList()
        }
        val stableIdByPage = identities.associate { it.currentPageIndex to it.stablePageId }

        val existingStatus = database.pdfSearchIndexDao().statusForDocument(documentId)
        if (existingStatus != null &&
            existingStatus.status == STATUS_INDEXED &&
            existingStatus.revisionId == revisionId &&
            existingStatus.chunkCount > 0
        ) {
            return@withContext AppResult.Ok(existingStatus)
        }

        val sourceRes = documentRepository.resolveSource(DocumentId(documentId))
        val source = when (sourceRes) {
            is AppResult.Ok -> sourceRes.value
            is AppResult.Err -> {
                val failed = PdfIndexStatusEntity(
                    documentId = documentId,
                    revisionId = revisionId,
                    indexedPages = 0,
                    totalPages = doc.pageCount,
                    chunkCount = 0,
                    status = STATUS_FAILED,
                    lastError = sourceRes.error.toString(),
                    updatedAt = timeProvider.nowMillis(),
                )
                database.pdfSearchIndexDao().upsertIndexStatus(failed)
                return@withContext sourceRes
            }
        }

        val sessionRes = documentEngine.open(
            OpenDocumentRequest(
                source = source,
                appStorageDir = File(context.filesDir, "documents"),
            ),
        )
        val session = when (sessionRes) {
            is AppResult.Ok -> sessionRes.value
            is AppResult.Err -> {
                val failed = PdfIndexStatusEntity(
                    documentId = documentId,
                    revisionId = revisionId,
                    indexedPages = 0,
                    totalPages = doc.pageCount,
                    chunkCount = 0,
                    status = STATUS_FAILED,
                    lastError = sessionRes.error.toString(),
                    updatedAt = timeProvider.nowMillis(),
                )
                database.pdfSearchIndexDao().upsertIndexStatus(failed)
                return@withContext sessionRes
            }
        }

        try {
            val totalPages = session.pageCount.coerceAtLeast(doc.pageCount)
            val ocrByPage = database.pdfEditDao().ocrPagesForRevision(documentId, revisionId)
                .associateBy { it.pageIndex }

            val extractedPages = mutableListOf<ExtractedPdfPageInput>()
            val ftsPages = mutableListOf<PdfPageFtsEntity>()

            database.pdfSearchIndexDao().upsertIndexStatus(
                PdfIndexStatusEntity(
                    documentId = documentId,
                    revisionId = revisionId,
                    indexedPages = 0,
                    totalPages = totalPages,
                    chunkCount = 0,
                    status = STATUS_INDEXING,
                    lastError = null,
                    updatedAt = timeProvider.nowMillis(),
                ),
            )

            for (pageIndex in 0 until totalPages) {
                currentCoroutineContext().ensureActive()
                if (paused) {
                    val pausedStatus = PdfIndexStatusEntity(
                        documentId = documentId,
                        revisionId = revisionId,
                        indexedPages = pageIndex,
                        totalPages = totalPages,
                        chunkCount = 0,
                        status = STATUS_PAUSED,
                        lastError = null,
                        updatedAt = timeProvider.nowMillis(),
                    )
                    database.pdfSearchIndexDao().upsertIndexStatus(pausedStatus)
                    return@withContext AppResult.Ok(pausedStatus)
                }

                val stablePageId = stableIdByPage[pageIndex] ?: "pg-$documentId-$pageIndex"
                val pageSize = session.pageSizePoints(pageIndex)
                val blocks = (session.pageTextBlocks(pageIndex) as? AppResult.Ok)?.value.orEmpty()
                val embeddedText = (session.textSelection().pageText(pageIndex) as? AppResult.Ok)?.value?.trim().orEmpty()
                val ocrRow = ocrByPage[pageIndex]
                val ocrText = ocrRow?.extractedText?.trim().orEmpty()

                val useOcr = embeddedText.length < 24 && ocrText.isNotEmpty()
                val finalText = if (useOcr) ocrText else embeddedText
                val method = if (useOcr) {
                    ExtractedPdfPageInput.METHOD_OCR_TEXT
                } else {
                    ExtractedPdfPageInput.METHOD_PDF_EMBEDDED
                }
                if (finalText.isNotBlank()) {
                    extractedPages += ExtractedPdfPageInput(
                        documentId = documentId,
                        documentRevisionId = revisionId,
                        stablePageId = stablePageId,
                        pageIndex = pageIndex,
                        pageWidthPoints = pageSize.widthPoints,
                        rawText = finalText,
                        blocks = if (useOcr) emptyList() else blocks,
                        extractionMethod = method,
                        language = ocrRow?.languageTag,
                    )
                    ftsPages += PdfPageFtsEntity(
                        documentId = documentId,
                        revisionId = revisionId,
                        stablePageId = stablePageId,
                        pageIndex = pageIndex.toString(),
                        documentTitle = doc.title,
                        pageText = finalText,
                        sourceType = method,
                    )
                }
            }

            val now = timeProvider.nowMillis()
            val pageChunks = chunker.chunkDocumentPages(extractedPages, now)
            val noteChunks = buildAnnotationChunksForDocument(documentId, revisionId, stableIdByPage)
            val allChunks = pageChunks + noteChunks

            persistDocumentChunksAndFts(
                documentId = documentId,
                ftsPages = ftsPages,
                chunks = allChunks,
            )

            val doneStatus = PdfIndexStatusEntity(
                documentId = documentId,
                revisionId = revisionId,
                indexedPages = totalPages,
                totalPages = totalPages,
                chunkCount = allChunks.size,
                status = STATUS_INDEXED,
                lastError = null,
                updatedAt = now,
            )
            database.pdfSearchIndexDao().upsertIndexStatus(doneStatus)
            AppResult.Ok(doneStatus)
        } finally {
            runCatching { session.close() }
        }
    }

    /**
     * Direct ingestion entry point (used by tests & pre-extracted ingestion paths without opening AndroidX PDF).
     */
    suspend fun indexExtractedPages(
        documentId: String,
        documentTitle: String,
        revisionId: String,
        pages: List<ExtractedPdfPageInput>,
        noteInputs: List<ResearchNoteChunkInput> = emptyList(),
    ): PdfIndexStatusEntity = withContext(Dispatchers.IO) {
        val now = timeProvider.nowMillis()
        val ftsPages = pages.filter { it.rawText.isNotBlank() }.map { page ->
            PdfPageFtsEntity(
                documentId = documentId,
                revisionId = revisionId,
                stablePageId = page.stablePageId,
                pageIndex = page.pageIndex.toString(),
                documentTitle = documentTitle,
                pageText = page.rawText,
                sourceType = page.extractionMethod,
            )
        }
        val chunks = chunker.chunkDocumentPages(pages, now) + noteInputs.mapNotNull { chunker.chunkResearchNote(it) }
        persistDocumentChunksAndFts(documentId, ftsPages, chunks)
        val status = PdfIndexStatusEntity(
            documentId = documentId,
            revisionId = revisionId,
            indexedPages = pages.size,
            totalPages = pages.size,
            chunkCount = chunks.size,
            status = STATUS_INDEXED,
            lastError = null,
            updatedAt = now,
        )
        database.pdfSearchIndexDao().upsertIndexStatus(status)
        status
    }

    suspend fun syncStandaloneResearchNotes(): Int = withContext(Dispatchers.IO) {
        val standaloneAnnotations = database.annotationDao().withAnchorsStandalone(includeDeleted = false)
        var synced = 0
        val chunks = mutableListOf<ResearchChunkEntity>()
        val fts = mutableListOf<ResearchChunksFtsEntity>()
        standaloneAnnotations.forEach { row ->
            val ann = row.annotation
            val chunk = chunker.chunkResearchNote(
                ResearchNoteChunkInput(
                    annotationId = ann.annotationId,
                    documentId = null,
                    documentRevisionId = null,
                    sourceType = "RESEARCH_NOTE",
                    title = ann.title,
                    body = ann.content.orEmpty(),
                    quote = row.anchors.firstOrNull()?.selectedText,
                    pageIndex = -1,
                    stablePageId = null,
                    sourceTextAnchorId = row.anchors.firstOrNull()?.anchorId,
                    createdAt = ann.createdAt,
                    updatedAt = ann.updatedAt,
                ),
            ) ?: return@forEach
            database.researchRagDao().deleteChunkFtsById(chunk.chunkId)
            chunks += chunk
            fts += chunk.toFtsEntity()
            synced++
        }
        if (chunks.isNotEmpty()) {
            database.researchRagDao().upsertChunks(chunks)
            database.researchRagDao().insertChunkFts(fts)
        }
        synced
    }

    suspend fun purgeDocumentIndex(documentId: String) = withContext(Dispatchers.IO) {
        database.pdfSearchIndexDao().deletePdfPagesForDocument(documentId)
        database.pdfSearchIndexDao().deleteStatus(documentId)
        database.researchRagDao().deleteChunkFtsForDocument(documentId)
        database.researchRagDao().deleteChunksForDocument(documentId)
    }

    suspend fun searchPdfContent(
        rawQuery: String,
        documentId: String? = null,
        limit: Int = 50,
    ): List<PdfFullTextSearchHit> = withContext(Dispatchers.IO) {
        val ftsQuery = buildSafeFtsQuery(rawQuery) ?: return@withContext emptyList()
        val rows = runCatching {
            if (documentId.isNullOrBlank()) {
                database.pdfSearchIndexDao().searchPdfPages(ftsQuery, limit)
            } else {
                database.pdfSearchIndexDao().searchPdfPagesInDocument(documentId, ftsQuery, limit)
            }
        }.getOrDefault(emptyList())

        val terms = extractSearchTerms(rawQuery)
        rows.map { row ->
            val (snippet, ranges) = buildSnippet(row.pageText, terms)
            PdfFullTextSearchHit(
                documentId = row.documentId,
                documentTitle = row.documentTitle,
                revisionId = row.revisionId,
                stablePageId = row.stablePageId,
                pageIndex = row.pageIndex.toIntOrNull() ?: 0,
                snippet = snippet,
                matchRanges = ranges,
                sourceType = row.sourceType,
            )
        }
    }

    private suspend fun persistDocumentChunksAndFts(
        documentId: String,
        ftsPages: List<PdfPageFtsEntity>,
        chunks: List<ResearchChunkEntity>,
    ) {
        database.pdfSearchIndexDao().deletePdfPagesForDocument(documentId)
        if (ftsPages.isNotEmpty()) {
            database.pdfSearchIndexDao().insertPdfPages(ftsPages)
        }
        database.researchRagDao().deleteChunkFtsForDocument(documentId)
        database.researchRagDao().deleteChunksForDocument(documentId)
        if (chunks.isNotEmpty()) {
            database.researchRagDao().upsertChunks(chunks)
            database.researchRagDao().insertChunkFts(chunks.map { it.toFtsEntity() })
        }
    }

    private suspend fun buildAnnotationChunksForDocument(
        documentId: String,
        revisionId: String,
        stableIdByPage: Map<Int, String>,
    ): List<ResearchChunkEntity> {
        val rows = database.annotationDao().withAnchorsForDocument(documentId, includeDeleted = false)
        val chunks = mutableListOf<ResearchChunkEntity>()
        rows.forEach { row ->
            val ann = row.annotation
            val anchor = row.anchors.firstOrNull()
            val pageIndex = anchor?.startPageIndex ?: 0
            val sourceType = when (ann.type) {
                "TEXT_HIGHLIGHT", "TEXT_UNDERLINE", "TEXT_STRIKETHROUGH" -> "HIGHLIGHT"
                "MARGIN_NOTE" -> "MARGIN_NOTE"
                "PARAGRAPH_COMMENT", "COMMENT" -> "COMMENT"
                else -> "RESEARCH_NOTE"
            }
            val commentsText = database.commentDao().threadsForAnnotation(ann.annotationId)
                .flatMap { thread -> database.commentDao().commentsForThread(thread.threadId) }
                .joinToString("\n") { it.body }
            val fullBody = listOf(ann.content.orEmpty(), commentsText).filter { it.isNotBlank() }.joinToString("\n")
            val chunk = chunker.chunkResearchNote(
                ResearchNoteChunkInput(
                    annotationId = ann.annotationId,
                    documentId = documentId,
                    documentRevisionId = revisionId,
                    sourceType = sourceType,
                    title = ann.title,
                    body = fullBody,
                    quote = anchor?.selectedText,
                    pageIndex = pageIndex,
                    stablePageId = stableIdByPage[pageIndex] ?: "pg-$documentId-$pageIndex",
                    sourceTextAnchorId = anchor?.anchorId,
                    geometryQuads = emptyList(),
                    createdAt = ann.createdAt,
                    updatedAt = ann.updatedAt,
                ),
            )
            if (chunk != null) chunks += chunk
        }
        return chunks
    }

    private fun ResearchChunkEntity.toFtsEntity(): ResearchChunksFtsEntity {
        val headingText = runCatching {
            json.decodeFromString<List<String>>(headingPathJson).joinToString(" ")
        }.getOrDefault("")
        return ResearchChunksFtsEntity(
            chunkId = chunkId,
            documentId = documentId.orEmpty(),
            sourceType = sourceType,
            headingText = headingText,
            bodyText = text,
        )
    }

    companion object {
        const val STATUS_PENDING = "PENDING"
        const val STATUS_INDEXING = "INDEXING"
        const val STATUS_PAUSED = "PAUSED"
        const val STATUS_INDEXED = "INDEXED"
        const val STATUS_STALE = "STALE"
        const val STATUS_FAILED = "FAILED"

        private val NON_WORD_REGEX = Regex("[^\\p{L}\\p{N}]+")
        private val FTS_OPERATORS = setOf("AND", "OR", "NOT", "NEAR")

        /**
         * Builds a safe FTS4 `MATCH` expression supporting exact quoted phrases and Unicode
         * (English + Turkish) prefix matching while stripping SQLite FTS syntax injection.
         */
        fun buildSafeFtsQuery(rawQuery: String): String? {
            val trimmed = rawQuery.trim()
            if (trimmed.isEmpty()) return null

            val phraseMatch = Regex("^\"([^\"]{2,120})\"$").matchEntire(trimmed)
            if (phraseMatch != null) {
                val innerTokens = extractSearchTerms(phraseMatch.groupValues[1])
                if (innerTokens.isEmpty()) return null
                return "\"${innerTokens.joinToString(" ")}\""
            }

            val terms = extractSearchTerms(trimmed).take(8)
            if (terms.isEmpty()) return null
            return terms.joinToString(" ") { "\"$it\"*" }
        }

        fun extractSearchTerms(rawQuery: String): List<String> =
            rawQuery
                .split(NON_WORD_REGEX)
                .map { it.trim() }
                .filter { it.length >= 2 && it.uppercase(Locale.ROOT) !in FTS_OPERATORS }
                .distinct()

        fun buildSnippet(text: String, terms: List<String>, radius: Int = 75): Pair<String, List<IntRange>> {
            if (text.isBlank()) return "" to emptyList()
            val normalized = text.replace(Regex("\\s+"), " ").trim()
            val lower = normalized.lowercase(Locale.ROOT)
            val firstHit = terms
                .mapNotNull { term ->
                    val idx = lower.indexOf(term.lowercase(Locale.ROOT))
                    if (idx >= 0) idx else null
                }
                .minOrNull() ?: 0

            val start = (firstHit - radius).coerceAtLeast(0)
            val end = (firstHit + radius * 2).coerceAtMost(normalized.length)
            val prefix = if (start > 0) "…" else ""
            val suffix = if (end < normalized.length) "…" else ""
            val snippet = prefix + normalized.substring(start, end) + suffix
            val snippetLower = snippet.lowercase(Locale.ROOT)

            val ranges = mutableListOf<IntRange>()
            terms.forEach { term ->
                val needle = term.lowercase(Locale.ROOT)
                var pos = 0
                while (pos < snippetLower.length) {
                    val found = snippetLower.indexOf(needle, pos)
                    if (found < 0) break
                    ranges += found until (found + needle.length)
                    pos = found + needle.length
                }
            }
            return snippet to ranges.sortedBy { it.first }
        }
    }
}
