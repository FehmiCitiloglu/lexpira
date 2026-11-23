package com.lexpira.feature.dictionary

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.i18n.currentStrings
import com.lexpira.core.common.preferences.LibrarySort
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.dictionary.domain.*
import com.lexpira.core.dictionary.pack.DictionaryPackImporter
import com.lexpira.core.document.DocumentRepository
import com.lexpira.core.document.LibraryDocument
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.dictionary.language.LanguageTools
import com.lexpira.core.dictionary.language.LanguagePreferences
import com.lexpira.core.dictionary.study.VocabularyStudyRepository
import com.lexpira.core.dictionary.study.RecallGrade
import com.lexpira.core.database.entity.VocabularyReviewEntity

data class VocabularyUiState(
    val words: List<VocabularyCapture> = emptyList(),
    val documents: Map<String, LibraryDocument> = emptyMap(),
    val packs: List<DictionaryPack> = emptyList(),
    val query: String = "",
    val loading: Boolean = true,
    val importing: Boolean = false,
    val message: String? = null,
    val reviews: Map<String, VocabularyReviewEntity> = emptyMap(),
    val models: Set<String> = emptySet(),
    val modelBusy: Boolean = false,
    val wifiOnly: Boolean = true,
    val autoDetect: Boolean = true,
    val now: Long = 0,
    val grading: Boolean = false,
    val mlKitEnabled: Boolean = false,
)

@HiltViewModel
class VocabularyViewModel @Inject constructor(
    private val vocabulary: VocabularyCaptureRepository,
    private val packs: DictionaryPackManager,
    private val importer: DictionaryPackImporter,
    documents: DocumentRepository,
    private val study: VocabularyStudyRepository,
    private val tools: LanguageTools,
    private val languagePreferences: LanguagePreferences,
    private val time: TimeProvider,
    private val preferencesSource: UserPreferenceSource,
) : ViewModel() {
    private val _state = MutableStateFlow(VocabularyUiState())
    val state = _state.asStateFlow()
    val userPreferences: StateFlow<com.lexpira.core.common.preferences.UserPreferences> = preferencesSource.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), com.lexpira.core.common.preferences.UserPreferences())
    init {
        _state.update { it.copy(wifiOnly = languagePreferences.wifiOnly, autoDetect = languagePreferences.autoDetect,
            mlKitEnabled = languagePreferences.mlKitEnabled, now = time.nowMillis()) }
        viewModelScope.launch { study.observeStates().collect { rows -> _state.update { it.copy(reviews = rows.associateBy { it.captureId }, now = time.nowMillis()) } } }
        viewModelScope.launch { while (true) { kotlinx.coroutines.delay(60_000); _state.update { it.copy(now = time.nowMillis()) } } }
        modelAction { }
        viewModelScope.launch {
            combine(vocabulary.observeAll(), documents.observeLibrary(LibrarySort.RECENTLY_OPENED)) { words, docs ->
                words to docs.associateBy { it.id.value }
            }.catch {
                val strings = preferencesSource.currentStrings()
                _state.update { it.copy(loading = false, message = strings.vocabulary.vocabLoadFailed) }
            }
                .collect { (words, docs) -> _state.update { it.copy(words = words, documents = docs, loading = false) } }
        }
        viewModelScope.launch { packs.installed() }
        viewModelScope.launch { packs.observeInstalled().collect { value -> _state.update { it.copy(packs = value) } } }
    }
    fun search(query: String) { _state.update { it.copy(query = query) } }
    fun importPack(uri: Uri, updateId: PackId? = null) {
        if (_state.value.importing) return
        _state.update { it.copy(importing = true, message = null) }
        viewModelScope.launch {
            val strings = preferencesSource.currentStrings()
            try {
                val result = importer.import(uri, updateId)
                _state.update { it.copy(importing = false, message = when (result) {
                    is AppResult.Ok -> strings.vocabulary.packInstalled(result.value.displayName)
                    is AppResult.Err -> strings.vocabulary.packInstallInvalid
                }) }
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) {
                _state.update { it.copy(importing = false, message = strings.vocabulary.packInstallFailed) }
            }
        }
    }
    fun delete(id: String) {
        viewModelScope.launch {
            val strings = preferencesSource.currentStrings()
            val result = vocabulary.delete(id)
            _state.update { it.copy(message = if (result is AppResult.Ok) strings.vocabulary.wordRemovedNote
                else strings.vocabulary.wordRemoveFailed) }
        }
    }
    fun clearMessage() { _state.update { it.copy(message = null) } }
    fun setWifiOnly(value: Boolean) { languagePreferences.wifiOnly = value; _state.update { it.copy(wifiOnly = value) } }
    fun setAutoDetect(value: Boolean) { languagePreferences.autoDetect = value; _state.update { it.copy(autoDetect = value) } }
    fun setMlKitEnabled(value: Boolean) {
        languagePreferences.mlKitEnabled = value
        _state.update { it.copy(mlKitEnabled = value, models = if (value) it.models else setOf("en")) }
        if (value) modelAction { }
    }
    fun downloadModel(language: String) = modelAction { tools.download(language, languagePreferences.wifiOnly) }
    fun removeModel(language: String) = modelAction { tools.remove(language) }
    fun clearLanguageCache() = modelAction { tools.clearCache() }
    private fun modelAction(action: suspend () -> Unit) {
        if (_state.value.modelBusy) return
        _state.update { it.copy(modelBusy = true) }
        viewModelScope.launch {
            try { action(); val models = tools.models(); _state.update { it.copy(models = models) } }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                val strings = preferencesSource.currentStrings()
                _state.update { it.copy(message = strings.vocabulary.languageModelFailed) }
            }
            finally { _state.update { it.copy(modelBusy = false) } }
        }
    }
    fun removePack(id: PackId) { viewModelScope.launch {
        val strings = preferencesSource.currentStrings()
        val result = packs.remove(id)
        _state.update { it.copy(message = if (result is AppResult.Ok) strings.vocabulary.packRemovedNote else strings.vocabulary.packRemoveFailed) }
    } }
    fun grade(id: String, grade: RecallGrade) {
        if (_state.value.grading) return
        _state.update { it.copy(grading = true) }
        viewModelScope.launch {
            try { study.grade(id, grade) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                val strings = preferencesSource.currentStrings()
                _state.update { it.copy(message = strings.vocabulary.reviewRecordFailed) }
            }
            finally { _state.update { it.copy(grading = false, now = time.nowMillis()) } }
        }
    }
}

internal fun filteredVocabulary(words: List<VocabularyCapture>, query: String): List<VocabularyCapture> {
    val text = query.trim()
    if (text.isEmpty()) return words
    return words.filter { word ->
        listOf(word.surfaceForm, word.lemma, word.contextualMeaning, word.sourceSentence)
            .any { it.contains(text, ignoreCase = true) }
    }
}
