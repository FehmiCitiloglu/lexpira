package com.lexpira.feature.dictionary

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lexpira.core.ai.domain.*
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.i18n.AppStrings
import com.lexpira.core.common.i18n.currentStrings
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.dictionary.domain.DictionaryLookup
import com.lexpira.core.dictionary.language.LanguageTools
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import javax.inject.Inject

data class TranslationUiState(
    val busy: Boolean = false, val offlineText: String? = null,
    val offlineMeaning: String? = null,
    val ai: ContextualTranslation? = null, val preview: ContextualTranslationRequest? = null,
    val message: String? = null,
)
@HiltViewModel
class TranslationViewModel @Inject constructor(
    private val tools: LanguageTools,
    private val service: ContextualTranslationService,
    private val preferencesSource: UserPreferenceSource,
) : ViewModel() {
    private val _state = MutableStateFlow(TranslationUiState())
    val state = _state.asStateFlow()
    private var job: Job? = null
    private var generation = 0
    fun reset() { ++generation; job?.cancel(); _state.value = TranslationUiState() }
    fun offline(request: DictionaryRequest, source: String) = runAction {
        val target = if (source == "en") "tr" else "en"
        val translated = tools.translate(request.sentence.take(2000), source, target)
        val meaning = tools.translate(request.word.take(300), source, target)
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        _state.update { it.copy(offlineText = translated, offlineMeaning = meaning) }
    }
    fun preview(request: DictionaryRequest, source: String, lookup: DictionaryLookup?) = runAction {
        val bounded = service.preview(ContextualTranslationRequest(request.word, request.sentence, source,
            if (source == "en") "tr" else "en", lookup?.entries.orEmpty().flatMap { it.senses }
                .map { TranslationSense(it.id.value, it.gloss) }))
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        _state.update { it.copy(preview = bounded) }
    }
    fun dismissPreview() { _state.update { it.copy(preview = null) } }
    fun confirm(documentId: String) {
        val request = _state.value.preview ?: return
        _state.update { it.copy(preview = null) }
        runAction {
            when (val result = service.translate(request, documentId, true)) {
                is AppResult.Ok -> {
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    _state.update { it.copy(ai = result.value) }
                }
                is AppResult.Err -> {
                    val strings = preferencesSource.currentStrings()
                    _state.update { it.copy(message = result.error.toTranslationErrorMessage(strings)) }
                }
            }
        }
    }

    private fun AppError.toTranslationErrorMessage(strings: AppStrings): String = when (this) {
        is AppError.FeatureUnavailable -> message
        is AppError.InvalidResponse -> message
        is AppError.Unknown -> message
        else -> strings.formatAiError(this, strings.common.navAi)
    }
    private fun runAction(action: suspend () -> Unit) {
        if (_state.value.busy) return
        val token = generation
        _state.update { it.copy(busy = true, message = null) }
        job = viewModelScope.launch {
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (token == generation) {
                    val fallback = preferencesSource.currentStrings().dictionary.languageActionFailed
                    _state.update { it.copy(message = e.message ?: fallback) }
                }
            }
            finally { if (token == generation) _state.update { it.copy(busy = false) } }
        }
    }
}
