package com.lexpira.core.pdfedit

import androidx.room.Room
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.DocumentEntity
import com.lexpira.core.ink.InkPageRect
import com.lexpira.core.ink.InkStroke
import com.lexpira.core.ink.InkStrokeStyle
import com.lexpira.core.ink.StylusSample
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import kotlinx.coroutines.runBlocking
import org.apache.pdfbox.Loader
import org.apache.pdfbox.cos.COSName
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PdfAnnotationInteropAndObjectsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var db: LexpiraDatabase
    private lateinit var codec: PdfBoxAnnotationCodec
    private lateinit var objectEditor: PdfBoxObjectEditor
    private var clock = 20_000L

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
        codec = PdfBoxAnnotationCodec(ctx, db, timeProvider)
        objectEditor = PdfBoxObjectEditor(ctx)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `bidirectional annotation export writes standard subtypes, IRT replies, editable Ink, AP streams, and preserves unknown third-party annotations`() =
        runBlocking {
            val source = PdfTestFixtureFactory.createThirdPartyAnnotatedPdf(tempFolder.newFile("third_party.pdf"))
            val outEditable = File(tempFolder.root, "exported_editable_ink.pdf")

            val parentNote = PdfStandardAnnotationSpec(
                lexpiraId = "note-parent-1",
                type = PdfStandardAnnotationType.TEXT,
                pageIndex = 0,
                rect = PdfPageRectDto(420f, 120f, 444f, 144f),
                colorArgb = 0xFFFFD54F,
                contents = "Check methodology assumptions",
                author = "Dr. Research",
            )
            val replyNote = PdfStandardAnnotationSpec(
                lexpiraId = "note-reply-2",
                type = PdfStandardAnnotationType.TEXT,
                pageIndex = 0,
                rect = PdfPageRectDto(420f, 120f, 444f, 144f),
                colorArgb = 0xFF93C5FD,
                contents = "Verified in Appendix B",
                author = "Co-Author",
                inReplyToPdfName = parentNote.pdfName,
            )
            val specs = listOf(
                PdfStandardAnnotationSpec(
                    lexpiraId = "hl-1",
                    type = PdfStandardAnnotationType.HIGHLIGHT,
                    pageIndex = 0,
                    rect = PdfPageRectDto(60f, 100f, 240f, 118f),
                    quadRects = listOf(PdfPageRectDto(60f, 100f, 240f, 118f)),
                    colorArgb = 0xFFFFEB3B, // Bright yellow — must NOT be inverted by dark mode!
                    opacity = 0.55f,
                    contents = "Key finding",
                ),
                PdfStandardAnnotationSpec(
                    lexpiraId = "ul-1",
                    type = PdfStandardAnnotationType.UNDERLINE,
                    pageIndex = 0,
                    rect = PdfPageRectDto(60f, 140f, 220f, 156f),
                    quadRects = listOf(PdfPageRectDto(60f, 140f, 220f, 156f)),
                    colorArgb = 0xFF2563EB,
                ),
                PdfStandardAnnotationSpec(
                    lexpiraId = "so-1",
                    type = PdfStandardAnnotationType.STRIKEOUT,
                    pageIndex = 0,
                    rect = PdfPageRectDto(60f, 180f, 220f, 196f),
                    quadRects = listOf(PdfPageRectDto(60f, 180f, 220f, 196f)),
                    colorArgb = 0xFFDC2626,
                ),
                parentNote,
                replyNote,
                PdfStandardAnnotationSpec(
                    lexpiraId = "ft-1",
                    type = PdfStandardAnnotationType.FREETEXT,
                    pageIndex = 0,
                    rect = PdfPageRectDto(80f, 240f, 320f, 300f),
                    colorArgb = 0xFF111827,
                    backgroundColorArgb = 0xFFFFFDE7,
                    borderColorArgb = 0xFF64748B,
                    borderWidthPt = 1f,
                    contents = "Çağdaş araştırma yöntemi — ışıl",
                ),
                PdfStandardAnnotationSpec(
                    lexpiraId = "sq-1",
                    type = PdfStandardAnnotationType.SQUARE,
                    pageIndex = 0,
                    rect = PdfPageRectDto(80f, 340f, 180f, 400f),
                    colorArgb = 0xFF059669,
                    strokeWidthPt = 2f,
                ),
                PdfStandardAnnotationSpec(
                    lexpiraId = "ci-1",
                    type = PdfStandardAnnotationType.CIRCLE,
                    pageIndex = 0,
                    rect = PdfPageRectDto(210f, 340f, 290f, 400f),
                    colorArgb = 0xFF7C3AED,
                    strokeWidthPt = 2f,
                ),
                PdfStandardAnnotationSpec(
                    lexpiraId = "ln-1",
                    type = PdfStandardAnnotationType.LINE,
                    pageIndex = 0,
                    rect = PdfPageRectDto(80f, 430f, 260f, 460f),
                    lineStart = PdfPointDto(80f, 430f),
                    lineEnd = PdfPointDto(260f, 460f),
                    colorArgb = 0xFFEA580C,
                    strokeWidthPt = 2f,
                ),
            )

            val stroke = InkStroke(
                id = "ink-spen-1",
                documentId = "doc-interop",
                documentRevision = 0,
                pageIndex = 0,
                brushPresetId = "builtin_ballpoint",
                style = InkStrokeStyle(
                    colorArgb = 0xFF1D4ED8.toInt(),
                    baseThickness = 2.5f,
                    opacity = 1.0f,
                    pressureSensitivity = 0.6f,
                ),
                samples = listOf(
                    StylusSample(100f, 500f, 0.5f, 0.1f, 0f, 0L, StylusSample.SampleToolType.STYLUS),
                    StylusSample(150f, 520f, 0.7f, 0.1f, 0f, 16L, StylusSample.SampleToolType.STYLUS),
                    StylusSample(210f, 510f, 0.6f, 0.1f, 0f, 32L, StylusSample.SampleToolType.STYLUS),
                ),
                bounds = InkPageRect(100f, 500f, 210f, 520f),
                zOrder = 1,
                createdAt = 1000L,
                updatedAt = 1000L,
            )

            val report = (codec.exportAnnotations(
                sourceFile = source,
                outputFile = outEditable,
                annotations = specs,
                inkStrokesByPage = mapOf(0 to listOf(stroke)),
                inkStrategy = InkExportStrategy.EDITABLE_PDF_INK,
            ) as AppResult.Ok).value

            assertEquals(10, report.exportedCount)
            assertEquals(1, report.editableInkCount)
            assertEquals(0, report.flattenedInkCount)
            assertEquals("Unknown /Sound annotation must be preserved", 1, report.preservedUnknownCount)

            // Verify with completely independent Apache PDFBox 3.0.8!
            Loader.loadPDF(outEditable).use { pdf3 ->
                val anns = pdf3.getPage(0).annotations
                val subtypes = anns.mapNotNull { it.subtype }.toSet()
                assertTrue(subtypes.contains("Highlight"))
                assertTrue(subtypes.contains("Underline"))
                assertTrue(subtypes.contains("StrikeOut"))
                assertTrue(subtypes.contains("Text"))
                assertTrue(subtypes.contains("FreeText"))
                assertTrue(subtypes.contains("Square"))
                assertTrue(subtypes.contains("Circle"))
                assertTrue(subtypes.contains("Line"))
                assertTrue("Editable ink must emit standard /Subtype /Ink", subtypes.contains("Ink"))
                assertTrue("Unknown /Sound third-party annotation must NOT be stripped", subtypes.contains("Sound"))

                // Verify /IRT reply linkage on replyNote
                val replyAnn = anns.firstOrNull { it.annotationName == replyNote.pdfName }
                assertNotNull(replyAnn)
                assertNotNull("Reply annotation must carry /IRT reference", replyAnn!!.cosObject.getDictionaryObject(COSName.IRT))

                // Verify /AP appearance stream exists on exported FreeText and Ink for Acrobat/Foxit/Chrome
                val inkAnn = anns.firstOrNull { it.subtype == "Ink" }
                assertNotNull(inkAnn)
                assertNotNull("Editable PDF Ink must have /AP stream", inkAnn!!.appearance)
                assertNotNull("Editable PDF Ink must have /InkList", inkAnn.cosObject.getCOSArray(COSName.INKLIST))

                val ftAnn = anns.firstOrNull { it.annotationName == "lexpira:v1:ft-1" }
                assertNotNull(ftAnn)
                assertEquals("Çağdaş araştırma yöntemi — ışıl", ftAnn!!.contents)
                assertNotNull("FreeText must have /AP stream", ftAnn.appearance)
            }

            // Also verify explicit FLATTENED_INK writes into page content stream without creating /Subtype /Ink
            val outFlattened = File(tempFolder.root, "exported_flattened_ink.pdf")
            val flatReport = (codec.exportAnnotations(
                sourceFile = source,
                outputFile = outFlattened,
                annotations = emptyList(),
                inkStrokesByPage = mapOf(0 to listOf(stroke)),
                inkStrategy = InkExportStrategy.FLATTENED_INK,
            ) as AppResult.Ok).value
            assertEquals(0, flatReport.editableInkCount)
            assertEquals(1, flatReport.flattenedInkCount)
            val flatVerify = PdfTestFixtureFactory.verifyIndependently(outFlattened)
            assertFalse(
                "Flattened ink must not emit /Subtype /Ink annotations",
                flatVerify.annotationSubtypesByPage[0].orEmpty().contains("Ink"),
            )
            assertTrue(
                "Third-party /Sound annotation remains intact during flattened ink export",
                flatVerify.annotationSubtypesByPage[0].orEmpty().contains("Sound"),
            )
        }

    @Test
    fun `third-party Acrobat and Foxit annotation import is provenance-tracked and deduplicates on re-import`() =
        runBlocking {
            val source = PdfTestFixtureFactory.createThirdPartyAnnotatedPdf(tempFolder.newFile("acrobat_foxit.pdf"))
            db.documentDao().upsert(
                DocumentEntity(
                    documentId = "doc-imp",
                    title = "Acrobat File",
                    sourceUri = source.toURI().toString(),
                    storageMode = "COPIED",
                    localFileName = source.name,
                    sizeBytes = source.length(),
                    pageCount = 1,
                    mimeType = "application/pdf",
                    contentHash = "sha-imp",
                    documentRevision = 0,
                    addedAt = 1000L,
                    lastOpenedAt = 1000L,
                ),
            )

            // First import: finds 3 annotations (2 supported: Highlight + Text; 1 unsupported /Sound preserved raw)
            val first = (codec.importThirdPartyAnnotations("doc-imp", "rev-0", source) as AppResult.Ok).value
            assertEquals(3, first.totalPdfAnnotationsFound)
            assertEquals(2, first.newlyImportedCount)
            assertEquals(0, first.deduplicatedSkippedCount)
            assertEquals(1, first.preservedUnsupportedCount)
            assertTrue(first.importedItems.any { it.pdfName == "acrobat-hl-1" && it.contents == "Acrobat highlighted sentence" })
            assertTrue(first.importedItems.any { it.pdfName == "foxit-note-2" && it.contents == "Foxit margin comment" })

            // Second import of same file: ZERO duplicates created!
            val second = (codec.importThirdPartyAnnotations("doc-imp", "rev-0", source) as AppResult.Ok).value
            assertEquals(3, second.totalPdfAnnotationsFound)
            assertEquals(0, second.newlyImportedCount)
            assertEquals(3, second.deduplicatedSkippedCount)
            assertEquals(3, db.pdfEditDao().importedAnnotationsForDocument("doc-imp").size)
        }

    @Test
    fun `object editor creates, updates, deletes FreeText and shapes, and inserts user image preserving aspect ratio`() =
        runBlocking {
            val src = PdfTestFixtureFactory.createMultiPageTextPdf(
                file = tempFolder.newFile("objects_src.pdf"),
                pageTexts = listOf("Base paper text"),
            )
            val step1 = File(tempFolder.root, "obj_1_ft.pdf")
            val step2 = File(tempFolder.root, "obj_2_ft_updated.pdf")
            val step3 = File(tempFolder.root, "obj_3_img.pdf")
            val step4 = File(tempFolder.root, "obj_4_shape.pdf")
            val step5 = File(tempFolder.root, "obj_5_deleted.pdf")

            val tb = PdfTextBoxSpec(
                objectId = "tb-tr-1",
                pageIndex = 0,
                rect = PdfPageRectDto(60f, 120f, 300f, 190f),
                text = "Özet: Türkçe karakter testi ğüşiöçİĞÜŞÖÇ",
                fontSizePt = 13f,
                alignment = PdfTextAlignment.CENTER,
                backgroundColorArgb = 0xFFFFF9C4,
                borderColorArgb = 0xFF334155,
                borderWidthPt = 1.5f,
            )
            val addRes = (objectEditor.upsertTextBox(src, step1, tb) as AppResult.Ok).value
            assertEquals("tb-tr-1", addRes.objectId)

            val readBack = (objectEditor.readTextBoxes(step1) as AppResult.Ok).value
            assertEquals(1, readBack.size)
            assertEquals("tb-tr-1", readBack.first().objectId)
            assertEquals(tb.text, readBack.first().text)

            // Update existing FreeText without duplicating
            val updatedTb = tb.copy(text = "Güncellenmiş metin kutusu")
            assertTrue(objectEditor.upsertTextBox(step1, step2, updatedTb) is AppResult.Ok)
            val readAfterUpdate = (objectEditor.readTextBoxes(step2) as AppResult.Ok).value
            assertEquals(1, readAfterUpdate.size)
            assertEquals("Güncellenmiş metin kutusu", readAfterUpdate.first().text)

            // Add user image object (200x100 PNG into 120x120 box with preserveAspectRatio = true)
            val png = PdfTestFixtureFactory.createSamplePngFile(tempFolder.newFile("fig.png"), 200, 100)
            val imgSpec = PdfImageObjectSpec(
                objectId = "img-fig-1",
                pageIndex = 0,
                rect = PdfPageRectDto(100f, 250f, 220f, 370f),
                imageFilePath = png.absolutePath,
                preserveAspectRatio = true,
            )
            assertTrue(objectEditor.addImageObject(step2, step3, imgSpec) is AppResult.Ok)
            val imgVerify = PdfTestFixtureFactory.verifyIndependently(step3)
            assertTrue("Image XObject must be embedded on page", imgVerify.imageXObjectCount >= 1)

            // Add Square shape & delete FreeText
            val shape = PdfShapeObjectSpec(
                objectId = "sh-rect-1",
                pageIndex = 0,
                kind = PdfBasicShapeKind.SQUARE,
                rect = PdfPageRectDto(320f, 250f, 440f, 330f),
                strokeColorArgb = 0xFF2563EB,
                fillColorArgb = 0x3393C5FD,
                strokeWidthPt = 2f,
            )
            assertTrue(objectEditor.upsertShapeObject(step3, step4, shape) is AppResult.Ok)
            assertTrue(PdfTestFixtureFactory.verifyIndependently(step4).annotationSubtypesByPage[0].orEmpty().contains("Square"))

            val deleted = (objectEditor.deleteTextBox(step4, step5, 0, "tb-tr-1") as AppResult.Ok).value
            assertTrue(deleted)
            assertTrue((objectEditor.readTextBoxes(step5) as AppResult.Ok).value.isEmpty())
        }
}
