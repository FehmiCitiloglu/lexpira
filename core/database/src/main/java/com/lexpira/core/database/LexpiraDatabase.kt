package com.lexpira.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import com.lexpira.core.database.dao.AiMetadataDao
import com.lexpira.core.database.dao.LookupHistoryDao
import com.lexpira.core.database.dao.AnnotationDao
import com.lexpira.core.database.dao.BrushPresetDao
import com.lexpira.core.database.dao.CategoryDao
import com.lexpira.core.database.dao.CollectionDao
import com.lexpira.core.database.dao.CommentDao
import com.lexpira.core.database.dao.DocumentAnchorDao
import com.lexpira.core.database.dao.DocumentDao
import com.lexpira.core.database.dao.InkStrokeDao
import com.lexpira.core.database.dao.ReadingPositionDao
import com.lexpira.core.database.dao.RelationDao
import com.lexpira.core.database.dao.ResearchFtsDao
import com.lexpira.core.database.dao.TagDao
import com.lexpira.core.database.dao.VocabularyDao
import com.lexpira.core.database.entity.AiCacheEntity
import com.lexpira.core.database.entity.AiUsageEntity
import com.lexpira.core.database.entity.AnnotationEntity
import com.lexpira.core.database.entity.AnnotationRelationEntity
import com.lexpira.core.database.entity.AnnotationTagEntity
import com.lexpira.core.database.entity.AnchorHistoryEntity
import com.lexpira.core.database.entity.BrushPresetEntity
import com.lexpira.core.database.entity.CollectionEntity
import com.lexpira.core.database.entity.CollectionItemEntity
import com.lexpira.core.database.entity.CommentEntity
import com.lexpira.core.database.entity.CommentThreadEntity
import com.lexpira.core.database.entity.DocumentAnchorEntity
import com.lexpira.core.database.entity.DocumentEntity
import com.lexpira.core.database.entity.InkStrokeEntity
import com.lexpira.core.database.entity.NoteCategoryEntity
import com.lexpira.core.database.entity.ReadingPositionEntity
import com.lexpira.core.database.entity.ResearchFtsEntity
import com.lexpira.core.database.entity.TagEntity
import com.lexpira.core.database.entity.TextAnchorEntity
import com.lexpira.core.database.entity.VocabularyCaptureEntity
import com.lexpira.core.database.entity.WordLookupHistoryEntity

/**
 * Application database. Schema JSON is exported to core/database/schemas so future
 * migrations are reviewable. v3 adds the Phase 3 annotation/research layer; v1/v2
 * tables (documents, reading positions, legacy document_anchors, AI metadata, ink)
 * are untouched so existing data survives the upgrade.
 */
@Database(
    entities = [
        DocumentEntity::class,
        ReadingPositionEntity::class,
        DocumentAnchorEntity::class,
        AiUsageEntity::class,
        AiCacheEntity::class,
        InkStrokeEntity::class,
        BrushPresetEntity::class,
        AnnotationEntity::class,
        TextAnchorEntity::class,
        AnchorHistoryEntity::class,
        CommentThreadEntity::class,
        CommentEntity::class,
        TagEntity::class,
        AnnotationTagEntity::class,
        CollectionEntity::class,
        CollectionItemEntity::class,
        AnnotationRelationEntity::class,
        NoteCategoryEntity::class,
        ResearchFtsEntity::class,
        VocabularyCaptureEntity::class,
        WordLookupHistoryEntity::class,
        com.lexpira.core.database.entity.VocabularyReviewEntity::class,
    ],
    version = 5,
    exportSchema = true,
)
abstract class LexpiraDatabase : RoomDatabase() {
    abstract fun documentDao(): DocumentDao
    abstract fun readingPositionDao(): ReadingPositionDao
    abstract fun documentAnchorDao(): DocumentAnchorDao
    abstract fun aiMetadataDao(): AiMetadataDao
    abstract fun inkStrokeDao(): InkStrokeDao
    abstract fun brushPresetDao(): BrushPresetDao
    abstract fun annotationDao(): AnnotationDao
    abstract fun commentDao(): CommentDao
    abstract fun tagDao(): TagDao
    abstract fun collectionDao(): CollectionDao
    abstract fun relationDao(): RelationDao
    abstract fun categoryDao(): CategoryDao
    abstract fun researchFtsDao(): ResearchFtsDao
    abstract fun vocabularyDao(): VocabularyDao
    abstract fun lookupHistoryDao(): LookupHistoryDao
    abstract fun vocabularyReviewDao(): com.lexpira.core.database.dao.VocabularyReviewDao

    companion object {
        const val NAME = "lexpira.db"
    }
}
