package com.lexpira.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lexpira.core.common.preferences.AppLanguage
import com.lexpira.core.common.preferences.UserPreferences
import com.lexpira.core.common.preferences.UserPreferencesStore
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
) : ViewModel() {

    val preferences: StateFlow<UserPreferences> = preferencesStore.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserPreferences())

    fun setGlobalAppearance(appearanceId: String) {
        viewModelScope.launch { preferencesStore.setGlobalAppearanceId(appearanceId) }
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

    companion object {
        val APPEARANCES = ReadingAppearance.PRESETS
    }
}