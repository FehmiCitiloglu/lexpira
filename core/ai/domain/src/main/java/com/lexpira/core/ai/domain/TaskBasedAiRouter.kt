package com.lexpira.core.ai.domain

import com.lexpira.core.ai.api.AICapability
import com.lexpira.core.ai.api.AIProvider
import com.lexpira.core.ai.api.AIProviderRegistry
import com.lexpira.core.ai.api.CapabilityEvidence
import com.lexpira.core.ai.api.EmbeddingProvider
import com.lexpira.core.ai.api.NoAi
import com.lexpira.core.ai.api.NoAiProvider
import com.lexpira.core.ai.api.RerankingProvider
import com.lexpira.core.ai.api.TaskRouteCandidate
import com.lexpira.core.ai.api.TaskRouter
import com.lexpira.core.ai.api.TaskRoutingRequest
import com.lexpira.core.ai.api.VisionProvider
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.preferences.AiFallbackPolicy
import com.lexpira.core.common.preferences.AiPreferences
import com.lexpira.core.common.preferences.UserPreferenceSource
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Capability- and privacy-aware per-task model router.
 *
 * Guarantees:
 * - Honors explicit per-task routes (`AiPreferences.taskRoutes[task.name]`) first.
 * - Never routes to cloud providers when `fallbackPolicy == LOCAL_ONLY`, `requireLocalOnly == true`,
 *   or `cloudProcessingEnabled == false` (local providers such as Ollama/LM Studio remain allowed).
 * - Never silently falls back to an unapproved provider:
 *   - `DISABLED`: zero cross-provider fallback.
 *   - `SAME_PROVIDER_ONLY`: allows alternate model within the same provider connection only.
 *   - `APPROVED_PROVIDERS_ONLY`: allows fallback strictly to providers in `approvedFallbackProviderIds`.
 *   - `LOCAL_ONLY`: allows only local/LAN providers; never routes to cloud.
 * - Never downgrades `AICapability.VISION` to a text-only model.
 */
