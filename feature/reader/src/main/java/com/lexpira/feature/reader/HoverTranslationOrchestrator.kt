package com.lexpira.feature.reader

import com.lexpira.core.ai.domain.ContextualTranslationRequest
import com.lexpira.core.ai.domain.ContextualTranslationService
import com.lexpira.core.ai.domain.TranslationSense
import com.lexpira.core.ai.domain.TranslationWebSource
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.i18n.AppStrings
import com.lexpira.core.common.i18n.SupportedLanguages
import com.lexpira.core.common.i18n.TranslationLanguageResolver
import com.lexpira.core.common.preferences.AiPreferences
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.common.text.PdfTextCleaner
import com.lexpira.core.dictionary.domain.ContextualSenseRanker
import com.lexpira.core.dictionary.domain.DictionaryLookup
import com.lexpira.core.dictionary.domain.DictionaryRepository
import com.lexpira.core.dictionary.domain.LexicalProvenance
import com.lexpira.core.dictionary.language.LanguagePreferences
import com.lexpira.core.dictionary.language.LanguageTools
import com.lexpira.core.dictionary.language.WordLanguageHeuristic
import com.lexpira.core.dictionary.language.requiredTranslationModels
import com.lexpira.core.input.HoverWordResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import javax.inject.Inject

/**
 * Progressive, 3-tier hover translation orchestrator:
 * 1. Connected user AI provider (cached + fast contextual JSON interpretation)
 * 2. Offline dictionaries (BuiltInAcademicLexicon + installed packs, per-hover EN/TR detection)
 * 3. On-device ML Kit / inline model install + Android system translation handoff
 */
