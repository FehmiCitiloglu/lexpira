package com.lexpira.core.annotation.repository.impl

import androidx.room.withTransaction
import com.lexpira.core.annotation.export.BackupAnchor
import com.lexpira.core.annotation.export.BackupAnnotation
import com.lexpira.core.annotation.export.ResearchExportBundle
import com.lexpira.core.annotation.model.AnchorId
import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.model.AnnotationId
import com.lexpira.core.annotation.model.AnnotationPayload
import com.lexpira.core.annotation.model.AnnotationType
import com.lexpira.core.annotation.model.DocumentTextAnchor
import com.lexpira.core.annotation.model.ExtractionMethod
import com.lexpira.core.annotation.model.HighlightSemantic
import com.lexpira.core.annotation.model.NoteType
import com.lexpira.core.annotation.model.PageGeometry
import com.lexpira.core.annotation.model.Tag
import com.lexpira.core.annotation.model.TagId
import com.lexpira.core.annotation.model.TextQuad
import com.lexpira.core.annotation.repository.BackupRestoreOutcome
import com.lexpira.core.annotation.repository.ResearchBackupRestoreRepository
import com.lexpira.core.annotation.repository.TagNormalizer
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.dao.AnnotationDao
import com.lexpira.core.database.dao.CategoryDao
import com.lexpira.core.database.dao.CollectionDao
import com.lexpira.core.database.dao.CommentDao
import com.lexpira.core.database.dao.DocumentDao
import com.lexpira.core.database.dao.RelationDao
import com.lexpira.core.database.dao.TagDao
import com.lexpira.core.database.entity.AnnotationRelationEntity
import com.lexpira.core.database.entity.AnnotationTagEntity
import com.lexpira.core.database.entity.CollectionEntity
import com.lexpira.core.database.entity.CollectionItemEntity
import com.lexpira.core.database.entity.CommentEntity
import com.lexpira.core.database.entity.CommentThreadEntity
import com.lexpira.core.database.entity.NoteCategoryEntity
import com.lexpira.core.database.entity.TagEntity
import com.lexpira.core.document.DocumentId

/**
 * Atomic, ID-preserving backup restoration for the research workspace.
 *
 * Restores categories, tags (preserving original tagIds with normalized-name
 * collision remapping), collections (preserving original collectionIds),
 * annotations + anchors, tag assignments, collection memberships, comment threads
 * + comments (preserving original threadIds/commentIds), and relations inside a
 * single Room transaction, then refreshes the `research_fts` index for all
 * restored annotations.
 */
