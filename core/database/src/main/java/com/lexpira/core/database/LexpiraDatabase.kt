package com.lexpira.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import com.lexpira.core.database.dao.AiMetadataDao
import com.lexpira.core.database.dao.DocumentAnchorDao
import com.lexpira.core.database.dao.DocumentDao
import com.lexpira.core.database.dao.ReadingPositionDao
import com.lexpira.core.database.entity.AiCacheEntity
import com.lexpira.core.database.entity.AiUsageEntity
import com.lexpira.core.database.entity.DocumentAnchorEntity
import com.lexpira.core.database.entity.DocumentEntity
import com.lexpira.core.database.entity.ReadingPositionEntity

/**
 * Application database. Schema JSON is exported to core/database/schemas so future
 * migrations are reviewable (annotation schema groundwork for Phase 2 handwriting).
 */
@Database(
    entities = [
        DocumentEntity::class,
        ReadingPositionEntity::class,
        DocumentAnchorEntity::class,
        AiUsageEntity::class,
        AiCacheEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class LexpiraDatabase : RoomDatabase() {
    abstract fun documentDao(): DocumentDao
    abstract fun readingPositionDao(): ReadingPositionDao
    abstract fun documentAnchorDao(): DocumentAnchorDao
    abstract fun aiMetadataDao(): AiMetadataDao

    companion object {
        const val NAME = "lexpira.db"
    }
}