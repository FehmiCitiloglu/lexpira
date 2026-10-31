package com.lexpira.core.annotation.model

import com.lexpira.core.document.DocumentId

/**
 * Medium-inspired comment threads. Local-only (single user, multiple replies); no
 * social/multiuser collaboration in Phase 3. Parent-child relations are validated
 * (no cycles, no orphans) by the repository layer.
 */

@JvmInline
value class ThreadId(val value: String)

@JvmInline
value class CommentId(val value: String)

enum class CommentStatus { ACTIVE, DELETED }

data class Comment(
    val id: CommentId,
    val threadId: ThreadId,
    /** null for the root comment of a thread. */
    val parentCommentId: CommentId?,
    val body: String,
    val status: CommentStatus,
    val createdAt: Long,
    val updatedAt: Long,
)

data class CommentThread(
    val id: ThreadId,
    /** The annotation this thread is attached to (comment/paragraph-comment/margin note). */
    val annotationId: AnnotationId,
    val rootCommentId: CommentId,
    val comments: List<Comment>,
    val createdAt: Long,
    val updatedAt: Long,
) {
    val isDeleted: Boolean get() = comments.all { it.status == CommentStatus.DELETED }
}

/** Draft used to create the root comment of a new thread. */
data class CommentDraft(
    val body: String,
    val createdAt: Long,
)