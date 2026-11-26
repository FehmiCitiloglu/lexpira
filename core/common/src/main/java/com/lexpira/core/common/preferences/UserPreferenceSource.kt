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

    suspend fun setAppThemeMode(mode: AppThemeMode) {}

    suspend fun setAutoNightAppearanceId(appearanceId: String?) {}

    suspend fun setReaderLayoutMode(mode: ReaderLayoutMode) {}

    suspend fun setLockHorizontalPan(locked: Boolean) {}

    suspend fun setReadingRulerEnabled(enabled: Boolean) {}

    suspend fun setReadingRulerHeightDp(heightDp: Float) {}

    suspend fun setReadingRulerDimAlpha(alpha: Float) {}

    suspend fun setReadingRulerFollowHover(follow: Boolean) {}

    suspend fun setReadingRulerAutoScroll(enabled: Boolean) {}

    suspend fun setTtsSpeechRate(rate: Float) {}

    suspend fun setTtsPreferredVoice(languageTag: String, voiceId: String?) {}

    suspend fun setSPenButtonAction(action: SPenButtonAction) {}

    suspend fun setSPenAirActionsEnabled(enabled: Boolean) {}

    suspend fun setHoverButtonScrollMode(mode: HoverButtonScrollMode) {}

    suspend fun setHoverButtonScrollStepFraction(fraction: Float) {}

    suspend fun setHoverButtonScrollSpeed(speed: Float) {}

    suspend fun setHoverButtonMiddleZoneBehavior(behavior: HoverMiddleZoneBehavior) {}

    suspend fun setHoldToSnapEnabled(enabled: Boolean) {}

    suspend fun setStraightHighlighterEnabled(enabled: Boolean) {}

    suspend fun setEraserPartialMode(partial: Boolean) {}

    suspend fun setEraserHighlighterOnly(highlighterOnly: Boolean) {}

    suspend fun setEraserDiameterDp(diameterDp: Float) {}

    suspend fun setDocumentExtendedMargin(documentId: String, pref: ExtendedMarginPref) {}

    suspend fun setDirectFsrsCardOnWordSave(enabled: Boolean) {}

    suspend fun setOcrScript(script: String) {}

    suspend fun setPdfViewOcrEnabled(enabled: Boolean) {}

    suspend fun setSyncDeviceId(deviceId: String) {}

    suspend fun setByosSyncEnabled(enabled: Boolean) {}

    suspend fun setByosPeriodicIntervalHours(hours: Int) {}

    suspend fun setByosWifiOnly(wifiOnly: Boolean) {}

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
