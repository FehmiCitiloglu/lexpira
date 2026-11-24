package com.lexpira.core.ai.api

import com.lexpira.core.common.AppResult
import com.lexpira.core.common.preferences.AiAuthScheme
import com.lexpira.core.common.preferences.AiFallbackPolicy
import com.lexpira.core.common.preferences.AiProviderProtocol
import com.lexpira.core.common.preferences.AiTaskType
import kotlinx.coroutines.flow.Flow

/**
 * Integration type describing a provider family (e.g. OpenAI, Anthropic, Google Gemini Native,
 * EVREN, Ollama Native, LM Studio, Custom OpenAI-Compatible).
 */
data class ProviderDefinition(
    val definitionId: String,
    val displayName: String,
    val protocol: AiProviderProtocol,
    val defaultBaseUrl: String,
    val defaultAuthScheme: AiAuthScheme,
    val isLocal: Boolean,
    val advertisedCapabilities: Set<AICapability>,
)

/**
 * Concrete user-configured account or server instance of a [ProviderDefinition].
 * Multiple connections may share the same [definitionId]; each owns an isolated [connectionId]
 * used as its dedicated Keystore credential key.
 */
data class ProviderConnection(
    val connectionId: String,
    val definitionId: String,
    val displayName: String,
    val baseUrl: String,
    val protocol: AiProviderProtocol,
    val authScheme: AiAuthScheme,
    val isLocal: Boolean,
    val enabled: Boolean = true,
    val requiresApiKey: Boolean = true,
    val defaultModelId: String? = null,
    val allowCleartextLan: Boolean = false,
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L,
)

// ---- Composable Capability Interfaces -------------------------------------------

interface TextGenerationProvider {
    val providerId: String
    suspend fun generateText(request: AIInferenceRequest): AppResult<AIInferenceResponse>
}

interface StreamingProvider {
    val providerId: String
    fun streamText(request: AIInferenceRequest): Flow<AIStreamEvent>
}

interface VisionProvider {
    val providerId: String
    fun supportsVisionModel(modelId: String?): Boolean
    suspend fun analyzeVision(request: AIInferenceRequest): AppResult<AIInferenceResponse>
}

interface StructuredOutputProvider {
    val providerId: String
    suspend fun generateStructured(
        request: AIInferenceRequest,
        spec: StructuredOutputSpec,
    ): AppResult<AIInferenceResponse>
}

enum class EmbeddingTaskHint {
    DOCUMENT,
    QUERY,
}

data class EmbeddingRequest(
    val providerId: String,
    val modelId: String,
    val inputs: List<String>,
    val taskHint: EmbeddingTaskHint = EmbeddingTaskHint.DOCUMENT,
    val dimensions: Int? = null,
)

data class EmbeddingResponse(
    val providerId: String,
    val modelId: String,
    val vectors: List<FloatArray>,
    val dimensions: Int,
    val usage: AIUsageRecord? = null,
    val latencyMillis: Long = 0L,
)

interface EmbeddingProvider {
    val providerId: String
    suspend fun embed(request: EmbeddingRequest): AppResult<EmbeddingResponse>
}

data class RerankDocument(
    val id: String,
    val text: String,
)

data class RerankRequest(
    val providerId: String,
    val modelId: String,
    val query: String,
    val documents: List<RerankDocument>,
    val topN: Int = documents.size,
)

data class RerankScoredItem(
    val id: String,
    val originalIndex: Int,
    val score: Float,
)

data class RerankResponse(
    val providerId: String,
    val modelId: String,
    val results: List<RerankScoredItem>,
    val latencyMillis: Long = 0L,
)

interface RerankingProvider {
    val providerId: String
    suspend fun rerank(request: RerankRequest): AppResult<RerankResponse>
}

// ---- Task-Based Routing & Privacy Policy Contracts ------------------------------

data class TaskRoutingRequest(
    val taskType: AiTaskType,
    val requiredCapability: AICapability,
    val preferredProviderId: String? = null,
    val preferredModelId: String? = null,
    val requireLocalOnly: Boolean = false,
    val fallbackPolicyOverride: AiFallbackPolicy? = null,
)

data class TaskRouteCandidate(
    val provider: AIProvider,
    val modelId: String?,
    val isFallback: Boolean,
    val reason: String,
)

interface TaskRouter {
    suspend fun resolveCandidates(request: TaskRoutingRequest): AppResult<List<TaskRouteCandidate>>
}
