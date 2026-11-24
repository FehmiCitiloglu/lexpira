package com.lexpira.core.pdfedit

import androidx.room.Room
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.DocumentEntity
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import kotlin.system.measureTimeMillis

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PdfEditMutationAndRevisionTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var db: LexpiraDatabase
    private lateinit var validator: PdfStructuralValidator
    private lateinit var signatureInspector: PdfBoxSignatureInspector
    private lateinit var pageMutator: PdfBoxPageMutator
    private lateinit var annotationCodec: PdfBoxAnnotationCodec
    private lateinit var objectEditor: PdfBoxObjectEditor
    private lateinit var formEditor: PdfBoxFormEditor
    private lateinit var ocrLayerWriter: PdfBoxOcrLayerWriter
    private lateinit var revisionManager: DefaultPdfDocumentRevisionManager
    private lateinit var remapper: AnchorRemapper
    private lateinit var engine: DefaultPdfEditEngine
    private var clock = 10_000L

    @Before
    fun setUp() {
        val ctx = RuntimeEnvironment.getApplication()
        PDFBoxResourceLoader.init(ctx)
        db = Room.inMemoryDatabaseBuilder(ctx, LexpiraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val timeProvider = object : TimeProvider {
            override fun nowMillis(): Long = ++clock
        }
        validator = PdfStructuralValidator(ctx)
        signatureInspector = PdfBoxSignatureInspector(ctx)
        pageMutator = PdfBoxPageMutator(ctx, validator, signatureInspector)
        annotationCodec = PdfBoxAnnotationCodec(ctx, db, timeProvider)
        objectEditor = PdfBoxObjectEditor(ctx)
        formEditor = PdfBoxFormEditor(ctx, signatureInspector)
        ocrLayerWriter = PdfBoxOcrLayerWriter(ctx)
        revisionManager = DefaultPdfDocumentRevisionManager(ctx, db, validator, timeProvider)
        remapper = AnchorRemapper(db, timeProvider)
        engine = DefaultPdfEditEngine(
            context = ctx,
            database = db,
            timeProvider = timeProvider,
            pageMutator = pageMutator,
            annotationCodec = annotationCodec,
            objectEditor = objectEditor,
            formEditor = formEditor,
            ocrLayerWriter = ocrLayerWriter,
            validationService = validator,
            signatureInspector = signatureInspector,
            revisionManagerImpl = revisionManager,
            anchorRemapper = remapper,
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun seedDoc(docId: String, file: File, pageCount: Int) {
        db.documentDao().upsert(
            DocumentEntity(
                documentId = docId,
                title = file.nameWithoutExtension,
                sourceUri = file.toURI().toString(),
                storageMode = "COPIED",
                localFileName = file.name,
                sizeBytes = file.length(),
                pageCount = pageCount,
                mimeType = "application/pdf",
                contentHash = PdfBoxBootstrap.sha256(file),
                documentRevision = 0,
                addedAt = 1000L,
                lastOpenedAt = 2000L,
            ),
        )
    }

    @Test
    fun `page mutations, undo-redo, stale revision rejection, and non-destructive export pass independent PDFBox 3 verification`() =
        runBlocking {
            val source = PdfTestFixtureFactory.createMultiPageTextPdf(
                file = tempFolder.newFile("paper.pdf"),
                pageTexts = listOf("ALPHA_PAGE_ONE", "BETA_PAGE_TWO", "GAMMA_PAGE_THREE"),
            )
            val originalSha = PdfBoxBootstrap.sha256(source)
            seedDoc("doc-main", source, 3)

            val session = (engine.openSession("doc-main", source) as AppResult.Ok).value
            assertEquals(3, session.workingRevision.pageIdentities.count { !it.deleted })
            assertFalse(session.dirtyState)

            // Stale revision ID must be rejected
            val staleResult = engine.applyMutation(
                session.sessionId,
                PdfDocumentMutation.AddPage(
                    operationId = "op-stale",
                    targetRevisionId = "rev-wrong-stale",
                    insertAtIndex = 0,
                    newStablePageId = "pg-stale",
                ),
            )
            assertTrue("Stale targetRevisionId must be rejected", staleResult is AppResult.Err)

            // 1. Add blank page at index 1 -> 4 pages
            val s1 = (engine.applyMutation(
                session.sessionId,
                PdfDocumentMutation.AddPage(
                    operationId = "op-1",
                    targetRevisionId = session.workingRevision.id,
                    insertAtIndex = 1,
                    widthPoints = 595f,
                    heightPoints = 842f,
                    newStablePageId = "pg-blank-1",
                ),
            ) as AppResult.Ok).value
            assertEquals(4, s1.workingRevision.pageIdentities.count { !it.deleted })
            assertTrue(s1.canUndo)

            // 2. Rotate page 0 by +90 degrees
            val s2 = (engine.applyMutation(
                session.sessionId,
                PdfDocumentMutation.RotatePage(
                    operationId = "op-2",
                    targetRevisionId = s1.workingRevision.id,
                    targetStablePageId = null,
                    pageIndices = listOf(0),
                    deltaDegrees = 90,
                ),
            ) as AppResult.Ok).value
            assertEquals(90, PdfTestFixtureFactory.verifyIndependently(s2.workingFile).pageRotations[0])

            // 3. Duplicate page 2 (original BETA_PAGE_TWO) to index 3 -> 5 pages
            val s3 = (engine.applyMutation(
                session.sessionId,
                PdfDocumentMutation.DuplicatePage(
                    operationId = "op-3",
                    targetRevisionId = s2.workingRevision.id,
                    targetStablePageId = null,
                    sourcePageIndex = 2,
                    insertAtIndex = 3,
                    newStablePageId = "pg-dup-beta",
                ),
            ) as AppResult.Ok).value
            assertEquals(5, PdfTestFixtureFactory.verifyIndependently(s3.workingFile).pageCount)

            // 4. Move page 4 (GAMMA_PAGE_THREE) to index 0
            val s4 = (engine.applyMutation(
                session.sessionId,
                PdfDocumentMutation.MovePage(
                    operationId = "op-4",
                    targetRevisionId = s3.workingRevision.id,
                    targetStablePageId = null,
                    fromIndex = 4,
                    toIndex = 0,
                ),
            ) as AppResult.Ok).value
            val movedVerify = PdfTestFixtureFactory.verifyIndependently(s4.workingFile)
            assertEquals(5, movedVerify.pageCount)
            // Page 0 is now GAMMA (rot 0), Page 1 is ALPHA (rot 90)
            assertEquals(0, movedVerify.pageRotations[0])
            assertEquals(90, movedVerify.pageRotations[1])

            // 5. Insert PNG image as page at end -> 6 pages
            val imgFile = PdfTestFixtureFactory.createSamplePngFile(tempFolder.newFile("diagram.png"), 200, 140)
            val s5 = (engine.applyMutation(
                session.sessionId,
                PdfDocumentMutation.InsertImagePage(
                    operationId = "op-5",
                    targetRevisionId = s4.workingRevision.id,
                    insertAtIndex = 5,
                    imageFilePath = imgFile.absolutePath,
                    newStablePageId = "pg-img-1",
                ),
            ) as AppResult.Ok).value
            val imgVerify = PdfTestFixtureFactory.verifyIndependently(s5.workingFile)
            assertEquals(6, imgVerify.pageCount)
            assertTrue("Inserted image page must create an Image XObject", imgVerify.imageXObjectCount >= 1)

            // 6. Import page from external PDF -> 7 pages
            val extPdf = PdfTestFixtureFactory.createMultiPageTextPdf(
                file = tempFolder.newFile("appendix.pdf"),
                pageTexts = listOf("IMPORTED_APPENDIX_PAGE"),
            )
            val s6 = (engine.applyMutation(
                session.sessionId,
                PdfDocumentMutation.InsertPagesFromDocument(
                    operationId = "op-6",
                    targetRevisionId = s5.workingRevision.id,
                    sourceDocumentId = "ext-doc",
                    sourceFilePath = extPdf.absolutePath,
                    sourcePageIndices = listOf(0),
                    insertAtIndex = 6,
                    newStablePageIds = listOf("pg-imp-1"),
                ),
            ) as AppResult.Ok).value
            val importedVerify = PdfTestFixtureFactory.verifyIndependently(s6.workingFile)
            assertEquals(7, importedVerify.pageCount)
            assertTrue(importedVerify.fullText.contains("IMPORTED_APPENDIX_PAGE"))

            // 7. Delete blank page (now at index 2) -> 6 pages
            val s7 = (engine.applyMutation(
                session.sessionId,
                PdfDocumentMutation.DeletePage(
                    operationId = "op-7",
                    targetRevisionId = s6.workingRevision.id,
                    targetStablePageId = null,
                    pageIndices = listOf(2),
                ),
            ) as AppResult.Ok).value
            assertEquals(6, PdfTestFixtureFactory.verifyIndependently(s7.workingFile).pageCount)

            // 8. Undo twice -> back to 6 pages (before import & delete -> wait: undo delete => 7, undo import => 6)
            val afterUndo1 = (engine.undo(session.sessionId) as AppResult.Ok).value
            assertEquals(7, PdfTestFixtureFactory.verifyIndependently(afterUndo1.workingFile).pageCount)
            assertTrue(afterUndo1.canRedo)

            val afterUndo2 = (engine.undo(session.sessionId) as AppResult.Ok).value
            assertEquals(6, PdfTestFixtureFactory.verifyIndependently(afterUndo2.workingFile).pageCount)

            // 9. Redo once -> back to 7 pages with IMPORTED_APPENDIX_PAGE restored
            val afterRedo = (engine.redo(session.sessionId) as AppResult.Ok).value
            val redoVerify = PdfTestFixtureFactory.verifyIndependently(afterRedo.workingFile)
            assertEquals(7, redoVerify.pageCount)
            assertTrue(redoVerify.fullText.contains("IMPORTED_APPENDIX_PAGE"))

            // 10. Export copy to separate file & save working revision
            val exportedFile = File(tempFolder.root, "paper_edited_copy.pdf")
            val exportRes = (engine.exportCopyToFile(session.sessionId, exportedFile) as AppResult.Ok).value
            assertTrue(exportRes.validation.valid)
            assertTrue(exportRes.validation.independentParserPassed)
            assertEquals(7, PdfTestFixtureFactory.verifyIndependently(exportedFile).pageCount)

            val savedRev = (engine.saveWorkingRevision(session.sessionId, "Organized pages") as AppResult.Ok).value
            assertEquals(RevisionState.SAVED_WORKING, savedRev.revisionState)
            assertEquals(7, savedRev.pageIdentities.count { !it.deleted })

            // CRITICAL NON-DESTRUCTIVE CHECK: original PDF byte hash MUST be 100% untouched!
            assertEquals(
                "Original source PDF must NEVER be modified silently",
                originalSha,
                PdfBoxBootstrap.sha256(source),
            )
            assertNotEquals(originalSha, exportRes.outputSha256)
        }

    @Test
    fun `interrupted session recovery restores working file and pending operations cleanly`() = runBlocking {
        val source = PdfTestFixtureFactory.createMultiPageTextPdf(
            file = tempFolder.newFile("interrupted.pdf"),
            pageTexts = listOf("PAGE_A", "PAGE_B"),
        )
        seedDoc("doc-rec", source, 2)

        val session = (engine.openSession("doc-rec", source) as AppResult.Ok).value
        val mutated = (engine.applyMutation(
            session.sessionId,
            PdfDocumentMutation.AddPage(
                operationId = "op-rec-1",
                targetRevisionId = session.workingRevision.id,
                insertAtIndex = 2,
                newStablePageId = "pg-rec-new",
            ),
        ) as AppResult.Ok).value
        assertEquals(3, PdfTestFixtureFactory.verifyIndependently(mutated.workingFile).pageCount)

        // Simulate app restart by constructing a brand new engine pointing at the same Room DB + filesDir
        val ctx = RuntimeEnvironment.getApplication()
        val restartedEngine = DefaultPdfEditEngine(
            context = ctx,
            database = db,
            timeProvider = object : TimeProvider { override fun nowMillis(): Long = ++clock },
            pageMutator = pageMutator,
            annotationCodec = annotationCodec,
            objectEditor = objectEditor,
            formEditor = formEditor,
            ocrLayerWriter = ocrLayerWriter,
            validationService = validator,
            signatureInspector = signatureInspector,
            revisionManagerImpl = revisionManager,
            anchorRemapper = remapper,
        )

        val interrupted = restartedEngine.revisionManager.findInterruptedSessions("doc-rec")
        assertEquals(1, interrupted.size)
        assertEquals(session.sessionId, interrupted.first().sessionId)
        assertEquals(1, interrupted.first().pendingOperationCount)

        val recovered = (restartedEngine.recoverSession(session.sessionId) as AppResult.Ok).value
        assertEquals(3, PdfTestFixtureFactory.verifyIndependently(recovered.workingFile).pageCount)
        assertTrue(recovered.canUndo)

        // Undo works even after process restart recovery!
        val undone = (restartedEngine.undo(recovered.sessionId) as AppResult.Ok).value
        assertEquals(2, PdfTestFixtureFactory.verifyIndependently(undone.workingFile).pageCount)

        // Discard cleans up working session
        assertTrue(restartedEngine.discardSession(recovered.sessionId) is AppResult.Ok)
        assertTrue(restartedEngine.revisionManager.findInterruptedSessions("doc-rec").isEmpty())
    }

    @Test
    fun `merge detects mixed sizes, orientations, form collisions, and signatures and outputs valid PDF`() = runBlocking {
        val docA = PdfTestFixtureFactory.createMultiPageTextPdf(
            file = tempFolder.newFile("merge_a.pdf"),
            pageTexts = listOf("MERGE_SRC_A1", "MERGE_SRC_A2"),
            sizes = listOf(PDRectangle.A4, PDRectangle(842f, 595f)), // portrait + landscape
        )
        val docB = PdfTestFixtureFactory.createAcroFormPdf(tempFolder.newFile("merge_b_form.pdf"))
        val docC = PdfTestFixtureFactory.createAcroFormPdf(tempFolder.newFile("merge_c_form.pdf"))
        val docSigned = PdfTestFixtureFactory.createSignedMetadataPdf(tempFolder.newFile("merge_d_signed.pdf"))

        val sources = listOf(
            MergeSourceSpec("a", "Paper A", docA.absolutePath, pageIndices = listOf(0, 1)),
            MergeSourceSpec("b", "Form B", docB.absolutePath, pageIndices = null),
            MergeSourceSpec("c", "Form C", docC.absolutePath, pageIndices = null),
            MergeSourceSpec("d", "Signed D", docSigned.absolutePath, pageIndices = null),
        )

        val report = (pageMutator.analyzeMerge(sources) as AppResult.Ok).value
        assertEquals(4, report.sourceCount)
        assertEquals(5, report.totalOutputPages)
        assertTrue("Mixed page sizes must be reported", report.hasMixedPageSizes)
        assertTrue("Mixed portrait/landscape orientations must be reported", report.hasMixedOrientations)
        assertTrue("Duplicate AcroForm field collisions must be reported", report.formFieldNameCollisions.contains("applicant_name"))
        assertTrue("Signed source must be flagged", report.signedSources.contains("Signed D"))

        val mergedOut = File(tempFolder.root, "merged_output.pdf")
        val merged = (pageMutator.mergeDocuments(sources, mergedOut) as AppResult.Ok).value
        assertEquals(5, merged.totalPages)
        assertTrue(merged.validation.valid)

        val independent = PdfTestFixtureFactory.verifyIndependently(mergedOut)
        assertEquals(5, independent.pageCount)
        assertTrue(independent.fullText.contains("MERGE_SRC_A1"))
        assertTrue(independent.fullText.contains("MERGE_SRC_A2"))
    }

    @Test
    fun `split by ranges, selected pages, and every N pages creates independently valid PDFs`() = runBlocking {
        val source = PdfTestFixtureFactory.createMultiPageTextPdf(
            file = tempFolder.newFile("split_src.pdf"),
            pageTexts = listOf("CHAPTER_1", "CHAPTER_2", "CHAPTER_3", "CHAPTER_4", "CHAPTER_5"),
        )

        val splitDir = tempFolder.newFolder("splits")

        // Strategy 1: Every 2 pages -> [2, 2, 1]
        val summaryEvery2 = (pageMutator.analyzeSplit(source, SplitStrategy.EveryNPages(2)) as AppResult.Ok).value
        assertEquals(3, summaryEvery2.outputPartCount)
        assertEquals(listOf(2, 2, 1), summaryEvery2.pagesPerPart)
        assertTrue(summaryEvery2.staysInOriginalLexpiraDocument.isNotEmpty())

        val partsEvery2 = (pageMutator.splitDocument(
            sourceFile = source,
            outputDir = splitDir,
            baseFileName = "book",
            strategy = SplitStrategy.EveryNPages(2),
        ) as AppResult.Ok).value
        assertEquals(3, partsEvery2.size)
        val p1Verify = PdfTestFixtureFactory.verifyIndependently(partsEvery2[0].file)
        assertEquals(2, p1Verify.pageCount)
        assertTrue(p1Verify.fullText.contains("CHAPTER_1") && p1Verify.fullText.contains("CHAPTER_2"))
        val p3Verify = PdfTestFixtureFactory.verifyIndependently(partsEvery2[2].file)
        assertEquals(1, p3Verify.pageCount)
        assertTrue(p3Verify.fullText.contains("CHAPTER_5"))

        // Strategy 2: Selected pages [0, 3, 4]
        val partsSelected = (pageMutator.splitDocument(
            sourceFile = source,
            outputDir = tempFolder.newFolder("splits_sel"),
            baseFileName = "extract",
            strategy = SplitStrategy.SelectedPages(listOf(0, 3, 4)),
        ) as AppResult.Ok).value
        assertEquals(1, partsSelected.size)
        val selVerify = PdfTestFixtureFactory.verifyIndependently(partsSelected[0].file)
        assertEquals(3, selVerify.pageCount)
        assertTrue(selVerify.fullText.contains("CHAPTER_1"))
        assertTrue(selVerify.fullText.contains("CHAPTER_4"))
        assertFalse(selVerify.fullText.contains("CHAPTER_2"))

        // Strategy 3: Explicit ranges [[0, 1], [2, 3, 4]]
        val partsRanges = (pageMutator.splitDocument(
            sourceFile = source,
            outputDir = tempFolder.newFolder("splits_rng"),
            baseFileName = "range",
            strategy = SplitStrategy.ByRanges(listOf(listOf(0, 1), listOf(2, 3, 4))),
        ) as AppResult.Ok).value
        assertEquals(2, partsRanges.size)
        assertEquals(2, PdfTestFixtureFactory.verifyIndependently(partsRanges[0].file).pageCount)
        assertEquals(3, PdfTestFixtureFactory.verifyIndependently(partsRanges[1].file).pageCount)
    }

    @Test
    fun `security inspector enforces password, permissions, digital signature detection, and rejects malformed files`() =
        runBlocking {
            // 1. Encrypted PDF without password -> PASSWORD_REQUIRED and editing blocked
            val encrypted = PdfTestFixtureFactory.createEncryptedRestrictedPdf(
                file = tempFolder.newFile("locked.pdf"),
                userPassword = "user123",
                ownerPassword = "owner999",
                allowModify = false,
            )
            val noPass = (signatureInspector.inspect(encrypted, password = null) as AppResult.Ok).value
            assertEquals(PdfAccessState.PASSWORD_REQUIRED, noPass.accessState)
            assertFalse(noPass.editingAllowed)

            seedDoc("doc-locked", encrypted, 1)
            assertTrue("Session open must fail when password missing", engine.openSession("doc-locked", encrypted) is AppResult.Err)

            // 2. Opened with user password where owner forbade editing -> EDITING_NOT_ALLOWED (never bypassed!)
            val userPassInspect = (signatureInspector.inspect(encrypted, password = "user123") as AppResult.Ok).value
            assertEquals(PdfAccessState.EDITING_NOT_ALLOWED, userPassInspect.accessState)
            assertFalse(userPassInspect.editingAllowed)
            assertTrue(
                "Session open must respect owner edit restriction",
                engine.openSession("doc-locked", encrypted, password = "user123") is AppResult.Err,
            )

            // 3. Opened with owner password -> OPENED_WITH_PERMISSIONS
            val ownerPassInspect = (signatureInspector.inspect(encrypted, password = "owner999") as AppResult.Ok).value
            assertEquals(PdfAccessState.OPENED_WITH_PERMISSIONS, ownerPassInspect.accessState)
            assertTrue(ownerPassInspect.editingAllowed)

            // 4. Digitally signed PDF -> signature metadata detected + warning present
            val signed = PdfTestFixtureFactory.createSignedMetadataPdf(tempFolder.newFile("signed.pdf"))
            val sigInspect = (signatureInspector.inspect(signed) as AppResult.Ok).value
            assertTrue(sigInspect.isDigitallySigned)
            assertEquals("Dr. Ada Lovelace", sigInspect.digitalSignatures.first().signerName)
            assertTrue(sigInspect.warnings.any { it.contains("signature", ignoreCase = true) })

            // 5. Malformed/corrupted PDF fails structural validator cleanly without crashing
            val corrupt = tempFolder.newFile("corrupt.pdf").apply {
                writeText("NOT_A_PDF_HEADER_GARBAGE_BYTES_1234567890")
            }
            val badReport = validator.validate(corrupt)
            assertFalse(badReport.valid)
            assertFalse(badReport.headerValid)
            assertTrue(badReport.issues.isNotEmpty())
        }

    @Test
    fun `50-page realistic PDF performance benchmark captures real JVM operation timings`() = runBlocking {
        val fiftyPages = (1..50).map { "Academic Manuscript Page $it - Empirical Evaluation Corpus" }
        val src = PdfTestFixtureFactory.createMultiPageTextPdf(tempFolder.newFile("fifty_pages.pdf"), fiftyPages)
        seedDoc("doc-perf-50", src, 50)

        var session: PdfEditSession? = null
        val openMs = measureTimeMillis {
            session = (engine.openSession("doc-perf-50", src) as AppResult.Ok).value
        }
        val active = session!!

        val rotateMs = measureTimeMillis {
            engine.applyMutation(
                active.sessionId,
                PdfDocumentMutation.RotatePage("p-rot", active.workingRevision.id, null, listOf(0, 10, 25), 90),
            )
        }
        val latestAfterRot = engine.activeSession.value!!
        val moveMs = measureTimeMillis {
            engine.applyMutation(
                active.sessionId,
                PdfDocumentMutation.MovePage("p-mov", latestAfterRot.workingRevision.id, null, 49, 0),
            )
        }
        val exportOut = File(tempFolder.root, "fifty_exported.pdf")
        var exportRes: SaveExportResult? = null
        val exportMs = measureTimeMillis {
            exportRes = (engine.exportCopyToFile(active.sessionId, exportOut) as AppResult.Ok).value
        }
        var verifyCount = 0
        val independentVerifyMs = measureTimeMillis {
            verifyCount = PdfTestFixtureFactory.verifyIndependently(exportOut).pageCount
        }
        val splitMs = measureTimeMillis {
            val parts = (pageMutator.splitDocument(
                src,
                tempFolder.newFolder("perf_split"),
                "chunk",
                SplitStrategy.EveryNPages(25),
            ) as AppResult.Ok).value
            assertEquals(2, parts.size)
        }

        assertTrue(exportRes!!.validation.valid)
        assertEquals(50, verifyCount)
        println(
            "PHASE7_JVM_PERF_50P: openMs=$openMs rotateMs=$rotateMs moveMs=$moveMs " +
                "exportAndValidateMs=$exportMs independentPdfBox3VerifyMs=$independentVerifyMs split2x25Ms=$splitMs",
        )
    }
}
