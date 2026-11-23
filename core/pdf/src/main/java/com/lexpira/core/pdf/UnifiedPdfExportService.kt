package com.lexpira.core.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.pdf.PdfDocument as AndroidPdfDocument
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Size
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.pdf.EditablePdfDocument
import androidx.pdf.ExperimentalPdfApi
import androidx.pdf.MutableEditsDraft
import androidx.pdf.PdfDocument as AndroidxPdfDocument
import androidx.pdf.PdfPasswordException
import androidx.pdf.SandboxedPdfLoader
import androidx.pdf.annotation.content.HighlightAnnotation
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.preferences.ExtendedMarginPref
import com.lexpira.core.common.preferences.ExtendedMarginSide
import com.lexpira.core.common.preferences.MarginPaperPattern
import com.lexpira.core.ink.ExtendedMarginGeometry
import com.lexpira.core.ink.InkStroke
import com.lexpira.core.ink.LexpiraTextureBitmapStore
import com.lexpira.core.ink.StrokeRebuilder
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/**
 * Ink representation strategy inside the unified PDF export dialog.
 */
enum class UnifiedInkExportMode {
    /** Re-readable PDF `PathPdfObject` polylines (single width & color per stroke). */
    VECTOR_PATHS,
    /** High-DPI appearance stamps (`StampAnnotation` + `ImagePdfObject`) preserving pressure & tilt. */
    APPEARANCE_STAMPS,
    /** Omit handwritten ink strokes from the exported PDF. */
    NONE,
}

/**
 * Page selection for [UnifiedPdfExportService]. Indices are 0-based.
 */
sealed interface ExportPageRange {
    data object All : ExportPageRange
    data class Custom(val pages: List<Int>) : ExportPageRange
}

/**
 * Parses 1-based user page range strings (e.g. `"1-5, 8, 10-12"`) into sorted, deduplicated
 * 0-based page indices validated against [pageCount].
 */
object ExportPageRangeParser {

    fun parse(raw: String, pageCount: Int): AppResult<List<Int>> {
        if (pageCount <= 0) {
            return AppResult.Err(AppError.Storage("Document has no pages"))
        }
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            return AppResult.Ok((0 until pageCount).toList())
        }
        val selected = LinkedHashSet<Int>()
        val tokens = trimmed.split(",")
        for (rawToken in tokens) {
            val token = rawToken.trim()
            if (token.isEmpty()) continue
            if (token.contains("-")) {
                val parts = token.split("-")
                if (parts.size != 2) {
                    return AppResult.Err(AppError.Storage("Invalid page range token: '$token'"))
                }
                val start1 = parts[0].trim().toIntOrNull()
                val end1 = parts[1].trim().toIntOrNull()
                if (start1 == null || end1 == null || start1 < 1 || end1 < start1 || end1 > pageCount) {
                    return AppResult.Err(
                        AppError.Storage("Page range '$token' must be within 1..$pageCount"),
                    )
                }
                for (p1 in start1..end1) selected.add(p1 - 1)
            } else {
                val p1 = token.toIntOrNull()
                if (p1 == null || p1 < 1 || p1 > pageCount) {
                    return AppResult.Err(
                        AppError.Storage("Page '$token' must be within 1..$pageCount"),
                    )
                }
                selected.add(p1 - 1)
            }
        }
        if (selected.isEmpty()) {
            return AppResult.Err(AppError.Storage("Select at least one page to export"))
        }
        return AppResult.Ok(selected.sorted())
    }
}

data class UnifiedExportOptions(
    val inkMode: UnifiedInkExportMode = UnifiedInkExportMode.APPEARANCE_STAMPS,
    val includeTextHighlights: Boolean = true,
    val includeTextMarkApproximations: Boolean = true,
    val includeExtendedMargin: Boolean = false,
    val extendedMarginConfig: ExtendedMarginPref = ExtendedMarginPref(),
    val pageRange: ExportPageRange = ExportPageRange.All,
    val password: String? = null,
)

