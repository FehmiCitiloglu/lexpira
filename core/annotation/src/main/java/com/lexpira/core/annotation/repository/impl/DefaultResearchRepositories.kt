package com.lexpira.core.annotation.repository.impl

import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.model.AnnotationId
import com.lexpira.core.annotation.model.AnnotationRelation
import com.lexpira.core.annotation.model.AnnotationType
import com.lexpira.core.annotation.model.CategoryId
import com.lexpira.core.annotation.model.Collection
import com.lexpira.core.annotation.model.CollectionId
import com.lexpira.core.annotation.model.NoteCategory
import com.lexpira.core.annotation.model.NoteType
import com.lexpira.core.annotation.model.RefType
import com.lexpira.core.annotation.model.RelationType
import com.lexpira.core.annotation.model.ResearchFilter
import com.lexpira.core.annotation.model.ResearchSortOrder
import com.lexpira.core.annotation.repository.CollectionRepository
import com.lexpira.core.annotation.repository.ResearchLinkRepository
import com.lexpira.core.annotation.repository.ResearchNotebookRepository
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.database.dao.AnnotationDao
import com.lexpira.core.database.dao.CategoryDao
import com.lexpira.core.database.dao.CollectionDao
import com.lexpira.core.database.dao.LearningNoteDao
import com.lexpira.core.database.dao.RelationDao
import com.lexpira.core.database.dao.TagDao
import com.lexpira.core.database.entity.AnnotationRelationEntity
import com.lexpira.core.database.entity.CollectionEntity
import com.lexpira.core.database.entity.CollectionItemEntity
import com.lexpira.core.database.entity.NoteCategoryEntity
import java.util.UUID

/** Collections reference notes via membership rows — note data is never copied. */
class DefaultCollectionRepository(
    private val collectionDao: CollectionDao,
    private val annotationDao: AnnotationDao,
    private val mappers: AnnotationMappers = AnnotationMappers(),
) : CollectionRepository {

    override suspend fun create(name: String, description: String?, createdAt: Long): AppResult<Collection> {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return AppResult.Err(AppError.InvalidResponse("Collection name is empty"))
        val entity = CollectionEntity("col-${UUID.randomUUID()}", trimmed, description?.trim(), createdAt)
        return try {
            collectionDao.insert(entity)
            AppResult.Ok(toDomain(entity))
        } catch (e: Exception) {
            AppResult.Err(AppError.Storage("Could not create collection", e))
        }
    }

    override suspend fun rename(collectionId: CollectionId, newName: String): AppResult<Collection> {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return AppResult.Err(AppError.InvalidResponse("Collection name is empty"))
        collectionDao.rename(collectionId.value, trimmed)
        val entity = collectionDao.byId(collectionId.value)
            ?: return AppResult.Err(AppError.NotFound("Collection not found"))
        return AppResult.Ok(toDomain(entity))
    }

    override suspend fun delete(collectionId: CollectionId): AppResult<Unit> = try {
        collectionDao.delete(collectionId.value)
        AppResult.Ok(Unit)
    } catch (e: Exception) {
        AppResult.Err(AppError.Storage("Could not delete collection", e))
    }

    override suspend fun addNote(collectionId: CollectionId, annotationId: AnnotationId): AppResult<Unit> {
        if (collectionDao.byId(collectionId.value) == null) {
            return AppResult.Err(AppError.NotFound("Collection not found"))
        }
        if (annotationDao.byId(annotationId.value) == null) {
            return AppResult.Err(AppError.NotFound("Annotation not found"))
        }
        collectionDao.addItem(CollectionItemEntity(collectionId.value, annotationId.value))
        return AppResult.Ok(Unit)
    }

    override suspend fun removeNote(collectionId: CollectionId, annotationId: AnnotationId): AppResult<Unit> {
        collectionDao.removeItem(collectionId.value, annotationId.value)
        return AppResult.Ok(Unit)
    }

    override suspend fun collectionsFor(annotationId: AnnotationId): List<Collection> =
        collectionDao.collectionsFor(annotationId.value).map { toDomain(it) }

    override suspend fun notesIn(collectionId: CollectionId): List<Annotation> =
        collectionDao.annotationsIn(collectionId.value).map {
            mappers.toDomain(com.lexpira.core.database.dao.AnnotationWithAnchors(it, emptyList()))
        }

    override suspend fun all(): List<Collection> = collectionDao.all().map { toDomain(it) }

    private fun toDomain(entity: CollectionEntity): Collection = Collection(
        id = CollectionId(entity.collectionId),
        name = entity.name,
        description = entity.description,
        createdAt = entity.createdAt,
    )
}

