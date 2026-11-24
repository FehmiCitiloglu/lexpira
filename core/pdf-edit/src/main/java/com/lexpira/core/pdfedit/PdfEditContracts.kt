package com.lexpira.core.pdfedit

import android.net.Uri
import com.lexpira.core.common.AppResult
import com.lexpira.core.document.PageRect
import com.lexpira.core.document.PageSize
import com.lexpira.core.ink.InkStroke
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.io.File

/**
 * Core PDF Editing abstractions (Phase 7 / Master Prompt Phase 6).
 *
 * Strictly separated from [com.lexpira.core.document.DocumentEngine] (reading/rendering):
 * rendering caches never mix with mutation sessions or working revisions.
 */

// ---- Document Revisions & Stable Page Identity ---------------------------------

enum class RevisionState {
    ORIGINAL,
    WORKING,
    SAVED_WORKING,
    EXPORTED,
    RECOVERED,
    DISCARDED,
}

@Serializable
data class DocumentPageIdentity(
    val documentId: String,
    val revisionId: String,
    val stablePageId: String,
    val currentPageIndex: Int,
    val sourcePageId: String? = null,
    val sourceDocumentId: String? = null,
    val pageFingerprint: String = "",
    val rotationDegrees: Int = 0,
    val deleted: Boolean = false,
)

@Serializable
data class PageIdentityTransition(
    val stablePageId: String,
    val previousPageIndex: Int?,
    val newPageIndex: Int?,
    val action: String, // KEPT | MOVED | ROTATED | DUPLICATED | INSERTED | IMPORTED | DELETED
    val sourceDocumentId: String? = null,
    val sourcePageId: String? = null,
)

data class DocumentRevision(
    val id: String,
    val documentId: String,
    val parentRevisionId: String?,
    val revisionNumber: Int,
    val sourceFingerprint: String,
    val outputFingerprint: String?,
    val createdAt: Long,
    val operationSummary: String,
    val pageIdentities: List<DocumentPageIdentity>,
    val workingFile: File?,
    val exportLocation: String?,
    val revisionState: RevisionState,
)

// ---- Editing Session & Typed Operation Model -----------------------------------

enum class EditSessionState {
    ACTIVE,
    INTERRUPTED,
    COMMITTED,
    DISCARDED,
}

enum class OperationStatus {
    PENDING,
    APPLIED,
    UNDONE,
    FAILED,
}

@Serializable
sealed interface PdfDocumentMutation {
    val operationId: String
    val targetRevisionId: String
    val targetStablePageId: String?

    @Serializable
    @SerialName("AddPage")
    data class AddPage(
        override val operationId: String,
        override val targetRevisionId: String,
        override val targetStablePageId: String? = null,
        val insertAtIndex: Int,
        val widthPoints: Float = 595f,
        val heightPoints: Float = 842f,
        val newStablePageId: String,
    ) : PdfDocumentMutation

    @Serializable
    @SerialName("DeletePage")
    data class DeletePage(
        override val operationId: String,
        override val targetRevisionId: String,
        override val targetStablePageId: String?,
        val pageIndices: List<Int>,
    ) : PdfDocumentMutation

    @Serializable
    @SerialName("DuplicatePage")
    data class DuplicatePage(
        override val operationId: String,
        override val targetRevisionId: String,
        override val targetStablePageId: String?,
        val sourcePageIndex: Int,
        val insertAtIndex: Int,
        val newStablePageId: String,
    ) : PdfDocumentMutation

    @Serializable
    @SerialName("MovePage")
    data class MovePage(
        override val operationId: String,
        override val targetRevisionId: String,
        override val targetStablePageId: String?,
        val fromIndex: Int,
        val toIndex: Int,
    ) : PdfDocumentMutation

    @Serializable
    @SerialName("RotatePage")
    data class RotatePage(
        override val operationId: String,
        override val targetRevisionId: String,
        override val targetStablePageId: String?,
        val pageIndices: List<Int>,
        /** Multiple of 90: -90, 90, 180, 270. */
        val deltaDegrees: Int,
    ) : PdfDocumentMutation

