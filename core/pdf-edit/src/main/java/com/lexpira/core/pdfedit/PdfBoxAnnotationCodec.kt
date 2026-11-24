package com.lexpira.core.pdfedit

import android.content.Context
import android.graphics.Color
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.ImportedPdfAnnotationEntity
import com.lexpira.core.document.PageRect
import com.lexpira.core.ink.InkStroke
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSFloat
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDColor
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotation
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLine
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationMarkup
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationSquareCircle
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationText
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationTextMarkup
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceDictionary
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceStream
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDBorderStyleDictionary
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Versioned bidirectional codec between Lexpira annotations/ink and ISO-32000 Standard PDF
 * annotations (`Ink`, `Highlight`, `Underline`, `StrikeOut`, `Text`, `FreeText`, `Square`,
 * `Circle`, `Line`).
 *
 * Interoperability & safety rules enforced:
 * - Never applies Lexpira viewing themes (dark mode / sepia / hue-invert) to exported PDF colors.
 * - Keeps Editable PDF Ink (`/Subtype /Ink`) strictly separate from explicit Flattened Ink.
 * - Preserves all existing unknown/third-party PDF annotations untouched during export.
 * - Generates `/AP` appearance streams so Acrobat, Foxit, Chrome, and macOS Preview render edits.
 * - Deduplicates imported third-party annotations via deterministic SHA-256 provenance fingerprints
 *   stored in `imported_pdf_annotations`, so reopening a PDF never duplicates annotations.
 */
