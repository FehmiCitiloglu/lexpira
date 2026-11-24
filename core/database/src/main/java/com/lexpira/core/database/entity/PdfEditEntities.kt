package com.lexpira.core.database.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Phase 7 (Master Prompt Phase 6) PDF editing, document revisions, stable page identities,
 * pending operations, third-party PDF annotation provenance, and revision-scoped OCR cache.
 */

@Entity(
    tableName = "document_revisions",
    indices = [
        Index("documentId"),
        Index(value = ["documentId", "revisionNumber"]),
        Index(value = ["documentId", "revisionState"]),
    ],
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["documentId"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class DocumentRevisionEntity(
    @PrimaryKey val revisionId: String,
    val documentId: String,
    val parentRevisionId: String?,
    val revisionNumber: Int,
    /** SHA-256 of the source PDF bytes this revision was derived from. */
    val sourceFingerprint: String,
    /** SHA-256 of the resulting PDF bytes once materialized/saved; null while purely pending. */
    val outputFingerprint: String?,
    /** Human-readable summary of operations applied in this revision. */
    val operationSummary: String,
    /** JSON serialization of page identity transitions (stablePageId -> pageIndex / provenance). */
    val pageIdentityMapJson: String,
    /** App-private relative file path for materialized working copy (null for ORIGINAL / external-only). */
    val workingFileName: String?,
    /** SAF URI or user-chosen destination path when exported. */
    val exportLocation: String?,
    /** ORIGINAL | WORKING | SAVED_WORKING | EXPORTED | RECOVERED | DISCARDED */
    val revisionState: String,
    val createdAt: Long,
)

@Entity(
    tableName = "document_page_identities",
    indices = [
        Index("documentId"),
        Index("revisionId"),
        Index(value = ["documentId", "revisionId", "currentPageIndex"]),
        Index(value = ["documentId", "stablePageId"]),
    ],
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["documentId"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = DocumentRevisionEntity::class,
            parentColumns = ["revisionId"],
            childColumns = ["revisionId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class DocumentPageIdentityEntity(
    @PrimaryKey val identityId: String,
    val documentId: String,
    val revisionId: String,
    /** Stable page identifier independent of current 0-based page index. */
    val stablePageId: String,
    /** Current 0-based page index in [revisionId], or -1 when deleted in this revision. */
    val currentPageIndex: Int,
    /** Provenance: source stablePageId when duplicated or imported from another document. */
    val sourcePageId: String?,
    /** Provenance: source documentId when imported from another PDF (or same documentId for original/dup). */
    val sourceDocumentId: String?,
    /** Optional content/dimensions fingerprint of the page. */
    val pageFingerprint: String,
    /** Page rotation in degrees (0, 90, 180, 270). */
    val rotationDegrees: Int,
    /** True if this page was removed in [revisionId] (retained for audit/recovery). */
    val deleted: Boolean,
)

@Entity(
    tableName = "pdf_edit_sessions",
    indices = [
        Index("documentId"),
        Index(value = ["documentId", "state"]),
    ],
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["documentId"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class PdfEditSessionEntity(
    @PrimaryKey val sessionId: String,
    val documentId: String,
    val sourceRevisionId: String,
    val workingRevisionId: String,
    /** Relative path to the app-private working copy PDF for this session. */
    val workingFileName: String,
    val dirty: Boolean,
    /** ACTIVE | INTERRUPTED | COMMITTED | DISCARDED */
    val state: String,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "pdf_pending_operations",
    indices = [
        Index("sessionId"),
        Index(value = ["sessionId", "sequenceNumber"]),
    ],
    foreignKeys = [
        ForeignKey(
            entity = PdfEditSessionEntity::class,
            parentColumns = ["sessionId"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class PdfPendingOperationEntity(
    @PrimaryKey val operationId: String,
    val sessionId: String,
    val sequenceNumber: Int,
    /** Typed operation discriminator (AddPage, DeletePage, RotatePage, AddTextBox, UpdateFormField, etc.). */
    val operationType: String,
    val targetRevisionId: String,
    val targetStablePageId: String?,
    /** JSON-encoded typed mutation command payload. */
    val payloadJson: String,
    /** Optional JSON-encoded inverse/undo metadata. */
    val undoPayloadJson: String?,
    /** PENDING | APPLIED | UNDONE | FAILED */
    val status: String,
    val errorMessage: String?,
    val createdAt: Long,
)

@Entity(
    tableName = "imported_pdf_annotations",
    indices = [
        Index("documentId"),
        Index(value = ["documentId", "pdfFingerprint"], unique = true),
        Index("lexpiraAnnotationId"),
        Index("lexpiraInkStrokeId"),
    ],
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["documentId"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class ImportedPdfAnnotationEntity(
    @PrimaryKey val importId: String,
    val documentId: String,
    val revisionId: String,
    /** PDF `/NM` unique annotation name if present in the source PDF. */
    val pdfAnnotationName: String?,
    /** Deterministic provenance fingerprint (subtype + page + rect + color + contents) preventing duplicate imports. */
    val pdfFingerprint: String,
    /** Standard PDF subtype: Highlight, Underline, StrikeOut, Text, FreeText, Ink, Square, Circle, Line, or unknown. */
    val pdfSubtype: String,
    val pageIndex: Int,
    val stablePageId: String?,
    val lexpiraAnnotationId: String?,
    val lexpiraInkStrokeId: String?,
    /** FULLY_PORTABLE | PARTIALLY_PORTABLE | LEXPIRA_ONLY */
    val portability: String,
    /** True if the raw annotation was preserved untouched in the PDF (e.g. unsupported subtype). */
    val preservedRaw: Boolean,
    val importedAt: Long,
)

@Entity(
    tableName = "ocr_page_cache",
    indices = [
        Index("documentId"),
        Index(value = ["documentId", "revisionId", "pageIndex"]),
    ],
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["documentId"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class OcrPageCacheEntity(
    @PrimaryKey val cacheKey: String,
    val documentId: String,
    val revisionId: String,
    val stablePageId: String?,
    val pageIndex: Int,
    val languageTag: String,
    val extractedText: String,
    /** JSON-encoded recognized words + bounding boxes in PDF page points. */
    val wordsJson: String,
    val averageConfidence: Float?,
    /** SINGLE_COLUMN | TWO_COLUMN */
    val readingOrderMode: String,
    val userCorrected: Boolean,
    val updatedAt: Long,
)
