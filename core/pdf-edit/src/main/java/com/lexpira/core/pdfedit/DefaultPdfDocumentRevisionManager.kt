package com.lexpira.core.pdfedit

import android.content.Context
import android.net.Uri
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.DocumentRevisionEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Manages non-destructive document revisions, working-copy storage under app-private storage,
 * interrupted editing session recovery, and staged verified export via Android SAF.
 *
 * Storage safety rules (Master Prompt §7 & §28):
 * - Original PDFs are NEVER overwritten silently.
 * - All exports validate a fully flushed app-controlled staging file before streaming to SAF.
 * - Never claims atomic replacement across external SAF/cloud providers.
 */
@Singleton
class DefaultPdfDocumentRevisionManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: LexpiraDatabase,
    private val validator: PdfValidationService,
    private val timeProvider: TimeProvider,
) : PdfDocumentRevisionManager {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    internal val revisionsRoot: File
        get() = File(context.filesDir, "pdf_revisions").apply { mkdirs() }

    internal val sessionsRoot: File
        get() = File(context.filesDir, "pdf_edit_sessions").apply { mkdirs() }

    override suspend fun ensureOriginalRevision(
        documentId: String,
        sourceFile: File,
        pageCount: Int,
    ): AppResult<DocumentRevision> = withContext(Dispatchers.IO) {
        val existing = database.pdfEditDao().originalRevision(documentId)
        if (existing != null) {
            val identities = database.pdfEditDao()
                .allPageIdentities(documentId, existing.revisionId)
                .map { AnchorRemapper.entityToDomain(it) }
            if (identities.isEmpty() && pageCount > 0) {
                val seeded = (0 until pageCount).map { idx ->
                    DocumentPageIdentity(
                        documentId = documentId,
                        revisionId = existing.revisionId,
                        stablePageId = "pg-$documentId-$idx",
                        currentPageIndex = idx,
                        sourceDocumentId = documentId,
                    )
                }
                database.pdfEditDao().upsertPageIdentities(seeded.map { AnchorRemapper.domainToEntity(it) })
                return@withContext AppResult.Ok(entityToDomain(existing, seeded))
            }
            return@withContext AppResult.Ok(entityToDomain(existing, identities))
        }

        val sha = if (sourceFile.exists() && sourceFile.isFile) PdfBoxBootstrap.sha256(sourceFile) else ""
        val now = timeProvider.nowMillis()
        val revId = "rev-orig-$documentId"
        val docEntity = database.documentDao().getById(documentId)
        val revEntity = DocumentRevisionEntity(
            revisionId = revId,
            documentId = documentId,
            parentRevisionId = null,
            revisionNumber = docEntity?.documentRevision ?: 0,
            sourceFingerprint = sha,
            outputFingerprint = sha.ifEmpty { null },
            operationSummary = "Original imported document",
            pageIdentityMapJson = "[]",
            workingFileName = null,
            exportLocation = null,
            revisionState = RevisionState.ORIGINAL.name,
            createdAt = docEntity?.addedAt ?: now,
        )
        val identities = (0 until pageCount.coerceAtLeast(0)).map { idx ->
            DocumentPageIdentity(
                documentId = documentId,
                revisionId = revId,
                stablePageId = "pg-$documentId-$idx",
                currentPageIndex = idx,
                sourceDocumentId = documentId,
            )
        }
        database.pdfEditDao().upsertRevision(revEntity)
        if (identities.isNotEmpty()) {
            database.pdfEditDao().upsertPageIdentities(identities.map { AnchorRemapper.domainToEntity(it) })
        }
        AppResult.Ok(entityToDomain(revEntity, identities))
    }

    override suspend fun revisionsFor(documentId: String): List<DocumentRevision> {
        val rows = database.pdfEditDao().revisionsForDocument(documentId)
        return rows.map { row ->
            val ids = database.pdfEditDao()
                .allPageIdentities(documentId, row.revisionId)
                .map { AnchorRemapper.entityToDomain(it) }
            entityToDomain(row, ids)
        }
    }

    override fun observeRevisions(documentId: String): Flow<List<DocumentRevision>> =
        database.pdfEditDao().observeRevisionsForDocument(documentId).map { rows ->
            rows.map { row -> entityToDomain(row, emptyList()) }
        }

    override suspend fun activePageIdentities(
        documentId: String,
        revisionId: String,
    ): List<DocumentPageIdentity> = database.pdfEditDao()
        .activePageIdentities(documentId, revisionId)
        .map { AnchorRemapper.entityToDomain(it) }

    override suspend fun findInterruptedSessions(documentId: String): List<InterruptedSessionInfo> =
        withContext(Dispatchers.IO) {
            val sessions = database.pdfEditDao().recoverableSessions(documentId)
            sessions.mapNotNull { s ->
                val workFile = File(context.filesDir, s.workingFileName)
                if (!workFile.exists() || workFile.length() < 16L) {
                    null
                } else {
                    val ops = database.pdfEditDao().operationsForSession(s.sessionId)
                    val activeOps = ops.count {
                        it.status == OperationStatus.APPLIED.name || it.status == OperationStatus.PENDING.name
                    }
                    if (s.dirty || activeOps > 0) {
                        InterruptedSessionInfo(
                            sessionId = s.sessionId,
                            documentId = s.documentId,
                            workingFile = workFile,
                            pendingOperationCount = activeOps,
                            lastUpdatedAt = s.updatedAt,
                        )
                    } else {
                        null
                    }
                }
            }
        }

    override suspend fun discardSession(sessionId: String): AppResult<Unit> = withContext(Dispatchers.IO) {
        val session = database.pdfEditDao().sessionById(sessionId)
            ?: return@withContext AppResult.Ok(Unit)
        val now = timeProvider.nowMillis()
        database.pdfEditDao().updateSessionState(
            sessionId = sessionId,
            state = EditSessionState.DISCARDED.name,
            dirty = false,
            updatedAt = now,
        )
        database.pdfEditDao().updateRevisionState(session.workingRevisionId, RevisionState.DISCARDED.name)
        val sessionDir = File(sessionsRoot, sessionId)
        runCatching { if (sessionDir.exists()) sessionDir.deleteRecursively() }
        AppResult.Ok(Unit)
    }

    override suspend fun exportStagedToSaf(
        session: PdfEditSession,
        destinationUri: Uri,
        expectation: PdfValidationExpectation,
    ): AppResult<SaveExportResult> = withContext(Dispatchers.IO) {
        val stagedFile = session.workingFile
        if (!stagedFile.exists() || !stagedFile.isFile) {
            return@withContext AppResult.Err(AppError.Storage("Staged working PDF is missing"))
        }

        // Refuse overwriting the source document URI directly via SAF Save As.
        val docRow = database.documentDao().getById(session.sourceDocumentId)
        if (docRow != null && docRow.sourceUri == destinationUri.toString()) {
            return@withContext AppResult.Err(
                AppError.Storage("Export destination must differ from the original source document URI"),
            )
        }

        val validation = validator.validate(stagedFile, expectation)
        if (!validation.valid) {
            return@withContext AppResult.Err(
                AppError.Storage("Staged PDF failed validation before SAF publish: ${validation.issues.joinToString("; ")}"),
            )
        }

        val sha = PdfBoxBootstrap.sha256(stagedFile)
        try {
            val outStream = context.contentResolver.openOutputStream(destinationUri, "wt")
                ?: context.contentResolver.openOutputStream(destinationUri)
                ?: return@withContext AppResult.Err(AppError.Storage("Could not open destination URI for writing"))
            outStream.use { os ->
                FileInputStream(stagedFile).use { input ->
                    input.copyTo(os, bufferSize = 32 * 1024)
                }
                os.flush()
            }
        } catch (e: Exception) {
            return@withContext AppResult.Err(
                AppError.Storage("SAF export write failed; previous valid document remains intact: ${e.message}", e),
            )
        }

        val now = timeProvider.nowMillis()
        val exportRevId = "rev-exp-${UUID.randomUUID()}"
        val exportRevNum = session.workingRevision.revisionNumber + 1
        val exportRevEntity = DocumentRevisionEntity(
            revisionId = exportRevId,
            documentId = session.sourceDocumentId,
            parentRevisionId = session.workingRevision.id,
            revisionNumber = exportRevNum,
            sourceFingerprint = session.sourceRevision.sourceFingerprint,
            outputFingerprint = sha,
            operationSummary = "Exported PDF copy (${session.pendingOperations.size} operation(s))",
            pageIdentityMapJson = json.encodeToString(session.workingRevision.pageIdentities),
            workingFileName = null,
            exportLocation = destinationUri.toString(),
            revisionState = RevisionState.EXPORTED.name,
            createdAt = now,
        )
        database.pdfEditDao().upsertRevision(exportRevEntity)
        val exportedIdentities = session.workingRevision.pageIdentities.map { it.copy(revisionId = exportRevId) }
        if (exportedIdentities.isNotEmpty()) {
            database.pdfEditDao().upsertPageIdentities(exportedIdentities.map { AnchorRemapper.domainToEntity(it) })
        }

        AppResult.Ok(
            SaveExportResult(
                revision = entityToDomain(exportRevEntity, exportedIdentities),
                destinationUri = destinationUri,
                stagedFile = stagedFile,
                outputSha256 = sha,
                validation = validation,
                safAtomicityWarning = "Saved to chosen Storage Access Framework destination. External/cloud document providers do not guarantee atomic rollback.",
            ),
        )
    }

    internal fun entityToDomain(
        e: DocumentRevisionEntity,
        identities: List<DocumentPageIdentity>,
    ): DocumentRevision = DocumentRevision(
        id = e.revisionId,
        documentId = e.documentId,
        parentRevisionId = e.parentRevisionId,
        revisionNumber = e.revisionNumber,
        sourceFingerprint = e.sourceFingerprint,
        outputFingerprint = e.outputFingerprint,
        createdAt = e.createdAt,
        operationSummary = e.operationSummary,
        pageIdentities = identities,
        workingFile = e.workingFileName?.let { File(context.filesDir, it) },
        exportLocation = e.exportLocation,
        revisionState = runCatching { RevisionState.valueOf(e.revisionState) }.getOrDefault(RevisionState.WORKING),
    )
}
