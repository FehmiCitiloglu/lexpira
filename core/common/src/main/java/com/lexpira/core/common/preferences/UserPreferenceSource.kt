package com.lexpira.core.common.preferences

import kotlinx.coroutines.flow.Flow

/**
 * Read/update surface for non-secret preferences. Kept as an interface so domain
 * services are unit-testable on the JVM without DataStore/Android.
 */
interface UserPreferenceSource {
    val preferences: Flow<UserPreferences>

    suspend fun setHoverPreviewEnabled(enabled: Boolean) {}

    suspend fun updateAi(transform: (AiPreferences) -> AiPreferences)
}
