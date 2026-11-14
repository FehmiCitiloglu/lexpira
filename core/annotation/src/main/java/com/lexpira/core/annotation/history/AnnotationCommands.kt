package com.lexpira.core.annotation.history

import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.model.AnnotationId
import com.lexpira.core.annotation.model.AnnotationType
import com.lexpira.core.annotation.model.CommentDraft
import com.lexpira.core.annotation.model.CommentId
import com.lexpira.core.annotation.model.DocumentTextAnchor
import com.lexpira.core.annotation.model.TagId
import com.lexpira.core.annotation.repository.AnnotationRepository
import com.lexpira.core.annotation.repository.CommentThreadRepository
import com.lexpira.core.annotation.repository.TagRepository
import com.lexpira.core.common.AppResult

/**
 * Reversible annotation commands. Each command performs exactly one user-visible
 * operation and knows how to revert it. Commands only enter history AFTER their
 * execute() succeeded — incomplete operations never pollute permanent history.
 *
 * Deletion semantics: note deletion is a soft delete (undo restores the annotation
 * with its anchors and relationships intact) and never touches unrelated ink
 * strokes. Comment deletion is also soft: undo reactivates the comment via the
 * repository's edit path (documented repository semantic).
 *
 * Not sealed: commands are the app's extension point and tests provide their own
 * implementations; the supported set is the list of classes in this file.
 */
interface AnnotationCommand {
    /** Short label for accessibility announcements. */
    val label: String

    suspend fun execute(): AppResult<Unit>

    suspend fun undo(): AppResult<Unit>
}

/**
 * Hook for keeping the research FTS index in sync when commands mutate annotations.
 * Implemented by the repository layer; optional so commands stay unit-testable.
 */
fun interface ResearchIndexSync {
    suspend fun onChanged(annotationId: AnnotationId)
}

/** Creates an annotation (highlight / text mark / margin note / research note). */
class CreateAnnotationCommand(
    private val repository: AnnotationRepository,
    private val annotation: Annotation,
    private val index: ResearchIndexSync? = null,
) : AnnotationCommand {
    override val label: String = when (annotation.type) {
        AnnotationType.TEXT_HIGHLIGHT -> "Create highlight"
        AnnotationType.MARGIN_NOTE -> "Create margin note"
        else -> "Create note"
    }

    override suspend fun execute(): AppResult<Unit> =
        when (val result = repository.upsert(annotation)) {
            is AppResult.Ok -> {
                index?.onChanged(annotation.id)
                AppResult.Ok(Unit)
            }
            is AppResult.Err -> result
        }

    override suspend fun undo(): AppResult<Unit> {
        val result = repository.softDelete(annotation.id)
        index?.onChanged(annotation.id)
        return result
    }
}

/** Changes the color/semantic of an existing text mark. */
class ChangeHighlightColorCommand(
    private val repository: AnnotationRepository,
    private val before: Annotation,
    private val after: Annotation,
    private val index: ResearchIndexSync? = null,
) : AnnotationCommand {
    override val label: String = "Change highlight color"

    override suspend fun execute(): AppResult<Unit> = apply(after)

    override suspend fun undo(): AppResult<Unit> = apply(before)

    private suspend fun apply(value: Annotation): AppResult<Unit> =
        when (val result = repository.upsert(value.copy(updatedAt = after.updatedAt))) {
            is AppResult.Ok -> {
                index?.onChanged(value.id)
                AppResult.Ok(Unit)
            }
            is AppResult.Err -> result
        }
}

/** Soft-deletes an annotation; undo restores it with anchors intact. */
class DeleteAnnotationCommand(
    private val repository: AnnotationRepository,
    private val annotation: Annotation,
    private val index: ResearchIndexSync? = null,
) : AnnotationCommand {
    override val label: String = when (annotation.type) {
        AnnotationType.TEXT_HIGHLIGHT -> "Delete highlight"
        else -> "Delete note"
    }

    override suspend fun execute(): AppResult<Unit> {
        val result = repository.softDelete(annotation.id)
        index?.onChanged(annotation.id)
        return result
    }

    override suspend fun undo(): AppResult<Unit> {
        val restored = annotation.copy(deletedAt = null)
        return when (val result = repository.upsert(restored)) {
            is AppResult.Ok -> {
                index?.onChanged(restored.id)
                AppResult.Ok(Unit)
            }
            is AppResult.Err -> result
        }
    }
}

/** Re-anchors an annotation to a new source selection (transactional at repo level). */
class MoveOrReanchorNoteCommand(
    private val repository: AnnotationRepository,
    private val annotationId: AnnotationId,
    private val beforeAnchors: List<DocumentTextAnchor>,
    private val afterAnchors: List<DocumentTextAnchor>,
) : AnnotationCommand {
    override val label: String = "Re-anchor note"

    override suspend fun execute(): AppResult<Unit> =
        repository.replaceAnchors(annotationId, afterAnchors)

    override suspend fun undo(): AppResult<Unit> =
        repository.replaceAnchors(annotationId, beforeAnchors)
}

