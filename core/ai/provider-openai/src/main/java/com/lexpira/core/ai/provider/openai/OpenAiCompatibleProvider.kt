package com.lexpira.core.ai.provider.openai

import com.lexpira.core.ai.api.AICapability
import com.lexpira.core.ai.api.AIInferenceRequest
import com.lexpira.core.ai.api.AIInferenceResponse
import com.lexpira.core.ai.api.AIModelDiscovery
import com.lexpira.core.ai.api.AIProvider
import com.lexpira.core.ai.api.AIProviderHealth
import com.lexpira.core.ai.api.AIRequestType
import com.lexpira.core.ai.api.AIStreamEvent
import com.lexpira.core.ai.api.AIUsageRecord
import com.lexpira.core.ai.api.CapabilityClaim
import com.lexpira.core.ai.api.CapabilityEvidence
import com.lexpira.core.ai.api.EmbeddingProvider
import com.lexpira.core.ai.api.EmbeddingRequest
import com.lexpira.core.ai.api.EmbeddingResponse
import com.lexpira.core.ai.api.ProviderState
import com.lexpira.core.ai.api.RerankRequest
import com.lexpira.core.ai.api.RerankResponse
import com.lexpira.core.ai.api.RerankingProvider
import com.lexpira.core.ai.api.StreamingProvider
import com.lexpira.core.ai.api.StructuredOutputProvider
import com.lexpira.core.ai.api.StructuredOutputSpec
import com.lexpira.core.ai.api.TermsStatus
import com.lexpira.core.ai.api.TextGenerationProvider
import com.lexpira.core.ai.api.VisionProvider
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.common.preferences.AiProviderProfile
import com.lexpira.core.common.preferences.AiProviderProtocol
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.security.CredentialStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow

