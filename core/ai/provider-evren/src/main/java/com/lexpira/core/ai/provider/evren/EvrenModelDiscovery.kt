package com.lexpira.core.ai.provider.evren

import com.lexpira.core.ai.api.AICapability
import com.lexpira.core.ai.api.AIModel
import com.lexpira.core.ai.api.AIModelDiscovery
import com.lexpira.core.ai.api.CapabilityClaim
import com.lexpira.core.ai.api.CapabilityEvidence
import com.lexpira.core.ai.api.ModelRefreshResult
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Runtime model discovery over `GET /v1/models`. The fleet is never hardcoded:
 * whatever the account lists is what the app offers, and identifiers this build has
 * never seen are representable and reported as [ModelRefreshResult.unknownModelIds].
 */
@Singleton
class EvrenModelDiscovery internal constructor(
    private val http: EvrenHttpClient,
    private val apiKeyProvider: suspend () -> AppResult<String>,
) : AIModelDiscovery {

    @Inject
    constructor(
        credentialStore: com.lexpira.core.security.CredentialStore,
    ) : this(
        http = EvrenHttpClient(),
        apiKeyProvider = {
            when (val key = credentialStore.readApiKey(EvrenConfig.PROVIDER_ID)) {
                is AppResult.Ok -> AppResult.Ok(key.value)
                is AppResult.Err -> AppResult.Err(AppError.Authentication("No EVREN API key configured"))
            }
        },
    )

    @Volatile
    private var cachedResult: ModelRefreshResult? = null

    override suspend fun refresh(): AppResult<ModelRefreshResult> {
        val apiKey = when (val key = apiKeyProvider()) {
            is AppResult.Ok -> key.value
            is AppResult.Err -> return key
        }
        return when (val response = http.get(EvrenConfig.PATH_MODELS, apiKey, timeoutMillis = 20_000L)) {
            is AppResult.Err -> response
            is AppResult.Ok -> {
                when (val decoded = http.decode(response.value.body, EvrenModelsResponse.serializer())) {
                    is AppResult.Err -> decoded
                    is AppResult.Ok -> {
                        val models = decoded.value.data.map { it.toAiModel() }
                        val result = ModelRefreshResult(
                            models = models,
                            refreshedAtMillis = System.currentTimeMillis(),
                            unknownModelIds = models.filter { it.capabilities.isEmpty() }.map { it.id },
                        )
                        cachedResult = result
                        AppResult.Ok(result)
                    }
                }
            }
        }
    }

    override fun cached(): ModelRefreshResult? = cachedResult

    private fun EvrenModelEntry.toAiModel(): AIModel {
        val claims = ArrayList<CapabilityClaim>()

        when (task?.lowercase()) {
            "chat", "completion", "instruct" -> {
                claims += CapabilityClaim(AICapability.TEXT_GENERATION, CapabilityEvidence.CONFIRMED_BY_API)
                claims += CapabilityClaim(AICapability.CONTEXT_EXPLANATION, CapabilityEvidence.CONFIRMED_BY_API)
            }
            "ocr" -> claims += CapabilityClaim(AICapability.OCR, CapabilityEvidence.CONFIRMED_BY_API)
            "embedding", "embeddings" ->
                claims += CapabilityClaim(AICapability.EMBEDDING, CapabilityEvidence.CONFIRMED_BY_API)
            "rerank", "reranking" ->
                claims += CapabilityClaim(AICapability.RERANKING, CapabilityEvidence.CONFIRMED_BY_API)
            "stt", "asr", "transcription", "speech" ->
                claims += CapabilityClaim(AICapability.SPEECH_RECOGNITION, CapabilityEvidence.CONFIRMED_BY_API)
        }

        modalities?.forEach { modality ->
            when (modality.lowercase()) {
                "text" -> claims += CapabilityClaim(AICapability.TEXT_GENERATION, CapabilityEvidence.CONFIRMED_BY_API)
                "image", "vision", "video" ->
                    claims += CapabilityClaim(AICapability.VISION, CapabilityEvidence.CONFIRMED_BY_API)
                "audio" ->
                    claims += CapabilityClaim(AICapability.SPEECH_RECOGNITION, CapabilityEvidence.CONFIRMED_BY_API)
            }
        }

        // Name-based guesses are explicitly unverified and never equal to confirmed claims.
        if (id.contains("translate", ignoreCase = true)) {
            claims += CapabilityClaim(AICapability.TEXT_TRANSLATION, CapabilityEvidence.INFERRED_FROM_NAME)
        }

        val unique = claims.distinctBy { it.capability }
        return AIModel(
            id = id,
            providerId = EvrenConfig.PROVIDER_ID,
            displayName = if (id.equals("auto", ignoreCase = true)) "Auto (EVREN routing)" else id,
            capabilities = unique,
        )
    }
}