package com.lexpira.core.learning.audio

import android.content.Context
import com.lexpira.core.common.audio.AndroidOfflineSpeechEngine
import com.lexpira.core.common.audio.OfflineSpeechEngine
import kotlinx.coroutines.flow.StateFlow

/**
 * Offline-first Pronunciation & Listening Service (Section 20).
 *
 * Delegates to the unified shared [OfflineSpeechEngine] in `:core:common`, ensuring
 * consistent offline voice selection, speech rate (0.5x–2.0x), and TTS lifecycle across
 * Reader Read-Aloud, Dictionary, and Learning Studio.
 */

typealias SpeechVoiceOption = com.lexpira.core.common.audio.SpeechVoiceOption
typealias SpeechStatus = com.lexpira.core.common.audio.SpeechStatus
typealias SpeechOutcome = com.lexpira.core.common.audio.SpeechOutcome

interface PronunciationService {
    val status: StateFlow<SpeechStatus>
    fun availableVoices(languageTag: String, offlineOnly: Boolean = true): List<SpeechVoiceOption>
    fun isLanguageSupportedOffline(languageTag: String): Boolean
    fun setSpeechRate(rate: Float)
    fun setPreferredVoice(languageTag: String, voiceId: String?)
    fun speakWord(word: String, languageTag: String): SpeechOutcome
    fun speakSentence(sentence: String, languageTag: String): SpeechOutcome
    fun repeatLast(): SpeechOutcome
    fun stop()
    fun shutdown()
}

class AndroidPronunciationService(
    private val engine: OfflineSpeechEngine,
    private val ownsEngine: Boolean = false,
) : PronunciationService {

    constructor(context: Context) : this(
        engine = AndroidOfflineSpeechEngine(context),
        ownsEngine = true,
    )

    override val status: StateFlow<SpeechStatus> get() = engine.status

    override fun availableVoices(languageTag: String, offlineOnly: Boolean): List<SpeechVoiceOption> =
        engine.availableVoices(languageTag, offlineOnly)

    override fun isLanguageSupportedOffline(languageTag: String): Boolean =
        engine.isLanguageSupportedOffline(languageTag)

    override fun setSpeechRate(rate: Float) = engine.setSpeechRate(rate)

    override fun setPreferredVoice(languageTag: String, voiceId: String?) =
        engine.setPreferredVoice(languageTag, voiceId)

    override fun speakWord(word: String, languageTag: String): SpeechOutcome =
        engine.speak(word, languageTag, maxChars = 200)

    override fun speakSentence(sentence: String, languageTag: String): SpeechOutcome =
        engine.speak(sentence, languageTag, maxChars = 1200)

    override fun repeatLast(): SpeechOutcome = engine.repeatLast()

    override fun stop() = engine.stop()

    override fun shutdown() {
        if (ownsEngine) engine.shutdown() else engine.stop()
    }

    companion object {
        const val MIN_SPEECH_RATE = OfflineSpeechEngine.MIN_SPEECH_RATE
        const val MAX_SPEECH_RATE = OfflineSpeechEngine.MAX_SPEECH_RATE
    }
}
