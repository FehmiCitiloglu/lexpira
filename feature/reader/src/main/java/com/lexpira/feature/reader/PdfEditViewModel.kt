package com.lexpira.feature.reader

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lexpira.core.common.AppResult
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.document.DocumentId
import com.lexpira.core.document.DocumentRepository
import com.lexpira.core.document.DocumentSource
import com.lexpira.core.document.PageRect
import com.lexpira.core.ink.InkStroke
import com.lexpira.core.input.DocumentGestureStateMachine
import com.lexpira.core.input.WorkspaceDocumentMode
import com.lexpira.core.pdf.ExportPageRangeParser
import com.lexpira.core.pdf.PdfThumbnailGenerator
import com.lexpira.core.pdf.RevisionScopedPdfCaches
import com.lexpira.core.pdfedit.AnchorRemapper
import com.lexpira.core.pdfedit.BatchOcrProgress
import com.lexpira.core.pdfedit.CachedOcrPageResult
import com.lexpira.core.pdfedit.DocumentPageIdentity
import com.lexpira.core.pdfedit.InkExportStrategy
import com.lexpira.core.pdfedit.InterruptedSessionInfo
import com.lexpira.core.pdfedit.MergeCompatibilityReport
import com.lexpira.core.pdfedit.MergeSourceSpec
import com.lexpira.core.pdfedit.PageDeletionImpact
import com.lexpira.core.pdfedit.PdfBasicShapeKind
import com.lexpira.core.pdfedit.PdfBoxBootstrap
import com.lexpira.core.pdfedit.PdfDocumentMutation
import com.lexpira.core.pdfedit.PdfDocumentOcrCoordinator
import com.lexpira.core.pdfedit.PdfEditEngine
import com.lexpira.core.pdfedit.PdfEditSession
import com.lexpira.core.pdfedit.PdfFormFieldUpdate
import com.lexpira.core.pdfedit.PdfFormInspection
import com.lexpira.core.pdfedit.PdfImageObjectSpec
import com.lexpira.core.pdfedit.PdfPageRectDto
import com.lexpira.core.pdfedit.PdfSecurityInspection
import com.lexpira.core.pdfedit.PdfShapeObjectSpec
import com.lexpira.core.pdfedit.PdfStandardAnnotationSpec
import com.lexpira.core.pdfedit.PdfTextBoxSpec
import com.lexpira.core.pdfedit.SplitPreservationSummary
import com.lexpira.core.pdfedit.SplitStrategy
import com.lexpira.core.pdfedit.ThirdPartyImportReport
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import javax.inject.Inject

data class OrganizerPageItem(
    val stablePageId: String,
    val pageIndex: Int,
    val rotationDegrees: Int,
    val widthPoints: Float = 595f,
    val heightPoints: Float = 842f,
)

data class PdfEditUiState(
    val documentId: String = "",
    val workspaceMode: WorkspaceDocumentMode = WorkspaceDocumentMode.READ,
    val gestureState: DocumentGestureStateMachine.State = DocumentGestureStateMachine.State.READ_IDLE,
    val securityInspection: PdfSecurityInspection? = null,
    val signedWarningAcknowledged: Boolean = false,
    val interruptedSessions: List<InterruptedSessionInfo> = emptyList(),
    val session: PdfEditSession? = null,
    val pageItems: List<OrganizerPageItem> = emptyList(),
    val selectedPageIndices: Set<Int> = emptySet(),
    val pendingDeletionImpact: PageDeletionImpact? = null,
    val textBoxes: List<PdfTextBoxSpec> = emptyList(),
    val shapeObjects: List<PdfShapeObjectSpec> = emptyList(),
    val selectedObjectId: String? = null,
    val formInspection: PdfFormInspection? = null,
    val flattenFormsOnExport: Boolean = false,
    val cachedOcrPages: List<CachedOcrPageResult> = emptyList(),
    val thirdPartyImportReport: ThirdPartyImportReport? = null,
    val mergeSources: List<MergeSourceSpec> = emptyList(),
    val mergeReport: MergeCompatibilityReport? = null,
    val splitSummary: SplitPreservationSummary? = null,
    val isBusy: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
) {
    val hasUnsavedChanges: Boolean get() = session?.dirtyState == true
    val pendingCount: Int get() = session?.pendingOperations?.size ?: 0
    val canUndo: Boolean get() = session?.canUndo == true
    val canRedo: Boolean get() = session?.canRedo == true
    val activeWorkingFile: File? get() = session?.workingFile
}

/**
 * ViewModel for Phase 7 advanced PDF editing (`READ | ANNOTATE | EDIT | PAGES`), Page Organizer,
 * Merge/Split, FreeText/Image/Shape editing, AcroForm inspection/saving, third-party annotation
 * import, batch OCR + searchable PDF export, and non-destructive revision / Safe Save As flows.
 */
