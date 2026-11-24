package com.lexpira.core.pdfedit

import android.graphics.Bitmap
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSString
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationText
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationTextMarkup
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget
import com.tom_roush.pdfbox.pdmodel.interactive.digitalsignature.PDSignature
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDAcroForm
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDCheckBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDComboBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDRadioButton
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDXFAResource
import org.apache.pdfbox.Loader
import org.apache.pdfbox.text.PDFTextStripper
import java.io.File
import java.io.FileOutputStream
import java.util.Calendar
import java.util.TimeZone

/**
 * Deterministic PDF fixture builder and independent Apache PDFBox 3.0.8 verifier.
 *
 * Notice the complete separation of codebases:
 * - Production writes via `com.tom_roush.pdfbox.*` (PDFBox-Android 2.0.27.0)
 * - Independent verification reads via `org.apache.pdfbox.*` (Apache PDFBox 3.0.8)
 */
object PdfTestFixtureFactory {

    data class IndependentVerification(
        val pageCount: Int,
        val fullText: String,
        val pageRotations: List<Int>,
        val pageSizes: List<Pair<Float, Float>>,
        val annotationSubtypesByPage: Map<Int, List<String>>,
        val annotationNamesByPage: Map<Int, List<String>>,
        val formValues: Map<String, String>,
        val imageXObjectCount: Int,
    )

    /** Opens [file] with completely independent Apache PDFBox 3.0.8 (`org.apache.pdfbox.Loader`). */
    fun verifyIndependently(file: File, password: String? = null): IndependentVerification {
        val doc = if (password != null) Loader.loadPDF(file, password) else Loader.loadPDF(file)
        doc.use { pdf ->
            val stripper = PDFTextStripper()
            val text = runCatching { stripper.getText(pdf) }.getOrDefault("")
            val rotations = mutableListOf<Int>()
            val sizes = mutableListOf<Pair<Float, Float>>()
            val subtypesByPage = LinkedHashMap<Int, List<String>>()
            val namesByPage = LinkedHashMap<Int, List<String>>()
            var imageCount = 0

            for (i in 0 until pdf.numberOfPages) {
                val page = pdf.getPage(i)
                rotations += page.rotation
                val box = page.cropBox ?: page.mediaBox
                sizes += box.width to box.height
                val anns = page.annotations
                subtypesByPage[i] = anns.mapNotNull { it.subtype }
                namesByPage[i] = anns.mapNotNull { it.annotationName }
                val res = page.resources
                if (res != null) {
                    for (xName in res.xObjectNames) {
                        if (res.isImageXObject(xName)) imageCount++
                    }
                }
            }

            val formValues = LinkedHashMap<String, String>()
            pdf.documentCatalog?.acroForm?.fieldTree?.forEach { field ->
                val fqn = field.fullyQualifiedName
                if (!fqn.isNullOrBlank()) {
                    formValues[fqn] = field.valueAsString.orEmpty()
                }
            }

            return IndependentVerification(
                pageCount = pdf.numberOfPages,
                fullText = text,
                pageRotations = rotations,
                pageSizes = sizes,
                annotationSubtypesByPage = subtypesByPage,
                annotationNamesByPage = namesByPage,
                formValues = formValues,
                imageXObjectCount = imageCount,
            )
        }
    }

    fun createMultiPageTextPdf(
        file: File,
        pageTexts: List<String>,
        rotations: List<Int> = emptyList(),
        sizes: List<PDRectangle> = emptyList(),
    ): File {
        PDDocument().use { doc ->
            pageTexts.forEachIndexed { idx, txt ->
                val rect = sizes.getOrNull(idx) ?: PDRectangle.A4
                val page = PDPage(rect)
                page.rotation = rotations.getOrNull(idx) ?: 0
                doc.addPage(page)
                PDPageContentStream(doc, page).use { cs ->
                    cs.beginText()
                    cs.setFont(PDType1Font.HELVETICA, 14f)
                    cs.newLineAtOffset(54f, rect.height - 72f)
                    cs.showText(txt)
                    cs.endText()
                }
            }
            doc.save(file)
        }
        return file
    }