    @Serializable
    @SerialName("InsertImagePage")
    data class InsertImagePage(
        override val operationId: String,
        override val targetRevisionId: String,
        override val targetStablePageId: String? = null,
        val insertAtIndex: Int,
        val imageFilePath: String,
        val newStablePageId: String,
    ) : PdfDocumentMutation

    @Serializable
    @SerialName("InsertPagesFromDocument")
    data class InsertPagesFromDocument(
        override val operationId: String,
        override val targetRevisionId: String,
        override val targetStablePageId: String? = null,
        val sourceDocumentId: String?,
        val sourceFilePath: String,
        val sourcePageIndices: List<Int>,
        val insertAtIndex: Int,
        val newStablePageIds: List<String>,
        val sourcePassword: String? = null,
    ) : PdfDocumentMutation

    @Serializable
    @SerialName("MergeDocuments")
    data class MergeDocuments(
        override val operationId: String,
        override val targetRevisionId: String,
        override val targetStablePageId: String? = null,
        val sources: List<MergeSourceSpec>,
    ) : PdfDocumentMutation

    @Serializable
    @SerialName("SplitDocument")
    data class SplitDocument(
        override val operationId: String,
        override val targetRevisionId: String,
        override val targetStablePageId: String? = null,
        val ranges: List<List<Int>>,
    ) : PdfDocumentMutation

    @Serializable
    @SerialName("AddAnnotation")
    data class AddAnnotation(
        override val operationId: String,
        override val targetRevisionId: String,
        override val targetStablePageId: String?,
        val annotation: PdfStandardAnnotationSpec,
    ) : PdfDocumentMutation

    @Serializable
    @SerialName("UpdateAnnotation")
    data class UpdateAnnotation(
        override val operationId: String,
        override val targetRevisionId: String,
        override val targetStablePageId: String?,
        val annotation: PdfStandardAnnotationSpec,
    ) : PdfDocumentMutation

    @Serializable
    @SerialName("DeleteAnnotation")
    data class DeleteAnnotation(
        override val operationId: String,
        override val targetRevisionId: String,
        override val targetStablePageId: String?,
        val pageIndex: Int,
        val pdfAnnotationName: String,
    ) : PdfDocumentMutation

    @Serializable
    @SerialName("AddTextBox")
    data class AddTextBox(
        override val operationId: String,
        override val targetRevisionId: String,
        override val targetStablePageId: String?,
        val textBox: PdfTextBoxSpec,
    ) : PdfDocumentMutation

    @Serializable
    @SerialName("UpdateTextBox")
    data class UpdateTextBox(
        override val operationId: String,
        override val targetRevisionId: String,
        override val targetStablePageId: String?,
        val textBox: PdfTextBoxSpec,
    ) : PdfDocumentMutation

    @Serializable
    @SerialName("DeleteTextBox")
    data class DeleteTextBox(
        override val operationId: String,
        override val targetRevisionId: String,
        override val targetStablePageId: String?,
        val pageIndex: Int,
        val objectId: String,
    ) : PdfDocumentMutation

    @Serializable
    @SerialName("AddImageObject")
    data class AddImageObject(
        override val operationId: String,
        override val targetRevisionId: String,
        override val targetStablePageId: String?,
        val imageObject: PdfImageObjectSpec,
    ) : PdfDocumentMutation

    @Serializable
    @SerialName("UpdateImageObject")
    data class UpdateImageObject(
        override val operationId: String,
        override val targetRevisionId: String,
        override val targetStablePageId: String?,
        val imageObject: PdfImageObjectSpec,
    ) : PdfDocumentMutation

    @Serializable
    @SerialName("DeleteImageObject")
    data class DeleteImageObject(
        override val operationId: String,
        override val targetRevisionId: String,
        override val targetStablePageId: String?,
        val pageIndex: Int,
        val objectId: String,
    ) : PdfDocumentMutation

