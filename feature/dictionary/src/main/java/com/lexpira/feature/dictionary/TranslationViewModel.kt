package com.lexpira.feature.dictionary

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lexpira.core.ai.domain.*
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.i18n.AppStrings
import com.lexpira.core.common.i18n.SupportedLanguages
import com.lexpira.core.common.i18n.TranslationLanguageResolver
import com.lexpira.core.common.i18n.currentStrings
import com.lexpira.core.common.preferences.AiPreferences
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.common.preferences.UserPreferences
import com.lexpira.core.dictionary.domain.DictionaryLookup
import com.lexpira.core.dictionary.language.LanguagePreferences
import com.lexpira.core.dictionary.language.LanguageTools
import com.lexpira.core.dictionary.language.WordLanguageHeuristic
import com.lexpira.core.dictionary.language.requiredTranslationModels
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

data class TranslationUiState(
    val busy: Boolean = false,
    val downloadingMlKit: Boolean = false,
    val offlineText: String? = null,
    val offlineMeaning: String? = null,
    val offlineTargetLanguage: String = "tr",
    val ai: ContextualTranslation? = null,
    val aiTargetLanguage: String = "tr",
    val targetLanguagePreference: String? = null,
    val detectedSourceLanguage: String? = null,
    val webSearchEnabled: Boolean = false,
    val webSources: List<TranslationWebSource> = emptyList(),
    val missingOfflineModels: Set<String> = emptySet(),
    val preview: ContextualTranslationRequest? = null,
    val previewDocumentId: String? = null,
    val needsAiSetup: Boolean = false,
    val canEnableCloudProviderName: String? = null,
    val needsMlKitDownload: Boolean = false,
    val mlKitEnabled: Boolean = false,
    val message: String? = null,
)

