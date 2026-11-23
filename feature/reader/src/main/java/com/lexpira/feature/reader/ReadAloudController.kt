package com.lexpira.feature.reader

import com.lexpira.core.common.audio.OfflineSpeechEngine
import com.lexpira.core.common.audio.SpeechOutcome
import com.lexpira.core.common.audio.SpeechUtteranceCallbacks
import com.lexpira.core.common.text.PdfTextCleaner
import com.lexpira.core.document.PageRect
import com.lexpira.core.document.PageTextBlock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

data class ReadAloudPageContent(
    val pageIndex: Int,
    val rawText: String,
    val blocks: List<PageTextBlock> = emptyList(),
)

data class ReadAloudState(
    val isActive: Boolean = false,
    val isPlaying: Boolean = false,
    val pageIndex: Int = 0,
    val pageCount: Int = 0,
    val sentenceIndex: Int = 0,
    val totalSentencesOnPage: Int = 0,
    val currentSentence: String = "",
    val activeHighlightBounds: List<PageRect> = emptyList(),
    val speechRate: Float = 1.0f,
    val languageTag: String = "en",
    val stripCitations: Boolean = true,
    val errorMessage: String? = null,
)

/**
 * Offline sentence-by-sentence Read-Aloud controller backed by the shared [OfflineSpeechEngine].
 *
 * Features:
 * - Cleans extracted PDF page text via [PdfTextCleaner.cleanForReadAloud] (removing headers,
 *   page numbers, ligature glitches, and optionally `[12, 13]` citation noise).
 * - Resolves approximate page bounding rects (`activeHighlightBounds`) for the currently
 *   spoken sentence so the PDF viewport highlights what is being read live.
 * - Automatically flips to the next non-empty page when the current page finishes.
 * - Exposes play/pause, previous/next sentence, speed (0.5x–2.0x), and stop controls for
 *   both the mini player UI and `MediaSession` lock-screen controls.
 */