class OpenAiCompatibleProvider(
    private val profile: AiProviderProfile,
    private val credentials: CredentialStore,
    private val preferencesStore: UserPreferenceSource,
    private val httpClient: OpenAiCompatibleHttpClient,
    private val timeProvider: TimeProvider,
) : AIProvider,
    TextGenerationProvider,
    StreamingProvider,
    VisionProvider,
    StructuredOutputProvider,
    EmbeddingProvider,
    RerankingProvider {

    override val providerId: String = profile.id
    override val displayName: String = profile.displayName
    override val isLocalProvider: Boolean = profile.isLocalEndpoint()

    override val modelDiscovery: AIModelDiscovery = OpenAiModelDiscovery(
        profile = profile,
        credentials = credentials,
        httpClient = httpClient,
        timeProvider = timeProvider,
    )

    override suspend fun capabilities(): List<CapabilityClaim> = buildList {
        add(CapabilityClaim(AICapability.CONTEXT_EXPLANATION, CapabilityEvidence.INFERRED_FROM_NAME))
        add(CapabilityClaim(AICapability.TEXT_GENERATION, CapabilityEvidence.INFERRED_FROM_NAME))
        add(CapabilityClaim(AICapability.TEXT_TRANSLATION, CapabilityEvidence.INFERRED_FROM_NAME))
        add(CapabilityClaim(AICapability.STREAMING, CapabilityEvidence.INFERRED_FROM_NAME))
        add(CapabilityClaim(AICapability.VISION, CapabilityEvidence.INFERRED_FROM_NAME))
        if (profile.protocol != AiProviderProtocol.ANTHROPIC_MESSAGES) {
            add(CapabilityClaim(AICapability.EMBEDDING, CapabilityEvidence.INFERRED_FROM_NAME))
        }
        if (profile.protocol == AiProviderProtocol.OPENAI_COMPATIBLE || profile.protocol == AiProviderProtocol.LM_STUDIO) {
            add(CapabilityClaim(AICapability.RERANKING, CapabilityEvidence.UNKNOWN))
        }
    }

    override suspend fun health(): AIProviderHealth {
        val checkedAt = timeProvider.nowMillis()
        val apiKey = resolveApiKeyOrNull()
        if (profile.requiresApiKey && apiKey == null) {
            return AIProviderHealth(
                providerId = providerId,
                state = ProviderState.NOT_CONFIGURED,
                checkedAtMillis = checkedAt,
                detail = "${profile.displayName} API key is not configured.",
            )
        }
        return when (val models = modelDiscovery.refresh()) {
            is AppResult.Ok -> AIProviderHealth(
                providerId = providerId,
                state = ProviderState.READY,
                checkedAtMillis = checkedAt,
                detail = "${profile.displayName} ready (${models.value.models.size} models)",
            )
            is AppResult.Err -> {
                val state = when (models.error) {
                    is AppError.Authentication -> ProviderState.UNAUTHENTICATED
                    else -> ProviderState.UNAVAILABLE
                }
                AIProviderHealth(
                    providerId = providerId,
                    state = state,
                    checkedAtMillis = checkedAt,
                    detail = describeError(models.error),
                )
            }
        }
    }

    override suspend fun complete(request: AIInferenceRequest): AppResult<AIInferenceResponse> {
        val apiKey = resolveApiKeyOrNull()
        if (profile.requiresApiKey && apiKey == null) {
            return AppResult.Err(
                AppError.Authentication("${profile.displayName} API key is missing. Add it in AI Settings."),
            )
        }
        val prefs = preferencesStore.preferences.first().ai
        val resolvedModel = resolveModelId(request.modelId)
            ?: return AppResult.Err(
                AppError.FeatureUnavailable("No model selected for ${profile.displayName}."),
            )

        val startedAt = timeProvider.nowMillis()
        return when (
            val completion = httpClient.complete(
                profile = profile,
                apiKey = apiKey,
                modelId = resolvedModel,
                systemPrompt = request.systemPrompt,
                userContent = request.userContent,
                maxOutputTokens = request.maxOutputTokens.coerceAtLeast(16),
                temperature = request.temperature,
                imageAttachments = request.imageAttachments,
                responseFormat = request.responseFormat,
                timeoutMs = prefs.requestTimeoutMs,
            )
        ) {
            is AppResult.Err -> completion
            is AppResult.Ok -> {
                val value = completion.value
                val finishedAt = timeProvider.nowMillis()
                val duration = (finishedAt - startedAt).coerceAtLeast(0L)
                AppResult.Ok(
                    AIInferenceResponse(
                        text = value.text,
                        providerId = providerId,
                        modelId = value.modelId,
                        usage = AIUsageRecord(
                            providerId = providerId,
                            modelId = value.modelId,
                            promptTokens = value.promptTokens,
                            completionTokens = value.completionTokens,
                            totalTokens = value.totalTokens,
                            createdAtMillis = finishedAt,
                        ),
                        finishReason = value.finishReason,
                        latencyMillis = duration,
                    ),
                )
            }
        }
    }

    override fun streamComplete(request: AIInferenceRequest): Flow<AIStreamEvent> = flow {
        val apiKey = resolveApiKeyOrNull()
        if (profile.requiresApiKey && apiKey == null) {
            emit(AIStreamEvent.Failed(AppError.Authentication("${profile.displayName} API key is missing. Add it in AI Settings.")))
            return@flow
        }
        val prefs = preferencesStore.preferences.first().ai
        val resolvedModel = resolveModelId(request.modelId)
        if (resolvedModel == null) {
            emit(AIStreamEvent.Failed(AppError.FeatureUnavailable("No model selected for ${profile.displayName}.")))
            return@flow
        }
        emitAll(
            httpClient.streamComplete(
                profile = profile,
                apiKey = apiKey,
                modelId = resolvedModel,
                systemPrompt = request.systemPrompt,
                userContent = request.userContent,
                maxOutputTokens = request.maxOutputTokens.coerceAtLeast(16),
                temperature = request.temperature,
                imageAttachments = request.imageAttachments,
                responseFormat = request.responseFormat,
                timeoutMs = prefs.requestTimeoutMs,
                nowMillis = timeProvider::nowMillis,
            ),
        )
    }

    override suspend fun generateText(request: AIInferenceRequest): AppResult<AIInferenceResponse> =
        complete(request)

    override fun streamText(request: AIInferenceRequest): Flow<AIStreamEvent> =
        streamComplete(request)

    override fun supportsVisionModel(modelId: String?): Boolean {
        val target = modelId?.trim()?.takeIf { it.isNotEmpty() }
            ?: profile.defaultVisionModelId
            ?: profile.defaultModelId
            ?: return false
        val lower = target.lowercase()
        if (OpenAiModelDiscovery.isEmbeddingModelId(lower) || OpenAiModelDiscovery.isRerankModelId(lower)) {
            return false
        }
        val descriptor = modelDiscovery.descriptors().firstOrNull { it.modelId == target }
        if (descriptor != null) {
            return descriptor.supports(AICapability.VISION)
        }
        return target == profile.defaultVisionModelId || OpenAiModelDiscovery.isLikelyVisionModelId(lower)
    }

    override suspend fun analyzeVision(request: AIInferenceRequest): AppResult<AIInferenceResponse> {
        if (request.imageAttachments.isEmpty()) {
            return AppResult.Err(AppError.InvalidResponse("Vision analysis requires an image attachment."))
        }
        request.imageAttachments.forEach { attachment ->
            attachment.validate()?.let { return AppResult.Err(it) }
        }
        val resolvedModel = request.modelId?.takeIf { it.isNotBlank() }
            ?: profile.defaultVisionModelId
            ?: profile.defaultModelId
        if (!supportsVisionModel(resolvedModel)) {
            return AppResult.Err(
                AppError.FeatureUnavailable(
                    "Model '${resolvedModel ?: "unset"}' on ${profile.displayName} is not verified as vision-capable. Select a vision model instead of silently downgrading to text-only.",
                ),
            )
        }
        return complete(
            request.copy(
                requestType = AIRequestType.VISION_ANALYSIS,
                modelId = resolvedModel,
            ),
        )
    }

    override suspend fun generateStructured(
        request: AIInferenceRequest,
        spec: StructuredOutputSpec,
    ): AppResult<AIInferenceResponse> = complete(request.copy(responseFormat = spec))

    override suspend fun embed(request: EmbeddingRequest): AppResult<EmbeddingResponse> {
        val apiKey = resolveApiKeyOrNull()
        if (profile.requiresApiKey && apiKey == null) {
            return AppResult.Err(
                AppError.Authentication("${profile.displayName} API key is missing. Add it in AI Settings."),
            )
        }
        val prefs = preferencesStore.preferences.first().ai
        val startedAt = timeProvider.nowMillis()
        return when (
            val result = httpClient.embed(
                profile = profile,
                apiKey = apiKey,
                modelId = request.modelId,
                inputs = request.inputs,
                taskHint = request.taskHint,
                dimensions = request.dimensions,
                timeoutMs = prefs.requestTimeoutMs,
            )
        ) {
            is AppResult.Err -> result
            is AppResult.Ok -> {
                val finishedAt = timeProvider.nowMillis()
                val v = result.value
                AppResult.Ok(
                    EmbeddingResponse(
                        providerId = providerId,
                        modelId = v.modelId,
                        vectors = v.vectors,
                        dimensions = v.dimensions,
                        usage = AIUsageRecord(
                            providerId = providerId,
                            modelId = v.modelId,
                            promptTokens = v.promptTokens,
                            totalTokens = v.totalTokens,
                            createdAtMillis = finishedAt,
                        ),
                        latencyMillis = (finishedAt - startedAt).coerceAtLeast(0L),
                    ),
                )
            }
        }
    }

    override suspend fun rerank(request: RerankRequest): AppResult<RerankResponse> {
        val apiKey = resolveApiKeyOrNull()
        if (profile.requiresApiKey && apiKey == null) {
            return AppResult.Err(
                AppError.Authentication("${profile.displayName} API key is missing. Add it in AI Settings."),
            )
        }
        val prefs = preferencesStore.preferences.first().ai
        val startedAt = timeProvider.nowMillis()
        return when (
            val result = httpClient.rerank(
                profile = profile,
                apiKey = apiKey,
                modelId = request.modelId,
                query = request.query,
                documentIds = request.documents.map { it.id },
                documentTexts = request.documents.map { it.text },
                topN = request.topN,
                timeoutMs = prefs.requestTimeoutMs,
            )
        ) {
            is AppResult.Err -> result
            is AppResult.Ok -> {
                val finishedAt = timeProvider.nowMillis()
                AppResult.Ok(
                    RerankResponse(
                        providerId = providerId,
                        modelId = result.value.modelId,
                        results = result.value.results,
                        latencyMillis = (finishedAt - startedAt).coerceAtLeast(0L),
                    ),
                )
            }
        }
    }

    override suspend fun termsStatus(): AppResult<TermsStatus> =
        AppResult.Ok(
            TermsStatus(
                requiresAcceptance = false,
                accepted = true,
                version = "user-configured",
                textAvailable = true,
            ),
        )

    override suspend fun termsText(): AppResult<String> =
        AppResult.Ok(
            "${profile.displayName} connects directly using your configured endpoint (${profile.baseUrl}) and credentials. " +
                "Only the text snippets you explicitly approve are transmitted.",
        )

    override suspend fun acceptTerms(): AppResult<TermsStatus> = termsStatus()

    private fun resolveModelId(requestedModelId: String?): String? =
        requestedModelId?.takeIf { it.isNotBlank() }
            ?: profile.defaultModelId
            ?: modelDiscovery.cached()?.models?.firstOrNull()?.id

    private suspend fun resolveApiKeyOrNull(): String? {
        if (!credentials.hasApiKey(profile.id)) return null
        return when (val res = credentials.readApiKey(profile.id)) {
            is AppResult.Ok -> res.value.trim().ifEmpty { null }
            is AppResult.Err -> null
        }
    }

    private fun describeError(err: AppError): String = when (err) {
        is AppError.Authentication -> err.message
        is AppError.QuotaExceeded -> err.message
        is AppError.RateLimited -> err.retryAfterMillis?.let { "Rate limited (${it / 1000}s)" } ?: "Rate limited"
        is AppError.Timeout -> err.message
        is AppError.Network -> err.message
        is AppError.FeatureUnavailable -> err.message
        is AppError.InvalidResponse -> err.message
        is AppError.Security -> err.message
        is AppError.Http -> "HTTP ${err.code}: ${err.message}"
        is AppError.Unknown -> err.message
        else -> err.toString()
    }
}
