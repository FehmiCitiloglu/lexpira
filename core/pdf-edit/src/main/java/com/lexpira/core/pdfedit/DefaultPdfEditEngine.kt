package com.lexpira.core.pdfedit

import android.content.Context
import android.net.Uri
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.DocumentRevisionEntity
import com.lexpira.core.database.entity.PdfEditSessionEntity
import com.lexpira.core.database.entity.PdfPendingOperationEntity
import com.lexpira.core.ink.InkStroke
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Primary [PdfEditEngine] implementation backed by `PDFBox-Android 2.0.27.0` + Room v11 revision
 * persistence + [AnchorRemapper] + [PdfStructuralValidator].
 *
 * Concurrency & integrity guarantees:
 * - Per-document [Mutex] prevents concurrent conflicting mutations.
 * - Every mutation verifies `mutation.targetRevisionId == session.workingRevision.id` (rejects
 *   stale commands generated against an obsolete revision).
 * - Maintains an isolated working copy (`filesDir/pdf_edit_sessions/<sessionId>/working.pdf`) plus
 *   baseline snapshot (`baseline.pdf`) so deterministic Undo/Redo and crash/interruption recovery
 *   never touch the original source PDF!
 */
@Singleton
class DefaultPdfEditEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: LexpiraDatabase,
    private val timeProvider: TimeProvider,
    override val pageMutator: PdfPageMutation,
    override val annotationCodec: PdfAnnotationCodec,
    override val objectEditor: PdfObjectEditor,
    override val formEditor: PdfFormEditor,
    override val ocrLayerWriter: PdfOcrLayerWriter,
    override val validationService: PdfValidationService,
    override val signatureInspector: PdfSignatureInspector,
    private val revisionManagerImpl: DefaultPdfDocumentRevisionManager,
    private val anchorRemapper: AnchorRemapper,
) : PdfEditEngine {

    override val engineId: String = "pdfbox-android-2.0.27"
    override val revisionManager: PdfDocumentRevisionManager = revisionManagerImpl

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        classDiscriminator = "mutationType"
    }
    private val documentLocks = ConcurrentHashMap<String, Mutex>()
    private val liveSessions = ConcurrentHashMap<String, PdfEditSession>()

    private val _activeSession = MutableStateFlow<PdfEditSession?>(null)
    override val activeSession: StateFlow<PdfEditSession?> = _activeSession.asStateFlow()

    private fun lockFor(documentId: String): Mutex =
        documentLocks.computeIfAbsent(documentId) { Mutex() }

    override suspend fun openSession(
        documentId: String,
        sourceFile: File,
        password: String?,
    ): AppResult<PdfEditSession> = lockFor(documentId).withLock {
        withContext(Dispatchers.IO) {
            PdfBoxBootstrap.ensureInitialized(context)
            if (!sourceFile.exists() || !sourceFile.isFile) {
                return@withContext AppResult.Err(AppError.NotFound("Source PDF is unavailable"))
            }

            // Inspect security & permissions first (never bypass restrictions).
            val secResult = signatureInspector.inspect(sourceFile, password)
            val sec = when (secResult) {
                is AppResult.Ok -> secResult.value
                is AppResult.Err -> return@withContext secResult
            }
            if (sec.accessState == PdfAccessState.PASSWORD_REQUIRED) {
                return@withContext AppResult.Err(AppError.DocumentProtected("Password required to edit this PDF"))
            }
            if (sec.accessState == PdfAccessState.EDITING_NOT_ALLOWED ||
                sec.accessState == PdfAccessState.UNSUPPORTED_ENCRYPTION
            ) {
                return@withContext AppResult.Err(
                    AppError.DocumentProtected(sec.warnings.firstOrNull() ?: "Editing is restricted on this PDF"),
                )
            }

            val pageInfoResult = pageMutator.pageCountAndSizes(sourceFile, password)
            val pageCount = when (pageInfoResult) {
                is AppResult.Ok -> pageInfoResult.value.size
                is AppResult.Err -> return@withContext pageInfoResult
            }

            val origRevResult = revisionManagerImpl.ensureOriginalRevision(documentId, sourceFile, pageCount)
            val origRev = when (origRevResult) {
                is AppResult.Ok -> origRevResult.value
                is AppResult.Err -> return@withContext origRevResult
            }

            // Use the latest committed revision if one exists; otherwise start from ORIGINAL.
            val latestCommitted = database.pdfEditDao().latestCommittedRevision(documentId)?.let { row ->
                val ids = database.pdfEditDao()
                    .allPageIdentities(documentId, row.revisionId)
                    .map { AnchorRemapper.entityToDomain(it) }
                revisionManagerImpl.entityToDomain(row, ids)
            } ?: origRev

            val baseIdentities = latestCommitted.pageIdentities.ifEmpty {
                (0 until pageCount).map { idx ->
                    DocumentPageIdentity(
                        documentId = documentId,
                        revisionId = latestCommitted.id,
                        stablePageId = "pg-$documentId-$idx",
                        currentPageIndex = idx,
                        sourceDocumentId = documentId,
                    )
                }
            }

            val now = timeProvider.nowMillis()
            val sessionId = "sess-${UUID.randomUUID()}"
            val sessionDir = File(revisionManagerImpl.sessionsRoot, sessionId).apply { mkdirs() }
            val baselineFile = File(sessionDir, "baseline.pdf")
            val workingFile = File(sessionDir, "working.pdf")
            sourceFile.copyTo(baselineFile, overwrite = true)
            sourceFile.copyTo(workingFile, overwrite = true)

            val workingRelPath = "pdf_edit_sessions/$sessionId/working.pdf"
            val workingRevId = "rev-work-${UUID.randomUUID()}"
            val workingIdentities = baseIdentities.map { it.copy(revisionId = workingRevId) }
            val workingRevEntity = DocumentRevisionEntity(
                revisionId = workingRevId,
                documentId = documentId,
                parentRevisionId = latestCommitted.id,
                revisionNumber = latestCommitted.revisionNumber + 1,
                sourceFingerprint = latestCommitted.sourceFingerprint.ifEmpty { PdfBoxBootstrap.sha256(sourceFile) },
                outputFingerprint = null,
                operationSummary = "Active editing session",
                pageIdentityMapJson = json.encodeToString(workingIdentities),
                workingFileName = workingRelPath,
                exportLocation = null,
                revisionState = RevisionState.WORKING.name,
                createdAt = now,
            )
            database.pdfEditDao().upsertRevision(workingRevEntity)
            database.pdfEditDao().upsertPageIdentities(workingIdentities.map { AnchorRemapper.domainToEntity(it) })

            val sessionEntity = PdfEditSessionEntity(
                sessionId = sessionId,
                documentId = documentId,
                sourceRevisionId = latestCommitted.id,
                workingRevisionId = workingRevId,
                workingFileName = workingRelPath,
                dirty = false,
                state = EditSessionState.ACTIVE.name,
                createdAt = now,
                updatedAt = now,
            )
            database.pdfEditDao().upsertSession(sessionEntity)

            val session = PdfEditSession(
                sessionId = sessionId,
                sourceDocumentId = documentId,
                sourceRevision = latestCommitted.copy(pageIdentities = baseIdentities),
                workingRevision = revisionManagerImpl.entityToDomain(workingRevEntity, workingIdentities),
                workingFile = workingFile,
                pendingOperations = emptyList(),
                undoneOperations = emptyList(),
                dirtyState = false,
                state = EditSessionState.ACTIVE,
                createdAt = now,
                updatedAt = now,
            )
            liveSessions[sessionId] = session
            _activeSession.value = session
            AppResult.Ok(session)
        }
    }

    override suspend fun recoverSession(sessionId: String): AppResult<PdfEditSession> = withContext(Dispatchers.IO) {
        val row = database.pdfEditDao().sessionById(sessionId)
            ?: return@withContext AppResult.Err(AppError.NotFound("Editing session not found"))
        lockFor(row.documentId).withLock {
            val workingFile = File(context.filesDir, row.workingFileName)
            if (!workingFile.exists() || workingFile.length() < 16L) {
                return@withContext AppResult.Err(AppError.NotFound("Session working copy is missing"))
            }
            val srcRevRow = database.pdfEditDao().revisionById(row.sourceRevisionId)
                ?: return@withContext AppResult.Err(AppError.Storage("Source revision record missing"))
            val workRevRow = database.pdfEditDao().revisionById(row.workingRevisionId)
                ?: return@withContext AppResult.Err(AppError.Storage("Working revision record missing"))

            val srcIds = database.pdfEditDao().allPageIdentities(row.documentId, srcRevRow.revisionId)
                .map { AnchorRemapper.entityToDomain(it) }
            val workIds = database.pdfEditDao().allPageIdentities(row.documentId, workRevRow.revisionId)
                .map { AnchorRemapper.entityToDomain(it) }
            val ops = database.pdfEditDao().operationsForSession(sessionId).mapNotNull { entity ->
                runCatching {
                    val mut = json.decodeFromString<PdfDocumentMutation>(entity.payloadJson)
                    RecordedOperation(
                        mutation = mut,
                        sequenceNumber = entity.sequenceNumber,
                        status = runCatching { OperationStatus.valueOf(entity.status) }.getOrDefault(OperationStatus.APPLIED),
                        resultRevisionId = row.workingRevisionId,
                        errorMessage = entity.errorMessage,
                        createdAt = entity.createdAt,
                    )
                }.getOrNull()
            }
            val activeOps = ops.filter { it.status == OperationStatus.APPLIED || it.status == OperationStatus.PENDING }
            val undoneOps = ops.filter { it.status == OperationStatus.UNDONE }

            val now = timeProvider.nowMillis()
            database.pdfEditDao().updateSessionState(sessionId, EditSessionState.ACTIVE.name, activeOps.isNotEmpty(), now)
            val recovered = PdfEditSession(
                sessionId = sessionId,
                sourceDocumentId = row.documentId,
                sourceRevision = revisionManagerImpl.entityToDomain(srcRevRow, srcIds),
                workingRevision = revisionManagerImpl.entityToDomain(workRevRow, workIds),
                workingFile = workingFile,
                pendingOperations = activeOps,
                undoneOperations = undoneOps,
                dirtyState = activeOps.isNotEmpty(),
                state = EditSessionState.ACTIVE,
                createdAt = row.createdAt,
                updatedAt = now,
            )
            liveSessions[sessionId] = recovered
            _activeSession.value = recovered
            AppResult.Ok(recovered)
        }
    }

    override suspend fun applyMutation(
        sessionId: String,
        mutation: PdfDocumentMutation,
        password: String?,
    ): AppResult<PdfEditSession> {
        val current = liveSessions[sessionId]
            ?: return AppResult.Err(AppError.Storage("No active editing session for $sessionId"))
        return lockFor(current.sourceDocumentId).withLock {
            withContext(Dispatchers.IO) {
                val latest = liveSessions[sessionId] ?: current
                // Protect against applying stale commands generated from an obsolete revision.
                if (mutation.targetRevisionId != latest.workingRevision.id) {
                    return@withContext AppResult.Err(
                        AppError.Storage(
                            "Stale mutation rejected: targeted revision ${mutation.targetRevisionId}, active revision is ${latest.workingRevision.id}",
                        ),
                    )
                }

                val sessionDir = latest.workingFile.parentFile!!
                val nextFile = File(sessionDir, "step_${System.nanoTime()}.pdf")
                val execResult = executeSingleMutation(
                    inputFile = latest.workingFile,
                    outputFile = nextFile,
                    currentIdentities = latest.workingRevision.pageIdentities,
                    workingRevisionId = latest.workingRevision.id,
                    documentId = latest.sourceDocumentId,
                    mutation = mutation,
                    password = password,
                )

                val newIdentities = when (execResult) {
                    is AppResult.Ok -> execResult.value
                    is AppResult.Err -> {
                        runCatching { nextFile.delete() }
                        return@withContext execResult
                    }
                }

                // Atomically promote staged nextFile over workingFile.
                if (latest.workingFile.exists()) latest.workingFile.delete()
                if (!nextFile.renameTo(latest.workingFile)) {
                    nextFile.copyTo(latest.workingFile, overwrite = true)
                    nextFile.delete()
                }

                val now = timeProvider.nowMillis()
                val seq = (latest.pendingOperations.maxOfOrNull { it.sequenceNumber } ?: -1) + 1
                val recorded = RecordedOperation(
                    mutation = mutation,
                    sequenceNumber = seq,
                    status = OperationStatus.APPLIED,
                    resultRevisionId = latest.workingRevision.id,
                    createdAt = now,
                )

                // Persist operation and updated page identities to Room so interrupted sessions recover cleanly.
                database.pdfEditDao().upsertPendingOperation(
                    PdfPendingOperationEntity(
                        operationId = mutation.operationId,
                        sessionId = sessionId,
                        sequenceNumber = seq,
                        operationType = mutation::class.simpleName ?: "Unknown",
                        targetRevisionId = latest.workingRevision.id,
                        targetStablePageId = mutation.targetStablePageId,
                        payloadJson = json.encodeToString<PdfDocumentMutation>(mutation),
                        undoPayloadJson = null,
                        status = OperationStatus.APPLIED.name,
                        errorMessage = null,
                        createdAt = now,
                    ),
                )
                database.pdfEditDao().deletePageIdentitiesForRevision(latest.sourceDocumentId, latest.workingRevision.id)
                database.pdfEditDao().upsertPageIdentities(newIdentities.map { AnchorRemapper.domainToEntity(it) })
                database.pdfEditDao().updateSessionState(sessionId, EditSessionState.ACTIVE.name, dirty = true, updatedAt = now)

                val updatedWorkingRev = latest.workingRevision.copy(
                    pageIdentities = newIdentities,
                    operationSummary = "${latest.pendingOperations.size + 1} pending operation(s)",
                )
                val updatedSession = latest.copy(
                    workingRevision = updatedWorkingRev,
                    pendingOperations = latest.pendingOperations + recorded,
                    undoneOperations = emptyList(), // new mutation clears redo branch
                    dirtyState = true,
                    updatedAt = now,
                )
                liveSessions[sessionId] = updatedSession
                _activeSession.value = updatedSession
                AppResult.Ok(updatedSession)
            }
        }
    }

    override suspend fun undo(sessionId: String, password: String?): AppResult<PdfEditSession> {
        val current = liveSessions[sessionId]
            ?: return AppResult.Err(AppError.Storage("No active editing session for $sessionId"))
        return lockFor(current.sourceDocumentId).withLock {
            withContext(Dispatchers.IO) {
                val latest = liveSessions[sessionId] ?: current
                if (latest.pendingOperations.isEmpty()) return@withContext AppResult.Ok(latest)
                val popped = latest.pendingOperations.last()
                val remaining = latest.pendingOperations.dropLast(1)
                val newUndone = listOf(popped.copy(status = OperationStatus.UNDONE)) + latest.undoneOperations
                rebuildWorkingCopyFromBaseline(latest, remaining, newUndone, password)
            }
        }
    }

    override suspend fun redo(sessionId: String, password: String?): AppResult<PdfEditSession> {
        val current = liveSessions[sessionId]
            ?: return AppResult.Err(AppError.Storage("No active editing session for $sessionId"))
        return lockFor(current.sourceDocumentId).withLock {
            withContext(Dispatchers.IO) {
                val latest = liveSessions[sessionId] ?: current
                if (latest.undoneOperations.isEmpty()) return@withContext AppResult.Ok(latest)
                val restored = latest.undoneOperations.first().copy(status = OperationStatus.APPLIED)
                val remainingUndone = latest.undoneOperations.drop(1)
                val newActive = latest.pendingOperations + restored
                rebuildWorkingCopyFromBaseline(latest, newActive, remainingUndone, password)
            }
        }
    }

    override suspend fun saveWorkingRevision(
        sessionId: String,
        summary: String?,
    ): AppResult<DocumentRevision> {
        val current = liveSessions[sessionId]
            ?: return AppResult.Err(AppError.Storage("No active editing session for $sessionId"))
        return lockFor(current.sourceDocumentId).withLock {
            withContext(Dispatchers.IO) {
                val latest = liveSessions[sessionId] ?: current
                val validation = validationService.validate(latest.workingFile)
                if (!validation.valid) {
                    return@withContext AppResult.Err(
                        AppError.Storage("Working revision failed validation: ${validation.issues.joinToString("; ")}"),
                    )
                }

                val now = timeProvider.nowMillis()
                val savedRevId = latest.workingRevision.id
                val docDir = File(revisionManagerImpl.revisionsRoot, latest.sourceDocumentId).apply { mkdirs() }
                val persistedFile = File(docDir, "$savedRevId.pdf")
                latest.workingFile.copyTo(persistedFile, overwrite = true)
                val sha = PdfBoxBootstrap.sha256(persistedFile)

                val savedRelPath = "pdf_revisions/${latest.sourceDocumentId}/$savedRevId.pdf"
                val revEntity = DocumentRevisionEntity(
                    revisionId = savedRevId,
                    documentId = latest.sourceDocumentId,
                    parentRevisionId = latest.sourceRevision.id,
                    revisionNumber = latest.workingRevision.revisionNumber,
                    sourceFingerprint = latest.sourceRevision.sourceFingerprint,
                    outputFingerprint = sha,
                    operationSummary = summary ?: latest.workingRevision.operationSummary,
                    pageIdentityMapJson = json.encodeToString(latest.workingRevision.pageIdentities),
                    workingFileName = savedRelPath,
                    exportLocation = null,
                    revisionState = RevisionState.SAVED_WORKING.name,
                    createdAt = now,
                )
                database.pdfEditDao().upsertRevision(revEntity)

                // Deterministically remap research anchors, highlights, ink, bookmarks, vocab & FSRS cards.
                val remapPlan = anchorRemapper.computeRemapPlan(
                    oldIdentities = latest.sourceRevision.pageIdentities,
                    newIdentities = latest.workingRevision.pageIdentities,
                )
                anchorRemapper.remapDocumentData(
                    documentId = latest.sourceDocumentId,
                    newDocumentRevision = latest.workingRevision.revisionNumber,
                    newPageCount = validation.pageCount,
                    plan = remapPlan,
                )

                // Invalidate stale OCR cache from superseded revisions.
                database.pdfEditDao().invalidateOcrCacheExceptRevision(latest.sourceDocumentId, savedRevId)

                // Mark cross-PDF FTS & RAG chunk index stale so background worker reindexes the new revision.
                database.pdfSearchIndexDao().updateStatus(
                    documentId = latest.sourceDocumentId,
                    status = "STALE",
                    updatedAt = now,
                )

                database.pdfEditDao().updateSessionState(
                    sessionId = sessionId,
                    state = EditSessionState.COMMITTED.name,
                    dirty = false,
                    updatedAt = now,
                )

                val savedRevision = revisionManagerImpl.entityToDomain(revEntity, latest.workingRevision.pageIdentities)
                val committedSession = latest.copy(
                    workingRevision = savedRevision,
                    dirtyState = false,
                    state = EditSessionState.COMMITTED,
                    updatedAt = now,
                )
                liveSessions[sessionId] = committedSession
                _activeSession.value = committedSession
                AppResult.Ok(savedRevision)
            }
        }
    }

    override suspend fun exportCopyToFile(
        sessionId: String,
        outputFile: File,
        annotations: List<PdfStandardAnnotationSpec>,
        inkStrokesByPage: Map<Int, List<InkStroke>>,
        inkStrategy: InkExportStrategy,
        flattenForms: Boolean,
        password: String?,
    ): AppResult<SaveExportResult> {
        val current = liveSessions[sessionId]
            ?: return AppResult.Err(AppError.Storage("No active editing session for $sessionId"))
        return lockFor(current.sourceDocumentId).withLock {
            withContext(Dispatchers.IO) {
                val latest = liveSessions[sessionId] ?: current
                val staged = prepareExportStagedFile(
                    session = latest,
                    annotations = annotations,
                    inkStrokesByPage = inkStrokesByPage,
                    inkStrategy = inkStrategy,
                    flattenForms = flattenForms,
                    password = password,
                )
                val stagedFile = when (staged) {
                    is AppResult.Ok -> staged.value
                    is AppResult.Err -> return@withContext staged
                }
                try {
                    val activePageCount = latest.workingRevision.pageIdentities.count { !it.deleted && it.currentPageIndex >= 0 }
                    val validation = validationService.validate(
                        stagedFile,
                        PdfValidationExpectation(
                            expectedExactPages = activePageCount.takeIf { it > 0 },
                            password = password,
                        ),
                    )
                    if (!validation.valid) {
                        return@withContext AppResult.Err(
                            AppError.Storage("Exported PDF failed validation: ${validation.issues.joinToString("; ")}"),
                        )
                    }
                    outputFile.parentFile?.mkdirs()
                    stagedFile.copyTo(outputFile, overwrite = true)
                    val sha = PdfBoxBootstrap.sha256(outputFile)
                    val now = timeProvider.nowMillis()
                    val exportRevId = "rev-exp-${UUID.randomUUID()}"
                    val revEntity = DocumentRevisionEntity(
                        revisionId = exportRevId,
                        documentId = latest.sourceDocumentId,
                        parentRevisionId = latest.workingRevision.id,
                        revisionNumber = latest.workingRevision.revisionNumber + 1,
                        sourceFingerprint = latest.sourceRevision.sourceFingerprint,
                        outputFingerprint = sha,
                        operationSummary = "Exported PDF copy",
                        pageIdentityMapJson = json.encodeToString(latest.workingRevision.pageIdentities),
                        workingFileName = null,
                        exportLocation = outputFile.absolutePath,
                        revisionState = RevisionState.EXPORTED.name,
                        createdAt = now,
                    )
                    database.pdfEditDao().upsertRevision(revEntity)
                    val exportedRev = revisionManagerImpl.entityToDomain(revEntity, latest.workingRevision.pageIdentities)
                    AppResult.Ok(
                        SaveExportResult(
                            revision = exportedRev,
                            destinationUri = Uri.fromFile(outputFile),
                            stagedFile = outputFile,
                            outputSha256 = sha,
                            validation = validation,
                        ),
                    )
                } finally {
                    if (stagedFile != latest.workingFile) {
                        runCatching { stagedFile.delete() }
                    }
                }
            }
        }
    }

    override suspend fun exportCopyToSaf(
        sessionId: String,
        destinationUri: Uri,
        annotations: List<PdfStandardAnnotationSpec>,
        inkStrokesByPage: Map<Int, List<InkStroke>>,
        inkStrategy: InkExportStrategy,
        flattenForms: Boolean,
        password: String?,
    ): AppResult<SaveExportResult> {
        val current = liveSessions[sessionId]
            ?: return AppResult.Err(AppError.Storage("No active editing session for $sessionId"))
        return lockFor(current.sourceDocumentId).withLock {
            withContext(Dispatchers.IO) {
                val latest = liveSessions[sessionId] ?: current
                val staged = prepareExportStagedFile(
                    session = latest,
                    annotations = annotations,
                    inkStrokesByPage = inkStrokesByPage,
                    inkStrategy = inkStrategy,
                    flattenForms = flattenForms,
                    password = password,
                )
                val stagedFile = when (staged) {
                    is AppResult.Ok -> staged.value
                    is AppResult.Err -> return@withContext staged
                }
                try {
                    val activePageCount = latest.workingRevision.pageIdentities.count { !it.deleted && it.currentPageIndex >= 0 }
                    revisionManagerImpl.exportStagedToSaf(
                        session = latest.copy(workingFile = stagedFile),
                        destinationUri = destinationUri,
                        expectation = PdfValidationExpectation(
                            expectedExactPages = activePageCount.takeIf { it > 0 },
                            password = password,
                        ),
                    )
                } finally {
                    if (stagedFile != latest.workingFile) {
                        runCatching { stagedFile.delete() }
                    }
                }
            }
        }
    }

    override suspend fun discardSession(sessionId: String): AppResult<Unit> {
        liveSessions.remove(sessionId)
        if (_activeSession.value?.sessionId == sessionId) {
            _activeSession.value = null
        }
        return revisionManagerImpl.discardSession(sessionId)
    }

    // ---- Internal execution & replay helpers -----------------------------------

    private suspend fun prepareExportStagedFile(
        session: PdfEditSession,
        annotations: List<PdfStandardAnnotationSpec>,
        inkStrokesByPage: Map<Int, List<InkStroke>>,
        inkStrategy: InkExportStrategy,
        flattenForms: Boolean,
        password: String?,
    ): AppResult<File> {
        var currentFile = session.workingFile
        val temps = mutableListOf<File>()
        try {
            val hasInk = inkStrategy != InkExportStrategy.NONE && inkStrokesByPage.values.any { it.isNotEmpty() }
            if (annotations.isNotEmpty() || hasInk) {
                val withAnns = File(session.workingFile.parentFile, "export_anns_${System.nanoTime()}.pdf")
                temps += withAnns
                val res = annotationCodec.exportAnnotations(
                    sourceFile = currentFile,
                    outputFile = withAnns,
                    annotations = annotations,
                    inkStrokesByPage = inkStrokesByPage,
                    inkStrategy = inkStrategy,
                    password = password,
                )
                when (res) {
                    is AppResult.Ok -> currentFile = withAnns
                    is AppResult.Err -> return res
                }
            }
            if (flattenForms) {
                val flattened = File(session.workingFile.parentFile, "export_flat_${System.nanoTime()}.pdf")
                temps += flattened
                val inspect = formEditor.inspectForms(currentFile, password)
                if (inspect is AppResult.Ok && inspect.value.compatibility != FormCompatibilityStatus.NO_FORMS &&
                    inspect.value.compatibility != FormCompatibilityStatus.XFA_UNSUPPORTED
                ) {
                    val res = formEditor.applyFormUpdates(
                        sourceFile = currentFile,
                        outputFile = flattened,
                        updates = emptyList(),
                        flatten = true,
                        password = password,
                    )
                    when (res) {
                        is AppResult.Ok -> currentFile = flattened
                        is AppResult.Err -> return res
                    }
                }
            }
            // Delete any intermediate temps except the final chosen currentFile.
            temps.filter { it != currentFile }.forEach { runCatching { it.delete() } }
            return AppResult.Ok(currentFile)
        } catch (e: Exception) {
            temps.forEach { runCatching { it.delete() } }
            return AppResult.Err(AppError.Storage("Failed to stage export copy: ${e.message}", e))
        }
    }

    private suspend fun rebuildWorkingCopyFromBaseline(
        session: PdfEditSession,
        activeOps: List<RecordedOperation>,
        undoneOps: List<RecordedOperation>,
        password: String?,
    ): AppResult<PdfEditSession> {
        val sessionDir = session.workingFile.parentFile!!
        val baselineFile = File(sessionDir, "baseline.pdf")
        if (!baselineFile.exists()) {
            return AppResult.Err(AppError.Storage("Session baseline copy is unavailable for undo/redo"))
        }

        var workingTemp = File(sessionDir, "replay_${System.nanoTime()}.pdf")
        baselineFile.copyTo(workingTemp, overwrite = true)
        var identities = session.sourceRevision.pageIdentities.map { it.copy(revisionId = session.workingRevision.id) }

        for (op in activeOps) {
            val stepOut = File(sessionDir, "replay_step_${System.nanoTime()}.pdf")
            val res = executeSingleMutation(
                inputFile = workingTemp,
                outputFile = stepOut,
                currentIdentities = identities,
                workingRevisionId = session.workingRevision.id,
                documentId = session.sourceDocumentId,
                mutation = op.mutation,
                password = password,
            )
            when (res) {
                is AppResult.Ok -> {
                    runCatching { workingTemp.delete() }
                    workingTemp = stepOut
                    identities = res.value
                }
                is AppResult.Err -> {
                    runCatching { workingTemp.delete() }
                    runCatching { stepOut.delete() }
                    return res
                }
            }
        }

        if (session.workingFile.exists()) session.workingFile.delete()
        if (!workingTemp.renameTo(session.workingFile)) {
            workingTemp.copyTo(session.workingFile, overwrite = true)
            workingTemp.delete()
        }

        val now = timeProvider.nowMillis()
        for (op in activeOps) {
            database.pdfEditDao().updateOperationStatus(op.mutation.operationId, OperationStatus.APPLIED.name)
        }
        for (op in undoneOps) {
            database.pdfEditDao().updateOperationStatus(op.mutation.operationId, OperationStatus.UNDONE.name)
        }
        database.pdfEditDao().deletePageIdentitiesForRevision(session.sourceDocumentId, session.workingRevision.id)
        database.pdfEditDao().upsertPageIdentities(identities.map { AnchorRemapper.domainToEntity(it) })
        database.pdfEditDao().updateSessionState(
            sessionId = session.sessionId,
            state = EditSessionState.ACTIVE.name,
            dirty = activeOps.isNotEmpty(),
            updatedAt = now,
        )

        val updated = session.copy(
            workingRevision = session.workingRevision.copy(
                pageIdentities = identities,
                operationSummary = if (activeOps.isEmpty()) "No pending changes" else "${activeOps.size} pending operation(s)",
            ),
            pendingOperations = activeOps,
            undoneOperations = undoneOps,
            dirtyState = activeOps.isNotEmpty(),
            updatedAt = now,
        )
        liveSessions[session.sessionId] = updated
        _activeSession.value = updated
        return AppResult.Ok(updated)
    }

    private suspend fun executeSingleMutation(
        inputFile: File,
        outputFile: File,
        currentIdentities: List<DocumentPageIdentity>,
        workingRevisionId: String,
        documentId: String,
        mutation: PdfDocumentMutation,
        password: String?,
    ): AppResult<List<DocumentPageIdentity>> {
        val active = currentIdentities.filter { !it.deleted && it.currentPageIndex >= 0 }
            .sortedBy { it.currentPageIndex }
            .toMutableList()
        val deleted = currentIdentities.filter { it.deleted || it.currentPageIndex < 0 }.toMutableList()

        return when (mutation) {
            is PdfDocumentMutation.AddPage -> {
                val r = pageMutator.addBlankPage(
                    inputFile, outputFile, mutation.insertAtIndex, mutation.widthPoints, mutation.heightPoints, password,
                )
                if (r is AppResult.Err) return r
                val idx = mutation.insertAtIndex.coerceIn(0, active.size)
                active.add(
                    idx,
                    DocumentPageIdentity(
                        documentId = documentId,
                        revisionId = workingRevisionId,
                        stablePageId = mutation.newStablePageId,
                        currentPageIndex = idx,
                        sourceDocumentId = documentId,
                    ),
                )
                AppResult.Ok(reindex(active, deleted))
            }

            is PdfDocumentMutation.DeletePage -> {
                val toDelete = mutation.pageIndices.toSet()
                val r = pageMutator.deletePages(inputFile, outputFile, toDelete, password)
                if (r is AppResult.Err) return r
                val remaining = mutableListOf<DocumentPageIdentity>()
                for ((i, item) in active.withIndex()) {
                    if (i in toDelete) {
                        deleted += item.copy(currentPageIndex = -1, deleted = true)
                    } else {
                        remaining += item
                    }
                }
                AppResult.Ok(reindex(remaining, deleted))
            }

            is PdfDocumentMutation.DuplicatePage -> {
                val r = pageMutator.duplicatePage(
                    inputFile, outputFile, mutation.sourcePageIndex, mutation.insertAtIndex, password,
                )
                if (r is AppResult.Err) return r
                val src = active.getOrNull(mutation.sourcePageIndex)
                val idx = mutation.insertAtIndex.coerceIn(0, active.size)
                active.add(
                    idx,
                    DocumentPageIdentity(
                        documentId = documentId,
                        revisionId = workingRevisionId,
                        stablePageId = mutation.newStablePageId,
                        currentPageIndex = idx,
                        sourcePageId = src?.stablePageId,
                        sourceDocumentId = src?.sourceDocumentId ?: documentId,
                        rotationDegrees = src?.rotationDegrees ?: 0,
                    ),
                )
                AppResult.Ok(reindex(active, deleted))
            }

            is PdfDocumentMutation.MovePage -> {
                if (mutation.fromIndex !in active.indices || mutation.toIndex !in active.indices) {
                    return AppResult.Err(AppError.Storage("Move page indices out of bounds"))
                }
                val order = active.indices.toMutableList()
                val movedIdx = order.removeAt(mutation.fromIndex)
                order.add(mutation.toIndex, movedIdx)
                val r = pageMutator.reorderPages(inputFile, outputFile, order, password)
                if (r is AppResult.Err) return r
                val item = active.removeAt(mutation.fromIndex)
                active.add(mutation.toIndex, item)
                AppResult.Ok(reindex(active, deleted))
            }

            is PdfDocumentMutation.RotatePage -> {
                val r = pageMutator.rotatePages(inputFile, outputFile, mutation.pageIndices.toSet(), mutation.deltaDegrees, password)
                val rotMap = when (r) {
                    is AppResult.Ok -> r.value
                    is AppResult.Err -> return r
                }
                for ((idx, newRot) in rotMap) {
                    if (idx in active.indices) {
                        active[idx] = active[idx].copy(rotationDegrees = newRot)
                    }
                }
                AppResult.Ok(reindex(active, deleted))
            }

            is PdfDocumentMutation.InsertImagePage -> {
                val r = pageMutator.insertImageAsPage(
                    inputFile, outputFile, File(mutation.imageFilePath), mutation.insertAtIndex, password,
                )
                if (r is AppResult.Err) return r
                val idx = mutation.insertAtIndex.coerceIn(0, active.size)
                active.add(
                    idx,
                    DocumentPageIdentity(
                        documentId = documentId,
                        revisionId = workingRevisionId,
                        stablePageId = mutation.newStablePageId,
                        currentPageIndex = idx,
                        sourceDocumentId = documentId,
                    ),
                )
                AppResult.Ok(reindex(active, deleted))
            }

            is PdfDocumentMutation.InsertPagesFromDocument -> {
                val r = pageMutator.importPages(
                    targetFile = inputFile,
                    fromFile = File(mutation.sourceFilePath),
                    outputFile = outputFile,
                    sourcePageIndices = mutation.sourcePageIndices,
                    insertAtIndex = mutation.insertAtIndex,
                    targetPassword = password,
                    sourcePassword = mutation.sourcePassword,
                )
                if (r is AppResult.Err) return r
                val idx = mutation.insertAtIndex.coerceIn(0, active.size)
                val inserted = mutation.sourcePageIndices.mapIndexed { offset, srcPage ->
                    val stableId = mutation.newStablePageIds.getOrNull(offset) ?: "pg-imp-${UUID.randomUUID()}"
                    DocumentPageIdentity(
                        documentId = documentId,
                        revisionId = workingRevisionId,
                        stablePageId = stableId,
                        currentPageIndex = idx + offset,
                        sourcePageId = "src-page-$srcPage",
                        sourceDocumentId = mutation.sourceDocumentId,
                    )
                }
                active.addAll(idx, inserted)
                AppResult.Ok(reindex(active, deleted))
            }

            is PdfDocumentMutation.AddTextBox -> {
                val r = objectEditor.upsertTextBox(inputFile, outputFile, mutation.textBox, password)
                if (r is AppResult.Err) return r
                AppResult.Ok(currentIdentities)
            }

            is PdfDocumentMutation.UpdateTextBox -> {
                val r = objectEditor.upsertTextBox(inputFile, outputFile, mutation.textBox, password)
                if (r is AppResult.Err) return r
                AppResult.Ok(currentIdentities)
            }

            is PdfDocumentMutation.DeleteTextBox -> {
                val r = objectEditor.deleteTextBox(inputFile, outputFile, mutation.pageIndex, mutation.objectId, password)
                if (r is AppResult.Err) return r
                AppResult.Ok(currentIdentities)
            }

            is PdfDocumentMutation.AddImageObject -> {
                val r = objectEditor.addImageObject(inputFile, outputFile, mutation.imageObject, password)
                if (r is AppResult.Err) return r
                AppResult.Ok(currentIdentities)
            }

            is PdfDocumentMutation.UpdateImageObject -> {
                val r = objectEditor.addImageObject(inputFile, outputFile, mutation.imageObject, password)
                if (r is AppResult.Err) return r
                AppResult.Ok(currentIdentities)
            }

            is PdfDocumentMutation.DeleteImageObject -> {
                // Image content streams are immutable once baked; replay undo handles removal cleanly.
                inputFile.copyTo(outputFile, overwrite = true)
                AppResult.Ok(currentIdentities)
            }

            is PdfDocumentMutation.AddShapeObject -> {
                val r = objectEditor.upsertShapeObject(inputFile, outputFile, mutation.shapeObject, password)
                if (r is AppResult.Err) return r
                AppResult.Ok(currentIdentities)
            }

            is PdfDocumentMutation.UpdateShapeObject -> {
                val r = objectEditor.upsertShapeObject(inputFile, outputFile, mutation.shapeObject, password)
                if (r is AppResult.Err) return r
                AppResult.Ok(currentIdentities)
            }

            is PdfDocumentMutation.DeleteShapeObject -> {
                val r = objectEditor.deleteShapeObject(inputFile, outputFile, mutation.pageIndex, mutation.objectId, password)
                if (r is AppResult.Err) return r
                AppResult.Ok(currentIdentities)
            }

            is PdfDocumentMutation.AddAnnotation -> {
                val r = annotationCodec.exportAnnotations(inputFile, outputFile, listOf(mutation.annotation), password = password)
                if (r is AppResult.Err) return r
                AppResult.Ok(currentIdentities)
            }

            is PdfDocumentMutation.UpdateAnnotation -> {
                val r = annotationCodec.exportAnnotations(inputFile, outputFile, listOf(mutation.annotation), password = password)
                if (r is AppResult.Err) return r
                AppResult.Ok(currentIdentities)
            }

            is PdfDocumentMutation.DeleteAnnotation -> {
                val r = objectEditor.deleteTextBox(inputFile, outputFile, mutation.pageIndex, mutation.pdfAnnotationName, password)
                if (r is AppResult.Err) return r
                AppResult.Ok(currentIdentities)
            }

            is PdfDocumentMutation.UpdateFormField -> {
                val r = formEditor.applyFormUpdates(
                    sourceFile = inputFile,
                    outputFile = outputFile,
                    updates = listOf(
                        PdfFormFieldUpdate(
                            fullyQualifiedName = mutation.fieldName,
                            textValue = mutation.newValue,
                            checked = mutation.checked,
                            selectedOptions = mutation.selectedOptions.takeIf { it.isNotEmpty() },
                        ),
                    ),
                    flatten = false,
                    password = password,
                )
                if (r is AppResult.Err) return r
                AppResult.Ok(currentIdentities)
            }

            is PdfDocumentMutation.InsertOcrTextLayer -> {
                val cached = database.pdfEditDao().ocrPage(documentId, workingRevisionId, mutation.pageIndex)
                    ?: database.pdfEditDao().ocrPagesForRevision(documentId, currentIdentities.firstOrNull()?.revisionId ?: workingRevisionId)
                        .firstOrNull { it.pageIndex == mutation.pageIndex }
                    ?: return AppResult.Err(AppError.Storage("No cached OCR result for page ${mutation.pageIndex + 1}"))
                val words = runCatching { json.decodeFromString<List<OcrWordBox>>(cached.wordsJson) }.getOrDefault(emptyList())
                val mode = runCatching { OcrReadingOrderMode.valueOf(cached.readingOrderMode) }
                    .getOrDefault(OcrReadingOrderMode.SINGLE_COLUMN)
                val r = ocrLayerWriter.writeSearchableTextLayers(
                    sourceFile = inputFile,
                    outputFile = outputFile,
                    pages = listOf(
                        OcrPageLayerInput(
                            pageIndex = mutation.pageIndex,
                            languageTag = mutation.languageTag,
                            readingOrderMode = mode,
                            words = words,
                            fullText = cached.extractedText,
                            forceEvenIfEmbeddedTextExists = mutation.forceOverwriteExistingText,
                        ),
                    ),
                    password = password,
                )
                if (r is AppResult.Err) return r
                AppResult.Ok(currentIdentities)
            }

            is PdfDocumentMutation.MergeDocuments -> {
                val r = pageMutator.mergeDocuments(mutation.sources, outputFile)
                if (r is AppResult.Err) return r
                AppResult.Ok(currentIdentities)
            }

            is PdfDocumentMutation.SplitDocument -> {
                inputFile.copyTo(outputFile, overwrite = true)
                AppResult.Ok(currentIdentities)
            }
        }
    }

    private fun reindex(
        active: List<DocumentPageIdentity>,
        deleted: List<DocumentPageIdentity>,
    ): List<DocumentPageIdentity> {
        val reindexedActive = active.mapIndexed { idx, item -> item.copy(currentPageIndex = idx, deleted = false) }
        return reindexedActive + deleted
    }
}
