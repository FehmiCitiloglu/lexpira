package com.lexpira.core.pdfedit

import android.graphics.Bitmap
import androidx.room.Room
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.DocumentEntity
import com.lexpira.core.dictionary.language.LanguageTools
import com.lexpira.core.dictionary.language.OcrPage
import com.lexpira.core.dictionary.language.OcrWord
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class PdfFormAndOcrLayerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var db: LexpiraDatabase
    private lateinit var signatureInspector: PdfBoxSignatureInspector
    private lateinit var formEditor: PdfBoxFormEditor
    private lateinit var ocrWriter: PdfBoxOcrLayerWriter
    private lateinit var validator: PdfStructuralValidator
    private var clock = 30_000L

    @Before
    fun setUp() {
        val ctx = RuntimeEnvironment.getApplication()
        PDFBoxResourceLoader.init(ctx)
        db = Room.inMemoryDatabaseBuilder(ctx, LexpiraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        signatureInspector = PdfBoxSignatureInspector(ctx)
        formEditor = PdfBoxFormEditor(ctx, signatureInspector)
        ocrWriter = PdfBoxOcrLayerWriter(ctx)
        validator = PdfStructuralValidator(ctx)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `AcroForm inspector detects all field types, XFA, and JS without executing JS, and saves verified values with optional flatten`() =
        runBlocking {
            // 1. Standard AcroForm with embedded JS -> JS ignored with warning, all fields detected
            val formPdf = PdfTestFixtureFactory.createAcroFormPdf(
                file = tempFolder.newFile("grant_form.pdf"),
                includeJavaScript = true,
            )
            val inspection = (formEditor.inspectForms(formPdf) as AppResult.Ok).value
            assertEquals(FormCompatibilityStatus.ACROFORM_WITH_JS_IGNORED, inspection.compatibility)
            assertTrue(inspection.hasEmbeddedJavaScript)
            assertFalse(inspection.hasXfa)
            assertEquals(6, inspection.fields.size)

            val byName = inspection.fields.associateBy { it.fullyQualifiedName }
            assertEquals(PdfFormFieldType.TEXT, byName["applicant_name"]?.type)
            assertTrue(byName["applicant_name"]?.isRequired == true)
            assertEquals(PdfFormFieldType.MULTILINE_TEXT, byName["research_notes"]?.type)
            assertTrue(byName["immutable_id"]?.isReadOnly == true)
            assertEquals(PdfFormFieldType.CHECKBOX, byName["agree_terms"]?.type)
            assertEquals(PdfFormFieldType.COMBOBOX, byName["department"]?.type)
            assertEquals(PdfFormFieldType.RADIO, byName["review_mode"]?.type)

            // 2. Apply updates (including attempted write to read-only field) with default flatten = false
            val filledOut = File(tempFolder.root, "grant_form_filled.pdf")
            val saveRes = formEditor.applyFormUpdates(
                sourceFile = formPdf,
                outputFile = filledOut,
                updates = listOf(
                    PdfFormFieldUpdate("applicant_name", textValue = "Dr. Selin Yilmaz"),
                    PdfFormFieldUpdate("research_notes", textValue = "Line one\nLine two"),
                    PdfFormFieldUpdate("immutable_id", textValue = "HACKED"),
                    PdfFormFieldUpdate("agree_terms", checked = true),
                    PdfFormFieldUpdate("department", selectedOptions = listOf("Computer Science")),
                    PdfFormFieldUpdate("review_mode", textValue = "Blind"),
                ),
                flatten = false,
            )
            assertTrue("Expected Ok from applyFormUpdates, got $saveRes", saveRes is AppResult.Ok)
            val saveReport = (saveRes as AppResult.Ok).value

            assertFalse("Default form save must NOT flatten", saveReport.flattened)
            assertTrue(saveReport.skippedReadOnlyFields.contains("immutable_id"))
            assertTrue(saveReport.missingRequiredFields.isEmpty())
            assertTrue(saveReport.updatedFieldCount >= 4)

            // Independent Apache PDFBox 3.0.8 verification of saved AcroForm values!
            val independent = PdfTestFixtureFactory.verifyIndependently(filledOut)
            assertEquals("Dr. Selin Yilmaz", independent.formValues["applicant_name"])
            assertEquals("ID-LOCKED-99", independent.formValues["immutable_id"])
            assertTrue(
                "ComboBox value should contain Computer Science, was ${independent.formValues["department"]}",
                independent.formValues["department"]?.contains("Computer Science") == true,
            )
            assertEquals("Yes", independent.formValues["agree_terms"])
            assertEquals("Blind", independent.formValues["review_mode"])

            // 3. Explicit flatten = true removes interactive AcroForm fields while baking text into page
            val flattenedOut = File(tempFolder.root, "grant_form_flattened.pdf")
            val flatReport = (formEditor.applyFormUpdates(
                sourceFile = filledOut,
                outputFile = flattenedOut,
                updates = emptyList(),
                flatten = true,
            ) as AppResult.Ok).value
            assertTrue(flatReport.flattened)
            val flatVerify = PdfTestFixtureFactory.verifyIndependently(flattenedOut)
            assertTrue("Flattened form must have no remaining AcroForm fields", flatVerify.formValues.isEmpty())
            assertTrue("Flattened form must retain rendered text", flatVerify.fullText.contains("Dr. Selin Yilmaz"))

            // 4. XFA form classified honestly as XFA_UNSUPPORTED
            val xfaPdf = PdfTestFixtureFactory.createXfaPdf(tempFolder.newFile("xfa_form.pdf"))
            val xfaInspect = (formEditor.inspectForms(xfaPdf) as AppResult.Ok).value
            assertEquals(FormCompatibilityStatus.XFA_UNSUPPORTED, xfaInspect.compatibility)
            assertTrue(xfaInspect.hasXfa)
        }

    @Test
    fun `two-column academic OCR layout sorter reads title, left column, right column, then footer`() {
        val pageWidth = 595f
        val words = listOf(
            // Full-width banner title crossing center gutter (x=297.5)
            OcrWordBox("Neural", PdfPageRectDto(140f, 40f, 260f, 58f)),
            OcrWordBox("Parsing", PdfPageRectDto(270f, 40f, 450f, 58f)),
            // Interleaved left & right columns in visual Y order
            OcrWordBox("Left1", PdfPageRectDto(50f, 100f, 180f, 114f)),
            OcrWordBox("Right1", PdfPageRectDto(330f, 100f, 460f, 114f)),
            OcrWordBox("Left2", PdfPageRectDto(50f, 125f, 180f, 139f)),
            OcrWordBox("Right2", PdfPageRectDto(330f, 125f, 460f, 139f)),
            OcrWordBox("Left3", PdfPageRectDto(50f, 150f, 180f, 164f)),
            OcrWordBox("Right3", PdfPageRectDto(330f, 150f, 460f, 164f)),
            OcrWordBox("Left4", PdfPageRectDto(50f, 175f, 180f, 189f)),
            OcrWordBox("Right4", PdfPageRectDto(330f, 175f, 460f, 189f)),
            // Full-width footer spanning gutter
            OcrWordBox("FooterNote", PdfPageRectDto(200f, 760f, 400f, 774f)),
        )

        val sorted = AcademicOcrReadingOrder.sort(words, pageWidth)
        assertEquals(OcrReadingOrderMode.TWO_COLUMN, sorted.readingOrderMode)
        val orderedTexts = sorted.orderedWords.map { it.text }
        assertTrue(orderedTexts.indexOf("Left4") < orderedTexts.indexOf("Right1"))
        assertEquals("FooterNote", orderedTexts.last())
    }

    @Test
    fun `searchable OCR text layer writes invisible text verified by independent Apache PDFBox 3 while preserving scanned imagery and skipping digital pages`() =
        runBlocking {
            // 1. Scanned 90-degree rotated image-only PDF + Turkish Unicode OCR text
            val scannedRot = PdfTestFixtureFactory.createScannedImageOnlyPdf(
                file = tempFolder.newFile("scanned_rot90.pdf"),
                pageCount = 1,
                rotationDegrees = 90,
            )
            val beforeVerify = PdfTestFixtureFactory.verifyIndependently(scannedRot)
            assertEquals(1, beforeVerify.imageXObjectCount)
            assertTrue("Image-only scan starts with empty text", beforeVerify.fullText.trim().isEmpty())

            val searchableOut = File(tempFolder.root, "scanned_rot90_searchable.pdf")
            val ocrInput = OcrPageLayerInput(
                pageIndex = 0,
                languageTag = "tr",
                readingOrderMode = OcrReadingOrderMode.SINGLE_COLUMN,
                words = listOf(
                    OcrWordBox("Bilimsel", PdfPageRectDto(60f, 80f, 150f, 96f)),
                    OcrWordBox("araştırma", PdfPageRectDto(160f, 80f, 260f, 96f)),
                    OcrWordBox("yöntemleri", PdfPageRectDto(270f, 80f, 380f, 96f)),
                    OcrWordBox("işığı", PdfPageRectDto(390f, 80f, 450f, 96f)),
                ),
                fullText = "Bilimsel araştırma yöntemleri ışığı",
            )
            val writeReport = (ocrWriter.writeSearchableTextLayers(
                sourceFile = scannedRot,
                outputFile = searchableOut,
                pages = listOf(ocrInput),
            ) as AppResult.Ok).value
            assertEquals(1, writeReport.pagesWritten)
            assertEquals(0, writeReport.pagesSkippedExistingText)
            assertEquals(4, writeReport.wordsWritten)

            // Verify with completely independent Apache PDFBox 3.0.8 PDFTextStripper!
            val afterVerify = PdfTestFixtureFactory.verifyIndependently(searchableOut)
            assertEquals("Original scan image XObject MUST be preserved", 1, afterVerify.imageXObjectCount)
            assertEquals(90, afterVerify.pageRotations[0])
            assertTrue("Independent extractor must find OCR text", afterVerify.fullText.contains("Bilimsel"))
            assertTrue("Independent extractor must find OCR words", afterVerify.fullText.contains("yöntemleri") || afterVerify.fullText.contains("yontemleri"))

            // 2. Mixed digital + scanned PDF: digital page 0 skipped unless forced; scanned page 1 written!
            val mixed = PdfTestFixtureFactory.createMixedDigitalAndScannedPdf(tempFolder.newFile("mixed_doc.pdf"))
            val mixedOut = File(tempFolder.root, "mixed_searchable.pdf")
            val mixedReport = (ocrWriter.writeSearchableTextLayers(
                sourceFile = mixed,
                outputFile = mixedOut,
                pages = listOf(
                    OcrPageLayerInput(
                        pageIndex = 0,
                        languageTag = "en",
                        readingOrderMode = OcrReadingOrderMode.SINGLE_COLUMN,
                        words = listOf(OcrWordBox("SHOULD_NOT_DUPLICATE", PdfPageRectDto(50f, 50f, 200f, 65f))),
                        fullText = "SHOULD_NOT_DUPLICATE",
                        forceEvenIfEmbeddedTextExists = false,
                    ),
                    OcrPageLayerInput(
                        pageIndex = 1,
                        languageTag = "en",
                        readingOrderMode = OcrReadingOrderMode.SINGLE_COLUMN,
                        words = listOf(
                            OcrWordBox("SCANNED_ARCHIVE", PdfPageRectDto(50f, 100f, 200f, 118f)),
                            OcrWordBox("MANUSCRIPT", PdfPageRectDto(210f, 100f, 340f, 118f)),
                        ),
                        fullText = "SCANNED_ARCHIVE MANUSCRIPT",
                    ),
                ),
            ) as AppResult.Ok).value
            assertEquals(1, mixedReport.pagesWritten)
            assertEquals(1, mixedReport.pagesSkippedExistingText)

            val mixedVerify = PdfTestFixtureFactory.verifyIndependently(mixedOut)
            assertFalse("Digital page must NOT receive duplicate OCR text", mixedVerify.fullText.contains("SHOULD_NOT_DUPLICATE"))
            assertTrue("Digital page original text must remain intact", mixedVerify.fullText.contains("Existing digital embedded text"))
            assertTrue("Scanned page must now be searchable", mixedVerify.fullText.contains("SCANNED_ARCHIVE"))
            assertEquals("Scanned page image must remain intact", 1, mixedVerify.imageXObjectCount)

            // 3. Batch coordinator + user OCR correction + validated searchable PDF export
            val fakeLangTools = object : LanguageTools {
                override suspend fun detect(text: String): String = "en"
                override suspend fun translate(text: String, source: String, target: String): String = text
                override suspend fun models(): Set<String> = setOf("en")
                override suspend fun download(language: String, wifiOnly: Boolean) = Unit
                override suspend fun remove(language: String) = Unit
                override suspend fun recognize(bitmap: Bitmap, widthPoints: Float, heightPoints: Float, key: String): OcrPage =
                    OcrPage(
                        text = "Epistemology scannned",
                        words = listOf(
                            OcrWord("Epistemology", 0, 12, 60f, 100f, 190f, 118f),
                            OcrWord("scannned", 13, 21, 200f, 100f, 310f, 118f),
                        ),
                    )
                override suspend fun cachedOcr(key: String): OcrPage? = null
                override suspend fun clearCache() = Unit
            }

            db.documentDao().upsert(
                DocumentEntity(
                    documentId = "doc-ocr",
                    title = "Scanned Treatise",
                    sourceUri = scannedRot.toURI().toString(),
                    storageMode = "COPIED",
                    localFileName = scannedRot.name,
                    sizeBytes = scannedRot.length(),
                    pageCount = 1,
                    mimeType = "application/pdf",
                    contentHash = "sha-ocr",
                    documentRevision = 0,
                    addedAt = 1000L,
                    lastOpenedAt = 1000L,
                ),
            )

            val coordinator = PdfDocumentOcrCoordinator(
                languageTools = fakeLangTools,
                database = db,
                ocrLayerWriter = ocrWriter,
                validator = validator,
                timeProvider = object : TimeProvider { override fun nowMillis(): Long = ++clock },
            )

            val batch = (coordinator.runBatchOcr(
                documentId = "doc-ocr",
                revisionId = "rev-0",
                pageIndices = listOf(0),
                languageTag = "en",
                renderPage = { Triple(Bitmap.createBitmap(100, 140, Bitmap.Config.ARGB_8888), 595f, 842f) },
            ) as AppResult.Ok).value
            assertEquals(1, batch.size)
            assertEquals("Epistemology scannned", batch.first().extractedText)

            // User fixes OCR typo without altering scanned image
            val corrected = (coordinator.saveUserCorrection(
                documentId = "doc-ocr",
                revisionId = "rev-0",
                pageIndex = 0,
                correctedText = "Epistemology verified",
            ) as AppResult.Ok).value
            assertTrue(corrected.userCorrected)
            assertEquals("Epistemology verified", corrected.extractedText)

            val coordOut = File(tempFolder.root, "coord_searchable.pdf")
            val (coordReport, coordValidation) = (coordinator.exportSearchablePdf(
                documentId = "doc-ocr",
                revisionId = "rev-0",
                sourceFile = scannedRot,
                outputFile = coordOut,
            ) as AppResult.Ok).value
            assertTrue(coordValidation.valid)
            assertEquals(1, coordReport.pagesWritten)

            val coordVerify = PdfTestFixtureFactory.verifyIndependently(coordOut)
            assertTrue(coordVerify.fullText.contains("Epistemology"))
            assertTrue(coordVerify.fullText.contains("verified"))
            assertEquals(1, coordVerify.imageXObjectCount)
        }
}