data class UnifiedExportReport(
    val inkMode: UnifiedInkExportMode,
    val exportedStrokeCount: Int,
    val exportedTextMarkCount: Int,
    val skippedTextMarkCount: Int,
    val exportedPageCount: Int,
    val totalSourcePageCount: Int,
    val extendedMarginApplied: Boolean,
    val renderedWithExpandedCanvas: Boolean,
    val outputUri: Uri,
)

/**
 * Seam allowing JVM/Robolectric unit tests to verify password protection, page-range filtering,
 * extended-margin expansion, and never-overwrite guardrails without requiring the remote
 * `androidx.pdf` sandboxed document service process.
 */
internal interface UnifiedPdfExportBackend {
    suspend fun export(
        sourceUri: Uri,
        outputUri: Uri,
        strokesByPage: Map<Int, List<InkStroke>>,
        textMarks: List<TextMarkPdfExportService.TextMark>,
        options: UnifiedExportOptions,
    ): AppResult<UnifiedExportReport>
}

/**
 * Single unified PDF export pipeline combining handwritten ink (vector paths / appearance stamps / none),
 * text highlights, optional underline/strikethrough approximations, optional extended virtual margin
 * canvas expansion, page-range selection, and password-protected source support.
 *
 * Safety guarantees:
 * - Source PDF bytes are NEVER overwritten (`sourceUri == outputUri` and canonical same-file checks refused).
 * - Uses native `EditablePdfDocument` (preserving selectable PDF text, outlines, and links) whenever
 *   all pages are exported without canvas widening; uses Android's framework `PdfDocument` canvas writer
 *   when exporting a custom page subset or widened extended-margin pages.
 */
@OptIn(ExperimentalPdfApi::class)
@Singleton
class UnifiedPdfExportService internal constructor(
    private val context: Context,
    private val backend: UnifiedPdfExportBackend,
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(
        context = context,
        backend = AndroidUnifiedPdfExportBackend(context.applicationContext),
    )

    suspend fun export(
        sourceUri: Uri,
        outputUri: Uri,
        strokesByPage: Map<Int, List<InkStroke>>,
        textMarks: List<TextMarkPdfExportService.TextMark>,
        options: UnifiedExportOptions = UnifiedExportOptions(),
    ): AppResult<UnifiedExportReport> = withContext(Dispatchers.IO) {
        if (isSameResource(sourceUri, outputUri)) {
            return@withContext AppResult.Err(
                AppError.Storage("Export target must differ from the source document"),
            )
        }
        val selectedCustomPages = (options.pageRange as? ExportPageRange.Custom)?.pages
        if (selectedCustomPages != null && selectedCustomPages.isEmpty()) {
            return@withContext AppResult.Err(
                AppError.Storage("Select at least one page to export"),
            )
        }
        val hasExportIntent = options.inkMode != UnifiedInkExportMode.NONE ||
            options.includeTextHighlights ||
            options.includeTextMarkApproximations ||
            options.includeExtendedMargin ||
            options.pageRange is ExportPageRange.Custom
        if (!hasExportIntent) {
            return@withContext AppResult.Err(AppError.Storage("Nothing selected to export"))
        }

        backend.export(
            sourceUri = sourceUri,
            outputUri = outputUri,
            strokesByPage = strokesByPage,
            textMarks = textMarks,
            options = options,
        )
    }

    companion object {
        internal fun isSameResource(sourceUri: Uri, outputUri: Uri): Boolean {
            if (sourceUri == outputUri) return true
            if (sourceUri.scheme == "file" && outputUri.scheme == "file") {
                val srcPath = sourceUri.path?.let { runCatching { File(it).canonicalPath }.getOrNull() }
                val dstPath = outputUri.path?.let { runCatching { File(it).canonicalPath }.getOrNull() }
                if (srcPath != null && srcPath == dstPath) return true
            }
            return false
        }

        internal fun resolvePages(pageRange: ExportPageRange, totalPages: Int): AppResult<List<Int>> {
            if (totalPages <= 0) {
                return AppResult.Err(AppError.Storage("Document has no pages"))
            }
            return when (pageRange) {
                ExportPageRange.All -> AppResult.Ok((0 until totalPages).toList())
                is ExportPageRange.Custom -> {
                    val valid = pageRange.pages.distinct().sorted()
                    if (valid.isEmpty() || valid.any { it !in 0 until totalPages }) {
                        AppResult.Err(AppError.Storage("Page range is out of bounds (1..$totalPages)"))
                    } else {
                        AppResult.Ok(valid)
                    }
                }
            }
        }

        internal fun filterApplicableMarks(
            textMarks: List<TextMarkPdfExportService.TextMark>,
            selectedPages: Set<Int>,
            includeHighlights: Boolean,
            includeApproximations: Boolean,
        ): Pair<List<TextMarkPdfExportService.TextMark>, Int> {
            val onSelectedPages = textMarks.filter { it.pageIndex in selectedPages }
            val applicable = onSelectedPages.filter { mark ->
                when (mark.type) {
                    TextMarkPdfExportService.TextMarkType.HIGHLIGHT -> includeHighlights
                    TextMarkPdfExportService.TextMarkType.UNDERLINE,
                    TextMarkPdfExportService.TextMarkType.STRIKETHROUGH,
                    -> includeApproximations
                }
            }
            val skipped = onSelectedPages.size - applicable.size
            return applicable to skipped
        }
    }
}

