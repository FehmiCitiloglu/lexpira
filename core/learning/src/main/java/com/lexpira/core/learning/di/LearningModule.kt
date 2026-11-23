package com.lexpira.core.learning.di

import com.lexpira.core.learning.bridge.DefaultLearningCaptureBridge
import com.lexpira.core.learning.bridge.LearningCaptureBridge
import com.lexpira.core.learning.domain.CardTemplateRepository
import com.lexpira.core.learning.domain.DeckExportService
import com.lexpira.core.learning.domain.DeckImportService
import com.lexpira.core.learning.domain.DeckRepository
import com.lexpira.core.learning.domain.DefaultLearningRepository
import com.lexpira.core.learning.domain.IncrementalReadingRepository
import com.lexpira.core.learning.domain.LearningNoteRepository
import com.lexpira.core.learning.domain.LearningRepository
import com.lexpira.core.learning.domain.LearningSettingsRepository
import com.lexpira.core.learning.domain.LearningStatisticsRepository
import com.lexpira.core.learning.domain.ReviewHistoryRepository
import com.lexpira.core.learning.domain.RoomCardTemplateRepository
import com.lexpira.core.learning.domain.RoomDeckRepository
import com.lexpira.core.learning.domain.RoomIncrementalReadingRepository
import com.lexpira.core.learning.domain.RoomLearningNoteRepository
import com.lexpira.core.learning.domain.RoomLearningSettingsRepository
import com.lexpira.core.learning.domain.RoomReviewHistoryRepository
import com.lexpira.core.learning.domain.RoomStudyCardRepository
import com.lexpira.core.learning.domain.StudyCardRepository
import com.lexpira.core.learning.evaluation.AnswerEvaluationEngine
import com.lexpira.core.learning.evaluation.DefaultAnswerEvaluationEngine
import com.lexpira.core.learning.interoperability.backup.DefaultDeckExportImportService
import com.lexpira.core.learning.review.DefaultLearningSessionManager
import com.lexpira.core.learning.review.LearningSessionManager
import com.lexpira.core.learning.scheduler.Fsrs6Scheduler
import com.lexpira.core.learning.scheduler.SpacedRepetitionScheduler
import com.lexpira.core.learning.scheduler.StudyDayClock
import com.lexpira.core.learning.scheduler.SystemStudyDayClock
import com.lexpira.core.learning.statistics.DefaultLearningStatisticsRepository
import com.lexpira.core.learning.templates.CardGenerationService
import com.lexpira.core.learning.templates.CardTemplateRenderer
import com.lexpira.core.learning.templates.DefaultCardGenerationService
import com.lexpira.core.learning.templates.DefaultCardTemplateRenderer
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class LearningBindingsModule {

    @Binds
    @Singleton
    abstract fun bindLearningNoteRepository(impl: RoomLearningNoteRepository): LearningNoteRepository

    @Binds
    @Singleton
    abstract fun bindStudyCardRepository(impl: RoomStudyCardRepository): StudyCardRepository

    @Binds
    @Singleton
    abstract fun bindReviewHistoryRepository(impl: RoomReviewHistoryRepository): ReviewHistoryRepository

    @Binds
    @Singleton
    abstract fun bindDeckRepository(impl: RoomDeckRepository): DeckRepository

    @Binds
    @Singleton
    abstract fun bindCardTemplateRepository(impl: RoomCardTemplateRepository): CardTemplateRepository

    @Binds
    @Singleton
    abstract fun bindLearningSettingsRepository(impl: RoomLearningSettingsRepository): LearningSettingsRepository

    @Binds
    @Singleton
    abstract fun bindLearningRepository(impl: DefaultLearningRepository): LearningRepository

    @Binds
    @Singleton
    abstract fun bindLearningSessionManager(impl: DefaultLearningSessionManager): LearningSessionManager

    @Binds
    @Singleton
    abstract fun bindLearningStatisticsRepository(impl: DefaultLearningStatisticsRepository): LearningStatisticsRepository

    @Binds
    @Singleton
    abstract fun bindDeckExportService(impl: DefaultDeckExportImportService): DeckExportService

    @Binds
    @Singleton
    abstract fun bindDeckImportService(impl: DefaultDeckExportImportService): DeckImportService

    @Binds
    @Singleton
    abstract fun bindIncrementalReadingRepository(impl: RoomIncrementalReadingRepository): IncrementalReadingRepository

    @Binds
    @Singleton
    abstract fun bindLearningCaptureBridge(impl: DefaultLearningCaptureBridge): LearningCaptureBridge
}

@Module
@InstallIn(SingletonComponent::class)
object LearningProvidersModule {

    @Provides
    @Singleton
    fun provideSpacedRepetitionScheduler(): SpacedRepetitionScheduler = Fsrs6Scheduler()

    @Provides
    @Singleton
    fun provideStudyDayClock(): StudyDayClock = SystemStudyDayClock()

    @Provides
    @Singleton
    fun provideCardTemplateRenderer(): CardTemplateRenderer = DefaultCardTemplateRenderer()

    @Provides
    @Singleton
    fun provideCardGenerationService(): CardGenerationService = DefaultCardGenerationService()

    @Provides
    @Singleton
    fun provideAnswerEvaluationEngine(): AnswerEvaluationEngine = DefaultAnswerEvaluationEngine()
}
