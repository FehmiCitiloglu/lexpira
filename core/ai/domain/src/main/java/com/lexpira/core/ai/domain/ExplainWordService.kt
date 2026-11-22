package com.lexpira.core.ai.domain

import com.lexpira.core.ai.api.AICapability
import com.lexpira.core.ai.api.AIInferenceRequest
import com.lexpira.core.ai.api.AIRequestRouter
import com.lexpira.core.ai.api.AIRequestType
import com.lexpira.core.ai.api.AIProviderRegistry
import com.lexpira.core.ai.api.NoAiProvider
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.common.preferences.UserPreferenceSource
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * End-to-end orchestrator for the Phase 1 reader feature "Explain selected word".
 *
 * Enforced invariants:
 * - No-AI mode and disabled cloud processing block every remote call with a typed error.
 * - Explicit user consent is required per call unless remembered consent is enabled
 *   (remembered consent is revocable in AI settings).
 * - Context minimization: only the selected word and one sentence are ever transmitted.
 * - Local cache first; cached answers make repeated lookups network-free.
 * - Responses are validated and sanitized as plain text — model output is never
 *   trusted as structured data and never written into the PDF.
 */
@Singleton
class ExplainWordService @Inject constructor(
    private val registry: AIProviderRegistry,
    private val router: AIRequestRouter,
    private val cache: AiResponseCache,
    private val usageRecorder: AiUsageRecorder,
    private val preferencesStore: UserPreferenceSource,
    private val timeProvider: TimeProvider,
) {

    suspend fun explain(
        request: ContextualExplanationRequest,
        documentId: String?,
        explicitConsent: Boolean,
    ): AppResult<ContextualExplanation> {
        if (request.selectedWord.isBlank()) {
            return AppResult.Err(AppError.Unknown("No word selected"))
        }

        val prefs = preferencesStore.preferences.first().ai
        if (!prefs.cloudProcessingEnabled) {
            return AppResult.Err(
                AppError.FeatureUnavailable("Cloud processing is disabled. Enable it in Settings → AI to use this action.")
            )
        }
        if (!explicitConsent && !prefs.rememberConsent) {
            return AppResult.Err(AppError.FeatureUnavailable("Consent is required before sending text to the provider"))
        }

        val provider = registry.active()
        if (provider is NoAiProvider) {
            return AppResult.Err(AppError.FeatureUnavailable("AI is disabled"))
        }

        // Domain-level privacy invariant: "send selected text only" strips the sentence
        // regardless of what the caller assembled.
        val effectiveRequest = if (prefs.sendSelectedTextOnly) {
            request.copy(sourceSentence = null)
        } else {
            request
        }

        val preferredModelId = request.modelId ?: prefs.effectiveModelIdFor(provider.providerId)
        val systemPrompt = ExplanationPromptBuilder.buildSystemPrompt(effectiveRequest)
        val userPrompt = ExplanationPromptBuilder.buildUserPrompt(effectiveRequest)
        val requestHash = RequestHasher.hash(
            provider.providerId,
            preferredModelId,
            systemPrompt,
            userPrompt,
            request.targetLanguage,
            prefs.maxOutputTokens.toString(),
        )
        val contextHash = RequestHasher.contextHash(effectiveRequest.selectedWord, effectiveRequest.sourceSentence)

        cache.lookup(requestHash, documentId)?.let { hit ->
            return AppResult.Ok(
                ContextualExplanation(
                    word = request.selectedWord,
                    explanationText = sanitize(hit.response),
                    modelId = hit.model,
                    fromCache = true,
                    usage = null,
                    responseLanguage = hit.responseLanguage,
                    providerId = provider.providerId,
                    providerName = provider.displayName,
                )
            )
        }

        val model = when (val resolved = router.resolve(AICapability.CONTEXT_EXPLANATION, preferredModelId)) {
            is AppResult.Ok -> resolved.value
            is AppResult.Err -> return resolved
        }

        val inferenceRequest = AIInferenceRequest(
            requestType = AIRequestType.CONTEXTUAL_EXPLANATION,
            providerId = provider.providerId,
            modelId = model.id,
            systemPrompt = systemPrompt,
            userContent = userPrompt,
            targetLanguage = request.targetLanguage,
            maxOutputTokens = prefs.maxOutputTokens,
            requestHash = requestHash,
            contextHash = contextHash,
            metadata = mapOf("feature" to "explain_selected_word"),
        )

        val startedAt = timeProvider.nowMillis()
        return when (val result = provider.complete(inferenceRequest)) {
            is AppResult.Ok -> {
                val text = sanitize(result.value.text)
                if (text.isBlank()) {
                    usageRecorder.record(
                        requestHash, contextHash, provider.providerId, model.id,
                        status = "ERROR_EMPTY_RESPONSE",
                        durationMillis = timeProvider.nowMillis() - startedAt,
                        usage = result.value.usage,
                        responseLanguage = request.targetLanguage,
                    )
                    AppResult.Err(AppError.InvalidResponse("The model returned an empty explanation"))
                } else {
                    usageRecorder.record(
                        requestHash, contextHash, provider.providerId, result.value.modelId,
                        status = "OK",
                        durationMillis = timeProvider.nowMillis() - startedAt,
                        usage = result.value.usage,
                        responseLanguage = request.targetLanguage,
                    )
                    if (prefs.rememberConsent) {
                        cache.store(
                            requestHash = requestHash,
                            contextHash = contextHash,
                            documentId = documentId,
                            provider = provider.providerId,
                            model = result.value.modelId,
                            response = text,
                            responseLanguage = request.targetLanguage,
                        )
                    }
                    AppResult.Ok(
                        ContextualExplanation(
                            word = request.selectedWord,
                            explanationText = text,
                            modelId = result.value.modelId,
                            fromCache = false,
                            usage = result.value.usage,
                            responseLanguage = request.targetLanguage,
                            providerId = provider.providerId,
                            providerName = provider.displayName,
                        )
                    )
                }
            }
            is AppResult.Err -> {
                usageRecorder.record(
                    requestHash, contextHash, provider.providerId, model.id,
                    status = "ERROR_" + (result.error::class.simpleName ?: "UNKNOWN").uppercase(),
                    durationMillis = timeProvider.nowMillis() - startedAt,
                    usage = null,
                    responseLanguage = request.targetLanguage,
                )
                result
            }
        }
    }

    suspend fun summarize(
        request: TextSummaryRequest,
        documentId: String?,
        explicitConsent: Boolean,
    ): AppResult<TextSummaryResult> {
        val boundedText = request.selectedText.trim().take(MAX_SUMMARY_INPUT_CHARS)
        if (boundedText.isBlank()) {
            return AppResult.Err(AppError.Unknown("No text selected"))
        }

        val prefs = preferencesStore.preferences.first().ai
        if (!prefs.cloudProcessingEnabled) {
            return AppResult.Err(
                AppError.FeatureUnavailable("Cloud processing is disabled. Enable it in Settings → AI to use this action.")
            )
        }
        if (!explicitConsent && !prefs.rememberConsent) {
            return AppResult.Err(AppError.FeatureUnavailable("Consent is required before sending text to the provider"))
        }

        val provider = registry.active()
        if (provider is NoAiProvider) {
            return AppResult.Err(AppError.FeatureUnavailable("AI is disabled"))
        }

        val preferredModelId = request.modelId ?: prefs.effectiveModelIdFor(provider.providerId)
        val effectiveRequest = request.copy(selectedText = boundedText)
        val systemPrompt = SummaryPromptBuilder.SYSTEM_PROMPT
        val userPrompt = SummaryPromptBuilder.buildUserPrompt(effectiveRequest)
        val requestHash = RequestHasher.hash(
            "summary-v1",
            provider.providerId,
            preferredModelId,
            systemPrompt,
            userPrompt,
            request.targetLanguage,
            prefs.maxOutputTokens.toString(),
        )
        val contextHash = RequestHasher.contextHash("summary", boundedText)

        cache.lookup(requestHash, documentId)?.let { hit ->
            return AppResult.Ok(
                TextSummaryResult(
                    summaryText = sanitize(hit.response),
                    modelId = hit.model,
                    fromCache = true,
                    usage = null,
                    responseLanguage = hit.responseLanguage,
                    providerId = provider.providerId,
                    providerName = provider.displayName,
                )
            )
        }

        val model = when (val resolved = router.resolve(AICapability.TEXT_GENERATION, preferredModelId)) {
            is AppResult.Ok -> resolved.value
            is AppResult.Err -> return resolved
        }

        val inferenceRequest = AIInferenceRequest(
            requestType = AIRequestType.SUMMARIZATION,
            providerId = provider.providerId,
            modelId = model.id,
            systemPrompt = systemPrompt,
            userContent = userPrompt,
            targetLanguage = request.targetLanguage,
            maxOutputTokens = prefs.maxOutputTokens,
            requestHash = requestHash,
            contextHash = contextHash,
            metadata = mapOf("feature" to "summarize_selection"),
        )

        val startedAt = timeProvider.nowMillis()
        return when (val result = provider.complete(inferenceRequest)) {
            is AppResult.Ok -> {
                val text = sanitize(result.value.text)
                if (text.isBlank()) {
                    usageRecorder.record(
                        requestHash, contextHash, provider.providerId, model.id,
                        status = "ERROR_EMPTY_RESPONSE",
                        durationMillis = timeProvider.nowMillis() - startedAt,
                        usage = result.value.usage,
                        responseLanguage = request.targetLanguage,
                    )
                    AppResult.Err(AppError.InvalidResponse("The model returned an empty summary"))
                } else {
                    usageRecorder.record(
                        requestHash, contextHash, provider.providerId, result.value.modelId,
                        status = "OK",
                        durationMillis = timeProvider.nowMillis() - startedAt,
                        usage = result.value.usage,
                        responseLanguage = request.targetLanguage,
                    )
                    if (prefs.rememberConsent) {
                        cache.store(
                            requestHash = requestHash,
                            contextHash = contextHash,
                            documentId = documentId,
                            provider = provider.providerId,
                            model = result.value.modelId,
                            response = text,
                            responseLanguage = request.targetLanguage,
                        )
                    }
                    AppResult.Ok(
                        TextSummaryResult(
                            summaryText = text,
                            modelId = result.value.modelId,
                            fromCache = false,
                            usage = result.value.usage,
                            responseLanguage = request.targetLanguage,
                            providerId = provider.providerId,
                            providerName = provider.displayName,
                        )
                    )
                }
            }
            is AppResult.Err -> {
                usageRecorder.record(
                    requestHash, contextHash, provider.providerId, model.id,
                    status = "ERROR_" + (result.error::class.simpleName ?: "UNKNOWN").uppercase(),
                    durationMillis = timeProvider.nowMillis() - startedAt,
                    usage = null,
                    responseLanguage = request.targetLanguage,
                )
                result
            }
        }
    }

    /**
     * Model output is untrusted: strip control characters, bound the length and keep it
     * as plain text. Rendering layers must treat the result as text, never as markup.
     */
    private fun sanitize(raw: String): String {
        val cleaned = THINK_TAG_REGEX.replace(raw, "")
            .replace("\u0000", "")
            .filter { it == '\n' || it == '\t' || !it.isISOControl() }
            .trim()
        return if (cleaned.length > MAX_RESPONSE_CHARS) cleaned.take(MAX_RESPONSE_CHARS) else cleaned
    }

    companion object {
        const val MAX_RESPONSE_CHARS = 8_000
        const val MAX_SUMMARY_INPUT_CHARS = 6_000
        private val THINK_TAG_REGEX = Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE)
    }
}