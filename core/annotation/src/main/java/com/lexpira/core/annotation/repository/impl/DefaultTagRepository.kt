package com.lexpira.core.annotation.repository.impl

import com.lexpira.core.annotation.model.AnnotationId
import com.lexpira.core.annotation.model.Tag
import com.lexpira.core.annotation.model.TagId
import com.lexpira.core.annotation.repository.TagNormalizer
import com.lexpira.core.annotation.repository.TagRepository
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.database.dao.AnnotationDao
import com.lexpira.core.database.dao.TagDao
import com.lexpira.core.database.entity.AnnotationTagEntity
import com.lexpira.core.database.entity.TagEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

/**
 * Room-backed [TagRepository]. Duplicate prevention is normalization-based:
 * creating a tag whose normalized key already exists returns the EXISTING tag.
 * Deleting a tag removes assignments only — never notes.
 */
class DefaultTagRepository(
    private val tagDao: TagDao,
    private val annotationDao: AnnotationDao,
    private val indexer: ResearchIndexer,
) : TagRepository {

    private val mappers = AnnotationMappers()

    override suspend fun create(name: String, colorArgb: Long?, createdAt: Long): AppResult<Tag> {
        val display = TagNormalizer.displayName(name)
        if (display.isEmpty()) return AppResult.Err(AppError.InvalidResponse("Tag name is empty"))
        val normalized = TagNormalizer.normalize(display)
        tagDao.byNormalizedName(normalized)?.let { return AppResult.Ok(toDomain(it)) }
        val entity = TagEntity(
            tagId = "tag-${UUID.randomUUID()}",
            name = display,
            normalizedName = normalized,
            colorArgb = colorArgb,
            createdAt = createdAt,
        )
        return try {
            tagDao.insert(entity)
            AppResult.Ok(toDomain(entity))
        } catch (e: Exception) {
            // Raced insert against the unique index: return the existing row.
            tagDao.byNormalizedName(normalized)?.let { return AppResult.Ok(toDomain(it)) }
            AppResult.Err(AppError.Storage("Could not create tag", e))
        }
    }

    override suspend fun rename(tagId: TagId, newName: String): AppResult<Tag> {
        val display = TagNormalizer.displayName(newName)
        if (display.isEmpty()) return AppResult.Err(AppError.InvalidResponse("Tag name is empty"))
        val normalized = TagNormalizer.normalize(display)
        tagDao.byNormalizedName(normalized)?.let { existing ->
            if (existing.tagId != tagId.value) {
                return AppResult.Err(AppError.InvalidResponse("A tag named \"$display\" already exists"))
            }
        }
        return try {
            tagDao.rename(tagId.value, display, normalized)
            val updated = tagDao.byId(tagId.value)
                ?: return AppResult.Err(AppError.NotFound("Tag not found"))
            reindexTagged(updated)
            AppResult.Ok(toDomain(updated))
        } catch (e: Exception) {
            AppResult.Err(AppError.Storage("Could not rename tag", e))
        }
    }

    override suspend fun setColor(tagId: TagId, colorArgb: Long?): AppResult<Tag> {
        tagDao.setColor(tagId.value, colorArgb)
        val updated = tagDao.byId(tagId.value)
            ?: return AppResult.Err(AppError.NotFound("Tag not found"))
        return AppResult.Ok(toDomain(updated))
    }

    override suspend fun delete(tagId: TagId): AppResult<Unit> {
        val affected = tagDao.assignmentsFor(tagId.value).map { it.annotationId }
        return try {
            // FK cascade removes annotation_tags rows only; notes survive.
            tagDao.delete(tagId.value)
            affected.forEach { refreshIndex(it) }
            AppResult.Ok(Unit)
        } catch (e: Exception) {
            AppResult.Err(AppError.Storage("Could not delete tag", e))
        }
    }

    override suspend fun attach(annotationId: AnnotationId, tagId: TagId): AppResult<Unit> {
        if (tagDao.byId(tagId.value) == null) {
            return AppResult.Err(AppError.NotFound("Tag not found"))
        }
        if (annotationDao.byId(annotationId.value) == null) {
            return AppResult.Err(AppError.NotFound("Annotation not found"))
        }
        tagDao.assign(AnnotationTagEntity(annotationId.value, tagId.value))
        refreshIndex(annotationId.value)
        return AppResult.Ok(Unit)
    }

    override suspend fun detach(annotationId: AnnotationId, tagId: TagId): AppResult<Unit> {
        tagDao.unassign(annotationId.value, tagId.value)
        refreshIndex(annotationId.value)
        return AppResult.Ok(Unit)
    }

    override suspend fun tagsFor(annotationId: AnnotationId): List<Tag> =
        tagDao.tagsFor(annotationId.value).map { toDomain(it) }

    override suspend fun all(): List<Tag> = tagDao.all().map { toDomain(it) }

    override suspend fun searchByName(prefix: String): List<Tag> =
        tagDao.searchByName(TagNormalizer.displayName(prefix)).map { toDomain(it) }

    override fun observeAll(): Flow<List<Tag>> = tagDao.observeAll().map { rows -> rows.map { toDomain(it) } }

    /** Re-index all annotations currently carrying [tagEntity] (tag text changed). */
    private suspend fun reindexTagged(tagEntity: TagEntity) {
        tagDao.assignmentsFor(tagEntity.tagId).forEach { refreshIndex(it.annotationId) }
    }

    private suspend fun refreshIndex(annotationId: String) {
        val row = annotationDao.withAnchors(annotationId) ?: return
        val annotation = mappers.toDomain(row)
        val tags = tagDao.tagsFor(annotationId).map { toDomain(it) }
        indexer.indexAnnotation(annotation, tags)
    }

    private fun toDomain(entity: TagEntity): Tag = Tag(
        id = TagId(entity.tagId),
        name = entity.name,
        normalizedName = entity.normalizedName,
        colorArgb = entity.colorArgb,
        createdAt = entity.createdAt,
    )
}