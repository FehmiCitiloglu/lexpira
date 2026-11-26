package com.lexpira.core.pdf

import android.content.Context
import android.graphics.PointF
import android.net.Uri
import android.util.SparseArray
import androidx.pdf.PdfDocument
import androidx.pdf.PdfPasswordException
import androidx.pdf.PdfPoint
import androidx.pdf.SandboxedPdfLoader
import androidx.pdf.content.PageMatchBounds
import androidx.pdf.content.PageSelection
import androidx.pdf.content.PdfPageContent
import androidx.pdf.content.PdfPageTextContent
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.text.PdfTextCleaner
import com.lexpira.core.document.DocumentEngine
import com.lexpira.core.document.DocumentEngineCapabilities
import com.lexpira.core.document.DocumentMetadataReader
import com.lexpira.core.document.DocumentSession
import com.lexpira.core.document.DocumentSource
import com.lexpira.core.document.DocumentTechnicalMetadata
import com.lexpira.core.document.ExternalLink
import com.lexpira.core.document.GotoLink
import com.lexpira.core.document.LinearPageGeometryMapper
import com.lexpira.core.document.MutablePageNavigationController
import com.lexpira.core.document.OpenDocumentRequest
import com.lexpira.core.document.PageGeometryMapper
import com.lexpira.core.document.PageLinks
import com.lexpira.core.document.PageNavigationController
import com.lexpira.core.document.PageRect
import com.lexpira.core.document.PageSize
import com.lexpira.core.document.PageTextBlock
import com.lexpira.core.document.SearchHit
import com.lexpira.core.document.TextSelectionProvider
import com.lexpira.core.document.WordHit
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.hypot

/**
 * [DocumentEngine] over AndroidX PDF (pdf-core + pdf-document-service, 1.0.0-beta01).
 * All PDF parsing runs sandboxed; every failure maps onto the typed [AppError] taxonomy.
 */
@Singleton
class AndroidxPdfEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val caches: RevisionScopedPdfCaches,
) : DocumentEngine {

    constructor(context: Context) : this(context, RevisionScopedPdfCaches())

    override val engineId: String = "androidx-pdf-1.0.0-beta01"

    override val capabilities: DocumentEngineCapabilities = DocumentEngineCapabilities(
        textExtraction = true,
        textSearch = true,
        wordGeometry = true,
        passwordProtectedFiles = true,
        annotationEditing = false,
        ocr = false,
    )

    private val loader: PdfLoaderHolder by lazy { PdfLoaderHolder(context) }

    override suspend fun open(request: OpenDocumentRequest): AppResult<DocumentSession> {
        val uri = request.source.toUri()
        val sessionRevisionKey = when (val src = request.source) {
            is DocumentSource.LocalCopy -> {
                val f = File(src.absolutePath)
                "${f.length()}_${f.lastModified()}"
            }
            is DocumentSource.ReferencedUri -> src.uri.hashCode().toString(16)
        }
        val cacheDocKey = uri.toString()
        caches.onRevisionChanged(cacheDocKey, sessionRevisionKey)
        return try {
            val pdfDocument = loader.open(uri, request.password)
            AppResult.Ok(
                AndroidxPdfSession(
                    pdfDocument = pdfDocument,
                    caches = caches,
                    cacheDocumentKey = cacheDocKey,
                    cacheRevisionKey = sessionRevisionKey,
                ),
            )
        } catch (e: PdfPasswordException) {
            AppResult.Err(AppError.DocumentProtected("Document is password protected"))
        } catch (e: IOException) {
            AppResult.Err(AppError.DocumentCorrupted("Cannot open document: ${e.message}"))
        } catch (e: SecurityException) {
            AppResult.Err(AppError.PermissionRevoked())
        } catch (e: Exception) {
            AppResult.Err(AppError.Unknown("Cannot open document: ${e.message}", e))
        }
    }
}

internal fun DocumentSource.toUri(): Uri = when (this) {
    is DocumentSource.LocalCopy -> Uri.fromFile(File(absolutePath))
    is DocumentSource.ReferencedUri -> Uri.parse(uri)
}

