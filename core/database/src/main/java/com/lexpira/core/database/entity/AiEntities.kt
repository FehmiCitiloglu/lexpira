package com.lexpira.core.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Metadata for completed AI requests (no prompt content is stored here).
 */
@Entity(tableName = "ai_usage")
data class AiUsageEntity(
    @PrimaryKey(autoGenerate = true) val usageId: Long = 0,
    val providerId: String,
    val modelId: String,
    val requestHash: String,
    val contextHash: String,
    val createdAt: Long,
    val durationMs: Long,
    /** OK or ERROR_<AppError kind>. */
    val status: String,
    val promptTokens: Int? = null,
    val completionTokens: Int? = null,
    val totalTokens: Int? = null,
    val responseLanguage: String? = null,
)

/**
 * Model-independent response cache with provenance and document-scoped isolation.
 * Private content is only cached while the user keeps "remember" enabled; clearing
 * the cache is a single explicit action in AI settings.
 */
@Entity(
    tableName = "ai_response_cache",
    indices = [Index(value = ["requestHash", "documentId"], unique = true), Index("documentId")],
)
data class AiCacheEntity(
    @PrimaryKey(autoGenerate = true) val cacheId: Long = 0,
    /** Scope key; null for document-independent lookups. */
    val documentId: String? = null,
    val provider: String,
    val model: String,
    val requestHash: String,
    val contextHash: String,
    val createdAt: Long,
    val response: String,
    val responseLanguage: String? = null,
)