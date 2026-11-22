package com.lexpira.core.annotation.repository.impl

import androidx.room.withTransaction
import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.model.AnnotationId
import com.lexpira.core.annotation.model.Comment
import com.lexpira.core.annotation.model.CommentDraft
import com.lexpira.core.annotation.model.CommentId
import com.lexpira.core.annotation.model.CommentStatus
import com.lexpira.core.annotation.model.CommentThread
import com.lexpira.core.annotation.model.Tag
import com.lexpira.core.annotation.model.TagId
import com.lexpira.core.annotation.model.ThreadId
import com.lexpira.core.annotation.repository.CommentThreadRepository
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.dao.AnnotationDao
import com.lexpira.core.database.dao.CommentDao
import com.lexpira.core.database.dao.TagDao
import com.lexpira.core.database.entity.CommentEntity
import com.lexpira.core.database.entity.CommentThreadEntity
import com.lexpira.core.document.DocumentId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

/**
 * Room-backed [CommentThreadRepository]. Parent-child integrity is enforced on every
 * write: parent must exist in the same thread, must not be deleted, and the chain to
 * the root must be acyclic with bounded depth. Comment deletion is soft; editing a
 * deleted comment REACTIVATES it (the documented undo path for comment deletion).
 * Active comment bodies are kept indexed in `research_fts` via [ResearchIndexer].
 */
