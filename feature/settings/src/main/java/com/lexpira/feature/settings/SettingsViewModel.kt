package com.lexpira.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lexpira.core.common.audio.OfflineSpeechEngine
import com.lexpira.core.common.audio.SpeechStatus
import com.lexpira.core.common.audio.SpeechVoiceOption
import com.lexpira.core.common.preferences.AppLanguage
import com.lexpira.core.common.preferences.AppThemeMode
import com.lexpira.core.common.preferences.HoverButtonScrollMode
import com.lexpira.core.common.preferences.HoverMiddleZoneBehavior
import com.lexpira.core.common.preferences.SPenButtonAction
import com.lexpira.core.common.preferences.UserPreferences
import com.lexpira.core.common.preferences.UserPreferencesStore
import com.lexpira.core.database.dao.LearningSettingsDao
import com.lexpira.core.document.ReadingAppearance
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val preferencesStore: UserPreferencesStore,
    private val learningSettingsDao: LearningSettingsDao,
    private val speechEngine: OfflineSpeechEngine,
) : ViewModel() {

    val preferences: StateFlow<UserPreferences> = preferencesStore.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserPreferences())

    val speechStatus: StateFlow<SpeechStatus> = speechEngine.status

    fun availableOfflineVoices(languageTag: String): List<SpeechVoiceOption> =
        speechEngine.availableVoices(languageTag, offlineOnly = true)

    fun setGlobalAppearance(appearanceId: String) {
        viewModelScope.launch { preferencesStore.setGlobalAppearanceId(appearanceId) }
    }

    fun setAutoNightAppearance(appearanceId: String?) {
        viewModelScope.launch { preferencesStore.setAutoNightAppearanceId(appearanceId) }
    }

    fun setAppThemeMode(mode: AppThemeMode) {
        viewModelScope.launch { preferencesStore.setAppThemeMode(mode) }
    }

    fun setCopyImportedDocuments(copy: Boolean) {
        viewModelScope.launch { preferencesStore.setCopyImportedDocuments(copy) }
    }

    fun setHoverPreviewEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesStore.setHoverPreviewEnabled(enabled) }
    }

    fun setAppLanguage(language: AppLanguage) {
        viewModelScope.launch { preferencesStore.setAppLanguage(language) }
    }

    fun setSPenButtonAction(action: SPenButtonAction) {
        viewModelScope.launch { preferencesStore.setSPenButtonAction(action) }
    }

    fun setSPenAirActionsEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesStore.setSPenAirActionsEnabled(enabled) }
    }

    fun setHoldToSnapEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesStore.setHoldToSnapEnabled(enabled) }
    }

    fun setHoverButtonScrollMode(mode: HoverButtonScrollMode) {
        viewModelScope.launch { preferencesStore.setHoverButtonScrollMode(mode) }
    }

    fun setHoverButtonScrollStepFraction(fraction: Float) {
        viewModelScope.launch { preferencesStore.setHoverButtonScrollStepFraction(fraction) }
    }

    fun setHoverButtonScrollSpeed(speed: Float) {
        viewModelScope.launch { preferencesStore.setHoverButtonScrollSpeed(speed) }
    }

    fun setHoverButtonMiddleZoneBehavior(behavior: HoverMiddleZoneBehavior) {
        viewModelScope.launch { preferencesStore.setHoverButtonMiddleZoneBehavior(behavior) }
    }

    fun setOcrScript(script: String) {
        viewModelScope.launch { preferencesStore.setOcrScript(script) }
    }

    fun setPdfViewOcrEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesStore.setPdfViewOcrEnabled(enabled) }
    }

    fun setTtsSpeechRate(rate: Float) {
        val clamped = rate.coerceIn(OfflineSpeechEngine.MIN_SPEECH_RATE, OfflineSpeechEngine.MAX_SPEECH_RATE)
        speechEngine.setSpeechRate(clamped)
        viewModelScope.launch {
            preferencesStore.setTtsSpeechRate(clamped)
            syncLearningTtsSettings(speechRate = clamped)
        }
    }

    fun setTtsPreferredVoice(languageTag: String, voiceId: String?) {
        speechEngine.setPreferredVoice(languageTag, voiceId)
        viewModelScope.launch {
            preferencesStore.setTtsPreferredVoice(languageTag, voiceId)
            val isTurkish = languageTag.lowercase().startsWith("tr")
            syncLearningTtsSettings(
                voiceEn = if (!isTurkish) voiceId else UNCHANGED_SENTINEL,
                voiceTr = if (isTurkish) voiceId else UNCHANGED_SENTINEL,
            )
        }
    }

    private suspend fun syncLearningTtsSettings(
        speechRate: Float? = null,
        voiceEn: String? = UNCHANGED_SENTINEL,
        voiceTr: String? = UNCHANGED_SENTINEL,
    ) {
        runCatching {
            val existing = learningSettingsDao.get() ?: return
            learningSettingsDao.upsert(
                existing.copy(
                    ttsSpeechRate = speechRate ?: existing.ttsSpeechRate,
                    ttsPreferredVoiceEn = if (voiceEn === UNCHANGED_SENTINEL) existing.ttsPreferredVoiceEn else voiceEn,
                    ttsPreferredVoiceTr = if (voiceTr === UNCHANGED_SENTINEL) existing.ttsPreferredVoiceTr else voiceTr,
                    updatedAt = System.currentTimeMillis(),
                ),
            )
        }
    }

    companion object {
        val APPEARANCES = ReadingAppearance.PRESETS
        val DARK_APPEARANCES = ReadingAppearance.DARK_PRESETS
        private const val UNCHANGED_SENTINEL = "\u0000__UNCHANGED__"
    }
}
