package com.lexpira.core.common.audio

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Shared offline-first Text-to-Speech abstraction used across the Reader (Read-Aloud),
 * Dictionary, and Learning Studio (Pronunciation). Strictly prefers installed offline voices
 * (`!voice.isNetworkConnectionRequired`) and respects system audio volume.
 */
data class SpeechVoiceOption(
    val id: String,
    val displayName: String,
    val localeTag: String,
    val offlineCapable: Boolean,
)

enum class SpeechStatus {
    INITIALIZING,
    READY,
    UNAVAILABLE,
}

sealed interface SpeechOutcome {
    data object Spoken : SpeechOutcome
    data class Unavailable(val reason: String) : SpeechOutcome
}

data class SpeechUtteranceCallbacks(
    val onStart: (utteranceId: String) -> Unit = {},
    val onDone: (utteranceId: String) -> Unit = {},
    val onError: (utteranceId: String, reason: String) -> Unit = { _, _ -> },
)

interface OfflineSpeechEngine {
    val status: StateFlow<SpeechStatus>
    val currentSpeechRate: Float
    fun availableVoices(languageTag: String, offlineOnly: Boolean = true): List<SpeechVoiceOption>
    fun isLanguageSupportedOffline(languageTag: String): Boolean
    fun setSpeechRate(rate: Float)
    fun setPreferredVoice(languageTag: String, voiceId: String?)
    fun speak(
        text: String,
        languageTag: String,
        maxChars: Int = DEFAULT_MAX_CHARS,
        utteranceId: String? = null,
        callbacks: SpeechUtteranceCallbacks? = null,
    ): SpeechOutcome

    fun repeatLast(): SpeechOutcome
    fun stop()
    fun shutdown()

    companion object {
        const val MIN_SPEECH_RATE = 0.5f
        const val MAX_SPEECH_RATE = 2.0f
        const val DEFAULT_MAX_CHARS = 1500
    }
}

