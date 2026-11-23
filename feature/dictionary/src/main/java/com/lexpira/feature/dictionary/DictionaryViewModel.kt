package com.lexpira.feature.dictionary

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lexpira.core.annotation.model.DocumentTextAnchor
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.common.i18n.TranslationLanguageResolver
import com.lexpira.core.common.i18n.currentStrings
import com.lexpira.core.common.preferences.DefaultEnglishPreferenceSource
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.dictionary.domain.*
import com.lexpira.core.dictionary.language.WordLanguageHeuristic
import com.lexpira.core.dictionary.repository.RoomVocabularyCaptureRepository
import com.lexpira.core.dictionary.extraction.TextWindows
import com.lexpira.core.learning.domain.LearningRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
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
    val preferTranslationView: Boolean = false,
    val autoTranslateNonce: Int = 0,
    val isPassageSelection: Boolean = false,
    val createFsrsCardDirectly: Boolean = true,
)

private data class DictionaryLearningBridge(
    val learningRepository: LearningRepository? = null,
)

@HiltViewModel
class DictionaryViewModel private constructor(
    private val dictionary: DictionaryRepository,
    private val vocabulary: RoomVocabularyCaptureRepository,
    private val time: TimeProvider,
    private val languageTools: com.lexpira.core.dictionary.language.LanguageTools,
    private val languagePreferences: com.lexpira.core.dictionary.language.LanguagePreferences,
    private val preferencesSource: UserPreferenceSource,
    private val learningBridge: DictionaryLearningBridge,
) : ViewModel() {

    private val learningRepository: LearningRepository? get() = learningBridge.learningRepository

    @Inject
    constructor(
        dictionary: DictionaryRepository,
        vocabulary: RoomVocabularyCaptureRepository,
        time: TimeProvider,
        languageTools: com.lexpira.core.dictionary.language.LanguageTools,
        languagePreferences: com.lexpira.core.dictionary.language.LanguagePreferences,
        preferencesSource: UserPreferenceSource,
        learningRepository: LearningRepository,
    ) : this(
        dictionary = dictionary,
        vocabulary = vocabulary,
        time = time,
        languageTools = languageTools,
        languagePreferences = languagePreferences,
        preferencesSource = preferencesSource,
        learningBridge = DictionaryLearningBridge(learningRepository),
    )

    constructor(
        dictionary: DictionaryRepository,
        vocabulary: RoomVocabularyCaptureRepository,
        time: TimeProvider,
        languageTools: com.lexpira.core.dictionary.language.LanguageTools,
        languagePreferences: com.lexpira.core.dictionary.language.LanguagePreferences,
        preferencesSource: UserPreferenceSource,
    ) : this(
        dictionary = dictionary,
        vocabulary = vocabulary,
        time = time,
        languageTools = languageTools,
        languagePreferences = languagePreferences,
        preferencesSource = preferencesSource,
        learningBridge = DictionaryLearningBridge(null),
    )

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
        learningBridge = DictionaryLearningBridge(null),
    )
    private val _state = MutableStateFlow(DictionaryUiState())
    val state = _state.asStateFlow()
    private var lookupJob: Job? = null
    // A generation token prevents late lookup/save completions from replacing a newer word.
    private var generation = 0L

    init {
        viewModelScope.launch {
            preferencesSource.preferences
                .map { it.directFsrsCardOnWordSave }
                .distinctUntilChanged()
                .collect { enabled ->
                    _state.update { it.copy(createFsrsCardDirectly = enabled) }
                }
        }
    }

    fun setCreateFsrsCardDirectly(enabled: Boolean) {
        _state.update { it.copy(createFsrsCardDirectly = enabled) }
        viewModelScope.launch {
            preferencesSource.setDirectFsrsCardOnWordSave(enabled)
        }
    }

    fun lookup(request: DictionaryRequest, language: String? = null) {
        startLookupOrTranslation(request = request, language = language, preferTranslation = false)
    }

    /**
     * Opens the dictionary/translation sheet directly in multi-language translation mode
     * (used from "Translate" on text selection or lasso OCR results).
     */
    fun translateSelection(request: DictionaryRequest, language: String? = null) {
        startLookupOrTranslation(request = request, language = language, preferTranslation = true)
    }

    private fun startLookupOrTranslation(
        request: DictionaryRequest,
        language: String?,
        preferTranslation: Boolean,
    ) {
        val fallback = language ?: _state.value.language
        val isPassage = isPassageSelection(request.word)
        val nextNonce = if (preferTranslation) _state.value.autoTranslateNonce + 1 else 0
        val token = ++generation
        lookupJob?.cancel()
        _state.value = DictionaryUiState(
            request = request,
            language = fallback,
            loading = !isPassage,
            preferTranslationView = preferTranslation,
            autoTranslateNonce = nextNonce,
            isPassageSelection = isPassage,
            createFsrsCardDirectly = _state.value.createFsrsCardDirectly,
        )
        lookupJob = viewModelScope.launch {
            val detectSample = when {
                request.word.count(Char::isLetter) >= 16 -> request.word
                request.sentence.isNotBlank() -> request.sentence
                else -> request.word
            }
            val mlKitDetected = if (language == null && languagePreferences.autoDetect) {
                try {
                    languageTools.detect(detectSample)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            } else {
                null
            }
            val detected = if (language == null) {
                mlKitDetected ?: WordLanguageHeuristic.detect(request.word, request.sentence.takeIf { it != request.word })
            } else {
                null
            }
            val effective = when {
                language == "auto" -> "auto"
                detected != null -> detected
                else -> fallback
            }
            if (isPassage) {
                if (token != generation) return@launch
                _state.update {
                    it.copy(
                        loading = false,
                        lookup = null,
                        language = effective,
                        detectedLanguage = detected ?: mlKitDetected,
                    )
                }
                return@launch
            }
            val lookupLang = if (effective == "auto") (detected ?: "en") else effective
            val result = dictionary.lookup(request.word, lookupLang)
            if (token != generation) return@launch
            val strings = if (result is AppResult.Err) preferencesSource.currentStrings() else null
            _state.update {
                when (result) {
                    is AppResult.Ok -> it.copy(
                        loading = false,
                        lookup = result.value,
                        language = effective,
                        detectedLanguage = detected,
                        rankedSenses = ContextualSenseRanker.rank(result.value, request.sentence),
                    )
                    is AppResult.Err -> it.copy(
                        loading = false,
                        language = effective,
                        detectedLanguage = detected,
                        message = strings?.dictionary?.lookupFailed,
                    )
                }
            }
        }
    }

    private fun isPassageSelection(text: String): Boolean {
        val trimmed = text.trim()
        return trimmed.length > 65 || trimmed.split(Regex("\\s+")).count { it.isNotEmpty() } > 4
    }

    fun setLanguage(language: String) {
        val current = _state.value
        val req = current.request ?: return
        startLookupOrTranslation(
            request = req,
            language = language,
            preferTranslation = current.preferTranslationView,
        )
    }
    fun saveInterpretation(
        meaning: String,
        sentenceTranslation: String?,
        provenance: LexicalProvenance,
        lemma: String? = null,
        ipa: String? = null,
        alternativeMeanings: List<String> = emptyList(),
        synonyms: List<String> = emptyList(),
        targetLanguageOverride: String? = null,
        selectedSenseId: String? = null,
        sourceLanguageOverride: String? = null,
    ) {
        val snapshot = _state.value
        val request = snapshot.request ?: return
        if (snapshot.saving || snapshot.saved || meaning.isBlank()) return
        val token = generation
        _state.update { it.copy(saving = true, message = null) }
        viewModelScope.launch {
            val resolvedLemma = lemma?.takeIf { it.isNotBlank() }
                ?: snapshot.lookup?.entries?.firstOrNull()?.lemma
                ?: request.word
            val resolvedIpa = ipa?.takeIf { it.isNotBlank() }?.let(::Pronunciation)
                ?: snapshot.lookup?.entries?.firstOrNull()?.pronunciation
            val resolvedSource = sourceLanguageOverride?.takeIf { it.isNotBlank() && it != "auto" }
                ?: snapshot.language.takeUnless { it == "auto" }
                ?: snapshot.detectedLanguage
                ?: WordLanguageHeuristic.detect(request.word, request.sentence)
                ?: "en"
            val resolvedTarget = targetLanguageOverride?.takeIf { it.isNotBlank() }
                ?: TranslationLanguageResolver.resolveOfflinePairTarget(resolvedSource)
            val capture = VocabularyCapture(
                id = java.util.UUID.randomUUID().toString(),
                surfaceForm = request.word,
                lemma = resolvedLemma,
                sourceLanguage = resolvedSource,
                targetLanguage = resolvedTarget,
                selectedSenseId = selectedSenseId?.let(::SenseId),
                contextualMeaning = meaning,
                sourceSentence = request.sentence,
                translatedSentence = sentenceTranslation,
                documentId = request.documentId,
                documentRevision = request.anchor?.documentRevision ?: 0,
                pageIndex = request.pageIndex,
                documentAnchorId = null,
                alternativeMeanings = alternativeMeanings.distinct().take(6),
                selectedSynonyms = synonyms.distinct().take(8),
                pronunciation = resolvedIpa,
                providerProvenance = listOf(provenance),
                savedAt = time.nowMillis(),
            )
            val result = vocabulary.saveWithAnchor(capture, request.anchor)
            if (result is AppResult.Ok && snapshot.createFsrsCardDirectly) {
                runCatching { learningRepository?.convertCaptureToNoteAndCards(result.value) }
            }
            val strings = preferencesSource.currentStrings()
            if (token == generation) _state.update { it.copy(saving = false, saved = result is AppResult.Ok,
                message = if (result is AppResult.Ok) strings.dictionary.interpretationSaved else strings.dictionary.couldNotSaveRetry) }
        }
    }
    fun dismiss() {
        ++generation
        lookupJob?.cancel()
        _state.value = DictionaryUiState(
            language = _state.value.language,
            createFsrsCardDirectly = _state.value.createFsrsCardDirectly,
        )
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
            val customSource = snapshot.language.takeUnless { it == "auto" }
                ?: snapshot.detectedLanguage
                ?: WordLanguageHeuristic.detect(request.word, request.sentence)
                ?: "en"
            val capture = VocabularyCapture(
                id = UUID.randomUUID().toString(),
                surfaceForm = request.word,
                lemma = snapshot.lookup?.entries?.firstOrNull()?.lemma ?: request.word,
                sourceLanguage = customSource,
                targetLanguage = TranslationLanguageResolver.resolveOfflinePairTarget(customSource),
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
            if (result is AppResult.Ok && snapshot.createFsrsCardDirectly) {
                runCatching { learningRepository?.convertCaptureToNoteAndCards(result.value) }
            }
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
                partOfSpeech = sense.partOfSpeech,
            )
            val result = vocabulary.saveWithAnchor(capture, request.anchor)
            if (result is AppResult.Ok && snapshot.createFsrsCardDirectly) {
                runCatching { learningRepository?.convertCaptureToNoteAndCards(result.value) }
            }
            if (token != generation) return@launch
            val strings = preferencesSource.currentStrings()
            _state.update {
                it.copy(saving = false, saved = result is AppResult.Ok,
                    message = if (result is AppResult.Ok) strings.dictionary.savedToVocabulary else strings.dictionary.couldNotSaveRetry)
            }
        }
    }
}
