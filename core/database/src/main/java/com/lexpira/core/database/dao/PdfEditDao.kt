package com.lexpira.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.lexpira.core.database.entity.DocumentPageIdentityEntity
import com.lexpira.core.database.entity.DocumentRevisionEntity
import com.lexpira.core.database.entity.ImportedPdfAnnotationEntity
import com.lexpira.core.database.entity.OcrPageCacheEntity
import com.lexpira.core.database.entity.PdfEditSessionEntity
import com.lexpira.core.database.entity.PdfPendingOperationEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PdfEditDao {

    // ---- Document revisions ----------------------------------------------------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRevision(revision: DocumentRevisionEntity)

    @Query("SELECT * FROM document_revisions WHERE revisionId = :revisionId")
    suspend fun revisionById(revisionId: String): DocumentRevisionEntity?

    @Query("SELECT * FROM document_revisions WHERE documentId = :documentId ORDER BY revisionNumber DESC, createdAt DESC")
    suspend fun revisionsForDocument(documentId: String): List<DocumentRevisionEntity>

    @Query("SELECT * FROM document_revisions WHERE documentId = :documentId ORDER BY revisionNumber DESC, createdAt DESC")
    fun observeRevisionsForDocument(documentId: String): Flow<List<DocumentRevisionEntity>>

    @Query("SELECT * FROM document_revisions WHERE documentId = :documentId AND revisionState = 'ORIGINAL' LIMIT 1")
    suspend fun originalRevision(documentId: String): DocumentRevisionEntity?

    @Query(
        "SELECT * FROM document_revisions WHERE documentId = :documentId " +
            "AND revisionState IN ('ORIGINAL', 'SAVED_WORKING', 'EXPORTED', 'RECOVERED') " +
            "ORDER BY revisionNumber DESC, createdAt DESC LIMIT 1",
    )
    suspend fun latestCommittedRevision(documentId: String): DocumentRevisionEntity?

    @Query("UPDATE document_revisions SET revisionState = :state WHERE revisionId = :revisionId")
    suspend fun updateRevisionState(revisionId: String, state: String)

    // ---- Stable page identities ------------------------------------------------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPageIdentities(identities: List<DocumentPageIdentityEntity>)

    @Query(
        "SELECT * FROM document_page_identities WHERE documentId = :documentId AND revisionId = :revisionId " +
            "AND deleted = 0 ORDER BY currentPageIndex ASC",
    )
    suspend fun activePageIdentities(documentId: String, revisionId: String): List<DocumentPageIdentityEntity>

    @Query(
        "SELECT * FROM document_page_identities WHERE documentId = :documentId AND revisionId = :revisionId " +
            "ORDER BY deleted ASC, currentPageIndex ASC",
    )
    suspend fun allPageIdentities(documentId: String, revisionId: String): List<DocumentPageIdentityEntity>

    @Query("DELETE FROM document_page_identities WHERE documentId = :documentId AND revisionId = :revisionId")
    suspend fun deletePageIdentitiesForRevision(documentId: String, revisionId: String)

    // ---- Edit sessions & pending operations ------------------------------------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSession(session: PdfEditSessionEntity)

    @Query("SELECT * FROM pdf_edit_sessions WHERE sessionId = :sessionId")
    suspend fun sessionById(sessionId: String): PdfEditSessionEntity?

    @Query(
        "SELECT * FROM pdf_edit_sessions WHERE documentId = :documentId " +
            "AND state IN ('ACTIVE', 'INTERRUPTED') ORDER BY updatedAt DESC",
    )
    suspend fun recoverableSessions(documentId: String): List<PdfEditSessionEntity>

    @Query(
        "SELECT * FROM pdf_edit_sessions WHERE state IN ('ACTIVE', 'INTERRUPTED') ORDER BY updatedAt DESC",
    )
    suspend fun allRecoverableSessions(): List<PdfEditSessionEntity>

    @Query("UPDATE pdf_edit_sessions SET state = :state, dirty = :dirty, updatedAt = :updatedAt WHERE sessionId = :sessionId")
    suspend fun updateSessionState(sessionId: String, state: String, dirty: Boolean, updatedAt: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPendingOperation(operation: PdfPendingOperationEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPendingOperations(operations: List<PdfPendingOperationEntity>)

    @Query("SELECT * FROM pdf_pending_operations WHERE sessionId = :sessionId ORDER BY sequenceNumber ASC")
    suspend fun operationsForSession(sessionId: String): List<PdfPendingOperationEntity>

    @Query("UPDATE pdf_pending_operations SET status = :status, errorMessage = :errorMessage WHERE operationId = :operationId")
    suspend fun updateOperationStatus(operationId: String, status: String, errorMessage: String? = null)

    @Query("DELETE FROM pdf_pending_operations WHERE sessionId = :sessionId")
    suspend fun deleteOperationsForSession(sessionId: String)

    // ---- Imported third-party PDF annotations ----------------------------------

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertImportedAnnotation(entry: ImportedPdfAnnotationEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertImportedAnnotation(entry: ImportedPdfAnnotationEntity)

    @Query("SELECT * FROM imported_pdf_annotations WHERE documentId = :documentId ORDER BY pageIndex ASC, importedAt ASC")
    suspend fun importedAnnotationsForDocument(documentId: String): List<ImportedPdfAnnotationEntity>

    @Query("SELECT * FROM imported_pdf_annotations WHERE documentId = :documentId AND pdfFingerprint = :fingerprint LIMIT 1")
    suspend fun importedAnnotationByFingerprint(documentId: String, fingerprint: String): ImportedPdfAnnotationEntity?

    @Query("SELECT * FROM imported_pdf_annotations WHERE documentId = :documentId AND pdfAnnotationName = :pdfName LIMIT 1")
    suspend fun importedAnnotationByPdfName(documentId: String, pdfName: String): ImportedPdfAnnotationEntity?

    @Query("UPDATE imported_pdf_annotations SET pageIndex = :newPageIndex WHERE importId = :importId")
    suspend fun updateImportedAnnotationPage(importId: String, newPageIndex: Int)

    // ---- Revision-scoped OCR page cache ----------------------------------------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOcrPage(entry: OcrPageCacheEntity)

    @Query(
        "SELECT * FROM ocr_page_cache WHERE documentId = :documentId AND revisionId = :revisionId " +
            "AND pageIndex = :pageIndex ORDER BY updatedAt DESC LIMIT 1",
    )
    suspend fun ocrPage(documentId: String, revisionId: String, pageIndex: Int): OcrPageCacheEntity?

    @Query(
        "SELECT * FROM ocr_page_cache WHERE documentId = :documentId AND revisionId = :revisionId " +
            "ORDER BY pageIndex ASC",
    )
    suspend fun ocrPagesForRevision(documentId: String, revisionId: String): List<OcrPageCacheEntity>

    @Query(
        "SELECT * FROM ocr_page_cache WHERE documentId = :documentId ORDER BY pageIndex ASC, updatedAt DESC",
    )
    fun observeOcrPagesForDocument(documentId: String): Flow<List<OcrPageCacheEntity>>

    @Query("DELETE FROM ocr_page_cache WHERE documentId = :documentId AND revisionId != :keepRevisionId")
    suspend fun invalidateOcrCacheExceptRevision(documentId: String, keepRevisionId: String)

    @Query("SELECT * FROM document_revisions ORDER BY createdAt ASC")
    suspend fun allRevisions(): List<DocumentRevisionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRevisions(revisions: List<DocumentRevisionEntity>)

    @Query("SELECT * FROM document_page_identities ORDER BY documentId ASC, revisionId ASC, currentPageIndex ASC")
    suspend fun allPageIdentitiesForAllDocuments(): List<DocumentPageIdentityEntity>

    @Query("SELECT * FROM imported_pdf_annotations ORDER BY importedAt ASC")
    suspend fun allImportedAnnotations(): List<ImportedPdfAnnotationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertImportedAnnotations(entries: List<ImportedPdfAnnotationEntity>)

    @Query("DELETE FROM document_revisions")
    suspend fun deleteAllRevisions()

    @Query("DELETE FROM imported_pdf_annotations")
    suspend fun deleteAllImportedAnnotations()

    @Query("DELETE FROM ocr_page_cache WHERE documentId = :documentId")
    suspend fun clearOcrCacheForDocument(documentId: String)
}