@Singleton
class PdfBoxAnnotationCodec @Inject constructor(
    @ApplicationContext private val context: Context?,
    private val database: LexpiraDatabase,
    private val timeProvider: TimeProvider,
) : PdfAnnotationCodec {

    private val scratchDir: File? get() = context?.cacheDir?.let { File(it, "pdfbox-scratch") }

    override suspend fun exportAnnotations(
        sourceFile: File,
        outputFile: File,
        annotations: List<PdfStandardAnnotationSpec>,
        inkStrokesByPage: Map<Int, List<InkStroke>>,
        inkStrategy: InkExportStrategy,
        password: String?,
    ): AppResult<AnnotationExportReport> = withContext(Dispatchers.IO) {
        PdfBoxBootstrap.ensureInitialized(context)
        if (runCatching { sourceFile.canonicalPath == outputFile.canonicalPath }.getOrDefault(false)) {
            return@withContext AppResult.Err(AppError.Storage("Annotation export must never overwrite the source PDF"))
        }

        runCatching {
            PdfBoxBootstrap.loadDocument(sourceFile, password, scratchDir).use { doc ->
                if (doc.isEncrypted && doc.currentAccessPermission?.canModifyAnnotations() == false &&
                    doc.currentAccessPermission?.canModify() == false
                ) {
                    return@withContext AppResult.Err(
                        AppError.DocumentProtected("Document permissions disallow modifying annotations."),
                    )
                }

                val warnings = mutableListOf<AnnotationExportWarning>()
                val portabilityCounts = mutableMapOf(
                    AnnotationPortability.FULLY_PORTABLE to 0,
                    AnnotationPortability.PARTIALLY_PORTABLE to 0,
                    AnnotationPortability.LEXPIRA_ONLY to 0,
                )
                var exportedCount = 0
                var editableInkCount = 0
                var flattenedInkCount = 0
                var preservedUnknownCount = 0

                // Count existing unknown/third-party annotations so we verify they stay preserved.
                for (p in 0 until doc.numberOfPages) {
                    for (existing in doc.getPage(p).annotations) {
                        if (mapSubtype(existing.subtype) == PdfStandardAnnotationType.UNKNOWN) {
                            preservedUnknownCount++
                        }
                    }
                }

                // Export structured non-ink annotations grouped by page
                val byPage = annotations.groupBy { it.pageIndex }
                val exportedByPdfName = HashMap<String, PDAnnotation>()

                for ((pageIndex, pageAnns) in byPage) {
                    if (pageIndex !in 0 until doc.numberOfPages) continue
                    val page = doc.getPage(pageIndex)
                    val box = PdfCoordinateTransform.boxInfoFor(page)
                    val existingList = page.annotations.toMutableList()

                    for (spec in pageAnns) {
                        // Replace previous Lexpira export of the same annotation ID rather than duplicating it,
                        // while leaving all third-party/unknown annotations untouched.
                        existingList.removeAll { it.annotationName == spec.pdfName }

                        val created = buildPdfAnnotation(doc, page, box, spec, warnings)
                        if (created != null) {
                            existingList.add(created)
                            exportedByPdfName[spec.pdfName] = created
                            exportedCount++
                            val port = classifyPortability(
                                type = spec.type,
                                hasReplies = spec.inReplyToPdfName != null,
                                hasPressureInk = false,
                            )
                            portabilityCounts[port] = (portabilityCounts[port] ?: 0) + 1
                        }
                    }
                    page.annotations = existingList

                    // Wire /IRT (In Reply To) links for comment replies where parent was exported on same page.
                    for (spec in pageAnns) {
                        val parentName = spec.inReplyToPdfName ?: continue
                        val child = exportedByPdfName[spec.pdfName]
                        val parent = exportedByPdfName[parentName]
                        if (child is PDAnnotationMarkup && parent != null) {
                            child.inReplyTo = parent
                            child.cosObject.setName(COSName.getPDFName("RT"), "R")
                        }
                    }
                }

                // Export S Pen Ink according to explicit user strategy (EDITABLE_PDF_INK vs FLATTENED_INK vs NONE)
                when (inkStrategy) {
                    InkExportStrategy.NONE -> Unit
                    InkExportStrategy.EDITABLE_PDF_INK -> {
                        for ((pageIndex, strokes) in inkStrokesByPage) {
                            if (pageIndex !in 0 until doc.numberOfPages || strokes.isEmpty()) continue
                            val page = doc.getPage(pageIndex)
                            val box = PdfCoordinateTransform.boxInfoFor(page)
                            val existingList = page.annotations.toMutableList()
                            for (stroke in strokes) {
                                val pdfName = "lexpira:v${PdfStandardAnnotationSpec.CODEC_VERSION}:ink:${stroke.id}"
                                existingList.removeAll { it.annotationName == pdfName }
                                val inkAnn = buildEditableInkAnnotation(doc, box, stroke, pdfName)
                                if (inkAnn != null) {
                                    existingList.add(inkAnn)
                                    editableInkCount++
                                    exportedCount++
                                    val port = classifyPortability(PdfStandardAnnotationType.INK, hasPressureInk = true)
                                    portabilityCounts[port] = (portabilityCounts[port] ?: 0) + 1
                                }
                            }
                            page.annotations = existingList
                        }
                        if (editableInkCount > 0) {
                            warnings += AnnotationExportWarning(
                                lexpiraId = "ink-summary",
                                portability = AnnotationPortability.PARTIALLY_PORTABLE,
                                message = "Exported $editableInkCount editable PDF Ink annotation(s). Standard PDF Ink uses uniform stroke width per stroke; pressure/tilt calligraphy remains intact inside Lexpira.",
                            )
                        }
                    }
                    InkExportStrategy.FLATTENED_INK -> {
                        for ((pageIndex, strokes) in inkStrokesByPage) {
                            if (pageIndex !in 0 until doc.numberOfPages || strokes.isEmpty()) continue
                            val page = doc.getPage(pageIndex)
                            val box = PdfCoordinateTransform.boxInfoFor(page)
                            flattenedInkCount += flattenInkStrokesOntoPage(doc, page, box, strokes)
                        }
                        if (flattenedInkCount > 0) {
                            warnings += AnnotationExportWarning(
                                lexpiraId = "ink-flattened",
                                portability = AnnotationPortability.PARTIALLY_PORTABLE,
                                message = "Flattened $flattenedInkCount stroke(s) directly into page content. Flattened ink is permanent artwork in the exported copy and is no longer editable as a PDF annotation; Lexpira's native strokes remain editable.",
                            )
                        }
                    }
                }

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

                AppResult.Ok(
                    AnnotationExportReport(
                        exportedCount = exportedCount,
                        editableInkCount = editableInkCount,
                        flattenedInkCount = flattenedInkCount,
                        preservedUnknownCount = preservedUnknownCount,
                        portabilityBreakdown = portabilityCounts,
                        warnings = warnings,
                    ),
                )
            }
        }.getOrElse { err ->
            AppResult.Err(AppError.Storage("Failed to export standard PDF annotations: ${err.message}", err))
        }
    }

    override suspend fun readAnnotations(
        sourceFile: File,
        password: String?,
    ): AppResult<List<ImportedPdfAnnotation>> = withContext(Dispatchers.IO) {
        PdfBoxBootstrap.ensureInitialized(context)
        runCatching {
            PdfBoxBootstrap.loadDocument(sourceFile, password, scratchDir).use { doc ->
                val out = ArrayList<ImportedPdfAnnotation>()
                for (pageIndex in 0 until doc.numberOfPages) {
                    val page = doc.getPage(pageIndex)
                    val box = PdfCoordinateTransform.boxInfoFor(page)
                    for (ann in page.annotations) {
                        val rawSubtype = ann.subtype ?: "Unknown"
                        if (rawSubtype == "Link" || rawSubtype == "Popup" || rawSubtype == "Widget") {
                            continue
                        }
                        val mappedType = mapSubtype(rawSubtype)
                        val pdfRect = ann.rectangle ?: PDRectangle(0f, 0f, 10f, 10f)
                        val visualRect = PdfCoordinateTransform.pdfToVisualRect(box, pdfRect)
                        val quadRects = extractQuadRects(ann, box)
                        val inkPaths = extractInkPaths(ann, box)
                        val colorArgb = extractColorArgb(ann)
                        val opacity = (ann as? PDAnnotationMarkup)?.constantOpacity ?: 1f
                        val contents = ann.contents.orEmpty()
                        val author = (ann as? PDAnnotationMarkup)?.titlePopup
                        val modDate = ann.modifiedDate
                        val strokeWidth = ann.cosObject.getCOSDictionary(COSName.BS)?.getFloat(COSName.W, 2f) ?: 2f
                        val pdfName = ann.annotationName?.takeIf { it.isNotBlank() }
                        val fingerprint = computeFingerprint(
                            pdfName = pdfName,
                            rawSubtype = rawSubtype,
                            pageIndex = pageIndex,
                            rect = visualRect,
                            colorArgb = colorArgb,
                            contents = contents,
                            inkPaths = inkPaths,
                        )
                        val supported = mappedType != PdfStandardAnnotationType.UNKNOWN
                        out += ImportedPdfAnnotation(
                            pdfName = pdfName,
                            pdfFingerprint = fingerprint,
                            subtype = mappedType,
                            rawSubtypeName = rawSubtype,
                            pageIndex = pageIndex,
                            rect = visualRect,
                            quadRects = quadRects,
                            inkPaths = inkPaths,
                            strokeWidthPt = strokeWidth,
                            colorArgb = colorArgb,
                            opacity = opacity.coerceIn(0.05f, 1f),
                            contents = contents,
                            author = author,
                            modifiedDate = modDate,
                            portability = classifyPortability(mappedType),
                            supportedForLexpiraImport = supported,
                        )
                    }
                }
                AppResult.Ok(out)
            }
        }.getOrElse { err ->
            AppResult.Err(AppError.DocumentCorrupted("Failed to read PDF annotations: ${err.message}"))
        }
    }

    override suspend fun importThirdPartyAnnotations(
        documentId: String,
        revisionId: String,
        sourceFile: File,
        password: String?,
    ): AppResult<ThirdPartyImportReport> = withContext(Dispatchers.IO) {
        val readResult = readAnnotations(sourceFile, password)
        val items = when (readResult) {
            is AppResult.Ok -> readResult.value
            is AppResult.Err -> return@withContext readResult
        }
        val now = timeProvider.nowMillis()
        val identitiesByPage = database.pdfEditDao()
            .activePageIdentities(documentId, revisionId)
            .associateBy { it.currentPageIndex }

        val newlyImported = mutableListOf<ImportedPdfAnnotation>()
        var deduplicatedSkipped = 0
        var preservedUnsupported = 0

        for (item in items) {
            // Skip annotations already imported by matching deterministic fingerprint or PDF /NM.
            val existingByFp = database.pdfEditDao().importedAnnotationByFingerprint(documentId, item.pdfFingerprint)
            val existingByName = item.pdfName?.let { database.pdfEditDao().importedAnnotationByPdfName(documentId, it) }
            if (existingByFp != null || existingByName != null) {
                deduplicatedSkipped++
                continue
            }

            if (!item.supportedForLexpiraImport) {
                preservedUnsupported++
            }

            val stablePageId = identitiesByPage[item.pageIndex]?.stablePageId
            val row = ImportedPdfAnnotationEntity(
                importId = "imp-${UUID.randomUUID()}",
                documentId = documentId,
                revisionId = revisionId,
                pdfAnnotationName = item.pdfName,
                pdfFingerprint = item.pdfFingerprint,
                pdfSubtype = item.rawSubtypeName,
                pageIndex = item.pageIndex,
                stablePageId = stablePageId,
                lexpiraAnnotationId = if (item.supportedForLexpiraImport && item.subtype != PdfStandardAnnotationType.INK) {
                    "ext-ann-${UUID.randomUUID()}"
                } else {
                    null
                },
                lexpiraInkStrokeId = if (item.subtype == PdfStandardAnnotationType.INK) {
                    "ext-ink-${UUID.randomUUID()}"
                } else {
                    null
                },
                portability = item.portability.name,
                preservedRaw = !item.supportedForLexpiraImport,
                importedAt = now,
            )
            val inserted = database.pdfEditDao().insertImportedAnnotation(row)
            if (inserted > 0L) {
                if (item.supportedForLexpiraImport) {
                    newlyImported += item
                }
            } else {
                deduplicatedSkipped++
            }
        }

        AppResult.Ok(
            ThirdPartyImportReport(
                totalPdfAnnotationsFound = items.size,
                newlyImportedCount = newlyImported.size,
                deduplicatedSkippedCount = deduplicatedSkipped,
                preservedUnsupportedCount = preservedUnsupported,
                importedItems = newlyImported,
            ),
        )
    }

    override fun classifyPortability(
        type: PdfStandardAnnotationType,
        hasReplies: Boolean,
        hasPressureInk: Boolean,
    ): AnnotationPortability = when (type) {
        PdfStandardAnnotationType.HIGHLIGHT,
        PdfStandardAnnotationType.UNDERLINE,
        PdfStandardAnnotationType.STRIKEOUT,
        PdfStandardAnnotationType.FREETEXT,
        PdfStandardAnnotationType.SQUARE,
        PdfStandardAnnotationType.CIRCLE,
        PdfStandardAnnotationType.LINE,
        -> AnnotationPortability.FULLY_PORTABLE

        PdfStandardAnnotationType.TEXT ->
            if (hasReplies) AnnotationPortability.PARTIALLY_PORTABLE else AnnotationPortability.FULLY_PORTABLE

        PdfStandardAnnotationType.INK ->
            if (hasPressureInk) AnnotationPortability.PARTIALLY_PORTABLE else AnnotationPortability.FULLY_PORTABLE

        PdfStandardAnnotationType.UNKNOWN -> AnnotationPortability.LEXPIRA_ONLY
    }

    // ---- PDFBox Builders -------------------------------------------------------

    private fun buildPdfAnnotation(
        doc: PDDocument,
        page: PDPage,
        box: PdfCoordinateTransform.PageBoxInfo,
        spec: PdfStandardAnnotationSpec,
        warnings: MutableList<AnnotationExportWarning>,
    ): PDAnnotation? {
        val pdRect = PdfCoordinateTransform.visualToPdfRect(box, spec.rect.toPageRect())
        val pdColor = argbToPdColor(spec.colorArgb)
        val alpha = spec.opacity.coerceIn(0.05f, 1f)

        val ann: PDAnnotation = when (spec.type) {
            PdfStandardAnnotationType.HIGHLIGHT,
            PdfStandardAnnotationType.UNDERLINE,
            PdfStandardAnnotationType.STRIKEOUT,
            -> {
                val subtype = when (spec.type) {
                    PdfStandardAnnotationType.HIGHLIGHT -> PDAnnotationTextMarkup.SUB_TYPE_HIGHLIGHT
                    PdfStandardAnnotationType.UNDERLINE -> PDAnnotationTextMarkup.SUB_TYPE_UNDERLINE
                    else -> PDAnnotationTextMarkup.SUB_TYPE_STRIKEOUT
                }
                PDAnnotationTextMarkup(subtype).apply {
                    rectangle = pdRect
                    color = pdColor
                    constantOpacity = alpha
                    val quads = if (spec.quadRects.isNotEmpty()) {
                        spec.quadRects.map { it.toPageRect() }
                    } else {
                        listOf(spec.rect.toPageRect())
                    }
                    quadPoints = PdfCoordinateTransform.visualRectsToQuadPoints(box, quads)
                    contents = spec.contents
                    titlePopup = spec.author
                    isPrinted = true
                    appearance = buildMarkupAppearance(doc, pdRect, spec.type, pdColor, alpha)
                }
            }

            PdfStandardAnnotationType.TEXT -> {
                PDAnnotationText().apply {
                    rectangle = pdRect
                    color = pdColor
                    constantOpacity = alpha
                    contents = spec.contents
                    titlePopup = spec.author
                    name = PDAnnotationText.NAME_COMMENT
                    isPrinted = true
                }
            }

            PdfStandardAnnotationType.FREETEXT -> {
                val resolved = PdfBoxBootstrap.resolveFont(doc, context, PdfFontChoice.UNICODE_SANS, spec.contents)
                if (resolved.substituted && resolved.substitutionNote != null) {
                    warnings += AnnotationExportWarning(
                        lexpiraId = spec.lexpiraId,
                        portability = AnnotationPortability.PARTIALLY_PORTABLE,
                        message = resolved.substitutionNote,
                    )
                }
                PdfBoxObjectEditor.createFreeTextAnnotation(
                    doc = doc,
                    box = box,
                    textBox = PdfTextBoxSpec(
                        objectId = spec.lexpiraId,
                        pageIndex = spec.pageIndex,
                        rect = spec.rect,
                        text = spec.contents,
                        fontSizePt = spec.fontSizePt,
                        fontChoice = PdfFontChoice.UNICODE_SANS,
                        textColorArgb = spec.colorArgb,
                        alignment = spec.textAlignment,
                        backgroundColorArgb = spec.backgroundColorArgb,
                        borderColorArgb = spec.borderColorArgb,
                        borderWidthPt = spec.borderWidthPt,
                        opacity = alpha,
                        author = spec.author,
                    ),
                    resolved = resolved,
                    pdfNameOverride = spec.pdfName,
                )
            }

            PdfStandardAnnotationType.SQUARE,
            PdfStandardAnnotationType.CIRCLE,
            -> {
                val subtype = if (spec.type == PdfStandardAnnotationType.SQUARE) {
                    PDAnnotationSquareCircle.SUB_TYPE_SQUARE
                } else {
                    PDAnnotationSquareCircle.SUB_TYPE_CIRCLE
                }
                PDAnnotationSquareCircle(subtype).apply {
                    rectangle = pdRect
                    color = pdColor
                    constantOpacity = alpha
                    contents = spec.contents
                    titlePopup = spec.author
                    spec.backgroundColorArgb?.let { interiorColor = argbToPdColor(it) }
                    borderStyle = PDBorderStyleDictionary().apply { width = spec.strokeWidthPt.coerceAtLeast(0.5f) }
                    isPrinted = true
                    appearance = buildShapeAppearance(
                        doc = doc,
                        rect = pdRect,
                        isCircle = spec.type == PdfStandardAnnotationType.CIRCLE,
                        strokeColor = pdColor,
                        fillColor = spec.backgroundColorArgb?.let { argbToPdColor(it) },
                        strokeWidth = spec.strokeWidthPt.coerceAtLeast(0.5f),
                        alpha = alpha,
                    )
                }
            }

            PdfStandardAnnotationType.LINE -> {
                val startVisual = spec.lineStart ?: PdfPointDto(spec.rect.left, spec.rect.top)
                val endVisual = spec.lineEnd ?: PdfPointDto(spec.rect.right, spec.rect.bottom)
                val (sx, sy) = PdfCoordinateTransform.visualToPdfPoint(box, startVisual.x, startVisual.y)
                val (ex, ey) = PdfCoordinateTransform.visualToPdfPoint(box, endVisual.x, endVisual.y)
                PDAnnotationLine().apply {
                    rectangle = pdRect
                    line = floatArrayOf(sx, sy, ex, ey)
                    color = pdColor
                    constantOpacity = alpha
                    contents = spec.contents
                    titlePopup = spec.author
                    borderStyle = PDBorderStyleDictionary().apply { width = spec.strokeWidthPt.coerceAtLeast(0.5f) }
                    isPrinted = true
                    appearance = buildLineAppearance(doc, pdRect, sx, sy, ex, ey, pdColor, spec.strokeWidthPt.coerceAtLeast(0.5f), alpha)
                }
            }

            PdfStandardAnnotationType.INK -> {
                buildStandardInkFromPaths(
                    doc = doc,
                    box = box,
                    paths = spec.inkPaths,
                    colorArgb = spec.colorArgb,
                    opacity = alpha,
                    strokeWidthPt = spec.strokeWidthPt,
                    pdfName = spec.pdfName,
                    author = spec.author,
                    contents = spec.contents,
                ) ?: return null
            }

            PdfStandardAnnotationType.UNKNOWN -> return null
        }

        ann.annotationName = spec.pdfName
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = if (spec.modifiedAtMillis > 0L) spec.modifiedAtMillis else timeProvider.nowMillis()
        }
        ann.setModifiedDate(cal)
        return ann
    }

    private fun buildEditableInkAnnotation(
        doc: PDDocument,
        box: PdfCoordinateTransform.PageBoxInfo,
        stroke: InkStroke,
        pdfName: String,
    ): PDAnnotation? {
        if (stroke.samples.isEmpty()) return null
        val path = stroke.samples.map { PdfPointDto(it.x, it.y) }
        val opacity = stroke.style.opacity.coerceIn(0.15f, 1f)
        return buildStandardInkFromPaths(
            doc = doc,
            box = box,
            paths = listOf(path),
            colorArgb = stroke.style.colorArgb.toLong() and 0xFFFFFFFFL,
            opacity = opacity,
            strokeWidthPt = stroke.style.baseThickness.coerceIn(0.5f, 48f),
            pdfName = pdfName,
            author = "Lexpira S Pen",
            contents = "",
        )
    }

    private fun buildStandardInkFromPaths(
        doc: PDDocument,
        box: PdfCoordinateTransform.PageBoxInfo,
        paths: List<List<PdfPointDto>>,
        colorArgb: Long,
        opacity: Float,
        strokeWidthPt: Float,
        pdfName: String,
        author: String,
        contents: String,
    ): PDAnnotation? {
        val nonEmpty = paths.filter { it.isNotEmpty() }
        if (nonEmpty.isEmpty()) return null

        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        val pdfInkList = COSArray()
        val convertedPaths = ArrayList<List<Pair<Float, Float>>>(nonEmpty.size)

        for (p in nonEmpty) {
            val singlePathArr = COSArray()
            val conv = ArrayList<Pair<Float, Float>>(p.size)
            for (pt in p) {
                val (px, py) = PdfCoordinateTransform.visualToPdfPoint(box, pt.x, pt.y)
                singlePathArr.add(COSFloat(px))
                singlePathArr.add(COSFloat(py))
                conv += px to py
                if (px < minX) minX = px
                if (py < minY) minY = py
                if (px > maxX) maxX = px
                if (py > maxY) maxY = py
            }
            pdfInkList.add(singlePathArr)
            convertedPaths += conv
        }

        val pad = strokeWidthPt.coerceAtLeast(2f)
        val rect = PDRectangle(
            minX - pad,
            minY - pad,
            (maxX - minX + pad * 2f).coerceAtLeast(4f),
            (maxY - minY + pad * 2f).coerceAtLeast(4f),
        )
        val pdColor = argbToPdColor(colorArgb)

        val dict = COSDictionary().apply {
            setName(COSName.TYPE, COSName.ANNOT.name)
            setName(COSName.SUBTYPE, "Ink")
            setItem(COSName.INKLIST, pdfInkList)
            setString(COSName.NM, pdfName)
            setString(COSName.T, author)
            if (contents.isNotEmpty()) setString(COSName.CONTENTS, contents)
            setFloat(COSName.CA, opacity)
        }
        val ann = PDAnnotationMarkup(dict).apply {
            rectangle = rect
            color = pdColor
            constantOpacity = opacity
            borderStyle = PDBorderStyleDictionary().apply { width = strokeWidthPt.coerceAtLeast(0.5f) }
            isPrinted = true
            appearance = buildInkAppearance(doc, rect, convertedPaths, pdColor, strokeWidthPt.coerceAtLeast(0.5f), opacity)
        }
        return ann
    }

    private fun flattenInkStrokesOntoPage(
        doc: PDDocument,
        page: PDPage,
        box: PdfCoordinateTransform.PageBoxInfo,
        strokes: List<InkStroke>,
    ): Int {
        var count = 0
        PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
            for (stroke in strokes) {
                if (stroke.samples.isEmpty()) continue
                val color = argbToPdColor(stroke.style.colorArgb.toLong() and 0xFFFFFFFFL)
                val alpha = stroke.style.opacity.coerceIn(0.1f, 1f)
                cs.saveGraphicsState()
                val gs = PDExtendedGraphicsState().apply {
                    strokingAlphaConstant = alpha
                    nonStrokingAlphaConstant = alpha
                }
                cs.setGraphicsStateParameters(gs)
                cs.setStrokingColor(color)
                cs.setLineWidth(stroke.style.baseThickness.coerceIn(0.5f, 48f))
                cs.setLineCapStyle(1) // Round cap
                cs.setLineJoinStyle(1) // Round join

                val first = stroke.samples.first()
                val (fx, fy) = PdfCoordinateTransform.visualToPdfPoint(box, first.x, first.y)
                cs.moveTo(fx, fy)
                if (stroke.samples.size == 1) {
                    cs.lineTo(fx + 0.25f, fy + 0.25f)
                } else {
                    for (i in 1 until stroke.samples.size) {
                        val s = stroke.samples[i]
                        val (px, py) = PdfCoordinateTransform.visualToPdfPoint(box, s.x, s.y)
                        cs.lineTo(px, py)
                    }
                }
                cs.stroke()
                cs.restoreGraphicsState()
                count++
            }
        }
        return count
    }

    // ---- Appearance Stream Generators (/AP) ------------------------------------

    private fun buildMarkupAppearance(
        doc: PDDocument,
        rect: PDRectangle,
        type: PdfStandardAnnotationType,
        color: PDColor,
        alpha: Float,
    ): PDAppearanceDictionary {
        val apStream = PDAppearanceStream(doc).apply {
            bBox = PDRectangle(0f, 0f, rect.width.coerceAtLeast(1f), rect.height.coerceAtLeast(1f))
            resources = PDResources()
        }
        PDPageContentStream(doc, apStream).use { cs ->
            val gs = PDExtendedGraphicsState().apply {
                nonStrokingAlphaConstant = if (type == PdfStandardAnnotationType.HIGHLIGHT) alpha.coerceAtMost(0.45f) else alpha
                strokingAlphaConstant = alpha
            }
            cs.setGraphicsStateParameters(gs)
            when (type) {
                PdfStandardAnnotationType.HIGHLIGHT -> {
                    cs.setNonStrokingColor(color)
                    cs.addRect(0f, 0f, rect.width, rect.height)
                    cs.fill()
                }
                PdfStandardAnnotationType.UNDERLINE -> {
                    cs.setStrokingColor(color)
                    cs.setLineWidth(1.25f)
                    cs.moveTo(0f, 1.5f)
                    cs.lineTo(rect.width, 1.5f)
                    cs.stroke()
                }
                PdfStandardAnnotationType.STRIKEOUT -> {
                    cs.setStrokingColor(color)
                    cs.setLineWidth(1.25f)
                    val midY = rect.height * 0.5f
                    cs.moveTo(0f, midY)
                    cs.lineTo(rect.width, midY)
                    cs.stroke()
                }
                else -> Unit
            }
        }
        return PDAppearanceDictionary().apply { setNormalAppearance(apStream) }
    }

    private fun buildInkAppearance(
        doc: PDDocument,
        rect: PDRectangle,
        paths: List<List<Pair<Float, Float>>>,
        color: PDColor,
        strokeWidth: Float,
        alpha: Float,
    ): PDAppearanceDictionary {
        val apStream = PDAppearanceStream(doc).apply {
            bBox = PDRectangle(0f, 0f, rect.width.coerceAtLeast(1f), rect.height.coerceAtLeast(1f))
            resources = PDResources()
        }
        PDPageContentStream(doc, apStream).use { cs ->
            val gs = PDExtendedGraphicsState().apply {
                strokingAlphaConstant = alpha
            }
            cs.setGraphicsStateParameters(gs)
            cs.setStrokingColor(color)
            cs.setLineWidth(strokeWidth)
            cs.setLineCapStyle(1)
            cs.setLineJoinStyle(1)
            for (path in paths) {
                if (path.isEmpty()) continue
                val (fx, fy) = path.first()
                cs.moveTo(fx - rect.lowerLeftX, fy - rect.lowerLeftY)
                if (path.size == 1) {
                    cs.lineTo(fx - rect.lowerLeftX + 0.25f, fy - rect.lowerLeftY + 0.25f)
                } else {
                    for (i in 1 until path.size) {
                        val (px, py) = path[i]
                        cs.lineTo(px - rect.lowerLeftX, py - rect.lowerLeftY)
                    }
                }
                cs.stroke()
            }
        }
        return PDAppearanceDictionary().apply { setNormalAppearance(apStream) }
    }

    private fun buildShapeAppearance(
        doc: PDDocument,
        rect: PDRectangle,
        isCircle: Boolean,
        strokeColor: PDColor,
        fillColor: PDColor?,
        strokeWidth: Float,
        alpha: Float,
    ): PDAppearanceDictionary {
        val apStream = PDAppearanceStream(doc).apply {
            bBox = PDRectangle(0f, 0f, rect.width.coerceAtLeast(1f), rect.height.coerceAtLeast(1f))
            resources = PDResources()
        }
        PDPageContentStream(doc, apStream).use { cs ->
            val gs = PDExtendedGraphicsState().apply {
                strokingAlphaConstant = alpha
                nonStrokingAlphaConstant = alpha
            }
            cs.setGraphicsStateParameters(gs)
            cs.setStrokingColor(strokeColor)
            cs.setLineWidth(strokeWidth)
            if (fillColor != null) cs.setNonStrokingColor(fillColor)

            val half = strokeWidth * 0.5f
            val w = (rect.width - strokeWidth).coerceAtLeast(1f)
            val h = (rect.height - strokeWidth).coerceAtLeast(1f)
            if (!isCircle) {
                cs.addRect(half, half, w, h)
            } else {
                // 4-segment cubic Bezier approximation of an ellipse (kappa = 0.5522847498).
                val k = 0.55228475f
                val cx = rect.width * 0.5f
                val cy = rect.height * 0.5f
                val rx = w * 0.5f
                val ry = h * 0.5f
                val ox = rx * k
                val oy = ry * k
                cs.moveTo(cx - rx, cy)
                cs.curveTo(cx - rx, cy + oy, cx - ox, cy + ry, cx, cy + ry)
                cs.curveTo(cx + ox, cy + ry, cx + rx, cy + oy, cx + rx, cy)
                cs.curveTo(cx + rx, cy - oy, cx + ox, cy - ry, cx, cy - ry)
                cs.curveTo(cx - ox, cy - ry, cx - rx, cy - oy, cx - rx, cy)
                cs.closePath()
            }
            if (fillColor != null) cs.fillAndStroke() else cs.stroke()
        }
        return PDAppearanceDictionary().apply { setNormalAppearance(apStream) }
    }

    private fun buildLineAppearance(
        doc: PDDocument,
        rect: PDRectangle,
        sx: Float,
        sy: Float,
        ex: Float,
        ey: Float,
        color: PDColor,
        strokeWidth: Float,
        alpha: Float,
    ): PDAppearanceDictionary {
        val apStream = PDAppearanceStream(doc).apply {
            bBox = PDRectangle(0f, 0f, rect.width.coerceAtLeast(1f), rect.height.coerceAtLeast(1f))
            resources = PDResources()
        }
        PDPageContentStream(doc, apStream).use { cs ->
            val gs = PDExtendedGraphicsState().apply { strokingAlphaConstant = alpha }
            cs.setGraphicsStateParameters(gs)
            cs.setStrokingColor(color)
            cs.setLineWidth(strokeWidth)
            cs.moveTo(sx - rect.lowerLeftX, sy - rect.lowerLeftY)
            cs.lineTo(ex - rect.lowerLeftX, ey - rect.lowerLeftY)
            cs.stroke()
        }
        return PDAppearanceDictionary().apply { setNormalAppearance(apStream) }
    }

    // ---- Extraction & Fingerprinting Helpers -----------------------------------

    private fun mapSubtype(subtype: String?): PdfStandardAnnotationType = when (subtype) {
        "Ink" -> PdfStandardAnnotationType.INK
        "Highlight" -> PdfStandardAnnotationType.HIGHLIGHT
        "Underline" -> PdfStandardAnnotationType.UNDERLINE
        "StrikeOut" -> PdfStandardAnnotationType.STRIKEOUT
        "Text" -> PdfStandardAnnotationType.TEXT
        "FreeText" -> PdfStandardAnnotationType.FREETEXT
        "Square" -> PdfStandardAnnotationType.SQUARE
        "Circle" -> PdfStandardAnnotationType.CIRCLE
        "Line" -> PdfStandardAnnotationType.LINE
        else -> PdfStandardAnnotationType.UNKNOWN
    }

    private fun extractQuadRects(ann: PDAnnotation, box: PdfCoordinateTransform.PageBoxInfo): List<PageRect> {
        val quadArr = ann.cosObject.getCOSArray(COSName.QUADPOINTS) ?: return emptyList()
        val floats = FloatArray(quadArr.size()) { idx ->
            (quadArr.getObject(idx) as? com.tom_roush.pdfbox.cos.COSNumber)?.floatValue() ?: 0f
        }
        return PdfCoordinateTransform.quadPointsToVisualRects(box, floats)
    }

    private fun extractInkPaths(ann: PDAnnotation, box: PdfCoordinateTransform.PageBoxInfo): List<List<PdfPointDto>> {
        val inkList = ann.cosObject.getCOSArray(COSName.INKLIST) ?: return emptyList()
        val paths = ArrayList<List<PdfPointDto>>(inkList.size())
        for (i in 0 until inkList.size()) {
            val sub = inkList.getObject(i) as? COSArray ?: continue
            val pts = ArrayList<PdfPointDto>(sub.size() / 2)
            var j = 0
            while (j + 1 < sub.size()) {
                val px = (sub.getObject(j) as? com.tom_roush.pdfbox.cos.COSNumber)?.floatValue() ?: 0f
                val py = (sub.getObject(j + 1) as? com.tom_roush.pdfbox.cos.COSNumber)?.floatValue() ?: 0f
                val (vx, vy) = PdfCoordinateTransform.pdfToVisualPoint(box, px, py)
                pts += PdfPointDto(vx, vy)
                j += 2
            }
            if (pts.isNotEmpty()) paths += pts
        }
        return paths
    }

    private fun extractColorArgb(ann: PDAnnotation): Long {
        val comps = ann.color?.components ?: return 0xFFFFEB3B
        val (r, g, b) = when (comps.size) {
            1 -> Triple(comps[0], comps[0], comps[0])
            3 -> Triple(comps[0], comps[1], comps[2])
            4 -> {
                val k = comps[3]
                Triple((1f - comps[0]) * (1f - k), (1f - comps[1]) * (1f - k), (1f - comps[2]) * (1f - k))
            }
            else -> Triple(1f, 0.92f, 0.23f)
        }
        val ri = (r.coerceIn(0f, 1f) * 255f).toInt()
        val gi = (g.coerceIn(0f, 1f) * 255f).toInt()
        val bi = (b.coerceIn(0f, 1f) * 255f).toInt()
        return (0xFFL shl 24) or (ri.toLong() shl 16) or (gi.toLong() shl 8) or bi.toLong()
    }

    private fun computeFingerprint(
        pdfName: String?,
        rawSubtype: String,
        pageIndex: Int,
        rect: PageRect,
        colorArgb: Long,
        contents: String,
        inkPaths: List<List<PdfPointDto>>,
    ): String {
        val sig = String.format(
            Locale.ROOT,
            "v1|%s|%s|%d|%.1f,%.1f,%.1f,%.1f|%08X|%s|%d",
            pdfName.orEmpty(),
            rawSubtype,
            pageIndex,
            rect.left,
            rect.top,
            rect.right,
            rect.bottom,
            colorArgb and 0xFFFFFFFFL,
            contents.trim(),
            inkPaths.sumOf { it.size },
        )
        return PdfBoxBootstrap.sha256(sig)
    }

    companion object {
        fun argbToPdColor(argb: Long): PDColor {
            val c = argb.toInt()
            val r = Color.red(c) / 255f
            val g = Color.green(c) / 255f
            val b = Color.blue(c) / 255f
            return PDColor(floatArrayOf(r, g, b), PDDeviceRGB.INSTANCE)
        }
    }
}
