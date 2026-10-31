package com.lexpira.core.annotation.di

import com.lexpira.core.annotation.repository.AnnotationRepository
import com.lexpira.core.annotation.repository.CommentThreadRepository
import com.lexpira.core.annotation.repository.ResearchLinkRepository
import com.lexpira.core.annotation.repository.ResearchNotebookRepository
import com.lexpira.core.annotation.repository.ResearchSearchEngine
import com.lexpira.core.annotation.repository.TagRepository
import com.lexpira.core.annotation.repository.CollectionRepository
import com.lexpira.core.annotation.repository.impl.DefaultAnnotationRepository
import com.lexpira.core.annotation.repository.impl.DefaultCollectionRepository
import com.lexpira.core.annotation.repository.impl.DefaultCommentThreadRepository
import com.lexpira.core.annotation.repository.impl.DefaultResearchLinkRepository
import com.lexpira.core.annotation.repository.impl.DefaultResearchNotebookRepository
import com.lexpira.core.annotation.repository.impl.DefaultTagRepository
import com.lexpira.core.annotation.repository.impl.ResearchIndexer
import com.lexpira.core.annotation.repository.search.FtsResearchSearchEngine
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.dao.AnnotationDao
import com.lexpira.core.database.dao.CategoryDao
import com.lexpira.core.database.dao.CollectionDao
import com.lexpira.core.database.dao.CommentDao
import com.lexpira.core.database.dao.DocumentDao
import com.lexpira.core.database.dao.RelationDao
import com.lexpira.core.database.dao.ResearchFtsDao
import com.lexpira.core.database.dao.TagDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AnnotationModule {

    @Provides
    @Singleton
    fun provideResearchIndexer(
        ftsDao: ResearchFtsDao,
        documentDao: DocumentDao,
    ): ResearchIndexer = ResearchIndexer(ftsDao, documentDao)

    @Provides
    @Singleton
    fun provideAnnotationRepository(
        db: LexpiraDatabase,
        annotationDao: AnnotationDao,
        tagDao: TagDao,
        indexer: ResearchIndexer,
    ): AnnotationRepository = DefaultAnnotationRepository(db, annotationDao, tagDao, indexer)

    @Provides
    @Singleton
    fun provideCommentThreadRepository(
        db: LexpiraDatabase,
        commentDao: CommentDao,
    ): CommentThreadRepository = DefaultCommentThreadRepository(db, commentDao)

    @Provides
    @Singleton
    fun provideTagRepository(
        tagDao: TagDao,
        annotationDao: AnnotationDao,
        indexer: ResearchIndexer,
    ): TagRepository = DefaultTagRepository(tagDao, annotationDao, indexer)

    @Provides
    @Singleton
    fun provideCollectionRepository(
        collectionDao: CollectionDao,
        annotationDao: AnnotationDao,
    ): CollectionRepository = DefaultCollectionRepository(collectionDao, annotationDao)

    @Provides
    @Singleton
    fun provideResearchLinkRepository(
        relationDao: RelationDao,
        annotationDao: AnnotationDao,
    ): ResearchLinkRepository = DefaultResearchLinkRepository(relationDao, annotationDao)

    @Provides
    @Singleton
    fun provideResearchNotebookRepository(
        annotationDao: AnnotationDao,
        tagDao: TagDao,
        collectionDao: CollectionDao,
        categoryDao: CategoryDao,
    ): ResearchNotebookRepository =
        DefaultResearchNotebookRepository(annotationDao, tagDao, collectionDao, categoryDao)

    @Provides
    @Singleton
    fun provideResearchSearchEngine(
        ftsDao: ResearchFtsDao,
        annotationDao: AnnotationDao,
        tagDao: TagDao,
        collectionDao: CollectionDao,
    ): ResearchSearchEngine =
        FtsResearchSearchEngine(ftsDao, annotationDao, tagDao, collectionDao)
}