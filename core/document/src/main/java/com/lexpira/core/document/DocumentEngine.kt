package com.lexpira.core.document

import com.lexpira.core.common.AppResult
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * Engine abstraction (AndroidX PDF today; a replacement must slot in behind these
 * interfaces without touching feature code).
 */

data class DocumentEngineCapabilities(
    val textExtraction: Boolean,
    val textSearch: Boolean,
    val wordGeometry: Boolean,
    val passwordProtectedFiles: Boolean,
    val annotationEditing: Boolean,
    val ocr: Boolean,
)

data class OpenDocumentRequest(
    val source: DocumentSource,
    /** App-private dir for local copies; null when referencing in place. */
    val appStorageDir: File?,
    val password: String? = null,
)

interface DocumentEngine {
    val engineId: String
    val capabilities: DocumentEngineCapabilities

    /**
     * Opens a document session. Must never throw; corrupted files surface as
     * [com.lexpira.core.common.AppError.DocumentCorrupted] and protected files as
     * [com.lexpira.core.common.AppError.DocumentProtected].
     */
    suspend fun open(request: OpenDocumentRequest): AppResult<DocumentSession>
}

/** A live document handle. Lifecycle-safe: [close] is idempotent and required. */
interface DocumentSession {
    val pageCount: Int

    /** Page size in PDF points (72 dpi), stable across zoom/rotation. */
    suspend fun pageSizePoints(pageIndex: Int): PageSize

    fun geometry(): PageGeometryMapper
    fun textSelection(): TextSelectionProvider
    fun navigation(): PageNavigationController

    /** Internal GoTo links and external URI links embedded on [pageIndex]. */
    suspend fun pageLinks(pageIndex: Int): AppResult<PageLinks> = AppResult.Ok(PageLinks())

    /** Text runs with their page-space bounding boxes (points) on [pageIndex]. */
    suspend fun pageTextBlocks(pageIndex: Int): AppResult<List<PageTextBlock>> = AppResult.Ok(emptyList())

    /** Idempotent. After close every other call fails gracefully. */
    fun close()

    val isClosed: Boolean
}

data class PageSize(val widthPoints: Float, val heightPoints: Float)

data class PagePoint(val x: Float, val y: Float)

data class PageRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun contains(x: Float, y: Float): Boolean = x in left..right && y in top..bottom
    val width: Float get() = right - left
    val height: Float get() = bottom - top
}

/**
 * Screen ↔ PDF page coordinate mapping. Pure math over a [ViewportTransform]; the
 * transform carries zoom/scroll so mapping stays correct during scrolling, zooming,
 * rotation and multi-column layouts.
 */
data class ViewportTransform(
    val zoom: Float,
    /** Viewport scroll offset in screen pixels. */
    val scrollX: Float,
    val scrollY: Float,
    /** Top-left of the target page in unscaled content coordinates (screen px at zoom 1). */
    val pageOriginX: Float,
    val pageOriginY: Float,
    /** Page size in points. */
    val pageWidthPoints: Float,
    val pageHeightPoints: Float,
    /** Points-to-pixels scale at zoom 1 (from density / fit mode). */
    val baseScale: Float,
)

interface PageGeometryMapper {
    /** Viewport (screen) coordinates → PDF page coordinates. Null when outside the page. */
    fun viewportToPage(transform: ViewportTransform, viewportX: Float, viewportY: Float): PagePoint?

    /** PDF page coordinates → viewport coordinates. */
    fun pageToViewport(transform: ViewportTransform, pageX: Float, pageY: Float): PagePoint
}

/** Text access and word hit-testing used by selection and the hover-to-word spike. */
interface TextSelectionProvider {
    suspend fun pageText(pageIndex: Int): AppResult<String>

    /**
     * Word hit-test at PDF page coordinates. Returns null when geometry cannot
     * determine a word reliably — callers must NOT guess in that case.
     */
    suspend fun wordAt(pageIndex: Int, pageX: Float, pageY: Float): AppResult<WordHit?>

    suspend fun sentenceContaining(pageIndex: Int, charIndex: Int): AppResult<String?>

    suspend fun search(query: String, maxResults: Int = 200): AppResult<List<SearchHit>>
}

data class WordHit(
    val pageIndex: Int,
    val word: String,
    val bounds: PageRect,
    /** Index of the word's first character within [TextSelectionProvider.pageText]. */
    val charStart: Int,
    val charEnd: Int,
    val sentence: String?,
)

data class SearchHit(
    val pageIndex: Int,
    val charStart: Int,
    val charEnd: Int,
    val context: String,
    val bounds: List<PageRect> = emptyList(),
)

data class GotoLink(
    val bounds: List<PageRect>,
    val destinationPage: Int,
    val destinationX: Float = 0f,
    val destinationY: Float = 0f,
    val zoom: Float = 0f,
)

data class ExternalLink(
    val bounds: List<PageRect>,
    val uri: String,
)

data class PageLinks(
    val gotoLinks: List<GotoLink> = emptyList(),
    val externalLinks: List<ExternalLink> = emptyList(),
)

data class PageTextBlock(
    val text: String,
    val bounds: List<PageRect>,
)

interface PageNavigationController {
    val currentPageIndex: StateFlow<Int>
    fun goToPage(index: Int)
    fun nextPage(): Boolean
    fun previousPage(): Boolean
}

/**
 * Engine-agnostic navigation state. The UI layer reports page changes (from the
 * rendering view) via [onViewportPageChanged]; [goToPage] forwards to [onGoToPage]
 * which the rendering view binds to its own scroll API.
 */
class MutablePageNavigationController(
    private val pageCountProvider: () -> Int = { 0 },
) : PageNavigationController {

    private val _currentPageIndex = kotlinx.coroutines.flow.MutableStateFlow(0)
    override val currentPageIndex: StateFlow<Int> = _currentPageIndex

    /** Bound by the rendering view; returns false when the request could not be applied. */
    var onGoToPage: ((Int) -> Boolean)? = null

    override fun goToPage(index: Int) {
        val clamped = index.coerceIn(0, (pageCountProvider() - 1).coerceAtLeast(0))
        val applied = onGoToPage?.invoke(clamped) ?: false
        if (applied) _currentPageIndex.value = clamped
    }

    override fun nextPage(): Boolean {
        val target = _currentPageIndex.value + 1
        if (target >= pageCountProvider()) return false
        goToPage(target)
        return true
    }

    override fun previousPage(): Boolean {
        val target = _currentPageIndex.value - 1
        if (target < 0) return false
        goToPage(target)
        return true
    }

    /** Called by the UI layer when the visible page changes. */
    fun onViewportPageChanged(pageIndex: Int) {
        _currentPageIndex.value = pageIndex.coerceAtLeast(0)
    }
}

/**
 * Reads PDF technical metadata during import without owning the engine lifecycle.
 * Implemented over the engine in core:pdf.
 */
interface DocumentMetadataReader {
    suspend fun read(source: DocumentSource, localFile: File?): AppResult<DocumentTechnicalMetadata>
}