class AndroidOfflineSpeechEngine(
    context: Context,
) : OfflineSpeechEngine {

    private val _status = MutableStateFlow(SpeechStatus.INITIALIZING)
    override val status: StateFlow<SpeechStatus> = _status.asStateFlow()

    @Volatile
    private var speechRate: Float = 1.0f
    override val currentSpeechRate: Float get() = speechRate

    private val preferredVoicesByLang = ConcurrentHashMap<String, String>()
    private val utteranceCallbacks = ConcurrentHashMap<String, SpeechUtteranceCallbacks>()

    @Volatile
    private var lastText: String? = null

    @Volatile
    private var lastLanguageTag: String? = null

    private val engine: TextToSpeech? = runCatching {
        TextToSpeech(context.applicationContext) { code ->
            _status.value = if (code == TextToSpeech.SUCCESS) SpeechStatus.READY else SpeechStatus.UNAVAILABLE
        }.apply {
            setOnUtteranceProgressListener(
                object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        val id = utteranceId ?: return
                        utteranceCallbacks[id]?.onStart?.invoke(id)
                    }

                    override fun onDone(utteranceId: String?) {
                        val id = utteranceId ?: return
                        utteranceCallbacks.remove(id)?.onDone?.invoke(id)
                    }

                    @Deprecated("Deprecated in Android API")
                    override fun onError(utteranceId: String?) {
                        val id = utteranceId ?: return
                        utteranceCallbacks.remove(id)?.onError?.invoke(id, "TextToSpeech playback error")
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        val id = utteranceId ?: return
                        utteranceCallbacks.remove(id)?.onError?.invoke(id, "TextToSpeech error ($errorCode)")
                    }
                },
            )
        }
    }.getOrElse {
        _status.value = SpeechStatus.UNAVAILABLE
        null
    }

    override fun availableVoices(languageTag: String, offlineOnly: Boolean): List<SpeechVoiceOption> {
        val tts = engine ?: return emptyList()
        if (_status.value != SpeechStatus.READY) return emptyList()
        val targetLang = Locale.forLanguageTag(languageTag).language
        val voices: Set<Voice> = runCatching { tts.voices }.getOrNull().orEmpty()
        return voices
            .filter { voice ->
                voice.locale.language.equals(targetLang, ignoreCase = true) &&
                    (!offlineOnly || !voice.isNetworkConnectionRequired)
            }
            .sortedBy { it.name }
            .map { voice ->
                SpeechVoiceOption(
                    id = voice.name,
                    displayName = "${voice.locale.displayName} (${voice.name.takeLast(18)})",
                    localeTag = voice.locale.toLanguageTag(),
                    offlineCapable = !voice.isNetworkConnectionRequired,
                )
            }
    }

    override fun isLanguageSupportedOffline(languageTag: String): Boolean =
        availableVoices(languageTag, offlineOnly = true).isNotEmpty()

    override fun setSpeechRate(rate: Float) {
        speechRate = rate.coerceIn(OfflineSpeechEngine.MIN_SPEECH_RATE, OfflineSpeechEngine.MAX_SPEECH_RATE)
        runCatching { engine?.setSpeechRate(speechRate) }
    }

    override fun setPreferredVoice(languageTag: String, voiceId: String?) {
        val key = Locale.forLanguageTag(languageTag).language.lowercase(Locale.ROOT)
        if (voiceId.isNullOrBlank()) {
            preferredVoicesByLang.remove(key)
        } else {
            preferredVoicesByLang[key] = voiceId
        }
    }

    override fun speak(
        text: String,
        languageTag: String,
        maxChars: Int,
        utteranceId: String?,
        callbacks: SpeechUtteranceCallbacks?,
    ): SpeechOutcome {
        val cleaned = text.trim().take(maxChars.coerceAtLeast(1))
        if (cleaned.isBlank()) return SpeechOutcome.Unavailable("No text available to pronounce.")
        val tts = engine ?: return SpeechOutcome.Unavailable("Android TextToSpeech engine is unavailable.")
        if (_status.value != SpeechStatus.READY) {
            return SpeechOutcome.Unavailable("TextToSpeech engine is still initializing or unavailable on this device.")
        }

        val locale = Locale.forLanguageTag(languageTag)
        val langKey = locale.language.lowercase(Locale.ROOT)
        val voices = runCatching { tts.voices }.getOrNull().orEmpty()
        val offlineMatches = voices.filter {
            it.locale.language.equals(locale.language, ignoreCase = true) && !it.isNetworkConnectionRequired
        }
        if (offlineMatches.isEmpty()) {
            return SpeechOutcome.Unavailable(
                "No offline TextToSpeech voice is installed for '${locale.displayLanguage.ifBlank { languageTag }}'. Install an offline voice in Android TTS settings.",
            )
        }

        val preferredId = preferredVoicesByLang[langKey]
        val chosen = offlineMatches.firstOrNull { it.name == preferredId } ?: offlineMatches.first()
        tts.voice = chosen
        tts.setSpeechRate(speechRate)

        lastText = cleaned
        lastLanguageTag = languageTag

        val id = utteranceId ?: "tomevo-tts-${UUID.randomUUID()}"
        utteranceCallbacks.clear()
        if (callbacks != null) {
            utteranceCallbacks[id] = callbacks
        }

        val params = Bundle()
        val code = tts.speak(cleaned, TextToSpeech.QUEUE_FLUSH, params, id)
        return if (code == TextToSpeech.SUCCESS) {
            SpeechOutcome.Spoken
        } else {
            utteranceCallbacks.remove(id)
            SpeechOutcome.Unavailable("TextToSpeech failed to play audio.")
        }
    }

    override fun repeatLast(): SpeechOutcome {
        val text = lastText ?: return SpeechOutcome.Unavailable("Nothing has been spoken yet.")
        val lang = lastLanguageTag ?: "en"
        return speak(text, lang)
    }

    override fun stop() {
        utteranceCallbacks.clear()
        runCatching { engine?.stop() }
    }

    override fun shutdown() {
        utteranceCallbacks.clear()
        runCatching {
            engine?.stop()
            engine?.shutdown()
        }
    }
}
