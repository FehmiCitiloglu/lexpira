package com.lexpira.core.database.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Library entry for one PDF. Source bytes are never modified; [contentHash] records the
 * SHA-256 at import time so future annotation anchoring can detect revisions.
 */
@Entity(tableName = "documents")
data class DocumentEntity(
    @PrimaryKey val documentId: String,
    val title: String,
    /** SAF content URI (or file URI) used to open the document. */
    val sourceUri: String,
    /** COPIED = bytes copied into app storage; REFERENCED = original accessed in place. */
    val storageMode: String,
    /** File name inside app storage when [storageMode] is COPIED. */
    val localFileName: String?,
    val sizeBytes: Long,
    val pageCount: Int,
    val mimeType: String,
    val contentHash: String?,
    val documentRevision: Int = 0,
    val addedAt: Long,
    val lastOpenedAt: Long,
    /** True when a persisted SAF permission was revoked and the original is unreadable. */
    val accessRevoked: Boolean = false,
    /** Document-specific reading appearance override; null = follow global preference. */
    val appearanceOverrideId: String? = null,
)

/**
 * Reading position, expressed page-relative (not in screen pixels) so it survives
 * rotation, window resizing and zoom changes.
 */
@Entity(
    tableName = "reading_positions",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["documentId"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [Index("documentId")],
)
data class ReadingPositionEntity(
    @PrimaryKey val documentId: String,
    val pageIndex: Int,
    /** Vertical scroll offset inside the page as a fraction of page height (0..1). */
    val pageOffsetFraction: Float,
    val zoom: Float,
    val updatedAt: Long,
)

/**
 * Forward-compatible text anchor (see docs/architecture/overview.md). Anchors use stable
 * PDF page coordinates plus surrounding text so a future annotation layer can re-bind
 * after minor document revisions.
 */
@Entity(
    tableName = "document_anchors",
    indices = [Index("documentId")],
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["documentId"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
)
data class DocumentAnchorEntity(
    @PrimaryKey(autoGenerate = true) val anchorId: Long = 0,
    val documentId: String,
    val anchorVersion: Int = 1,
    val pageIndex: Int,
    /** PDF page coordinate space (points, origin at page top-left). */
    val pageX: Float,
    val pageY: Float,
    val selectedText: String,
    val textPrefix: String,
    val textSuffix: String,
    val documentRevision: Int,
    val createdAt: Long,
)