class DefaultCommentThreadRepository(
    private val db: LexpiraDatabase,
    private val commentDao: CommentDao,
    private val annotationDao: AnnotationDao? = null,
    private val tagDao: TagDao? = null,
    private val indexer: ResearchIndexer? = null,
    private val mappers: AnnotationMappers = AnnotationMappers(),
) : CommentThreadRepository {

    override suspend fun createThread(annotationId: AnnotationId, draft: CommentDraft): AppResult<CommentThread> {
        val body = draft.body.trim()
        if (body.isEmpty()) return AppResult.Err(AppError.InvalidResponse("Comment body is empty"))
        if (body.length > MAX_BODY_CHARS) {
            return AppResult.Err(AppError.InvalidResponse("Comment body exceeds $MAX_BODY_CHARS characters"))
        }
        val threadId = "th-${UUID.randomUUID()}"
        val rootId = "cm-${UUID.randomUUID()}"
        return try {
            db.withTransaction {
                commentDao.insertThread(
                    CommentThreadEntity(threadId, annotationId.value, rootId, draft.createdAt, draft.createdAt)
                )
                commentDao.insertComment(
                    CommentEntity(rootId, threadId, null, body, CommentStatus.ACTIVE.name, draft.createdAt, draft.createdAt)
                )
            }
            reindexAnnotation(annotationId.value)
            AppResult.Ok(
                CommentThread(
                    id = ThreadId(threadId),
                    annotationId = annotationId,
                    rootCommentId = CommentId(rootId),
                    comments = listOf(
                        Comment(CommentId(rootId), ThreadId(threadId), null, body, CommentStatus.ACTIVE, draft.createdAt, draft.createdAt)
                    ),
                    createdAt = draft.createdAt,
                    updatedAt = draft.createdAt,
                )
            )
        } catch (e: Exception) {
            AppResult.Err(AppError.Storage("Could not create comment thread", e))
        }
    }

    override suspend fun reply(
        threadId: String,
        parentCommentId: CommentId,
        body: String,
        createdAt: Long,
    ): AppResult<Comment> {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return AppResult.Err(AppError.InvalidResponse("Comment body is empty"))
        if (trimmed.length > MAX_BODY_CHARS) {
            return AppResult.Err(AppError.InvalidResponse("Comment body exceeds $MAX_BODY_CHARS characters"))
        }
        val thread = commentDao.threadById(threadId)
            ?: return AppResult.Err(AppError.NotFound("Thread not found"))
        val parent = commentDao.commentInThread(threadId, parentCommentId.value)
            ?: return AppResult.Err(AppError.NotFound("Parent comment not found in thread"))
        if (parent.status == CommentStatus.DELETED.name) {
            return AppResult.Err(AppError.InvalidResponse("Cannot reply to a deleted comment"))
        }
        // Cycle guard: walk the parent chain to the root; also bounds depth.
        val visited = mutableSetOf(parent.commentId)
        var current = parent
        var depth = 1
        while (true) {
            val parentId = current.parentCommentId ?: break
            if (depth >= MAX_DEPTH) break
            val next = commentDao.commentInThread(threadId, parentId) ?: break
            if (!visited.add(next.commentId)) {
                return AppResult.Err(AppError.InvalidResponse("Comment cycle detected"))
            }
            current = next
            depth++
        }
        if (depth >= MAX_DEPTH) {
            return AppResult.Err(AppError.InvalidResponse("Comment thread depth limit reached"))
        }
        val comment = CommentEntity(
            commentId = "cm-${UUID.randomUUID()}",
            threadId = threadId,
            parentCommentId = parentCommentId.value,
            body = trimmed,
            status = CommentStatus.ACTIVE.name,
            createdAt = createdAt,
            updatedAt = createdAt,
        )
        return try {
            db.withTransaction {
                commentDao.insertComment(comment)
                commentDao.updateThread(thread.copy(updatedAt = createdAt))
            }
            reindexAnnotation(thread.annotationId)
            AppResult.Ok(
                Comment(
                    id = CommentId(comment.commentId),
                    threadId = ThreadId(threadId),
                    parentCommentId = parentCommentId,
                    body = trimmed,
                    status = CommentStatus.ACTIVE,
                    createdAt = createdAt,
                    updatedAt = createdAt,
                )
            )
        } catch (e: Exception) {
            AppResult.Err(AppError.Storage("Could not save reply", e))
        }
    }

    override suspend fun edit(commentId: CommentId, body: String, updatedAt: Long): AppResult<Comment> {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return AppResult.Err(AppError.InvalidResponse("Comment body is empty"))
        if (trimmed.length > MAX_BODY_CHARS) {
            return AppResult.Err(AppError.InvalidResponse("Comment body exceeds $MAX_BODY_CHARS characters"))
        }
        val existing = commentDao.commentById(commentId.value)
            ?: return AppResult.Err(AppError.NotFound("Comment not found"))
        // Editing a soft-deleted comment reactivates it (undo path for deletion).
        val updated = existing.copy(body = trimmed, status = CommentStatus.ACTIVE.name, updatedAt = updatedAt)
        return try {
            commentDao.updateComment(updated)
            commentDao.threadById(updated.threadId)?.let { reindexAnnotation(it.annotationId) }
            AppResult.Ok(
                Comment(
                    id = CommentId(updated.commentId),
                    threadId = ThreadId(updated.threadId),
                    parentCommentId = updated.parentCommentId?.let { CommentId(it) },
                    body = updated.body,
                    status = CommentStatus.ACTIVE,
                    createdAt = updated.createdAt,
                    updatedAt = updated.updatedAt,
                )
            )
        } catch (e: Exception) {
            AppResult.Err(AppError.Storage("Could not edit comment", e))
        }
    }

    override suspend fun delete(commentId: CommentId, deletedAt: Long): AppResult<Unit> {
        val existing = commentDao.commentById(commentId.value)
            ?: return AppResult.Err(AppError.NotFound("Comment not found"))
        return try {
            commentDao.setCommentStatus(commentId.value, CommentStatus.DELETED.name, deletedAt)
            commentDao.threadById(existing.threadId)?.let { reindexAnnotation(it.annotationId) }
            AppResult.Ok(Unit)
        } catch (e: Exception) {
            AppResult.Err(AppError.Storage("Could not delete comment", e))
        }
    }

    private suspend fun reindexAnnotation(annotationId: String) {
        val annDao = annotationDao ?: return
        val idx = indexer ?: return
        val row = annDao.withAnchors(annotationId) ?: return
        val annotation = mappers.toDomain(row)
        if (annotation.isDeleted) return
        val tags = tagDao?.tagsFor(annotationId).orEmpty().map {
            Tag(
                id = TagId(it.tagId),
                name = it.name,
                normalizedName = it.normalizedName,
                colorArgb = it.colorArgb,
                createdAt = it.createdAt,
            )
        }
        idx.indexAnnotation(annotation, tags)
    }

    override suspend fun threadFor(annotationId: AnnotationId): CommentThread? =
        commentDao.threadsWithCommentsForAnnotation(annotationId.value)
            .firstOrNull()
            ?.let { toDomain(it) }

    override suspend fun threadsForDocument(documentId: DocumentId): List<CommentThread> =
        commentDao.threadsWithCommentsForDocument(documentId.value).map { toDomain(it) }

    override fun observeDocument(documentId: DocumentId): Flow<List<CommentThread>> =
        commentDao.observeWithCommentsForDocument(documentId.value).map { rows ->
            rows.map { toDomain(it) }
        }

    private fun toDomain(row: com.lexpira.core.database.dao.CommentThreadWithComments): CommentThread =
        CommentThread(
            id = ThreadId(row.thread.threadId),
            annotationId = AnnotationId(row.thread.annotationId),
            rootCommentId = CommentId(row.thread.rootCommentId),
            comments = row.comments
                .sortedWith(compareBy({ it.createdAt }, { it.commentId }))
                .map {
                    Comment(
                        id = CommentId(it.commentId),
                        threadId = ThreadId(it.threadId),
                        parentCommentId = it.parentCommentId?.let { pid -> CommentId(pid) },
                        body = it.body,
                        status = runCatching { CommentStatus.valueOf(it.status) }
                            .getOrDefault(CommentStatus.DELETED),
                        createdAt = it.createdAt,
                        updatedAt = it.updatedAt,
                    )
                },
            createdAt = row.thread.createdAt,
            updatedAt = row.thread.updatedAt,
        )

    companion object {
        const val MAX_BODY_CHARS = 20_000
        const val MAX_DEPTH = 64
    }
}