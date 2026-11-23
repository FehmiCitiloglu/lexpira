package com.lexpira.core.database.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * User-created bookmark on a PDF page. Cascaded when the parent document is deleted.
 */
@Entity(
    tableName = "document_bookmarks",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["documentId"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index("documentId"),
        Index(value = ["documentId", "pageIndex"]),
    ],
)
data class DocumentBookmarkEntity(
    @PrimaryKey val bookmarkId: String,
    val documentId: String,
    val pageIndex: Int,
    val pageOffsetFraction: Float,
    val label: String,
    val colorArgb: Int,
    val createdAt: Long,
    val updatedAt: Long,
)

/**
 * Cached Table of Contents (either parsed from PDF `/Outlines` or heuristically extracted
 * from page headings). Keyed by [documentId] with [contentHash] validation so updates to
 * a referenced PDF invalidate stale entries cleanly.
 */
@Entity(
    tableName = "document_toc_cache",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["documentId"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class DocumentTocCacheEntity(
    @PrimaryKey val documentId: String,
    val contentHash: String,
    /** PDF_OUTLINE | HEURISTIC */
    val source: String,
    /** JSON-encoded hierarchical List<TocEntry>. */
    val entriesJson: String,
    val extractedAt: Long,
)

/**
 * Lightweight reading session telemetry persisted locally (no accounts, no analytics servers).
 * Powers reading pace and estimated time remaining in Phase 3.
 */
@Entity(
    tableName = "reading_sessions",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["documentId"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index("documentId"),
        Index("startedAt"),
    ],
)
data class ReadingSessionEntity(
    @PrimaryKey val sessionId: String,
    val documentId: String,
    val startedAt: Long,
    val endedAt: Long,
    val durationMs: Long,
    val pagesRead: Int,
    val startPage: Int,
    val endPage: Int,
)