/** Attaches a tag to an annotation. */
class AttachTagCommand(
    private val tagRepository: TagRepository,
    private val annotationId: AnnotationId,
    private val tagId: TagId,
    private val index: ResearchIndexSync? = null,
) : AnnotationCommand {
    override val label: String = "Attach tag"

    override suspend fun execute(): AppResult<Unit> {
        val result = tagRepository.attach(annotationId, tagId)
        index?.onChanged(annotationId)
        return result
    }

    override suspend fun undo(): AppResult<Unit> {
        tagRepository.detach(annotationId, tagId)
        index?.onChanged(annotationId)
        return AppResult.Ok(Unit)
    }
}

/** Detaches a tag from an annotation (the tag itself and the note survive). */
class DetachTagCommand(
    private val tagRepository: TagRepository,
    private val annotationId: AnnotationId,
    private val tagId: TagId,
    private val index: ResearchIndexSync? = null,
) : AnnotationCommand {
    override val label: String = "Detach tag"

    override suspend fun execute(): AppResult<Unit> {
        tagRepository.detach(annotationId, tagId)
        index?.onChanged(annotationId)
        return AppResult.Ok(Unit)
    }

    override suspend fun undo(): AppResult<Unit> {
        val result = tagRepository.attach(annotationId, tagId)
        index?.onChanged(annotationId)
        return result
    }
}

/** Creates a comment thread on an annotation. Undo soft-deletes every comment. */
class CreateCommentCommand(
    private val threadRepository: CommentThreadRepository,
    private val annotationId: AnnotationId,
    private val draft: CommentDraft,
    private val deletedAt: Long,
    private val onCreated: (String) -> Unit = {},
) : AnnotationCommand {
    override val label: String = "Add comment"
    private var createdThreadId: String? = null

    override suspend fun execute(): AppResult<Unit> =
        when (val thread = threadRepository.createThread(annotationId, draft)) {
            is AppResult.Ok -> {
                createdThreadId = thread.value.id.value
                onCreated(thread.value.id.value)
                AppResult.Ok(Unit)
            }
            is AppResult.Err -> thread
        }

    override suspend fun undo(): AppResult<Unit> {
        val threadId = createdThreadId ?: return AppResult.Ok(Unit)
        val thread = threadRepository.threadFor(annotationId)
            ?.takeIf { it.id.value == threadId }
            ?: return AppResult.Ok(Unit)
        thread.comments.forEach { comment ->
            threadRepository.delete(comment.id, deletedAt)
        }
        return AppResult.Ok(Unit)
    }
}

/** Edits a comment body; undo restores the previous body. */
class EditCommentCommand(
    private val threadRepository: CommentThreadRepository,
    private val commentId: CommentId,
    private val beforeBody: String,
    private val afterBody: String,
    private val updatedAt: Long,
) : AnnotationCommand {
    override val label: String = "Edit comment"

    override suspend fun execute(): AppResult<Unit> = apply(afterBody)

    override suspend fun undo(): AppResult<Unit> = apply(beforeBody)

    private suspend fun apply(body: String): AppResult<Unit> =
        when (val result = threadRepository.edit(commentId, body, updatedAt)) {
            is AppResult.Ok -> AppResult.Ok(Unit)
            is AppResult.Err -> result
        }
}

/**
 * Soft-deletes a comment; undo restores the previous body AND reactivates the
 * comment (the repository's edit path reactivates a soft-deleted comment, which is
 * the documented recovery route for this command).
 */
class DeleteCommentCommand(
    private val threadRepository: CommentThreadRepository,
    private val commentId: CommentId,
    private val bodyBefore: String,
    private val deletedAt: Long,
) : AnnotationCommand {
    override val label: String = "Delete comment"

    override suspend fun execute(): AppResult<Unit> =
        threadRepository.delete(commentId, deletedAt)

    override suspend fun undo(): AppResult<Unit> =
        when (val result = threadRepository.edit(commentId, bodyBefore, deletedAt)) {
            is AppResult.Ok -> AppResult.Ok(Unit)
            is AppResult.Err -> result
        }
}

/** Runs multiple annotation commands as a single undo/redo transaction. */
class CompositeAnnotationCommand(
    override val label: String,
    private val commands: List<AnnotationCommand>,
) : AnnotationCommand {
    override suspend fun execute(): AppResult<Unit> {
        commands.forEachIndexed { index, command ->
            val result = command.execute()
            if (result is AppResult.Err) {
                for (rollbackIndex in index - 1 downTo 0) {
                    commands[rollbackIndex].undo()
                }
                return result
            }
        }
        return AppResult.Ok(Unit)
    }

    override suspend fun undo(): AppResult<Unit> {
        for (index in commands.indices.reversed()) {
            val result = commands[index].undo()
            if (result is AppResult.Err) return result
        }
        return AppResult.Ok(Unit)
    }
}