class ReadAloudController(
    private val speechEngine: OfflineSpeechEngine,
    private val scope: CoroutineScope,
    private val pageContentProvider: suspend (pageIndex: Int) -> ReadAloudPageContent?,
    private val onNavigateToPage: (pageIndex: Int) -> Unit,
    private val onNoTextMessage: () -> String = { "No readable text found on this page." },
) {
    private val _state = MutableStateFlow(ReadAloudState())
    val state: StateFlow<ReadAloudState> = _state.asStateFlow()

    private var currentSentences: List<PdfTextCleaner.ReadAloudSentence> = emptyList()
    private var currentBlocks: List<PageTextBlock> = emptyList()
    private var loadJob: Job? = null
    private val utteranceSeq = AtomicLong(0L)

    @Volatile
    private var activeUtteranceId: String? = null

    fun configureVoicePreferences(
        speechRate: Float,
        preferredVoiceEn: String?,
        preferredVoiceTr: String?,
    ) {
        val clamped = speechRate.coerceIn(OfflineSpeechEngine.MIN_SPEECH_RATE, OfflineSpeechEngine.MAX_SPEECH_RATE)
        speechEngine.setSpeechRate(clamped)
        speechEngine.setPreferredVoice("en", preferredVoiceEn)
        speechEngine.setPreferredVoice("tr", preferredVoiceTr)
        _state.update { it.copy(speechRate = clamped) }
    }

    fun startFromPage(
        pageIndex: Int,
        pageCount: Int,
        languageTag: String = _state.value.languageTag,
        startTextSnippet: String? = null,
    ) {
        if (pageCount <= 0) return
        val safePage = pageIndex.coerceIn(0, pageCount - 1)
        loadJob?.cancel()
        speechEngine.stop()
        activeUtteranceId = null

        _state.update {
            it.copy(
                isActive = true,
                isPlaying = false,
                pageIndex = safePage,
                pageCount = pageCount,
                languageTag = languageTag,
                errorMessage = null,
            )
        }
        loadJob = scope.launch {
            loadPageAndSpeak(
                startPage = safePage,
                pageCount = pageCount,
                startSnippet = startTextSnippet,
                fromEnd = false,
            )
        }
    }

    fun startFromSelection(
        pageIndex: Int,
        pageCount: Int,
        selectedText: String,
        languageTag: String = _state.value.languageTag,
    ) {
        startFromPage(
            pageIndex = pageIndex,
            pageCount = pageCount,
            languageTag = languageTag,
            startTextSnippet = selectedText.trim().take(80),
        )
    }

    fun playPause() {
        val cur = _state.value
        if (!cur.isActive) return
        if (cur.isPlaying) {
            activeUtteranceId = null
            speechEngine.stop()
            _state.update { it.copy(isPlaying = false) }
        } else {
            if (currentSentences.isEmpty()) {
                startFromPage(cur.pageIndex, cur.pageCount, cur.languageTag)
            } else {
                speakSentenceAt(cur.sentenceIndex.coerceIn(0, currentSentences.lastIndex))
            }
        }
    }

    fun nextSentence() {
        val cur = _state.value
        if (!cur.isActive) return
        val nextIdx = cur.sentenceIndex + 1
        if (nextIdx < currentSentences.size) {
            speakSentenceAt(nextIdx)
        } else if (cur.pageIndex + 1 < cur.pageCount) {
            loadJob?.cancel()
            activeUtteranceId = null
            speechEngine.stop()
            loadJob = scope.launch {
                loadPageAndSpeak(
                    startPage = cur.pageIndex + 1,
                    pageCount = cur.pageCount,
                    startSnippet = null,
                    fromEnd = false,
                )
            }
        } else {
            // Reached end of document cleanly.
            activeUtteranceId = null
            speechEngine.stop()
            _state.update { it.copy(isPlaying = false) }
        }
    }

    fun previousSentence() {
        val cur = _state.value
        if (!cur.isActive) return
        val prevIdx = cur.sentenceIndex - 1
        if (prevIdx >= 0 && currentSentences.isNotEmpty()) {
            speakSentenceAt(prevIdx)
        } else if (cur.pageIndex > 0) {
            loadJob?.cancel()
            activeUtteranceId = null
            speechEngine.stop()
            loadJob = scope.launch {
                loadPageAndSpeak(
                    startPage = cur.pageIndex - 1,
                    pageCount = cur.pageCount,
                    startSnippet = null,
                    fromEnd = true,
                )
            }
        }
    }

    fun setSpeed(rate: Float) {
        val clamped = rate.coerceIn(OfflineSpeechEngine.MIN_SPEECH_RATE, OfflineSpeechEngine.MAX_SPEECH_RATE)
        speechEngine.setSpeechRate(clamped)
        val wasPlaying = _state.value.isPlaying
        _state.update { it.copy(speechRate = clamped) }
        if (wasPlaying && currentSentences.isNotEmpty()) {
            speakSentenceAt(_state.value.sentenceIndex.coerceIn(0, currentSentences.lastIndex))
        }
    }

    fun setLanguage(languageTag: String) {
        val clean = languageTag.trim().ifEmpty { "en" }
        val wasPlaying = _state.value.isPlaying
        _state.update { it.copy(languageTag = clean, errorMessage = null) }
        if (wasPlaying && currentSentences.isNotEmpty()) {
            speakSentenceAt(_state.value.sentenceIndex.coerceIn(0, currentSentences.lastIndex))
        }
    }

    fun setStripCitations(strip: Boolean) {
        if (_state.value.stripCitations == strip) return
        val cur = _state.value
        _state.update { it.copy(stripCitations = strip) }
        if (cur.isActive) {
            startFromPage(cur.pageIndex, cur.pageCount, cur.languageTag)
        }
    }

    fun stop() {
        loadJob?.cancel()
        activeUtteranceId = null
        speechEngine.stop()
        currentSentences = emptyList()
        currentBlocks = emptyList()
        _state.update {
            it.copy(
                isActive = false,
                isPlaying = false,
                currentSentence = "",
                activeHighlightBounds = emptyList(),
                errorMessage = null,
            )
        }
    }

    private suspend fun loadPageAndSpeak(
        startPage: Int,
        pageCount: Int,
        startSnippet: String?,
        fromEnd: Boolean,
    ) {
        val direction = if (fromEnd) -1 else 1
        var page = startPage
        var scanned = 0
        while (page in 0 until pageCount && scanned < MAX_EMPTY_PAGE_SKIPS) {
            scanned++
            val content = pageContentProvider(page)
            val cleaned = content?.rawText?.let {
                PdfTextCleaner.cleanForReadAloud(it, stripCitations = _state.value.stripCitations)
            }.orEmpty()
            val sentences = PdfTextCleaner.splitSentencesForReadAloud(cleaned)
            if (sentences.isNotEmpty()) {
                currentSentences = sentences
                currentBlocks = content?.blocks.orEmpty()
                val initialIndex = when {
                    !startSnippet.isNullOrBlank() -> findMatchingSentenceIndex(sentences, startSnippet)
                    fromEnd -> sentences.lastIndex
                    else -> 0
                }
                if (page != _state.value.pageIndex) {
                    onNavigateToPage(page)
                }
                _state.update {
                    it.copy(
                        pageIndex = page,
                        pageCount = pageCount,
                        totalSentencesOnPage = sentences.size,
                        errorMessage = null,
                    )
                }
                speakSentenceAt(initialIndex)
                return
            }
            page += direction
        }

        // No readable text found in scanned range
        currentSentences = emptyList()
        currentBlocks = emptyList()
        _state.update {
            it.copy(
                isPlaying = false,
                totalSentencesOnPage = 0,
                currentSentence = "",
                activeHighlightBounds = emptyList(),
                errorMessage = onNoTextMessage(),
            )
        }
    }

    private fun speakSentenceAt(index: Int) {
        if (index !in currentSentences.indices) return
        val sentence = currentSentences[index]
        val bounds = resolveSentenceBounds(sentence.text, currentBlocks)
        val utteranceId = "read-aloud-${utteranceSeq.incrementAndGet()}"
        activeUtteranceId = utteranceId

        val lang = detectEffectiveLanguage(sentence.text, _state.value.languageTag)
        _state.update {
            it.copy(
                isActive = true,
                isPlaying = true,
                sentenceIndex = index,
                totalSentencesOnPage = currentSentences.size,
                currentSentence = sentence.text,
                activeHighlightBounds = bounds,
                errorMessage = null,
            )
        }

        val outcome = speechEngine.speak(
            text = sentence.text,
            languageTag = lang,
            utteranceId = utteranceId,
            callbacks = SpeechUtteranceCallbacks(
                onDone = { completedId ->
                    if (activeUtteranceId == completedId && _state.value.isPlaying) {
                        scope.launch { nextSentence() }
                    }
                },
                onError = { failedId, reason ->
                    if (activeUtteranceId == failedId) {
                        _state.update { it.copy(isPlaying = false, errorMessage = reason) }
                    }
                },
            ),
        )
        if (outcome is SpeechOutcome.Unavailable) {
            activeUtteranceId = null
            _state.update {
                it.copy(
                    isPlaying = false,
                    errorMessage = outcome.reason,
                )
            }
        }
    }

    private fun findMatchingSentenceIndex(
        sentences: List<PdfTextCleaner.ReadAloudSentence>,
        snippet: String,
    ): Int {
        val needle = PdfTextCleaner.normalizeForMatching(snippet).lowercase()
        if (needle.isEmpty()) return 0
        val exact = sentences.indexOfFirst {
            PdfTextCleaner.normalizeForMatching(it.text).lowercase().contains(needle)
        }
        if (exact >= 0) return exact
        val tokens = needle.split(' ').filter { it.length >= 3 }.take(4)
        if (tokens.isEmpty()) return 0
        var bestIdx = 0
        var bestScore = 0
        sentences.forEachIndexed { idx, s ->
            val hay = s.text.lowercase()
            val score = tokens.count { hay.contains(it) }
            if (score > bestScore) {
                bestScore = score
                bestIdx = idx
            }
        }
        return bestIdx
    }

    private fun resolveSentenceBounds(
        sentence: String,
        blocks: List<PageTextBlock>,
    ): List<PageRect> {
        if (blocks.isEmpty() || sentence.isBlank()) return emptyList()
        val sentenceWords = sentence
            .lowercase()
            .split(Regex("""[^\p{L}\p{N}]+"""))
            .filter { it.length >= 3 }
        if (sentenceWords.isEmpty()) return emptyList()
        val wordSet = sentenceWords.toHashSet()

        // Match blocks whose cleaned tokens overlap significantly with the spoken sentence
        val matched = mutableListOf<PageRect>()
        for (block in blocks) {
            if (block.bounds.isEmpty() || block.text.isBlank()) continue
            val blockTokens = PdfTextCleaner.normalizeForMatching(block.text)
                .lowercase()
                .split(Regex("""[^\p{L}\p{N}]+"""))
                .filter { it.length >= 3 }
            if (blockTokens.isEmpty()) continue
            val hits = blockTokens.count { it in wordSet }
            val threshold = if (blockTokens.size <= 2) 1 else maxOf(2, (blockTokens.size * 0.45f).toInt())
            if (hits >= threshold) {
                matched += block.bounds
            }
        }
        return matched.take(40)
    }

    private fun detectEffectiveLanguage(sentence: String, fallback: String): String {
        val turkishSpecific = sentence.count { it in "çğıöşüÇĞİÖŞÜ" }
        return when {
            turkishSpecific >= 2 && speechEngine.isLanguageSupportedOffline("tr") -> "tr"
            else -> fallback
        }
    }

    companion object {
        private const val MAX_EMPTY_PAGE_SKIPS = 8
    }
}