@HiltViewModel
class TranslationViewModel @Inject constructor(
    private val tools: LanguageTools,
    private val service: ContextualTranslationService,
    private val preferencesSource: UserPreferenceSource,
    private val languagePreferences: LanguagePreferences?,
) : ViewModel() {

    constructor(
        tools: LanguageTools,
        service: ContextualTranslationService,
        preferencesSource: UserPreferenceSource,
    ) : this(tools, service, preferencesSource, null)

    private val _state = MutableStateFlow(TranslationUiState())
    val state = _state.asStateFlow()
    val userPreferences: StateFlow<UserPreferences> = preferencesSource.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserPreferences())
    private var job: Job? = null
    private var generation = 0
    private var activeSourceLanguage: String = "en"

    init {
        viewModelScope.launch {
            preferencesSource.preferences.collect { allPrefs ->
                val resolvedTarget = TranslationLanguageResolver.resolveTranslationTargetLanguage(
                    sourceLanguage = activeSourceLanguage,
                    translationTargetLanguage = allPrefs.ai.translationTargetLanguage,
                    fallbackResponseLanguage = allPrefs.ai.responseLanguage,
                    appLanguage = allPrefs.appLanguage,
                )
                _state.update {
                    it.copy(
                        targetLanguagePreference = allPrefs.ai.translationTargetLanguage,
                        aiTargetLanguage = resolvedTarget,
                        webSearchEnabled = allPrefs.ai.webSearchForTranslation,
                        mlKitEnabled = languagePreferences?.mlKitEnabled == true,
                    )
                }
            }
        }
    }

    fun reset() {
        ++generation
        job?.cancel()
        val prev = _state.value
        _state.value = TranslationUiState(
            targetLanguagePreference = prev.targetLanguagePreference,
            aiTargetLanguage = prev.aiTargetLanguage,
            webSearchEnabled = prev.webSearchEnabled,
            mlKitEnabled = languagePreferences?.mlKitEnabled == true,
        )
    }

    fun offline(
        request: DictionaryRequest,
        source: String,
        isPassage: Boolean = isPassageRequest(request),
    ) = runAction {
        val allPrefs = preferencesSource.preferences.first()
        val strings = AppStrings.forLanguage(allPrefs.appLanguage)
        val resolvedSource = resolveOfflineSourceLanguage(request, source)
        activeSourceLanguage = resolvedSource
        val target = TranslationLanguageResolver.resolveOfflineTargetLanguage(
            sourceLanguage = resolvedSource,
            preferredTargetLanguage = allPrefs.ai.translationTargetLanguage ?: allPrefs.ai.responseLanguage,
        )
        if (!tools.supportsTranslation(resolvedSource) || !tools.supportsTranslation(target)) {
            val unsupportedCode = if (!tools.supportsTranslation(resolvedSource)) resolvedSource else target
            val langName = SupportedLanguages.displayName(unsupportedCode, allPrefs.appLanguage)
            _state.update {
                it.copy(
                    detectedSourceLanguage = resolvedSource,
                    offlineTargetLanguage = target,
                    needsMlKitDownload = false,
                    message = "${strings.dictionary.languageActionFailed} ($langName)",
                )
            }
            return@runAction
        }
        val required = requiredTranslationModels(resolvedSource, target)
        if (languagePreferences != null && !languagePreferences.mlKitEnabled) {
            _state.update {
                it.copy(
                    detectedSourceLanguage = resolvedSource,
                    offlineTargetLanguage = target,
                    needsMlKitDownload = true,
                    missingOfflineModels = required,
                    message = strings.reader.enableGoogleToolsForOcr,
                )
            }
            return@runAction
        }
        val available = runCatching { tools.models() }.getOrNull()
        val missing = if (available == null) emptySet() else required - available
        if (missing.isNotEmpty()) {
            val langName = SupportedLanguages.displayName(target, allPrefs.appLanguage)
            _state.update {
                it.copy(
                    detectedSourceLanguage = resolvedSource,
                    offlineTargetLanguage = target,
                    needsMlKitDownload = true,
                    missingOfflineModels = missing,
                    message = strings.dictionary.enableMlKitAndDownloadLang(langName),
                )
            }
            return@runAction
        }
        val meaning = tools.translate(request.word.take(if (isPassage) 1500 else 300), resolvedSource, target)
        val sentenceText = request.sentence.trim()
        val translated = when {
            sentenceText.isBlank() -> meaning
            sentenceText == request.word.trim() -> meaning
            else -> tools.translate(sentenceText.take(2000), resolvedSource, target)
        }
        currentCoroutineContext().ensureActive()
        _state.update {
            it.copy(
                offlineText = translated,
                offlineMeaning = meaning,
                offlineTargetLanguage = target,
                detectedSourceLanguage = resolvedSource,
                needsMlKitDownload = false,
                missingOfflineModels = emptySet(),
            )
        }
    }

    fun enableAndDownloadMlKit(
        request: DictionaryRequest,
        source: String,
        isPassage: Boolean = isPassageRequest(request),
    ) = runAction {
        val allPrefs = preferencesSource.preferences.first()
        val strings = AppStrings.forLanguage(allPrefs.appLanguage)
        val resolvedSource = resolveOfflineSourceLanguage(request, source)
        activeSourceLanguage = resolvedSource
        val target = TranslationLanguageResolver.resolveOfflineTargetLanguage(
            sourceLanguage = resolvedSource,
            preferredTargetLanguage = allPrefs.ai.translationTargetLanguage ?: allPrefs.ai.responseLanguage,
        )
        if (!tools.supportsTranslation(resolvedSource) || !tools.supportsTranslation(target)) {
            val unsupportedCode = if (!tools.supportsTranslation(resolvedSource)) resolvedSource else target
            val langName = SupportedLanguages.displayName(unsupportedCode, allPrefs.appLanguage)
            _state.update {
                it.copy(
                    detectedSourceLanguage = resolvedSource,
                    offlineTargetLanguage = target,
                    needsMlKitDownload = false,
                    message = "${strings.dictionary.languageActionFailed} ($langName)",
                )
            }
            return@runAction
        }
        languagePreferences?.mlKitEnabled = true
        _state.update { it.copy(mlKitEnabled = true) }
        val required = requiredTranslationModels(resolvedSource, target)
        val wifiOnly = languagePreferences?.wifiOnly ?: true
        _state.update { it.copy(downloadingMlKit = true, message = null) }
        try {
            val currentModels = tools.models()
            required.filterNot { it in currentModels }.forEach { modelLang ->
                tools.download(modelLang, wifiOnly)
            }
            val meaning = tools.translate(request.word.take(if (isPassage) 1500 else 300), resolvedSource, target)
            val sentenceText = request.sentence.trim()
            val translated = when {
                sentenceText.isBlank() -> meaning
                sentenceText == request.word.trim() -> meaning
                else -> tools.translate(sentenceText.take(2000), resolvedSource, target)
            }
            currentCoroutineContext().ensureActive()
            _state.update {
                it.copy(
                    downloadingMlKit = false,
                    needsMlKitDownload = false,
                    missingOfflineModels = emptySet(),
                    offlineText = translated,
                    offlineMeaning = meaning,
                    offlineTargetLanguage = target,
                    detectedSourceLanguage = resolvedSource,
                )
            }
        } finally {
            _state.update { it.copy(downloadingMlKit = false) }
        }
    }

    /**
     * AI translation entrypoint for DictionarySheet: checks provider readiness before prompting,
     * honors remembered consent / disabled preview for 1-tap translation, supports automatic
     * source detection + multi-language targets, and propagates web lookup options.
     */
    fun requestAiTranslation(
        request: DictionaryRequest,
        source: String,
        lookup: DictionaryLookup?,
        isPassage: Boolean = isPassageRequest(request),
        forceWebSearch: Boolean = false,
    ) = runAction {
        val allPrefs = preferencesSource.preferences.first()
        val aiPrefs = allPrefs.ai
        val strings = AppStrings.forLanguage(allPrefs.appLanguage)
        val rawReq = buildAiRequest(request, source, lookup, allPrefs, isPassage, forceWebSearch)

        if (aiPrefs.providerId == AiPreferences.PROVIDER_DISABLED) {
            _state.update {
                it.copy(
                    needsAiSetup = true,
                    canEnableCloudProviderName = null,
                    aiTargetLanguage = rawReq.targetLanguage,
                    message = strings.reader.aiDisabledPrompt,
                )
            }
            return@runAction
        }
        val providerName = resolveProviderName(aiPrefs, strings)
        if (!aiPrefs.cloudProcessingEnabled) {
            _state.update {
                it.copy(
                    canEnableCloudProviderName = providerName,
                    needsAiSetup = true,
                    aiTargetLanguage = rawReq.targetLanguage,
                    message = strings.aiSettings.quickCheckCloudOff,
                )
            }
            return@runAction
        }

        if (aiPrefs.rememberConsent || !aiPrefs.showDataPreview) {
            executeAiTranslate(rawReq, request.documentId, rawReq.targetLanguage, strings, providerName)
        } else {
            val bounded = service.preview(rawReq)
            currentCoroutineContext().ensureActive()
            _state.update {
                it.copy(
                    preview = bounded,
                    previewDocumentId = request.documentId,
                    aiTargetLanguage = rawReq.targetLanguage,
                    needsAiSetup = false,
                    canEnableCloudProviderName = null,
                )
            }
        }
    }

    fun enableCloudAndTranslate(
        request: DictionaryRequest,
        source: String,
        lookup: DictionaryLookup?,
        rememberConsent: Boolean = false,
        isPassage: Boolean = isPassageRequest(request),
        forceWebSearch: Boolean = false,
    ) = runAction {
        preferencesSource.updateAi { current ->
            current.copy(
                cloudProcessingEnabled = true,
                rememberConsent = rememberConsent || current.rememberConsent,
            )
        }
        val allPrefs = preferencesSource.preferences.first()
        val strings = AppStrings.forLanguage(allPrefs.appLanguage)
        val rawReq = buildAiRequest(request, source, lookup, allPrefs, isPassage, forceWebSearch)
        executeAiTranslate(rawReq, request.documentId, rawReq.targetLanguage, strings, resolveProviderName(allPrefs.ai, strings))
    }

    fun preview(
        request: DictionaryRequest,
        source: String,
        lookup: DictionaryLookup?,
        isPassage: Boolean = isPassageRequest(request),
        forceWebSearch: Boolean = false,
    ) = runAction {
        val allPrefs = preferencesSource.preferences.first()
        val rawReq = buildAiRequest(request, source, lookup, allPrefs, isPassage, forceWebSearch)
        val bounded = service.preview(rawReq)
        currentCoroutineContext().ensureActive()
        _state.update {
            it.copy(
                preview = bounded,
                previewDocumentId = request.documentId,
                aiTargetLanguage = rawReq.targetLanguage,
            )
        }
    }

    fun setTargetLanguage(
        code: String?,
        request: DictionaryRequest,
        source: String,
        lookup: DictionaryLookup?,
        isPassage: Boolean = isPassageRequest(request),
    ) {
        val normalized = SupportedLanguages.normalizeTag(code)
        _state.update { it.copy(targetLanguagePreference = normalized) }
        viewModelScope.launch {
            preferencesSource.setTranslationTargetLanguage(normalized)
            val snap = _state.value
            when {
                snap.ai != null -> requestAiTranslation(request, source, lookup, isPassage = isPassage, forceWebSearch = false)
                snap.offlineText != null || snap.offlineMeaning != null -> offline(request, source, isPassage = isPassage)
            }
        }
    }

    fun setWebSearchEnabled(
        enabled: Boolean,
        request: DictionaryRequest? = null,
        source: String? = null,
        lookup: DictionaryLookup? = null,
        isPassage: Boolean = false,
    ) {
        _state.update { it.copy(webSearchEnabled = enabled) }
        viewModelScope.launch {
            preferencesSource.setWebSearchForTranslation(enabled)
            if (enabled && request != null && source != null && _state.value.ai != null) {
                requestAiTranslation(
                    request = request,
                    source = source,
                    lookup = lookup,
                    isPassage = isPassage || isPassageRequest(request),
                    forceWebSearch = true,
                )
            }
        }
    }

    fun searchWebAndTranslate(
        request: DictionaryRequest,
        source: String,
        lookup: DictionaryLookup?,
        isPassage: Boolean = isPassageRequest(request),
    ) {
        viewModelScope.launch {
            if (!_state.value.webSearchEnabled) {
                preferencesSource.setWebSearchForTranslation(true)
            }
            requestAiTranslation(
                request = request,
                source = source,
                lookup = lookup,
                isPassage = isPassage,
                forceWebSearch = true,
            )
        }
    }

    fun autoTranslateSelection(
        request: DictionaryRequest,
        source: String,
        lookup: DictionaryLookup?,
        isPassage: Boolean = isPassageRequest(request),
    ) {
        viewModelScope.launch {
            val allPrefs = preferencesSource.preferences.first()
            if (allPrefs.ai.providerId == AiPreferences.PROVIDER_DISABLED) {
                offline(request, source, isPassage = isPassage)
            } else {
                requestAiTranslation(request, source, lookup, isPassage = isPassage, forceWebSearch = false)
            }
        }
    }

    fun dismissPreview() {
        _state.update { it.copy(preview = null, previewDocumentId = null) }
    }

    fun confirm(documentId: String, rememberChoice: Boolean = false) {
        val request = _state.value.preview ?: return
        val resolvedDocId = _state.value.previewDocumentId ?: documentId
        _state.update { it.copy(preview = null, previewDocumentId = null) }
        runAction {
            if (rememberChoice) {
                preferencesSource.updateAi { current ->
                    current.copy(
                        rememberConsent = true,
                    )
                }
            }
            val allPrefs = preferencesSource.preferences.first()
            val strings = AppStrings.forLanguage(allPrefs.appLanguage)
            executeAiTranslate(
                request = request,
                documentId = resolvedDocId,
                target = request.targetLanguage,
                strings = strings,
                providerName = resolveProviderName(allPrefs.ai, strings),
            )
        }
    }

    fun showMessage(msg: String) {
        _state.update { it.copy(message = msg) }
    }

    private fun buildAiRequest(
        request: DictionaryRequest,
        source: String,
        lookup: DictionaryLookup?,
        allPrefs: UserPreferences,
        isPassage: Boolean,
        forceWebSearch: Boolean,
    ): ContextualTranslationRequest {
        val normalizedSource = SupportedLanguages.normalizeTag(source) ?: source
        activeSourceLanguage = normalizedSource
        val target = TranslationLanguageResolver.resolveTranslationTargetLanguage(
            sourceLanguage = normalizedSource,
            translationTargetLanguage = allPrefs.ai.translationTargetLanguage,
            fallbackResponseLanguage = allPrefs.ai.responseLanguage,
            appLanguage = allPrefs.appLanguage,
        )
        val senses = if (isPassage) {
            emptyList()
        } else {
            lookup?.entries.orEmpty().flatMap { it.senses }.map { TranslationSense(it.id.value, it.gloss) }
        }
        return ContextualTranslationRequest(
            word = request.word,
            sentence = request.sentence,
            sourceLanguage = normalizedSource,
            targetLanguage = target,
            senses = senses,
            isPassageTranslation = isPassage,
            allowWebSearch = allPrefs.ai.webSearchForTranslation,
            forceWebSearch = forceWebSearch,
        )
    }

    private suspend fun resolveOfflineSourceLanguage(request: DictionaryRequest, source: String): String {
        val normalized = SupportedLanguages.normalizeTag(source)
        if (normalized != null) return normalized
        val sampleText = request.sentence.takeIf { it.isNotBlank() } ?: request.word
        val mlKitDetected = runCatching {
            tools.detect(sampleText.take(600))
                ?: if (sampleText !== request.word) tools.detect(request.word) else null
        }.getOrNull()
        return WordLanguageHeuristic.resolveSourceLanguage(
            word = request.word,
            sentence = request.sentence.takeIf { it.isNotBlank() },
            mlKitDetected = mlKitDetected,
        )
    }

    private fun isPassageRequest(request: DictionaryRequest): Boolean {
        val w = request.word.trim()
        return w.length > 80 || w.count { it.isWhitespace() } >= 4
    }

    private suspend fun executeAiTranslate(
        request: ContextualTranslationRequest,
        documentId: String,
        target: String,
        strings: AppStrings,
        providerName: String,
    ) {
        when (val result = service.translate(request, documentId, explicitConsent = true)) {
            is AppResult.Ok -> {
                currentCoroutineContext().ensureActive()
                val detected = result.value.interpretation.detectedSourceLanguage
                    ?: request.sourceLanguage.takeUnless { it == "auto" }
                _state.update {
                    it.copy(
                        ai = result.value,
                        aiTargetLanguage = target,
                        detectedSourceLanguage = detected,
                        webSources = result.value.interpretation.webSources,
                        needsAiSetup = false,
                        canEnableCloudProviderName = null,
                    )
                }
            }
            is AppResult.Err -> {
                _state.update {
                    it.copy(
                        message = result.error.toTranslationErrorMessage(strings, providerName),
                        needsAiSetup = result.error is AppError.FeatureUnavailable ||
                            result.error is AppError.Authentication ||
                            result.error is AppError.TermsNotAccepted,
                    )
                }
            }
        }
    }

    private fun resolveProviderName(ai: AiPreferences, strings: AppStrings): String {
        if (ai.providerId == AiPreferences.PROVIDER_DISABLED) return strings.reader.offlineProviderName
        ai.customProviders.firstOrNull { it.id == ai.providerId }?.let {
            return strings.aiProviderDisplayName(it.id, it.displayName)
        }
        return when (ai.providerId) {
            "evren" -> strings.aiSettings.builtInEvrenName
            else -> ai.providerId
        }
    }

    private fun AppError.toTranslationErrorMessage(strings: AppStrings, providerName: String): String = when (this) {
        is AppError.FeatureUnavailable -> message
        is AppError.InvalidResponse -> message
        is AppError.Unknown -> message
        else -> strings.formatAiError(this, providerName)
    }

    private fun runAction(action: suspend () -> Unit) {
        if (_state.value.busy) return
        val token = generation
        _state.update {
            it.copy(
                busy = true,
                message = null,
                needsAiSetup = false,
                canEnableCloudProviderName = null,
                needsMlKitDownload = false,
            )
        }
        job = viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (token == generation) {
                    val fallback = preferencesSource.currentStrings().dictionary.languageActionFailed
                    _state.update { it.copy(message = e.message ?: fallback) }
                }
            } finally {
                if (token == generation) _state.update { it.copy(busy = false) }
            }
        }
    }
}
