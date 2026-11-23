package com.lexpira.feature.reader

import com.lexpira.core.common.audio.OfflineSpeechEngine
import com.lexpira.core.common.audio.SpeechOutcome
import com.lexpira.core.common.audio.SpeechStatus
import com.lexpira.core.common.audio.SpeechUtteranceCallbacks
import com.lexpira.core.common.audio.SpeechVoiceOption
import com.lexpira.core.common.text.PdfTextCleaner
import com.lexpira.core.document.PageRect
import com.lexpira.core.document.PageTextBlock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ReadAloudControllerTest {

    private class FakeOfflineSpeechEngine(
        var failWithReason: String? = null,
    ) : OfflineSpeechEngine {
        override val status: StateFlow<SpeechStatus> = MutableStateFlow(SpeechStatus.READY)
        override var currentSpeechRate: Float = 1.0f
            private set

        val spokenTexts = mutableListOf<String>()
        var lastCallbacks: SpeechUtteranceCallbacks? = null
        var lastUtteranceId: String? = null
        var stopCount = 0

        override fun availableVoices(languageTag: String, offlineOnly: Boolean): List<SpeechVoiceOption> =
            listOf(SpeechVoiceOption("v-en", "English Offline", "en-US", true))

        override fun isLanguageSupportedOffline(languageTag: String): Boolean = true

        override fun setSpeechRate(rate: Float) {
            currentSpeechRate = rate.coerceIn(OfflineSpeechEngine.MIN_SPEECH_RATE, OfflineSpeechEngine.MAX_SPEECH_RATE)
        }

        override fun setPreferredVoice(languageTag: String, voiceId: String?) = Unit

        override fun speak(
            text: String,
            languageTag: String,
            maxChars: Int,
            utteranceId: String?,
            callbacks: SpeechUtteranceCallbacks?,
        ): SpeechOutcome {
            failWithReason?.let { return SpeechOutcome.Unavailable(it) }
            spokenTexts += text
            lastUtteranceId = utteranceId ?: "u-${spokenTexts.size}"
            lastCallbacks = callbacks
            callbacks?.onStart?.invoke(lastUtteranceId!!)
            return SpeechOutcome.Spoken
        }

        fun completeCurrentUtterance() {
            val id = lastUtteranceId ?: return
            lastCallbacks?.onDone?.invoke(id)
        }

        override fun repeatLast(): SpeechOutcome = SpeechOutcome.Spoken
        override fun stop() {
            stopCount++
            lastCallbacks = null
            lastUtteranceId = null
        }
        override fun shutdown() = stop()
    }

    @Test
    fun `PdfTextCleaner cleanForReadAloud strips page numbers, citations, and respects abbreviations`() {
        val raw = """
            Running Header
            12
            According to Dr. Smith et al. [12, 13], the accuracy reached 98.4% in Fig. 2. Next sentence begins here!
            - 12 -
        """.trimIndent()
        val cleaned = PdfTextCleaner.cleanForReadAloud(
            raw = raw,
            stripCitations = true,
            headerFooterLines = setOf("Running Header"),
        )
        assertFalse(cleaned.contains("[12, 13]"))
        assertFalse(cleaned.contains("Running Header"))
        assertFalse(cleaned.contains("- 12 -"))

        val sentences = PdfTextCleaner.splitSentencesForReadAloud(cleaned)
        assertEquals(2, sentences.size)
        assertTrue(sentences[0].text.contains("Dr. Smith et al., the accuracy reached 98.4% in Fig. 2."))
        assertEquals("Next sentence begins here!", sentences[1].text)
    }

    @Test
    fun `read aloud speaks sentences, highlights matched blocks, and auto-turns across empty pages`() = runTest {
        val engine = FakeOfflineSpeechEngine()
        val navigatedPages = mutableListOf<Int>()
        val pages = mapOf(
            0 to ReadAloudPageContent(
                pageIndex = 0,
                rawText = "First sentence with citation [1, 2]. Second sentence on page one.",
                blocks = listOf(
                    PageTextBlock("First sentence with citation", listOf(PageRect(50f, 100f, 300f, 115f))),
                    PageTextBlock("Second sentence on page one", listOf(PageRect(50f, 120f, 310f, 135f))),
                ),
            ),
            1 to ReadAloudPageContent(pageIndex = 1, rawText = "   \n 2 \n   "), // empty / page-number-only page
            2 to ReadAloudPageContent(
                pageIndex = 2,
                rawText = "Opening sentence on page three.",
                blocks = listOf(PageTextBlock("Opening sentence on page three.", listOf(PageRect(50f, 80f, 280f, 96f)))),
            ),
        )

        val controller = ReadAloudController(
            speechEngine = engine,
            scope = this,
            pageContentProvider = { pages[it] },
            onNavigateToPage = { navigatedPages += it },
        )

        controller.startFromPage(pageIndex = 0, pageCount = 3, languageTag = "en")
        advanceUntilIdle()

        assertTrue(controller.state.value.isActive)
        assertTrue(controller.state.value.isPlaying)
        assertEquals(0, controller.state.value.pageIndex)
        assertEquals(0, controller.state.value.sentenceIndex)
        assertEquals("First sentence with citation.", controller.state.value.currentSentence)
        assertEquals(1, controller.state.value.activeHighlightBounds.size)

        // Complete sentence 0 -> automatically speaks sentence 1
        engine.completeCurrentUtterance()
        advanceUntilIdle()
        assertEquals(1, controller.state.value.sentenceIndex)
        assertEquals("Second sentence on page one.", controller.state.value.currentSentence)

        // Complete sentence 1 -> skips empty page 1 and auto-navigates to page 2!
        engine.completeCurrentUtterance()
        advanceUntilIdle()
        assertEquals(2, controller.state.value.pageIndex)
        assertEquals(0, controller.state.value.sentenceIndex)
        assertEquals("Opening sentence on page three.", controller.state.value.currentSentence)
        assertEquals(listOf(2), navigatedPages)

        // Pause and resume
        controller.playPause()
        assertFalse(controller.state.value.isPlaying)
        controller.playPause()
        assertTrue(controller.state.value.isPlaying)

        // Speed updates persist to engine
        controller.setSpeed(1.5f)
        assertEquals(1.5f, engine.currentSpeechRate, 0.001f)
        assertEquals(1.5f, controller.state.value.speechRate, 0.001f)

        // Stop resets cleanly
        controller.stop()
        assertFalse(controller.state.value.isActive)
        assertFalse(controller.state.value.isPlaying)
        assertTrue(controller.state.value.activeHighlightBounds.isEmpty())
    }

    @Test
    fun `surfaces offline voice unavailable message cleanly without crashing`() = runTest {
        val engine = FakeOfflineSpeechEngine(failWithReason = "No offline voice installed")
        val controller = ReadAloudController(
            speechEngine = engine,
            scope = this,
            pageContentProvider = { ReadAloudPageContent(0, "Hello academic world.") },
            onNavigateToPage = {},
        )

        controller.startFromPage(pageIndex = 0, pageCount = 1)
        advanceUntilIdle()

        assertTrue(controller.state.value.isActive)
        assertFalse(controller.state.value.isPlaying)
        assertEquals("No offline voice installed", controller.state.value.errorMessage)

        controller.stop()
        assertNull(controller.state.value.errorMessage)
    }
}
