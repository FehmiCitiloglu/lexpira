package com.lexpira.core.dictionary.language

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class GoogleToolsRuntime @Inject constructor(@ApplicationContext private val context: Context,
    private val preferences: LanguagePreferences) {
    private var initialized = false
    val isEnabled: Boolean get() = preferences.mlKitEnabled
    @Synchronized fun activate() {
        check(preferences.mlKitEnabled) { "Enable Google language tools in Vocabulary after reviewing the privacy notice." }
        if (!initialized) { com.google.mlkit.common.MlKit.initialize(context); initialized = true }
    }
}