internal class PdfLoaderHolder(context: Context) {
    private val appContext = context.applicationContext
    private val loader = SandboxedPdfLoader(appContext, Dispatchers.IO)

    suspend fun open(uri: Uri, password: String?): PdfDocument = withContext(Dispatchers.IO) {
        loader.openDocument(uri, password)
    }
}

/**
 * Live document session over an [androidx.pdf.PdfDocument]. Lifecycle-safe and
 * idempotent on [close].
 */
class AndroidxPdfSession internal constructor(
    private val pdfDocument: PdfDocument,
    private val caches: RevisionScopedPdfCaches = RevisionScopedPdfCaches(),
    private val cacheDocumentKey: String = "session_${System.identityHashCode(pdfDocument)}",
    private val cacheRevisionKey: String = "v0",
) : DocumentSession {

    override val pageCount: Int get() = pdfDocument.pageCount

    private val navigationController = MutablePageNavigationController(pageCountProvider = { pageCount })
    private val textProvider = AndroidxTextSelectionProvider(
        pdfDocument = pdfDocument,
        caches = caches,
        cacheDocumentKey = cacheDocumentKey,
        cacheRevisionKey = cacheRevisionKey,
    )

    @Volatile
    private var closedFlag = false

    override val isClosed: Boolean get() = closedFlag

    /** Underlying engine document, used by [PdfReaderView] for rendering. */
    val engineDocument: PdfDocument get() = pdfDocument

    override suspend fun pageSizePoints(pageIndex: Int): PageSize {
        val info = pdfDocument.getPageInfo(pageIndex)
        return PageSize(info.width.toFloat(), info.height.toFloat())
    }

    override fun geometry(): PageGeometryMapper = LinearPageGeometryMapper

    override fun textSelection(): TextSelectionProvider = textProvider

    override fun navigation(): PageNavigationController = navigationController

    override suspend fun pageLinks(pageIndex: Int): AppResult<PageLinks> {
        if (closedFlag || pageIndex !in 0 until pageCount) return AppResult.Ok(PageLinks())
        return try {
            val raw = pdfDocument.getPageLinks(pageIndex)
            val gotoLinks = raw.gotoLinks.map { link ->
                GotoLink(
                    bounds = link.bounds.map { r -> PageRect(r.left, r.top, r.right, r.bottom) },
                    destinationPage = link.destination.pageNumber,
                    destinationX = link.destination.xCoordinate,
                    destinationY = link.destination.yCoordinate,
                    zoom = link.destination.zoom,
                )
            }
            val externalLinks = raw.externalLinks.map { link ->
                ExternalLink(
                    bounds = link.bounds.map { r -> PageRect(r.left, r.top, r.right, r.bottom) },
                    uri = link.uri.toString(),
                )
            }
            AppResult.Ok(PageLinks(gotoLinks = gotoLinks, externalLinks = externalLinks))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppResult.Err(AppError.Unknown("Failed to read page links: ${e.message}", e))
        }
    }

    override suspend fun pageTextBlocks(pageIndex: Int): AppResult<List<PageTextBlock>> {
        if (closedFlag || pageIndex !in 0 until pageCount) return AppResult.Ok(emptyList())
        caches.getPageTextBlocks(cacheDocumentKey, cacheRevisionKey, pageIndex)?.let { cached ->
            return AppResult.Ok(cached)
        }
        return try {
            val content = pdfDocument.getPageContent(pageIndex) ?: return AppResult.Ok(emptyList())
            val blocks = content.textContents.mapNotNull { item ->
                val bounds = item.bounds.map { r -> PageRect(r.left, r.top, r.right, r.bottom) }
                if (item.text.isEmpty() && bounds.isEmpty()) null
                else PageTextBlock(text = item.text, bounds = bounds)
            }
            caches.putPageTextBlocks(cacheDocumentKey, cacheRevisionKey, pageIndex, blocks)
            AppResult.Ok(blocks)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppResult.Err(AppError.Unknown("Failed to read page text blocks: ${e.message}", e))
        }
    }

    /** Renders a high-DPI unfiltered bitmap of [pageIndex] for rotated/original inspection. */
    suspend fun renderPageBitmap(
        pageIndex: Int,
        maxDimensionPx: Int = 2200,
    ): android.graphics.Bitmap? {
        if (closedFlag || pageIndex !in 0 until pageCount) return null
        return try {
            val size = pageSizePoints(pageIndex)
            val longest = maxOf(size.widthPoints, size.heightPoints, 1f)
            val scale = (maxDimensionPx / longest).coerceIn(0.5f, 4f)
            val w = maxOf(1, (size.widthPoints * scale).toInt())
            val h = maxOf(1, (size.heightPoints * scale).toInt())
            pdfDocument.getPageBitmapSource(pageIndex).use { src ->
                src.getBitmap(android.util.Size(w, h), null)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Renders an unfiltered, original-color cropped bitmap of [regionPoints] (in PDF points)
     * on [pageIndex] for Citation & Figure Peek previews.
     */
    suspend fun renderRegionBitmap(
        pageIndex: Int,
        regionPoints: PageRect,
        maxDimensionPx: Int = 1400,
    ): android.graphics.Bitmap? {
        if (closedFlag || pageIndex !in 0 until pageCount) return null
        return try {
            val size = pageSizePoints(pageIndex)
            if (size.widthPoints <= 1f || size.heightPoints <= 1f) return null
            val leftPt = regionPoints.left.coerceIn(0f, size.widthPoints)
            val topPt = regionPoints.top.coerceIn(0f, size.heightPoints)
            val rightPt = regionPoints.right.coerceIn(leftPt + 1f, size.widthPoints)
            val bottomPt = regionPoints.bottom.coerceIn(topPt + 1f, size.heightPoints)
            val cropWidthPt = (rightPt - leftPt).coerceAtLeast(1f)
            val cropHeightPt = (bottomPt - topPt).coerceAtLeast(1f)

            val scale = minOf(
                maxDimensionPx / maxOf(cropWidthPt, cropHeightPt),
                3.0f,
                4096f / maxOf(size.widthPoints, size.heightPoints),
            ).coerceAtLeast(0.5f)

            val fullW = maxOf(1, (size.widthPoints * scale).toInt())
            val fullH = maxOf(1, (size.heightPoints * scale).toInt())
            val tileLeft = (leftPt * scale).toInt().coerceIn(0, fullW - 1)
            val tileTop = (topPt * scale).toInt().coerceIn(0, fullH - 1)
            val tileRight = (rightPt * scale).toInt().coerceIn(tileLeft + 1, fullW)
            val tileBottom = (bottomPt * scale).toInt().coerceIn(tileTop + 1, fullH)

            pdfDocument.getPageBitmapSource(pageIndex).use { src ->
                src.getBitmap(
                    android.util.Size(fullW, fullH),
                    android.graphics.Rect(tileLeft, tileTop, tileRight, tileBottom),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    /** Mutable view of the same navigation state; the reader view reports changes here. */
    fun mutableNavigation(): MutablePageNavigationController = navigationController

    override fun close() {
        if (!closedFlag) {
            closedFlag = true
            caches.evictDocument(cacheDocumentKey)
            runCatching { pdfDocument.close() }
        }
    }
}

/**
 * Text access and word hit-testing over [androidx.pdf.PdfDocument].
 *
 * Word hit-testing uses the engine's own selection semantics: two identical point
 * boundaries select the word at that point, so the returned word is engine-authoritative.
 * When the engine returns nothing for a point, null is returned — callers must not guess.
 */
internal class AndroidxTextSelectionProvider(
    private val pdfDocument: PdfDocument,
    private val caches: RevisionScopedPdfCaches = RevisionScopedPdfCaches(),
    private val cacheDocumentKey: String = "session_${System.identityHashCode(pdfDocument)}",
    private val cacheRevisionKey: String = "v0",
) : TextSelectionProvider {

    override suspend fun pageText(pageIndex: Int): AppResult<String> {
        caches.getPageText(cacheDocumentKey, cacheRevisionKey, pageIndex)?.let { cached ->
            return AppResult.Ok(cached)
        }
        return try {
            val content = pdfDocument.getPageContent(pageIndex)
                ?: return AppResult.Err(AppError.NotFound("No content for page $pageIndex"))
            val joined = PdfTextCleaner.joinSegments(
                segments = content.textContents.map { it.text },
                preserveParagraphBreaks = true,
            )
            caches.putPageText(cacheDocumentKey, cacheRevisionKey, pageIndex, joined)
            AppResult.Ok(joined)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppResult.Err(AppError.Unknown("Text extraction failed: ${e.message}", e))
        }
    }

    override suspend fun wordAt(pageIndex: Int, pageX: Float, pageY: Float): AppResult<WordHit?> {
        val (found, cachedHit) = caches.getHoverWord(cacheDocumentKey, cacheRevisionKey, pageIndex, pageX, pageY)
        if (found) return AppResult.Ok(cachedHit)
        return try {
            val wordHit = resolveWordWithLocalTolerance(pageX, pageY) { probeX, probeY ->
                val point = PointF(probeX, probeY)
                val selection: PageSelection? = pdfDocument.getSelectionBounds(pageIndex, point, point)
                selection?.toWordHit(pageIndex)
            }
            caches.putHoverWord(cacheDocumentKey, cacheRevisionKey, pageIndex, pageX, pageY, wordHit)
            AppResult.Ok(wordHit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppResult.Err(AppError.Unknown("Word hit-test failed: ${e.message}", e))
        }
    }

    override suspend fun sentenceContaining(pageIndex: Int, charIndex: Int): AppResult<String?> {
        if (charIndex < 0) return AppResult.Ok(null)
        return when (val text = pageText(pageIndex)) {
            is AppResult.Ok -> {
                if (charIndex >= text.value.length) {
                    AppResult.Ok(null)
                } else {
                    AppResult.Ok(extractSentence(text.value, charIndex))
                }
            }
            is AppResult.Err -> AppResult.Ok(null)
        }
    }

    override suspend fun search(query: String, maxResults: Int): AppResult<List<SearchHit>> = try {
        if (query.isBlank()) {
            AppResult.Ok(emptyList())
        } else {
            val results: SparseArray<List<PageMatchBounds>> =
                pdfDocument.searchDocument(query, 0 until pdfDocument.pageCount)
            val hits = ArrayList<SearchHit>(maxResults)
            val textCache = HashMap<Int, String>()
            outer@ for (i in 0 until results.size()) {
                val page = results.keyAt(i)
                for (match in results.valueAt(i)) {
                    val pageText = textCache.getOrPut(page) {
                        (pageText(page) as? AppResult.Ok)?.value ?: ""
                    }
                    val start = match.textStartIndex
                    val end = (start + query.length).coerceAtMost(pageText.length.coerceAtLeast(start))
                    hits += SearchHit(
                        pageIndex = page,
                        charStart = start,
                        charEnd = end,
                        context = contextAround(pageText, start, end),
                        bounds = match.bounds.map { r ->
                            PageRect(
                                left = r.left,
                                top = r.top,
                                right = r.right,
                                bottom = r.bottom,
                            )
                        },
                    )
                    if (hits.size >= maxResults) break@outer
                }
            }
            AppResult.Ok(hits)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppResult.Err(AppError.Unknown("Search failed: ${e.message}", e))
    }

    private fun PageSelection.toWordHit(pageIndex: Int): WordHit? {
        val textParts = selectedContents.filterIsInstance<PdfPageTextContent>()
        if (textParts.isEmpty()) return null
        val cleaned = PdfTextCleaner.joinSegments(
            segments = textParts.map { it.text },
            preserveParagraphBreaks = false,
        )
        if (cleaned.isEmpty()) return null
        // Engine selects "the word at that point"; if a multi-run join produced extra
        // tokens, keep the first non-empty token rather than showing a wrong phrase.
        val word = cleaned.split(Regex("\\s+")).firstOrNull { it.isNotBlank() } ?: return null

        val bounds = textParts.flatMap { it.bounds }
        if (bounds.isEmpty()) return null
        val rect = PageRect(
            left = bounds.minOf { it.left },
            top = bounds.minOf { it.top },
            right = bounds.maxOf { it.right },
            bottom = bounds.maxOf { it.bottom },
        )

        // Character indexes are only trusted when the engine resolved both boundaries.
        val startIndex = start.index
        val stopIndex = stop.index
        val (charStart, charEnd) = if (startIndex >= 0 && stopIndex > startIndex) {
            startIndex to stopIndex
        } else {
            -1 to -1
        }
        return WordHit(
            pageIndex = pageIndex,
            word = word,
            bounds = rect,
            charStart = charStart,
            charEnd = charEnd,
            sentence = null,
        )
    }

    private fun extractSentence(text: String, charIndex: Int): String? {
        var start = charIndex.coerceIn(0, text.length)
        while (start > 0) {
            if (isParagraphSeparatorBefore(text, start)) break
            if (isSentenceEnd(text, start - 1)) break
            start--
        }
        while (start < charIndex && text[start].isWhitespace()) start++

        var end = charIndex.coerceIn(start, text.length)
        while (end < text.length) {
            if (isParagraphSeparatorAfter(text, end)) break
            val ch = text[end]
            end++
            if (isSentenceEnd(text, end - 1)) {
                while (end < text.length && (text[end] == '"' || text[end] == '”' || text[end] == '\'' || text[end] == '’' || text[end] == ')')) {
                    end++
                }
                break
            }
            if (ch == '\n' && isParagraphSeparatorAfter(text, end - 1)) break
        }
        val sentence = PdfTextCleaner.cleanExtractedText(
            raw = text.substring(start, end),
            preserveParagraphBreaks = false,
        )
        return sentence.ifBlank { null }
    }

    private fun isSentenceEnd(text: String, idx: Int): Boolean {
        val ch = text.getOrNull(idx) ?: return false
        if (ch != '.' && ch != '!' && ch != '?' && ch != '…') return false
        if (ch == '.') {
            val prev = text.getOrNull(idx - 1)
            val next = text.getOrNull(idx + 1)
            if (prev != null && prev.isDigit() && next != null && next.isDigit()) return false
            if (next != null && !next.isWhitespace() && next != '"' && next != '”' && next != ')' && next != '\'') {
                return false
            }
        }
        return true
    }

    private fun isParagraphSeparatorBefore(text: String, idx: Int): Boolean {
        var i = idx - 1
        var newlines = 0
        while (i >= 0 && text[i].isWhitespace()) {
            if (text[i] == '\n') newlines++
            i--
        }
        return newlines >= 2
    }

    private fun isParagraphSeparatorAfter(text: String, idx: Int): Boolean {
        var i = idx
        var newlines = 0
        while (i < text.length && text[i].isWhitespace()) {
            if (text[i] == '\n') newlines++
            i++
        }
        return newlines >= 2
    }

    private fun contextAround(text: String, start: Int, end: Int, radius: Int = 60): String {
        val from = (start - radius).coerceAtLeast(0)
        val to = (end + radius).coerceAtMost(text.length)
        return text.substring(from, to).trim()
    }
}

internal const val HOVER_WORD_MAX_SNAP_DISTANCE_PT = 8f

private val HOVER_LOCAL_PROBE_OFFSETS: Array<Pair<Float, Float>> = arrayOf(
    0f to 3f,
    0f to -3f,
    3f to 0f,
    -3f to 0f,
    0f to 5.5f,
    0f to -5.5f,
)

/**
 * Resolves the word at exact `(pageX, pageY)` first; if the stylus air-hover point sits
 * slightly above lowercase x-height, in a kerning gap, or just off the baseline, probes a
 * tight micro-ring and accepts only hits whose bounding box lies within [maxSnapDistancePt]
 * of the original pointer — never guessing across margins or empty whitespace.
 */
internal suspend fun resolveWordWithLocalTolerance(
    pageX: Float,
    pageY: Float,
    maxSnapDistancePt: Float = HOVER_WORD_MAX_SNAP_DISTANCE_PT,
    probe: suspend (Float, Float) -> WordHit?,
): WordHit? {
    probe(pageX, pageY)?.let { exact ->
        if (distanceFromPointToRect(pageX, pageY, exact.bounds) <= maxSnapDistancePt) {
            return exact
        }
    }
    var bestHit: WordHit? = null
    var bestDistance = Float.POSITIVE_INFINITY
    for ((dx, dy) in HOVER_LOCAL_PROBE_OFFSETS) {
        val px = (pageX + dx).coerceAtLeast(0f)
        val py = (pageY + dy).coerceAtLeast(0f)
        val candidate = probe(px, py) ?: continue
        val dist = distanceFromPointToRect(pageX, pageY, candidate.bounds)
        if (dist <= maxSnapDistancePt && dist < bestDistance) {
            bestDistance = dist
            bestHit = candidate
            if (dist <= 3.5f) break
        }
    }
    return bestHit
}

internal fun distanceFromPointToRect(x: Float, y: Float, rect: PageRect): Float {
    val dx = when {
        x < rect.left -> rect.left - x
        x > rect.right -> x - rect.right
        else -> 0f
    }
    val dy = when {
        y < rect.top -> rect.top - y
        y > rect.bottom -> y - rect.bottom
        else -> 0f
    }
    return hypot(dx, dy)
}

/**
 * Import-time metadata reader. Opens the document just long enough to read the page
 * count; password-protected files are reported as protected instead of failing the
 * import (the reader prompts for a password later).
 */
@Singleton
class AndroidxPdfMetadataReader @Inject constructor(
    @ApplicationContext private val context: Context,
) : DocumentMetadataReader {

    override suspend fun read(source: DocumentSource, localFile: File?): AppResult<DocumentTechnicalMetadata> {
        val uri = source.toUri()
        val loader = SandboxedPdfLoader(context.applicationContext, Dispatchers.IO)
        return try {
            val catalogMetadata = withContext(Dispatchers.IO) {
                if (localFile != null && localFile.exists()) {
                    PdfCatalogParser.parse(localFile).metadata
                } else {
                    PdfCatalogParser.parse(context, source).metadata
                }
            }
            val document = loader.openDocument(uri, null)
            try {
                val pagesToRead = minOf(2, document.pageCount)
                val firstPagesText = ArrayList<String>(pagesToRead)
                for (p in 0 until pagesToRead) {
                    val content = runCatching { document.getPageContent(p) }.getOrNull()
                    if (content != null) {
                        val pageStr = PdfTextCleaner.joinSegments(
                            segments = content.textContents.map { it.text },
                            preserveParagraphBreaks = true,
                        )
                        if (pageStr.isNotBlank()) firstPagesText += pageStr
                    }
                }
                AppResult.Ok(
                    DocumentTechnicalMetadata(
                        pageCount = document.pageCount,
                        title = catalogMetadata.title?.takeIf { it.isNotBlank() },
                        isPasswordProtected = false,
                        catalogMetadata = catalogMetadata,
                        firstPagesText = firstPagesText,
                    )
                )
            } finally {
                runCatching { document.close() }
            }
        } catch (e: PdfPasswordException) {
            AppResult.Ok(DocumentTechnicalMetadata(pageCount = 0, title = null, isPasswordProtected = true))
        } catch (e: IOException) {
            AppResult.Err(AppError.DocumentCorrupted("Cannot read document metadata: ${e.message}"))
        } catch (e: Exception) {
            AppResult.Err(AppError.Unknown("Metadata read failed: ${e.message}", e))
        }
    }
}