package com.lexpira.core.common.preferences

import kotlinx.coroutines.flow.Flow

/**
 * Read/update surface for non-secret preferences. Kept as an interface so domain
 * services are unit-testable on the JVM without DataStore/Android.
 */
interface UserPreferenceSource {
    val preferences: Flow<UserPreferences>

    suspend fun setHoverPreviewEnabled(enabled: Boolean) {}

    suspend fun setAppLanguage(language: AppLanguage) {}

    suspend fun setTranslationTargetLanguage(languageCode: String?) {
        val clean = languageCode?.trim()?.takeIf { it.isNotEmpty() }
        updateAi { it.copy(translationTargetLanguage = clean) }
    }

    suspend fun setResponseLanguage(languageCode: String?) {
        val clean = languageCode?.trim()?.takeIf { it.isNotEmpty() }
        updateAi { it.copy(responseLanguage = clean) }
    }

    suspend fun setWebSearchForTranslation(enabled: Boolean) {
        updateAi { it.copy(webSearchForTranslation = enabled) }
    }

    suspend fun updateAi(transform: (AiPreferences) -> AiPreferences)
}

/** Deterministic English-only source used as default fallback in standalone unit tests. */
object DefaultEnglishPreferenceSource : UserPreferenceSource {
    private val flow = kotlinx.coroutines.flow.flowOf(
        UserPreferences(appLanguage = AppLanguage.ENGLISH),
    )
    override val preferences: Flow<UserPreferences> = flow
    override suspend fun updateAi(transform: (AiPreferences) -> AiPreferences) = Unit
}
