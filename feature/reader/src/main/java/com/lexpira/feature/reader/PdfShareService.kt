package com.lexpira.feature.reader

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.lexpira.core.annotation.model.AnnotationType
import com.lexpira.core.annotation.repository.AnnotationRepository
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.document.*
import com.lexpira.core.ink.InkRepository
import com.lexpira.core.pdf.AnnotationExportService
import com.lexpira.core.pdf.TextMarkPdfExportService
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import javax.inject.Inject

/** Share a new app-private copy only. No credentials, broad file grants or private
 * Samsung intents; Notes can be selected in the standard Android PDF share sheet. */
class PdfShareService @Inject constructor(@ApplicationContext private val context: Context,
    private val documents: DocumentRepository, private val ink: InkRepository,
    private val annotations: AnnotationRepository, private val inkExport: AnnotationExportService,
    private val marksExport: TextMarkPdfExportService) {
    suspend fun prepare(id: String, includeMarks: Boolean, password: String? = null): AppResult<Uri> = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "shared-pdfs").apply { mkdirs() }
        val created = mutableListOf<File>()
        try {
            dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000L }?.forEach { it.delete() }
            require(dir.listFiles().orEmpty().size < 30) { "Share cache is full; retry after older shares expire." }
            val source = documents.resolveSource(DocumentId(id)).getOrNull() ?: error("Source unavailable")
            val sourceUri = when (source) { is DocumentSource.LocalCopy -> Uri.fromFile(File(source.absolutePath)); is DocumentSource.ReferencedUri -> Uri.parse(source.uri) }
            fun output(): Pair<File, Uri> {
                val file = File(dir, "tomevo-${UUID.randomUUID()}.pdf").also { created += it }
                return file to FileProvider.getUriForFile(context, "${context.packageName}.shared-pdfs", file)
            }
            val (copy, copyUri) = output()
            context.contentResolver.openInputStream(sourceUri)?.use { input -> copy.outputStream().use { out ->
                val buffer = ByteArray(65536); var count = 0L
                while (true) { val n = input.read(buffer); if (n < 0) break; count += n
                    require(count <= 256L * 1024 * 1024) { "PDF exceeds the 256 MiB sharing limit" }; out.write(buffer, 0, n) }
            } } ?: error("Cannot read source PDF")
            var resultUri = copyUri
            if (includeMarks) {
                val strokes = ink.strokesForDocument(id).first()
                if (strokes.isNotEmpty()) {
                    val (_, uri) = output()
                    require(inkExport.export(resultUri, strokes.groupBy { it.pageIndex }, uri,
                        AnnotationExportService.Mode.APPEARANCE_STAMPS, password = password) is AppResult.Ok) { "Ink export failed" }
                    resultUri = uri
                }
                val marks = annotations.forDocument(DocumentId(id)).filter { it.type.isTextMark }.flatMap { annotation ->
                    annotation.anchors.flatMap { anchor -> anchor.pageGeometry.map { page ->
                        TextMarkPdfExportService.TextMark(annotation.id.value, page.pageIndex, when (annotation.type) {
                            AnnotationType.TEXT_UNDERLINE -> TextMarkPdfExportService.TextMarkType.UNDERLINE
                            AnnotationType.TEXT_STRIKETHROUGH -> TextMarkPdfExportService.TextMarkType.STRIKETHROUGH
                            else -> TextMarkPdfExportService.TextMarkType.HIGHLIGHT
                        }, annotation.colorArgb, page.quads.map { TextMarkPdfExportService.MarkQuad(it.left, it.top, it.right, it.bottom) })
                    } }
                }
                if (marks.isNotEmpty()) {
                    val (_, uri) = output()
                    require(marksExport.export(resultUri, marks, uri, includeApproximations = true, password = password) is AppResult.Ok) { "Text-mark export failed" }
                    resultUri = uri
                }
            }
            // Intermediate files contain private content too; only the final copy is retained.
            created.filterNot { FileProvider.getUriForFile(context, "${context.packageName}.shared-pdfs", it) == resultUri }.forEach { it.delete() }
            AppResult.ok(resultUri)
        } catch (e: CancellationException) { created.forEach { it.delete() }; throw e
        } catch (e: Exception) { created.forEach { it.delete() }; AppResult.err(AppError.Storage(e.message ?: "Could not prepare PDF share")) }
    }
}

fun pdfShareIntent(uri: Uri): Intent = Intent(Intent.ACTION_SEND).apply {
    type = "application/pdf"
    putExtra(Intent.EXTRA_STREAM, uri)
    clipData = ClipData.newRawUri("PDF", uri)
    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
}
