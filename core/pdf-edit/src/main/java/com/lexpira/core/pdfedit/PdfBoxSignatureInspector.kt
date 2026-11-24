package com.lexpira.core.pdfedit

import android.content.Context
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDSignatureField
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Inspects PDF encryption, access permissions, cryptographic digital signatures,
 * XFA form declarations, and embedded JavaScript actions without ever executing scripts
 * or bypassing owner restrictions.
 */
@Singleton
class PdfBoxSignatureInspector @Inject constructor(
    @ApplicationContext private val context: Context?,
) : PdfSignatureInspector {

    override suspend fun inspect(pdfFile: File, password: String?): AppResult<PdfSecurityInspection> =
        withContext(Dispatchers.IO) {
            PdfBoxBootstrap.ensureInitialized(context)
            if (!pdfFile.exists() || !pdfFile.isFile) {
                return@withContext AppResult.Err(AppError.NotFound("PDF file not found"))
            }
            if (pdfFile.length() > PdfBoxBootstrap.MAX_PDF_BYTES) {
                return@withContext AppResult.Err(AppError.Storage("PDF exceeds maximum safe inspection size"))
            }
            val tempDir = context?.cacheDir?.let { File(it, "pdfbox-scratch") }
            try {
                PdfBoxBootstrap.loadDocument(pdfFile, password, tempDir).use { doc ->
                    AppResult.Ok(inspectLoadedDocument(doc, pdfFile.length()))
                }
            } catch (_: InvalidPasswordException) {
                AppResult.Ok(
                    PdfSecurityInspection(
                        accessState = PdfAccessState.PASSWORD_REQUIRED,
                        isEncrypted = true,
                        permissions = PdfPermissionsSummary(
                            canModifyDocument = false,
                            canModifyAnnotations = false,
                            canFillForms = false,
                            canAssembleDocument = false,
                            canExtractText = false,
                            canPrint = false,
                        ),
                        digitalSignatures = emptyList(),
                        hasEmbeddedJavaScript = false,
                        hasXfaForms = false,
                        warnings = listOf("Document requires a password before it can be inspected or edited."),
                    ),
                )
            } catch (e: Exception) {
                val msg = e.message.orEmpty()
                if (msg.contains("crypt", ignoreCase = true) || msg.contains("algorithm", ignoreCase = true) ||
                    msg.contains("security handler", ignoreCase = true)
                ) {
                    AppResult.Ok(
                        PdfSecurityInspection(
                            accessState = PdfAccessState.UNSUPPORTED_ENCRYPTION,
                            isEncrypted = true,
                            permissions = PdfPermissionsSummary(false, false, false, false, false, false),
                            digitalSignatures = emptyList(),
                            hasEmbeddedJavaScript = false,
                            hasXfaForms = false,
                            warnings = listOf("This PDF uses an unsupported encryption algorithm and cannot be edited."),
                        ),
                    )
                } else {
                    AppResult.Err(AppError.DocumentCorrupted("Could not inspect PDF security metadata: ${e.message}"))
                }
            }
        }

    internal fun inspectLoadedDocument(doc: PDDocument, fileLengthBytes: Long): PdfSecurityInspection {
        val encrypted = doc.isEncrypted
        val ap = doc.currentAccessPermission
        val permissions = PdfPermissionsSummary(
            canModifyDocument = ap?.canModify() ?: true,
            canModifyAnnotations = ap?.canModifyAnnotations() ?: true,
            canFillForms = ap?.canFillInForm() ?: true,
            canAssembleDocument = ap?.canAssembleDocument() ?: true,
            canExtractText = ap?.canExtractContent() ?: true,
            canPrint = ap?.canPrint() ?: true,
        )

        val accessState = when {
            !encrypted -> PdfAccessState.UNPROTECTED
            !permissions.canModifyDocument && !permissions.canModifyAnnotations &&
                !permissions.canFillForms && !permissions.canAssembleDocument ->
                PdfAccessState.EDITING_NOT_ALLOWED
            else -> PdfAccessState.OPENED_WITH_PERMISSIONS
        }

        val signatures = extractDigitalSignatures(doc, fileLengthBytes)
        val hasXfa = doc.documentCatalog?.acroForm?.hasXFA() == true
        val hasJs = detectEmbeddedJavaScript(doc)

        val warnings = mutableListOf<String>()
        if (accessState == PdfAccessState.EDITING_NOT_ALLOWED) {
            warnings += "Owner permissions restrict modifications on this PDF. Lexpira will not bypass document restrictions."
        }
        if (signatures.isNotEmpty()) {
            warnings += "This PDF contains ${signatures.size} cryptographic digital signature(s). Modifying or saving changes may invalidate signature validity; read-only viewing or exporting a separate copy is recommended."
        }
        if (hasXfa) {
            warnings += "This PDF contains XFA dynamic forms, which are unsupported for editing."
        }
        if (hasJs) {
            warnings += "This PDF declares embedded JavaScript actions. Lexpira never executes PDF JavaScript."
        }

        return PdfSecurityInspection(
            accessState = accessState,
            isEncrypted = encrypted,
            permissions = permissions,
            digitalSignatures = signatures,
            hasEmbeddedJavaScript = hasJs,
            hasXfaForms = hasXfa,
            warnings = warnings,
        )
    }

    private fun extractDigitalSignatures(doc: PDDocument, fileLengthBytes: Long): List<PdfDigitalSignatureInfo> {
        val result = ArrayList<PdfDigitalSignatureInfo>()
        val seenDicts = HashSet<COSDictionary>()

        val acroForm = doc.documentCatalog?.acroForm
        if (acroForm != null) {
            for (field in acroForm.fieldTree) {
                if (field is PDSignatureField) {
                    val sig = field.signature
                    if (sig != null && seenDicts.add(sig.cosObject)) {
                        val range = sig.byteRange
                        val coversWhole = range != null && range.size >= 4 &&
                            (range[2].toLong() + range[3].toLong()) >= (fileLengthBytes - 64L).coerceAtLeast(0L)
                        result += PdfDigitalSignatureInfo(
                            fieldName = field.fullyQualifiedName ?: "Signature",
                            signerName = sig.name?.takeIf { it.isNotBlank() },
                            reason = sig.reason?.takeIf { it.isNotBlank() },
                            location = sig.location?.takeIf { it.isNotBlank() },
                            signDateMillis = sig.signDate?.timeInMillis,
                            subFilter = sig.subFilter?.takeIf { it.isNotBlank() },
                            coversWholeDocument = coversWhole,
                        )
                    }
                }
            }
        }

        // Also scan document-level signature dictionaries not wired through AcroForm fieldTree.
        for ((idx, sig) in doc.signatureDictionaries.withIndex()) {
            if (seenDicts.add(sig.cosObject)) {
                val range = sig.byteRange
                val coversWhole = range != null && range.size >= 4 &&
                    (range[2].toLong() + range[3].toLong()) >= (fileLengthBytes - 64L).coerceAtLeast(0L)
                result += PdfDigitalSignatureInfo(
                    fieldName = "Signature-${idx + 1}",
                    signerName = sig.name?.takeIf { it.isNotBlank() },
                    reason = sig.reason?.takeIf { it.isNotBlank() },
                    location = sig.location?.takeIf { it.isNotBlank() },
                    signDateMillis = sig.signDate?.timeInMillis,
                    subFilter = sig.subFilter?.takeIf { it.isNotBlank() },
                    coversWholeDocument = coversWhole,
                )
            }
        }
        return result
    }

    internal fun detectEmbeddedJavaScript(doc: PDDocument): Boolean {
        val catalogDict = doc.documentCatalog?.cosObject ?: return false
        val names = catalogDict.getDictionaryObject(COSName.NAMES) as? COSDictionary
        if (names?.containsKey(COSName.JAVA_SCRIPT) == true) return true
        if (containsJavaScriptAction(catalogDict.getDictionaryObject(COSName.OPEN_ACTION))) return true
        if (containsJavaScriptAction(catalogDict.getDictionaryObject(COSName.AA))) return true

        val acroForm = doc.documentCatalog?.acroForm
        if (acroForm != null) {
            for (field in acroForm.fieldTree) {
                val fd = field.cosObject
                if (containsJavaScriptAction(fd.getDictionaryObject(COSName.AA))) return true
                if (containsJavaScriptAction(fd.getDictionaryObject(COSName.A))) return true
                for (widget in field.widgets) {
                    val wd = widget.cosObject
                    if (containsJavaScriptAction(wd.getDictionaryObject(COSName.AA))) return true
                    if (containsJavaScriptAction(wd.getDictionaryObject(COSName.A))) return true
                }
            }
        }

        val pageLimit = minOf(doc.numberOfPages, 200)
        for (i in 0 until pageLimit) {
            val page = doc.getPage(i)
            if (containsJavaScriptAction(page.cosObject.getDictionaryObject(COSName.AA))) return true
            for (ann in page.annotations) {
                if (containsJavaScriptAction(ann.cosObject.getDictionaryObject(COSName.A))) return true
                if (containsJavaScriptAction(ann.cosObject.getDictionaryObject(COSName.AA))) return true
            }
        }
        return false
    }

    private fun containsJavaScriptAction(base: COSBase?, depth: Int = 0): Boolean {
        if (base == null || depth > 4) return false
        return when (base) {
            is COSDictionary -> {
                val s = base.getNameAsString(COSName.S)
                if (s == "JavaScript" || base.containsKey(COSName.JS) || base.containsKey(COSName.JAVA_SCRIPT)) {
                    true
                } else {
                    base.values.any { child ->
                        child is COSDictionary && containsJavaScriptAction(child, depth + 1)
                    }
                }
            }
            is COSArray -> (0 until base.size()).any { containsJavaScriptAction(base.getObject(it), depth + 1) }
            else -> false
        }
    }
}