class DefaultResearchBackupRepository(
    private val db: LexpiraDatabase,
    private val documentDao: DocumentDao,
    private val annotationDao: AnnotationDao,
    private val commentDao: CommentDao,
    private val tagDao: TagDao,
    private val collectionDao: CollectionDao,
    private val categoryDao: CategoryDao,
    private val relationDao: RelationDao,
    private val indexer: ResearchIndexer,
    private val mappers: AnnotationMappers = AnnotationMappers(),
) : ResearchBackupRestoreRepository {

    override suspend fun restore(bundle: ResearchExportBundle): BackupRestoreOutcome {
        val errors = mutableListOf<String>()
        var imported = 0
        var skipped = 0
        val restoredAnnotationIds = linkedSetOf<String>()
        val tagIdRemap = mutableMapOf<String, String>()

        db.withTransaction {
            // 1. Categories (original IDs)
            for (category in bundle.categories) {
                val name = category.name.trim()
                if (name.isEmpty()) {
                    skipped++
                    continue
                }
                categoryDao.upsert(
                    NoteCategoryEntity(
                        categoryId = category.categoryId,
                        name = name,
                        colorArgb = category.colorArgb,
                        sortOrder = category.sortOrder,
                    )
                )
                imported++
            }

            // 2. Tags (original IDs; remap only when an existing tag claims the same normalizedName)
            for (tag in bundle.tags) {
                val normalized = TagNormalizer.normalize(tag.name).ifBlank {
                    tag.normalizedName.trim().lowercase()
                }
                if (normalized.isEmpty()) {
                    skipped++
                    continue
                }
                val byId = tagDao.byId(tag.tagId)
                val byNorm = tagDao.byNormalizedName(normalized)
                when {
                    byId != null -> {
                        // Already exists with same ID: update display metadata only if no norm conflict.
                        if (byNorm == null || byNorm.tagId == byId.tagId) {
                            tagDao.update(
                                byId.copy(
                                    name = tag.name.trim().ifBlank { byId.name },
                                    normalizedName = normalized,
                                    colorArgb = tag.colorArgb ?: byId.colorArgb,
                                )
                            )
                        }
                        tagIdRemap[tag.tagId] = byId.tagId
                        skipped++
                    }
                    byNorm != null -> {
                        // A tag with the same normalized name already exists under another ID.
                        tagIdRemap[tag.tagId] = byNorm.tagId
                        skipped++
                    }
                    else -> {
                        tagDao.insertIgnore(
                            TagEntity(
                                tagId = tag.tagId,
                                name = tag.name.trim(),
                                normalizedName = normalized,
                                colorArgb = tag.colorArgb,
                                createdAt = tag.createdAt,
                            )
                        )
                        tagIdRemap[tag.tagId] = tag.tagId
                        imported++
                    }
                }
            }

            // 3. Collections (original IDs; never INSERT OR REPLACE to avoid ON DELETE CASCADE)
            for (collection in bundle.collections) {
                val name = collection.name.trim()
                if (name.isEmpty()) {
                    skipped++
                    continue
                }
                val existing = collectionDao.byId(collection.collectionId)
                val entity = CollectionEntity(
                    collectionId = collection.collectionId,
                    name = name,
                    description = collection.description,
                    createdAt = collection.createdAt,
                )
                if (existing != null) {
                    collectionDao.update(entity)
                    skipped++
                } else {
                    collectionDao.insertIgnore(entity)
                    imported++
                }
            }

            // 4. Annotations + Anchors (original IDs; verify parent document exists unless standalone synthesis note)
            val anchorsByAnnotation = bundle.anchors.groupBy { it.annotationId }
            for (flat in bundle.annotations) {
                val docId = flat.documentId
                if (docId != null && documentDao.getById(docId) == null) {
                    skipped++
                    errors += "Skipped '${flat.title ?: flat.annotationId}': source document $docId is not in library"
                    continue
                }
                val domain = flat.toDomain(anchorsByAnnotation[flat.annotationId].orEmpty())
                val entity = mappers.toEntity(domain)
                val existing = annotationDao.byId(flat.annotationId)
                if (existing != null) {
                    annotationDao.updateAnnotation(entity)
                } else {
                    annotationDao.insertAnnotationIgnore(entity)
                }
                annotationDao.deleteAnchors(flat.annotationId)
                if (domain.anchors.isNotEmpty()) {
                    annotationDao.insertAnchors(
                        domain.anchors.mapIndexed { index, anchor ->
                            mappers.toEntity(anchor, flat.annotationId, index)
                        }
                    )
                }
                restoredAnnotationIds += flat.annotationId
                imported++
            }

            // 5. Tag assignments (preserving remapped tagIds)
            for (assignment in bundle.tagAssignments) {
                val resolvedTagId = tagIdRemap[assignment.tagId] ?: assignment.tagId
                if (annotationDao.byId(assignment.annotationId) == null || tagDao.byId(resolvedTagId) == null) {
                    skipped++
                    continue
                }
                tagDao.assign(AnnotationTagEntity(assignment.annotationId, resolvedTagId))
                restoredAnnotationIds += assignment.annotationId
                imported++
            }

            // 6. Collection memberships (preserving original collectionIds)
            for (item in bundle.collectionItems) {
                if (collectionDao.byId(item.collectionId) == null || annotationDao.byId(item.annotationId) == null) {
                    skipped++
                    continue
                }
                collectionDao.addItem(CollectionItemEntity(item.collectionId, item.annotationId))
                imported++
            }

            // 7. Comment threads (preserving original threadIds)
            val validThreads = mutableSetOf<String>()
            for (thread in bundle.threads) {
                if (annotationDao.byId(thread.annotationId) == null) {
                    skipped++
                    continue
                }
                val entity = CommentThreadEntity(
                    threadId = thread.threadId,
                    annotationId = thread.annotationId,
                    rootCommentId = thread.rootCommentId,
                    createdAt = thread.createdAt,
                    updatedAt = thread.updatedAt,
                )
                val existing = commentDao.threadById(thread.threadId)
                if (existing != null) {
                    commentDao.updateThread(entity)
                } else {
                    commentDao.insertThreadIgnore(entity)
                }
                validThreads += thread.threadId
                restoredAnnotationIds += thread.annotationId
                imported++
            }

            // 8. Comments (preserving original commentIds; parents before children via createdAt)
            val orderedComments = bundle.comments.sortedWith(
                compareBy({ it.parentCommentId != null }, { it.createdAt }, { it.commentId })
            )
            for (comment in orderedComments) {
                if (comment.threadId !in validThreads && commentDao.threadById(comment.threadId) == null) {
                    skipped++
                    continue
                }
                val entity = CommentEntity(
                    commentId = comment.commentId,
                    threadId = comment.threadId,
                    parentCommentId = comment.parentCommentId,
                    body = comment.body,
                    status = comment.status,
                    createdAt = comment.createdAt,
                    updatedAt = comment.updatedAt,
                )
                val existing = commentDao.commentById(comment.commentId)
                if (existing != null) {
                    commentDao.updateComment(entity)
                } else {
                    commentDao.insertCommentIgnore(entity)
                }
                imported++
            }

            // 9. Relations (preserving original relationIds; dangling endpoints permitted by schema)
            for (relation in bundle.relations) {
                val entity = AnnotationRelationEntity(
                    relationId = relation.relationId,
                    fromType = relation.fromType,
                    fromId = relation.fromId,
                    relation = relation.relation,
                    toType = relation.toType,
                    toId = relation.toId,
                    createdAt = relation.createdAt,
                )
                if (relationDao.byId(relation.relationId) != null) {
                    skipped++
                } else {
                    relationDao.insertIgnore(entity)
                    imported++
                }
            }
        }

        // 10. Refresh FTS index for every restored annotation (now includes tags & comments).
        for (annotationId in restoredAnnotationIds) {
            val row = annotationDao.withAnchors(annotationId) ?: continue
            val annotation = mappers.toDomain(row)
            if (annotation.isDeleted) {
                indexer.removeFromIndex(annotation.id)
            } else {
                val tags = tagDao.tagsFor(annotationId).map {
                    Tag(TagId(it.tagId), it.name, it.normalizedName, it.colorArgb, it.createdAt)
                }
                indexer.indexAnnotation(annotation, tags)
            }
        }

        return BackupRestoreOutcome(
            importedCount = imported,
            skippedCount = skipped,
            errors = errors,
        )
    }

    private fun BackupAnnotation.toDomain(rawAnchors: List<BackupAnchor>): Annotation {
        val payload: AnnotationPayload = when (payloadType) {
            "RESEARCH_NOTE" -> AnnotationPayload.ResearchNote(
                noteType = runCatching { NoteType.valueOf(noteType ?: "GENERAL") }.getOrDefault(NoteType.GENERAL),
                categoryId = categoryId,
                isAiGenerated = isAiGenerated,
                aiProvenance = aiProvenance,
            )
            "TEXT_MARK" -> AnnotationPayload.TextMark(
                semantic = runCatching { HighlightSemantic.valueOf(payloadSemantic ?: "CUSTOM") }
                    .getOrDefault(HighlightSemantic.CUSTOM),
                colorArgbOverride = payloadColorArgbOverride,
            )
            "MARGIN_NOTE" -> AnnotationPayload.MarginNote()
            else -> AnnotationPayload.None()
        }
        return Annotation(
            id = AnnotationId(annotationId),
            documentId = documentId?.let(::DocumentId),
            documentRevision = documentRevision,
            type = runCatching { AnnotationType.valueOf(type) }.getOrDefault(AnnotationType.RESEARCH_REFERENCE),
            anchors = rawAnchors.sortedBy { it.ordinal }.map { it.toDomain() },
            authorLocalId = authorLocalId,
            colorArgb = colorArgb,
            opacity = opacity,
            title = title,
            content = content,
            payload = payload,
            createdAt = createdAt,
            updatedAt = updatedAt,
            deletedAt = deletedAt,
            annotationVersion = annotationVersion,
        )
    }

    private fun BackupAnchor.toDomain(): DocumentTextAnchor = DocumentTextAnchor(
        id = AnchorId(anchorId),
        documentId = DocumentId(documentId),
        documentRevision = documentRevision,
        startPageIndex = startPageIndex,
        endPageIndex = endPageIndex,
        selectedText = selectedText,
        exactTextHash = exactTextHash,
        prefixText = prefixText,
        suffixText = suffixText,
        startTextOffset = startTextOffset,
        endTextOffset = endTextOffset,
        pageGeometry = quads.groupBy { it.pageIndex }.toList().sortedBy { it.first }.map { (page, pageQuads) ->
            PageGeometry(page, pageQuads.map { TextQuad(it.left, it.top, it.right, it.bottom) })
        },
        extractionMethod = runCatching { ExtractionMethod.valueOf(extractionMethod) }
            .getOrDefault(ExtractionMethod.EMBEDDED_PDF_TEXT),
        extractionVersion = extractionVersion,
        anchorVersion = anchorVersion,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
}