    @Serializable
    @SerialName("AddShapeObject")
    data class AddShapeObject(
        override val operationId: String,
        override val targetRevisionId: String,
        override val targetStablePageId: String?,
        val shapeObject: PdfShapeObjectSpec,
    ) : PdfDocumentMutation

    @Serializable
    @SerialName("UpdateShapeObject")
    data class UpdateShapeObject(
        override val operationId: String,
        override val targetRevisionId: String,
        override val targetStablePageId: String?,
        val shapeObject: PdfShapeObjectSpec,
    ) : PdfDocumentMutation

    @Serializable
    @SerialName("DeleteShapeObject")
    data class DeleteShapeObject(
        override val operationId: String,
        override val targetRevisionId: String,
        override val targetStablePageId: String?,
        val pageIndex: Int,
        val objectId: String,
    ) : PdfDocumentMutation

    @Serializable
    @SerialName("UpdateFormField")
    data class UpdateFormField(
        override val operationId: String,
        override val targetRevisionId: String,
        override val targetStablePageId: String? = null,
        val fieldName: String,
        val newValue: String,
        val selectedOptions: List<String> = emptyList(),
        val checked: Boolean? = null,
    ) : PdfDocumentMutation

    @Serializable
    @SerialName("InsertOcrTextLayer")
    data class InsertOcrTextLayer(
        override val operationId: String,
        override val targetRevisionId: String,
        override val targetStablePageId: String?,
        val pageIndex: Int,
        val languageTag: String,
        val forceOverwriteExistingText: Boolean = false,
    ) : PdfDocumentMutation
}

data class RecordedOperation(
    val mutation: PdfDocumentMutation,
    val sequenceNumber: Int,
    val status: OperationStatus,
    val resultRevisionId: String?,
    val errorMessage: String? = null,
    val createdAt: Long,
)

data class PdfEditSession(
    val sessionId: String,
    val sourceDocumentId: String,
    val sourceRevision: DocumentRevision,
    val workingRevision: DocumentRevision,
    val workingFile: File,
    val pendingOperations: List<RecordedOperation>,
    val undoneOperations: List<RecordedOperation>,
    val dirtyState: Boolean,
    val state: EditSessionState,
    val createdAt: Long,
    val updatedAt: Long,
) {
    val canUndo: Boolean get() = pendingOperations.any { it.status == OperationStatus.APPLIED || it.status == OperationStatus.PENDING }
    val canRedo: Boolean get() = undoneOperations.isNotEmpty()
}

// ---- Merge & Split Specs -------------------------------------------------------

@Serializable
data class MergeSourceSpec(
    val sourceDocumentId: String? = null,
    val displayName: String,
    val filePath: String,
    /** Null means all pages; non-null is 0-based ordered page indices. */
    val pageIndices: List<Int>? = null,
    val password: String? = null,
)

data class MergeCompatibilityReport(
    val sourceCount: Int,
    val totalOutputPages: Int,
    val hasMixedPageSizes: Boolean,
    val hasMixedOrientations: Boolean,
    val totalAnnotationsCount: Int,
    val hasOutlines: Boolean,
    val formFieldNameCollisions: List<String>,
    val signedSources: List<String>,
    val encryptedSources: List<String>,
    val unsupportedFeatures: List<String>,
)

data class MergeResult(
    val outputFile: File,
    val totalPages: Int,
    val report: MergeCompatibilityReport,
    val outputSha256: String,
    val validation: PdfValidationReport,
)

sealed interface SplitStrategy {
    data class ByRanges(val rangeSpecs: List<List<Int>>) : SplitStrategy
    data class SelectedPages(val pages: List<Int>) : SplitStrategy
    data class EveryNPages(val pagesPerSplit: Int) : SplitStrategy
}

data class SplitPreservationSummary(
    val totalSourcePages: Int,
    val outputPartCount: Int,
    val pagesPerPart: List<Int>,
    val preservedInPdf: List<String>,
    val staysInOriginalLexpiraDocument: List<String>,
)