@Singleton
class TaskBasedAiRouter @Inject constructor(
    private val registry: AIProviderRegistry,
    private val preferencesStore: UserPreferenceSource,
) : TaskRouter {

    override suspend fun resolveCandidates(request: TaskRoutingRequest): AppResult<List<TaskRouteCandidate>> {
        val ai = preferencesStore.preferences.first().ai
        if (registry is DefaultAIProviderRegistry) {
            registry.syncProfiles(ai.customProviders)
        }
        val effectivePolicy = request.fallbackPolicyOverride ?: ai.fallbackPolicy
        val localOnly = request.requireLocalOnly || effectivePolicy == AiFallbackPolicy.LOCAL_ONLY

        val configuredRoute = ai.routeFor(request.taskType)
        val primaryProviderId = request.preferredProviderId
            ?.takeIf { it.isNotBlank() }
            ?: configuredRoute?.providerId
            ?: ai.providerId

        val isEmbedOrRerank = request.requiredCapability == AICapability.EMBEDDING ||
            request.requiredCapability == AICapability.RERANKING
        val allowAutoRemoteRerank = request.preferredModelId?.isNotBlank() == true ||
            request.preferredProviderId?.isNotBlank() == true ||
            configuredRoute != null

        val primaryModelId = request.preferredModelId?.takeIf { it.isNotBlank() }
            ?: if (primaryProviderId == configuredRoute?.providerId) configuredRoute.modelId else null
            ?: if (!isEmbedOrRerank) ai.effectiveModelIdFor(primaryProviderId) else null

        val candidates = mutableListOf<TaskRouteCandidate>()
        val seenKeys = mutableSetOf<String>()

        fun tryAddCandidate(provider: AIProvider, modelId: String?, isFallback: Boolean, reason: String) {
            if (provider is NoAiProvider || provider.providerId == NoAi.PROVIDER_ID) return
            if (!isProviderAllowedByPrivacy(provider, ai, localOnly)) return
            if (!supportsRequiredInterface(provider, request.requiredCapability)) return
            val resolvedModel = resolveModelForCapability(
                provider = provider,
                preferredModelId = modelId,
                capability = request.requiredCapability,
                ai = ai,
                allowAutoRemoteRerank = allowAutoRemoteRerank,
            )
            if (request.requiredCapability == AICapability.VISION) {
                val visionProvider = provider as? VisionProvider ?: return
                if (!visionProvider.supportsVisionModel(resolvedModel) &&
                    !isConfirmedByTest(ai, provider.providerId, resolvedModel, AICapability.VISION)
                ) {
                    return
                }
            }
            if ((request.requiredCapability == AICapability.EMBEDDING || request.requiredCapability == AICapability.RERANKING) &&
                resolvedModel.isNullOrBlank()
            ) {
                return
            }
            val key = "${provider.providerId}::${resolvedModel.orEmpty()}"
            if (seenKeys.add(key)) {
                candidates += TaskRouteCandidate(
                    provider = provider,
                    modelId = resolvedModel,
                    isFallback = isFallback,
                    reason = reason,
                )
            }
        }

        // 1. Primary route
        val primaryProvider = registry.provider(primaryProviderId)
        if (primaryProvider != null && primaryProvider !is NoAiProvider) {
            tryAddCandidate(
                provider = primaryProvider,
                modelId = primaryModelId,
                isFallback = false,
                reason = if (configuredRoute != null) "task_route:${request.taskType.name}" else "active_provider",
            )
            // Same-provider fallback model when policy allows it
            if (effectivePolicy == AiFallbackPolicy.SAME_PROVIDER_ONLY ||
                effectivePolicy == AiFallbackPolicy.APPROVED_PROVIDERS_ONLY ||
                (effectivePolicy == AiFallbackPolicy.LOCAL_ONLY && primaryProvider.isLocalProvider)
            ) {
                val altModel = resolveAlternateModel(primaryProvider, primaryModelId, request.requiredCapability, ai)
                if (altModel != null && altModel != primaryModelId) {
                    tryAddCandidate(
                        provider = primaryProvider,
                        modelId = altModel,
                        isFallback = true,
                        reason = "same_provider_fallback",
                    )
                }
            }
        }

        // 2. Cross-provider fallback strictly governed by fallbackPolicy
        when (effectivePolicy) {
            AiFallbackPolicy.DISABLED, AiFallbackPolicy.SAME_PROVIDER_ONLY -> Unit
            AiFallbackPolicy.APPROVED_PROVIDERS_ONLY -> {
                ai.approvedFallbackProviderIds
                    .filter { it != primaryProviderId }
                    .forEach { fallbackId ->
                        val provider = registry.provider(fallbackId) ?: return@forEach
                        val model = if (!isEmbedOrRerank) ai.effectiveModelIdFor(fallbackId) else null
                        tryAddCandidate(
                            provider = provider,
                            modelId = model,
                            isFallback = true,
                            reason = "approved_provider_fallback",
                        )
                    }
            }
            AiFallbackPolicy.LOCAL_ONLY -> {
                registry.providers()
                    .filter { it !is NoAiProvider && it.isLocalProvider && it.providerId != primaryProviderId }
                    .forEach { localProvider ->
                        val model = if (!isEmbedOrRerank) ai.effectiveModelIdFor(localProvider.providerId) else null
                        tryAddCandidate(
                            provider = localProvider,
                            modelId = model,
                            isFallback = true,
                            reason = "local_only_fallback",
                        )
                    }
            }
        }

        if (candidates.isEmpty()) {
            val detail = when {
                localOnly -> "No local-only AI provider is configured for ${request.taskType.name} (${request.requiredCapability.name}). Cloud fallback is blocked by LOCAL_ONLY policy."
                !ai.cloudProcessingEnabled -> "Cloud AI processing is disabled and no compatible local provider is configured for ${request.taskType.name}."
                request.requiredCapability == AICapability.VISION ->
                    "No verified vision-capable provider/model is configured for ${request.taskType.name}. Text-only downgrade is not permitted."
                request.requiredCapability == AICapability.EMBEDDING ->
                    "No embedding-capable provider/model is configured. Configure an embedding model in AI Settings."
                request.requiredCapability == AICapability.RERANKING ->
                    "No dedicated reranking provider/model is configured."
                else -> "No approved AI provider is configured for ${request.taskType.name}. Configure a provider in AI Settings."
            }
            return AppResult.Err(AppError.FeatureUnavailable(detail))
        }
        return AppResult.Ok(candidates)
    }

    private fun isProviderAllowedByPrivacy(
        provider: AIProvider,
        ai: AiPreferences,
        localOnly: Boolean,
    ): Boolean {
        if (localOnly && !provider.isLocalProvider) return false
        if (!provider.isLocalProvider && !ai.cloudProcessingEnabled) return false
        val profile = ai.customProviders.firstOrNull { it.id == provider.providerId }
        if (profile != null && !profile.enabled) return false
        return true
    }

    private fun supportsRequiredInterface(provider: AIProvider, capability: AICapability): Boolean =
        when (capability) {
            AICapability.EMBEDDING -> provider is EmbeddingProvider
            AICapability.RERANKING -> provider is RerankingProvider
            AICapability.VISION -> provider is VisionProvider
            else -> true
        }

    private fun resolveModelForCapability(
        provider: AIProvider,
        preferredModelId: String?,
        capability: AICapability,
        ai: AiPreferences,
        allowAutoRemoteRerank: Boolean = false,
    ): String? {
        val profile = ai.customProviders.firstOrNull { it.id == provider.providerId }
        val explicit = preferredModelId?.trim()?.takeIf { it.isNotEmpty() }
        if (explicit != null) {
            val lower = explicit.lowercase()
            val desc = provider.modelDiscovery.descriptors().firstOrNull { it.modelId == explicit }
            when (capability) {
                AICapability.EMBEDDING -> {
                    val ok = lower != "auto" && (
                        desc?.supports(AICapability.EMBEDDING) == true ||
                            isConfirmedByTest(ai, provider.providerId, explicit, AICapability.EMBEDDING) ||
                            (desc == null && "embed" in lower)
                        )
                    if (ok) return explicit
                }
                AICapability.RERANKING -> {
                    val ok = lower != "auto" && (
                        desc?.supports(AICapability.RERANKING) == true ||
                            isConfirmedByTest(ai, provider.providerId, explicit, AICapability.RERANKING) ||
                            (desc == null && "rerank" in lower)
                        )
                    if (ok) return explicit
                }
                AICapability.VISION -> {
                    val ok = lower != "auto" && (
                        (provider as? VisionProvider)?.supportsVisionModel(explicit) == true ||
                            desc?.supports(AICapability.VISION) == true ||
                            isConfirmedByTest(ai, provider.providerId, explicit, AICapability.VISION)
                        )
                    if (ok) return explicit
                }
                else -> return explicit
            }
        }
        when (capability) {
            AICapability.EMBEDDING -> profile?.defaultEmbeddingModelId?.takeIf { it.isNotBlank() }?.let { return it }
            AICapability.RERANKING -> {
                profile?.defaultRerankModelId?.takeIf { it.isNotBlank() }?.let { return it }
                // Avoid firing unsolicited extra remote /rerank round-trips on every RAG query
                // unless the user explicitly configured a RERANKING task route or default rerank model.
                if (!provider.isLocalProvider && !allowAutoRemoteRerank) return null
            }
            AICapability.VISION -> profile?.defaultVisionModelId?.takeIf { it.isNotBlank() }?.let { return it }
            else -> Unit
        }
        val descriptors = provider.modelDiscovery.descriptors()
        // 1. Confirmed by live test
        descriptors.firstOrNull {
            isConfirmedByTest(ai, provider.providerId, it.modelId, capability)
        }?.let { return it.modelId }
        // 2. Confirmed by API
        descriptors.firstOrNull { desc ->
            desc.capabilities.any { it.capability == capability && it.evidence == CapabilityEvidence.CONFIRMED_BY_API }
        }?.let { return it.modelId }
        // 3. Any matching capability claim
        descriptors.firstOrNull { it.supports(capability) }?.let { return it.modelId }
        // 4. Default chat model for text tasks
        if (capability in setOf(
                AICapability.TEXT_GENERATION,
                AICapability.CONTEXT_EXPLANATION,
                AICapability.TEXT_TRANSLATION,
                AICapability.STREAMING,
                AICapability.STRUCTURED_OUTPUT,
            )
        ) {
            return profile?.defaultModelId ?: provider.modelDiscovery.cached()?.models?.firstOrNull()?.id
        }
        return null
    }

    private fun resolveAlternateModel(
        provider: AIProvider,
        excludedModelId: String?,
        capability: AICapability,
        ai: AiPreferences,
    ): String? {
        val descriptors = provider.modelDiscovery.descriptors()
            .filter { it.modelId != excludedModelId }
        return descriptors.firstOrNull { isConfirmedByTest(ai, provider.providerId, it.modelId, capability) }?.modelId
            ?: descriptors.firstOrNull { it.supports(capability) }?.modelId
    }

    private fun isConfirmedByTest(
        ai: AiPreferences,
        providerId: String,
        modelId: String?,
        capability: AICapability,
    ): Boolean {
        if (modelId.isNullOrBlank()) return false
        return capability.name in ai.confirmedCapabilitiesFor(providerId, modelId)
    }
}
