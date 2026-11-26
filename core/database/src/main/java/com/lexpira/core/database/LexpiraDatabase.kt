package com.lexpira.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import com.lexpira.core.database.dao.AiMetadataDao
import com.lexpira.core.database.dao.AiV2MetricsDao
import com.lexpira.core.database.dao.LookupHistoryDao
import com.lexpira.core.database.dao.AnnotationDao
import com.lexpira.core.database.dao.BrushPresetDao
import com.lexpira.core.database.dao.CategoryDao
import com.lexpira.core.database.dao.CollectionDao
import com.lexpira.core.database.dao.CommentDao
import com.lexpira.core.database.dao.DocumentAnchorDao
import com.lexpira.core.database.dao.DocumentBookmarkDao
import com.lexpira.core.database.dao.DocumentDao
import com.lexpira.core.database.dao.DocumentMetadataDao
import com.lexpira.core.database.dao.DocumentTocCacheDao
import com.lexpira.core.database.dao.FigureExcerptDao
import com.lexpira.core.database.dao.InkStrokeDao
import com.lexpira.core.database.dao.LibraryShelfDao
import com.lexpira.core.database.dao.PdfEditDao
import com.lexpira.core.database.dao.PdfSearchIndexDao
import com.lexpira.core.database.dao.ReadingPositionDao
import com.lexpira.core.database.dao.ReadingSessionDao
import com.lexpira.core.database.dao.RelationDao
import com.lexpira.core.database.dao.ResearchFtsDao
import com.lexpira.core.database.dao.ResearchRagDao
import com.lexpira.core.database.dao.SyncDao
import com.lexpira.core.database.dao.SynthesisMatrixDao
import com.lexpira.core.database.dao.TagDao
import com.lexpira.core.database.dao.CardSchedulingStateDao
import com.lexpira.core.database.dao.CardTemplateDao
import com.lexpira.core.database.dao.IncrementalReadingDao
import com.lexpira.core.database.dao.LearningDeckDao
import com.lexpira.core.database.dao.LearningNoteDao
import com.lexpira.core.database.dao.LearningNoteTagDao
import com.lexpira.core.database.dao.LearningSettingsDao
import com.lexpira.core.database.dao.PracticeAttemptDao
import com.lexpira.core.database.dao.ReviewEventDao
import com.lexpira.core.database.dao.SchedulerPresetDao
import com.lexpira.core.database.dao.StudyCardDao
import com.lexpira.core.database.dao.StudySessionDao
import com.lexpira.core.database.dao.VocabularyDao
import com.lexpira.core.database.entity.CardSchedulingStateEntity
import com.lexpira.core.database.entity.CardTemplateEntity
import com.lexpira.core.database.entity.IncrementalReadingItemEntity
import com.lexpira.core.database.entity.LearningDeckEntity
import com.lexpira.core.database.entity.LearningNoteEntity
import com.lexpira.core.database.entity.LearningNoteTagEntity
import com.lexpira.core.database.entity.LearningSettingsEntity
import com.lexpira.core.database.entity.PracticeAttemptEntity
import com.lexpira.core.database.entity.ReviewEventEntity
import com.lexpira.core.database.entity.SchedulerPresetEntity
import com.lexpira.core.database.entity.StudyCardEntity
import com.lexpira.core.database.entity.StudySessionEntity
import com.lexpira.core.database.entity.AiCacheEntity
import com.lexpira.core.database.entity.AiProviderConnectionEntity
import com.lexpira.core.database.entity.AiTaskRouteEntity
import com.lexpira.core.database.entity.AiUsageEntity
import com.lexpira.core.database.entity.AiUsageMetricsEntity
import com.lexpira.core.database.entity.AnnotationEntity
import com.lexpira.core.database.entity.AnnotationRelationEntity
import com.lexpira.core.database.entity.AnnotationTagEntity
import com.lexpira.core.database.entity.AnchorHistoryEntity
import com.lexpira.core.database.entity.BrushPresetEntity
import com.lexpira.core.database.entity.ChunkEmbeddingEntity
import com.lexpira.core.database.entity.CollectionEntity
import com.lexpira.core.database.entity.CollectionItemEntity
import com.lexpira.core.database.entity.CommentEntity
import com.lexpira.core.database.entity.CommentThreadEntity
import com.lexpira.core.database.entity.ConceptOccurrenceEntity
import com.lexpira.core.database.entity.DocumentAnchorEntity
import com.lexpira.core.database.entity.DocumentBookmarkEntity
import com.lexpira.core.database.entity.DocumentEntity
import com.lexpira.core.database.entity.DocumentMetadataEntity
import com.lexpira.core.database.entity.DocumentPageIdentityEntity
import com.lexpira.core.database.entity.DocumentRevisionEntity
import com.lexpira.core.database.entity.DocumentTocCacheEntity
import com.lexpira.core.database.entity.EmbeddingProfileEntity
import com.lexpira.core.database.entity.FigureExcerptEntity
import com.lexpira.core.database.entity.ImportedPdfAnnotationEntity
import com.lexpira.core.database.entity.InkStrokeEntity
import com.lexpira.core.database.entity.LibraryShelfEntity
import com.lexpira.core.database.entity.MatrixCellEntity
import com.lexpira.core.database.entity.MatrixColumnEntity
import com.lexpira.core.database.entity.NoteCategoryEntity
import com.lexpira.core.database.entity.NoteEmbeddingEntity
import com.lexpira.core.database.entity.OcrPageCacheEntity
import com.lexpira.core.database.entity.PdfEditSessionEntity
import com.lexpira.core.database.entity.PdfIndexStatusEntity
import com.lexpira.core.database.entity.PdfPageFtsEntity
import com.lexpira.core.database.entity.PdfPendingOperationEntity
import com.lexpira.core.database.entity.ReadingPositionEntity
import com.lexpira.core.database.entity.ReadingSessionEntity
import com.lexpira.core.database.entity.ResearchChunkEntity
import com.lexpira.core.database.entity.ResearchChunksFtsEntity
import com.lexpira.core.database.entity.ResearchConceptEntity
import com.lexpira.core.database.entity.ResearchFtsEntity
import com.lexpira.core.database.entity.ShelfDocumentEntity
import com.lexpira.core.database.entity.SyncChangelogEntity
import com.lexpira.core.database.entity.SyncPeerStateEntity
import com.lexpira.core.database.entity.SynthesisMatrixEntity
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
        SchedulerPresetEntity::class,
        LearningDeckEntity::class,
        LearningNoteEntity::class,
        CardTemplateEntity::class,
        StudyCardEntity::class,
        CardSchedulingStateEntity::class,
        ReviewEventEntity::class,
        StudySessionEntity::class,
        PracticeAttemptEntity::class,
        LearningSettingsEntity::class,
        DocumentBookmarkEntity::class,
        DocumentTocCacheEntity::class,
        ReadingSessionEntity::class,
        DocumentMetadataEntity::class,
        LibraryShelfEntity::class,
        ShelfDocumentEntity::class,
        FigureExcerptEntity::class,
        SynthesisMatrixEntity::class,
        MatrixColumnEntity::class,
        MatrixCellEntity::class,
        LearningNoteTagEntity::class,
        IncrementalReadingItemEntity::class,
        DocumentRevisionEntity::class,
        DocumentPageIdentityEntity::class,
        PdfEditSessionEntity::class,
        PdfPendingOperationEntity::class,
        ImportedPdfAnnotationEntity::class,
        OcrPageCacheEntity::class,
        PdfPageFtsEntity::class,
        PdfIndexStatusEntity::class,
        AiProviderConnectionEntity::class,
        AiTaskRouteEntity::class,
        ResearchChunkEntity::class,
        ResearchChunksFtsEntity::class,
        EmbeddingProfileEntity::class,
        ChunkEmbeddingEntity::class,
        NoteEmbeddingEntity::class,
        ResearchConceptEntity::class,
        ConceptOccurrenceEntity::class,
        AiUsageMetricsEntity::class,
        SyncChangelogEntity::class,
        SyncPeerStateEntity::class,
    ],
    version = 13,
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
    abstract fun schedulerPresetDao(): SchedulerPresetDao
    abstract fun learningDeckDao(): LearningDeckDao
    abstract fun learningNoteDao(): LearningNoteDao
    abstract fun cardTemplateDao(): CardTemplateDao
    abstract fun studyCardDao(): StudyCardDao
    abstract fun cardSchedulingStateDao(): CardSchedulingStateDao
    abstract fun reviewEventDao(): ReviewEventDao
    abstract fun studySessionDao(): StudySessionDao
    abstract fun practiceAttemptDao(): PracticeAttemptDao
    abstract fun learningSettingsDao(): LearningSettingsDao
    abstract fun documentBookmarkDao(): DocumentBookmarkDao
    abstract fun documentTocCacheDao(): DocumentTocCacheDao
    abstract fun readingSessionDao(): ReadingSessionDao
    abstract fun documentMetadataDao(): DocumentMetadataDao
    abstract fun libraryShelfDao(): LibraryShelfDao
    abstract fun figureExcerptDao(): FigureExcerptDao
    abstract fun synthesisMatrixDao(): SynthesisMatrixDao
    abstract fun learningNoteTagDao(): LearningNoteTagDao
    abstract fun incrementalReadingDao(): IncrementalReadingDao
    abstract fun pdfEditDao(): PdfEditDao
    abstract fun pdfSearchIndexDao(): PdfSearchIndexDao
    abstract fun researchRagDao(): ResearchRagDao
    abstract fun aiV2MetricsDao(): AiV2MetricsDao
    abstract fun syncDao(): SyncDao

    companion object {
        const val NAME = "lexpira.db"
    }
}
