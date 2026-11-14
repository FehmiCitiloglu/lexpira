package com.lexpira.core.ai.provider.evren

import com.lexpira.core.ai.api.AICapability
import com.lexpira.core.ai.api.AIInferenceRequest
import com.lexpira.core.ai.api.AIInferenceResponse
import com.lexpira.core.ai.api.AIModelDiscovery
import com.lexpira.core.ai.api.AIProvider
import com.lexpira.core.ai.api.AIProviderCredentials
import com.lexpira.core.ai.api.AIProviderHealth
import com.lexpira.core.ai.api.AIQuotaInfo
import com.lexpira.core.ai.api.AIUsageRecord
import com.lexpira.core.ai.api.CapabilityClaim
import com.lexpira.core.ai.api.CapabilityEvidence
import com.lexpira.core.ai.api.ProviderState
import com.lexpira.core.ai.api.TermsStatus
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.security.CredentialStore
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * EVREN (SAYZEK AI) provider over the documented OpenAI-compatible gateway.
 *
 * Integration facts (docs/research/evren-api-capabilities.md):
 * - Auth: `X-API-Key` header (the documented `Authorization: Bearer` alternative is
 *   equally valid; exactly one scheme is used, never probed with real credentials).
 * - Terms gate: `403 terms_not_accepted` until the user explicitly accepts via
 *   [acceptTerms] — acceptance is never automatic.
 * - Models: account-scoped `GET /v1/models`; `auto` is EVREN's routing entry, not a
 *   foundation model.
 * - Errors: mapped from documented `error.code` tokens; Retry-After honored.
 *
 * Provider failures are typed [AppError] values and can never affect PDF reading.
 */