class HoverTranslationOrchestrator @Inject constructor(
    private val contextualTranslationService: ContextualTranslationService,
    private val dictionaryRepository: DictionaryRepository,
    private val languageTools: LanguageTools,
    private val languagePreferences: LanguagePreferences,
    private val preferencesStore: UserPreferenceSource,
) {
    private data class HoverAiCacheKey(
        val documentId: String,
        val providerId: String,
        val modelId: String?,
        val targetLanguage: String,
        val selectedOnly: Boolean,
        val word: String,
        val sentence: String?,
        val webEnabled: Boolean,
    )

    private val sentenceLanguageCache = object : LinkedHashMap<String, String>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > 32
    }

    private val aiSessionCache = object : LinkedHashMap<HoverAiCacheKey, ReaderViewModel.HoverAiTranslation>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<HoverAiCacheKey, ReaderViewModel.HoverAiTranslation>?): Boolean =
            size > 64
    }

    private val mlKitSentenceCache = object : LinkedHashMap<String, String>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > 32
    }

    fun observe(
        documentId: String?,
        candidate: HoverWordResult.Candidate,
        command: ReaderViewModel.HoverActionCommand = ReaderViewModel.HoverActionCommand.AUTO,
        resolveProviderName: (AiPreferences, AppStrings) -> String,
        onStringsResolved: (AppStrings) -> Unit = {},
    ): Flow<ReaderViewModel.HoverLexicalPreview> = flow {
        if (command == ReaderViewModel.HoverActionCommand.ENABLE_AI_AND_TRANSLATE) {
            preferencesStore.updateAi { current ->
                current.copy(
                    cloudProcessingEnabled = true,
                    sendSelectedTextOnly = false,
                    rememberConsent = true,
                )
            }
        }

        val cleanWord = candidate.word.trim()
        val cleanSentence = cleanSentence(candidate.sentence, cleanWord)
        val heuristicDetected = WordLanguageHeuristic.detect(cleanWord, cleanSentence)
        val mlKitDetected = detectSentenceLanguage(cleanSentence)
            ?: if (cleanSentence == null && heuristicDetected == null && cleanWord.count(Char::isLetter) >= 4) {
                detectSentenceLanguage(cleanWord)
            } else {
                null
            }
        var resolvedSourceLang = WordLanguageHeuristic.resolveSourceLanguage(
            word = cleanWord,
            sentence = cleanSentence,
            mlKitDetected = mlKitDetected,
        )

        val allPrefs = preferencesStore.preferences.first()
        val aiPrefs = allPrefs.ai
        val strings = AppStrings.forLanguage(allPrefs.appLanguage).also(onStringsResolved)
        val providerName = resolveProviderName(aiPrefs, strings)
        val hasProvider = aiPrefs.providerId != AiPreferences.PROVIDER_DISABLED

        var lookup = dictionaryRepository.lookup(cleanWord, resolvedSourceLang).getOrNull()
        // If ambiguous cue resolved to English cleanly yet returned empty, peek Turkish offline index locally.
        if (
            (lookup == null || lookup.entries.isEmpty()) &&
            mlKitDetected == null &&
            heuristicDetected == null &&
            resolvedSourceLang != "tr"
        ) {
            val trLookup = dictionaryRepository.lookup(cleanWord, "tr").getOrNull()
            if (trLookup != null && trLookup.entries.isNotEmpty()) {
                lookup = trLookup
                resolvedSourceLang = "tr"
            }
        }

        val targetLang = TranslationLanguageResolver.resolveTranslationTargetLanguage(
            sourceLanguage = resolvedSourceLang,
            translationTargetLanguage = aiPrefs.translationTargetLanguage,
            fallbackResponseLanguage = aiPrefs.responseLanguage,
            appLanguage = allPrefs.appLanguage,
        )
        val mlKitTarget = TranslationLanguageResolver.resolveOfflineTargetLanguage(
            sourceLanguage = resolvedSourceLang,
            preferredTargetLanguage = aiPrefs.translationTargetLanguage ?: aiPrefs.responseLanguage,
        )
        val senseItems = buildSenseItems(lookup, cleanSentence)
        val primaryEntry = lookup?.entries?.firstOrNull()
        val baseLemma = primaryEntry?.lemma ?: lookup?.lemmas?.lastOrNull() ?: cleanWord.lowercase()
        val baseLanguage = primaryEntry?.language ?: resolvedSourceLang
        val detectedSourceMeta = when {
            primaryEntry != null -> primaryEntry.language
            mlKitDetected != null || heuristicDetected != null -> resolvedSourceLang
            else -> null
        }
        val aiSourceHint = if (detectedSourceMeta == null) "auto" else baseLanguage
        val baseIpa = primaryEntry?.pronunciation?.ipa
        val packMissing = lookup?.packMissing ?: false

        val forceWebSearch = command == ReaderViewModel.HoverActionCommand.WEB_SEARCH_TRANSLATE
        val cacheKey = HoverAiCacheKey(
            documentId = documentId.orEmpty(),
            providerId = aiPrefs.providerId,
            modelId = aiPrefs.effectiveModelIdFor(aiPrefs.providerId),
            targetLanguage = targetLang,
            selectedOnly = aiPrefs.sendSelectedTextOnly,
            word = cleanWord,
            sentence = if (aiPrefs.sendSelectedTextOnly) null else cleanSentence,
            webEnabled = aiPrefs.webSearchForTranslation || forceWebSearch,
        )
        if (
            command == ReaderViewModel.HoverActionCommand.RETRY_AI ||
            command == ReaderViewModel.HoverActionCommand.WEB_SEARCH_TRANSLATE
        ) {
            synchronized(aiSessionCache) { aiSessionCache.remove(cacheKey) }
        }

        var mlKitDownloadError: String? = null
        if (command == ReaderViewModel.HoverActionCommand.ENABLE_AND_DOWNLOAD_MLKIT) {
            emit(
                ReaderViewModel.HoverLexicalPreview(
                    surfaceForm = candidate.word,
                    lemma = baseLemma,
                    language = baseLanguage,
                    ipa = baseIpa,
                    contextSentence = cleanSentence,
                    translatedWord = null,
                    translatedSentence = null,
                    senses = senseItems,
                    targetLanguage = mlKitTarget,
                    activeSource = if (senseItems.isNotEmpty()) {
                        ReaderViewModel.HoverTranslationSource.OFFLINE_DICTIONARY
                    } else {
                        ReaderViewModel.HoverTranslationSource.NONE
                    },
                    aiActionState = computeNonAutoAiState(hasProvider, aiPrefs),
                    aiProviderDisplayName = providerName.takeIf { hasProvider },
                    mlKitDownloading = true,
                    packMissing = packMissing,
                    targetLanguagePreference = aiPrefs.translationTargetLanguage,
                    detectedSourceLanguage = detectedSourceMeta,
                    webSearchEnabled = aiPrefs.webSearchForTranslation,
                ),
            )
            mlKitDownloadError = installMlKitModels(resolvedSourceLang, mlKitTarget, strings)
        }

        val mlKitStatus = inspectMlKitPair(resolvedSourceLang, mlKitTarget)
        val aiAutoReady = hasProvider && aiPrefs.cloudProcessingEnabled && (aiPrefs.rememberConsent || forceWebSearch)
        val cachedAi = if (
            hasProvider &&
            aiPrefs.cloudProcessingEnabled &&
            command != ReaderViewModel.HoverActionCommand.RETRY_AI &&
            !forceWebSearch
        ) {
            synchronized(aiSessionCache) { aiSessionCache[cacheKey] }
        } else {
            null
        }

        if (cachedAi != null) {
            emit(
                buildAiSuccessPreview(
                    candidate = candidate,
                    ai = cachedAi,
                    baseLemma = baseLemma,
                    baseLanguage = baseLanguage,
                    baseIpa = baseIpa,
                    cleanSentence = cleanSentence,
                    senses = senseItems,
                    targetLanguage = targetLang,
                    mlKitStatus = mlKitStatus,
                    packMissing = packMissing,
                    targetLanguagePreference = aiPrefs.translationTargetLanguage,
                    detectedSourceMeta = cachedAi.detectedSourceLanguage ?: detectedSourceMeta,
                    webSearchEnabled = aiPrefs.webSearchForTranslation,
                ),
            )
            return@flow
        }

        if (aiAutoReady && cleanWord.isNotEmpty()) {
            emit(
                ReaderViewModel.HoverLexicalPreview(
                    surfaceForm = candidate.word,
                    lemma = baseLemma,
                    language = baseLanguage,
                    ipa = baseIpa,
                    contextSentence = cleanSentence,
                    translatedWord = null,
                    translatedSentence = null,
                    senses = senseItems,
                    targetLanguage = targetLang,
                    activeSource = if (senseItems.isNotEmpty()) {
                        ReaderViewModel.HoverTranslationSource.OFFLINE_DICTIONARY
                    } else {
                        ReaderViewModel.HoverTranslationSource.NONE
                    },
                    aiActionState = ReaderViewModel.HoverAiActionState.LOADING,
                    aiProviderDisplayName = providerName,
                    mlKitAvailable = mlKitStatus.pairReady,
                    mlKitNeedsModelDownload = mlKitStatus.needsDownload,
                    packMissing = packMissing,
                    targetLanguagePreference = aiPrefs.translationTargetLanguage,
                    detectedSourceLanguage = detectedSourceMeta,
                    webSearchEnabled = aiPrefs.webSearchForTranslation,
                ),
            )

            val aiRequest = ContextualTranslationRequest(
                word = cleanWord,
                sentence = cleanSentence,
                sourceLanguage = aiSourceHint,
                targetLanguage = targetLang,
                senses = senseItems.map { item ->
                    TranslationSense(
                        id = item.senseId,
                        gloss = item.turkishGloss ?: item.englishGloss,
                    )
                },
                allowWebSearch = aiPrefs.webSearchForTranslation || forceWebSearch,
                forceWebSearch = forceWebSearch,
            )
            when (val res = contextualTranslationService.translate(aiRequest, documentId, explicitConsent = true)) {
                is AppResult.Ok -> {
                    val interp = res.value.interpretation
                    val effectiveDetected = interp.detectedSourceLanguage ?: detectedSourceMeta
                    val aiTranslation = ReaderViewModel.HoverAiTranslation(
                        wordMeaning = interp.wordMeaning,
                        sentenceTranslation = interp.sentenceTranslation,
                        certainty = interp.certainty,
                        lemma = interp.lemma,
                        partOfSpeech = interp.partOfSpeech,
                        ipa = interp.ipa,
                        alternativeMeanings = interp.alternativeMeanings,
                        synonyms = interp.synonyms,
                        selectedSenseId = interp.selectedSenseId,
                        providerName = res.value.providerName,
                        modelId = res.value.model,
                        fromCache = res.value.fromCache,
                        generatedAtMillis = res.value.generatedAt,
                        detectedSourceLanguage = effectiveDetected,
                        webSources = res.value.interpretation.webSources,
                    )
                    synchronized(aiSessionCache) { aiSessionCache[cacheKey] = aiTranslation }
                    emit(
                        buildAiSuccessPreview(
                            candidate = candidate,
                            ai = aiTranslation,
                            baseLemma = baseLemma,
                            baseLanguage = effectiveDetected ?: baseLanguage,
                            baseIpa = baseIpa,
                            cleanSentence = cleanSentence,
                            senses = senseItems,
                            targetLanguage = targetLang,
                            mlKitStatus = mlKitStatus,
                            packMissing = packMissing,
                            targetLanguagePreference = aiPrefs.translationTargetLanguage,
                            detectedSourceMeta = effectiveDetected,
                            webSearchEnabled = aiPrefs.webSearchForTranslation,
                        ),
                    )
                    return@flow
                }
                is AppResult.Err -> {
                    val mlKitFallback = runMlKitFallback(
                        word = cleanWord,
                        sentence = cleanSentence,
                        sourceLang = resolvedSourceLang,
                        targetLang = mlKitTarget,
                        senses = senseItems,
                        status = mlKitStatus,
                    )
                    val fallbackSource = when {
                        !mlKitFallback.first.isNullOrBlank() && (senseItems.isEmpty() || mlKitTarget != "tr") ->
                            ReaderViewModel.HoverTranslationSource.ML_KIT
                        senseItems.isNotEmpty() -> ReaderViewModel.HoverTranslationSource.OFFLINE_DICTIONARY
                        !mlKitFallback.first.isNullOrBlank() -> ReaderViewModel.HoverTranslationSource.ML_KIT
                        else -> ReaderViewModel.HoverTranslationSource.NONE
                    }
                    emit(
                        ReaderViewModel.HoverLexicalPreview(
                            surfaceForm = candidate.word,
                            lemma = baseLemma,
                            language = baseLanguage,
                            ipa = baseIpa,
                            contextSentence = cleanSentence,
                            translatedWord = mlKitFallback.first,
                            translatedSentence = mlKitFallback.second,
                            senses = senseItems,
                            targetLanguage = if (fallbackSource == ReaderViewModel.HoverTranslationSource.ML_KIT) {
                                mlKitTarget
                            } else {
                                targetLang
                            },
                            activeSource = fallbackSource,
                            aiActionState = ReaderViewModel.HoverAiActionState.FAILED,
                            aiProviderDisplayName = providerName,
                            aiStatusMessage = res.error.toHoverFailureMessage(strings, providerName),
                            mlKitAvailable = mlKitStatus.pairReady,
                            mlKitNeedsModelDownload = mlKitStatus.needsDownload,
                            mlKitStatusMessage = mlKitDownloadError,
                            packMissing = packMissing,
                            targetLanguagePreference = aiPrefs.translationTargetLanguage,
                            detectedSourceLanguage = detectedSourceMeta,
                            webSearchEnabled = aiPrefs.webSearchForTranslation,
                        ),
                    )
                    return@flow
                }
            }
        }

        // Tier 2 / Tier 3 when AI is disabled or waiting for 1-tap opt-in.
        val mlKitFallback = runMlKitFallback(
            word = cleanWord,
            sentence = cleanSentence,
            sourceLang = resolvedSourceLang,
            targetLang = mlKitTarget,
            senses = senseItems,
            status = mlKitStatus,
        )
        val resolvedSourceTier = when {
            !mlKitFallback.first.isNullOrBlank() && (senseItems.isEmpty() || mlKitTarget != "tr") ->
                ReaderViewModel.HoverTranslationSource.ML_KIT
            senseItems.isNotEmpty() -> ReaderViewModel.HoverTranslationSource.OFFLINE_DICTIONARY
            !mlKitFallback.first.isNullOrBlank() -> ReaderViewModel.HoverTranslationSource.ML_KIT
            else -> ReaderViewModel.HoverTranslationSource.NONE
        }
        emit(
            ReaderViewModel.HoverLexicalPreview(
                surfaceForm = candidate.word,
                lemma = baseLemma,
                language = baseLanguage,
                ipa = baseIpa,
                contextSentence = cleanSentence,
                translatedWord = mlKitFallback.first,
                translatedSentence = mlKitFallback.second,
                senses = senseItems,
                targetLanguage = if (resolvedSourceTier == ReaderViewModel.HoverTranslationSource.ML_KIT) {
                    mlKitTarget
                } else {
                    targetLang
                },
                activeSource = resolvedSourceTier,
                aiActionState = computeNonAutoAiState(hasProvider, aiPrefs),
                aiProviderDisplayName = providerName.takeIf { hasProvider },
                mlKitAvailable = mlKitStatus.pairReady,
                mlKitNeedsModelDownload = mlKitStatus.needsDownload,
                mlKitStatusMessage = mlKitDownloadError,
                packMissing = packMissing,
                targetLanguagePreference = aiPrefs.translationTargetLanguage,
                detectedSourceLanguage = detectedSourceMeta,
                webSearchEnabled = aiPrefs.webSearchForTranslation,
            ),
        )
    }

    fun clearSessionCaches() {
        synchronized(sentenceLanguageCache) { sentenceLanguageCache.clear() }
        synchronized(aiSessionCache) { aiSessionCache.clear() }
        synchronized(mlKitSentenceCache) { mlKitSentenceCache.clear() }
    }

    private fun computeNonAutoAiState(
        hasProvider: Boolean,
        aiPrefs: AiPreferences,
    ): ReaderViewModel.HoverAiActionState = when {
        !hasProvider -> ReaderViewModel.HoverAiActionState.NEEDS_PROVIDER
        !aiPrefs.cloudProcessingEnabled || !aiPrefs.rememberConsent -> ReaderViewModel.HoverAiActionState.NEEDS_OPT_IN
        else -> ReaderViewModel.HoverAiActionState.IDLE
    }

    private fun cleanSentence(rawSentence: String?, word: String): String? {
        val cleaned = rawSentence?.takeIf { it.isNotBlank() }?.let {
            PdfTextCleaner.cleanExtractedText(it, preserveParagraphBreaks = false)
        }?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return if (PdfTextCleaner.normalizeForMatching(cleaned) == PdfTextCleaner.normalizeForMatching(word)) {
            null
        } else {
            cleaned
        }
    }

    private suspend fun detectSentenceLanguage(sentence: String?): String? {
        if (!languagePreferences.autoDetect || !languagePreferences.mlKitEnabled) return null
        val text = sentence?.takeIf { it.count(Char::isLetter) >= 12 } ?: return null
        synchronized(sentenceLanguageCache) { sentenceLanguageCache[text] }?.let { return it }
        val detected = try {
            languageTools.detect(text)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (detected != null) {
            synchronized(sentenceLanguageCache) { sentenceLanguageCache[text] = detected }
        }
        return detected
    }

    private fun buildSenseItems(
        lookup: DictionaryLookup?,
        sentence: String?,
    ): List<ReaderViewModel.HoverSenseItem> {
        val ranked = if (lookup != null && lookup.entries.isNotEmpty()) {
            ContextualSenseRanker.rank(lookup, sentence ?: "")
        } else {
            emptyList()
        }
        val primaryEntry = lookup?.entries?.firstOrNull()
        return ranked.take(4).map { candidateSense ->
            val sense = candidateSense.sense
            val trGloss = sense.translatedGlosses
                .firstOrNull { it.targetLanguage == "tr" }
                ?.text
                ?.takeIf { it.isNotBlank() }
            val synonyms = sense.synonyms
                .asSequence()
                .map { it.text }
                .distinct()
                .take(4)
                .toList()
            val evidence = candidateSense.evidenceNotes.firstOrNull()?.takeIf { it.isNotBlank() }
            ReaderViewModel.HoverSenseItem(
                senseId = sense.id.value,
                partOfSpeech = sense.partOfSpeech?.name?.lowercase(),
                domain = sense.domain?.takeIf {
                    it != com.lexpira.core.dictionary.domain.AcademicDomain.GENERAL_ACADEMIC &&
                        it != com.lexpira.core.dictionary.domain.AcademicDomain.OTHER
                }?.name?.lowercase()?.replace('_', ' '),
                englishGloss = sense.gloss,
                turkishGloss = trGloss,
                synonyms = synonyms,
                example = sense.examples.firstOrNull()?.text,
                evidenceNote = evidence,
                provenance = sense.provenance ?: primaryEntry?.provenance,
            )
        }
    }

    private data class MlKitStatus(
        val pairSupported: Boolean,
        val pairReady: Boolean,
        val needsDownload: Boolean,
    )

    private suspend fun inspectMlKitPair(sourceLang: String, targetLang: String): MlKitStatus {
        val supported = languageTools.supportsTranslation(sourceLang) &&
            languageTools.supportsTranslation(targetLang) &&
            sourceLang != targetLang
        if (!supported) return MlKitStatus(pairSupported = false, pairReady = false, needsDownload = false)
        if (!languagePreferences.mlKitEnabled) {
            return MlKitStatus(pairSupported = true, pairReady = false, needsDownload = true)
        }
        val models = try {
            languageTools.models()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptySet()
        }
        val required = requiredTranslationModels(sourceLang, targetLang)
        val ready = required.all { it in models }
        return MlKitStatus(pairSupported = true, pairReady = ready, needsDownload = !ready)
    }

    private suspend fun installMlKitModels(
        sourceLang: String,
        targetLang: String,
        strings: AppStrings,
    ): String? {
        if (!languageTools.supportsTranslation(sourceLang) || !languageTools.supportsTranslation(targetLang)) {
            return null
        }
        languagePreferences.mlKitEnabled = true
        return try {
            val installed = languageTools.models()
            val missing = requiredTranslationModels(sourceLang, targetLang).filterNot { it in installed }
            missing.forEach { lang ->
                languageTools.download(lang, languagePreferences.wifiOnly)
            }
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.message?.takeIf { it.isNotBlank() } ?: strings.dictionary.languageActionFailed
        }
    }

    private suspend fun runMlKitFallback(
        word: String,
        sentence: String?,
        sourceLang: String,
        targetLang: String,
        senses: List<ReaderViewModel.HoverSenseItem>,
        status: MlKitStatus,
    ): Pair<String?, String?> {
        if (!status.pairReady) return null to null
        val needWord = targetLang != "tr" || senses.none { !it.turkishGloss.isNullOrBlank() } || senses.isEmpty()
        val translatedWord = if (needWord) {
            try {
                languageTools.translate(word, sourceLang, targetLang).takeIf { it.isNotBlank() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        } else {
            null
        }
        val translatedSentence = if (!sentence.isNullOrBlank()) {
            val cacheKey = "$sourceLang:$targetLang:$sentence"
            val cached = synchronized(mlKitSentenceCache) { mlKitSentenceCache[cacheKey] }
            cached ?: try {
                languageTools.translate(sentence, sourceLang, targetLang).takeIf { it.isNotBlank() }?.also {
                    synchronized(mlKitSentenceCache) { mlKitSentenceCache[cacheKey] = it }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        } else {
            null
        }
        return translatedWord to translatedSentence
    }

    private fun buildAiSuccessPreview(
        candidate: HoverWordResult.Candidate,
        ai: ReaderViewModel.HoverAiTranslation,
        baseLemma: String,
        baseLanguage: String,
        baseIpa: String?,
        cleanSentence: String?,
        senses: List<ReaderViewModel.HoverSenseItem>,
        targetLanguage: String,
        mlKitStatus: MlKitStatus,
        packMissing: Boolean,
        targetLanguagePreference: String? = null,
        detectedSourceMeta: String? = null,
        webSearchEnabled: Boolean = false,
    ): ReaderViewModel.HoverLexicalPreview {
        val reorderedSenses = ai.selectedSenseId?.let { selectedId ->
            val match = senses.firstOrNull { it.senseId == selectedId }
            if (match != null) listOf(match) + senses.filterNot { it.senseId == selectedId } else senses
        } ?: senses
        return ReaderViewModel.HoverLexicalPreview(
            surfaceForm = candidate.word,
            lemma = ai.lemma?.takeIf { it.isNotBlank() } ?: baseLemma,
            language = baseLanguage,
            ipa = baseIpa ?: ai.ipa,
            contextSentence = cleanSentence,
            translatedWord = ai.wordMeaning,
            translatedSentence = ai.sentenceTranslation,
            senses = reorderedSenses,
            targetLanguage = targetLanguage,
            activeSource = ReaderViewModel.HoverTranslationSource.AI_CONTEXTUAL,
            aiTranslation = ai,
            aiActionState = ReaderViewModel.HoverAiActionState.READY,
            aiProviderDisplayName = ai.providerName,
            mlKitAvailable = mlKitStatus.pairReady,
            mlKitNeedsModelDownload = mlKitStatus.needsDownload,
            packMissing = packMissing,
            targetLanguagePreference = targetLanguagePreference,
            detectedSourceLanguage = ai.detectedSourceLanguage ?: detectedSourceMeta,
            webSources = ai.webSources,
            webSearchEnabled = webSearchEnabled,
        )
    }

    private fun AppError.toHoverFailureMessage(strings: AppStrings, providerName: String): String = when (this) {
        is AppError.FeatureUnavailable -> message.ifBlank { strings.reader.hoverAiFallbackNote }
        is AppError.InvalidResponse -> message.ifBlank { strings.reader.hoverAiFallbackNote }
        is AppError.Unknown -> message.ifBlank { strings.reader.hoverAiFallbackNote }
        is AppError.Authentication,
        is AppError.TermsNotAccepted,
        is AppError.RateLimited,
        is AppError.QuotaExceeded,
        is AppError.Timeout,
        is AppError.Network,
        is AppError.Http -> strings.formatAiError(this, providerName)
        else -> strings.reader.hoverAiFallbackNote
    }
}
