package com.lexpira.core.ai.domain

import com.lexpira.core.ai.api.AICapability
import com.lexpira.core.ai.api.AIModel
import com.lexpira.core.ai.api.AIProvider
import com.lexpira.core.ai.api.AIProviderRegistry
import com.lexpira.core.ai.api.AIRequestRouter
import com.lexpira.core.ai.api.CapabilityEvidence
import com.lexpira.core.ai.api.NoAi
import com.lexpira.core.ai.api.NoAiProvider
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.preferences.UserPreferenceSource
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Registry over every bound [AIProvider] (Hilt multibinding). [NoAiProvider] is always
 * present, so "no AI" is a real, selectable state.
 */
@Singleton
class DefaultAIProviderRegistry @Inject constructor(
    private val boundProviders: Set<@JvmSuppressWildcards AIProvider>,
    private val preferencesStore: UserPreferenceSource,
) : AIProviderRegistry {

    private val all: List<AIProvider> = listOf(NoAiProvider) + boundProviders

    override fun providers(): List<AIProvider> = all

    override fun provider(id: String): AIProvider? = all.firstOrNull { it.providerId == id }

    override suspend fun active(): AIProvider {
        val selected = preferencesStore.preferences.first().ai.providerId
        return provider(selected) ?: NoAiProvider
    }
}

/**
 * Capability-based routing. Selection order for auto mode:
 * 1. model with a confirmed (API/test) claim for the capability,
 * 2. model with any claim for the capability,
 * 3. the provider's "auto" routing entry (never a specific foundation model),
 * 4. the first known model.
 *
 * Unknown model identifiers selected manually are honored as-is — the registry never
 * hardcodes a fleet, and the provider decides how to route them.
 */
@Singleton
class DefaultAiRequestRouter @Inject constructor(
    private val registry: AIProviderRegistry,
) : AIRequestRouter {

    override suspend fun resolve(capability: AICapability, preferredModelId: String?): AppResult<AIModel> {
        val provider = registry.active()
        if (provider is NoAiProvider || provider.providerId == NoAi.PROVIDER_ID) {
            return AppResult.Err(AppError.FeatureUnavailable("AI is disabled"))
        }

        val normalizedPreferred = preferredModelId?.trim()?.takeIf { it.isNotEmpty() }
        if (normalizedPreferred != null) {
            val known = provider.modelDiscovery.cached()?.models?.firstOrNull { it.id == normalizedPreferred }
            return AppResult.Ok(
                known ?: AIModel(id = normalizedPreferred, providerId = provider.providerId, displayName = normalizedPreferred)
            )
        }

        val models = when (val cached = provider.modelDiscovery.cached()) {
            null -> when (val refreshed = provider.modelDiscovery.refresh()) {
                is AppResult.Ok -> refreshed.value.models
                is AppResult.Err -> return refreshed
            }
            else -> cached.models
        }
        if (models.isEmpty()) {
            return AppResult.Err(AppError.FeatureUnavailable("No models available from ${provider.displayName}"))
        }

        val confirmed = models.firstOrNull {
            it.evidenceFor(capability) == CapabilityEvidence.CONFIRMED_BY_API ||
                it.evidenceFor(capability) == CapabilityEvidence.CONFIRMED_BY_TEST
        }
        val anyClaim = models.firstOrNull { it.supports(capability) }
        val autoEntry = models.firstOrNull { it.id.equals("auto", ignoreCase = true) }
        val chatFallback = models.firstOrNull {
            it.supports(AICapability.CONTEXT_EXPLANATION) || it.supports(AICapability.TEXT_GENERATION)
        }
        return AppResult.Ok(confirmed ?: anyClaim ?: autoEntry ?: chatFallback ?: models.first())
    }
}