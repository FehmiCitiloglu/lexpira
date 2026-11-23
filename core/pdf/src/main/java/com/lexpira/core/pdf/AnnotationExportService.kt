package com.lexpira.core.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.RectF
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.pdf.EditablePdfDocument
import androidx.pdf.ExperimentalPdfApi
import androidx.pdf.MutableEditsDraft
import androidx.pdf.PdfPasswordException
import androidx.pdf.SandboxedPdfLoader
import androidx.pdf.annotation.content.ImagePdfObject
import androidx.pdf.annotation.content.PathPdfObject
import androidx.pdf.annotation.content.StampAnnotation
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.ink.InkStroke
import com.lexpira.core.ink.LexpiraTextureBitmapStore
import com.lexpira.core.ink.StrokeRebuilder
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Safe annotation export. ALWAYS writes a new file (the caller supplies a SAF
 * `ACTION_CREATE_DOCUMENT` output Uri); a source==output Uri is refused outright, so
 * the original PDF is never overwritten. Failure is atomic: the engine write handle
 * only produces bytes when every edit applied successfully, and errors leave any
 * previously exported file untouched.
 *
 * Modes (honestly labeled — see docs/research/pdf-export-strategy.md):
 * - [Mode.VECTOR_PATHS]: one PDF path object per stroke via
 *   `EditablePdfDocument.addPageObject` (vector, re-readable through `getPageObjects`;
   * single color+width per stroke — per-stroke pressure profile is NOT representable
 *   in this path type).
 * - [Mode.APPEARANCE_STAMPS]: per-stroke rendered stamp (`StampAnnotation` +
 *   `ImagePdfObject`) built with `CanvasStrokeRenderer` on public APIs only —
 *   preserves the visual appearance incl. pressure/tilt shading (pdf-ink's own
 *   `Stroke.toStampAnnotation` is internal API and deliberately NOT used).
 */
@OptIn(ExperimentalPdfApi::class)
@Singleton
class AnnotationExportService @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    val appContext: Context get() = context.applicationContext

    enum class Mode { VECTOR_PATHS, APPEARANCE_STAMPS }

    data class ExportReport(
        val mode: Mode,
        val strokeCount: Int,
        val pageCount: Int,
        val outputUri: Uri,
    )

    suspend fun export(
        sourceUri: Uri,
        strokesByPage: Map<Int, List<InkStroke>>,
        outputUri: Uri,
        mode: Mode,
        password: String? = null,
    ): AppResult<ExportReport> = withContext(Dispatchers.IO) {
        if (sourceUri == outputUri) {
            return@withContext AppResult.Err(
                AppError.Storage("Export target must differ from the source document")
            )
        }
        val total = strokesByPage.values.sumOf { it.size }
        if (total == 0) {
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

            val stampRenderer = if (mode == Mode.APPEARANCE_STAMPS) {
                CanvasStrokeRenderer.create(LexpiraTextureBitmapStore.shared)
            } else {
                null
            }
            for ((pageIndex, strokes) in strokesByPage) {
                if (strokes.isEmpty()) continue
                when (mode) {
                    Mode.VECTOR_PATHS -> {
                        for (stroke in strokes) {
                            document.addPageObject(pageIndex, stroke.toPathPdfObject())
                        }
                    }
                    Mode.APPEARANCE_STAMPS -> {
                        val draft = MutableEditsDraft()
                        for (stroke in strokes) {
                            draft.insert(stroke.toStampAnnotation(pageIndex, stampRenderer!!))
                        }
                        document.applyEdits(draft.toEditsDraft())
                    }
                }
            }

            val handle = document.createWriteHandle()
            try {
                val pfd: ParcelFileDescriptor = context.contentResolver.openFileDescriptor(outputUri, "w")
                    ?: return@withContext AppResult.Err(AppError.Storage("Cannot open export destination"))
                pfd.use { descriptor ->
                    handle.writeTo(descriptor)
                }
            } finally {
                runCatching { handle.close() }
            }

            AppResult.Ok(
                ExportReport(
                    mode = mode,
                    strokeCount = total,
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
 * Renders a stroke's vector mesh into a bitmap stamp (appearance mode) using the same
 * public renderer the on-screen layer uses — what you wrote is what exports.
 */
@OptIn(ExperimentalPdfApi::class, androidx.ink.brush.ExperimentalInkCustomBrushApi::class)
internal fun InkStroke.toStampAnnotation(
    pageIndex: Int,
    renderer: CanvasStrokeRenderer = CanvasStrokeRenderer.create(LexpiraTextureBitmapStore.shared),
): StampAnnotation {
    val inkStroke = StrokeRebuilder.toInkStroke(this, StrokeRebuilder.brushFor(this, null))
    val paddedBounds = computeStampBounds(this)
    val bitmap = renderStampBitmap(paddedBounds) { canvas, matrix ->
        renderer.draw(canvas, inkStroke, matrix)
    }
    return StampAnnotation(
        pageIndex,
        paddedBounds,
        listOf(ImagePdfObject(bitmap, paddedBounds)),
    )
}

internal fun computeStampBounds(stroke: InkStroke): RectF {
    val pad = stroke.style.baseThickness.coerceAtLeast(2f)
    return RectF(
        stroke.bounds.left - pad,
        stroke.bounds.top - pad,
        stroke.bounds.right + pad,
        stroke.bounds.bottom + pad,
    )
}

internal fun renderStampBitmap(
    paddedBounds: RectF,
    density: Float = STAMP_DENSITY,
    drawStroke: (Canvas, Matrix) -> Unit,
): Bitmap {
    val widthPx = (paddedBounds.width() * density).toInt().coerceAtLeast(1)
    val heightPx = (paddedBounds.height() * density).toInt().coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val matrix = Matrix().apply {
        setScale(density, density)
        postTranslate(-paddedBounds.left * density, -paddedBounds.top * density)
    }
    val saveCount = canvas.save()
    try {
        canvas.concat(matrix)
        drawStroke(canvas, matrix)
    } finally {
        canvas.restoreToCount(saveCount)
    }
    return bitmap
}

private const val STAMP_DENSITY = 3f // 3 px per PDF point: print-quality stamps

/**
 * Converts a stroke to a PDF path object (vector mode). The polyline follows the
 * stored samples in PDF page coordinates; width is the stroke's base thickness.
 */
@OptIn(ExperimentalPdfApi::class)
internal fun InkStroke.toPathPdfObject(): PathPdfObject {
    val inputs = ArrayList<PathPdfObject.PathInput>(samples.size * 2)
    samples.forEachIndexed { index, sample ->
        val command = if (index == 0) PathPdfObject.PathInput.MOVE_TO else PathPdfObject.PathInput.LINE_TO
        inputs += PathPdfObject.PathInput(sample.x, sample.y, command)
    }
    if (samples.size == 1) {
        val dot = samples[0]
        inputs += PathPdfObject.PathInput(dot.x + 0.01f, dot.y + 0.01f, PathPdfObject.PathInput.LINE_TO)
    }
    return PathPdfObject(style.colorArgb, style.baseThickness, inputs)
}