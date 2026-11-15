package com.lexpira.feature.dictionary

import android.content.Context
import android.speech.tts.TextToSpeech
import com.lexpira.core.common.i18n.AppStrings
import com.lexpira.core.common.i18n.DictionaryStrings
import java.util.Locale

class LocalSpeech(context: Context) {
    private var ready = false
    private val engine = TextToSpeech(context.applicationContext) { ready = it == TextToSpeech.SUCCESS }
    fun speak(
        text: String,
        language: String,
        strings: DictionaryStrings = AppStrings.en.dictionary,
    ): String? {
        if (!ready) return strings.speechUnavailable
        val locale = Locale.forLanguageTag(language)
        val voice = engine.voices?.firstOrNull { it.locale.language == locale.language && !it.isNetworkConnectionRequired }
            ?: return strings.speechNoOfflineVoice(language)
        engine.voice = voice
        return if (engine.speak(text.take(1500), TextToSpeech.QUEUE_FLUSH, null, "tomevo-word") == TextToSpeech.SUCCESS) null
        else strings.speechPlayFailed
    }
    fun close() { engine.stop(); engine.shutdown() }
}
