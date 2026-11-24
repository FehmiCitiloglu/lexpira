package com.lexpira.core.ai.api

import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult

/**
 * Explicit verification status for discovered or user-configured models.
 * Unknown capabilities and limits are never fabricated.
 */
enum class ModelVerificationStatus {
    VERIFIED,
    REPORTED_BY_API,
    CONFIGURED_BY_USER,
    UNKNOWN,
    UNSUPPORTED,
}

/**
 * Input / output modalities supported by a model.
 */
enum class AIModality {
    TEXT,
    IMAGE,
    AUDIO,
    EMBEDDING,
}

/**
 * Rich runtime descriptor for a model exposed by a specific [ProviderConnection].
 * Preserves unknown fields explicitly as `null` rather than fabricating context sizes or pricing.
 */
data class ModelDescriptor(
    val providerConnectionId: String,
    val modelId: String,
    val displayName: String = modelId,
    val contextWindow: Int? = null,
    val maximumOutputTokens: Int? = null,
    val inputModalities: Set<AIModality> = setOf(AIModality.TEXT),
    val outputModalities: Set<AIModality> = setOf(AIModality.TEXT),
    val capabilities: List<CapabilityClaim> = emptyList(),
    val embeddingDimensions: Int? = null,
    val supportedParameters: Set<String> = emptySet(),
    val pricingMetadata: String? = null,
    val discoveryTimestamp: Long = 0L,
    val verificationStatus: ModelVerificationStatus = ModelVerificationStatus.UNKNOWN,
) {
    fun supports(capability: AICapability): Boolean =
        capabilities.any { it.capability == capability && it.evidence != CapabilityEvidence.UNKNOWN }

    fun toAiModel(): AIModel = AIModel(
        id = modelId,
        providerId = providerConnectionId,
        displayName = displayName,
        capabilities = capabilities,
        maxContextTokens = contextWindow,
        maxOutputTokens = maximumOutputTokens,
        verificationStatus = verificationStatus,
        embeddingDimensions = embeddingDimensions,
    )
}

/**
 * A model as reported by the provider at runtime. The app never maintains a hardcoded
 * authoritative fleet; identifiers unknown to this build are still representable.
 */
data class AIModel(
    val id: String,
    val providerId: String,
    val displayName: String = id,
    val capabilities: List<CapabilityClaim> = emptyList(),
    val maxContextTokens: Int? = null,
    val maxOutputTokens: Int? = null,
    val verificationStatus: ModelVerificationStatus = ModelVerificationStatus.UNKNOWN,
    val embeddingDimensions: Int? = null,
) {
    fun evidenceFor(capability: AICapability): CapabilityEvidence =
        capabilities.firstOrNull { it.capability == capability }?.evidence ?: CapabilityEvidence.UNKNOWN

    fun supports(capability: AICapability): Boolean = evidenceFor(capability) != CapabilityEvidence.UNKNOWN

    /** Stable fallback for identifiers this build has never seen. */
    fun displayNameOrUnknown(): String = displayName.ifBlank { id }

    fun toDescriptor(discoveryTimestamp: Long = 0L): ModelDescriptor {
        val inputs = buildSet {
            add(AIModality.TEXT)
            if (supports(AICapability.VISION)) add(AIModality.IMAGE)
            if (supports(AICapability.SPEECH_RECOGNITION)) add(AIModality.AUDIO)
        }
        val outputs = buildSet {
            if (supports(AICapability.EMBEDDING)) add(AIModality.EMBEDDING)
            if (supports(AICapability.TEXT_GENERATION) || supports(AICapability.CONTEXT_EXPLANATION) || isEmpty()) {
                add(AIModality.TEXT)
            }
        }
        val status = when {
            verificationStatus != ModelVerificationStatus.UNKNOWN -> verificationStatus
            capabilities.any { it.evidence == CapabilityEvidence.CONFIRMED_BY_TEST } -> ModelVerificationStatus.VERIFIED
            capabilities.any { it.evidence == CapabilityEvidence.CONFIRMED_BY_API } -> ModelVerificationStatus.REPORTED_BY_API
            else -> ModelVerificationStatus.UNKNOWN
        }
        return ModelDescriptor(
            providerConnectionId = providerId,
            modelId = id,
            displayName = displayNameOrUnknown(),
            contextWindow = maxContextTokens,
            maximumOutputTokens = maxOutputTokens,
            inputModalities = inputs,
            outputModalities = outputs,
            capabilities = capabilities,
            embeddingDimensions = embeddingDimensions,
            discoveryTimestamp = discoveryTimestamp,
            verificationStatus = status,
        )
    }
}

/**
 * Runtime model discovery. Refresh results are cached with a timestamp; removed models
 * are tolerated (selection falls back to auto routing).
 */
interface AIModelDiscovery {
    suspend fun refresh(): AppResult<ModelRefreshResult>
    fun cached(): ModelRefreshResult?

    /**
     * Full capability-rich model descriptors (including dedicated embedding and reranking models
     * that may be excluded from primary chat model lists).
     */
    fun descriptors(): List<ModelDescriptor> =
        cached()?.let { snap -> snap.models.map { it.toDescriptor(snap.refreshedAtMillis) } }.orEmpty()
}

data class ModelRefreshResult(
    val models: List<AIModel>,
    val refreshedAtMillis: Long,
    /** Models listed by the provider that this build has no prior knowledge of. */
    val unknownModelIds: List<String> = emptyList(),
    /** Rich descriptors including dedicated embedding, reranking, and vision models. */
    val descriptors: List<ModelDescriptor> = emptyList(),
)

/** Routes an inference need to a concrete model using capability evidence. */
interface AIRequestRouter {
    suspend fun resolve(
        capability: AICapability,
        preferredModelId: String?,
    ): AppResult<AIModel>
}