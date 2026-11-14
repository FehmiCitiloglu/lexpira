package com.lexpira.core.common.preferences

/**
 * Non-secret user preferences. Secrets never live here — API keys are stored through
 * the Keystore-backed [com.lexpira.core.security.CredentialStore].
 *
 * Persisted with DataStore; all fields have safe defaults so the app works offline
 * and without AI from the very first launch.
 */
data class UserPreferences(
    val globalAppearanceId: String = "original",
    val librarySort: LibrarySort = LibrarySort.RECENTLY_OPENED,
    val hoverPreviewEnabled: Boolean = false,
    val copyImportedDocuments: Boolean = true,
    val ai: AiPreferences = AiPreferences(),
)

enum class LibrarySort {
    RECENTLY_OPENED,
    TITLE_ASC,
    TITLE_DESC,
    PROGRESS_DESC,
}

data class AiPreferences(
    /** Provider id, or [PROVIDER_DISABLED] when remote AI is switched off. */
    val providerId: String = PROVIDER_DISABLED,
    /** Manual model selection; null means "auto" routing mode. */
    val modelId: String? = null,
    val cloudProcessingEnabled: Boolean = false,
    val sendSelectedTextOnly: Boolean = true,
    val showDataPreview: Boolean = true,
    val rememberConsent: Boolean = false,
    val requestTimeoutMs: Long = 60_000L,
    val maxOutputTokens: Int = 1024,
    /** BCP-47 tag; null = follow the app/document language. */
    val responseLanguage: String? = null,
    /** Preferred context budget (characters) sent along with a selection. */
    val contextLengthChars: Int = 600,
) {
    companion object {
        const val PROVIDER_DISABLED = "disabled"
    }
}