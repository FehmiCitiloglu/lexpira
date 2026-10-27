package com.lexpira.core.ai.domain

import com.lexpira.core.ai.api.AICapability
import com.lexpira.core.ai.api.AIInferenceRequest
import com.lexpira.core.ai.api.AIInferenceResponse
import com.lexpira.core.ai.api.AIModel
import com.lexpira.core.ai.api.AIModelDiscovery
import com.lexpira.core.ai.api.AIProvider
import com.lexpira.core.ai.api.AIProviderHealth
import com.lexpira.core.ai.api.AIUsageRecord
import com.lexpira.core.ai.api.CapabilityClaim
import com.lexpira.core.ai.api.CapabilityEvidence
import com.lexpira.core.ai.api.ModelRefreshResult
import com.lexpira.core.ai.api.ProviderState
import com.lexpira.core.ai.api.TermsStatus
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.common.preferences.AiPreferences
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.common.preferences.UserPreferences
import com.lexpira.core.database.dao.AiMetadataDao
import com.lexpira.core.database.entity.AiCacheEntity
import com.lexpira.core.database.entity.AiUsageEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf

class FakePreferences(
    initial: AiPreferences = AiPreferences(),
) : UserPreferenceSource {
    private var ai = initial
    override val preferences: MutableStateFlow<UserPreferences> =
        MutableStateFlow(UserPreferences(ai = initial))

    override suspend fun updateAi(transform: (AiPreferences) -> AiPreferences) {
        ai = transform(ai)
        preferences.value = UserPreferences(ai = ai)
    }
}

class FakeTime : TimeProvider {
    var now = 1_000L
    override fun nowMillis(): Long = now
}

class FakeAiMetadataDao : AiMetadataDao {
    val usage = mutableListOf<AiUsageEntity>()
    val cache = mutableListOf<AiCacheEntity>()

    override suspend fun recordUsage(usage: AiUsageEntity) {
        this.usage += usage
    }

    override fun observeRequestCount(): Flow<Int> = flowOf(usage.size)
    override suspend fun requestCount(): Int = usage.size
    override suspend fun totalTokens(): Int = usage.sumOf { it.totalTokens ?: 0 }
    override suspend fun recentUsage(limit: Int): List<AiUsageEntity> = usage.takeLast(limit)

    override suspend fun cachedResponse(requestHash: String, documentId: String?): AiCacheEntity? =
        cache.firstOrNull { it.requestHash == requestHash && (documentId == null || it.documentId == documentId) }

    override suspend fun cacheResponse(response: AiCacheEntity) {
        cache += response
    }

    override suspend fun clearCacheForDocument(documentId: String) {
        cache.removeAll { it.documentId == documentId }
    }

    override suspend fun clearCache() = cache.clear()
    override suspend fun clearUsage() = usage.clear()
    override suspend fun cacheEntryCount(): Int = cache.size
}

class FakeProvider(
    override val providerId: String = "fake",
    private val models: List<AIModel> = listOf(
        AIModel(
            id = "fake-chat",
            providerId = "fake",
            capabilities = listOf(
                CapabilityClaim(AICapability.TEXT_GENERATION, CapabilityEvidence.CONFIRMED_BY_API),
                CapabilityClaim(AICapability.CONTEXT_EXPLANATION, CapabilityEvidence.CONFIRMED_BY_API),
            ),
        )
    ),
    private val result: (AIInferenceRequest) -> AppResult<AIInferenceResponse> = {
        AppResult.Ok(
            AIInferenceResponse(
                text = "A short explanation.",
                providerId = "fake",
                modelId = "fake-chat",
                usage = AIUsageRecord("fake", "fake-chat", 10, 5, 15, 0L),
                finishReason = "stop",
                latencyMillis = 5L,
            )
        )
    },
) : AIProvider {

    val requests = mutableListOf<AIInferenceRequest>()
    var refreshCount = 0

    override val displayName: String = "Fake provider"

    override suspend fun capabilities(): List<CapabilityClaim> =
        listOf(CapabilityClaim(AICapability.TEXT_GENERATION, CapabilityEvidence.CONFIRMED_BY_API))

    override val modelDiscovery = object : AIModelDiscovery {
        override suspend fun refresh(): AppResult<ModelRefreshResult> {
            refreshCount++
            return AppResult.Ok(ModelRefreshResult(models, 0L))
        }

        override fun cached(): ModelRefreshResult? = ModelRefreshResult(models, 0L)
    }

    override suspend fun health(): AIProviderHealth =
        AIProviderHealth(providerId, ProviderState.READY, 0L)

    override suspend fun complete(request: AIInferenceRequest): AppResult<AIInferenceResponse> {
        requests += request
        return result(request)
    }

    override suspend fun termsStatus(): AppResult<TermsStatus> =
        AppResult.Ok(TermsStatus(requiresAcceptance = false, accepted = true))

    override suspend fun termsText(): AppResult<String> = AppResult.Ok("terms")

    override suspend fun acceptTerms(): AppResult<TermsStatus> =
        AppResult.Ok(TermsStatus(requiresAcceptance = false, accepted = true))
}

class FailingProvider(error: AppError) : AIProvider by FakeProvider(result = { AppResult.Err(error) }) {
    val calls = mutableListOf<AIInferenceRequest>()
}
