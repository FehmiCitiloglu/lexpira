package com.lexpira.feature.dictionary

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lexpira.core.annotation.model.DocumentTextAnchor
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.common.i18n.currentStrings
import com.lexpira.core.common.preferences.DefaultEnglishPreferenceSource
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.dictionary.domain.*
import com.lexpira.core.dictionary.repository.RoomVocabularyCaptureRepository
import com.lexpira.core.dictionary.extraction.TextWindows
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

data class DictionaryRequest(
    val documentId: String,
    val pageIndex: Int,
    val word: String,
    val sentence: String,
    val anchor: DocumentTextAnchor? = null,
)

/** The selection engine currently gives quote-based offsets. Repeated quotes must
 * not borrow the first occurrence's sentence; retain geometry and leave offsets unknown. */
fun selectionDictionaryRequest(
    documentId: String, pageIndex: Int, text: String, pageText: String?, anchor: DocumentTextAnchor?,
): DictionaryRequest {
    val word = text.trim()
    val start = pageText?.indexOf(word) ?: -1
    val unique = word.isNotEmpty() && start >= 0 && start == pageText?.lastIndexOf(word)
    val sentence = if (unique) TextWindows.sentenceAt(pageText, start, start + word.length) else word
    val sourceAnchor = anchor?.takeIf { it.startPageIndex == pageIndex && it.endPageIndex == pageIndex }
        ?.let {
            if (unique) it.copy(startTextOffset = start, endTextOffset = start + word.length)
            else it.copy(startTextOffset = -1, endTextOffset = -1, prefixText = "", suffixText = "")
        }
    return DictionaryRequest(documentId, pageIndex, word, sentence, sourceAnchor)
}

data class DictionaryUiState(
    val request: DictionaryRequest? = null,
    val language: String = "en",
    val loading: Boolean = false,
    val lookup: DictionaryLookup? = null,
    val saving: Boolean = false,
    val saved: Boolean = false,
    val message: String? = null,
    val detectedLanguage: String? = null,
    val rankedSenses: List<SenseCandidate> = emptyList(),
)

