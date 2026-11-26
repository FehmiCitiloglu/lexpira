package com.lexpira.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.lexpira.core.database.entity.AnnotationRelationEntity
import com.lexpira.core.database.entity.AnnotationTagEntity
import com.lexpira.core.database.entity.CollectionEntity
import com.lexpira.core.database.entity.CollectionItemEntity
import com.lexpira.core.database.entity.NoteCategoryEntity
import com.lexpira.core.database.entity.ResearchFtsEntity
import com.lexpira.core.database.entity.TagEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TagDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(tag: TagEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(tag: TagEntity): Long

    @Update
    suspend fun update(tag: TagEntity)

    @Query("UPDATE tags SET name = :name, normalizedName = :normalizedName WHERE tagId = :tagId")
    suspend fun rename(tagId: String, name: String, normalizedName: String)

    @Query("UPDATE tags SET colorArgb = :colorArgb WHERE tagId = :tagId")
    suspend fun setColor(tagId: String, colorArgb: Long?)

    @Query("DELETE FROM tags WHERE tagId = :tagId")
    suspend fun delete(tagId: String)

    @Query("SELECT * FROM tags WHERE tagId = :tagId")
    suspend fun byId(tagId: String): TagEntity?

    @Query("SELECT * FROM tags WHERE normalizedName = :normalizedName")
    suspend fun byNormalizedName(normalizedName: String): TagEntity?

    @Query("SELECT * FROM tags ORDER BY name")
    suspend fun all(): List<TagEntity>

    @Query("SELECT * FROM tags WHERE name LIKE :prefix || '%' ORDER BY name")
    suspend fun searchByName(prefix: String): List<TagEntity>

    @Query("SELECT * FROM tags ORDER BY name")
    fun observeAll(): Flow<List<TagEntity>>

    @Query("SELECT * FROM annotation_tags WHERE annotationId = :annotationId")
    suspend fun assignmentsFor(annotationId: String): List<AnnotationTagEntity>

    @Query(
        """
        SELECT t.* FROM tags t
        INNER JOIN annotation_tags at ON at.tagId = t.tagId
        WHERE at.annotationId = :annotationId
        ORDER BY t.name
        """
    )
    suspend fun tagsFor(annotationId: String): List<TagEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun assign(entity: AnnotationTagEntity)

    @Query("SELECT * FROM annotation_tags")
    suspend fun allAssignments(): List<AnnotationTagEntity>

    @Query("DELETE FROM annotation_tags")
    suspend fun deleteAllAssignments()

    @Query("DELETE FROM tags")
    suspend fun deleteAllTags()

    @Query("DELETE FROM annotation_tags WHERE annotationId = :annotationId AND tagId = :tagId")
    suspend fun unassign(annotationId: String, tagId: String)
}

@Dao
interface CollectionDao {

    @Insert
    suspend fun insert(collection: CollectionEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(collection: CollectionEntity): Long

    @Update
    suspend fun update(collection: CollectionEntity)

    @Query("UPDATE collections SET name = :name WHERE collectionId = :collectionId")
    suspend fun rename(collectionId: String, name: String)

    @Query("DELETE FROM collections WHERE collectionId = :collectionId")
    suspend fun delete(collectionId: String)

    @Query("SELECT * FROM collections ORDER BY name")
    suspend fun all(): List<CollectionEntity>

    @Query("SELECT * FROM collections WHERE collectionId = :collectionId")
    suspend fun byId(collectionId: String): CollectionEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addItem(item: CollectionItemEntity)

    @Query("DELETE FROM collection_items WHERE collectionId = :collectionId AND annotationId = :annotationId")
    suspend fun removeItem(collectionId: String, annotationId: String)

    @Query("SELECT * FROM collection_items")
    suspend fun allMemberships(): List<CollectionItemEntity>

    @Query("DELETE FROM collection_items")
    suspend fun deleteAllMemberships()

    @Query("DELETE FROM collections")
    suspend fun deleteAllCollections()

    @Query("SELECT * FROM collection_items WHERE annotationId = :annotationId")
    suspend fun membershipsFor(annotationId: String): List<CollectionItemEntity>

    @Query(
        """
        SELECT c.* FROM collections c
        INNER JOIN collection_items ci ON ci.collectionId = c.collectionId
        WHERE ci.annotationId = :annotationId
        ORDER BY c.name
        """
    )
    suspend fun collectionsFor(annotationId: String): List<CollectionEntity>

    @Query(
        """
        SELECT a.* FROM annotations a
        INNER JOIN collection_items ci ON ci.annotationId = a.annotationId
        WHERE ci.collectionId = :collectionId AND a.deletedAt IS NULL
        ORDER BY a.createdAt
        """
    )
    suspend fun annotationsIn(collectionId: String): List<com.lexpira.core.database.entity.AnnotationEntity>
}

@Dao
interface RelationDao {

    @Insert
    suspend fun insert(relation: AnnotationRelationEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(relation: AnnotationRelationEntity): Long

    @Query("DELETE FROM annotation_relations WHERE relationId = :relationId")
    suspend fun delete(relationId: String)

    @Query("SELECT * FROM annotation_relations WHERE relationId = :relationId")
    suspend fun byId(relationId: String): AnnotationRelationEntity?

    @Query("SELECT * FROM annotation_relations WHERE (fromType = :refType AND fromId = :refId) OR (toType = :refType AND toId = :refId)")
    suspend fun relationsFor(refType: String, refId: String): List<AnnotationRelationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(relation: AnnotationRelationEntity)

    @Query("DELETE FROM annotation_relations")
    suspend fun deleteAll()

    @Query("SELECT * FROM annotation_relations ORDER BY createdAt")
    suspend fun all(): List<AnnotationRelationEntity>
}

@Dao
interface CategoryDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(category: NoteCategoryEntity)

    @Query("SELECT * FROM note_categories WHERE categoryId = :categoryId LIMIT 1")
    suspend fun byId(categoryId: String): NoteCategoryEntity?

    @Query("DELETE FROM note_categories WHERE categoryId = :categoryId")
    suspend fun delete(categoryId: String)

    @Query("DELETE FROM note_categories")
    suspend fun deleteAll()

    @Query("SELECT * FROM note_categories ORDER BY sortOrder, name")
    suspend fun all(): List<NoteCategoryEntity>
}

/**
 * FTS index maintenance + search. The repository layer keeps this index in sync
 * (single writer, no triggers). `MATCH` queries are built by the search engine.
 */
@Dao
interface ResearchFtsDao {

    @Insert
    suspend fun insertAll(rows: List<ResearchFtsEntity>)

    @Query("DELETE FROM research_fts WHERE annotationId = :annotationId")
    suspend fun deleteForAnnotation(annotationId: String)

    @Query("DELETE FROM research_fts")
    suspend fun deleteAll()

    @Query("SELECT DISTINCT annotationId FROM research_fts WHERE research_fts MATCH :query LIMIT :limit")
    suspend fun matchAnnotationIds(query: String, limit: Int): List<String>

    @Query("SELECT annotationId, title, body, quote, tags, documentTitle FROM research_fts WHERE research_fts MATCH :query LIMIT :limit")
    suspend fun matchRows(query: String, limit: Int): List<ResearchFtsRow>
}

data class ResearchFtsRow(
    val annotationId: String,
    val title: String,
    val body: String,
    val quote: String,
    val tags: String,
    val documentTitle: String,
)