package com.lexpira.core.annotation.repository.impl

import androidx.room.withTransaction
import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.model.AnnotationId
import com.lexpira.core.annotation.model.DocumentTextAnchor
import com.lexpira.core.annotation.repository.AnchorHistoryEntry
import com.lexpira.core.annotation.repository.AnchorHistoryRepository
import com.lexpira.core.annotation.repository.AnnotationRepository
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.dao.AnnotationDao
import com.lexpira.core.database.entity.AnchorHistoryEntity
import com.lexpira.core.document.DocumentId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

/**
 * Room-backed [AnnotationRepository]. Annotation + anchors are always written in ONE
 * transaction; the FTS index is refreshed on every text mutation. Deletion is soft
 * (recoverable), relationships and anchors are retained.
 */
class DefaultAnnotationRepository(
    private val db: LexpiraDatabase,
    private val annotationDao: AnnotationDao,
    private val tagDao: com.lexpira.core.database.dao.TagDao,
    private val indexer: ResearchIndexer,
    private val json: Json = Json { ignoreUnknownKeys = true; encodeDefaults = true },
) : AnnotationRepository {

    private val mappers = AnnotationMappers(json)

    override suspend fun upsert(annotation: Annotation): AppResult<Annotation> {
        val allowsAnchorless = annotation.type == com.lexpira.core.annotation.model.AnnotationType.INK ||
            annotation.type == com.lexpira.core.annotation.model.AnnotationType.SYNTHESIS_NOTE
        if (annotation.anchors.isEmpty() && !allowsAnchorless) {
            return AppResult.Err(AppError.InvalidResponse("Annotation requires at least one anchor"))
        }
        if (annotation.documentId == null &&
            annotation.type != com.lexpira.core.annotation.model.AnnotationType.SYNTHESIS_NOTE
        ) {
            return AppResult.Err(AppError.InvalidResponse("Only synthesis notes may omit documentId"))
        }
        return try {
            db.withTransaction {
                annotationDao.upsertAnnotation(mappers.toEntity(annotation))
                annotationDao.deleteAnchors(annotation.id.value)
                if (annotation.anchors.isNotEmpty()) {
                    annotationDao.insertAnchors(
                        annotation.anchors.mapIndexed { index, anchor ->
                            mappers.toEntity(anchor, annotation.id.value, index)
                        }
                    )
                }
            }
            index(annotation)
            AppResult.Ok(annotation)
        } catch (e: Exception) {
            AppResult.Err(AppError.Storage("Could not save annotation", e))
        }
    }

    override suspend fun get(id: AnnotationId): AppResult<Annotation?> =
        AppResult.Ok(annotationDao.withAnchors(id.value)?.let { mappers.toDomain(it) })

    override suspend fun softDelete(id: AnnotationId): AppResult<Unit> {
        val now = System.currentTimeMillis()
        return try {
            annotationDao.softDelete(id.value, now)
            indexer.removeFromIndex(id)
            AppResult.Ok(Unit)
        } catch (e: Exception) {
            AppResult.Err(AppError.Storage("Could not delete annotation", e))
        }
    }

    override suspend fun forDocument(documentId: DocumentId, includeDeleted: Boolean): List<Annotation> =
        annotationDao.withAnchorsForDocument(documentId.value, includeDeleted).map { mappers.toDomain(it) }

    override suspend fun forDocumentPage(
        documentId: DocumentId,
        pageIndex: Int,
        includeDeleted: Boolean,
    ): List<Annotation> =
        annotationDao.withAnchorsForDocumentPage(documentId.value, pageIndex, includeDeleted)
            .map { mappers.toDomain(it) }

    override fun observeDocument(documentId: DocumentId): Flow<List<Annotation>> =
        annotationDao.observeWithAnchorsForDocument(documentId.value, includeDeleted = false)
            .map { rows -> rows.map { mappers.toDomain(it) } }

    override suspend fun replaceAnchors(
        annotationId: AnnotationId,
        anchors: List<DocumentTextAnchor>,
    ): AppResult<Unit> {
        val existing = annotationDao.withAnchors(annotationId.value)
            ?: return AppResult.Err(AppError.NotFound("Annotation not found"))
        if (anchors.isEmpty()) {
            return AppResult.Err(AppError.InvalidResponse("An annotation cannot lose all anchors"))
        }
        val previousAnchors = existing.anchors.sortedBy { it.ordinal }.map { mappers.toDomain(it) }
        return try {
            db.withTransaction {
                annotationDao.deleteAnchors(annotationId.value)
                annotationDao.insertAnchors(
                    anchors.mapIndexed { index, anchor ->
                        mappers.toEntity(anchor, annotationId.value, index)
                    }
                )
                // Transactional audit trail: both anchor sets recorded atomically.
                annotationDao.insertHistory(
                    AnchorHistoryEntity(
                        anchorId = previousAnchors.firstOrNull()?.id?.value ?: annotationId.value,
                        previousAnchorJson = json.encodeToString(previousAnchors),
                        replacementAnchorJson = json.encodeToString(anchors),
                        recordedAt = System.currentTimeMillis(),
                    )
                )
            }
            val updated = annotationDao.withAnchors(annotationId.value)?.let { mappers.toDomain(it) }
            if (updated != null) index(updated)
            AppResult.Ok(Unit)
        } catch (e: Exception) {
            AppResult.Err(AppError.Storage("Could not re-anchor annotation", e))
        }
    }

    private suspend fun index(annotation: Annotation) {
        val tags = tagDao.tagsFor(annotation.id.value).map {
            com.lexpira.core.annotation.model.Tag(
                id = com.lexpira.core.annotation.model.TagId(it.tagId),
                name = it.name,
                normalizedName = it.normalizedName,
                colorArgb = it.colorArgb,
                createdAt = it.createdAt,
            )
        }
        indexer.indexAnnotation(annotation, tags)
    }
}

/** Anchor correction history (audit + undo support). */
class DefaultAnchorHistoryRepository(
    private val annotationDao: AnnotationDao,
) : AnchorHistoryRepository {

    override suspend fun record(
        anchorId: String,
        previous: DocumentTextAnchor,
        replacement: DocumentTextAnchor,
        recordedAt: Long,
    ) {
        annotationDao.insertHistory(
            AnchorHistoryEntity(
                anchorId = anchorId,
                previousAnchorJson = Json.encodeToString(previous),
                replacementAnchorJson = Json.encodeToString(replacement),
                recordedAt = recordedAt,
            )
        )
    }

    override suspend fun historyFor(anchorId: String): List<AnchorHistoryEntry> =
        annotationDao.historyFor(anchorId).map {
            AnchorHistoryEntry(
                id = it.id,
                anchorId = it.anchorId,
                previousAnchorJson = it.previousAnchorJson,
                replacementAnchorJson = it.replacementAnchorJson,
                recordedAt = it.recordedAt,
            )
        }
}