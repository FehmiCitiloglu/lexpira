package com.lexpira.core.database.di

import android.content.Context
import androidx.room.Room
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.LexpiraMigrations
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
}