@HiltViewModel
class DictionaryViewModel @Inject constructor(
    private val dictionary: DictionaryRepository,
    private val vocabulary: RoomVocabularyCaptureRepository,
    private val time: TimeProvider,
    private val languageTools: com.lexpira.core.dictionary.language.LanguageTools,
    private val languagePreferences: com.lexpira.core.dictionary.language.LanguagePreferences,
    private val preferencesSource: UserPreferenceSource,
) : ViewModel() {
    constructor(
        dictionary: DictionaryRepository,
        vocabulary: RoomVocabularyCaptureRepository,
        time: TimeProvider,
        languageTools: com.lexpira.core.dictionary.language.LanguageTools,
        languagePreferences: com.lexpira.core.dictionary.language.LanguagePreferences,
    ) : this(
        dictionary = dictionary,
        vocabulary = vocabulary,
        time = time,
        languageTools = languageTools,
        languagePreferences = languagePreferences,
        preferencesSource = DefaultEnglishPreferenceSource,
    )
    private val _state = MutableStateFlow(DictionaryUiState())
    val state = _state.asStateFlow()
    private var lookupJob: Job? = null
    // A generation token prevents late lookup/save completions from replacing a newer word.
    private var generation = 0L

    fun lookup(request: DictionaryRequest, language: String? = null) {
        val fallback = language ?: _state.value.language
        val token = ++generation
        lookupJob?.cancel()
        _state.value = DictionaryUiState(request = request, language = fallback, loading = true)
        lookupJob = viewModelScope.launch {
            val detected = if (language == null && languagePreferences.autoDetect) {
                try { languageTools.detect(request.sentence) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
            } else null
            val effective = detected ?: fallback
            val result = dictionary.lookup(request.word, effective)
            if (token != generation) return@launch
            val strings = if (result is AppResult.Err) preferencesSource.currentStrings() else null
            _state.update {
                when (result) {
                    is AppResult.Ok -> it.copy(loading = false, lookup = result.value, language = effective,
                        detectedLanguage = detected, rankedSenses = ContextualSenseRanker.rank(result.value, request.sentence))
                    is AppResult.Err -> it.copy(loading = false, message = strings?.dictionary?.lookupFailed)
                }
            }
        }
    }

    fun setLanguage(language: String) { _state.value.request?.let { lookup(it, language) } }
    fun saveInterpretation(meaning: String, sentenceTranslation: String?, provenance: LexicalProvenance) {
        val snapshot = _state.value
        val request = snapshot.request ?: return
        if (snapshot.saving || snapshot.saved || meaning.isBlank()) return
        val token = generation
        _state.update { it.copy(saving = true, message = null) }
        viewModelScope.launch {
            val capture = VocabularyCapture(java.util.UUID.randomUUID().toString(), request.word,
                snapshot.lookup?.entries?.firstOrNull()?.lemma ?: request.word, snapshot.language,
                if (snapshot.language == "en") "tr" else "en", null, meaning, request.sentence, sentenceTranslation,
                request.documentId, request.anchor?.documentRevision ?: 0, request.pageIndex, null,
                emptyList(), emptyList(), null, listOf(provenance), time.nowMillis())
            val result = vocabulary.saveWithAnchor(capture, request.anchor)
            val strings = preferencesSource.currentStrings()
            if (token == generation) _state.update { it.copy(saving = false, saved = result is AppResult.Ok,
                message = if (result is AppResult.Ok) strings.dictionary.interpretationSaved else strings.dictionary.couldNotSaveRetry) }
        }
    }
    fun dismiss() {
        ++generation
        lookupJob?.cancel()
        _state.value = DictionaryUiState(language = _state.value.language)
    }

    fun saveCustom(
        customMeaning: String,
        synonymsInput: String = "",
        alternativeMeaningsInput: String = "",
        sentenceTranslation: String? = null,
    ) {
        val snapshot = _state.value
        val request = snapshot.request ?: return
        val cleanMeaning = customMeaning.trim()
        if (snapshot.saving || snapshot.saved || cleanMeaning.isEmpty()) return
        val token = generation
        val now = time.nowMillis()
        val synonyms = synonymsInput.split(",", ";").map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val alternatives = alternativeMeaningsInput.split(",", ";").map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        _state.update { it.copy(saving = true, message = null) }
        viewModelScope.launch {
            val capture = VocabularyCapture(
                id = UUID.randomUUID().toString(),
                surfaceForm = request.word,
                lemma = snapshot.lookup?.entries?.firstOrNull()?.lemma ?: request.word,
                sourceLanguage = snapshot.language,
                targetLanguage = if (snapshot.language == "en") "tr" else "en",
                selectedSenseId = null,
                contextualMeaning = cleanMeaning,
                sourceSentence = request.sentence,
                translatedSentence = sentenceTranslation,
                documentId = request.documentId,
                documentRevision = request.anchor?.documentRevision ?: 0,
                pageIndex = request.pageIndex,
                documentAnchorId = null,
                alternativeMeanings = alternatives,
                selectedSynonyms = synonyms,
                pronunciation = snapshot.lookup?.entries?.firstOrNull()?.pronunciation,
                providerProvenance = listOf(LexicalProvenance.UserAuthored(now)),
                savedAt = now,
            )
            val result = vocabulary.saveWithAnchor(capture, request.anchor)
            if (token != generation) return@launch
            val strings = preferencesSource.currentStrings()
            _state.update {
                it.copy(
                    saving = false,
                    saved = result is AppResult.Ok,
                    message = if (result is AppResult.Ok) strings.dictionary.customCardSaved else strings.dictionary.couldNotSaveRetry,
                )
            }
        }
    }

    fun save(entry: LexicalEntry, sense: LexicalSense) {
        val snapshot = _state.value
        val request = snapshot.request ?: return
        if (snapshot.saving || snapshot.saved) return
        // Only accept a sense actually displayed by this lookup, including its dataset provenance.
        if (snapshot.lookup?.entries?.any { it == entry && sense in it.senses } != true) return
        val token = generation
        _state.update { it.copy(saving = true, message = null) }
        viewModelScope.launch {
            val translation = sense.translatedGlosses.firstOrNull { it.targetLanguage == "tr" }
            val otherMeanings = entry.senses.filterNot { it.id == sense.id }.map { alt ->
                val altTr = alt.translatedGlosses.firstOrNull { it.targetLanguage == "tr" }?.text
                if (altTr != null) "$altTr (${alt.gloss})" else alt.gloss
            }
            val capture = VocabularyCapture(
                id = UUID.randomUUID().toString(), surfaceForm = request.word, lemma = entry.lemma,
                sourceLanguage = entry.language, targetLanguage = translation?.targetLanguage ?: entry.language,
                selectedSenseId = sense.id, contextualMeaning = translation?.text ?: sense.gloss,
                sourceSentence = request.sentence, translatedSentence = null,
                documentId = request.documentId, documentRevision = request.anchor?.documentRevision ?: 0,
                pageIndex = request.pageIndex, documentAnchorId = null,
                alternativeMeanings = otherMeanings,
                selectedSynonyms = sense.synonyms.filter { it.relationKind == RelationKind.SYNONYM }.map { it.text },
                pronunciation = entry.pronunciation,
                providerProvenance = listOfNotNull(entry.provenance, sense.provenance, translation?.provenance).distinct(),
                savedAt = time.nowMillis(),
            )
            val result = vocabulary.saveWithAnchor(capture, request.anchor)
            if (token != generation) return@launch
            val strings = preferencesSource.currentStrings()
            _state.update {
                it.copy(saving = false, saved = result is AppResult.Ok,
                    message = if (result is AppResult.Ok) strings.dictionary.savedToVocabulary else strings.dictionary.couldNotSaveRetry)
            }
        }
    }
}
