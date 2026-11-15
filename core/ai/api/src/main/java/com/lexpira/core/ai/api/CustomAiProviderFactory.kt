package com.lexpira.core.ai.api

import com.lexpira.core.common.preferences.AiProviderProfile

/**
 * Instantiates runtime [AIProvider] adapters from persisted user-configured provider profiles.
 */
interface CustomAiProviderFactory {
    fun create(profile: AiProviderProfile): AIProvider
}