/**
 * Typed relationships between stable references (annotations, ink strokes, documents).
 * No foreign keys: dangling ANNOTATION endpoints are reported by [danglingFor], not
 * silently cascaded. Ownership-type relations are cycle-free; semantic relations
 * (RELATED_TO, REFERENCES, SUPPORTS, CONTRADICTS) may naturally form cycles.
 */
class DefaultResearchLinkRepository(
    private val relationDao: RelationDao,
    private val annotationDao: AnnotationDao,
    private val learningNoteDao: LearningNoteDao? = null,
) : ResearchLinkRepository {

    override suspend fun link(
        fromType: RefType,
        fromId: String,
        relation: RelationType,
        toType: RefType,
        toId: String,
        createdAt: Long,
    ): AppResult<AnnotationRelation> {
        if (fromType == toType && fromId == toId) {
            return AppResult.Err(AppError.InvalidResponse("Cannot relate an object to itself"))
        }
        if (fromType == RefType.ANNOTATION && annotationDao.byId(fromId) == null) {
            return AppResult.Err(AppError.NotFound("Source annotation not found"))
        }
        if (toType == RefType.ANNOTATION && annotationDao.byId(toId) == null) {
            return AppResult.Err(AppError.NotFound("Target annotation not found"))
        }
        if (fromType == RefType.LEARNING_NOTE && learningNoteDao != null && learningNoteDao.byId(fromId) == null) {
            return AppResult.Err(AppError.NotFound("Source learning note not found"))
        }
        if (toType == RefType.LEARNING_NOTE && learningNoteDao != null && learningNoteDao.byId(toId) == null) {
            return AppResult.Err(AppError.NotFound("Target learning note not found"))
        }
        // Duplicate edge: return the existing relation (idempotent).
        relationDao.relationsFor(fromType.name, fromId)
            .firstOrNull {
                it.relation == relation.name && it.toType == toType.name && it.toId == toId
            }
            ?.let { return AppResult.Ok(toDomain(it)) }

        if (!relation.allowsCycles && createsCycle(fromType, fromId, relation, toType, toId)) {
            return AppResult.Err(AppError.InvalidResponse("This relation would create an ownership cycle"))
        }
        val entity = AnnotationRelationEntity(
            relationId = "rel-${UUID.randomUUID()}",
            fromType = fromType.name,
            fromId = fromId,
            relation = relation.name,
            toType = toType.name,
            toId = toId,
            createdAt = createdAt,
        )
        return try {
            relationDao.insert(entity)
            AppResult.Ok(toDomain(entity))
        } catch (e: Exception) {
            AppResult.Err(AppError.Storage("Could not create relation", e))
        }
    }

    /** DFS over edges of the same relation type; a path back to the source = cycle. */
    private suspend fun createsCycle(
        fromType: RefType,
        fromId: String,
        relation: RelationType,
        toType: RefType,
        toId: String,
    ): Boolean {
        val visited = mutableSetOf<Pair<String, String>>()
        val stack = ArrayDeque<Pair<String, String>>()
        stack.add(toType.name to toId)
        while (stack.isNotEmpty()) {
            val current = stack.removeLast()
            if (!visited.add(current)) continue
            if (current.first == fromType.name && current.second == fromId) return true
            relationDao.relationsFor(current.first, current.second)
                .filter { it.relation == relation.name && it.fromType == current.first && it.fromId == current.second }
                .forEach { stack.add(it.toType to it.toId) }
        }
        return false
    }

    override suspend fun unlink(relationId: String): AppResult<Unit> = try {
        relationDao.delete(relationId)
        AppResult.Ok(Unit)
    } catch (e: Exception) {
        AppResult.Err(AppError.Storage("Could not delete relation", e))
    }

    override suspend fun relationsFor(refType: RefType, refId: String): List<AnnotationRelation> =
        relationDao.relationsFor(refType.name, refId).map { toDomain(it) }

    override suspend fun danglingFor(refType: RefType, refId: String): List<AnnotationRelation> =
        relationDao.relationsFor(refType.name, refId).map { toDomain(it) }.filter { relation ->
            val endpoints = listOf(relation.fromType to relation.fromId, relation.toType to relation.toId)
            endpoints.any { (type, id) ->
                (type == RefType.ANNOTATION &&
                    (annotationDao.byId(id) == null || annotationDao.byId(id)?.deletedAt != null)) ||
                    (type == RefType.LEARNING_NOTE && learningNoteDao != null && learningNoteDao.byId(id) == null)
            }
        }

    override suspend fun allRelations(): List<AnnotationRelation> =
        relationDao.all().map { toDomain(it) }

    private fun toDomain(entity: AnnotationRelationEntity): AnnotationRelation = AnnotationRelation(
        id = entity.relationId,
        fromType = runCatching { RefType.valueOf(entity.fromType) }.getOrDefault(RefType.ANNOTATION),
        fromId = entity.fromId,
        relation = runCatching { RelationType.valueOf(entity.relation) }.getOrDefault(RelationType.RELATED_TO),
        toType = runCatching { RefType.valueOf(entity.toType) }.getOrDefault(RefType.ANNOTATION),
        toId = entity.toId,
        createdAt = entity.createdAt,
    )
}