    fun createScannedImageOnlyPdf(
        file: File,
        pageCount: Int = 1,
        rotationDegrees: Int = 0,
    ): File {
        PDDocument().use { doc ->
            for (i in 0 until pageCount) {
                val page = PDPage(PDRectangle.A4)
                page.rotation = rotationDegrees
                doc.addPage(page)
                val bmp = Bitmap.createBitmap(200, 280, Bitmap.Config.ARGB_8888)
                bmp.eraseColor(0xFFFDFDFD.toInt())
                val xobj = LosslessFactory.createFromImage(doc, bmp)
                bmp.recycle()
                PDPageContentStream(doc, page).use { cs ->
                    cs.drawImage(xobj, 0f, 0f, PDRectangle.A4.width, PDRectangle.A4.height)
                }
            }
            doc.save(file)
        }
        return file
    }

    fun createMixedDigitalAndScannedPdf(file: File): File {
        PDDocument().use { doc ->
            // Page 0: digital text page (> 24 alphanumeric chars)
            val digitalPage = PDPage(PDRectangle.A4)
            doc.addPage(digitalPage)
            PDPageContentStream(doc, digitalPage).use { cs ->
                cs.beginText()
                cs.setFont(PDType1Font.HELVETICA, 12f)
                cs.newLineAtOffset(50f, 760f)
                cs.showText("Existing digital embedded text layer for academic verification page one.")
                cs.endText()
            }
            // Page 1: image-only scanned page
            val scannedPage = PDPage(PDRectangle.A4)
            doc.addPage(scannedPage)
            val bmp = Bitmap.createBitmap(160, 220, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(0xFFFFFFFF.toInt())
            val xobj = LosslessFactory.createFromImage(doc, bmp)
            bmp.recycle()
            PDPageContentStream(doc, scannedPage).use { cs ->
                cs.drawImage(xobj, 0f, 0f, PDRectangle.A4.width, PDRectangle.A4.height)
            }
            doc.save(file)
        }
        return file
    }

    fun createSamplePngFile(file: File, width: Int = 120, height: Int = 80): File {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(0xFF3B82F6.toInt())
        FileOutputStream(file).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        bmp.recycle()
        return file
    }

    fun createAcroFormPdf(file: File, includeJavaScript: Boolean = false): File {
        PDDocument().use { doc ->
            val page = PDPage(PDRectangle.A4)
            doc.addPage(page)
            val acroForm = PDAcroForm(doc)
            val resources = PDResources()
            resources.put(COSName.getPDFName("Helv"), PDType1Font.HELVETICA)
            acroForm.defaultResources = resources
            acroForm.defaultAppearance = "/Helv 11 Tf 0 g"
            doc.documentCatalog.acroForm = acroForm

            // 1. Standard required text field
            val nameField = PDTextField(acroForm).apply {
                partialName = "applicant_name"
                alternateFieldName = "Applicant Name"
                isRequired = true
                defaultAppearance = "/Helv 11 Tf 0 g"
                widgets[0].rectangle = PDRectangle(50f, 700f, 220f, 24f)
                widgets[0].page = page
                page.annotations.add(widgets[0])
            }
            acroForm.fields.add(nameField)

            // 2. Multiline notes field
            val notesField = PDTextField(acroForm).apply {
                partialName = "research_notes"
                isMultiline = true
                defaultAppearance = "/Helv 10 Tf 0 g"
                widgets[0].rectangle = PDRectangle(50f, 620f, 300f, 60f)
                widgets[0].page = page
                page.annotations.add(widgets[0])
            }
            acroForm.fields.add(notesField)

            // 3. Read-only text field
            val roField = PDTextField(acroForm).apply {
                partialName = "immutable_id"
                isReadOnly = true
                defaultAppearance = "/Helv 11 Tf 0 g"
                value = "ID-LOCKED-99"
                widgets[0].rectangle = PDRectangle(50f, 580f, 180f, 22f)
                widgets[0].page = page
                page.annotations.add(widgets[0])
            }
            acroForm.fields.add(roField)

            // 4. Checkbox (with real normal appearance streams for Yes/Off)
            val agreeBox = PDCheckBox(acroForm).apply {
                partialName = "agree_terms"
                val w = widgets[0]
                w.rectangle = PDRectangle(50f, 540f, 18f, 18f)
                w.page = page
                val yesStream = com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceStream(doc).apply {
                    bBox = PDRectangle(0f, 0f, 18f, 18f)
                    this.resources = PDResources()
                }
                val offStream = com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceStream(doc).apply {
                    bBox = PDRectangle(0f, 0f, 18f, 18f)
                    this.resources = PDResources()
                }
                val apDict = com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceDictionary()
                val nDict = COSDictionary().apply {
                    setItem(COSName.YES, yesStream)
                    setItem(COSName.OFF, offStream)
                }
                apDict.normalAppearance = com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceEntry(nDict)
                w.appearance = apDict
                w.cosObject.setName(COSName.AS, "Off")
                page.annotations.add(w)
            }
            acroForm.fields.add(agreeBox)

            // 5. ComboBox choice field
            val deptCombo = PDComboBox(acroForm).apply {
                partialName = "department"
                setOptions(listOf("Physics", "Computer Science", "Linguistics"))
                defaultAppearance = "/Helv 11 Tf 0 g"
                widgets[0].rectangle = PDRectangle(50f, 500f, 200f, 24f)
                widgets[0].page = page
                page.annotations.add(widgets[0])
            }
            acroForm.fields.add(deptCombo)

            // 6. Radio button group (with real PDAppearanceStream entries so flatten works too)
            val radio = PDRadioButton(acroForm).apply {
                partialName = "review_mode"
                exportValues = listOf("Blind", "Open")
                fun radioWidget(x: Float, onKey: String): PDAnnotationWidget = PDAnnotationWidget().apply {
                    rectangle = PDRectangle(x, 460f, 16f, 16f)
                    this.page = page
                    val onStream = com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceStream(doc).apply {
                        bBox = PDRectangle(0f, 0f, 16f, 16f)
                        this.resources = PDResources()
                    }
                    val offStream = com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceStream(doc).apply {
                        bBox = PDRectangle(0f, 0f, 16f, 16f)
                        this.resources = PDResources()
                    }
                    val nDict = COSDictionary().apply {
                        setItem(COSName.getPDFName(onKey), onStream)
                        setItem(COSName.OFF, offStream)
                    }
                    appearance = com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceDictionary().apply {
                        normalAppearance = com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceEntry(nDict)
                    }
                    cosObject.setName(COSName.AS, "Off")
                }
                val w1 = radioWidget(50f, "Blind")
                val w2 = radioWidget(90f, "Open")
                widgets = listOf(w1, w2)
                page.annotations.addAll(listOf(w1, w2))
            }
            acroForm.fields.add(radio)

            if (includeJavaScript) {
                val jsAction = COSDictionary().apply {
                    setName(COSName.S, "JavaScript")
                    setString(COSName.JS, "app.alert('untrusted');")
                }
                doc.documentCatalog.cosObject.setItem(COSName.OPEN_ACTION, jsAction)
            }

            doc.save(file)
        }
        return file
    }

    fun createXfaPdf(file: File): File {
        PDDocument().use { doc ->
            val page = PDPage(PDRectangle.A4)
            doc.addPage(page)
            val acroForm = PDAcroForm(doc)
            val xfaStream = doc.document.createCOSStream()
            xfaStream.createOutputStream().use { out ->
                out.write("<xdp:xdp xmlns:xdp=\"http://ns.adobe.com/xdp/\"></xdp:xdp>".toByteArray())
            }
            acroForm.xfa = PDXFAResource(xfaStream)
            doc.documentCatalog.acroForm = acroForm
            doc.save(file)
        }
        return file
    }

    fun createSignedMetadataPdf(file: File): File {
        PDDocument().use { doc ->
            val page = PDPage(PDRectangle.A4)
            doc.addPage(page)
            val sig = PDSignature().apply {
                setFilter(PDSignature.FILTER_ADOBE_PPKLITE)
                setSubFilter(PDSignature.SUBFILTER_ADBE_PKCS7_DETACHED)
                name = "Dr. Ada Lovelace"
                reason = "Peer Review Sign-off"
                location = "Istanbul"
                signDate = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
                setByteRange(intArrayOf(0, 100, 200, 300))
            }
            val sigField = com.tom_roush.pdfbox.pdmodel.interactive.form.PDSignatureField(PDAcroForm(doc).also {
                doc.documentCatalog.acroForm = it
            }).apply {
                partialName = "AuthorSignature"
                cosObject.setItem(COSName.V, sig.cosObject)
            }
            doc.documentCatalog.acroForm.fields.add(sigField)
            doc.save(file)
        }
        return file
    }

    fun createEncryptedRestrictedPdf(
        file: File,
        userPassword: String = "readpass",
        ownerPassword: String = "ownerpass",
        allowModify: Boolean = false,
    ): File {
        PDDocument().use { doc ->
            val page = PDPage(PDRectangle.A4)
            doc.addPage(page)
            PDPageContentStream(doc, page).use { cs ->
                cs.beginText()
                cs.setFont(PDType1Font.HELVETICA, 12f)
                cs.newLineAtOffset(50f, 750f)
                cs.showText("Protected document content")
                cs.endText()
            }
            val ap = AccessPermission().apply {
                setCanModify(allowModify)
                setCanModifyAnnotations(allowModify)
                setCanFillInForm(allowModify)
                setCanAssembleDocument(allowModify)
            }
            val policy = StandardProtectionPolicy(ownerPassword, userPassword, ap).apply {
                encryptionKeyLength = 128
            }
            doc.protect(policy)
            doc.save(file)
        }
        return file
    }

    fun createThirdPartyAnnotatedPdf(file: File): File {
        PDDocument().use { doc ->
            val page = PDPage(PDRectangle.A4)
            doc.addPage(page)
            val highlight = PDAnnotationTextMarkup(PDAnnotationTextMarkup.SUB_TYPE_HIGHLIGHT).apply {
                rectangle = PDRectangle(72f, 700f, 180f, 16f)
                quadPoints = floatArrayOf(72f, 716f, 252f, 716f, 72f, 700f, 252f, 700f)
                contents = "Acrobat highlighted sentence"
                titlePopup = "Reviewer A"
                annotationName = "acrobat-hl-1"
            }
            val sticky = PDAnnotationText().apply {
                rectangle = PDRectangle(300f, 680f, 24f, 24f)
                contents = "Foxit margin comment"
                titlePopup = "Reviewer B"
                annotationName = "foxit-note-2"
            }
            // Unsupported/unknown annotation subtype (/Sound) that MUST be preserved untouched!
            val soundDict = COSDictionary().apply {
                setName(COSName.TYPE, COSName.ANNOT.name)
                setName(COSName.SUBTYPE, "Sound")
                setString(COSName.NM, "external-sound-99")
                setItem(
                    COSName.RECT,
                    COSArray().apply {
                        add(com.tom_roush.pdfbox.cos.COSFloat(40f))
                        add(com.tom_roush.pdfbox.cos.COSFloat(40f))
                        add(com.tom_roush.pdfbox.cos.COSFloat(80f))
                        add(com.tom_roush.pdfbox.cos.COSFloat(80f))
                    },
                )
            }
            page.annotations.add(highlight)
            page.annotations.add(sticky)
            page.annotations.add(com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotation.createAnnotation(soundDict))
            doc.save(file)
        }
        return file
    }
}
