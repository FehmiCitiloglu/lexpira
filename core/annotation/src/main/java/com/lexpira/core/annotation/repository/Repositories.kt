package com.lexpira.core.annotation.repository

import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.model.AnnotationId
import com.lexpira.core.annotation.model.AnnotationRelation
import com.lexpira.core.annotation.model.AnnotationType
import com.lexpira.core.annotation.model.CategoryId
import com.lexpira.core.annotation.model.Collection
import com.lexpira.core.annotation.model.CollectionId
import com.lexpira.core.annotation.model.Comment
import com.lexpira.core.annotation.model.CommentDraft
import com.lexpira.core.annotation.model.CommentId
import com.lexpira.core.annotation.model.CommentThread
import com.lexpira.core.annotation.model.DocumentTextAnchor
import com.lexpira.core.annotation.model.NoteCategory
import com.lexpira.core.annotation.model.NoteType
import com.lexpira.core.annotation.model.RefType
import com.lexpira.core.annotation.model.RelationType
import com.lexpira.core.annotation.model.ResearchFilter
import com.lexpira.core.annotation.model.ResearchSortOrder
import com.lexpira.core.annotation.model.SearchResult
import com.lexpira.core.annotation.model.Tag
import com.lexpira.core.annotation.model.TagId
import com.lexpira.core.common.AppResult
import com.lexpira.core.document.DocumentId
import kotlinx.coroutines.flow.Flow

/**
 * Persistence contracts for the annotation layer. All writes are transactional;
 * implementations live in this module over Room DAOs (core:database). The PDF engine
 * and the ink system never own these records directly.
 */

interface AnnotationRepository {
    /** Creates or updates an annotation and its anchors atomically. */
    suspend fun upsert(annotation: Annotation): AppResult<Annotation>

    suspend fun get(id: AnnotationId): AppResult<Annotation?>

    /** Soft delete (recoverable); relationships are retained but marked. */
    suspend fun softDelete(id: AnnotationId): AppResult<Unit>

    suspend fun forDocument(documentId: DocumentId, includeDeleted: Boolean = false): List<Annotation>

    suspend fun forDocumentPage(
        documentId: DocumentId,
        pageIndex: Int,
        includeDeleted: Boolean = false,
    ): List<Annotation>

    fun observeDocument(documentId: DocumentId): Flow<List<Annotation>>

    /**
     * Replaces the anchor list of an existing annotation (user-driven re-anchoring).
     * Transactional; keeps an entry in anchor history via [AnchorHistoryRepository].
     */
    suspend fun replaceAnchors(annotationId: AnnotationId, anchors: List<DocumentTextAnchor>): AppResult<Unit>
}

/** Anchor correction history: re-anchoring must be transactional and auditable. */
interface AnchorHistoryRepository {
    suspend fun record(
        anchorId: String,
        previous: DocumentTextAnchor,
        replacement: DocumentTextAnchor,
        recordedAt: Long,
    )

    suspend fun historyFor(anchorId: String): List<AnchorHistoryEntry>
}

data class AnchorHistoryEntry(
    val id: Long,
    val anchorId: String,
    val previousAnchorJson: String,
    val replacementAnchorJson: String,
    val recordedAt: Long,
)

interface CommentThreadRepository {
    /** Creates a thread with a root comment for the given annotation. */
    suspend fun createThread(annotationId: AnnotationId, draft: CommentDraft): AppResult<CommentThread>

    /** Validates parentage (same thread, existing, non-deleted, no cycle) before insert. */
    suspend fun reply(threadId: String, parentCommentId: CommentId, body: String, createdAt: Long): AppResult<Comment>

    suspend fun edit(commentId: CommentId, body: String, updatedAt: Long): AppResult<Comment>

    /** Soft delete; the thread survives when other comments remain. */
    suspend fun delete(commentId: CommentId, deletedAt: Long): AppResult<Unit>

    suspend fun threadFor(annotationId: AnnotationId): CommentThread?