data class SplitOutputPart(
    val partIndex: Int,
    val sourcePageIndices: List<Int>,
    val file: File,
    val sha256: String,
    val validation: PdfValidationReport,
)

// ---- Standard PDF Annotation Interoperability ----------------------------------

enum class AnnotationPortability {
    FULLY_PORTABLE,
    PARTIALLY_PORTABLE,
    LEXPIRA_ONLY,
}

enum class InkExportStrategy {
    /** Standard PDF `/Subtype /Ink` vector annotation with `/InkList` + `/AP` (editable in Acrobat/Foxit). */
    EDITABLE_PDF_INK,
    /** Rendered permanently into page content stream (explicit user opt-in only; non-editable as annotation). */
    FLATTENED_INK,
    /** Omit handwritten strokes. */
    NONE,
}

@Serializable
enum class PdfStandardAnnotationType {
    INK,
    HIGHLIGHT,
    UNDERLINE,
    STRIKEOUT,
    TEXT,
    FREETEXT,
    SQUARE,
    CIRCLE,
    LINE,
    UNKNOWN,
}

@Serializable
data class PdfPageRectDto(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    fun toPageRect(): PageRect = PageRect(left, top, right, bottom)

    companion object {
        fun from(r: PageRect): PdfPageRectDto = PdfPageRectDto(r.left, r.top, r.right, r.bottom)
    }
}

@Serializable
data class PdfPointDto(
    val x: Float,
    val y: Float,
)

@Serializable
data class PdfStandardAnnotationSpec(
    val codecVersion: Int = CODEC_VERSION,
    val lexpiraId: String,
    val pdfName: String = "lexpira:v$CODEC_VERSION:$lexpiraId",
    val type: PdfStandardAnnotationType,
    val pageIndex: Int,
    val rect: PdfPageRectDto,
    val quadRects: List<PdfPageRectDto> = emptyList(),
    val inkPaths: List<List<PdfPointDto>> = emptyList(),
    val strokeWidthPt: Float = 2f,
    val colorArgb: Long = 0xFFFFEB3B,
    val opacity: Float = 1f,
    val contents: String = "",
    val author: String = "Lexpira",
    val modifiedAtMillis: Long = 0L,
    val inReplyToPdfName: String? = null,
    val lineStart: PdfPointDto? = null,
    val lineEnd: PdfPointDto? = null,
    val fontSizePt: Float = 12f,
    val textAlignment: PdfTextAlignment = PdfTextAlignment.LEFT,
    val backgroundColorArgb: Long? = null,
    val borderColorArgb: Long? = null,
    val borderWidthPt: Float = 0f,
) {
    companion object {
        const val CODEC_VERSION = 1
    }
}

data class AnnotationExportWarning(
    val lexpiraId: String,
    val portability: AnnotationPortability,
    val message: String,
)

data class AnnotationExportReport(
    val exportedCount: Int,
    val editableInkCount: Int,
    val flattenedInkCount: Int,
    val preservedUnknownCount: Int,
    val portabilityBreakdown: Map<AnnotationPortability, Int>,
    val warnings: List<AnnotationExportWarning>,
)

data class ImportedPdfAnnotation(
    val pdfName: String?,
    val pdfFingerprint: String,
    val subtype: PdfStandardAnnotationType,
    val rawSubtypeName: String,
    val pageIndex: Int,
    val rect: PageRect,
    val quadRects: List<PageRect>,
    val inkPaths: List<List<PdfPointDto>>,
    val strokeWidthPt: Float,
    val colorArgb: Long,
    val opacity: Float,
    val contents: String,
    val author: String?,
    val modifiedDate: String?,
    val portability: AnnotationPortability,
    val supportedForLexpiraImport: Boolean,
)

data class ThirdPartyImportReport(
    val totalPdfAnnotationsFound: Int,
    val newlyImportedCount: Int,
    val deduplicatedSkippedCount: Int,
    val preservedUnsupportedCount: Int,
    val importedItems: List<ImportedPdfAnnotation>,
)

