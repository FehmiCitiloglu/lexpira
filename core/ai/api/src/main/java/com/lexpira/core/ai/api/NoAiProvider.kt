package com.lexpira.core.ai.api

import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult

/**
 * The always-available "no AI" mode. Reading and every local feature work fully when
 * this is the active provider; any AI action fails with a clear, recoverable error.
 */
object NoAiProvider : AIProvider {

    override val providerId: String = NoAi.PROVIDER_ID
    override val displayName: String = "Disabled (offline only)"

    override suspend fun capabilities(): List<CapabilityClaim> = emptyList()

    override val modelDiscovery: AIModelDiscovery = object : AIModelDiscovery {
        override suspend fun refresh(): AppResult<ModelRefreshResult> =
            AppResult.Err(AppError.FeatureUnavailable("AI is disabled"))

        override fun cached(): ModelRefreshResult? = null
    }

    override suspend fun health(): AIProviderHealth = AIProviderHealth(
        providerId = providerId,
        state = ProviderState.DISABLED,
        checkedAtMillis = null,
    )

    override suspend fun complete(request: AIInferenceRequest): AppResult<AIInferenceResponse> =
        AppResult.Err(AppError.FeatureUnavailable("AI is disabled. Enable a provider in Settings to use this action."))

    override suspend fun termsStatus(): AppResult<TermsStatus> =
        AppResult.Ok(TermsStatus(requiresAcceptance = false, accepted = false))

    override suspend fun termsText(): AppResult<String> =
        AppResult.Err(AppError.FeatureUnavailable("AI is disabled"))

    override suspend fun acceptTerms(): AppResult<TermsStatus> =
        AppResult.Err(AppError.FeatureUnavailable("AI is disabled"))
}