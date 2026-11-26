package com.lexpira.core.database.di

import android.content.Context
import androidx.room.Room
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.LexpiraMigrations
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
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): LexpiraDatabase =
        Room.databaseBuilder(context, LexpiraDatabase::class.java, LexpiraDatabase.NAME)
            .addMigrations(*LexpiraMigrations.ALL)
            .build()

    @Provides
    fun provideDocumentDao(db: LexpiraDatabase): DocumentDao = db.documentDao()

    @Provides
    fun provideReadingPositionDao(db: LexpiraDatabase): ReadingPositionDao = db.readingPositionDao()

    @Provides
    fun provideDocumentAnchorDao(db: LexpiraDatabase): DocumentAnchorDao = db.documentAnchorDao()

    @Provides
    fun provideAiMetadataDao(db: LexpiraDatabase): AiMetadataDao = db.aiMetadataDao()

    @Provides
    fun provideInkStrokeDao(db: LexpiraDatabase): InkStrokeDao = db.inkStrokeDao()

    @Provides
    fun provideBrushPresetDao(db: LexpiraDatabase): BrushPresetDao = db.brushPresetDao()

    @Provides
    fun provideAnnotationDao(db: LexpiraDatabase): AnnotationDao = db.annotationDao()

    @Provides
    fun provideCommentDao(db: LexpiraDatabase): CommentDao = db.commentDao()

    @Provides
    fun provideTagDao(db: LexpiraDatabase): TagDao = db.tagDao()

    @Provides
    fun provideCollectionDao(db: LexpiraDatabase): CollectionDao = db.collectionDao()

    @Provides
    fun provideRelationDao(db: LexpiraDatabase): RelationDao = db.relationDao()

    @Provides
    fun provideCategoryDao(db: LexpiraDatabase): CategoryDao = db.categoryDao()

    @Provides
    fun provideResearchFtsDao(db: LexpiraDatabase): ResearchFtsDao = db.researchFtsDao()

    @Provides
    fun provideVocabularyDao(db: LexpiraDatabase): VocabularyDao = db.vocabularyDao()

    @Provides
    fun provideLookupHistoryDao(db: LexpiraDatabase): LookupHistoryDao = db.lookupHistoryDao()

    @Provides
    fun provideSchedulerPresetDao(db: LexpiraDatabase): SchedulerPresetDao = db.schedulerPresetDao()

    @Provides
    fun provideLearningDeckDao(db: LexpiraDatabase): LearningDeckDao = db.learningDeckDao()

    @Provides
    fun provideLearningNoteDao(db: LexpiraDatabase): LearningNoteDao = db.learningNoteDao()

    @Provides
    fun provideCardTemplateDao(db: LexpiraDatabase): CardTemplateDao = db.cardTemplateDao()

    @Provides
    fun provideStudyCardDao(db: LexpiraDatabase): StudyCardDao = db.studyCardDao()

    @Provides
    fun provideCardSchedulingStateDao(db: LexpiraDatabase): CardSchedulingStateDao = db.cardSchedulingStateDao()

    @Provides
    fun provideReviewEventDao(db: LexpiraDatabase): ReviewEventDao = db.reviewEventDao()

    @Provides
    fun provideStudySessionDao(db: LexpiraDatabase): StudySessionDao = db.studySessionDao()

    @Provides
    fun providePracticeAttemptDao(db: LexpiraDatabase): PracticeAttemptDao = db.practiceAttemptDao()

    @Provides
    fun provideLearningSettingsDao(db: LexpiraDatabase): LearningSettingsDao = db.learningSettingsDao()

    @Provides
    fun provideDocumentBookmarkDao(db: LexpiraDatabase): DocumentBookmarkDao = db.documentBookmarkDao()

    @Provides
    fun provideDocumentTocCacheDao(db: LexpiraDatabase): DocumentTocCacheDao = db.documentTocCacheDao()

    @Provides
    fun provideReadingSessionDao(db: LexpiraDatabase): ReadingSessionDao = db.readingSessionDao()

    @Provides
    fun provideDocumentMetadataDao(db: LexpiraDatabase): DocumentMetadataDao = db.documentMetadataDao()

    @Provides
    fun provideLibraryShelfDao(db: LexpiraDatabase): LibraryShelfDao = db.libraryShelfDao()

    @Provides
    fun provideFigureExcerptDao(db: LexpiraDatabase): FigureExcerptDao = db.figureExcerptDao()

    @Provides
    fun provideSynthesisMatrixDao(db: LexpiraDatabase): SynthesisMatrixDao = db.synthesisMatrixDao()

    @Provides
    fun provideLearningNoteTagDao(db: LexpiraDatabase): LearningNoteTagDao = db.learningNoteTagDao()

    @Provides
    fun provideIncrementalReadingDao(db: LexpiraDatabase): IncrementalReadingDao = db.incrementalReadingDao()

    @Provides
    fun providePdfEditDao(db: LexpiraDatabase): PdfEditDao = db.pdfEditDao()

    @Provides
    fun providePdfSearchIndexDao(db: LexpiraDatabase): PdfSearchIndexDao = db.pdfSearchIndexDao()

    @Provides
    fun provideResearchRagDao(db: LexpiraDatabase): ResearchRagDao = db.researchRagDao()

    @Provides
    fun provideAiV2MetricsDao(db: LexpiraDatabase): AiV2MetricsDao = db.aiV2MetricsDao()

    @Provides
    fun provideSyncDao(db: LexpiraDatabase): SyncDao = db.syncDao()
}