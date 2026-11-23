package com.lexpira.core.common.preferences

/**
 * Non-secret user preferences. Secrets never live here — API keys are stored through
 * the Keystore-backed [com.lexpira.core.security.CredentialStore].
 *
 * Persisted with DataStore; all fields have safe defaults so the app works offline
 * and without AI from the very first launch.
 */
enum class AppLanguage {
    SYSTEM,
    ENGLISH,
    TURKISH;

    fun resolved(deviceLanguageCode: String = java.util.Locale.getDefault().language): AppLanguage =
        when (this) {
            SYSTEM -> if (deviceLanguageCode.lowercase(java.util.Locale.ROOT).startsWith("tr")) TURKISH else ENGLISH
            ENGLISH -> ENGLISH
            TURKISH -> TURKISH
        }

    fun resolvedLocale(deviceLanguageCode: String = java.util.Locale.getDefault().language): java.util.Locale =
        when (resolved(deviceLanguageCode)) {
            TURKISH -> java.util.Locale("tr", "TR")
            ENGLISH, SYSTEM -> java.util.Locale.ENGLISH
        }
}

/** Application chrome light/dark theme mode (independent of per-document reading appearance). */
enum class AppThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

/** Reader page flow / spread layout mode. */
enum class ReaderLayoutMode {
    SINGLE_CONTINUOUS,
    TWO_PAGE_SPREAD,
    TWO_PAGE_COVER_FIRST,
}

data class UserPreferences(
    val globalAppearanceId: String = "original",
    val librarySort: LibrarySort = LibrarySort.RECENTLY_OPENED,
    val hoverPreviewEnabled: Boolean = false,
    val copyImportedDocuments: Boolean = true,
    val ai: AiPreferences = AiPreferences(),
    val appLanguage: AppLanguage = AppLanguage.SYSTEM,
    val appThemeMode: AppThemeMode = AppThemeMode.SYSTEM,
    /**
     * When non-null and system/app theme is dark, documents without a per-document
     * appearance override automatically render with this dark reading appearance.
     */
    val autoNightAppearanceId: String? = null,
    val readerLayoutMode: ReaderLayoutMode = ReaderLayoutMode.SINGLE_CONTINUOUS,
    val lockHorizontalPan: Boolean = false,
    val readingRulerEnabled: Boolean = false,
    val readingRulerHeightDp: Float = 72f,
    val readingRulerDimAlpha: Float = 0.35f,
    val readingRulerFollowHover: Boolean = true,
    val ttsSpeechRate: Float = 1.0f,
    val ttsPreferredVoiceEn: String? = null,
    val ttsPreferredVoiceTr: String? = null,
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
    /** BCP-47 tag for AI Context/summary answers; null = follow source text language. */
    val responseLanguage: String? = null,
    /** BCP-47 tag for AI & quick translations; null = fallback to [responseLanguage] or EN↔TR pair. */
    val translationTargetLanguage: String? = null,
    /** Opt-in HTTPS web lexical/encyclopedia lookup when AI translation needs verification or is requested. */
    val webSearchForTranslation: Boolean = false,
    /** Preferred context budget (characters) sent along with a selection. */
    val contextLengthChars: Int = 600,
    /** User-configured built-in presets and custom OpenAI-compatible AI provider profiles. */
    val customProviders: List<AiProviderProfile> = emptyList(),
    /** Last selected model per provider id so switching providers never leaks incompatible model ids. */
    val providerModels: Map<String, String> = emptyMap(),
) {
    fun effectiveModelIdFor(targetProviderId: String): String? =
        if (targetProviderId == providerId) modelId ?: providerModels[targetProviderId] else providerModels[targetProviderId]

    companion object {
        const val PROVIDER_DISABLED = "disabled"
    }
}
