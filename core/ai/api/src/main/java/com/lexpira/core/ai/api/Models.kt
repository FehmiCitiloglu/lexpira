package com.lexpira.core.ai.api

import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult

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
) {
    fun evidenceFor(capability: AICapability): CapabilityEvidence =
        capabilities.firstOrNull { it.capability == capability }?.evidence ?: CapabilityEvidence.UNKNOWN

    fun supports(capability: AICapability): Boolean = evidenceFor(capability) != CapabilityEvidence.UNKNOWN

    /** Stable fallback for identifiers this build has never seen. */
    fun displayNameOrUnknown(): String = displayName.ifBlank { id }
}

/**
 * Runtime model discovery. Refresh results are cached with a timestamp; removed models
 * are tolerated (selection falls back to auto routing).
 */
interface AIModelDiscovery {
    suspend fun refresh(): AppResult<ModelRefreshResult>
    fun cached(): ModelRefreshResult?
}

data class ModelRefreshResult(
    val models: List<AIModel>,
    val refreshedAtMillis: Long,
    /** Models listed by the provider that this build has no prior knowledge of. */
    val unknownModelIds: List<String> = emptyList(),
)

/** Routes an inference need to a concrete model using capability evidence. */
interface AIRequestRouter {
    suspend fun resolve(
        capability: AICapability,
        preferredModelId: String?,
    ): AppResult<AIModel>
}