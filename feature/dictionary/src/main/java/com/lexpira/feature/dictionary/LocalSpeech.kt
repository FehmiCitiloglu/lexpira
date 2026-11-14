package com.lexpira.feature.dictionary

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

class LocalSpeech(context: Context) {
    private var ready = false
    private val engine = TextToSpeech(context.applicationContext) { ready = it == TextToSpeech.SUCCESS }
    fun speak(text: String, language: String): String? {
        if (!ready) return "Speech is initializing or unavailable. Try again."
        val locale = Locale.forLanguageTag(language)
        val voice = engine.voices?.firstOrNull { it.locale.language == locale.language && !it.isNetworkConnectionRequired }
            ?: return "No offline voice for $language is installed. Install one in Android speech settings."
        engine.voice = voice
        return if (engine.speak(text.take(1500), TextToSpeech.QUEUE_FLUSH, null, "lexpira-word") == TextToSpeech.SUCCESS) null
        else "Could not play pronunciation."
    }
    fun close() { engine.stop(); engine.shutdown() }
}
