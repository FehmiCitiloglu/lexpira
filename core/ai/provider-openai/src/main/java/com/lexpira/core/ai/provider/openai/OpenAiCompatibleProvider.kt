package com.lexpira.core.ai.provider.openai

import com.lexpira.core.ai.api.AICapability
import com.lexpira.core.ai.api.AIInferenceRequest
import com.lexpira.core.ai.api.AIInferenceResponse
import com.lexpira.core.ai.api.AIModelDiscovery
import com.lexpira.core.ai.api.AIProvider
import com.lexpira.core.ai.api.AIProviderHealth
import com.lexpira.core.ai.api.AIUsageRecord
import com.lexpira.core.ai.api.CapabilityClaim
import com.lexpira.core.ai.api.CapabilityEvidence
import com.lexpira.core.ai.api.ProviderState
import com.lexpira.core.ai.api.TermsStatus
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.common.preferences.AiProviderProfile
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.security.CredentialStore
import kotlinx.coroutines.flow.first

class OpenAiCompatibleProvider(
    private val profile: AiProviderProfile,
    private val credentials: CredentialStore,
    private val preferencesStore: UserPreferenceSource,
    private val httpClient: OpenAiCompatibleHttpClient,
    private val timeProvider: TimeProvider,
) : AIProvider {

    override val providerId: String = profile.id
    override val displayName: String = profile.displayName

    override val modelDiscovery: AIModelDiscovery = OpenAiModelDiscovery(
        profile = profile,
        credentials = credentials,
        httpClient = httpClient,
        timeProvider = timeProvider,
    )

    override suspend fun capabilities(): List<CapabilityClaim> = listOf(
        CapabilityClaim(AICapability.CONTEXT_EXPLANATION, CapabilityEvidence.INFERRED_FROM_NAME),
        CapabilityClaim(AICapability.TEXT_GENERATION, CapabilityEvidence.INFERRED_FROM_NAME),
        CapabilityClaim(AICapability.TEXT_TRANSLATION, CapabilityEvidence.INFERRED_FROM_NAME),
    )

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
        val resolvedModel = request.modelId?.takeIf { it.isNotBlank() }
            ?: profile.defaultModelId
            ?: modelDiscovery.cached()?.models?.firstOrNull()?.id
            ?: return AppResult.Err(
                AppError.FeatureUnavailable("No model selected for ${profile.displayName}."),
            )

        val startedAt = timeProvider.nowMillis()
        return when (
            val completion = httpClient.complete(
                profile = profile,
                apiKey = apiKey,
                modelId = resolvedModel,
                systemPrompt = request.systemPrompt.orEmpty(),
                userContent = request.userContent,
                maxOutputTokens = request.maxOutputTokens.coerceAtLeast(16),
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
        is AppError.Http -> "HTTP ${err.code}: ${err.message}"
        is AppError.Unknown -> err.message
        else -> err.toString()
    }
}
