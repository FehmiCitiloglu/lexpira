package com.lexpira.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.lexpira.core.database.entity.AiCacheEntity
import com.lexpira.core.database.entity.AiUsageEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AiMetadataDao {

    @Insert
    suspend fun recordUsage(usage: AiUsageEntity)

    @Query("SELECT COUNT(*) FROM ai_usage")
    fun observeRequestCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM ai_usage")
    suspend fun requestCount(): Int

    @Query("SELECT COALESCE(SUM(totalTokens), 0) FROM ai_usage")
    suspend fun totalTokens(): Int

    @Query("SELECT * FROM ai_usage ORDER BY createdAt DESC LIMIT :limit")
    suspend fun recentUsage(limit: Int): List<AiUsageEntity>

    @Query(
        "SELECT * FROM ai_response_cache WHERE requestHash = :requestHash AND (documentId IS NULL OR documentId = :documentId) " +
            "ORDER BY CASE WHEN documentId = :documentId THEN 0 ELSE 1 END LIMIT 1",
    )
    suspend fun cachedResponse(requestHash: String, documentId: String?): AiCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun cacheResponse(response: AiCacheEntity)

    @Query("DELETE FROM ai_response_cache WHERE documentId = :documentId")
    suspend fun clearCacheForDocument(documentId: String)

    @Query("DELETE FROM ai_response_cache")
    suspend fun clearCache()

    @Query("DELETE FROM ai_usage")
    suspend fun clearUsage()

    @Query("SELECT COUNT(*) FROM ai_response_cache")
    suspend fun cacheEntryCount(): Int
}