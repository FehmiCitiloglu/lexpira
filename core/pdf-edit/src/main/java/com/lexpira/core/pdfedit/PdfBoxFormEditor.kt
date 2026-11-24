package com.lexpira.core.pdfedit

import android.content.Context
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.document.PageRect
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDCheckBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDComboBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDListBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDPushButton
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDRadioButton
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDSignatureField
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTerminalField
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * AcroForm inspection, filling, appearance-stream refresh, and explicit opt-in flattening
 * backed by `PDFBox-Android 2.0.27.0`.
 *
 * Safety & honesty rules:
 * - Never flattens forms by default (flattening requires explicit user opt-in on export).
 * - Detects XFA dynamic forms and classifies them as [FormCompatibilityStatus.XFA_UNSUPPORTED].
 * - Detects embedded PDF JavaScript actions and warns clearly; NEVER executes embedded JS.
 * - Respects read-only flags, required-field validation reporting, and document permissions.
 */
@Singleton
class PdfBoxFormEditor @Inject constructor(
    @ApplicationContext private val context: Context?,
    private val signatureInspector: PdfBoxSignatureInspector,
) : PdfFormEditor {

    private val scratchDir: File? get() = context?.cacheDir?.let { File(it, "pdfbox-scratch") }

    override suspend fun inspectForms(
        sourceFile: File,
        password: String?,
    ): AppResult<PdfFormInspection> = withContext(Dispatchers.IO) {
        PdfBoxBootstrap.ensureInitialized(context)
        runCatching {
            PdfBoxBootstrap.loadDocument(sourceFile, password, scratchDir).use { doc ->
                val acroForm = doc.documentCatalog?.acroForm
                val hasJs = signatureInspector.detectEmbeddedJavaScript(doc)
                if (acroForm == null) {
                    return@withContext AppResult.Ok(
                        PdfFormInspection(
                            compatibility = FormCompatibilityStatus.NO_FORMS,
                            hasXfa = false,
                            hasEmbeddedJavaScript = hasJs,
                            fields = emptyList(),
                            warnings = if (hasJs) listOf("Embedded PDF JavaScript detected and ignored.") else emptyList(),
                        ),
                    )
                }

                val hasXfa = acroForm.hasXFA()
                val warnings = mutableListOf<String>()
                if (hasXfa) {
                    warnings += "This PDF uses XFA (XML Forms Architecture). XFA dynamic forms are not supported for editing; fields are shown read-only if inspectable."
                }
                if (hasJs) {
                    warnings += "This form contains embedded PDF JavaScript validation/calculation scripts. Lexpira does not execute PDF JavaScript."
                }

                val pageObjectToIndex = HashMap<com.tom_roush.pdfbox.cos.COSDictionary, Int>()
                for (i in 0 until doc.numberOfPages) {
                    pageObjectToIndex[doc.getPage(i).cosObject] = i
                }

                val widgetsOut = ArrayList<PdfFormFieldWidget>()
                for (field in acroForm.fieldTree) {
                    if (field !is PDTerminalField) continue
                    val fqn = field.fullyQualifiedName ?: continue
                    val fieldType = when (field) {
                        is PDTextField -> if (field.isMultiline) PdfFormFieldType.MULTILINE_TEXT else PdfFormFieldType.TEXT
                        is PDCheckBox -> PdfFormFieldType.CHECKBOX
                        is PDRadioButton -> PdfFormFieldType.RADIO
                        is PDComboBox -> PdfFormFieldType.COMBOBOX
                        is PDListBox -> PdfFormFieldType.LISTBOX
                        is PDSignatureField -> PdfFormFieldType.SIGNATURE
                        is PDPushButton -> PdfFormFieldType.PUSHBUTTON
                        else -> PdfFormFieldType.UNSUPPORTED
                    }
                    val options = when (field) {
                        is PDComboBox -> field.optionsDisplayValues.ifEmpty { field.options }
                        is PDListBox -> field.optionsDisplayValues.ifEmpty { field.options }
                        is PDRadioButton -> field.onValues.toList()
                        else -> emptyList()
                    }
                    val selectedOpts = when (field) {
                        is PDComboBox -> field.value
                        is PDListBox -> field.value
                        is PDRadioButton -> listOfNotNull(field.value?.takeIf { it != "Off" })
                        else -> emptyList()
                    }
                    val currentValue = when (field) {
                        is PDCheckBox -> if (field.isChecked) field.onValue else "Off"
                        is PDRadioButton -> field.value.orEmpty()
                        is PDComboBox -> field.value.firstOrNull().orEmpty()
                        is PDListBox -> field.value.joinToString(", ")
                        else -> field.valueAsString.orEmpty()
                    }
                    val checked = (field as? PDCheckBox)?.isChecked == true
                    val maxLen = (field as? PDTextField)?.maxLen?.takeIf { it > 0 }
                    val readOnly = field.isReadOnly || hasXfa

                    val widgets = field.widgets
                    if (widgets.isEmpty()) {
                        widgetsOut += PdfFormFieldWidget(
                            fieldName = field.partialName ?: fqn,
                            fullyQualifiedName = fqn,
                            alternateLabel = field.alternateFieldName?.takeIf { it.isNotBlank() },
                            type = fieldType,
                            pageIndex = 0,
                            rect = PageRect(0f, 0f, 0f, 0f),
                            currentValue = currentValue,
                            isChecked = checked,
                            options = options,
                            selectedOptions = selectedOpts,
                            isRequired = field.isRequired,
                            isReadOnly = readOnly,
                            maxLength = maxLen,
                        )
                    } else if (field is PDRadioButton) {
                        val firstW = widgets.first()
                        val pageIdx = firstW.page?.cosObject?.let { pageObjectToIndex[it] } ?: 0
                        val page = doc.getPage(pageIdx.coerceIn(0, (doc.numberOfPages - 1).coerceAtLeast(0)))
                        val box = PdfCoordinateTransform.boxInfoFor(page)
                        val rects = widgets.mapNotNull { it.rectangle?.let { r -> PdfCoordinateTransform.pdfToVisualRect(box, r) } }
                        val unionRect = if (rects.isNotEmpty()) {
                            PageRect(
                                left = rects.minOf { it.left },
                                top = rects.minOf { it.top },
                                right = rects.maxOf { it.right },
                                bottom = rects.maxOf { it.bottom },
                            )
                        } else {
                            PageRect(0f, 0f, 0f, 0f)
                        }
                        widgetsOut += PdfFormFieldWidget(
                            fieldName = field.partialName ?: fqn,
                            fullyQualifiedName = fqn,
                            alternateLabel = field.alternateFieldName?.takeIf { it.isNotBlank() },
                            type = fieldType,
                            pageIndex = pageIdx,
                            rect = unionRect,
                            currentValue = currentValue,
                            isChecked = checked,
                            options = options,
                            selectedOptions = selectedOpts,
                            isRequired = field.isRequired,
                            isReadOnly = readOnly,
                            maxLength = maxLen,
                        )
                    } else {
                        for (w in widgets) {
                            val pageIdx = w.page?.cosObject?.let { pageObjectToIndex[it] } ?: 0
                            val page = doc.getPage(pageIdx.coerceIn(0, (doc.numberOfPages - 1).coerceAtLeast(0)))
                            val box = PdfCoordinateTransform.boxInfoFor(page)
                            val visualRect = w.rectangle?.let { PdfCoordinateTransform.pdfToVisualRect(box, it) }
                                ?: PageRect(0f, 0f, 0f, 0f)
                            widgetsOut += PdfFormFieldWidget(
                                fieldName = field.partialName ?: fqn,
                                fullyQualifiedName = fqn,
                                alternateLabel = field.alternateFieldName?.takeIf { it.isNotBlank() },
                                type = fieldType,
                                pageIndex = pageIdx,
                                rect = visualRect,
                                currentValue = currentValue,
                                isChecked = checked,
                                options = options,
                                selectedOptions = selectedOpts,
                                isRequired = field.isRequired,
                                isReadOnly = readOnly,
                                maxLength = maxLen,
                            )
                        }
                    }
                }

                val compatibility = when {
                    hasXfa -> FormCompatibilityStatus.XFA_UNSUPPORTED
                    widgetsOut.isEmpty() -> FormCompatibilityStatus.NO_FORMS
                    hasJs -> FormCompatibilityStatus.ACROFORM_WITH_JS_IGNORED
                    else -> FormCompatibilityStatus.ACROFORM_SUPPORTED
                }

                AppResult.Ok(
                    PdfFormInspection(
                        compatibility = compatibility,
                        hasXfa = hasXfa,
                        hasEmbeddedJavaScript = hasJs,
                        fields = widgetsOut,
                        warnings = warnings,
                    ),
                )
            }
        }.getOrElse { err ->
            AppResult.Err(AppError.DocumentCorrupted("Failed to inspect AcroForm fields: ${err.message}"))
        }
    }

    override suspend fun applyFormUpdates(
        sourceFile: File,
        outputFile: File,
        updates: List<PdfFormFieldUpdate>,
        flatten: Boolean,
        password: String?,
    ): AppResult<PdfFormSaveReport> = withContext(Dispatchers.IO) {
        PdfBoxBootstrap.ensureInitialized(context)
        if (runCatching { sourceFile.canonicalPath == outputFile.canonicalPath }.getOrDefault(false)) {
            return@withContext AppResult.Err(AppError.Storage("Form save must never overwrite source PDF directly"))
        }
        runCatching {
            PdfBoxBootstrap.loadDocument(sourceFile, password, scratchDir).use { doc ->
                if (doc.isEncrypted) {
                    val ap = doc.currentAccessPermission
                    if (ap != null && !ap.canFillInForm() && !ap.canModify()) {
                        return@withContext AppResult.Err(
                            AppError.DocumentProtected("Document permissions do not allow filling form fields."),
                        )
                    }
                }
                val acroForm = doc.documentCatalog?.acroForm
                    ?: return@withContext AppResult.Err(AppError.Storage("Document does not contain an AcroForm"))
                if (acroForm.hasXFA()) {
                    return@withContext AppResult.Err(
                        AppError.Storage("XFA dynamic forms are unsupported and cannot be modified safely."),
                    )
                }

                val skippedReadOnly = mutableListOf<String>()
                val warnings = mutableListOf<String>()
                var updatedCount = 0

                // Ensure default resources exist so PDFBox can construct widget appearance streams.
                if (acroForm.defaultResources == null) {
                    acroForm.defaultResources = com.tom_roush.pdfbox.pdmodel.PDResources()
                }
                if (acroForm.defaultAppearance.isNullOrBlank()) {
                    acroForm.defaultAppearance = "/Helv 11 Tf 0 g"
                }

                for (upd in updates) {
                    val field = acroForm.getField(upd.fullyQualifiedName)
                    if (field == null) {
                        warnings += "Form field '${upd.fullyQualifiedName}' not found"
                        continue
                    }
                    if (field.isReadOnly) {
                        skippedReadOnly += upd.fullyQualifiedName
                        continue
                    }
                    when (field) {
                        is PDTextField -> {
                            val raw = upd.textValue.orEmpty()
                            val clamped = if (field.maxLen > 0) raw.take(field.maxLen) else raw
                            val resolved = PdfBoxBootstrap.resolveFont(doc, context, PdfFontChoice.UNICODE_SANS, clamped)
                            if (resolved.isEmbeddedUnicode) {
                                val fontAlias = acroForm.defaultResources.add(resolved.font)
                                val sizePt = extractFontSize(field.defaultAppearance) ?: 11f
                                field.defaultAppearance = "/${fontAlias.name} $sizePt Tf 0 g"
                            }
                            field.value = resolved.safeText
                            if (resolved.substituted && resolved.substitutionNote != null) {
                                warnings += "${upd.fullyQualifiedName}: ${resolved.substitutionNote}"
                            }
                            updatedCount++
                        }

                        is PDCheckBox -> {
                            val onVal = runCatching { field.onValue }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Yes"
                            val shouldCheck = upd.checked
                                ?: (upd.textValue?.equals("true", ignoreCase = true) == true ||
                                    upd.textValue?.equals("yes", ignoreCase = true) == true ||
                                    upd.textValue == onVal)
                            runCatching {
                                if (shouldCheck) field.check() else field.unCheck()
                            }.onFailure {
                                val stateName = if (shouldCheck) onVal else "Off"
                                field.cosObject.setName(COSName.V, stateName)
                                field.widgets.forEach { it.cosObject.setName(COSName.AS, stateName) }
                            }
                            updatedCount++
                        }

                        is PDRadioButton -> {
                            val target = upd.textValue ?: upd.selectedOptions?.firstOrNull()
                            val stateName = if (target.isNullOrBlank() || target == "Off") "Off" else target
                            runCatching {
                                field.setValue(stateName)
                            }.onFailure {
                                field.cosObject.setName(COSName.V, stateName)
                                field.widgets.forEach { w ->
                                    val apN = w.appearance?.normalAppearance?.subDictionary
                                    val match = if (apN != null && apN.containsKey(COSName.getPDFName(stateName))) stateName else "Off"
                                    w.cosObject.setName(COSName.AS, match)
                                }
                            }
                            updatedCount++
                        }

                        is PDComboBox -> {
                            val opts = upd.selectedOptions?.takeIf { it.isNotEmpty() }
                                ?: listOfNotNull(upd.textValue?.takeIf { it.isNotEmpty() })
                            when {
                                opts.isEmpty() -> field.setValue("")
                                field.isMultiSelect -> field.setValue(opts)
                                else -> field.setValue(opts.first())
                            }
                            updatedCount++
                        }

                        is PDListBox -> {
                            val opts = upd.selectedOptions ?: listOfNotNull(upd.textValue?.takeIf { it.isNotEmpty() })
                            when {
                                opts.isEmpty() -> field.setValue("")
                                field.isMultiSelect -> field.setValue(opts)
                                else -> field.setValue(opts.first())
                            }
                            updatedCount++
                        }

                        is PDSignatureField -> {
                            warnings += "Cryptographic signature field '${upd.fullyQualifiedName}' is read-only."
                            skippedReadOnly += upd.fullyQualifiedName
                        }

                        else -> {
                            warnings += "Field '${upd.fullyQualifiedName}' has an unsupported AcroForm type."
                        }
                    }
                }

                // Collect any required fields that remain empty so the UI can warn the user clearly.
                val missingRequired = mutableListOf<String>()
                for (field in acroForm.fieldTree) {
                    if (field is PDTerminalField && field.isRequired) {
                        val v = field.valueAsString
                        if (v.isNullOrBlank() || v == "Off") {
                            missingRequired += field.fullyQualifiedName
                        }
                    }
                }

                // Refresh appearance streams explicitly so Acrobat/Foxit/Chrome render updated values.
                val appearancesRefreshed = runCatching {
                    acroForm.needAppearances = false
                    acroForm.refreshAppearances()
                    true
                }.getOrElse {
                    acroForm.needAppearances = true
                    warnings += "Appearance stream refresh fell back to NeedAppearances flag: ${it.message}"
                    false
                }

                var actuallyFlattened = false
                if (flatten) {
                    runCatching {
                        acroForm.flatten()
                        actuallyFlattened = true
                    }.onFailure { err ->
                        warnings += "Could not flatten form fields: ${err.message}"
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
                    PdfFormSaveReport(
                        updatedFieldCount = updatedCount,
                        skippedReadOnlyFields = skippedReadOnly,
                        missingRequiredFields = missingRequired,
                        flattened = actuallyFlattened,
                        appearancesRefreshed = appearancesRefreshed,
                        warnings = warnings,
                    ),
                )
            }
        }.getOrElse { err ->
            AppResult.Err(AppError.Storage("Failed to save AcroForm updates: ${err.message}", err))
        }
    }

    private fun extractFontSize(da: String?): Float? {
        if (da.isNullOrBlank()) return null
        return Regex("""(\d+(?:\.\d+)?)\s+Tf""").find(da)?.groupValues?.getOrNull(1)?.toFloatOrNull()
    }
}