/** Cross-document research notebook queries over note-bearing annotations. */
class DefaultResearchNotebookRepository(
    private val annotationDao: AnnotationDao,
    private val tagDao: TagDao,
    private val collectionDao: CollectionDao,
    private val categoryDao: CategoryDao,
    private val mappers: AnnotationMappers = AnnotationMappers(),
) : ResearchNotebookRepository {

    override suspend fun query(filter: ResearchFilter, sort: ResearchSortOrder): List<Annotation> {
        val rows = if (filter.documentId != null) {
            annotationDao.withAnchorsForDocument(filter.documentId.value, includeDeleted = false)
        } else {
            annotationDao.withAnchorsAll(includeDeleted = false)
        }
        val candidates = rows.map { mappers.toDomain(it) }

        val noteBearing = candidates.filter { it.type.isNoteBearing && !it.isDeleted }
        val filtered = noteBearing.filter { annotation ->
            (filter.types == null || annotation.type in filter.types) &&
                (filter.noteTypes == null || noteTypeOf(annotation) in filter.noteTypes) &&
                (filter.createdAfter == null || annotation.createdAt >= filter.createdAfter) &&
                (filter.createdBefore == null || annotation.createdAt <= filter.createdBefore) &&
                (filter.tagIds == null || filter.tagIds.isEmpty() ||
                    tagDao.tagsFor(annotation.id.value).any { it.tagId in filter.tagIds.map { t -> t.value } }) &&
                (filter.collectionId == null ||
                    collectionDao.membershipsFor(annotation.id.value)
                        .any { it.collectionId == filter.collectionId.value })
        }
        return when (sort) {
            ResearchSortOrder.BY_DATE_DESC -> filtered.sortedByDescending { it.createdAt }
            ResearchSortOrder.BY_DATE_ASC -> filtered.sortedBy { it.createdAt }
            ResearchSortOrder.BY_PAGE -> filtered.sortedWith(
                compareBy({ it.anchors.firstOrNull()?.startPageIndex ?: Int.MAX_VALUE }, { it.createdAt })
            )
            ResearchSortOrder.BY_DOCUMENT -> filtered.sortedWith(
                compareBy({ it.documentId?.value ?: "" }, { it.createdAt })
            )
        }
    }

    private fun noteTypeOf(annotation: Annotation): NoteType? =
        (annotation.payload as? com.lexpira.core.annotation.model.AnnotationPayload.ResearchNote)?.noteType

    override suspend fun noteTypesInUse(): Set<NoteType> = emptySet() // populated by callers via query()

    override suspend fun categories(): List<NoteCategory> =
        categoryDao.all().map {
            NoteCategory(CategoryId(it.categoryId), it.name, it.colorArgb, it.sortOrder)
        }

    override suspend fun upsertCategory(category: NoteCategory): AppResult<NoteCategory> {
        if (category.name.trim().isEmpty()) {
            return AppResult.Err(AppError.InvalidResponse("Category name is empty"))
        }
        categoryDao.upsert(
            NoteCategoryEntity(category.id.value, category.name.trim(), category.colorArgb, category.sortOrder)
        )
        return AppResult.Ok(category)
    }

    override suspend fun deleteCategory(id: CategoryId): AppResult<Unit> {
        categoryDao.delete(id.value)
        return AppResult.Ok(Unit)
    }
}