@Singleton
class EvrenProvider internal constructor(
    private val credentialStore: CredentialStore,
    private val preferencesStore: UserPreferenceSource,
    private val http: EvrenHttpClient,
    override val modelDiscovery: AIModelDiscovery,
) : AIProvider, AIProviderCredentials {

    @Inject
    constructor(
        credentialStore: CredentialStore,
        preferencesStore: UserPreferenceSource,
    ) : this(
        credentialStore = credentialStore,
        preferencesStore = preferencesStore,
        http = EvrenHttpClient(),
        modelDiscovery = EvrenModelDiscovery(credentialStore),
    )

    override val providerId: String = EvrenConfig.PROVIDER_ID
    override val displayName: String = "EVREN (SAYZEK AI)"

    override suspend fun capabilities(): List<CapabilityClaim> = listOf(
        CapabilityClaim(AICapability.TEXT_GENERATION, CapabilityEvidence.CONFIRMED_BY_API),
        CapabilityClaim(AICapability.CONTEXT_EXPLANATION, CapabilityEvidence.CONFIRMED_BY_API),
        CapabilityClaim(AICapability.OCR, CapabilityEvidence.CONFIRMED_BY_API),
        CapabilityClaim(AICapability.EMBEDDING, CapabilityEvidence.CONFIRMED_BY_API),
        CapabilityClaim(AICapability.RERANKING, CapabilityEvidence.CONFIRMED_BY_API),
        CapabilityClaim(AICapability.SPEECH_RECOGNITION, CapabilityEvidence.CONFIRMED_BY_API),
        CapabilityClaim(AICapability.STREAMING, CapabilityEvidence.CONFIRMED_BY_API),
        // Modalities are per-model (verified per entry from /v1/models).
        CapabilityClaim(AICapability.VISION, CapabilityEvidence.INFERRED_FROM_NAME),
        CapabilityClaim(AICapability.TEXT_TRANSLATION, CapabilityEvidence.INFERRED_FROM_NAME),
        // Structured output is unverified for this gateway in Phase 1.
        CapabilityClaim(AICapability.STRUCTURED_OUTPUT, CapabilityEvidence.UNKNOWN),
    )

    override suspend fun health(): AIProviderHealth {
        if (!isPresent()) {
            return AIProviderHealth(providerId, ProviderState.NOT_CONFIGURED, checkedAtMillis = now())
        }
        return when (val probe = http.get(EvrenConfig.PATH_MODELS, requireKey(), timeoutMillis = 15_000L)) {
            is AppResult.Ok -> AIProviderHealth(
                providerId = providerId,
                state = ProviderState.READY,
                checkedAtMillis = now(),
                quota = probe.value.headers.toQuotaInfo(),
            )
            is AppResult.Err -> {
                val state = when (val error = probe.error) {
                    is AppError.Authentication -> ProviderState.UNAUTHENTICATED
                    is AppError.TermsNotAccepted -> ProviderState.NEEDS_TERMS_ACCEPTANCE
                    else -> ProviderState.UNAVAILABLE
                }
                AIProviderHealth(
                    providerId = providerId,
                    state = state,
                    checkedAtMillis = now(),
                    detail = probe.error.describe(),
                )
            }
        }
    }

    override suspend fun complete(request: AIInferenceRequest): AppResult<AIInferenceResponse> {
        val apiKey = when (val key = credentialStore.readApiKey(providerId)) {
            is AppResult.Ok -> key.value
            is AppResult.Err -> return AppResult.Err(
                AppError.Authentication("No EVREN API key configured. Add one in Settings → AI.")
            )
        }
        val timeout = preferencesStore.preferences.first().ai.requestTimeoutMs
        val messages = buildList {
            request.systemPrompt?.takeIf { it.isNotBlank() }?.let {
                add(EvrenMessage(role = "system", content = it))
            }
            add(EvrenMessage(role = "user", content = request.userContent))
        }

        val rawModel = request.modelId?.trim()?.takeIf { it.isNotEmpty() }
        val requestedModel = if (rawModel != null && rawModel.lowercase() in EvrenConfig.RETIRED_MODEL_IDS) {
            "auto"
        } else {
            rawModel ?: "auto"
        }
        val thinkingEnabled = request.metadata["thinking"]?.toBooleanStrictOrNull() ?: false

        val firstAttempt = executeChatCompletion(
            apiKey = apiKey,
            model = requestedModel,
            messages = messages,
            maxTokens = request.maxOutputTokens,
            temperature = request.temperature,
            thinking = thinkingEnabled,
            timeoutMillis = timeout,
        )
        if (firstAttempt is AppResult.Ok) return firstAttempt

        val err = (firstAttempt as AppResult.Err).error
        val shouldFallbackToAuto = requestedModel != "auto" && (
            (err is AppError.Http && err.code in RECOVERABLE_MODEL_HTTP_CODES) ||
                err is AppError.InvalidResponse
            )
        if (!shouldFallbackToAuto) return firstAttempt

        return executeChatCompletion(
            apiKey = apiKey,
            model = "auto",
            messages = messages,
            maxTokens = maxOf(request.maxOutputTokens, FALLBACK_MIN_TOKENS),
            temperature = request.temperature,
            thinking = false,
            timeoutMillis = timeout,
        )
    }

    private suspend fun executeChatCompletion(
        apiKey: String,
        model: String,
        messages: List<EvrenMessage>,
        maxTokens: Int,
        temperature: Double?,
        thinking: Boolean,
        timeoutMillis: Long,
    ): AppResult<AIInferenceResponse> {
        val wireRequest = EvrenChatRequest(
            // `auto` is EVREN's routing mode; null or retired selections map onto it cleanly.
            model = model,
            messages = messages,
            maxTokens = maxTokens,
            temperature = temperature,
            stream = false,
            thinking = thinking,
        )
        val started = now()
        val response = http.postJson(
            path = EvrenConfig.PATH_CHAT,
            apiKey = apiKey,
            bodyJson = http.encodeChatRequest(wireRequest),
            timeoutMillis = timeoutMillis,
        )
        return when (response) {
            is AppResult.Err -> response
            is AppResult.Ok -> {
                when (val decoded = http.decode(response.value.body, EvrenChatResponse.serializer())) {
                    is AppResult.Err -> decoded
                    is AppResult.Ok -> {
                        val chat = decoded.value
                        val choice = chat.choices.firstOrNull()
                        val rawContent = choice?.message?.content
                        val cleanedText = rawContent?.let(::stripThinkBlocks)
                        val finishReason = choice?.finishReason
                        if (cleanedText.isNullOrBlank()) {
                            val hadReasoning = !choice?.message?.reasoning.isNullOrBlank() ||
                                !choice?.message?.reasoningContent.isNullOrBlank() ||
                                rawContent?.contains("<think>", ignoreCase = true) == true
                            val reasonMsg = when {
                                finishReason == "length" || hadReasoning ->
                                    "EVREN ($model) output tokens exhausted before answering (finish_reason=${finishReason ?: "reasoning"}). Raise Max output tokens >= 1024 or use auto / qwen3-vl-30b."
                                else -> "EVREN returned no completion text"
                            }
                            AppResult.Err(AppError.InvalidResponse(reasonMsg))
                        } else {
                            val routedHeader = response.value.headers.entries
                                .firstOrNull { it.key.equals(EvrenConfig.HEADER_ROUTED_MODEL, ignoreCase = true) }
                                ?.value?.takeIf { it.isNotBlank() }
                            AppResult.Ok(
                                AIInferenceResponse(
                                    text = cleanedText,
                                    providerId = providerId,
                                    modelId = chat.model ?: routedHeader ?: model,
                                    usage = chat.usage?.toUsageRecord(),
                                    finishReason = finishReason,
                                    latencyMillis = now() - started,
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    override suspend fun termsStatus(): AppResult<TermsStatus> = withApiKey { apiKey ->
        when (val response = http.get(EvrenConfig.PATH_TERMS_STATUS, apiKey, timeoutMillis = 15_000L)) {
            is AppResult.Err -> response
            is AppResult.Ok -> when (val decoded = http.decode(response.value.body, EvrenTermsStatus.serializer())) {
                is AppResult.Err -> decoded
                is AppResult.Ok -> {
                    val dto = decoded.value
                    AppResult.Ok(
                        TermsStatus(
                            requiresAcceptance = !dto.accepted,
                            accepted = dto.accepted,
                            version = dto.currentVersion?.toString(),
                            textAvailable = true,
                        )
                    )
                }
            }
        }
    }

    override suspend fun termsText(): AppResult<String> = withApiKey { apiKey ->
        when (val response = http.get(EvrenConfig.PATH_TERMS_TEXT, apiKey, timeoutMillis = 15_000L)) {
            is AppResult.Err -> response
            is AppResult.Ok -> when (val decoded = http.decode(response.value.body, EvrenTermsText.serializer())) {
                is AppResult.Err -> decoded
                is AppResult.Ok -> decoded.value.content?.let { AppResult.Ok(it) }
                    ?: AppResult.Err(AppError.InvalidResponse("Terms text missing"))
            }
        }
    }

    /**
     * Accepts the CURRENT terms version. Only ever invoked from an explicit user action
     * in AI settings — never at startup, never during tests, never automatically.
     */
    override suspend fun acceptTerms(): AppResult<TermsStatus> = withApiKey { apiKey ->
        when (val statusResponse = http.get(EvrenConfig.PATH_TERMS_STATUS, apiKey, timeoutMillis = 15_000L)) {
            is AppResult.Err -> statusResponse
            is AppResult.Ok -> {
                val status = http.decode(statusResponse.value.body, EvrenTermsStatus.serializer())
                if (status is AppResult.Err) return@withApiKey status
                val version = (status as AppResult.Ok).value.currentVersion
                    ?: return@withApiKey AppResult.Err(AppError.InvalidResponse("Terms version missing"))
                when (val accept = http.postJson(
                    path = EvrenConfig.PATH_TERMS_ACCEPT,
                    apiKey = apiKey,
                    bodyJson = http.encodeTermsAccept(version),
                    timeoutMillis = 15_000L,
                    maxRetries = 0,
                )) {
                    is AppResult.Err -> accept
                    is AppResult.Ok -> {
                        val accepted = http.decode(accept.value.body, EvrenTermsAcceptResponse.serializer())
                        when (accepted) {
                            is AppResult.Err -> accepted
                            is AppResult.Ok -> AppResult.Ok(
                                TermsStatus(
                                    requiresAcceptance = false,
                                    accepted = true,
                                    version = (accepted.value.acceptedVersion ?: version).toString(),
                                    textAvailable = true,
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    // ---- AIProviderCredentials -------------------------------------------------

    override suspend fun isPresent(): Boolean = credentialStore.hasApiKey(providerId)

    override suspend fun <T> withApiKey(block: suspend (String) -> AppResult<T>): AppResult<T> {
        return when (val key = credentialStore.readApiKey(providerId)) {
            is AppResult.Ok -> block(key.value)
            is AppResult.Err -> AppResult.Err(
                AppError.Authentication("No EVREN API key configured. Add one in Settings → AI.")
            )
        }
    }

    private suspend fun requireKey(): String = credentialStore.readApiKey(providerId).getOrNull().orEmpty()

    // ---- helpers ---------------------------------------------------------------

    private fun Map<String, String>.toQuotaInfo(): AIQuotaInfo = AIQuotaInfo(
        remainingRequests = get(EvrenConfig.HEADER_RATELIMIT_REMAINING_REQUESTS)?.toLongOrNull(),
        remainingTokens = get(EvrenConfig.HEADER_DAILY_REMAINING_TOKENS)?.toLongOrNull()
            ?: get(EvrenConfig.HEADER_RATELIMIT_REMAINING_TOKENS)?.toLongOrNull(),
    )

    private fun EvrenUsage.toUsageRecord(): AIUsageRecord = AIUsageRecord(
        providerId = providerId,
        modelId = "",
        promptTokens = promptTokens,
        completionTokens = completionTokens,
        totalTokens = totalTokens,
        createdAtMillis = now(),
    )

    private fun stripThinkBlocks(raw: String): String {
        val withoutClosed = THINK_BLOCK_REGEX.replace(raw, "").trim()
        return if (withoutClosed.startsWith("<think>", ignoreCase = true) && !withoutClosed.contains("</think>", ignoreCase = true)) {
            ""
        } else {
            withoutClosed
        }
    }

    private fun AppError.describe(): String = when (this) {
        is AppError.Authentication -> message
        is AppError.TermsNotAccepted -> message
        is AppError.RateLimited -> "Rate limited by EVREN"
        is AppError.QuotaExceeded -> message
        is AppError.Network -> message
        is AppError.Timeout -> "EVREN request timed out"
        is AppError.Http -> "EVREN error $code: $message"
        else -> "EVREN unavailable"
    }

    private fun now(): Long = System.currentTimeMillis()

    private companion object {
        val RECOVERABLE_MODEL_HTTP_CODES = setOf(400, 404, 503)
        const val FALLBACK_MIN_TOKENS = 1024
        val THINK_BLOCK_REGEX = Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE)
    }
}