// ---- Text Boxes, User Images & Basic Shapes (`EDIT` Mode) ----------------------

@Serializable
enum class PdfTextAlignment { LEFT, CENTER, RIGHT }

@Serializable
enum class PdfFontChoice { HELVETICA, TIMES, COURIER, UNICODE_SANS }

@Serializable
data class PdfTextBoxSpec(
    val objectId: String,
    val pageIndex: Int,
    val rect: PdfPageRectDto,
    val text: String,
    val fontSizePt: Float = 13f,
    val fontChoice: PdfFontChoice = PdfFontChoice.UNICODE_SANS,
    val textColorArgb: Long = 0xFF111827,
    val alignment: PdfTextAlignment = PdfTextAlignment.LEFT,
    val backgroundColorArgb: Long? = 0xFFFFFDE7,
    val borderColorArgb: Long? = 0xFF94A3B8,
    val borderWidthPt: Float = 1f,
    val opacity: Float = 1f,
    val author: String = "Lexpira",
)

@Serializable
data class PdfImageObjectSpec(
    val objectId: String,
    val pageIndex: Int,
    val rect: PdfPageRectDto,
    val imageFilePath: String,
    val rotationDegrees: Int = 0,
    val preserveAspectRatio: Boolean = true,
    val opacity: Float = 1f,
)

@Serializable
enum class PdfBasicShapeKind { SQUARE, CIRCLE, LINE }

@Serializable
data class PdfShapeObjectSpec(
    val objectId: String,
    val pageIndex: Int,
    val kind: PdfBasicShapeKind,
    val rect: PdfPageRectDto,
    val strokeColorArgb: Long = 0xFF2563EB,
    val fillColorArgb: Long? = null,
    val strokeWidthPt: Float = 2f,
    val opacity: Float = 1f,
    val lineStart: PdfPointDto? = null,
    val lineEnd: PdfPointDto? = null,
)

data class ObjectMutationReport(
    val objectId: String,
    val fontSubstituted: Boolean = false,
    val fontNote: String? = null,
    val exifOrientationApplied: Int = 0,
)

// ---- AcroForm Models -----------------------------------------------------------

enum class PdfFormFieldType {
    TEXT,
    MULTILINE_TEXT,
    CHECKBOX,
    RADIO,
    COMBOBOX,
    LISTBOX,
    SIGNATURE,
    PUSHBUTTON,
    UNSUPPORTED,
}

enum class FormCompatibilityStatus {
    NO_FORMS,
    ACROFORM_SUPPORTED,
    ACROFORM_WITH_JS_IGNORED,
    XFA_UNSUPPORTED,
}

data class PdfFormFieldWidget(
    val fieldName: String,
    val fullyQualifiedName: String,
    val alternateLabel: String?,
    val type: PdfFormFieldType,
    val pageIndex: Int,
    val rect: PageRect,
    val currentValue: String,
    val isChecked: Boolean = false,
    val options: List<String> = emptyList(),
    val selectedOptions: List<String> = emptyList(),
    val isRequired: Boolean = false,
    val isReadOnly: Boolean = false,
    val maxLength: Int? = null,
)

data class PdfFormInspection(
    val compatibility: FormCompatibilityStatus,
    val hasXfa: Boolean,
    val hasEmbeddedJavaScript: Boolean,
    val fields: List<PdfFormFieldWidget>,
    val warnings: List<String>,
)

data class PdfFormFieldUpdate(
    val fullyQualifiedName: String,
    val textValue: String? = null,
    val checked: Boolean? = null,
    val selectedOptions: List<String>? = null,
)

data class PdfFormSaveReport(
    val updatedFieldCount: Int,
    val skippedReadOnlyFields: List<String>,
    val missingRequiredFields: List<String>,
    val flattened: Boolean,
    val appearancesRefreshed: Boolean,
    val warnings: List<String>,
)

// ---- OCR & Searchable Text Layer Models ----------------------------------------

@Serializable
enum class OcrReadingOrderMode {
    SINGLE_COLUMN,
    TWO_COLUMN,
}

