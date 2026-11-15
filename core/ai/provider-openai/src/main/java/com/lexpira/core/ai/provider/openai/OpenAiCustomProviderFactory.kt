package com.lexpira.core.ai.provider.openai

import com.lexpira.core.ai.api.AIProvider
import com.lexpira.core.ai.api.CustomAiProviderFactory
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.common.preferences.AiProviderProfile
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.security.CredentialStore
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class OpenAiCustomProviderFactory @Inject constructor(
    private val credentials: CredentialStore,
    private val preferencesStore: UserPreferenceSource,
    private val httpClient: OpenAiCompatibleHttpClient,
    private val timeProvider: TimeProvider,
) : CustomAiProviderFactory {

    override fun create(profile: AiProviderProfile): AIProvider = OpenAiCompatibleProvider(
        profile = profile,
        credentials = credentials,
        preferencesStore = preferencesStore,
        httpClient = httpClient,
        timeProvider = timeProvider,
    )
}
