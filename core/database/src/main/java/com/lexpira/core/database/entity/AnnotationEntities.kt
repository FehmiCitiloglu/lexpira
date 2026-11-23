package com.lexpira.core.database.entity

import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Phase 3 annotation layer (schema v3). The unified annotation row is the source of
 * truth for every non-ink annotation; ink strokes stay in `ink_strokes` (Phase 2) and
 * are referenced by relationships, never duplicated here. All geometry is stored as
 * JSON-encoded PDF page coordinates (points), never screen pixels.
 */

@Entity(
    tableName = "annotations",
    indices = [Index("documentId"), Index("documentId", "deletedAt")],
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["documentId"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
)
data class AnnotationEntity(
    @PrimaryKey val annotationId: String,
    /** Nullable for standalone cross-document synthesis notes (`SYNTHESIS_NOTE`). */
    val documentId: String?,
    val documentRevision: Int,
    /** One of AnnotationType names; INK rows are never stored here. */
    val type: String,
    val authorLocalId: String,
    val colorArgb: Long,
    val opacity: Float,
    val title: String?,
    val content: String?,
    /** Versioned serialized AnnotationPayload (kotlinx-serialization, sealed). */
    val payloadJson: String,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long?,
    val annotationVersion: Int,
)

@Entity(
    tableName = "text_anchors",
    indices = [Index("annotationId"), Index("documentId")],
    foreignKeys = [
        ForeignKey(
            entity = AnnotationEntity::class,
            parentColumns = ["annotationId"],
            childColumns = ["annotationId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
)
data class TextAnchorEntity(
    @PrimaryKey val anchorId: String,
    val annotationId: String,
    val documentId: String,
    val documentRevision: Int,
    /** Position within a multi-page selection (0-based, ordered). */
    val ordinal: Int,
    val startPageIndex: Int,
    val endPageIndex: Int,
    val selectedText: String,
    val exactTextHash: String,
    val prefixText: String,
    val suffixText: String,
    val startTextOffset: Int,
    val endTextOffset: Int,
    /** JSON-encoded List<PageGeometry> (PDF page points). */
    val pageGeometryJson: String,
    val extractionMethod: String,
    val extractionVersion: Int,
    val anchorVersion: Int,
    val createdAt: Long,
    val updatedAt: Long,
)

/** Audit trail of user-driven re-anchoring corrections (transactional writes). */
@Entity(tableName = "anchor_history", indices = [Index("anchorId")])
data class AnchorHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val anchorId: String,
    val previousAnchorJson: String,
    val replacementAnchorJson: String,
    val recordedAt: Long,
)

@Entity(
    tableName = "comment_threads",
    indices = [Index("annotationId")],
    foreignKeys = [
        ForeignKey(
            entity = AnnotationEntity::class,
            parentColumns = ["annotationId"],
            childColumns = ["annotationId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
)
data class CommentThreadEntity(
    @PrimaryKey val threadId: String,
    val annotationId: String,
    val rootCommentId: String,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "comments",
    indices = [Index("threadId"), Index("parentCommentId")],
    foreignKeys = [
        ForeignKey(
            entity = CommentThreadEntity::class,
            parentColumns = ["threadId"],
            childColumns = ["threadId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
)
data class CommentEntity(
    @PrimaryKey val commentId: String,
    val threadId: String,
    val parentCommentId: String?,
    val body: String,
    val status: String,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "tags",
    indices = [Index(value = ["normalizedName"], unique = true)],
)
data class TagEntity(
    @PrimaryKey val tagId: String,
    val name: String,
    /** Normalized key (trim + collapsed whitespace + casefold); unique. */
    val normalizedName: String,
    val colorArgb: Long?,
    val createdAt: Long,
)

@Entity(
    tableName = "annotation_tags",
    primaryKeys = ["annotationId", "tagId"],
    indices = [Index("tagId")],
    foreignKeys = [
        ForeignKey(
            entity = AnnotationEntity::class,
            parentColumns = ["annotationId"],
            childColumns = ["annotationId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = TagEntity::class,
            parentColumns = ["tagId"],
            childColumns = ["tagId"],
            // Deleting a tag removes the assignment only — never the note.
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class AnnotationTagEntity(
    val annotationId: String,
    val tagId: String,
)

@Entity(tableName = "collections")
data class CollectionEntity(
    @PrimaryKey val collectionId: String,
    val name: String,
    val description: String?,
    val createdAt: Long,
)

/** Membership references notes; note data is never copied into collections. */
@Entity(
    tableName = "collection_items",
    primaryKeys = ["collectionId", "annotationId"],
    indices = [Index("annotationId")],
    foreignKeys = [
        ForeignKey(
            entity = CollectionEntity::class,
            parentColumns = ["collectionId"],
            childColumns = ["collectionId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = AnnotationEntity::class,
            parentColumns = ["annotationId"],
            childColumns = ["annotationId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class CollectionItemEntity(
    val collectionId: String,
    val annotationId: String,
)

/**
 * Typed relationship between arbitrary stable references (annotations, ink strokes,
 * documents). Deliberately NO foreign keys: endpoints may live outside this schema
 * (e.g. `ink_strokes`), so dangling references are represented and flagged at read
 * time instead of being silently cascaded away.
 */
@Entity(
    tableName = "annotation_relations",
    indices = [Index("fromId"), Index("toId")],
)
data class AnnotationRelationEntity(
    @PrimaryKey val relationId: String,
    val fromType: String,
    val fromId: String,
    val relation: String,
    val toType: String,
    val toId: String,
    val createdAt: Long,
)

/** User-editable note categories (renameable without schema migrations). */
@Entity(tableName = "note_categories")
data class NoteCategoryEntity(
    @PrimaryKey val categoryId: String,
    val name: String,
    val colorArgb: Long?,
    val sortOrder: Int,
)

/**
 * Local full-text index over research material, kept in sync by the repository
 * layer (single writer; no triggers, so migrations stay testable). Standalone FTS4
 * table (no external content) so rows can be rebuilt independently of source rows.
 */
@Fts4
@Entity(tableName = "research_fts")
data class ResearchFtsEntity(
    val annotationId: String,
    val title: String,
    val body: String,
    val quote: String,
    val tags: String,
    val documentTitle: String,
)