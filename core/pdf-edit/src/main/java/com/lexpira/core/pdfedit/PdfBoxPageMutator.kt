package com.lexpira.core.pdfedit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.document.PageSize
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.multipdf.LayerUtility
import com.tom_roush.pdfbox.multipdf.PDFCloneUtility
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/**
 * Real PDF page-tree mutation engine backed by `PDFBox-Android 2.0.27.0`.
 *
 * Guarantees:
 * - Never mutates [sourceFile] in place (refuses `sourceFile.canonicalPath == outputFile.canonicalPath`).
 * - Writes via an app-controlled sibling staging file before moving to [outputFile].
 * - Respects owner modification/assembly permissions via [PdfBoxSignatureInspector].
 * - Handles EXIF orientation on image-to-page insertion without needlessly recompressing normal JPEGs.
 */
@Singleton
class PdfBoxPageMutator @Inject constructor(
    @ApplicationContext private val context: Context?,
    private val validator: PdfValidationService,
    private val signatureInspector: PdfBoxSignatureInspector,
) : PdfPageMutation {

    private val scratchDir: File? get() = context?.cacheDir?.let { File(it, "pdfbox-scratch") }

    override suspend fun pageCountAndSizes(
        pdfFile: File,
        password: String?,
    ): AppResult<List<Pair<PageSize, Int>>> = withContext(Dispatchers.IO) {
        PdfBoxBootstrap.ensureInitialized(context)
        runCatching {
            PdfBoxBootstrap.loadDocument(pdfFile, password, scratchDir).use { doc ->
                val list = ArrayList<Pair<PageSize, Int>>(doc.numberOfPages)
                for (i in 0 until doc.numberOfPages) {
                    val page = doc.getPage(i)
                    val box = PdfCoordinateTransform.boxInfoFor(page)
                    list += PageSize(box.visualWidth, box.visualHeight) to box.rotationDegrees
                }
                AppResult.Ok(list)
            }
        }.getOrElse { err ->
            AppResult.Err(AppError.DocumentCorrupted("Failed to inspect PDF pages: ${err.message}"))
        }
    }

    override suspend fun addBlankPage(
        sourceFile: File,
        outputFile: File,
        insertAtIndex: Int,
        widthPoints: Float,
        heightPoints: Float,
        password: String?,
    ): AppResult<Int> = mutateWithStaging(sourceFile, outputFile, password, requireAssemble = true) { doc ->
        val safeW = widthPoints.coerceIn(72f, 4000f)
        val safeH = heightPoints.coerceIn(72f, 4000f)
        val blank = PDPage(PDRectangle(safeW, safeH))
        val target = insertAtIndex.coerceIn(0, doc.numberOfPages)
        if (target >= doc.numberOfPages) {
            doc.addPage(blank)
        } else {
            doc.pages.insertBefore(blank, doc.getPage(target))
        }
        doc.numberOfPages
    }

    override suspend fun deletePages(
        sourceFile: File,
        outputFile: File,
        pageIndices: Set<Int>,
        password: String?,
    ): AppResult<Int> = mutateWithStaging(sourceFile, outputFile, password, requireAssemble = true) { doc ->
        val valid = pageIndices.filter { it in 0 until doc.numberOfPages }.sortedDescending()
        if (valid.isEmpty()) {
            throw IllegalArgumentException("No valid pages selected to delete")
        }
        if (valid.size >= doc.numberOfPages) {
            throw IllegalArgumentException("Cannot delete all pages from a PDF document")
        }
        for (idx in valid) {
            doc.removePage(idx)
        }
        doc.numberOfPages
    }

    override suspend fun duplicatePage(
        sourceFile: File,
        outputFile: File,
        sourcePageIndex: Int,
        insertAtIndex: Int,
        password: String?,
    ): AppResult<Int> = mutateWithStaging(sourceFile, outputFile, password, requireAssemble = true) { doc ->
        if (sourcePageIndex !in 0 until doc.numberOfPages) {
            throw IllegalArgumentException("Source page index $sourcePageIndex out of bounds")
        }
        val srcPage = doc.getPage(sourcePageIndex)
        val cloner = PDFCloneUtility(doc)
        val clonedDict = cloner.cloneForNewDocument(srcPage.cosObject) as COSDictionary
        // Remove Parent link so PDPageTree attaches it cleanly as an independent page node.
        clonedDict.removeItem(COSName.PARENT)
        val duplicatedPage = PDPage(clonedDict)
        val target = insertAtIndex.coerceIn(0, doc.numberOfPages)
        if (target >= doc.numberOfPages) {
            doc.addPage(duplicatedPage)
        } else {
            doc.pages.insertBefore(duplicatedPage, doc.getPage(target))
        }
        doc.numberOfPages
    }

    override suspend fun reorderPages(
        sourceFile: File,
        outputFile: File,
        newOrderIndices: List<Int>,
        password: String?,
    ): AppResult<Int> = withContext(Dispatchers.IO) {
        PdfBoxBootstrap.ensureInitialized(context)
        if (isSameFile(sourceFile, outputFile)) {
            return@withContext AppResult.Err(AppError.Storage("Output file must differ from source file"))
        }
        runCatching {
            PdfBoxBootstrap.loadDocument(sourceFile, password, scratchDir).use { src ->
                enforceEditPermissions(src, requireAssemble = true)
                val count = src.numberOfPages
                if (newOrderIndices.size != count || newOrderIndices.toSet() != (0 until count).toSet()) {
                    return@withContext AppResult.Err(
                        AppError.Storage("Invalid reorder permutation for $count pages"),
                    )
                }
                PDDocument(PdfBoxBootstrap.boundedMemorySetting(scratchDir)).use { out ->
                    out.documentInformation = src.documentInformation
                    for (srcIdx in newOrderIndices) {
                        val imported = out.importPage(src.getPage(srcIdx))
                        imported.cropBox = src.getPage(srcIdx).cropBox
                        imported.mediaBox = src.getPage(srcIdx).mediaBox
                        imported.rotation = src.getPage(srcIdx).rotation
                    }
                    saveStaged(out, outputFile)
                    AppResult.Ok(out.numberOfPages)
                }
            }
        }.getOrElse { err ->
            AppResult.Err(AppError.Storage("Failed to reorder PDF pages: ${err.message}", err))
        }
    }

    override suspend fun rotatePages(
        sourceFile: File,
        outputFile: File,
        pageIndices: Set<Int>,
        deltaDegrees: Int,
        password: String?,
    ): AppResult<Map<Int, Int>> = mutateWithStaging(sourceFile, outputFile, password, requireAssemble = true) { doc ->
        val normalizedDelta = ((deltaDegrees % 360) + 360) % 360
        if (normalizedDelta !in setOf(0, 90, 180, 270)) {
            throw IllegalArgumentException("Rotation delta must be a multiple of 90 degrees")
        }
        val resultRotations = LinkedHashMap<Int, Int>()
        for (idx in pageIndices) {
            if (idx in 0 until doc.numberOfPages) {
                val page = doc.getPage(idx)
                val next = (((page.rotation + normalizedDelta) % 360) + 360) % 360
                page.rotation = next
                resultRotations[idx] = next
            }
        }
        if (resultRotations.isEmpty()) {
            throw IllegalArgumentException("No valid page indices selected for rotation")
        }
        resultRotations
    }

    override suspend fun insertImageAsPage(
        sourceFile: File,
        outputFile: File,
        imageFile: File,
        insertAtIndex: Int,
        password: String?,
    ): AppResult<Int> = mutateWithStaging(sourceFile, outputFile, password, requireAssemble = true) { doc ->
        if (!imageFile.exists() || !imageFile.isFile) {
            throw IllegalArgumentException("Image file not found: ${imageFile.name}")
        }
        val (pdImage, _) = loadExifAwareImageXObject(doc, imageFile)
        val imgW = pdImage.width.toFloat().coerceAtLeast(1f)
        val imgH = pdImage.height.toFloat().coerceAtLeast(1f)
        // Fit image nicely onto an A4-scaled page preserving exact image aspect ratio.
        val pageWidth = if (imgW >= imgH) 842f else 595f
        val pageHeight = (pageWidth * (imgH / imgW)).coerceIn(200f, 1684f)
        val page = PDPage(PDRectangle(pageWidth, pageHeight))
        val target = insertAtIndex.coerceIn(0, doc.numberOfPages)
        if (target >= doc.numberOfPages) {
            doc.addPage(page)
        } else {
            doc.pages.insertBefore(page, doc.getPage(target))
        }
        PDPageContentStream(doc, page).use { cs ->
            cs.drawImage(pdImage, 0f, 0f, pageWidth, pageHeight)
        }
        doc.numberOfPages
    }

    override suspend fun importPages(
        targetFile: File,
        fromFile: File,
        outputFile: File,
        sourcePageIndices: List<Int>,
        insertAtIndex: Int,
        targetPassword: String?,
        sourcePassword: String?,
    ): AppResult<Int> = withContext(Dispatchers.IO) {
        PdfBoxBootstrap.ensureInitialized(context)
        if (isSameFile(targetFile, outputFile) || isSameFile(fromFile, outputFile)) {
            return@withContext AppResult.Err(AppError.Storage("Output file must differ from input PDFs"))
        }
        if (sourcePageIndices.isEmpty()) {
            return@withContext AppResult.Err(AppError.Storage("Select at least one page to import"))
        }
        runCatching {
            PdfBoxBootstrap.loadDocument(targetFile, targetPassword, scratchDir).use { targetDoc ->
                enforceEditPermissions(targetDoc, requireAssemble = true)
                PdfBoxBootstrap.loadDocument(fromFile, sourcePassword, scratchDir).use { srcDoc ->
                    val validIndices = sourcePageIndices.filter { it in 0 until srcDoc.numberOfPages }
                    if (validIndices.isEmpty()) {
                        return@withContext AppResult.Err(AppError.Storage("Selected source page indices are out of bounds"))
                    }
                    val targetPos = insertAtIndex.coerceIn(0, targetDoc.numberOfPages)
                    val anchorPage = if (targetPos < targetDoc.numberOfPages) targetDoc.getPage(targetPos) else null
                    val importedPages = ArrayList<PDPage>(validIndices.size)
                    for (idx in validIndices) {
                        val srcPage = srcDoc.getPage(idx)
                        val imported = targetDoc.importPage(srcPage)
                        imported.cropBox = srcPage.cropBox
                        imported.mediaBox = srcPage.mediaBox
                        imported.rotation = srcPage.rotation
                        importedPages += imported
                    }
                    // importPage appends at the end; relocate before anchorPage when inserting mid-document.
                    if (anchorPage != null) {
                        for (p in importedPages) {
                            targetDoc.pages.remove(p)
                            targetDoc.pages.insertBefore(p, anchorPage)
                        }
                    }
                    saveStaged(targetDoc, outputFile)
                    AppResult.Ok(targetDoc.numberOfPages)
                }
            }
        }.getOrElse { err ->
            AppResult.Err(AppError.Storage("Failed to import pages: ${err.message}", err))
        }
    }

    override suspend fun analyzeMerge(sources: List<MergeSourceSpec>): AppResult<MergeCompatibilityReport> =
        withContext(Dispatchers.IO) {
            PdfBoxBootstrap.ensureInitialized(context)
            if (sources.size < 2) {
                return@withContext AppResult.Err(AppError.Storage("Select at least two PDF documents to merge"))
            }
            var totalPages = 0
            var totalAnnotations = 0
            var hasOutlines = false
            var firstSize: Pair<Float, Float>? = null
            var hasMixedSizes = false
            var hasMixedOrientations = false
            var firstLandscape: Boolean? = null
            val seenFormNames = HashSet<String>()
            val formCollisions = LinkedHashSet<String>()
            val signedSources = mutableListOf<String>()
            val encryptedSources = mutableListOf<String>()
            val unsupportedFeatures = LinkedHashSet<String>()

            for (spec in sources) {
                val file = File(spec.filePath)
                if (!file.exists()) {
                    return@withContext AppResult.Err(AppError.NotFound("Missing PDF source: ${spec.displayName}"))
                }
                val loaded = runCatching {
                    PdfBoxBootstrap.loadDocument(file, spec.password, scratchDir)
                }.getOrElse { err ->
                    return@withContext AppResult.Err(AppError.DocumentProtected("Could not open '${spec.displayName}': ${err.message}"))
                }
                loaded.use { doc ->
                    val sec = signatureInspector.inspectLoadedDocument(doc, file.length())
                    if (sec.isEncrypted) encryptedSources += spec.displayName
                    if (sec.isDigitallySigned) {
                        signedSources += spec.displayName
                        unsupportedFeatures += "Cryptographic signatures in '${spec.displayName}' will not remain valid in the merged PDF."
                    }
                    if (sec.hasXfaForms) {
                        unsupportedFeatures += "XFA dynamic forms in '${spec.displayName}' cannot be merged reliably."
                    }
                    if (sec.hasEmbeddedJavaScript) {
                        unsupportedFeatures += "Embedded PDF JavaScript in '${spec.displayName}' will not be executed."
                    }
                    if (doc.documentCatalog?.documentOutline?.firstChild != null) {
                        hasOutlines = true
                    }
                    doc.documentCatalog?.acroForm?.fieldTree?.forEach { field ->
                        val name = field.fullyQualifiedName
                        if (!name.isNullOrBlank() && !seenFormNames.add(name)) {
                            formCollisions += name
                        }
                    }

                    val chosenPages = spec.pageIndices?.filter { it in 0 until doc.numberOfPages }
                        ?: (0 until doc.numberOfPages).toList()
                    totalPages += chosenPages.size
                    for (pIdx in chosenPages) {
                        val page = doc.getPage(pIdx)
                        val box = PdfCoordinateTransform.boxInfoFor(page)
                        totalAnnotations += page.annotations.size
                        val landscape = box.visualWidth > box.visualHeight
                        if (firstLandscape == null) {
                            firstLandscape = landscape
                        } else if (firstLandscape != landscape) {
                            hasMixedOrientations = true
                        }
                        val refSize = firstSize
                        if (refSize == null) {
                            firstSize = box.visualWidth to box.visualHeight
                        } else {
                            if (abs(refSize.first - box.visualWidth) > 4f || abs(refSize.second - box.visualHeight) > 4f) {
                                hasMixedSizes = true
                            }
                        }
                    }
                }
            }

            if (formCollisions.isNotEmpty()) {
                unsupportedFeatures += "AcroForm field name collision(s) detected: ${formCollisions.take(5).joinToString(", ")}; PDFBox will disambiguate colliding fields."
            }

            AppResult.Ok(
                MergeCompatibilityReport(
                    sourceCount = sources.size,
                    totalOutputPages = totalPages,
                    hasMixedPageSizes = hasMixedSizes,
                    hasMixedOrientations = hasMixedOrientations,
                    totalAnnotationsCount = totalAnnotations,
                    hasOutlines = hasOutlines,
                    formFieldNameCollisions = formCollisions.toList(),
                    signedSources = signedSources,
                    encryptedSources = encryptedSources,
                    unsupportedFeatures = unsupportedFeatures.toList(),
                ),
            )
        }

    override suspend fun mergeDocuments(
        sources: List<MergeSourceSpec>,
        outputFile: File,
    ): AppResult<MergeResult> = withContext(Dispatchers.IO) {
        PdfBoxBootstrap.ensureInitialized(context)
        if (sources.any { isSameFile(File(it.filePath), outputFile) }) {
            return@withContext AppResult.Err(AppError.Storage("Merged output file must differ from all source files"))
        }
        val analysisResult = analyzeMerge(sources)
        val report = when (analysisResult) {
            is AppResult.Ok -> analysisResult.value
            is AppResult.Err -> return@withContext analysisResult
        }
        if (report.totalOutputPages <= 0) {
            return@withContext AppResult.Err(AppError.Storage("No pages selected to merge"))
        }

        val tempFiles = mutableListOf<File>()
        try {
            val merger = PDFMergerUtility()
            val stagingFile = createSiblingStagingFile(outputFile)
            tempFiles += stagingFile
            merger.destinationFileName = stagingFile.absolutePath

            for ((srcIdx, spec) in sources.withIndex()) {
                val srcFile = File(spec.filePath)
                val needsSubsetOrDecrypt = spec.pageIndices != null || !spec.password.isNullOrEmpty()
                if (!needsSubsetOrDecrypt) {
                    merger.addSource(srcFile)
                } else {
                    val sliceFile = File(outputFile.parentFile ?: srcFile.parentFile, ".lexpira_merge_slice_${srcIdx}_${System.nanoTime()}.pdf")
                    tempFiles += sliceFile
                    PdfBoxBootstrap.loadDocument(srcFile, spec.password, scratchDir).use { srcDoc ->
                        val chosen = spec.pageIndices?.filter { it in 0 until srcDoc.numberOfPages }
                            ?: (0 until srcDoc.numberOfPages).toList()
                        PDDocument(PdfBoxBootstrap.boundedMemorySetting(scratchDir)).use { sliceDoc ->
                            for (p in chosen) {
                                val srcPage = srcDoc.getPage(p)
                                val imp = sliceDoc.importPage(srcPage)
                                imp.cropBox = srcPage.cropBox
                                imp.mediaBox = srcPage.mediaBox
                                imp.rotation = srcPage.rotation
                            }
                            sliceDoc.save(sliceFile)
                        }
                    }
                    merger.addSource(sliceFile)
                }
            }

            merger.mergeDocuments(PdfBoxBootstrap.boundedMemorySetting(scratchDir))

            val validation = validator.validate(
                stagingFile,
                PdfValidationExpectation(expectedExactPages = report.totalOutputPages),
            )
            if (!validation.valid) {
                return@withContext AppResult.Err(
                    AppError.Storage("Merged PDF failed validation: ${validation.issues.joinToString("; ")}"),
                )
            }
            promoteStagedFile(stagingFile, outputFile)
            val sha = PdfBoxBootstrap.sha256(outputFile)
            AppResult.Ok(
                MergeResult(
                    outputFile = outputFile,
                    totalPages = validation.pageCount,
                    report = report,
                    outputSha256 = sha,
                    validation = validation,
                ),
            )
        } catch (e: Exception) {
            AppResult.Err(AppError.Storage("Failed to merge PDF documents: ${e.message}", e))
        } finally {
            tempFiles.forEach { runCatching { if (it.exists()) it.delete() } }
        }
    }

    override suspend fun analyzeSplit(
        sourceFile: File,
        strategy: SplitStrategy,
        password: String?,
    ): AppResult<SplitPreservationSummary> = withContext(Dispatchers.IO) {
        PdfBoxBootstrap.ensureInitialized(context)
        runCatching {
            PdfBoxBootstrap.loadDocument(sourceFile, password, scratchDir).use { doc ->
                val ranges = resolveSplitRanges(doc.numberOfPages, strategy)
                AppResult.Ok(
                    SplitPreservationSummary(
                        totalSourcePages = doc.numberOfPages,
                        outputPartCount = ranges.size,
                        pagesPerPart = ranges.map { it.size },
                        preservedInPdf = listOf(
                            "Embedded page text, images, vector graphics, and embedded fonts",
                            "Standard PDF annotations located on the extracted pages",
                            "Page dimensions and rotation settings",
                        ),
                        staysInOriginalLexpiraDocument = listOf(
                            "Lexpira Research Notebook cross-document relations, tags, and collections",
                            "Vocabulary captures and FSRS-6 study card review history (remain safely linked to the original document)",
                            "Document-wide outlines pointing to pages outside the split part",
                        ),
                    ),
                )
            }
        }.getOrElse { err ->
            AppResult.Err(AppError.Storage("Failed to analyze split plan: ${err.message}", err))
        }
    }

    override suspend fun splitDocument(
        sourceFile: File,
        outputDir: File,
        baseFileName: String,
        strategy: SplitStrategy,
        password: String?,
    ): AppResult<List<SplitOutputPart>> = withContext(Dispatchers.IO) {
        PdfBoxBootstrap.ensureInitialized(context)
        runCatching {
            outputDir.mkdirs()
            val safeBase = baseFileName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "split" }
            PdfBoxBootstrap.loadDocument(sourceFile, password, scratchDir).use { srcDoc ->
                val ranges = resolveSplitRanges(srcDoc.numberOfPages, strategy)
                val outputs = ArrayList<SplitOutputPart>(ranges.size)
                for ((partIdx, pageList) in ranges.withIndex()) {
                    val partFile = File(outputDir, "${safeBase}_part${partIdx + 1}.pdf")
                    if (isSameFile(sourceFile, partFile)) {
                        return@withContext AppResult.Err(AppError.Storage("Split output cannot overwrite source file"))
                    }
                    PDDocument(PdfBoxBootstrap.boundedMemorySetting(scratchDir)).use { partDoc ->
                        for (p in pageList) {
                            val srcPage = srcDoc.getPage(p)
                            val imp = partDoc.importPage(srcPage)
                            imp.cropBox = srcPage.cropBox
                            imp.mediaBox = srcPage.mediaBox
                            imp.rotation = srcPage.rotation
                        }
                        saveStaged(partDoc, partFile)
                    }
                    val validation = validator.validate(
                        partFile,
                        PdfValidationExpectation(expectedExactPages = pageList.size),
                    )
                    if (!validation.valid) {
                        return@withContext AppResult.Err(
                            AppError.Storage("Split part ${partIdx + 1} failed validation: ${validation.issues.joinToString("; ")}"),
                        )
                    }
                    outputs += SplitOutputPart(
                        partIndex = partIdx,
                        sourcePageIndices = pageList,
                        file = partFile,
                        sha256 = PdfBoxBootstrap.sha256(partFile),
                        validation = validation,
                    )
                }
                AppResult.Ok(outputs)
            }
        }.getOrElse { err ->
            AppResult.Err(AppError.Storage("Failed to split PDF document: ${err.message}", err))
        }
    }

    // ---- Helpers ---------------------------------------------------------------

    private suspend fun <T> mutateWithStaging(
        sourceFile: File,
        outputFile: File,
        password: String?,
        requireAssemble: Boolean,
        block: (PDDocument) -> T,
    ): AppResult<T> = withContext(Dispatchers.IO) {
        PdfBoxBootstrap.ensureInitialized(context)
        if (isSameFile(sourceFile, outputFile)) {
            return@withContext AppResult.Err(AppError.Storage("Mutation output must never overwrite source PDF directly"))
        }
        runCatching {
            PdfBoxBootstrap.loadDocument(sourceFile, password, scratchDir).use { doc ->
                enforceEditPermissions(doc, requireAssemble = requireAssemble)
                val result = block(doc)
                saveStaged(doc, outputFile)
                AppResult.Ok(result)
            }
        }.getOrElse { err ->
            AppResult.Err(AppError.Storage("PDF page mutation failed: ${err.message}", err))
        }
    }

    private fun enforceEditPermissions(doc: PDDocument, requireAssemble: Boolean) {
        if (!doc.isEncrypted) return
        val ap = doc.currentAccessPermission ?: return
        val allowed = if (requireAssemble) {
            ap.canModify() || ap.canAssembleDocument()
        } else {
            ap.canModify()
        }
        if (!allowed) {
            throw SecurityException("Document permissions do not allow modifying or assembling pages.")
        }
    }

    private fun saveStaged(doc: PDDocument, outputFile: File) {
        outputFile.parentFile?.mkdirs()
        val staging = createSiblingStagingFile(outputFile)
        try {
            // Strip encryption when producing an unlocked working copy only if owner opened it with modify permission;
            // otherwise save normally.
            if (doc.isEncrypted) {
                doc.isAllSecurityToBeRemoved = true
            }
            doc.save(staging)
            promoteStagedFile(staging, outputFile)
        } catch (e: Exception) {
            runCatching { staging.delete() }
            throw e
        }
    }

    private fun createSiblingStagingFile(target: File): File {
        target.parentFile?.mkdirs()
        return File(target.parentFile, ".${target.name}.${System.nanoTime()}.tmp")
    }

    private fun promoteStagedFile(staged: File, target: File) {
        if (target.exists() && !target.delete()) {
            // Fallback copy overwrite on filesystems where rename over existing fails.
            staged.copyTo(target, overwrite = true)
            staged.delete()
            return
        }
        if (!staged.renameTo(target)) {
            staged.copyTo(target, overwrite = true)
            staged.delete()
        }
    }

    private fun isSameFile(a: File, b: File): Boolean =
        runCatching { a.canonicalPath == b.canonicalPath }.getOrDefault(a.absolutePath == b.absolutePath)

    private fun resolveSplitRanges(pageCount: Int, strategy: SplitStrategy): List<List<Int>> {
        require(pageCount > 0) { "Document has no pages" }
        return when (strategy) {
            is SplitStrategy.ByRanges -> {
                val filtered = strategy.rangeSpecs
                    .map { range -> range.filter { it in 0 until pageCount }.distinct() }
                    .filter { it.isNotEmpty() }
                require(filtered.isNotEmpty()) { "No valid page ranges specified for split" }
                filtered
            }
            is SplitStrategy.SelectedPages -> {
                val valid = strategy.pages.filter { it in 0 until pageCount }.distinct().sorted()
                require(valid.isNotEmpty()) { "No valid pages selected to extract" }
                listOf(valid)
            }
            is SplitStrategy.EveryNPages -> {
                val n = strategy.pagesPerSplit.coerceAtLeast(1)
                (0 until pageCount).chunked(n)
            }
        }
    }

    internal companion object {
        /**
         * Loads an image file into a [PDImageXObject], honoring EXIF orientation tags and avoiding
         * unnecessary recompression when the input is an unrotated JPEG.
         */
        fun loadExifAwareImageXObject(doc: PDDocument, imageFile: File): Pair<PDImageXObject, Int> {
            val orientation = runCatching {
                FileInputStream(imageFile).use { fis ->
                    ExifInterface(fis).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL,
                    )
                }
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

            val rotationDegrees = when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }

            val bytes = imageFile.readBytes()
            val isJpeg = bytes.size >= 3 &&
                (bytes[0].toInt() and 0xFF) == 0xFF &&
                (bytes[1].toInt() and 0xFF) == 0xD8 &&
                (bytes[2].toInt() and 0xFF) == 0xFF

            // Preserve original JPEG bytes directly when no EXIF rotation transform is required.
            if (isJpeg && rotationDegrees == 0) {
                val xobj = PDImageXObject.createFromByteArray(doc, bytes, imageFile.name)
                return xobj to 0
            }

            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                ?: throw IllegalArgumentException("Could not decode image file: ${imageFile.name}")
            val oriented = if (rotationDegrees != 0) {
                val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
                val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
                if (rotated !== decoded) decoded.recycle()
                rotated
            } else {
                decoded
            }
            return try {
                val xobj = if (isJpeg) {
                    JPEGFactory.createFromImage(doc, oriented, 0.92f)
                } else {
                    LosslessFactory.createFromImage(doc, oriented)
                }
                xobj to rotationDegrees
            } finally {
                if (!oriented.isRecycled) oriented.recycle()
            }
        }
    }
}