    suspend fun threadsForDocument(documentId: DocumentId): List<CommentThread>

    fun observeDocument(documentId: DocumentId): Flow<List<CommentThread>>
}

interface TagRepository {
    /** Normalization policy: trim + collapse inner whitespace + casefold for the key. */
    suspend fun create(name: String, colorArgb: Long?, createdAt: Long): AppResult<Tag>

    suspend fun rename(tagId: TagId, newName: String): AppResult<Tag>

    suspend fun setColor(tagId: TagId, colorArgb: Long?): AppResult<Tag>

    /** Deleting a tag never deletes notes carrying it. */
    suspend fun delete(tagId: TagId): AppResult<Unit>

    suspend fun attach(annotationId: AnnotationId, tagId: TagId): AppResult<Unit>

    suspend fun detach(annotationId: AnnotationId, tagId: TagId): AppResult<Unit>

    suspend fun tagsFor(annotationId: AnnotationId): List<Tag>

    suspend fun all(): List<Tag>

    suspend fun searchByName(prefix: String): List<Tag>

    fun observeAll(): Flow<List<Tag>>
}

interface CollectionRepository {
    suspend fun create(name: String, description: String?, createdAt: Long): AppResult<Collection>

    suspend fun rename(collectionId: CollectionId, newName: String): AppResult<Collection>

    suspend fun delete(collectionId: CollectionId): AppResult<Unit>

    /** Membership is a reference; note data is never copied into collections. */
    suspend fun addNote(collectionId: CollectionId, annotationId: AnnotationId): AppResult<Unit>

    suspend fun removeNote(collectionId: CollectionId, annotationId: AnnotationId): AppResult<Unit>

    suspend fun collectionsFor(annotationId: AnnotationId): List<Collection>

    suspend fun notesIn(collectionId: CollectionId): List<Annotation>

    suspend fun all(): List<Collection>
}

interface ResearchLinkRepository {
    /**
     * Creates a typed relationship after validating both endpoints exist and the
     * relation would not create a forbidden ownership cycle.
     */
    suspend fun link(
        fromType: RefType,
        fromId: String,
        relation: RelationType,
        toType: RefType,
        toId: String,
        createdAt: Long,
    ): AppResult<AnnotationRelation>

    suspend fun unlink(relationId: String): AppResult<Unit>

    suspend fun relationsFor(refType: RefType, refId: String): List<AnnotationRelation>

    /** When a target is deleted, its relations are kept but flagged dangling. */
    suspend fun danglingFor(refType: RefType, refId: String): List<AnnotationRelation>

    /** Returns every stored relationship for knowledge graph visualization and synchronization. */
    suspend fun allRelations(): List<AnnotationRelation> = emptyList()
}

/** Cross-document research notebook queries. */
interface ResearchNotebookRepository {
    suspend fun query(
        filter: ResearchFilter,
        sort: ResearchSortOrder = ResearchSortOrder.BY_DATE_DESC,
    ): List<Annotation>

    suspend fun noteTypesInUse(): Set<NoteType>

    suspend fun categories(): List<NoteCategory>

    suspend fun upsertCategory(category: NoteCategory): AppResult<NoteCategory>

    suspend fun deleteCategory(id: CategoryId): AppResult<Unit>
}

/** Local full-text search over research material (notes, comments, quotes, tags, titles). */
interface ResearchSearchEngine {
    suspend fun search(filter: ResearchFilter, limit: Int = 50): List<SearchResult>
}

/** Result of an atomic, ID-preserving backup restore. */
data class BackupRestoreOutcome(
    val importedCount: Int,
    val skippedCount: Int,
    val errors: List<String>,
)

/**
 * Transactional backup restoration preserving original entity IDs, assignments,
 * memberships, comment threads, categories, relations, and FTS search indexing.
 */
interface ResearchBackupRestoreRepository {
    suspend fun restore(
        bundle: com.lexpira.core.annotation.export.ResearchExportBundle,
    ): BackupRestoreOutcome
}