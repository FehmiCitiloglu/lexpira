package com.lexpira.core.ai.domain

import com.lexpira.core.ai.api.AIInferenceResponse
import com.lexpira.core.ai.api.AIUsageRecord
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.database.dao.AiMetadataDao
import com.lexpira.core.database.entity.AiCacheEntity
import com.lexpira.core.database.entity.AiUsageEntity
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Local AI response cache with provenance and document-scoped isolation, plus usage
 * metadata recording (request counts and token usage; never prompt content).
 *
 * Retention policy: entries are only written while the user keeps "remembered
 * consent" enabled; AI settings exposes a one-tap "clear AI cache" action, and
 * [clearForDocument] removes everything scoped to one document.
 */
@Singleton
class AiResponseCache @Inject constructor(
    private val aiMetadataDao: AiMetadataDao,
    private val timeProvider: TimeProvider,
) {

    suspend fun lookup(requestHash: String, documentId: String?): CachedAiResponse? =
        aiMetadataDao.cachedResponse(requestHash, documentId)?.let {
            CachedAiResponse(
                response = it.response,
                model = it.model,
                provider = it.provider,
                responseLanguage = it.responseLanguage,
                createdAtMillis = it.createdAt,
            )
        }

    suspend fun store(
        requestHash: String,
        contextHash: String,
        documentId: String?,
        provider: String,
        model: String,
        response: String,
        responseLanguage: String?,
    ) {
        aiMetadataDao.cacheResponse(
            AiCacheEntity(
                documentId = documentId,
                provider = provider,
                model = model,
                requestHash = requestHash,
                contextHash = contextHash,
                createdAt = timeProvider.nowMillis(),
                response = response,
                responseLanguage = responseLanguage,
            )
        )
    }

    suspend fun clearForDocument(documentId: String) = aiMetadataDao.clearCacheForDocument(documentId)

    suspend fun clearAll() = aiMetadataDao.clearCache()

    suspend fun entryCount(): Int = aiMetadataDao.cacheEntryCount()
}

data class CachedAiResponse(
    val response: String,
    val model: String,
    val provider: String,
    val responseLanguage: String?,
    val createdAtMillis: Long,
)

/** Records per-request usage metadata (counts/tokens only — no content). */
@Singleton
class AiUsageRecorder @Inject constructor(
    private val aiMetadataDao: AiMetadataDao,
    private val timeProvider: TimeProvider,
) {

    suspend fun record(
        requestHash: String,
        contextHash: String,
        providerId: String,
        modelId: String,
        status: String,
        durationMillis: Long,
        usage: AIUsageRecord?,
        responseLanguage: String?,
    ) {
        aiMetadataDao.recordUsage(
            AiUsageEntity(
                providerId = providerId,
                modelId = modelId,
                requestHash = requestHash,
                contextHash = contextHash,
                createdAt = timeProvider.nowMillis(),
                durationMs = durationMillis,
                status = status,
                promptTokens = usage?.promptTokens,
                completionTokens = usage?.completionTokens,
                totalTokens = usage?.totalTokens,
                responseLanguage = responseLanguage,
            )
        )
    }

    suspend fun requestCount(): Int = aiMetadataDao.requestCount()

    suspend fun totalTokens(): Int = aiMetadataDao.totalTokens()
}