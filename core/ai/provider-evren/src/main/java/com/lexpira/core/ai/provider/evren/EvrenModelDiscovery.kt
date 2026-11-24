package com.lexpira.core.ai.provider.evren

import com.lexpira.core.ai.api.AICapability
import com.lexpira.core.ai.api.AIModel
import com.lexpira.core.ai.api.AIModelDiscovery
import com.lexpira.core.ai.api.CapabilityClaim
import com.lexpira.core.ai.api.CapabilityEvidence
import com.lexpira.core.ai.api.ModelDescriptor
import com.lexpira.core.ai.api.ModelRefreshResult
import com.lexpira.core.ai.api.ModelVerificationStatus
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
        credentialStore = credentialStore,
    )

    internal constructor(
        http: EvrenHttpClient,
        credentialStore: com.lexpira.core.security.CredentialStore,
    ) : this(
        http = http,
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
                        val refreshedAt = System.currentTimeMillis()
                        val models = decoded.value.data
                            .filterNot { it.id.trim().lowercase() in EvrenConfig.RETIRED_MODEL_IDS }
                            .map { it.toAiModel() }
                            .sortedBy(::modelSortPriority)
                        val result = ModelRefreshResult(
                            models = models,
                            refreshedAtMillis = refreshedAt,
                            unknownModelIds = models.filter { it.capabilities.isEmpty() }.map { it.id },
                            descriptors = models.map { it.toDescriptor(refreshedAt) },
                        )
                        cachedResult = result
                        AppResult.Ok(result)
                    }
                }
            }
        }
    }

    override fun cached(): ModelRefreshResult? = cachedResult

    override fun descriptors(): List<ModelDescriptor> =
        cachedResult?.let { snap -> snap.descriptors.ifEmpty { snap.models.map { it.toDescriptor(snap.refreshedAtMillis) } } }.orEmpty()

    private fun EvrenModelEntry.toAiModel(): AIModel {
        val claims = ArrayList<CapabilityClaim>()
        val normalizedTask = task?.trim()?.lowercase()
        val isChatTask = normalizedTask in EvrenConfig.CHAT_TASKS
        val isExplicitNonChatTask = normalizedTask in EvrenConfig.NON_CHAT_TASKS

        when (normalizedTask) {
            "chat", "completion", "instruct" -> {
                claims += CapabilityClaim(AICapability.TEXT_GENERATION, CapabilityEvidence.CONFIRMED_BY_API)
                claims += CapabilityClaim(AICapability.CONTEXT_EXPLANATION, CapabilityEvidence.CONFIRMED_BY_API)
            }
            "vision_chat" -> {
                claims += CapabilityClaim(AICapability.TEXT_GENERATION, CapabilityEvidence.CONFIRMED_BY_API)
                claims += CapabilityClaim(AICapability.CONTEXT_EXPLANATION, CapabilityEvidence.CONFIRMED_BY_API)
                claims += CapabilityClaim(AICapability.VISION, CapabilityEvidence.CONFIRMED_BY_API)
            }
            "ocr" -> claims += CapabilityClaim(AICapability.OCR, CapabilityEvidence.CONFIRMED_BY_API)
            "embedding", "embeddings" ->
                claims += CapabilityClaim(AICapability.EMBEDDING, CapabilityEvidence.CONFIRMED_BY_API)
            "rerank", "reranking" ->
                claims += CapabilityClaim(AICapability.RERANKING, CapabilityEvidence.CONFIRMED_BY_API)
            "stt", "asr", "transcription", "audio_transcription", "speech" ->
                claims += CapabilityClaim(AICapability.SPEECH_RECOGNITION, CapabilityEvidence.CONFIRMED_BY_API)
        }

        // Only treat raw modalities as general chat/vision capabilities for chat-capable
        // or untyped entries; never let OCR/guard/decision models leak into chat routing.
        if (!isExplicitNonChatTask && (isChatTask || normalizedTask == null)) {
            modalities?.forEach { modality ->
                when (modality.lowercase()) {
                    "text" -> claims += CapabilityClaim(AICapability.TEXT_GENERATION, CapabilityEvidence.CONFIRMED_BY_API)
                    "image", "vision", "video" ->
                        claims += CapabilityClaim(AICapability.VISION, CapabilityEvidence.CONFIRMED_BY_API)
                    "audio" ->
                        claims += CapabilityClaim(AICapability.SPEECH_RECOGNITION, CapabilityEvidence.CONFIRMED_BY_API)
                }
            }
        }

        // Name-based guesses are explicitly unverified and never equal to confirmed claims.
        if (!isExplicitNonChatTask && id.contains("translate", ignoreCase = true)) {
            claims += CapabilityClaim(AICapability.TEXT_TRANSLATION, CapabilityEvidence.INFERRED_FROM_NAME)
        }

        val unique = claims.distinctBy { it.capability }
        val status = if (unique.any { it.evidence == CapabilityEvidence.CONFIRMED_BY_API }) {
            ModelVerificationStatus.REPORTED_BY_API
        } else {
            ModelVerificationStatus.UNKNOWN
        }
        return AIModel(
            id = id,
            providerId = EvrenConfig.PROVIDER_ID,
            displayName = formatDisplayName(id, normalizedTask),
            capabilities = unique,
            maxContextTokens = contextLength,
            maxOutputTokens = maxOutputTokens,
            verificationStatus = status,
        )
    }

    private fun formatDisplayName(id: String, normalizedTask: String?): String = when {
        id.equals("auto", ignoreCase = true) -> "Auto (EVREN routing)"
        normalizedTask == "vision_chat" -> "$id (Fast + Vision)"
        else -> id
    }

    private fun modelSortPriority(model: AIModel): Int = when (model.id.lowercase()) {
        "auto" -> 0
        "qwen3-vl-30b" -> 1
        "gemma-4-31b" -> 2
        "qwen3.8-flash-next" -> 3
        "glm-5.3" -> 4
        "deepseek-v4.1-flash" -> 5
        else -> if (model.supports(AICapability.CONTEXT_EXPLANATION) || model.supports(AICapability.TEXT_GENERATION)) {
            10
        } else {
            50
        }
    }
}