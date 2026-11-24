package com.lexpira.core.pdfedit

import android.content.Context
import android.graphics.Color
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.document.PageRect
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLine
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationMarkup
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationSquareCircle
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceDictionary
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceStream
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDBorderStyleDictionary
import com.tom_roush.pdfbox.util.Matrix
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.PI

/**
 * Manages user-created editable PDF objects in `EDIT` mode:
 * - Standard ISO-32000 `/Subtype /FreeText` text boxes with embedded Unicode TTF support,
 *   multiline wrapping, alignment, background fill, border, opacity, and `/AP` appearance streams.
 * - EXIF-aware user image insertion preserving aspect ratio and avoiding unnecessary JPEG recompression.
 * - Basic vector shape annotations (`Square`, `Circle`, `Line`).
 *
 * Explicitly does NOT implement white-rectangle "fake editing" of existing embedded PDF text.
 */
@Singleton
class PdfBoxObjectEditor @Inject constructor(
    @ApplicationContext private val context: Context?,
) : PdfObjectEditor {

    private val scratchDir: File? get() = context?.cacheDir?.let { File(it, "pdfbox-scratch") }

    override suspend fun readTextBoxes(
        sourceFile: File,
        password: String?,
    ): AppResult<List<PdfTextBoxSpec>> = withContext(Dispatchers.IO) {
        PdfBoxBootstrap.ensureInitialized(context)
        runCatching {
            PdfBoxBootstrap.loadDocument(sourceFile, password, scratchDir).use { doc ->
                val result = mutableListOf<PdfTextBoxSpec>()
                for (pageIndex in 0 until doc.numberOfPages) {
                    val page = doc.getPage(pageIndex)
                    val box = PdfCoordinateTransform.boxInfoFor(page)
                    for (ann in page.annotations) {
                        if (ann.subtype != "FreeText") continue
                        val rect = ann.rectangle ?: continue
                        val visual = PdfCoordinateTransform.pdfToVisualRect(box, rect)
                        val pdfName = ann.annotationName?.takeIf { it.isNotBlank() }
                        val objectId = pdfName?.removePrefix(FREETEXT_PREFIX) ?: "ft-$pageIndex-${result.size}"
                        val q = ann.cosObject.getInt(COSName.Q, 0)
                        val alignment = when (q) {
                            1 -> PdfTextAlignment.CENTER
                            2 -> PdfTextAlignment.RIGHT
                            else -> PdfTextAlignment.LEFT
                        }
                        val da = ann.cosObject.getString(COSName.DA).orEmpty()
                        val fontSize = parseFontSizeFromDa(da) ?: 13f
                        val textColor = parseColorFromDa(da) ?: 0xFF111827
                        val bgColor = ann.color?.components?.let { rgbToArgb(it) }
                        val borderWidth = ann.cosObject.getCOSDictionary(COSName.BS)?.getFloat(COSName.W, 0f) ?: 0f
                        val opacity = (ann as? PDAnnotationMarkup)?.constantOpacity ?: 1f
                        result += PdfTextBoxSpec(
                            objectId = objectId,
                            pageIndex = pageIndex,
                            rect = PdfPageRectDto.from(visual),
                            text = ann.contents.orEmpty(),
                            fontSizePt = fontSize,
                            fontChoice = PdfFontChoice.UNICODE_SANS,
                            textColorArgb = textColor,
                            alignment = alignment,
                            backgroundColorArgb = bgColor,
                            borderColorArgb = if (borderWidth > 0f) 0xFF94A3B8 else null,
                            borderWidthPt = borderWidth,
                            opacity = opacity.coerceIn(0.1f, 1f),
                            author = (ann as? PDAnnotationMarkup)?.titlePopup ?: "Lexpira",
                        )
                    }
                }
                AppResult.Ok(result)
            }
        }.getOrElse { err ->
            AppResult.Err(AppError.DocumentCorrupted("Failed to read FreeText annotations: ${err.message}"))
        }
    }

    override suspend fun upsertTextBox(
        sourceFile: File,
        outputFile: File,
        textBox: PdfTextBoxSpec,
        password: String?,
    ): AppResult<ObjectMutationReport> = withContext(Dispatchers.IO) {
        PdfBoxBootstrap.ensureInitialized(context)
        if (isSameFile(sourceFile, outputFile)) {
            return@withContext AppResult.Err(AppError.Storage("Output file must differ from source file"))
        }
        runCatching {
            PdfBoxBootstrap.loadDocument(sourceFile, password, scratchDir).use { doc ->
                enforceAnnotationPermission(doc)
                if (textBox.pageIndex !in 0 until doc.numberOfPages) {
                    return@withContext AppResult.Err(AppError.Storage("Page index ${textBox.pageIndex} out of bounds"))
                }
                val page = doc.getPage(textBox.pageIndex)
                val box = PdfCoordinateTransform.boxInfoFor(page)
                val clamped = PdfCoordinateTransform.clampToPageBounds(box, textBox.rect.toPageRect())
                val clampedSpec = textBox.copy(rect = PdfPageRectDto.from(clamped))

                val resolved = PdfBoxBootstrap.resolveFont(doc, context, textBox.fontChoice, textBox.text)
                val pdfName = "$FREETEXT_PREFIX${textBox.objectId}"
                val ann = createFreeTextAnnotation(doc, box, clampedSpec, resolved, pdfName)

                val updatedList = page.annotations.filterNot { it.annotationName == pdfName }.toMutableList()
                updatedList.add(ann)
                page.annotations = updatedList

                saveStaged(doc, outputFile)
                AppResult.Ok(
                    ObjectMutationReport(
                        objectId = textBox.objectId,
                        fontSubstituted = resolved.substituted,
                        fontNote = resolved.substitutionNote,
                    ),
                )
            }
        }.getOrElse { err ->
            AppResult.Err(AppError.Storage("Failed to write text box: ${err.message}", err))
        }
    }

    override suspend fun deleteTextBox(
        sourceFile: File,
        outputFile: File,
        pageIndex: Int,
        objectId: String,
        password: String?,
    ): AppResult<Boolean> = withContext(Dispatchers.IO) {
        PdfBoxBootstrap.ensureInitialized(context)
        if (isSameFile(sourceFile, outputFile)) {
            return@withContext AppResult.Err(AppError.Storage("Output file must differ from source file"))
        }
        runCatching {
            PdfBoxBootstrap.loadDocument(sourceFile, password, scratchDir).use { doc ->
                enforceAnnotationPermission(doc)
                if (pageIndex !in 0 until doc.numberOfPages) {
                    return@withContext AppResult.Ok(false)
                }
                val page = doc.getPage(pageIndex)
                val pdfName = "$FREETEXT_PREFIX$objectId"
                val current = page.annotations
                val kept = current.filterNot { it.annotationName == pdfName || it.annotationName == objectId }
                val removed = kept.size != current.size
                if (removed) {
                    page.annotations = kept.toMutableList()
                }
                saveStaged(doc, outputFile)
                AppResult.Ok(removed)
            }
        }.getOrElse { err ->
            AppResult.Err(AppError.Storage("Failed to delete text box: ${err.message}", err))
        }
    }

    override suspend fun addImageObject(
        sourceFile: File,
        outputFile: File,
        imageObject: PdfImageObjectSpec,
        password: String?,
    ): AppResult<ObjectMutationReport> = withContext(Dispatchers.IO) {
        PdfBoxBootstrap.ensureInitialized(context)
        if (isSameFile(sourceFile, outputFile)) {
            return@withContext AppResult.Err(AppError.Storage("Output file must differ from source file"))
        }
        runCatching {
            val imgFile = File(imageObject.imageFilePath)
            if (!imgFile.exists()) {
                return@withContext AppResult.Err(AppError.Storage("Image file does not exist"))
            }
            PdfBoxBootstrap.loadDocument(sourceFile, password, scratchDir).use { doc ->
                enforceModifyPermission(doc)
                if (imageObject.pageIndex !in 0 until doc.numberOfPages) {
                    return@withContext AppResult.Err(AppError.Storage("Page index out of bounds"))
                }
                val page = doc.getPage(imageObject.pageIndex)
                val box = PdfCoordinateTransform.boxInfoFor(page)
                val (xobj, exifRot) = PdfBoxPageMutator.loadExifAwareImageXObject(doc, imgFile)

                val requested = PdfCoordinateTransform.clampToPageBounds(box, imageObject.rect.toPageRect())
                val finalRect = if (imageObject.preserveAspectRatio && xobj.width > 0 && xobj.height > 0) {
                    val aspect = xobj.width.toFloat() / xobj.height.toFloat()
                    val w = requested.width
                    val h = (w / aspect).coerceIn(16f, box.visualHeight)
                    PdfCoordinateTransform.clampToPageBounds(
                        box,
                        PageRect(requested.left, requested.top, requested.left + w, requested.top + h),
                    )
                } else {
                    requested
                }

                val pdRect = PdfCoordinateTransform.visualToPdfRect(box, finalRect)
                val rotDeg = ((imageObject.rotationDegrees % 360) + 360) % 360
                PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                    cs.saveGraphicsState()
                    if (imageObject.opacity < 0.999f) {
                        val gs = PDExtendedGraphicsState().apply {
                            nonStrokingAlphaConstant = imageObject.opacity.coerceIn(0.05f, 1f)
                        }
                        cs.setGraphicsStateParameters(gs)
                    }
                    if (rotDeg != 0) {
                        val cx = pdRect.lowerLeftX + pdRect.width / 2f
                        val cy = pdRect.lowerLeftY + pdRect.height / 2f
                        cs.transform(Matrix.getTranslateInstance(cx, cy))
                        cs.transform(Matrix.getRotateInstance(-rotDeg * PI / 180.0, 0f, 0f))
                        cs.drawImage(xobj, -pdRect.width / 2f, -pdRect.height / 2f, pdRect.width, pdRect.height)
                    } else {
                        cs.drawImage(xobj, pdRect.lowerLeftX, pdRect.lowerLeftY, pdRect.width, pdRect.height)
                    }
                    cs.restoreGraphicsState()
                }
                saveStaged(doc, outputFile)
                AppResult.Ok(
                    ObjectMutationReport(
                        objectId = imageObject.objectId,
                        exifOrientationApplied = exifRot,
                    ),
                )
            }
        }.getOrElse { err ->
            AppResult.Err(AppError.Storage("Failed to insert image object: ${err.message}", err))
        }
    }

    override suspend fun upsertShapeObject(
        sourceFile: File,
        outputFile: File,
        shape: PdfShapeObjectSpec,
        password: String?,
    ): AppResult<ObjectMutationReport> = withContext(Dispatchers.IO) {
        PdfBoxBootstrap.ensureInitialized(context)
        if (isSameFile(sourceFile, outputFile)) {
            return@withContext AppResult.Err(AppError.Storage("Output file must differ from source file"))
        }
        runCatching {
            PdfBoxBootstrap.loadDocument(sourceFile, password, scratchDir).use { doc ->
                enforceAnnotationPermission(doc)
                if (shape.pageIndex !in 0 until doc.numberOfPages) {
                    return@withContext AppResult.Err(AppError.Storage("Page index out of bounds"))
                }
                val page = doc.getPage(shape.pageIndex)
                val box = PdfCoordinateTransform.boxInfoFor(page)
                val clamped = PdfCoordinateTransform.clampToPageBounds(box, shape.rect.toPageRect(), 8f, 8f)
                val pdRect = PdfCoordinateTransform.visualToPdfRect(box, clamped)
                val pdfName = "$SHAPE_PREFIX${shape.objectId}"
                val strokeColor = PdfBoxAnnotationCodec.argbToPdColor(shape.strokeColorArgb)
                val fillColor = shape.fillColorArgb?.let { PdfBoxAnnotationCodec.argbToPdColor(it) }
                val alpha = shape.opacity.coerceIn(0.05f, 1f)
                val width = shape.strokeWidthPt.coerceIn(0.5f, 24f)

                val ann = when (shape.kind) {
                    PdfBasicShapeKind.SQUARE,
                    PdfBasicShapeKind.CIRCLE,
                    -> {
                        val sub = if (shape.kind == PdfBasicShapeKind.SQUARE) {
                            PDAnnotationSquareCircle.SUB_TYPE_SQUARE
                        } else {
                            PDAnnotationSquareCircle.SUB_TYPE_CIRCLE
                        }
                        PDAnnotationSquareCircle(sub).apply {
                            rectangle = pdRect
                            color = strokeColor
                            if (fillColor != null) interiorColor = fillColor
                            constantOpacity = alpha
                            borderStyle = PDBorderStyleDictionary().apply { this.width = width }
                            annotationName = pdfName
                            isPrinted = true
                            val apStream = PDAppearanceStream(doc).apply {
                                bBox = PDRectangle(0f, 0f, pdRect.width, pdRect.height)
                                resources = PDResources()
                            }
                            PDPageContentStream(doc, apStream).use { cs ->
                                val gs = PDExtendedGraphicsState().apply {
                                    strokingAlphaConstant = alpha
                                    nonStrokingAlphaConstant = alpha
                                }
                                cs.setGraphicsStateParameters(gs)
                                cs.setStrokingColor(strokeColor)
                                cs.setLineWidth(width)
                                if (fillColor != null) cs.setNonStrokingColor(fillColor)
                                val half = width * 0.5f
                                val rw = (pdRect.width - width).coerceAtLeast(1f)
                                val rh = (pdRect.height - width).coerceAtLeast(1f)
                                if (shape.kind == PdfBasicShapeKind.SQUARE) {
                                    cs.addRect(half, half, rw, rh)
                                } else {
                                    val k = 0.55228475f
                                    val cx = pdRect.width * 0.5f
                                    val cy = pdRect.height * 0.5f
                                    val rx = rw * 0.5f
                                    val ry = rh * 0.5f
                                    cs.moveTo(cx - rx, cy)
                                    cs.curveTo(cx - rx, cy + ry * k, cx - rx * k, cy + ry, cx, cy + ry)
                                    cs.curveTo(cx + rx * k, cy + ry, cx + rx, cy + ry * k, cx + rx, cy)
                                    cs.curveTo(cx + rx, cy - ry * k, cx + rx * k, cy - ry, cx, cy - ry)
                                    cs.curveTo(cx - rx * k, cy - ry, cx - rx, cy - ry * k, cx - rx, cy)
                                    cs.closePath()
                                }
                                if (fillColor != null) cs.fillAndStroke() else cs.stroke()
                            }
                            appearance = PDAppearanceDictionary().apply { setNormalAppearance(apStream) }
                        }
                    }

                    PdfBasicShapeKind.LINE -> {
                        val sVis = shape.lineStart ?: PdfPointDto(clamped.left, clamped.top)
                        val eVis = shape.lineEnd ?: PdfPointDto(clamped.right, clamped.bottom)
                        val (sx, sy) = PdfCoordinateTransform.visualToPdfPoint(box, sVis.x, sVis.y)
                        val (ex, ey) = PdfCoordinateTransform.visualToPdfPoint(box, eVis.x, eVis.y)
                        PDAnnotationLine().apply {
                            rectangle = pdRect
                            line = floatArrayOf(sx, sy, ex, ey)
                            color = strokeColor
                            constantOpacity = alpha
                            borderStyle = PDBorderStyleDictionary().apply { this.width = width }
                            annotationName = pdfName
                            isPrinted = true
                            val apStream = PDAppearanceStream(doc).apply {
                                bBox = PDRectangle(0f, 0f, pdRect.width, pdRect.height)
                                resources = PDResources()
                            }
                            PDPageContentStream(doc, apStream).use { cs ->
                                val gs = PDExtendedGraphicsState().apply { strokingAlphaConstant = alpha }
                                cs.setGraphicsStateParameters(gs)
                                cs.setStrokingColor(strokeColor)
                                cs.setLineWidth(width)
                                cs.moveTo(sx - pdRect.lowerLeftX, sy - pdRect.lowerLeftY)
                                cs.lineTo(ex - pdRect.lowerLeftX, ey - pdRect.lowerLeftY)
                                cs.stroke()
                            }
                            appearance = PDAppearanceDictionary().apply { setNormalAppearance(apStream) }
                        }
                    }
                }

                val updatedList = page.annotations.filterNot { it.annotationName == pdfName }.toMutableList()
                updatedList.add(ann)
                page.annotations = updatedList
                saveStaged(doc, outputFile)
                AppResult.Ok(ObjectMutationReport(objectId = shape.objectId))
            }
        }.getOrElse { err ->
            AppResult.Err(AppError.Storage("Failed to write shape object: ${err.message}", err))
        }
    }

    override suspend fun deleteShapeObject(
        sourceFile: File,
        outputFile: File,
        pageIndex: Int,
        objectId: String,
        password: String?,
    ): AppResult<Boolean> = withContext(Dispatchers.IO) {
        PdfBoxBootstrap.ensureInitialized(context)
        if (isSameFile(sourceFile, outputFile)) {
            return@withContext AppResult.Err(AppError.Storage("Output file must differ from source file"))
        }
        runCatching {
            PdfBoxBootstrap.loadDocument(sourceFile, password, scratchDir).use { doc ->
                enforceAnnotationPermission(doc)
                if (pageIndex !in 0 until doc.numberOfPages) return@withContext AppResult.Ok(false)
                val page = doc.getPage(pageIndex)
                val pdfName = "$SHAPE_PREFIX$objectId"
                val current = page.annotations
                val kept = current.filterNot { it.annotationName == pdfName || it.annotationName == objectId }
                val removed = kept.size != current.size
                if (removed) {
                    page.annotations = kept.toMutableList()
                }
                saveStaged(doc, outputFile)
                AppResult.Ok(removed)
            }
        }.getOrElse { err ->
            AppResult.Err(AppError.Storage("Failed to delete shape object: ${err.message}", err))
        }
    }

    // ---- Helpers ---------------------------------------------------------------

    private fun enforceAnnotationPermission(doc: PDDocument) {
        if (!doc.isEncrypted) return
        val ap = doc.currentAccessPermission ?: return
        if (!ap.canModifyAnnotations() && !ap.canModify()) {
            throw SecurityException("Document permissions do not allow adding or modifying annotations.")
        }
    }

    private fun enforceModifyPermission(doc: PDDocument) {
        if (!doc.isEncrypted) return
        val ap = doc.currentAccessPermission ?: return
        if (!ap.canModify()) {
            throw SecurityException("Document permissions do not allow modifying page content.")
        }
    }

    private fun saveStaged(doc: PDDocument, outputFile: File) {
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
    }

    private fun isSameFile(a: File, b: File): Boolean =
        runCatching { a.canonicalPath == b.canonicalPath }.getOrDefault(a.absolutePath == b.absolutePath)

    private fun parseFontSizeFromDa(da: String): Float? =
        Regex("""(\d+(?:\.\d+)?)\s+Tf""").find(da)?.groupValues?.getOrNull(1)?.toFloatOrNull()

    private fun parseColorFromDa(da: String): Long? {
        val m = Regex("""(\d+(?:\.\d+)?)\s+(\d+(?:\.\d+)?)\s+(\d+(?:\.\d+)?)\s+rg""").find(da) ?: return null
        val r = (m.groupValues[1].toFloatOrNull()?.coerceIn(0f, 1f) ?: 0f) * 255f
        val g = (m.groupValues[2].toFloatOrNull()?.coerceIn(0f, 1f) ?: 0f) * 255f
        val b = (m.groupValues[3].toFloatOrNull()?.coerceIn(0f, 1f) ?: 0f) * 255f
        return (0xFFL shl 24) or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong()
    }

    private fun rgbToArgb(comps: FloatArray): Long {
        val (r, g, b) = when (comps.size) {
            1 -> Triple(comps[0], comps[0], comps[0])
            3 -> Triple(comps[0], comps[1], comps[2])
            else -> Triple(1f, 0.99f, 0.90f)
        }
        return (0xFFL shl 24) or
            ((r.coerceIn(0f, 1f) * 255f).toLong() shl 16) or
            ((g.coerceIn(0f, 1f) * 255f).toLong() shl 8) or
            (b.coerceIn(0f, 1f) * 255f).toLong()
    }

    companion object {
        const val FREETEXT_PREFIX = "lexpira:v1:freetext:"
        const val SHAPE_PREFIX = "lexpira:v1:shape:"

        fun createFreeTextAnnotation(
            doc: PDDocument,
            box: PdfCoordinateTransform.PageBoxInfo,
            textBox: PdfTextBoxSpec,
            resolved: PdfBoxBootstrap.ResolvedFont,
            pdfNameOverride: String? = null,
        ): PDAnnotationMarkup {
            val pdRect = PdfCoordinateTransform.visualToPdfRect(box, textBox.rect.toPageRect())
            val fontSize = textBox.fontSizePt.coerceIn(6f, 72f)
            val textColorInt = textBox.textColorArgb.toInt()
            val tr = Color.red(textColorInt) / 255f
            val tg = Color.green(textColorInt) / 255f
            val tb = Color.blue(textColorInt) / 255f
            val alpha = textBox.opacity.coerceIn(0.1f, 1f)

            val dict = COSDictionary().apply {
                setName(COSName.TYPE, COSName.ANNOT.name)
                setName(COSName.SUBTYPE, "FreeText")
                setString(COSName.NM, pdfNameOverride ?: "$FREETEXT_PREFIX${textBox.objectId}")
                setString(COSName.CONTENTS, textBox.text)
                setString(COSName.T, textBox.author)
                setInt(
                    COSName.Q,
                    when (textBox.alignment) {
                        PdfTextAlignment.LEFT -> 0
                        PdfTextAlignment.CENTER -> 1
                        PdfTextAlignment.RIGHT -> 2
                    },
                )
                setString(
                    COSName.DA,
                    String.format(Locale.ROOT, "/Helv %.1f Tf %.3f %.3f %.3f rg", fontSize, tr, tg, tb),
                )
                setFloat(COSName.CA, alpha)
            }

            val ann = PDAnnotationMarkup(dict).apply {
                rectangle = pdRect
                textBox.backgroundColorArgb?.let { color = PdfBoxAnnotationCodec.argbToPdColor(it) }
                constantOpacity = alpha
                borderStyle = PDBorderStyleDictionary().apply {
                    width = textBox.borderWidthPt.coerceAtLeast(0f)
                }
                isPrinted = true
            }

            // Build an explicit /AP appearance stream with word-wrapped text and embedded Unicode font
            // so Acrobat, Foxit, Chrome, and macOS Preview render exact styling and Turkish characters.
            val apStream = PDAppearanceStream(doc).apply {
                bBox = PDRectangle(0f, 0f, pdRect.width.coerceAtLeast(10f), pdRect.height.coerceAtLeast(10f))
                resources = PDResources()
            }
            val padding = 4f + textBox.borderWidthPt
            val usableWidth = (pdRect.width - padding * 2f).coerceAtLeast(12f)
            val lines = wrapText(resolved.safeText, resolved.font, fontSize, usableWidth)

            PDPageContentStream(doc, apStream).use { cs ->
                val gs = PDExtendedGraphicsState().apply {
                    nonStrokingAlphaConstant = alpha
                    strokingAlphaConstant = alpha
                }
                cs.setGraphicsStateParameters(gs)
                textBox.backgroundColorArgb?.let { bg ->
                    cs.setNonStrokingColor(PdfBoxAnnotationCodec.argbToPdColor(bg))
                    cs.addRect(0f, 0f, pdRect.width, pdRect.height)
                    cs.fill()
                }
                if (textBox.borderWidthPt > 0f && textBox.borderColorArgb != null) {
                    val bw = textBox.borderWidthPt.coerceIn(0.5f, 8f)
                    cs.setStrokingColor(PdfBoxAnnotationCodec.argbToPdColor(textBox.borderColorArgb))
                    cs.setLineWidth(bw)
                    cs.addRect(bw * 0.5f, bw * 0.5f, (pdRect.width - bw).coerceAtLeast(1f), (pdRect.height - bw).coerceAtLeast(1f))
                    cs.stroke()
                }

                cs.setNonStrokingColor(PdfBoxAnnotationCodec.argbToPdColor(textBox.textColorArgb))
                val lineHeight = fontSize * 1.25f
                var baselineY = pdRect.height - padding - fontSize
                for (line in lines) {
                    if (baselineY < padding * 0.5f) break
                    val lineWidth = runCatching {
                        resolved.font.getStringWidth(line) / 1000f * fontSize
                    }.getOrDefault(0f)
                    val x = when (textBox.alignment) {
                        PdfTextAlignment.LEFT -> padding
                        PdfTextAlignment.CENTER -> ((pdRect.width - lineWidth) * 0.5f).coerceAtLeast(padding)
                        PdfTextAlignment.RIGHT -> (pdRect.width - padding - lineWidth).coerceAtLeast(padding)
                    }
                    cs.beginText()
                    cs.setFont(resolved.font, fontSize)
                    cs.newLineAtOffset(x, baselineY)
                    cs.showText(line)
                    cs.endText()
                    baselineY -= lineHeight
                }
            }
            ann.appearance = PDAppearanceDictionary().apply { setNormalAppearance(apStream) }
            return ann
        }

        private fun wrapText(
            text: String,
            font: com.tom_roush.pdfbox.pdmodel.font.PDFont,
            fontSize: Float,
            maxWidth: Float,
        ): List<String> {
            val out = mutableListOf<String>()
            val paragraphs = text.replace("\r\n", "\n").split('\n')
            for (para in paragraphs) {
                if (para.isEmpty()) {
                    out += ""
                    continue
                }
                val words = para.split(Regex("\\s+")).filter { it.isNotEmpty() }
                var current = StringBuilder()
                for (w in words) {
                    val candidate = if (current.isEmpty()) w else "$current $w"
                    val width = runCatching { font.getStringWidth(candidate) / 1000f * fontSize }.getOrDefault(0f)
                    if (width <= maxWidth || current.isEmpty()) {
                        current = StringBuilder(candidate)
                    } else {
                        out += current.toString()
                        current = StringBuilder(w)
                    }
                }
                if (current.isNotEmpty()) out += current.toString()
            }
            return out
        }
    }
}
