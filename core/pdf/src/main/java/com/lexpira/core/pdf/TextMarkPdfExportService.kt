package com.lexpira.core.pdf

import android.content.Context
import android.graphics.RectF
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.pdf.EditablePdfDocument
import androidx.pdf.ExperimentalPdfApi
import androidx.pdf.MutableEditsDraft
import androidx.pdf.PdfPasswordException
import androidx.pdf.SandboxedPdfLoader
import androidx.pdf.annotation.content.HighlightAnnotation
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * PDF export of TEXT MARKS (Phase 3 §20). Maps Lexpira text annotations onto the
 * ONLY standard annotation type this engine exposes (verified via javap — see
 * docs/research/pdf-annotation-compatibility.md):
 *
 * - TEXT_HIGHLIGHT   -> `HighlightAnnotation` (exact: one quad point set per line).
 * - TEXT_UNDERLINE   -> `HighlightAnnotation` approximation: each line quad is THINNED
 *   to its bottom strip (visual underline look). Approximate by nature.
 * - TEXT_STRIKETHROUGH -> `HighlightAnnotation` approximation: thinned to the quad's
 *   center strip. Approximate by nature.
 *
 * Approximations are OPT-IN ([includeApproximations]); when disabled, underline and
 * strikeout marks are SKIPPED and counted in the report rather than misrepresented.
 * Comment threads and margin notes have NO representable PDF target in this engine
 * version and are NEVER exported here (Markdown/JSON only).
 *
 * Safety: the source file is NEVER modified — the export writes a new document via
 * the engine write handle to a user-chosen destination; source==destination refused.
 */
@OptIn(ExperimentalPdfApi::class)
@Singleton
class TextMarkPdfExportService @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    enum class TextMarkType { HIGHLIGHT, UNDERLINE, STRIKETHROUGH }

    data class TextMark(
        val annotationId: String,
        val pageIndex: Int,
        val type: TextMarkType,
        val colorArgb: Long,
        /** Line quads in PDF page points (multi-line marks keep per-line quads). */
        val quads: List<MarkQuad>,
    )

    data class MarkQuad(val left: Float, val top: Float, val right: Float, val bottom: Float)

    data class ExportReport(
        val exportedCount: Int,
        val skippedCount: Int,
        val pageCount: Int,
        val outputUri: Uri,
    )

    suspend fun export(
        sourceUri: Uri,
        marks: List<TextMark>,
        outputUri: Uri,
        includeApproximations: Boolean = false,
        password: String? = null,
    ): AppResult<ExportReport> = withContext(Dispatchers.IO) {
        if (sourceUri == outputUri) {
            return@withContext AppResult.Err(
                AppError.Storage("Export target must differ from the source document")
            )
        }
        val applicable = marks.filter { it.type == TextMarkType.HIGHLIGHT || includeApproximations }
        val skipped = marks.size - applicable.size
        if (applicable.isEmpty()) {
            return@withContext AppResult.Err(AppError.Storage("Nothing to export"))
        }

        val loader = SandboxedPdfLoader(context.applicationContext, Dispatchers.IO)
        var document: EditablePdfDocument? = null
        try {
            val opened = loader.openDocument(sourceUri, password)
            document = opened as? EditablePdfDocument
                ?: return@withContext AppResult.Err(
                    AppError.FeatureUnavailable("This build of the PDF engine does not support editing")
                )

            val byPage = applicable.groupBy { it.pageIndex }
            for ((pageIndex, pageMarks) in byPage) {
                val draft = MutableEditsDraft()
                for (mark in pageMarks) {
                    val rects = mark.toRects()
                    if (rects.isEmpty()) continue
                    draft.insert(HighlightAnnotation(pageIndex, rects, mark.colorArgb.toInt()))
                }
                document.applyEdits(draft.toEditsDraft())
            }

            val handle = document.createWriteHandle()
            try {
                val pfd: ParcelFileDescriptor = context.contentResolver.openFileDescriptor(outputUri, "w")
                    ?: return@withContext AppResult.Err(AppError.Storage("Cannot open export destination"))
                pfd.use { descriptor -> handle.writeTo(descriptor) }
            } finally {
                runCatching { handle.close() }
            }

            AppResult.Ok(
                ExportReport(
                    exportedCount = applicable.count { it.quads.isNotEmpty() },
                    skippedCount = skipped,
                    pageCount = document.pageCount,
                    outputUri = outputUri,
                )
            )
        } catch (e: PdfPasswordException) {
            AppResult.Err(AppError.DocumentProtected("Source document is password protected"))
        } catch (e: SecurityException) {
            AppResult.Err(AppError.PermissionRevoked("Lost access to the source document"))
        } catch (e: java.io.IOException) {
            AppResult.Err(AppError.Storage("Export failed: ${e.message}", e))
        } catch (e: Exception) {
            AppResult.Err(AppError.Storage("Export failed: ${e.message}", e))
        } finally {
            runCatching { document?.close() }
        }
    }
}

/**
 * Pure mapping from stored mark geometry to PDF annotation rects.
 * - HIGHLIGHT: quads as-is (per-line, never merged into one rectangle).
 * - UNDERLINE: thinned to the bottom ~25% of each line quad.
 * - STRIKETHROUGH: thinned to the center ~25% strip of each line quad.
 * (Pure Kotlin so the mapping is JVM-testable; see ExportGuardrailTest style.)
 */
internal fun TextMarkPdfExportService.TextMark.toRects(): List<RectF> = quads.map { quad ->
    when (type) {
        TextMarkPdfExportService.TextMarkType.HIGHLIGHT ->
            RectF(quad.left, quad.top, quad.right, quad.bottom)
        TextMarkPdfExportService.TextMarkType.UNDERLINE -> {
            val strip = (quad.bottom - quad.top) * 0.25f
            RectF(quad.left, quad.bottom - strip, quad.right, quad.bottom)
        }
        TextMarkPdfExportService.TextMarkType.STRIKETHROUGH -> {
            val mid = (quad.top + quad.bottom) / 2f
            val strip = (quad.bottom - quad.top) * 0.125f
            RectF(quad.left, mid - strip, quad.right, mid + strip)
        }
    }
}