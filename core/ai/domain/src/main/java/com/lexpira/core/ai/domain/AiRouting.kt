package com.lexpira.core.ai.domain

import com.lexpira.core.ai.api.AICapability
import com.lexpira.core.ai.api.AIModel
import com.lexpira.core.ai.api.AIProvider
import com.lexpira.core.ai.api.AIProviderRegistry
import com.lexpira.core.ai.api.AIRequestRouter
import com.lexpira.core.ai.api.CapabilityEvidence
import com.lexpira.core.ai.api.CustomAiProviderFactory
import com.lexpira.core.ai.api.NoAi
import com.lexpira.core.ai.api.NoAiProvider
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.preferences.AiProviderProfile
import com.lexpira.core.common.preferences.UserPreferenceSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Registry over every bound [AIProvider] (Hilt multibinding) plus dynamically configured
 * preset and custom OpenAI-compatible providers stored in [UserPreferenceSource].
 * [NoAiProvider] is always present, so "no AI" is a real, selectable state.
 */
@Singleton
class DefaultAIProviderRegistry @Inject constructor(
    private val boundProviders: Set<@JvmSuppressWildcards AIProvider>,
    private val preferencesStore: UserPreferenceSource,
    private val customProviderFactory: Optional<CustomAiProviderFactory>,
) : AIProviderRegistry {

    constructor(
        boundProviders: Set<AIProvider>,
        preferencesStore: UserPreferenceSource,
    ) : this(boundProviders, preferencesStore, Optional.empty())

    private val staticProviders: List<AIProvider> = listOf(NoAiProvider) + boundProviders
    private val staticIds: Set<String> = staticProviders.map { it.providerId }.toSet()
    private val cachedCustomProviders = ConcurrentHashMap<AiProviderProfile, AIProvider>()

    @Volatile
    private var latestProfiles: List<AiProviderProfile> = emptyList()

    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    init {
        syncScope.launch {
            preferencesStore.preferences.collect { prefs ->
                syncProfiles(prefs.ai.customProviders)
            }
        }
    }

    fun syncProfiles(profiles: List<AiProviderProfile>) {
        latestProfiles = profiles
        val activeSet = profiles.toSet()
        cachedCustomProviders.keys.retainAll(activeSet)
    }

    override fun providers(): List<AIProvider> = buildProviderList(latestProfiles)

    override fun provider(id: String): AIProvider? =
        resolveProvider(id, latestProfiles)

    override suspend fun active(): AIProvider {
        val ai = preferencesStore.preferences.first().ai
        syncProfiles(ai.customProviders)
        return resolveProvider(ai.providerId, ai.customProviders) ?: NoAiProvider
    }

    private fun buildProviderList(profiles: List<AiProviderProfile>): List<AIProvider> {
        val factory = customProviderFactory.orElse(null) ?: return staticProviders
        val custom = profiles
            .asSequence()
            .filter { it.id.isNotBlank() && it.id !in staticIds }
            .distinctBy { it.id }
            .map { profile -> cachedCustomProviders.getOrPut(profile) { factory.create(profile) } }
            .toList()
        return staticProviders + custom
    }

    private fun resolveProvider(id: String, profiles: List<AiProviderProfile>): AIProvider? {
        staticProviders.firstOrNull { it.providerId == id }?.let { return it }
        val factory = customProviderFactory.orElse(null) ?: return null
        val profile = profiles.firstOrNull { it.id == id } ?: return null
        return cachedCustomProviders.getOrPut(profile) { factory.create(profile) }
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