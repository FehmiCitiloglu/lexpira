package com.lexpira.core.database.di

import android.content.Context
import androidx.room.Room
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.LexpiraMigrations
import com.lexpira.core.database.dao.AiMetadataDao
import com.lexpira.core.database.dao.BrushPresetDao
import com.lexpira.core.database.dao.DocumentAnchorDao
import com.lexpira.core.database.dao.DocumentDao
import com.lexpira.core.database.dao.InkStrokeDao
import com.lexpira.core.database.dao.ReadingPositionDao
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
}