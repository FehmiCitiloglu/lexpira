package com.lexpira.core.annotation.repository.impl

import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.model.AnnotationId
import com.lexpira.core.annotation.model.CommentStatus
import com.lexpira.core.annotation.model.Tag
import com.lexpira.core.database.dao.CommentDao
import com.lexpira.core.database.dao.DocumentDao
import com.lexpira.core.database.dao.ResearchFtsDao
import com.lexpira.core.database.entity.ResearchFtsEntity

/**
 * Keeps the standalone FTS4 index in sync with annotation/tag/comment mutations.
 * Single writer (the repository layer), no triggers — migrations stay declarative
 * and the sync logic is unit-testable.
 */
class ResearchIndexer(
    private val ftsDao: ResearchFtsDao,
    private val documentDao: DocumentDao,
    private val commentDao: CommentDao? = null,
) {

    /** Re-index one annotation (delete + insert is the FTS4-safe upsert). */
    suspend fun indexAnnotation(annotation: Annotation, tags: List<Tag> = emptyList()) {
        ftsDao.deleteForAnnotation(annotation.id.value)
        ftsDao.insertAll(listOf(rowFor(annotation, tags)))
    }

    suspend fun removeFromIndex(annotationId: AnnotationId) {
        ftsDao.deleteForAnnotation(annotationId.value)
    }

    /** Refresh only the tag text of already-indexed annotations (tag renames). */
    suspend fun refreshTags(annotationId: AnnotationId, annotation: Annotation?, tags: List<Tag>) {
        if (annotation == null) return
        indexAnnotation(annotation, tags)
    }

    suspend fun rowFor(annotation: Annotation, tags: List<Tag>): ResearchFtsEntity {
        val documentTitle = annotation.documentId?.let { docId ->
            runCatching {
                documentDao.getById(docId.value)?.title
            }.getOrNull()
        } ?: ""
        val commentBodies = runCatching {
            commentDao?.threadsWithCommentsForAnnotation(annotation.id.value)
                .orEmpty()
                .flatMap { it.comments }
                .filter { it.status != CommentStatus.DELETED.name && it.body.isNotBlank() }
                .sortedWith(compareBy({ it.createdAt }, { it.commentId }))
                .map { it.body.trim() }
        }.getOrDefault(emptyList())
        val combinedBody = buildList {
            annotation.content?.takeIf { it.isNotBlank() }?.let { add(it) }
            addAll(commentBodies)
        }.joinToString("\n")
        return ResearchFtsEntity(
            annotationId = annotation.id.value,
            title = annotation.title.orEmpty(),
            body = combinedBody,
            quote = annotation.anchors.joinToString(" ") { it.selectedText },
            tags = tags.joinToString(" ") { it.name },
            documentTitle = documentTitle,
        )
    }
}