@HiltViewModel
class PdfEditViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val documentRepository: DocumentRepository,
    private val database: LexpiraDatabase,
    private val editEngine: PdfEditEngine,
    private val anchorRemapper: AnchorRemapper,
    private val ocrCoordinator: PdfDocumentOcrCoordinator,
    private val thumbnailGenerator: PdfThumbnailGenerator,
    private val pdfCaches: RevisionScopedPdfCaches,
) : ViewModel() {

    private val gestureMachine = DocumentGestureStateMachine(WorkspaceDocumentMode.READ)

    private val _uiState = MutableStateFlow(PdfEditUiState())
    val uiState: StateFlow<PdfEditUiState> = _uiState.asStateFlow()

    val ocrProgress: StateFlow<BatchOcrProgress> = ocrCoordinator.progress

    private var activeSourceFile: File? = null
    private var activePassword: String? = null
    private var batchOcrJob: Job? = null

    fun bindDocument(documentId: String, password: String? = null) {
        if (_uiState.value.documentId == documentId && activeSourceFile != null) return
        activePassword = password
        _uiState.update { it.copy(documentId = documentId, errorMessage = null, statusMessage = null) }

        viewModelScope.launch {
            val sourceFile = resolveLocalWorkingSource(documentId)
            activeSourceFile = sourceFile
            if (sourceFile == null) return@launch

            val sec = when (val r = editEngine.signatureInspector.inspect(sourceFile, password)) {
                is AppResult.Ok -> r.value
                is AppResult.Err -> null
            }
            val interrupted = editEngine.revisionManager.findInterruptedSessions(documentId)
            val forms = when (val r = editEngine.formEditor.inspectForms(sourceFile, password)) {
                is AppResult.Ok -> r.value
                is AppResult.Err -> null
            }
            val boxes = when (val r = editEngine.objectEditor.readTextBoxes(sourceFile, password)) {
                is AppResult.Ok -> r.value
                is AppResult.Err -> emptyList()
            }
            val pageSizes = when (val r = editEngine.pageMutator.pageCountAndSizes(sourceFile, password)) {
                is AppResult.Ok -> r.value
                is AppResult.Err -> emptyList()
            }
            val origRev = editEngine.revisionManager.ensureOriginalRevision(documentId, sourceFile, pageSizes.size)
                .getOrNull()
            val ocrCached = origRev?.let {
                ocrCoordinator.cachedPagesForRevision(documentId, it.id)
            }.orEmpty()
            val items = buildPageItems(origRev?.pageIdentities.orEmpty(), pageSizes)

            _uiState.update { state ->
                state.copy(
                    securityInspection = sec,
                    interruptedSessions = interrupted,
                    formInspection = forms,
                    textBoxes = boxes,
                    pageItems = items,
                    cachedOcrPages = ocrCached,
                )
            }
        }
    }

    fun setWorkspaceMode(mode: WorkspaceDocumentMode) {
        val nextGesture = gestureMachine.onEvent(DocumentGestureStateMachine.Event.ModeChanged(mode))
        _uiState.update {
            it.copy(
                workspaceMode = mode,
                gestureState = nextGesture,
                selectedObjectId = if (mode != WorkspaceDocumentMode.EDIT) null else it.selectedObjectId,
            )
        }
        if ((mode == WorkspaceDocumentMode.EDIT || mode == WorkspaceDocumentMode.PAGES) &&
            _uiState.value.session == null
        ) {
            ensureEditingSession()
        }
    }

    fun onGestureEvent(event: DocumentGestureStateMachine.Event) {
        val next = gestureMachine.onEvent(event)
        _uiState.update {
            it.copy(
                gestureState = next,
                selectedObjectId = gestureMachine.selectedObjectId,
            )
        }
    }

    fun acknowledgeSignedWarning() {
        _uiState.update { it.copy(signedWarningAcknowledged = true) }
    }

    fun clearMessages() {
        _uiState.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    fun recoverInterruptedSession(sessionId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            when (val res = editEngine.recoverSession(sessionId)) {
                is AppResult.Ok -> {
                    syncSessionState(res.value, "Recovered interrupted editing session (${res.value.pendingOperations.size} edit(s)).")
                }
                is AppResult.Err -> {
                    _uiState.update { it.copy(isBusy = false, errorMessage = res.error.toString()) }
                }
            }
        }
    }

    fun dismissInterruptedSession(sessionId: String) {
        viewModelScope.launch {
            editEngine.discardSession(sessionId)
            val remaining = editEngine.revisionManager.findInterruptedSessions(_uiState.value.documentId)
            _uiState.update { it.copy(interruptedSessions = remaining) }
        }
    }

    fun ensureEditingSession(onReady: ((PdfEditSession) -> Unit)? = null) {
        val existing = _uiState.value.session
        if (existing != null) {
            onReady?.invoke(existing)
            return
        }
        val docId = _uiState.value.documentId
        val src = activeSourceFile ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            when (val res = editEngine.openSession(docId, src, activePassword)) {
                is AppResult.Ok -> {
                    syncSessionState(res.value)
                    onReady?.invoke(res.value)
                }
                is AppResult.Err -> {
                    _uiState.update {
                        it.copy(isBusy = false, errorMessage = res.error.userMessage())
                    }
                }
            }
        }
    }

    // ---- Page Organizer Operations ---------------------------------------------

    fun togglePageSelection(pageIndex: Int) {
        _uiState.update { state ->
            val next = state.selectedPageIndices.toMutableSet()
            if (!next.add(pageIndex)) next.remove(pageIndex)
            state.copy(selectedPageIndices = next)
        }
    }

    fun selectAllPages() {
        _uiState.update { state ->
            state.copy(selectedPageIndices = state.pageItems.map { it.pageIndex }.toSet())
        }
    }

    fun clearPageSelection() {
        _uiState.update { it.copy(selectedPageIndices = emptySet()) }
    }

    fun requestDeleteSelectedPages(explicitIndices: Set<Int>? = null) {
        val targets = explicitIndices ?: _uiState.value.selectedPageIndices
        if (targets.isEmpty()) return
        val docId = _uiState.value.documentId
        viewModelScope.launch {
            val impact = anchorRemapper.analyzeDeletionImpact(docId, targets)
            _uiState.update { it.copy(pendingDeletionImpact = impact) }
        }
    }

    fun cancelPendingDeletion() {
        _uiState.update { it.copy(pendingDeletionImpact = null) }
    }

    fun confirmDeletePendingPages() {
        val impact = _uiState.value.pendingDeletionImpact ?: return
        _uiState.update { it.copy(pendingDeletionImpact = null) }
        applyWithSession { session ->
            PdfDocumentMutation.DeletePage(
                operationId = "op-${UUID.randomUUID()}",
                targetRevisionId = session.workingRevision.id,
                targetStablePageId = null,
                pageIndices = impact.pageIndices.sorted(),
            )
        }
        clearPageSelection()
    }

    fun movePage(fromIndex: Int, toIndex: Int) {
        if (fromIndex == toIndex) return
        applyWithSession { session ->
            val stable = session.workingRevision.pageIdentities
                .firstOrNull { !it.deleted && it.currentPageIndex == fromIndex }?.stablePageId
            PdfDocumentMutation.MovePage(
                operationId = "op-${UUID.randomUUID()}",
                targetRevisionId = session.workingRevision.id,
                targetStablePageId = stable,
                fromIndex = fromIndex,
                toIndex = toIndex,
            )
        }
    }

    fun rotateSelectedPages(deltaDegrees: Int, explicitIndices: Set<Int>? = null) {
        val targets = (explicitIndices ?: _uiState.value.selectedPageIndices).sorted()
        if (targets.isEmpty()) return
        applyWithSession { session ->
            PdfDocumentMutation.RotatePage(
                operationId = "op-${UUID.randomUUID()}",
                targetRevisionId = session.workingRevision.id,
                targetStablePageId = null,
                pageIndices = targets,
                deltaDegrees = deltaDegrees,
            )
        }
    }

    fun duplicatePage(sourcePageIndex: Int) {
        applyWithSession { session ->
            val stable = session.workingRevision.pageIdentities
                .firstOrNull { !it.deleted && it.currentPageIndex == sourcePageIndex }?.stablePageId
            PdfDocumentMutation.DuplicatePage(
                operationId = "op-${UUID.randomUUID()}",
                targetRevisionId = session.workingRevision.id,
                targetStablePageId = stable,
                sourcePageIndex = sourcePageIndex,
                insertAtIndex = sourcePageIndex + 1,
                newStablePageId = "pg-dup-${UUID.randomUUID()}",
            )
        }
    }

    fun addBlankPage(insertAtIndex: Int) {
        val ref = _uiState.value.pageItems.firstOrNull()
        applyWithSession { session ->
            PdfDocumentMutation.AddPage(
                operationId = "op-${UUID.randomUUID()}",
                targetRevisionId = session.workingRevision.id,
                insertAtIndex = insertAtIndex,
                widthPoints = ref?.widthPoints ?: 595f,
                heightPoints = ref?.heightPoints ?: 842f,
                newStablePageId = "pg-blank-${UUID.randomUUID()}",
            )
        }
    }

    fun insertImageAsPageFromUri(uri: Uri, insertAtIndex: Int) {
        viewModelScope.launch {
            val tempImg = copyUriToTempFile(uri, "img_page_${System.nanoTime()}.img")
                ?: run {
                    _uiState.update { it.copy(errorMessage = "Could not read selected image") }
                    return@launch
                }
            applyWithSession { session ->
                PdfDocumentMutation.InsertImagePage(
                    operationId = "op-${UUID.randomUUID()}",
                    targetRevisionId = session.workingRevision.id,
                    insertAtIndex = insertAtIndex,
                    imageFilePath = tempImg.absolutePath,
                    newStablePageId = "pg-img-${UUID.randomUUID()}",
                )
            }
        }
    }

    fun importPagesFromPdfUri(uri: Uri, rangeExpression: String, insertAtIndex: Int) {
        viewModelScope.launch {
            val tempPdf = copyUriToTempFile(uri, "import_src_${System.nanoTime()}.pdf")
                ?: run {
                    _uiState.update { it.copy(errorMessage = "Could not open source PDF") }
                    return@launch
                }
            val count = when (val res = editEngine.pageMutator.pageCountAndSizes(tempPdf, null)) {
                is AppResult.Ok -> res.value.size
                is AppResult.Err -> {
                    _uiState.update { it.copy(errorMessage = res.error.userMessage()) }
                    return@launch
                }
            }
            val parsed = ExportPageRangeParser.parse(rangeExpression, count)
            val indices = when (parsed) {
                is AppResult.Ok -> parsed.value
                is AppResult.Err -> {
                    _uiState.update { it.copy(errorMessage = parsed.error.userMessage()) }
                    return@launch
                }
            }
            applyWithSession { session ->
                PdfDocumentMutation.InsertPagesFromDocument(
                    operationId = "op-${UUID.randomUUID()}",
                    targetRevisionId = session.workingRevision.id,
                    sourceDocumentId = null,
                    sourceFilePath = tempPdf.absolutePath,
                    sourcePageIndices = indices,
                    insertAtIndex = insertAtIndex,
                    newStablePageIds = indices.map { "pg-imp-${UUID.randomUUID()}" },
                )
            }
        }
    }

    // ---- FreeText, User Images, Shapes & AcroForm (`EDIT` Mode) ----------------

    fun upsertTextBox(spec: PdfTextBoxSpec) {
        val isUpdate = _uiState.value.textBoxes.any { it.objectId == spec.objectId }
        applyWithSession { session ->
            val stable = session.workingRevision.pageIdentities
                .firstOrNull { !it.deleted && it.currentPageIndex == spec.pageIndex }?.stablePageId
            if (isUpdate) {
                PdfDocumentMutation.UpdateTextBox(
                    operationId = "op-${UUID.randomUUID()}",
                    targetRevisionId = session.workingRevision.id,
                    targetStablePageId = stable,
                    textBox = spec,
                )
            } else {
                PdfDocumentMutation.AddTextBox(
                    operationId = "op-${UUID.randomUUID()}",
                    targetRevisionId = session.workingRevision.id,
                    targetStablePageId = stable,
                    textBox = spec,
                )
            }
        }
    }

    fun deleteTextBox(pageIndex: Int, objectId: String) {
        applyWithSession { session ->
            PdfDocumentMutation.DeleteTextBox(
                operationId = "op-${UUID.randomUUID()}",
                targetRevisionId = session.workingRevision.id,
                targetStablePageId = null,
                pageIndex = pageIndex,
                objectId = objectId,
            )
        }
        onGestureEvent(DocumentGestureStateMachine.Event.ObjectCleared)
    }

    fun duplicateTextBox(spec: PdfTextBoxSpec) {
        val offset = 18f
        val shifted = spec.copy(
            objectId = "tb-${UUID.randomUUID()}",
            rect = PdfPageRectDto(
                left = spec.rect.left + offset,
                top = spec.rect.top + offset,
                right = spec.rect.right + offset,
                bottom = spec.rect.bottom + offset,
            ),
        )
        upsertTextBox(shifted)
    }

    fun insertImageObjectFromUri(uri: Uri, pageIndex: Int, targetRect: PageRect) {
        viewModelScope.launch {
            val tempImg = copyUriToTempFile(uri, "img_obj_${System.nanoTime()}.img")
                ?: run {
                    _uiState.update { it.copy(errorMessage = "Could not read selected image") }
                    return@launch
                }
            applyWithSession { session ->
                PdfDocumentMutation.AddImageObject(
                    operationId = "op-${UUID.randomUUID()}",
                    targetRevisionId = session.workingRevision.id,
                    targetStablePageId = null,
                    imageObject = PdfImageObjectSpec(
                        objectId = "img-${UUID.randomUUID()}",
                        pageIndex = pageIndex,
                        rect = PdfPageRectDto.from(targetRect),
                        imageFilePath = tempImg.absolutePath,
                    ),
                )
            }
        }
    }

    fun addShapeObject(pageIndex: Int, kind: PdfBasicShapeKind, rect: PageRect, colorArgb: Long = 0xFF2563EB) {
        val shape = PdfShapeObjectSpec(
            objectId = "shp-${UUID.randomUUID()}",
            pageIndex = pageIndex,
            kind = kind,
            rect = PdfPageRectDto.from(rect),
            strokeColorArgb = colorArgb,
        )
        _uiState.update { it.copy(shapeObjects = it.shapeObjects + shape) }
        applyWithSession { session ->
            PdfDocumentMutation.AddShapeObject(
                operationId = "op-${UUID.randomUUID()}",
                targetRevisionId = session.workingRevision.id,
                targetStablePageId = null,
                shapeObject = shape,
            )
        }
    }

    fun setFlattenFormsOnExport(flatten: Boolean) {
        _uiState.update { it.copy(flattenFormsOnExport = flatten) }
    }

    fun applyFormFieldUpdates(updates: List<PdfFormFieldUpdate>) {
        if (updates.isEmpty()) return
        ensureEditingSession { session ->
            viewModelScope.launch {
                _uiState.update { it.copy(isBusy = true, errorMessage = null) }
                var currentSession = session
                for (u in updates) {
                    val mut = PdfDocumentMutation.UpdateFormField(
                        operationId = "op-${UUID.randomUUID()}",
                        targetRevisionId = currentSession.workingRevision.id,
                        fieldName = u.fullyQualifiedName,
                        newValue = u.textValue.orEmpty(),
                        selectedOptions = u.selectedOptions.orEmpty(),
                        checked = u.checked,
                    )
                    when (val res = editEngine.applyMutation(currentSession.sessionId, mut, activePassword)) {
                        is AppResult.Ok -> currentSession = res.value
                        is AppResult.Err -> {
                            _uiState.update { it.copy(isBusy = false, errorMessage = res.error.userMessage()) }
                            return@launch
                        }
                    }
                }
                syncSessionState(currentSession, "Applied ${updates.size} form update(s).")
            }
        }
    }

    // ---- Third-Party Annotation Import (Acrobat / Foxit) -----------------------

    fun importThirdPartyPdfAnnotations() {
        val docId = _uiState.value.documentId
        val file = _uiState.value.activeWorkingFile ?: activeSourceFile ?: return
        val revId = _uiState.value.session?.workingRevision?.id ?: "rev-orig-$docId"
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            when (val res = editEngine.annotationCodec.importThirdPartyAnnotations(docId, revId, file, activePassword)) {
                is AppResult.Ok -> {
                    val r = res.value
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            thirdPartyImportReport = r,
                            statusMessage = "Imported ${r.newlyImportedCount} PDF annotation(s) (${r.deduplicatedSkippedCount} already synced, ${r.preservedUnsupportedCount} preserved untouched).",
                        )
                    }
                }
                is AppResult.Err -> {
                    _uiState.update { it.copy(isBusy = false, errorMessage = res.error.userMessage()) }
                }
            }
        }
    }

    // ---- Batch OCR & True Searchable PDF Layer ---------------------------------

    fun runDocumentOcr(
        pageIndices: List<Int>,
        languageTag: String = "en",
        renderPage: suspend (Int) -> Triple<Bitmap, Float, Float>?,
    ) {
        val docId = _uiState.value.documentId
        val revId = _uiState.value.session?.workingRevision?.id ?: "rev-orig-$docId"
        batchOcrJob?.cancel()
        batchOcrJob = viewModelScope.launch {
            when (val res = ocrCoordinator.runBatchOcr(docId, revId, pageIndices, languageTag, renderPage)) {
                is AppResult.Ok -> {
                    val refreshed = ocrCoordinator.cachedPagesForRevision(docId, revId)
                    _uiState.update {
                        it.copy(
                            cachedOcrPages = refreshed,
                            statusMessage = "OCR completed for ${res.value.size} page(s).",
                        )
                    }
                }
                is AppResult.Err -> {
                    _uiState.update { it.copy(errorMessage = res.error.userMessage()) }
                }
            }
        }
    }

    fun cancelBatchOcr() {
        batchOcrJob?.cancel()
        batchOcrJob = null
    }

    fun saveOcrCorrection(pageIndex: Int, correctedText: String, languageTag: String = "en") {
        val docId = _uiState.value.documentId
        val revId = _uiState.value.session?.workingRevision?.id ?: "rev-orig-$docId"
        viewModelScope.launch {
            when (val res = ocrCoordinator.saveUserCorrection(docId, revId, pageIndex, correctedText, languageTag)) {
                is AppResult.Ok -> {
                    val refreshed = ocrCoordinator.cachedPagesForRevision(docId, revId)
                    _uiState.update {
                        it.copy(
                            cachedOcrPages = refreshed,
                            statusMessage = "Saved OCR correction for page ${pageIndex + 1} (scan image untouched).",
                        )
                    }
                }
                is AppResult.Err -> {
                    _uiState.update { it.copy(errorMessage = res.error.userMessage()) }
                }
            }
        }
    }

    fun exportSearchablePdfToSaf(destinationUri: Uri, forceEvenIfEmbeddedTextExists: Boolean = false) {
        val docId = _uiState.value.documentId
        val revId = _uiState.value.session?.workingRevision?.id ?: "rev-orig-$docId"
        val src = _uiState.value.activeWorkingFile ?: activeSourceFile ?: return
        viewModelScope.launch {
            onGestureEvent(DocumentGestureStateMachine.Event.SaveStarted)
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            val staged = File(appContext.cacheDir, "searchable_export_${System.nanoTime()}.pdf")
            try {
                when (val res = ocrCoordinator.exportSearchablePdf(docId, revId, src, staged, forceEvenIfEmbeddedTextExists, activePassword)) {
                    is AppResult.Ok -> {
                        val (report, _) = res.value
                        val writeOk = withContext(Dispatchers.IO) {
                            runCatching {
                                appContext.contentResolver.openOutputStream(destinationUri, "wt")?.use { out ->
                                    staged.inputStream().use { inp -> inp.copyTo(out) }
                                    out.flush()
                                } ?: error("Could not open SAF output stream")
                            }
                        }
                        if (writeOk.isSuccess) {
                            _uiState.update {
                                it.copy(
                                    isBusy = false,
                                    statusMessage = "Exported verified searchable PDF (${report.pagesWritten} page(s), ${report.wordsWritten} words, ${report.pagesSkippedExistingText} digital page(s) preserved).",
                                )
                            }
                        } else {
                            _uiState.update {
                                it.copy(isBusy = false, errorMessage = "Failed to write searchable PDF: ${writeOk.exceptionOrNull()?.message}")
                            }
                        }
                    }
                    is AppResult.Err -> {
                        _uiState.update { it.copy(isBusy = false, errorMessage = res.error.userMessage()) }
                    }
                }
            } finally {
                runCatching { staged.delete() }
                onGestureEvent(DocumentGestureStateMachine.Event.SaveFinished)
            }
        }
    }

    // ---- Merge & Split Workflows -----------------------------------------------

    fun addMergeSourcesFromUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val added = mutableListOf<MergeSourceSpec>()
            for (uri in uris) {
                val displayName = queryDisplayName(uri) ?: "Document.pdf"
                val file = copyUriToTempFile(uri, "merge_${System.nanoTime()}.pdf") ?: continue
                added += MergeSourceSpec(displayName = displayName, filePath = file.absolutePath)
            }
            val next = _uiState.value.mergeSources + added
            _uiState.update { it.copy(mergeSources = next) }
            if (next.size >= 2) {
                analyzeMergeSources(next)
            }
        }
    }

    fun includeCurrentDocumentInMerge(title: String) {
        val file = _uiState.value.activeWorkingFile ?: activeSourceFile ?: return
        if (_uiState.value.mergeSources.any { it.filePath == file.absolutePath }) return
        val next = listOf(
            MergeSourceSpec(
                sourceDocumentId = _uiState.value.documentId,
                displayName = title,
                filePath = file.absolutePath,
                password = activePassword,
            ),
        ) + _uiState.value.mergeSources
        _uiState.update { it.copy(mergeSources = next) }
        if (next.size >= 2) {
            viewModelScope.launch { analyzeMergeSources(next) }
        }
    }

    fun reorderMergeSource(fromIdx: Int, toIdx: Int) {
        val list = _uiState.value.mergeSources.toMutableList()
        if (fromIdx !in list.indices || toIdx !in list.indices) return
        val item = list.removeAt(fromIdx)
        list.add(toIdx, item)
        _uiState.update { it.copy(mergeSources = list) }
    }

    fun removeMergeSource(index: Int) {
        val list = _uiState.value.mergeSources.toMutableList()
        if (index !in list.indices) return
        list.removeAt(index)
        _uiState.update { it.copy(mergeSources = list, mergeReport = if (list.size < 2) null else it.mergeReport) }
    }

    private suspend fun analyzeMergeSources(sources: List<MergeSourceSpec>) {
        when (val res = editEngine.pageMutator.analyzeMerge(sources)) {
            is AppResult.Ok -> _uiState.update { it.copy(mergeReport = res.value) }
            is AppResult.Err -> _uiState.update { it.copy(errorMessage = res.error.userMessage()) }
        }
    }

    fun executeMergeToSaf(destinationUri: Uri) {
        val sources = _uiState.value.mergeSources
        if (sources.size < 2) {
            _uiState.update { it.copy(errorMessage = "Add at least 2 PDF files to merge") }
            return
        }
        viewModelScope.launch {
            onGestureEvent(DocumentGestureStateMachine.Event.SaveStarted)
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            val staged = File(appContext.cacheDir, "merged_${System.nanoTime()}.pdf")
            try {
                when (val res = editEngine.pageMutator.mergeDocuments(sources, staged)) {
                    is AppResult.Ok -> {
                        val written = withContext(Dispatchers.IO) {
                            runCatching {
                                appContext.contentResolver.openOutputStream(destinationUri, "wt")?.use { out ->
                                    staged.inputStream().use { inp -> inp.copyTo(out) }
                                    out.flush()
                                } ?: error("Could not open SAF target")
                            }
                        }
                        if (written.isSuccess) {
                            _uiState.update {
                                it.copy(
                                    isBusy = false,
                                    statusMessage = "Merged ${res.value.report.sourceCount} PDFs (${res.value.totalPages} pages) and verified output.",
                                )
                            }
                        } else {
                            _uiState.update { it.copy(isBusy = false, errorMessage = written.exceptionOrNull()?.message) }
                        }
                    }
                    is AppResult.Err -> {
                        _uiState.update { it.copy(isBusy = false, errorMessage = res.error.userMessage()) }
                    }
                }
            } finally {
                runCatching { staged.delete() }
                onGestureEvent(DocumentGestureStateMachine.Event.SaveFinished)
            }
        }
    }

    fun previewSplit(strategy: SplitStrategy) {
        val src = _uiState.value.activeWorkingFile ?: activeSourceFile ?: return
        viewModelScope.launch {
            when (val res = editEngine.pageMutator.analyzeSplit(src, strategy, activePassword)) {
                is AppResult.Ok -> _uiState.update { it.copy(splitSummary = res.value) }
                is AppResult.Err -> _uiState.update { it.copy(errorMessage = res.error.userMessage()) }
            }
        }
    }

    fun executeSplitExtractToSaf(rangeExpression: String, destinationUri: Uri) {
        val src = _uiState.value.activeWorkingFile ?: activeSourceFile ?: return
        val total = _uiState.value.pageItems.size
        viewModelScope.launch {
            val parsed = ExportPageRangeParser.parse(rangeExpression, total)
            val pages = when (parsed) {
                is AppResult.Ok -> parsed.value
                is AppResult.Err -> {
                    _uiState.update { it.copy(errorMessage = parsed.error.userMessage()) }
                    return@launch
                }
            }
            onGestureEvent(DocumentGestureStateMachine.Event.SaveStarted)
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            val tmpDir = File(appContext.cacheDir, "split_${System.nanoTime()}").apply { mkdirs() }
            try {
                when (val res = editEngine.pageMutator.splitDocument(src, tmpDir, "extract", SplitStrategy.SelectedPages(pages), activePassword)) {
                    is AppResult.Ok -> {
                        val part = res.value.first()
                        val written = withContext(Dispatchers.IO) {
                            runCatching {
                                appContext.contentResolver.openOutputStream(destinationUri, "wt")?.use { out ->
                                    part.file.inputStream().use { inp -> inp.copyTo(out) }
                                    out.flush()
                                } ?: error("Could not open SAF target")
                            }
                        }
                        if (written.isSuccess) {
                            _uiState.update {
                                it.copy(
                                    isBusy = false,
                                    statusMessage = "Extracted ${part.sourcePageIndices.size} page(s) to verified PDF copy.",
                                )
                            }
                        } else {
                            _uiState.update { it.copy(isBusy = false, errorMessage = written.exceptionOrNull()?.message) }
                        }
                    }
                    is AppResult.Err -> _uiState.update { it.copy(isBusy = false, errorMessage = res.error.userMessage()) }
                }
            } finally {
                runCatching { tmpDir.deleteRecursively() }
                onGestureEvent(DocumentGestureStateMachine.Event.SaveFinished)
            }
        }
    }

    // ---- Undo / Redo / Save Revision / Safe Save As / Discard ------------------

    fun undo() {
        val sessionId = _uiState.value.session?.sessionId ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            when (val res = editEngine.undo(sessionId, activePassword)) {
                is AppResult.Ok -> syncSessionState(res.value, "Undid last PDF edit.")
                is AppResult.Err -> _uiState.update { it.copy(isBusy = false, errorMessage = res.error.userMessage()) }
            }
        }
    }

    fun redo() {
        val sessionId = _uiState.value.session?.sessionId ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            when (val res = editEngine.redo(sessionId, activePassword)) {
                is AppResult.Ok -> syncSessionState(res.value, "Redid PDF edit.")
                is AppResult.Err -> _uiState.update { it.copy(isBusy = false, errorMessage = res.error.userMessage()) }
            }
        }
    }

    fun saveWorkingRevision() {
        val sessionId = _uiState.value.session?.sessionId ?: return
        viewModelScope.launch {
            onGestureEvent(DocumentGestureStateMachine.Event.SaveStarted)
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            when (val res = editEngine.saveWorkingRevision(sessionId)) {
                is AppResult.Ok -> {
                    val docId = _uiState.value.documentId
                    if (docId.isNotBlank()) {
                        thumbnailGenerator.evictStaleRevisions(docId, res.value.outputFingerprint)
                        pdfCaches.onRevisionChanged(docId, res.value.id)
                    }
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            statusMessage = "Saved working revision #${res.value.revisionNumber} & remapped anchors safely.",
                        )
                    }
                }
                is AppResult.Err -> _uiState.update { it.copy(isBusy = false, errorMessage = res.error.userMessage()) }
            }
            onGestureEvent(DocumentGestureStateMachine.Event.SaveFinished)
        }
    }

    fun exportSaveAsToSaf(
        destinationUri: Uri,
        annotations: List<PdfStandardAnnotationSpec> = emptyList(),
        inkStrokesByPage: Map<Int, List<InkStroke>> = emptyMap(),
        inkStrategy: InkExportStrategy = InkExportStrategy.EDITABLE_PDF_INK,
    ) {
        ensureEditingSession { session ->
            viewModelScope.launch {
                onGestureEvent(DocumentGestureStateMachine.Event.SaveStarted)
                _uiState.update { it.copy(isBusy = true, errorMessage = null) }
                when (
                    val res = editEngine.exportCopyToSaf(
                        sessionId = session.sessionId,
                        destinationUri = destinationUri,
                        annotations = annotations,
                        inkStrokesByPage = inkStrokesByPage,
                        inkStrategy = inkStrategy,
                        flattenForms = _uiState.value.flattenFormsOnExport,
                        password = activePassword,
                    )
                ) {
                    is AppResult.Ok -> {
                        val r = res.value
                        _uiState.update {
                            it.copy(
                                isBusy = false,
                                statusMessage = "Saved verified PDF copy (${r.validation.pageCount} pages, SHA-256 ${r.outputSha256.take(8)}…).",
                            )
                        }
                    }
                    is AppResult.Err -> {
                        _uiState.update { it.copy(isBusy = false, errorMessage = res.error.userMessage()) }
                    }
                }
                onGestureEvent(DocumentGestureStateMachine.Event.SaveFinished)
            }
        }
    }

    fun discardSession() {
        val sessionId = _uiState.value.session?.sessionId ?: return
        viewModelScope.launch {
            editEngine.discardSession(sessionId)
            val docId = _uiState.value.documentId
            _uiState.update { it.copy(session = null, selectedObjectId = null, statusMessage = "Discarded pending edits; original PDF untouched.") }
            if (docId.isNotEmpty()) {
                activeSourceFile = null
                bindDocument(docId, activePassword)
            }
        }
    }

    // ---- Internal Helpers ------------------------------------------------------

    private fun applyWithSession(factory: (PdfEditSession) -> PdfDocumentMutation) {
        ensureEditingSession { session ->
            viewModelScope.launch {
                _uiState.update { it.copy(isBusy = true, errorMessage = null) }
                val mutation = factory(session)
                when (val res = editEngine.applyMutation(session.sessionId, mutation, activePassword)) {
                    is AppResult.Ok -> syncSessionState(res.value)
                    is AppResult.Err -> _uiState.update { it.copy(isBusy = false, errorMessage = res.error.userMessage()) }
                }
            }
        }
    }

    private suspend fun syncSessionState(session: PdfEditSession, statusMsg: String? = null) {
        val pageSizes = editEngine.pageMutator.pageCountAndSizes(session.workingFile, activePassword)
            .getOrNull().orEmpty()
        val boxes = editEngine.objectEditor.readTextBoxes(session.workingFile, activePassword)
            .getOrNull().orEmpty()
        val forms = editEngine.formEditor.inspectForms(session.workingFile, activePassword).getOrNull()
        val items = buildPageItems(session.workingRevision.pageIdentities, pageSizes)
        val remainingInterrupted = editEngine.revisionManager.findInterruptedSessions(session.sourceDocumentId)
            .filter { it.sessionId != session.sessionId }
        _uiState.update {
            it.copy(
                session = session,
                pageItems = items,
                textBoxes = boxes,
                formInspection = forms ?: it.formInspection,
                interruptedSessions = remainingInterrupted,
                isBusy = false,
                statusMessage = statusMsg ?: it.statusMessage,
            )
        }
    }

    private fun buildPageItems(
        identities: List<DocumentPageIdentity>,
        pageSizes: List<Pair<com.lexpira.core.document.PageSize, Int>>,
    ): List<OrganizerPageItem> {
        val activeIds = identities.filter { !it.deleted && it.currentPageIndex >= 0 }
            .sortedBy { it.currentPageIndex }
        if (activeIds.isEmpty()) {
            return pageSizes.mapIndexed { idx, (size, rot) ->
                OrganizerPageItem(
                    stablePageId = "pg-$idx",
                    pageIndex = idx,
                    rotationDegrees = rot,
                    widthPoints = size.widthPoints,
                    heightPoints = size.heightPoints,
                )
            }
        }
        return activeIds.map { id ->
            val sizePair = pageSizes.getOrNull(id.currentPageIndex)
            OrganizerPageItem(
                stablePageId = id.stablePageId,
                pageIndex = id.currentPageIndex,
                rotationDegrees = sizePair?.second ?: id.rotationDegrees,
                widthPoints = sizePair?.first?.widthPoints ?: 595f,
                heightPoints = sizePair?.first?.heightPoints ?: 842f,
            )
        }
    }

    private suspend fun resolveLocalWorkingSource(documentId: String): File? = withContext(Dispatchers.IO) {
        val src = when (val res = documentRepository.resolveSource(DocumentId(documentId))) {
            is AppResult.Ok -> res.value
            is AppResult.Err -> return@withContext null
        }
        when (src) {
            is DocumentSource.LocalCopy -> File(src.absolutePath).takeIf { it.exists() }
            is DocumentSource.ReferencedUri -> {
                val uri = Uri.parse(src.uri)
                copyUriToTempFile(uri, "ref_src_${PdfBoxBootstrap.sha256(documentId).take(12)}.pdf")
            }
        }
    }

    private suspend fun copyUriToTempFile(uri: Uri, name: String): File? = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(appContext.cacheDir, "pdf_edit_inputs").apply { mkdirs() }
            val target = File(dir, name)
            appContext.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(target).use { output ->
                    input.copyTo(output, bufferSize = 32 * 1024)
                }
            } ?: return@withContext null
            target
        }.getOrNull()
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    private fun com.lexpira.core.common.AppError.userMessage(): String = when (this) {
        is com.lexpira.core.common.AppError.Storage -> message
        is com.lexpira.core.common.AppError.DocumentProtected -> message
        is com.lexpira.core.common.AppError.DocumentCorrupted -> message
        is com.lexpira.core.common.AppError.NotFound -> message
        is com.lexpira.core.common.AppError.FeatureUnavailable -> message
        is com.lexpira.core.common.AppError.Security -> message
        else -> toString()
    }
}