@Serializable
data class OcrWordBox(
    val text: String,
    val rect: PdfPageRectDto,
    val confidence: Float? = null,
    val lineIndex: Int = 0,
    val blockIndex: Int = 0,
)

@Serializable
data class OcrPageLayerInput(
    val pageIndex: Int,
    val languageTag: String,
    val readingOrderMode: OcrReadingOrderMode,
    val words: List<OcrWordBox>,
    val fullText: String,
    val forceEvenIfEmbeddedTextExists: Boolean = false,
)

data class OcrLayerWriteReport(
    val pagesProcessed: Int,
    val pagesWritten: Int,
    val pagesSkippedExistingText: Int,
    val wordsWritten: Int,
    val fontEmbeddedUnicode: Boolean,
    val warnings: List<String>,
)

// ---- Security, Permissions, Digital Signatures & Validation --------------------

enum class PdfAccessState {
    UNPROTECTED,
    PASSWORD_REQUIRED,
    OPENED_WITH_PERMISSIONS,
    EDITING_NOT_ALLOWED,
    UNSUPPORTED_ENCRYPTION,
}

data class PdfPermissionsSummary(
    val canModifyDocument: Boolean,
    val canModifyAnnotations: Boolean,
    val canFillForms: Boolean,
    val canAssembleDocument: Boolean,
    val canExtractText: Boolean,
    val canPrint: Boolean,
)

data class PdfDigitalSignatureInfo(
    val fieldName: String,
    val signerName: String?,
    val reason: String?,
    val location: String?,
    val signDateMillis: Long?,
    val subFilter: String?,
    val coversWholeDocument: Boolean,
)

data class PdfSecurityInspection(
    val accessState: PdfAccessState,
    val isEncrypted: Boolean,
    val permissions: PdfPermissionsSummary,
    val digitalSignatures: List<PdfDigitalSignatureInfo>,
    val hasEmbeddedJavaScript: Boolean,
    val hasXfaForms: Boolean,
    val warnings: List<String>,
) {
    val isDigitallySigned: Boolean get() = digitalSignatures.isNotEmpty()
    val editingAllowed: Boolean
        get() = accessState == PdfAccessState.UNPROTECTED ||
            (accessState == PdfAccessState.OPENED_WITH_PERMISSIONS &&
                (permissions.canModifyDocument || permissions.canModifyAnnotations || permissions.canFillForms))
}

data class PdfValidationExpectation(
    val expectedMinPages: Int = 1,
    val expectedExactPages: Int? = null,
    val requiredSearchableSubstrings: List<String> = emptyList(),
    val expectedFormValues: Map<String, String> = emptyMap(),
    val password: String? = null,
)

data class PdfValidationReport(
    val valid: Boolean,
    val byteSize: Long,
    val pageCount: Int,
    val headerValid: Boolean,
    val eofValid: Boolean,
    val independentParserPassed: Boolean,
    val pdfBoxReloadPassed: Boolean,
    val extractedTextSampleLength: Int,
    val annotationCount: Int,
    val issues: List<String>,
)

data class SaveExportResult(
    val revision: DocumentRevision,
    val destinationUri: Uri?,
    val stagedFile: File,
    val outputSha256: String,
    val validation: PdfValidationReport,
    val safAtomicityWarning: String? = null,
)

data class InterruptedSessionInfo(
    val sessionId: String,
    val documentId: String,
    val workingFile: File,
    val pendingOperationCount: Int,
    val lastUpdatedAt: Long,
)

// ---- Core Service Interfaces ---------------------------------------------------

interface PdfValidationService {
    suspend fun validate(
        pdfFile: File,
        expectation: PdfValidationExpectation = PdfValidationExpectation(),
    ): PdfValidationReport
}

interface PdfSignatureInspector {
    suspend fun inspect(pdfFile: File, password: String? = null): AppResult<PdfSecurityInspection>
}