@OptIn(ExperimentalPdfApi::class)
private class AndroidUnifiedPdfExportBackend(
    private val context: Context,
) : UnifiedPdfExportBackend {

    override suspend fun export(
        sourceUri: Uri,
        outputUri: Uri,
        strokesByPage: Map<Int, List<InkStroke>>,
        textMarks: List<TextMarkPdfExportService.TextMark>,
        options: UnifiedExportOptions,
    ): AppResult<UnifiedExportReport> {
        val loader = SandboxedPdfLoader(context, Dispatchers.IO)
        var document: AndroidxPdfDocument? = null
        try {
            document = loader.openDocument(sourceUri, options.password)
            val totalPages = document.pageCount
            val selectedPages = when (val resolved = UnifiedPdfExportService.resolvePages(options.pageRange, totalPages)) {
                is AppResult.Ok -> resolved.value
                is AppResult.Err -> return resolved
            }
            val selectedPageSet = selectedPages.toSet()

            val allStrokesOnPages = selectedPages.flatMap { strokesByPage[it].orEmpty() }
            val effectiveMarginConfig = if (options.includeExtendedMargin) {
                val firstWidth = runCatching { document.getPageInfo(selectedPages.first()).width.toFloat() }
                    .getOrDefault(612f)
                ExtendedMarginGeometry.effectiveExportConfig(
                    configured = options.extendedMarginConfig,
                    strokes = allStrokesOnPages,
                    defaultPageWidthPoints = firstWidth,
                )
            } else {
                ExtendedMarginPref()
            }
            val applyExpandedMargin = options.includeExtendedMargin && effectiveMarginConfig.isEnabled
            val isPageSubset = selectedPages.size < totalPages

            val (applicableMarks, skippedMarks) = UnifiedPdfExportService.filterApplicableMarks(
                textMarks = textMarks,
                selectedPages = selectedPageSet,
                includeHighlights = options.includeTextHighlights,
                includeApproximations = options.includeTextMarkApproximations,
            )

            return if (!applyExpandedMargin && !isPageSubset) {
                exportNativeEditable(
                    document = document,
                    outputUri = outputUri,
                    selectedPages = selectedPages,
                    strokesByPage = strokesByPage,
                    applicableMarks = applicableMarks,
                    skippedMarks = skippedMarks,
                    options = options,
                )
            } else {
                exportExpandedOrRangedPdf(
                    document = document,
                    outputUri = outputUri,
                    selectedPages = selectedPages,
                    strokesByPage = strokesByPage,
                    applicableMarks = applicableMarks,
                    skippedMarks = skippedMarks,
                    options = options,
                    marginConfig = effectiveMarginConfig,
                    applyExpandedMargin = applyExpandedMargin,
                )
            }
        } catch (e: PdfPasswordException) {
            return AppResult.Err(AppError.DocumentProtected("Source document is password protected"))
        } catch (e: SecurityException) {
            return AppResult.Err(AppError.PermissionRevoked("Lost access to the source document"))
        } catch (e: java.io.IOException) {
            return AppResult.Err(AppError.Storage("Export failed: ${e.message}", e))
        } catch (e: Exception) {
            return AppResult.Err(AppError.Storage("Export failed: ${e.message}", e))
        } finally {
            runCatching { document?.close() }
        }
    }

    private suspend fun exportNativeEditable(
        document: AndroidxPdfDocument,
        outputUri: Uri,
        selectedPages: List<Int>,
        strokesByPage: Map<Int, List<InkStroke>>,
        applicableMarks: List<TextMarkPdfExportService.TextMark>,
        skippedMarks: Int,
        options: UnifiedExportOptions,
    ): AppResult<UnifiedExportReport> {
        val editable = document as? EditablePdfDocument
            ?: return AppResult.Err(
                AppError.FeatureUnavailable("This build of the PDF engine does not support editing"),
            )

        val stampRenderer = if (options.inkMode == UnifiedInkExportMode.APPEARANCE_STAMPS) {
            CanvasStrokeRenderer.create(LexpiraTextureBitmapStore.shared)
        } else {
            null
        }
        val marksByPage = applicableMarks.groupBy { it.pageIndex }
        var exportedStrokes = 0
        var exportedMarks = 0

        for (pageIndex in selectedPages) {
            val pageStrokes = if (options.inkMode == UnifiedInkExportMode.NONE) {
                emptyList()
            } else {
                strokesByPage[pageIndex].orEmpty()
            }
            val pageMarks = marksByPage[pageIndex].orEmpty()
            if (pageStrokes.isEmpty() && pageMarks.isEmpty()) continue

            val draft = MutableEditsDraft()
            var hasDraftEdits = false

            for (mark in pageMarks) {
                val rects = mark.toRects()
                if (rects.isEmpty()) continue
                draft.insert(HighlightAnnotation(pageIndex, rects, mark.colorArgb.toInt()))
                hasDraftEdits = true
                exportedMarks++
            }

            when (options.inkMode) {
                UnifiedInkExportMode.NONE -> Unit
                UnifiedInkExportMode.VECTOR_PATHS -> {
                    for (stroke in pageStrokes) {
                        editable.addPageObject(pageIndex, stroke.toPathPdfObject())
                        exportedStrokes++
                    }
                }
                UnifiedInkExportMode.APPEARANCE_STAMPS -> {
                    for (stroke in pageStrokes) {
                        draft.insert(stroke.toStampAnnotation(pageIndex, stampRenderer!!))
                        hasDraftEdits = true
                        exportedStrokes++
                    }
                }
            }

            if (hasDraftEdits) {
                editable.applyEdits(draft.toEditsDraft())
            }
        }

        val handle = editable.createWriteHandle()
        try {
            val pfd: ParcelFileDescriptor = context.contentResolver.openFileDescriptor(outputUri, "w")
                ?: return AppResult.Err(AppError.Storage("Cannot open export destination"))
            pfd.use { descriptor ->
                handle.writeTo(descriptor)
            }
        } finally {
            runCatching { handle.close() }
        }

        return AppResult.Ok(
            UnifiedExportReport(
                inkMode = options.inkMode,
                exportedStrokeCount = exportedStrokes,
                exportedTextMarkCount = exportedMarks,
                skippedTextMarkCount = skippedMarks,
                exportedPageCount = selectedPages.size,
                totalSourcePageCount = document.pageCount,
                extendedMarginApplied = false,
                renderedWithExpandedCanvas = false,
                outputUri = outputUri,
            ),
        )
    }

    private suspend fun exportExpandedOrRangedPdf(
        document: AndroidxPdfDocument,
        outputUri: Uri,
        selectedPages: List<Int>,
        strokesByPage: Map<Int, List<InkStroke>>,
        applicableMarks: List<TextMarkPdfExportService.TextMark>,
        skippedMarks: Int,
        options: UnifiedExportOptions,
        marginConfig: ExtendedMarginPref,
        applyExpandedMargin: Boolean,
    ): AppResult<UnifiedExportReport> {
        val marksByPage = applicableMarks.groupBy { it.pageIndex }
        val stampRenderer = if (options.inkMode == UnifiedInkExportMode.APPEARANCE_STAMPS) {
            runCatching { CanvasStrokeRenderer.create(LexpiraTextureBitmapStore.shared) }.getOrNull()
        } else {
            null
        }

        val outPdf = AndroidPdfDocument()
        var exportedStrokes = 0
        var exportedMarks = 0
        try {
            selectedPages.forEachIndexed { outIndex, pageIndex ->
                val info = document.getPageInfo(pageIndex)
                val srcWidthPt = info.width.toFloat().coerceAtLeast(1f)
                val srcHeightPt = info.height.toFloat().coerceAtLeast(1f)
                val expandedWidthPt = if (applyExpandedMargin) {
                    ExtendedMarginGeometry.exportExpandedPageWidth(srcWidthPt, marginConfig)
                } else {
                    srcWidthPt
                }
                val pageOffsetX = if (applyExpandedMargin) {
                    ExtendedMarginGeometry.exportPageOffsetX(srcWidthPt, marginConfig)
                } else {
                    0f
                }

                val pageInfo = AndroidPdfDocument.PageInfo.Builder(
                    expandedWidthPt.roundToInt().coerceAtLeast(1),
                    srcHeightPt.roundToInt().coerceAtLeast(1),
                    outIndex + 1,
                ).create()
                val page = outPdf.startPage(pageInfo)
                try {
                    val canvas = page.canvas
                    canvas.drawColor(0xFFFFFFFF.toInt())

                    // 1. Render source PDF page at print-friendly scale (2x points, capped at 2400px).
                    val longest = maxOf(srcWidthPt, srcHeightPt, 1f)
                    val renderScale = (2400f / longest).coerceIn(1f, 2.5f)
                    val bmpW = (srcWidthPt * renderScale).roundToInt().coerceAtLeast(1)
                    val bmpH = (srcHeightPt * renderScale).roundToInt().coerceAtLeast(1)
                    val pageBitmap: Bitmap? = runCatching {
                        document.getPageBitmapSource(pageIndex).use { src ->
                            src.getBitmap(Size(bmpW, bmpH), null)
                        }
                    }.getOrNull()
                    if (pageBitmap != null) {
                        try {
                            canvas.drawBitmap(
                                pageBitmap,
                                Rect(0, 0, pageBitmap.width, pageBitmap.height),
                                RectF(pageOffsetX, 0f, pageOffsetX + srcWidthPt, srcHeightPt),
                                null,
                            )
                        } finally {
                            pageBitmap.recycle()
                        }
                    }

                    // 2. Render extended virtual margin paper strip & guides if enabled.
                    if (applyExpandedMargin) {
                        drawExportMarginStrip(canvas, srcWidthPt, srcHeightPt, pageOffsetX, marginConfig)
                    }

                    // 3. Draw text marks shifted by pageOffsetX.
                    val pageMarks = marksByPage[pageIndex].orEmpty()
                    val markPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
                    for (mark in pageMarks) {
                        val rects = mark.toRects()
                        if (rects.isEmpty()) continue
                        val baseColor = mark.colorArgb.toInt()
                        val alpha = if (mark.type == TextMarkPdfExportService.TextMarkType.HIGHLIGHT) 0x55 else 0xCC
                        markPaint.color = (alpha shl 24) or (baseColor and 0x00FFFFFF)
                        for (r in rects) {
                            canvas.drawRect(
                                r.left + pageOffsetX,
                                r.top,
                                r.right + pageOffsetX,
                                r.bottom,
                                markPaint,
                            )
                        }
                        exportedMarks++
                    }

                    // 4. Draw ink strokes shifted by pageOffsetX.
                    val pageStrokes = if (options.inkMode == UnifiedInkExportMode.NONE) {
                        emptyList()
                    } else {
                        strokesByPage[pageIndex].orEmpty()
                    }
                    if (pageStrokes.isNotEmpty()) {
                        val saveCount = canvas.save()
                        try {
                            canvas.translate(pageOffsetX, 0f)
                            val identity = Matrix()
                            for (stroke in pageStrokes) {
                                if (options.inkMode == UnifiedInkExportMode.APPEARANCE_STAMPS && stampRenderer != null) {
                                    val rendered = runCatching {
                                        val ink = StrokeRebuilder.toInkStroke(stroke, StrokeRebuilder.brushFor(stroke, null))
                                        stampRenderer.draw(canvas, ink, identity)
                                    }.isSuccess
                                    if (!rendered) {
                                        drawVectorStrokeFallback(canvas, stroke)
                                    }
                                } else {
                                    drawVectorStrokeFallback(canvas, stroke)
                                }
                                exportedStrokes++
                            }
                        } finally {
                            canvas.restoreToCount(saveCount)
                        }
                    }
                } finally {
                    outPdf.finishPage(page)
                }
            }

            val pfd: ParcelFileDescriptor = context.contentResolver.openFileDescriptor(outputUri, "w")
                ?: return AppResult.Err(AppError.Storage("Cannot open export destination"))
            pfd.use { descriptor ->
                FileOutputStream(descriptor.fileDescriptor).use { outStream ->
                    outPdf.writeTo(outStream)
                    outStream.flush()
                }
            }
        } finally {
            runCatching { outPdf.close() }
        }

        return AppResult.Ok(
            UnifiedExportReport(
                inkMode = options.inkMode,
                exportedStrokeCount = exportedStrokes,
                exportedTextMarkCount = exportedMarks,
                skippedTextMarkCount = skippedMarks,
                exportedPageCount = selectedPages.size,
                totalSourcePageCount = document.pageCount,
                extendedMarginApplied = applyExpandedMargin,
                renderedWithExpandedCanvas = true,
                outputUri = outputUri,
            ),
        )
    }

    private fun drawExportMarginStrip(
        canvas: Canvas,
        srcWidthPt: Float,
        srcHeightPt: Float,
        pageOffsetX: Float,
        config: ExtendedMarginPref,
    ) {
        val marginRect = ExtendedMarginGeometry.marginRectPageSpace(srcWidthPt, srcHeightPt, config) ?: return
        val left = marginRect.left + pageOffsetX
        val right = marginRect.right + pageOffsetX
        val fillPaint = Paint().apply {
            style = Paint.Style.FILL
            color = 0xFFFAF9F5.toInt()
        }
        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
            color = 0x4464748B
        }
        canvas.drawRect(left, 0f, right, srcHeightPt, fillPaint)
        val seamX = if (config.side == ExtendedMarginSide.RIGHT) left else right
        canvas.drawLine(seamX, 0f, seamX, srcHeightPt, dividerPaint)

        when (config.pattern) {
            MarginPaperPattern.PLAIN -> Unit
            MarginPaperPattern.RULED -> {
                val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 0.5f
                    color = 0x2664748B
                }
                var y = ExtendedMarginGeometry.DEFAULT_RULED_LINE_SPACING_PT
                while (y < srcHeightPt) {
                    canvas.drawLine(left + 6f, y, right - 6f, y, guidePaint)
                    y += ExtendedMarginGeometry.DEFAULT_RULED_LINE_SPACING_PT
                }
            }
            MarginPaperPattern.DOTTED -> {
                val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                    color = 0x3664748B
                }
                val step = ExtendedMarginGeometry.DEFAULT_DOT_SPACING_PT
                var y = step
                while (y < srcHeightPt) {
                    var x = left + step * 0.5f
                    while (x < right - step * 0.3f) {
                        canvas.drawCircle(x, y, 0.8f, dotPaint)
                        x += step
                    }
                    y += step
                }
            }
        }
    }

    private fun drawVectorStrokeFallback(canvas: Canvas, stroke: InkStroke) {
        if (stroke.samples.isEmpty()) return
        val alpha = (stroke.style.opacity.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = stroke.style.baseThickness
            color = (alpha shl 24) or (stroke.style.colorArgb and 0x00FFFFFF)
        }
        if (stroke.samples.size == 1) {
            val s = stroke.samples[0]
            paint.style = Paint.Style.FILL
            canvas.drawCircle(s.x, s.y, stroke.style.baseThickness * 0.5f, paint)
            return
        }
        val path = Path().apply {
            moveTo(stroke.samples[0].x, stroke.samples[0].y)
            for (i in 1 until stroke.samples.size) {
                lineTo(stroke.samples[i].x, stroke.samples[i].y)
            }
        }
        canvas.drawPath(path, paint)
    }
}
