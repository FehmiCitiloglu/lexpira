package com.lexpira.core.dictionary.language

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LanguagePreferences @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("language-settings", Context.MODE_PRIVATE)
    var mlKitEnabled: Boolean
        get() = prefs.getBoolean("mlkit-consent-v1", false)
        set(value) { prefs.edit().putBoolean("mlkit-consent-v1", value).apply() }
    var wifiOnly: Boolean
        get() = prefs.getBoolean("wifi-only", true)
        set(value) { prefs.edit().putBoolean("wifi-only", value).apply() }
    var autoDetect: Boolean
        get() = prefs.getBoolean("auto-detect", true)
        set(value) { prefs.edit().putBoolean("auto-detect", value).apply() }
}