interface PdfPageMutation {
    suspend fun pageCountAndSizes(pdfFile: File, password: String? = null): AppResult<List<Pair<PageSize, Int>>>
    suspend fun addBlankPage(
        sourceFile: File,
        outputFile: File,
        insertAtIndex: Int,
        widthPoints: Float,
        heightPoints: Float,
        password: String? = null,
    ): AppResult<Int>

    suspend fun deletePages(
        sourceFile: File,
        outputFile: File,
        pageIndices: Set<Int>,
        password: String? = null,
    ): AppResult<Int>

    suspend fun duplicatePage(
        sourceFile: File,
        outputFile: File,
        sourcePageIndex: Int,
        insertAtIndex: Int,
        password: String? = null,
    ): AppResult<Int>

    suspend fun reorderPages(
        sourceFile: File,
        outputFile: File,
        newOrderIndices: List<Int>,
        password: String? = null,
    ): AppResult<Int>

    suspend fun rotatePages(
        sourceFile: File,
        outputFile: File,
        pageIndices: Set<Int>,
        deltaDegrees: Int,
        password: String? = null,
    ): AppResult<Map<Int, Int>>

    suspend fun insertImageAsPage(
        sourceFile: File,
        outputFile: File,
        imageFile: File,
        insertAtIndex: Int,
        password: String? = null,
    ): AppResult<Int>

    suspend fun importPages(
        targetFile: File,
        fromFile: File,
        outputFile: File,
        sourcePageIndices: List<Int>,
        insertAtIndex: Int,
        targetPassword: String? = null,
        sourcePassword: String? = null,
    ): AppResult<Int>

    suspend fun analyzeMerge(sources: List<MergeSourceSpec>): AppResult<MergeCompatibilityReport>

    suspend fun mergeDocuments(
        sources: List<MergeSourceSpec>,
        outputFile: File,
    ): AppResult<MergeResult>

    suspend fun analyzeSplit(
        sourceFile: File,
        strategy: SplitStrategy,
        password: String? = null,
    ): AppResult<SplitPreservationSummary>

    suspend fun splitDocument(
        sourceFile: File,
        outputDir: File,
        baseFileName: String,
        strategy: SplitStrategy,
        password: String? = null,
    ): AppResult<List<SplitOutputPart>>
}

interface PdfAnnotationCodec {
    suspend fun exportAnnotations(
        sourceFile: File,
        outputFile: File,
        annotations: List<PdfStandardAnnotationSpec>,
        inkStrokesByPage: Map<Int, List<InkStroke>> = emptyMap(),
        inkStrategy: InkExportStrategy = InkExportStrategy.EDITABLE_PDF_INK,
        password: String? = null,
    ): AppResult<AnnotationExportReport>

    suspend fun readAnnotations(
        sourceFile: File,
        password: String? = null,
    ): AppResult<List<ImportedPdfAnnotation>>

    suspend fun importThirdPartyAnnotations(
        documentId: String,
        revisionId: String,
        sourceFile: File,
        password: String? = null,
    ): AppResult<ThirdPartyImportReport>

    fun classifyPortability(type: PdfStandardAnnotationType, hasReplies: Boolean = false, hasPressureInk: Boolean = false): AnnotationPortability
}

interface PdfObjectEditor {
    suspend fun readTextBoxes(sourceFile: File, password: String? = null): AppResult<List<PdfTextBoxSpec>>
    suspend fun upsertTextBox(
        sourceFile: File,
        outputFile: File,
        textBox: PdfTextBoxSpec,
        password: String? = null,
    ): AppResult<ObjectMutationReport>

    suspend fun deleteTextBox(
        sourceFile: File,
        outputFile: File,
        pageIndex: Int,
        objectId: String,
        password: String? = null,
    ): AppResult<Boolean>

    suspend fun addImageObject(
        sourceFile: File,
        outputFile: File,
        imageObject: PdfImageObjectSpec,
        password: String? = null,
    ): AppResult<ObjectMutationReport>

