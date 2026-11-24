package com.lexpira.core.ai.provider.evren

import com.lexpira.core.ai.api.AICapability
import com.lexpira.core.ai.api.AIInferenceRequest
import com.lexpira.core.ai.api.AIInferenceResponse
import com.lexpira.core.ai.api.AIModelDiscovery
import com.lexpira.core.ai.api.AIProvider
import com.lexpira.core.ai.api.AIProviderCredentials
import com.lexpira.core.ai.api.AIProviderHealth
import com.lexpira.core.ai.api.AIQuotaInfo
import com.lexpira.core.ai.api.AIStreamEvent
import com.lexpira.core.ai.api.AIUsageRecord
import com.lexpira.core.ai.api.AiImageAttachment
import com.lexpira.core.ai.api.CapabilityClaim
import com.lexpira.core.ai.api.CapabilityEvidence
import com.lexpira.core.ai.api.EmbeddingProvider
import com.lexpira.core.ai.api.EmbeddingRequest
import com.lexpira.core.ai.api.EmbeddingResponse
import com.lexpira.core.ai.api.ProviderState
import com.lexpira.core.ai.api.RerankRequest
import com.lexpira.core.ai.api.RerankResponse
import com.lexpira.core.ai.api.RerankScoredItem
import com.lexpira.core.ai.api.RerankingProvider
import com.lexpira.core.ai.api.StreamingProvider
import com.lexpira.core.ai.api.StructuredOutputProvider
import com.lexpira.core.ai.api.StructuredOutputSpec
import com.lexpira.core.ai.api.TermsStatus
import com.lexpira.core.ai.api.TextGenerationProvider
import com.lexpira.core.ai.api.VisionProvider
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.security.CredentialStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.Base64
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
) : AIProvider,
    AIProviderCredentials,
    TextGenerationProvider,
    StreamingProvider,
    VisionProvider,
    StructuredOutputProvider,
    EmbeddingProvider,
    RerankingProvider {

    @Inject
    constructor(
        credentialStore: CredentialStore,
        preferencesStore: UserPreferenceSource,
    ) : this(
        credentialStore = credentialStore,
        preferencesStore = preferencesStore,
        sharedHttp = EvrenHttpClient(),
    )

    private constructor(
        credentialStore: CredentialStore,
        preferencesStore: UserPreferenceSource,
        sharedHttp: EvrenHttpClient,
    ) : this(
        credentialStore = credentialStore,
        preferencesStore = preferencesStore,
        http = sharedHttp,
        modelDiscovery = EvrenModelDiscovery(sharedHttp, credentialStore),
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
            imageAttachments = request.imageAttachments,
            maxTokens = request.maxOutputTokens,
            temperature = request.temperature,
            thinking = thinkingEnabled,
            responseFormat = request.responseFormat,
            timeoutMillis = timeout,
        )
        if (firstAttempt is AppResult.Ok) return firstAttempt

        val err = (firstAttempt as AppResult.Err).error
        val shouldFallbackToAuto = requestedModel != "auto" &&
            request.imageAttachments.isEmpty() && (
            (err is AppError.Http && err.code in RECOVERABLE_MODEL_HTTP_CODES) ||
                err is AppError.InvalidResponse
            )
        if (!shouldFallbackToAuto) return firstAttempt

        return executeChatCompletion(
            apiKey = apiKey,
            model = "auto",
            messages = messages,
            imageAttachments = emptyList(),
            maxTokens = maxOf(request.maxOutputTokens, FALLBACK_MIN_TOKENS),
            temperature = request.temperature,
            thinking = false,
            responseFormat = request.responseFormat,
            timeoutMillis = timeout,
        )
    }

    override suspend fun generateText(request: AIInferenceRequest): AppResult<AIInferenceResponse> =
        complete(request)

    override fun streamText(request: AIInferenceRequest): Flow<AIStreamEvent> =
        streamComplete(request)

    override fun supportsVisionModel(modelId: String?): Boolean {
        val target = modelId?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        val discovered = modelDiscovery.cached()?.models?.firstOrNull { it.id == target }
        if (discovered != null) return discovered.supports(AICapability.VISION)
        val lower = target.lowercase()
        return "vl" in lower || "vision" in lower || "4o" in lower
    }

    override suspend fun analyzeVision(request: AIInferenceRequest): AppResult<AIInferenceResponse> {
        if (request.imageAttachments.isEmpty()) {
            return AppResult.Err(AppError.InvalidResponse("Vision request requires at least one image attachment."))
        }
        request.imageAttachments.forEach { attachment ->
            attachment.validate()?.let { return AppResult.Err(it) }
        }
        return complete(request.copy(requestType = com.lexpira.core.ai.api.AIRequestType.VISION_ANALYSIS))
    }

    override suspend fun generateStructured(
        request: AIInferenceRequest,
        spec: StructuredOutputSpec,
    ): AppResult<AIInferenceResponse> = complete(request.copy(responseFormat = spec))

    override fun streamComplete(request: AIInferenceRequest): Flow<AIStreamEvent> = flow {
        request.imageAttachments.forEach { attachment ->
            attachment.validate()?.let {
                emit(AIStreamEvent.Failed(it))
                return@flow
            }
        }
        val apiKey = when (val key = credentialStore.readApiKey(providerId)) {
            is AppResult.Ok -> key.value
            is AppResult.Err -> {
                emit(AIStreamEvent.Failed(AppError.Authentication("No EVREN API key configured. Add one in Settings → AI.")))
                return@flow
            }
        }
        val timeout = preferencesStore.preferences.first().ai.requestTimeoutMs
        val rawModel = request.modelId?.trim()?.takeIf { it.isNotEmpty() }
        val requestedModel = if (rawModel != null && rawModel.lowercase() in EvrenConfig.RETIRED_MODEL_IDS) {
            "auto"
        } else {
            rawModel ?: "auto"
        }
        val thinkingEnabled = request.metadata["thinking"]?.toBooleanStrictOrNull() ?: false
        val bodyJson = buildChatPayloadJson(
            model = requestedModel,
            systemPrompt = request.systemPrompt,
            userContent = request.userContent,
            imageAttachments = request.imageAttachments,
            maxTokens = request.maxOutputTokens,
            temperature = request.temperature,
            stream = true,
            thinking = thinkingEnabled,
            responseFormat = request.responseFormat,
        )
        val started = now()
        var firstTokenMs: Long? = null
        val accumulated = StringBuilder()
        var resolvedModel = requestedModel
        var finishReason: String? = null
        var usage: EvrenUsage? = null
        var failed = false

        var streamError: AppError? = null
        var emittedCompleted = false

        http.postSseStream(EvrenConfig.PATH_CHAT, apiKey, bodyJson, timeout).collect { event ->
            when (event) {
                is EvrenHttpClient.SseEvent.Error -> {
                    failed = true
                    streamError = event.error
                }
                is EvrenHttpClient.SseEvent.NonStreamJson -> {
                    when (val decoded = decodeChatHttpResult(event.result, requestedModel, started)) {
                        is AppResult.Ok -> {
                            emit(AIStreamEvent.TokenDelta(decoded.value.text))
                            emit(AIStreamEvent.Completed(decoded.value))
                            emittedCompleted = true
                        }
                        is AppResult.Err -> streamError = decoded.error
                    }
                    failed = true
                }
                is EvrenHttpClient.SseEvent.Data -> {
                    val chunk = (http.decode(event.payload, EvrenStreamChunk.serializer()) as? AppResult.Ok)?.value
                    if (chunk != null) {
                        chunk.model?.takeIf { it.isNotBlank() }?.let { resolvedModel = it }
                        chunk.usage?.let { usage = it }
                        val choice = chunk.choices.firstOrNull()
                        choice?.finishReason?.let { finishReason = it }
                        val delta = choice?.delta?.content
                        if (!delta.isNullOrEmpty()) {
                            if (firstTokenMs == null) firstTokenMs = (now() - started).coerceAtLeast(0L)
                            accumulated.append(delta)
                            emit(AIStreamEvent.TokenDelta(delta))
                        }
                    }
                }
                EvrenHttpClient.SseEvent.Done -> {
                    if (!failed) {
                        val cleaned = stripThinkBlocks(accumulated.toString())
                        if (cleaned.isBlank()) {
                            streamError = AppError.InvalidResponse("EVREN stream returned empty text")
                        } else {
                            emit(
                                AIStreamEvent.Completed(
                                    AIInferenceResponse(
                                        text = cleaned,
                                        providerId = providerId,
                                        modelId = resolvedModel,
                                        usage = usage?.toUsageRecord(resolvedModel),
                                        finishReason = finishReason,
                                        latencyMillis = (now() - started).coerceAtLeast(0L),
                                        timeToFirstTokenMillis = firstTokenMs,
                                    ),
                                ),
                            )
                            emittedCompleted = true
                        }
                    }
                }
            }
        }

        if (!emittedCompleted) {
            val err = streamError ?: AppError.InvalidResponse("EVREN stream ended without completion")
            // If SSE timed out, hit a recoverable model error, or produced empty content before
            // emitting text, fall back once to standard non-streaming POST /chat/completions
            // (which also handles auto routing & <think> stripping).
            val canFallbackToNonStream = accumulated.isEmpty() &&
                (err is AppError.Timeout ||
                    err is AppError.InvalidResponse ||
                    (err is AppError.Http && err.code in RECOVERABLE_MODEL_HTTP_CODES))
            if (canFallbackToNonStream) {
                when (val fallback = complete(request.copy(stream = false))) {
                    is AppResult.Ok -> {
                        emit(AIStreamEvent.TokenDelta(fallback.value.text))
                        emit(AIStreamEvent.Completed(fallback.value))
                        return@flow
                    }
                    is AppResult.Err -> {
                        emit(AIStreamEvent.Failed(fallback.error))
                        return@flow
                    }
                }
            }
            emit(AIStreamEvent.Failed(err))
        }
    }

    override suspend fun embed(request: EmbeddingRequest): AppResult<EmbeddingResponse> = withApiKey { apiKey ->
        if (request.inputs.isEmpty()) {
            return@withApiKey AppResult.Err(AppError.InvalidResponse("Embedding input list is empty."))
        }
        val timeout = preferencesStore.preferences.first().ai.requestTimeoutMs
        val started = now()
        val payload = http.encodeEmbeddingRequest(
            EvrenEmbeddingRequest(model = request.modelId, input = request.inputs),
        )
        when (val response = http.postJson(EvrenConfig.PATH_EMBEDDINGS, apiKey, payload, timeout)) {
            is AppResult.Err -> response
            is AppResult.Ok -> when (val decoded = http.decode(response.value.body, EvrenEmbeddingResponse.serializer())) {
                is AppResult.Err -> decoded
                is AppResult.Ok -> {
                    val items = decoded.value.data.sortedBy { it.index }
                    if (items.size != request.inputs.size) {
                        AppResult.Err(AppError.InvalidResponse("EVREN returned ${items.size} embeddings for ${request.inputs.size} inputs."))
                    } else {
                        val vectors = items.map { it.embedding.toFloatArray() }
                        val dims = vectors.firstOrNull()?.size ?: 0
                        if (dims == 0 || vectors.any { it.size != dims }) {
                            AppResult.Err(AppError.InvalidResponse("EVREN returned empty or inconsistent embedding dimensions."))
                        } else {
                            val resolvedModel = decoded.value.model ?: request.modelId
                            AppResult.Ok(
                                EmbeddingResponse(
                                    providerId = providerId,
                                    modelId = resolvedModel,
                                    vectors = vectors,
                                    dimensions = dims,
                                    usage = decoded.value.usage?.toUsageRecord(resolvedModel),
                                    latencyMillis = (now() - started).coerceAtLeast(0L),
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    override suspend fun rerank(request: RerankRequest): AppResult<RerankResponse> = withApiKey { apiKey ->
        if (request.documents.isEmpty()) {
            return@withApiKey AppResult.Ok(RerankResponse(providerId, request.modelId, emptyList(), 0L))
        }
        val timeout = preferencesStore.preferences.first().ai.requestTimeoutMs
        val started = now()
        val payload = http.encodeRerankRequest(
            EvrenRerankRequest(
                model = request.modelId,
                query = request.query,
                documents = request.documents.map { it.text },
                topN = request.topN.coerceIn(1, request.documents.size),
            ),
        )
        when (val response = http.postJson(EvrenConfig.PATH_RERANK, apiKey, payload, timeout)) {
            is AppResult.Err -> response
            is AppResult.Ok -> when (val decoded = http.decode(response.value.body, EvrenRerankResponse.serializer())) {
                is AppResult.Err -> decoded
                is AppResult.Ok -> {
                    val scored = decoded.value.results.mapNotNull { item ->
                        val doc = request.documents.getOrNull(item.index) ?: return@mapNotNull null
                        RerankScoredItem(id = doc.id, originalIndex = item.index, score = item.relevanceScore)
                    }.sortedByDescending { it.score }
                    AppResult.Ok(
                        RerankResponse(
                            providerId = providerId,
                            modelId = decoded.value.model ?: request.modelId,
                            results = scored,
                            latencyMillis = (now() - started).coerceAtLeast(0L),
                        ),
                    )
                }
            }
        }
    }

    private suspend fun executeChatCompletion(
        apiKey: String,
        model: String,
        messages: List<EvrenMessage>,
        imageAttachments: List<AiImageAttachment>,
        maxTokens: Int,
        temperature: Double?,
        thinking: Boolean,
        responseFormat: StructuredOutputSpec?,
        timeoutMillis: Long,
    ): AppResult<AIInferenceResponse> {
        imageAttachments.forEach { attachment ->
            attachment.validate()?.let { return AppResult.Err(it) }
        }
        val bodyJson = if (imageAttachments.isEmpty() && responseFormat == null) {
            val wireRequest = EvrenChatRequest(
                model = model,
                messages = messages,
                maxTokens = maxTokens,
                temperature = temperature,
                stream = false,
                thinking = thinking,
            )
            http.encodeChatRequest(wireRequest)
        } else {
            val system = messages.firstOrNull { it.role == "system" }?.content
            val user = messages.lastOrNull { it.role == "user" }?.content.orEmpty()
            buildChatPayloadJson(
                model = model,
                systemPrompt = system,
                userContent = user,
                imageAttachments = imageAttachments,
                maxTokens = maxTokens,
                temperature = temperature,
                stream = false,
                thinking = thinking,
                responseFormat = responseFormat,
            )
        }
        val started = now()
        val response = http.postJson(
            path = EvrenConfig.PATH_CHAT,
            apiKey = apiKey,
            bodyJson = bodyJson,
            timeoutMillis = timeoutMillis,
        )
        return when (response) {
            is AppResult.Err -> response
            is AppResult.Ok -> decodeChatHttpResult(response.value, model, started)
        }
    }

    private fun decodeChatHttpResult(
        result: EvrenHttpClient.HttpResult,
        requestedModel: String,
        started: Long,
    ): AppResult<AIInferenceResponse> {
        return when (val decoded = http.decode(result.body, EvrenChatResponse.serializer())) {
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
                            "EVREN ($requestedModel) output tokens exhausted before answering (finish_reason=${finishReason ?: "reasoning"}). Raise Max output tokens >= 1024 or use auto / qwen3-vl-30b."
                        else -> "EVREN returned no completion text"
                    }
                    AppResult.Err(AppError.InvalidResponse(reasonMsg))
                } else {
                    val routedHeader = result.headers[EvrenConfig.HEADER_ROUTED_MODEL]?.takeIf { it.isNotBlank() }
                    val resolvedModel = chat.model ?: routedHeader ?: requestedModel
                    AppResult.Ok(
                        AIInferenceResponse(
                            text = cleanedText,
                            providerId = providerId,
                            modelId = resolvedModel,
                            usage = chat.usage?.toUsageRecord(resolvedModel),
                            finishReason = finishReason,
                            latencyMillis = (now() - started).coerceAtLeast(0L),
                        ),
                    )
                }
            }
        }
    }

    private fun buildChatPayloadJson(
        model: String,
        systemPrompt: String?,
        userContent: String,
        imageAttachments: List<AiImageAttachment>,
        maxTokens: Int,
        temperature: Double?,
        stream: Boolean,
        thinking: Boolean,
        responseFormat: StructuredOutputSpec?,
    ): String {
        val obj = buildJsonObject {
            put("model", model)
            put(
                "messages",
                buildJsonArray {
                    systemPrompt?.takeIf { it.isNotBlank() }?.let { sys ->
                        add(buildJsonObject {
                            put("role", "system")
                            put("content", sys)
                        })
                    }
                    if (imageAttachments.isEmpty()) {
                        add(buildJsonObject {
                            put("role", "user")
                            put("content", userContent)
                        })
                    } else {
                        add(buildJsonObject {
                            put("role", "user")
                            put(
                                "content",
                                buildJsonArray {
                                    add(buildJsonObject {
                                        put("type", "text")
                                        put("text", userContent)
                                    })
                                    imageAttachments.forEach { img ->
                                        val b64 = Base64.getEncoder().encodeToString(img.bytes)
                                        add(buildJsonObject {
                                            put("type", "image_url")
                                            put("image_url", buildJsonObject {
                                                put("url", "data:${img.mimeType};base64,$b64")
                                            })
                                        })
                                    }
                                },
                            )
                        })
                    }
                },
            )
            put("max_tokens", maxTokens)
            temperature?.let { put("temperature", it) }
            put("stream", stream)
            put("thinking", thinking)
            if (responseFormat?.requireJsonObject == true) {
                put("response_format", buildJsonObject { put("type", "json_object") })
            }
        }
        return obj.toString()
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

    private fun EvrenUsage.toUsageRecord(resolvedModelId: String): AIUsageRecord = AIUsageRecord(
        providerId = providerId,
        modelId = resolvedModelId,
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