    suspend fun upsertShapeObject(
        sourceFile: File,
        outputFile: File,
        shape: PdfShapeObjectSpec,
        password: String? = null,
    ): AppResult<ObjectMutationReport>

    suspend fun deleteShapeObject(
        sourceFile: File,
        outputFile: File,
        pageIndex: Int,
        objectId: String,
        password: String? = null,
    ): AppResult<Boolean>
}

interface PdfFormEditor {
    suspend fun inspectForms(sourceFile: File, password: String? = null): AppResult<PdfFormInspection>
    suspend fun applyFormUpdates(
        sourceFile: File,
        outputFile: File,
        updates: List<PdfFormFieldUpdate>,
        flatten: Boolean = false,
        password: String? = null,
    ): AppResult<PdfFormSaveReport>
}

interface PdfOcrLayerWriter {
    suspend fun writeSearchableTextLayers(
        sourceFile: File,
        outputFile: File,
        pages: List<OcrPageLayerInput>,
        password: String? = null,
    ): AppResult<OcrLayerWriteReport>
}

interface PdfDocumentRevisionManager {
    suspend fun ensureOriginalRevision(documentId: String, sourceFile: File, pageCount: Int): AppResult<DocumentRevision>
    suspend fun revisionsFor(documentId: String): List<DocumentRevision>
    fun observeRevisions(documentId: String): Flow<List<DocumentRevision>>
    suspend fun activePageIdentities(documentId: String, revisionId: String): List<DocumentPageIdentity>
    suspend fun findInterruptedSessions(documentId: String): List<InterruptedSessionInfo>
    suspend fun discardSession(sessionId: String): AppResult<Unit>
    suspend fun exportStagedToSaf(
        session: PdfEditSession,
        destinationUri: Uri,
        expectation: PdfValidationExpectation = PdfValidationExpectation(),
    ): AppResult<SaveExportResult>
}

interface PdfEditEngine {
    val engineId: String
    val pageMutator: PdfPageMutation
    val annotationCodec: PdfAnnotationCodec
    val objectEditor: PdfObjectEditor
    val formEditor: PdfFormEditor
    val ocrLayerWriter: PdfOcrLayerWriter
    val validationService: PdfValidationService
    val signatureInspector: PdfSignatureInspector
    val revisionManager: PdfDocumentRevisionManager

    val activeSession: StateFlow<PdfEditSession?>

    suspend fun openSession(
        documentId: String,
        sourceFile: File,
        password: String? = null,
    ): AppResult<PdfEditSession>

    suspend fun recoverSession(sessionId: String): AppResult<PdfEditSession>

    suspend fun applyMutation(
        sessionId: String,
        mutation: PdfDocumentMutation,
        password: String? = null,
    ): AppResult<PdfEditSession>

    suspend fun undo(sessionId: String, password: String? = null): AppResult<PdfEditSession>
    suspend fun redo(sessionId: String, password: String? = null): AppResult<PdfEditSession>

    suspend fun saveWorkingRevision(
        sessionId: String,
        summary: String? = null,
    ): AppResult<DocumentRevision>

    suspend fun exportCopyToFile(
        sessionId: String,
        outputFile: File,
        annotations: List<PdfStandardAnnotationSpec> = emptyList(),
        inkStrokesByPage: Map<Int, List<InkStroke>> = emptyMap(),
        inkStrategy: InkExportStrategy = InkExportStrategy.EDITABLE_PDF_INK,
        flattenForms: Boolean = false,
        password: String? = null,
    ): AppResult<SaveExportResult>

    suspend fun exportCopyToSaf(
        sessionId: String,
        destinationUri: Uri,
        annotations: List<PdfStandardAnnotationSpec> = emptyList(),
        inkStrokesByPage: Map<Int, List<InkStroke>> = emptyMap(),
        inkStrategy: InkExportStrategy = InkExportStrategy.EDITABLE_PDF_INK,
        flattenForms: Boolean = false,
        password: String? = null,
    ): AppResult<SaveExportResult>

    suspend fun discardSession(sessionId: String): AppResult<Unit>
}
