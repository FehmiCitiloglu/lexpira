package com.lexpira.core.ai.provider.openai

import com.lexpira.core.ai.api.AIInferenceResponse
import com.lexpira.core.ai.api.AIStreamEvent
import com.lexpira.core.ai.api.AIUsageRecord
import com.lexpira.core.ai.api.AiImageAttachment
import com.lexpira.core.ai.api.EmbeddingTaskHint
import com.lexpira.core.ai.api.RerankScoredItem
import com.lexpira.core.ai.api.StructuredOutputSpec
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.SafeLogger
import com.lexpira.core.common.preferences.AiAuthScheme
import com.lexpira.core.common.preferences.AiProviderPresets
import com.lexpira.core.common.preferences.AiProviderProfile
import com.lexpira.core.common.preferences.AiProviderProtocol
import com.lexpira.core.common.preferences.EndpointDiagnostic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class NormalizedCompletion(
    val text: String,
    val modelId: String,
    val finishReason: String?,
    val promptTokens: Int?,
    val completionTokens: Int?,
    val totalTokens: Int?,
)

data class NormalizedEmbeddings(
    val modelId: String,
    val vectors: List<FloatArray>,
    val dimensions: Int,
    val promptTokens: Int?,
    val totalTokens: Int?,
)

data class NormalizedRerank(
    val modelId: String,
    val results: List<RerankScoredItem>,
)

@Singleton
class OpenAiCompatibleHttpClient @Inject constructor() {

    private val baseClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        // Strict credential boundary: never follow cross-host redirects automatically.
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    private val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    suspend fun listModels(
        profile: AiProviderProfile,
        apiKey: String?,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): AppResult<List<OpenAiModelEntry>> = withContext(Dispatchers.IO) {
        val validatedBase = validateBaseUrl(profile)
            ?: return@withContext AppResult.Err(invalidUrlError(profile))

        when (profile.protocol) {
            AiProviderProtocol.OLLAMA_NATIVE -> {
                val reqBuilder = Request.Builder()
                    .url("$validatedBase/api/tags")
                    .get()
                    .header("Accept", "application/json")
                applyAuthHeaders(reqBuilder, profile, apiKey)
                when (val raw = executeWithRetry(reqBuilder.build(), timeoutMs, profile, idempotent = true)) {
                    is AppResult.Err -> raw
                    is AppResult.Ok -> runCatching {
                        json.decodeFromString<OllamaTagsResponse>(raw.value).models.map { tag ->
                            OpenAiModelEntry(id = tag.name, displayName = tag.name)
                        }
                    }.fold(
                        onSuccess = { AppResult.Ok(it) },
                        onFailure = { err ->
                            SafeLogger.w("$TAG: Failed to parse Ollama tags response", err)
                            AppResult.Err(AppError.InvalidResponse("${profile.displayName} returned malformed tags JSON"))
                        },
                    )
                }
            }
            AiProviderProtocol.GOOGLE_GEMINI_NATIVE -> {
                val reqBuilder = Request.Builder()
                    .url("$validatedBase/models")
                    .get()
                    .header("Accept", "application/json")
                applyAuthHeaders(reqBuilder, profile, apiKey)
                when (val raw = executeWithRetry(reqBuilder.build(), timeoutMs, profile, idempotent = true)) {
                    is AppResult.Err -> raw
                    is AppResult.Ok -> runCatching {
                        json.decodeFromString<GeminiModelsListResponse>(raw.value).models.map { item ->
                            val cleanId = item.name.removePrefix("models/")
                            OpenAiModelEntry(
                                id = cleanId,
                                displayName = item.displayName ?: cleanId,
                                contextLength = item.inputTokenLimit,
                                maxOutputTokens = item.outputTokenLimit,
                                supportedGenerationMethods = item.supportedGenerationMethods,
                            )
                        }
                    }.fold(
                        onSuccess = { AppResult.Ok(it) },
                        onFailure = { err ->
                            SafeLogger.w("$TAG: Failed to parse Gemini models response", err)
                            AppResult.Err(AppError.InvalidResponse("${profile.displayName} returned malformed models JSON"))
                        },
                    )
                }
            }
            else -> {
                val reqBuilder = Request.Builder()
                    .url("$validatedBase/models")
                    .get()
                    .header("Accept", "application/json")
                applyAuthHeaders(reqBuilder, profile, apiKey)
                when (val raw = executeWithRetry(reqBuilder.build(), timeoutMs, profile, idempotent = true, allowCustom403AsHttp = !profile.isBuiltInPreset)) {
                    is AppResult.Err -> raw
                    is AppResult.Ok -> runCatching {
                        json.decodeFromString<OpenAiModelsListResponse>(raw.value).data
                    }.fold(
                        onSuccess = { AppResult.Ok(it) },
                        onFailure = { err ->
                            SafeLogger.w("$TAG: Failed to parse models response", err)
                            AppResult.Err(AppError.InvalidResponse("${profile.displayName} returned malformed models JSON"))
                        },
                    )
                }
            }
        }
    }

    suspend fun complete(
        profile: AiProviderProfile,
        apiKey: String?,
        modelId: String,
        systemPrompt: String?,
        userContent: String,
        maxOutputTokens: Int,
        temperature: Double? = null,
        imageAttachments: List<AiImageAttachment> = emptyList(),
        responseFormat: StructuredOutputSpec? = null,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): AppResult<NormalizedCompletion> {
        imageAttachments.forEach { attachment ->
            attachment.validate()?.let { return AppResult.Err(it) }
        }
        val cleanSystem = systemPrompt?.trim()?.takeIf { it.isNotEmpty() }
        return when (profile.protocol) {
            AiProviderProtocol.ANTHROPIC_MESSAGES -> completeAnthropic(
                profile = profile,
                apiKey = apiKey,
                modelId = modelId,
                systemPrompt = cleanSystem,
                userContent = userContent,
                maxOutputTokens = maxOutputTokens,
                temperature = temperature,
                imageAttachments = imageAttachments,
                timeoutMs = timeoutMs,
            )
            AiProviderProtocol.OPENAI_RESPONSES -> completeOpenAiResponses(
                profile = profile,
                apiKey = apiKey,
                modelId = modelId,
                systemPrompt = cleanSystem,
                userContent = userContent,
                maxOutputTokens = maxOutputTokens,
                temperature = temperature,
                imageAttachments = imageAttachments,
                responseFormat = responseFormat,
                timeoutMs = timeoutMs,
            )
            AiProviderProtocol.GOOGLE_GEMINI_NATIVE -> completeGeminiNative(
                profile = profile,
                apiKey = apiKey,
                modelId = modelId,
                systemPrompt = cleanSystem,
                userContent = userContent,
                maxOutputTokens = maxOutputTokens,
                temperature = temperature,
                imageAttachments = imageAttachments,
                responseFormat = responseFormat,
                timeoutMs = timeoutMs,
            )
            AiProviderProtocol.OLLAMA_NATIVE -> completeOllamaNative(
                profile = profile,
                apiKey = apiKey,
                modelId = modelId,
                systemPrompt = cleanSystem,
                userContent = userContent,
                maxOutputTokens = maxOutputTokens,
                temperature = temperature,
                imageAttachments = imageAttachments,
                responseFormat = responseFormat,
                timeoutMs = timeoutMs,
            )
            AiProviderProtocol.OPENAI_COMPATIBLE,
            AiProviderProtocol.LM_STUDIO,
            AiProviderProtocol.EVREN,
            -> completeOpenAi(
                profile = profile,
                apiKey = apiKey,
                modelId = modelId,
                systemPrompt = cleanSystem,
                userContent = userContent,
                maxOutputTokens = maxOutputTokens,
                temperature = temperature,
                imageAttachments = imageAttachments,
                responseFormat = responseFormat,
                timeoutMs = timeoutMs,
            )
        }
    }

    fun streamComplete(
        profile: AiProviderProfile,
        apiKey: String?,
        modelId: String,
        systemPrompt: String?,
        userContent: String,
        maxOutputTokens: Int,
        temperature: Double? = null,
        imageAttachments: List<AiImageAttachment> = emptyList(),
        responseFormat: StructuredOutputSpec? = null,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        nowMillis: () -> Long = { System.currentTimeMillis() },
    ): Flow<AIStreamEvent> = flow {
        imageAttachments.forEach { attachment ->
            attachment.validate()?.let {
                emit(AIStreamEvent.Failed(it))
                return@flow
            }
        }
        val validatedBase = validateBaseUrl(profile)
        if (validatedBase == null) {
            emit(AIStreamEvent.Failed(invalidUrlError(profile)))
            return@flow
        }
        val cleanSystem = systemPrompt?.trim()?.takeIf { it.isNotEmpty() }
        val request = buildStreamRequest(
            baseUrl = validatedBase,
            profile = profile,
            apiKey = apiKey,
            modelId = modelId,
            systemPrompt = cleanSystem,
            userContent = userContent,
            maxOutputTokens = maxOutputTokens,
            temperature = temperature,
            imageAttachments = imageAttachments,
            responseFormat = responseFormat,
        )
        val boundedMs = timeoutMs.coerceIn(30_000L, 300_000L)
        val client = baseClient.newBuilder()
            .connectTimeout(20_000L, TimeUnit.MILLISECONDS)
            .readTimeout(boundedMs, TimeUnit.MILLISECONDS)
            // Keep total callTimeout open for active streams; readTimeout detects stalled streams.
            .callTimeout(0L, TimeUnit.MILLISECONDS)
            .build()
        val call = client.newCall(request)
        val started = nowMillis()
        var firstTokenMs: Long? = null
        val accumulated = StringBuilder()
        var resolvedModel = modelId
        var finishReason: String? = null
        var promptTokens: Int? = null
        var completionTokens: Int? = null
        var totalTokens: Int? = null

        try {
            val response = suspendCancellableCoroutine<Response> { cont ->
                cont.invokeOnCancellation { call.cancel() }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (cont.isActive) cont.resumeWithException(e)
                    }
                    override fun onResponse(call: Call, response: Response) {
                        if (cont.isActive) cont.resume(response) else response.close()
                    }
                })
            }
            response.use { res ->
                if (!res.isSuccessful) {
                    val rawBody = res.body.string()
                    emit(
                        AIStreamEvent.Failed(
                            mapHttpError(
                                code = res.code,
                                body = rawBody,
                                retryAfterHeader = res.header("Retry-After"),
                                providerName = profile.displayName,
                            ),
                        ),
                    )
                    return@flow
                }
                val contentType = res.header("Content-Type").orEmpty().lowercase()
                val source = res.body.source()
                if (profile.protocol == AiProviderProtocol.OLLAMA_NATIVE) {
                    // Ollama streams newline-delimited JSON objects.
                    while (!source.exhausted()) {
                        currentCoroutineContext().ensureActive()
                        val line = source.readUtf8Line()?.trim() ?: break
                        if (line.isEmpty()) continue
                        val parsed = runCatching { json.decodeFromString<OllamaChatResponse>(line) }.getOrNull() ?: continue
                        parsed.model?.takeIf { it.isNotBlank() }?.let { resolvedModel = it }
                        val delta = parsed.message?.content.orEmpty()
                        if (delta.isNotEmpty()) {
                            if (firstTokenMs == null) firstTokenMs = (nowMillis() - started).coerceAtLeast(0L)
                            accumulated.append(delta)
                            emit(AIStreamEvent.TokenDelta(delta))
                        }
                        if (parsed.done) {
                            finishReason = parsed.doneReason ?: "stop"
                            promptTokens = parsed.promptEvalCount
                            completionTokens = parsed.evalCount
                            val pt = promptTokens
                            val ct = completionTokens
                            totalTokens = if (pt != null && ct != null) pt + ct else null
                            break
                        }
                    }
                } else if ("text/event-stream" !in contentType) {
                    // Graceful fallback if gateway responded with standard JSON instead of SSE.
                    val fullBody = res.body.string()
                    val decoded = decodeNonStreamResponse(profile, modelId, fullBody)
                    when (decoded) {
                        is AppResult.Ok -> {
                            val c = decoded.value
                            val finished = nowMillis()
                            emit(AIStreamEvent.TokenDelta(c.text))
                            emit(
                                AIStreamEvent.Completed(
                                    AIInferenceResponse(
                                        text = c.text,
                                        providerId = profile.id,
                                        modelId = c.modelId,
                                        usage = AIUsageRecord(
                                            providerId = profile.id,
                                            modelId = c.modelId,
                                            promptTokens = c.promptTokens,
                                            completionTokens = c.completionTokens,
                                            totalTokens = c.totalTokens,
                                            createdAtMillis = finished,
                                        ),
                                        finishReason = c.finishReason,
                                        latencyMillis = (finished - started).coerceAtLeast(0L),
                                        timeToFirstTokenMillis = (finished - started).coerceAtLeast(0L),
                                    ),
                                ),
                            )
                        }
                        is AppResult.Err -> emit(AIStreamEvent.Failed(decoded.error))
                    }
                    return@flow
                } else {
                    var currentEventType: String? = null
                    while (!source.exhausted()) {
                        currentCoroutineContext().ensureActive()
                        val rawLine = source.readUtf8Line() ?: break
                        val line = rawLine.trim()
                        if (line.isEmpty()) {
                            currentEventType = null
                            continue
                        }
                        if (line.startsWith(":")) continue
                        if (line.startsWith("event:")) {
                            currentEventType = line.removePrefix("event:").trim()
                            continue
                        }
                        if (!line.startsWith("data:")) continue
                        val payload = line.removePrefix("data:").trim()
                        if (payload == "[DONE]") break
                        if (payload.isEmpty()) continue

                        when (profile.protocol) {
                            AiProviderProtocol.ANTHROPIC_MESSAGES -> {
                                val obj = runCatching { json.parseToJsonElement(payload).jsonObject }.getOrNull() ?: continue
                                val type = (obj["type"] as? JsonPrimitive)?.contentOrNull ?: currentEventType
                                when (type) {
                                    "message_start" -> {
                                        val msg = obj["message"]?.jsonObject
                                        (msg?.get("model") as? JsonPrimitive)?.contentOrNull?.let { resolvedModel = it }
                                        (msg?.get("usage")?.jsonObject?.get("input_tokens") as? JsonPrimitive)?.intOrNull?.let {
                                            promptTokens = it
                                        }
                                    }
                                    "content_block_delta" -> {
                                        val deltaText = (obj["delta"]?.jsonObject?.get("text") as? JsonPrimitive)?.contentOrNull
                                        if (!deltaText.isNullOrEmpty()) {
                                            if (firstTokenMs == null) firstTokenMs = (nowMillis() - started).coerceAtLeast(0L)
                                            accumulated.append(deltaText)
                                            emit(AIStreamEvent.TokenDelta(deltaText))
                                        }
                                    }
                                    "message_delta" -> {
                                        (obj["delta"]?.jsonObject?.get("stop_reason") as? JsonPrimitive)?.contentOrNull?.let {
                                            finishReason = it
                                        }
                                        (obj["usage"]?.jsonObject?.get("output_tokens") as? JsonPrimitive)?.intOrNull?.let {
                                            completionTokens = it
                                        }
                                    }
                                }
                            }
                            AiProviderProtocol.GOOGLE_GEMINI_NATIVE -> {
                                val parsed = runCatching {
                                    json.decodeFromString<GeminiGenerateContentResponse>(payload)
                                }.getOrNull() ?: continue
                                parsed.modelVersion?.takeIf { it.isNotBlank() }?.let { resolvedModel = it }
                                val candidate = parsed.candidates.firstOrNull()
                                candidate?.finishReason?.let { finishReason = it }
                                val deltaText = candidate?.content?.parts?.mapNotNull { it.text }?.joinToString("").orEmpty()
                                if (deltaText.isNotEmpty()) {
                                    if (firstTokenMs == null) firstTokenMs = (nowMillis() - started).coerceAtLeast(0L)
                                    accumulated.append(deltaText)
                                    emit(AIStreamEvent.TokenDelta(deltaText))
                                }
                                parsed.usageMetadata?.let { u ->
                                    promptTokens = u.promptTokenCount ?: promptTokens
                                    completionTokens = u.candidatesTokenCount ?: completionTokens
                                    totalTokens = u.totalTokenCount ?: totalTokens
                                }
                            }
                            AiProviderProtocol.OPENAI_RESPONSES -> {
                                val obj = runCatching { json.parseToJsonElement(payload).jsonObject }.getOrNull() ?: continue
                                val type = (obj["type"] as? JsonPrimitive)?.contentOrNull ?: currentEventType
                                when (type) {
                                    "response.output_text.delta" -> {
                                        val deltaText = (obj["delta"] as? JsonPrimitive)?.contentOrNull
                                        if (!deltaText.isNullOrEmpty()) {
                                            if (firstTokenMs == null) firstTokenMs = (nowMillis() - started).coerceAtLeast(0L)
                                            accumulated.append(deltaText)
                                            emit(AIStreamEvent.TokenDelta(deltaText))
                                        }
                                    }
                                    "response.completed" -> {
                                        val respObj = obj["response"]?.jsonObject
                                        (respObj?.get("model") as? JsonPrimitive)?.contentOrNull?.let { resolvedModel = it }
                                        (respObj?.get("status") as? JsonPrimitive)?.contentOrNull?.let { finishReason = it }
                                        val usageObj = respObj?.get("usage")?.jsonObject
                                        (usageObj?.get("input_tokens") as? JsonPrimitive)?.intOrNull?.let { promptTokens = it }
                                        (usageObj?.get("output_tokens") as? JsonPrimitive)?.intOrNull?.let { completionTokens = it }
                                        (usageObj?.get("total_tokens") as? JsonPrimitive)?.intOrNull?.let { totalTokens = it }
                                    }
                                }
                            }
                            else -> {
                                val chunk = runCatching { json.decodeFromString<OpenAiStreamChunk>(payload) }.getOrNull() ?: continue
                                chunk.model?.takeIf { it.isNotBlank() }?.let { resolvedModel = it }
                                chunk.usage?.let { u ->
                                    promptTokens = u.promptTokens ?: promptTokens
                                    completionTokens = u.completionTokens ?: completionTokens
                                    totalTokens = u.totalTokens ?: totalTokens
                                }
                                val choice = chunk.choices.firstOrNull()
                                choice?.finishReason?.let { finishReason = it }
                                val deltaText = choice?.delta?.content
                                if (!deltaText.isNullOrEmpty()) {
                                    if (firstTokenMs == null) firstTokenMs = (nowMillis() - started).coerceAtLeast(0L)
                                    accumulated.append(deltaText)
                                    emit(AIStreamEvent.TokenDelta(deltaText))
                                }
                            }
                        }
                    }
                }
            }
            val cleaned = stripThinkingTags(accumulated.toString())
            if (cleaned.isBlank()) {
                emit(AIStreamEvent.Failed(AppError.InvalidResponse("${profile.displayName} stream returned empty content")))
            } else {
                val finished = nowMillis()
                val pt = promptTokens
                val ct = completionTokens
                val computedTotal = totalTokens ?: if (pt != null && ct != null) pt + ct else null
                emit(
                    AIStreamEvent.Completed(
                        AIInferenceResponse(
                            text = cleaned,
                            providerId = profile.id,
                            modelId = resolvedModel,
                            usage = AIUsageRecord(
                                providerId = profile.id,
                                modelId = resolvedModel,
                                promptTokens = promptTokens,
                                completionTokens = completionTokens,
                                totalTokens = computedTotal,
                                createdAtMillis = finished,
                            ),
                            finishReason = finishReason,
                            latencyMillis = (finished - started).coerceAtLeast(0L),
                            timeToFirstTokenMillis = firstTokenMs,
                        ),
                    ),
                )
            }
        } catch (e: CancellationException) {
            call.cancel()
            val cause = e.cause
            if (cause is SocketTimeoutException || cause is InterruptedIOException) {
                emit(AIStreamEvent.Failed(AppError.Timeout("${profile.displayName} stream timed out")))
            } else if (cause is IOException) {
                emit(AIStreamEvent.Failed(buildNetworkError(profile, cause)))
            } else {
                throw e
            }
        } catch (e: SocketTimeoutException) {
            emit(AIStreamEvent.Failed(AppError.Timeout("${profile.displayName} stream timed out")))
        } catch (e: InterruptedIOException) {
            emit(AIStreamEvent.Failed(AppError.Timeout("${profile.displayName} stream timed out")))
        } catch (e: IOException) {
            emit(AIStreamEvent.Failed(buildNetworkError(profile, e)))
        }
    }.flowOn(Dispatchers.IO)

    suspend fun embed(
        profile: AiProviderProfile,
        apiKey: String?,
        modelId: String,
        inputs: List<String>,
        taskHint: EmbeddingTaskHint = EmbeddingTaskHint.DOCUMENT,
        dimensions: Int? = null,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): AppResult<NormalizedEmbeddings> = withContext(Dispatchers.IO) {
        if (inputs.isEmpty()) {
            return@withContext AppResult.Err(AppError.InvalidResponse("Embedding input list is empty."))
        }
        if (profile.protocol == AiProviderProtocol.ANTHROPIC_MESSAGES) {
            return@withContext AppResult.Err(
                AppError.FeatureUnavailable("${profile.displayName} (Anthropic Messages API) does not provide an embeddings endpoint."),
            )
        }
        val validatedBase = validateBaseUrl(profile)
            ?: return@withContext AppResult.Err(invalidUrlError(profile))

        when (profile.protocol) {
            AiProviderProtocol.GOOGLE_GEMINI_NATIVE -> embedGeminiNative(
                baseUrl = validatedBase,
                profile = profile,
                apiKey = apiKey,
                modelId = modelId,
                inputs = inputs,
                taskHint = taskHint,
                dimensions = dimensions,
                timeoutMs = timeoutMs,
            )
            AiProviderProtocol.OLLAMA_NATIVE -> embedOllamaNative(
                baseUrl = validatedBase,
                profile = profile,
                apiKey = apiKey,
                modelId = modelId,
                inputs = inputs,
                timeoutMs = timeoutMs,
            )
            else -> {
                val payload = OpenAiEmbeddingRequest(
                    model = modelId,
                    input = inputs,
                    dimensions = dimensions,
                )
                val reqBuilder = Request.Builder()
                    .url("$validatedBase/embeddings")
                    .post(json.encodeToString(payload).toRequestBody(JSON_MEDIA_TYPE))
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                applyAuthHeaders(reqBuilder, profile, apiKey)
                when (val raw = executeWithRetry(reqBuilder.build(), timeoutMs, profile, idempotent = false)) {
                    is AppResult.Err -> raw
                    is AppResult.Ok -> runCatching {
                        val parsed = json.decodeFromString<OpenAiEmbeddingResponse>(raw.value)
                        val sorted = parsed.data.sortedBy { it.index }
                        if (sorted.size != inputs.size) {
                            return@withContext AppResult.Err(
                                AppError.InvalidResponse("${profile.displayName} returned ${sorted.size} embeddings for ${inputs.size} inputs."),
                            )
                        }
                        val vectors = sorted.map { it.embedding.toFloatArray() }
                        val dims = vectors.firstOrNull()?.size ?: 0
                        if (dims == 0 || vectors.any { it.size != dims }) {
                            return@withContext AppResult.Err(
                                AppError.InvalidResponse("${profile.displayName} returned empty or inconsistent embedding dimensions."),
                            )
                        }
                        NormalizedEmbeddings(
                            modelId = parsed.model ?: modelId,
                            vectors = vectors,
                            dimensions = dims,
                            promptTokens = parsed.usage?.promptTokens,
                            totalTokens = parsed.usage?.totalTokens,
                        )
                    }.fold(
                        onSuccess = { AppResult.Ok(it) },
                        onFailure = { err ->
                            SafeLogger.w("$TAG: Malformed embedding response", err)
                            AppResult.Err(AppError.InvalidResponse("${profile.displayName} returned malformed embedding JSON"))
                        },
                    )
                }
            }
        }
    }

    suspend fun rerank(
        profile: AiProviderProfile,
        apiKey: String?,
        modelId: String,
        query: String,
        documentIds: List<String>,
        documentTexts: List<String>,
        topN: Int,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): AppResult<NormalizedRerank> = withContext(Dispatchers.IO) {
        if (documentIds.isEmpty()) {
            return@withContext AppResult.Ok(NormalizedRerank(modelId, emptyList()))
        }
        if (profile.protocol in setOf(
                AiProviderProtocol.ANTHROPIC_MESSAGES,
                AiProviderProtocol.GOOGLE_GEMINI_NATIVE,
                AiProviderProtocol.OPENAI_RESPONSES,
                AiProviderProtocol.OLLAMA_NATIVE,
            )
        ) {
            return@withContext AppResult.Err(
                AppError.FeatureUnavailable("${profile.displayName} does not implement a dedicated /rerank endpoint."),
            )
        }
        val validatedBase = validateBaseUrl(profile)
            ?: return@withContext AppResult.Err(invalidUrlError(profile))

        val payload = OpenAiRerankRequest(
            model = modelId,
            query = query,
            documents = documentTexts,
            topN = topN.coerceIn(1, documentIds.size),
        )
        val reqBuilder = Request.Builder()
            .url("$validatedBase/rerank")
            .post(json.encodeToString(payload).toRequestBody(JSON_MEDIA_TYPE))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
        applyAuthHeaders(reqBuilder, profile, apiKey)
        when (val raw = executeWithRetry(reqBuilder.build(), timeoutMs, profile, idempotent = false)) {
            is AppResult.Err -> raw
            is AppResult.Ok -> runCatching {
                val parsed = json.decodeFromString<OpenAiRerankResponse>(raw.value)
                val scored = parsed.results.mapNotNull { item ->
                    val id = documentIds.getOrNull(item.index) ?: return@mapNotNull null
                    RerankScoredItem(id = id, originalIndex = item.index, score = item.relevanceScore)
                }.sortedByDescending { it.score }
                NormalizedRerank(modelId = parsed.model ?: modelId, results = scored)
            }.fold(
                onSuccess = { AppResult.Ok(it) },
                onFailure = { err ->
                    SafeLogger.w("$TAG: Malformed rerank response", err)
                    AppResult.Err(AppError.InvalidResponse("${profile.displayName} returned malformed rerank JSON"))
                },
            )
        }
    }

    // ---- Protocol-specific completion helpers ----------------------------------

    private suspend fun completeOpenAi(
        profile: AiProviderProfile,
        apiKey: String?,
        modelId: String,
        systemPrompt: String?,
        userContent: String,
        maxOutputTokens: Int,
        temperature: Double?,
        imageAttachments: List<AiImageAttachment>,
        responseFormat: StructuredOutputSpec?,
        timeoutMs: Long,
    ): AppResult<NormalizedCompletion> = withContext(Dispatchers.IO) {
        val validatedBase = validateBaseUrl(profile)
            ?: return@withContext AppResult.Err(invalidUrlError(profile))

        val useCompletionTokens = usesMaxCompletionTokens(profile.baseUrl, modelId)
        val firstAttempt = executeOpenAiChat(
            baseUrl = validatedBase,
            profile = profile,
            apiKey = apiKey,
            modelId = modelId,
            systemPrompt = systemPrompt,
            userContent = userContent,
            maxOutputTokens = maxOutputTokens,
            temperature = temperature,
            imageAttachments = imageAttachments,
            responseFormat = responseFormat,
            useMaxCompletionTokens = useCompletionTokens,
            timeoutMs = timeoutMs,
        )

        if (firstAttempt is AppResult.Err) {
            val err = firstAttempt.error
            if (err is AppError.Http && err.code == 400 && !useCompletionTokens &&
                err.message.contains("max_completion_tokens", ignoreCase = true)
            ) {
                return@withContext executeOpenAiChat(
                    baseUrl = validatedBase,
                    profile = profile,
                    apiKey = apiKey,
                    modelId = modelId,
                    systemPrompt = systemPrompt,
                    userContent = userContent,
                    maxOutputTokens = maxOutputTokens,
                    temperature = temperature,
                    imageAttachments = imageAttachments,
                    responseFormat = responseFormat,
                    useMaxCompletionTokens = true,
                    timeoutMs = timeoutMs,
                )
            }
        }
        firstAttempt
    }

    private suspend fun executeOpenAiChat(
        baseUrl: String,
        profile: AiProviderProfile,
        apiKey: String?,
        modelId: String,
        systemPrompt: String?,
        userContent: String,
        maxOutputTokens: Int,
        temperature: Double?,
        imageAttachments: List<AiImageAttachment>,
        responseFormat: StructuredOutputSpec?,
        useMaxCompletionTokens: Boolean,
        timeoutMs: Long,
    ): AppResult<NormalizedCompletion> {
        val bodyJson = buildOpenAiChatJson(
            modelId = modelId,
            systemPrompt = systemPrompt,
            userContent = userContent,
            maxOutputTokens = maxOutputTokens,
            temperature = temperature,
            imageAttachments = imageAttachments,
            responseFormat = responseFormat,
            useMaxCompletionTokens = useMaxCompletionTokens,
            stream = false,
        )
        val reqBuilder = Request.Builder()
            .url("$baseUrl/chat/completions")
            .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
        applyAuthHeaders(reqBuilder, profile, apiKey)

        return when (val raw = executeWithRetry(reqBuilder.build(), timeoutMs, profile, idempotent = false)) {
            is AppResult.Err -> raw
            is AppResult.Ok -> decodeOpenAiChatResponse(profile, modelId, raw.value)
        }
    }

    private suspend fun completeOpenAiResponses(
        profile: AiProviderProfile,
        apiKey: String?,
        modelId: String,
        systemPrompt: String?,
        userContent: String,
        maxOutputTokens: Int,
        temperature: Double?,
        imageAttachments: List<AiImageAttachment>,
        responseFormat: StructuredOutputSpec?,
        timeoutMs: Long,
    ): AppResult<NormalizedCompletion> = withContext(Dispatchers.IO) {
        val validatedBase = validateBaseUrl(profile)
            ?: return@withContext AppResult.Err(invalidUrlError(profile))

        val bodyJson = buildOpenAiResponsesJson(
            modelId = modelId,
            systemPrompt = systemPrompt,
            userContent = userContent,
            maxOutputTokens = maxOutputTokens,
            temperature = temperature,
            imageAttachments = imageAttachments,
            responseFormat = responseFormat,
            stream = false,
        )
        val reqBuilder = Request.Builder()
            .url("$validatedBase/responses")
            .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
        applyAuthHeaders(reqBuilder, profile, apiKey)

        when (val raw = executeWithRetry(reqBuilder.build(), timeoutMs, profile, idempotent = false)) {
            is AppResult.Err -> raw
            is AppResult.Ok -> decodeOpenAiResponsesResponse(profile, modelId, raw.value)
        }
    }

    private suspend fun completeAnthropic(
        profile: AiProviderProfile,
        apiKey: String?,
        modelId: String,
        systemPrompt: String?,
        userContent: String,
        maxOutputTokens: Int,
        temperature: Double?,
        imageAttachments: List<AiImageAttachment>,
        timeoutMs: Long,
    ): AppResult<NormalizedCompletion> = withContext(Dispatchers.IO) {
        val validatedBase = validateBaseUrl(profile)
            ?: return@withContext AppResult.Err(invalidUrlError(profile))

        val bodyJson = buildAnthropicJson(
            modelId = modelId,
            systemPrompt = systemPrompt,
            userContent = userContent,
            maxOutputTokens = maxOutputTokens,
            temperature = temperature,
            imageAttachments = imageAttachments,
            stream = false,
        )
        val reqBuilder = Request.Builder()
            .url("$validatedBase/messages")
            .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
        applyAuthHeaders(reqBuilder, profile, apiKey)

        when (val raw = executeWithRetry(reqBuilder.build(), timeoutMs, profile, idempotent = false)) {
            is AppResult.Err -> raw
            is AppResult.Ok -> decodeAnthropicResponse(profile, modelId, raw.value)
        }
    }

    private suspend fun completeGeminiNative(
        profile: AiProviderProfile,
        apiKey: String?,
        modelId: String,
        systemPrompt: String?,
        userContent: String,
        maxOutputTokens: Int,
        temperature: Double?,
        imageAttachments: List<AiImageAttachment>,
        responseFormat: StructuredOutputSpec?,
        timeoutMs: Long,
    ): AppResult<NormalizedCompletion> = withContext(Dispatchers.IO) {
        val validatedBase = validateBaseUrl(profile)
            ?: return@withContext AppResult.Err(invalidUrlError(profile))

        val cleanModel = modelId.removePrefix("models/")
        val bodyJson = buildGeminiNativeJson(
            systemPrompt = systemPrompt,
            userContent = userContent,
            maxOutputTokens = maxOutputTokens,
            temperature = temperature,
            imageAttachments = imageAttachments,
            responseFormat = responseFormat,
        )
        val reqBuilder = Request.Builder()
            .url("$validatedBase/models/$cleanModel:generateContent")
            .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
        applyAuthHeaders(reqBuilder, profile, apiKey)

        when (val raw = executeWithRetry(reqBuilder.build(), timeoutMs, profile, idempotent = false)) {
            is AppResult.Err -> raw
            is AppResult.Ok -> decodeGeminiResponse(profile, cleanModel, raw.value)
        }
    }

    private suspend fun completeOllamaNative(
        profile: AiProviderProfile,
        apiKey: String?,
        modelId: String,
        systemPrompt: String?,
        userContent: String,
        maxOutputTokens: Int,
        temperature: Double?,
        imageAttachments: List<AiImageAttachment>,
        responseFormat: StructuredOutputSpec?,
        timeoutMs: Long,
    ): AppResult<NormalizedCompletion> = withContext(Dispatchers.IO) {
        val validatedBase = validateBaseUrl(profile)
            ?: return@withContext AppResult.Err(invalidUrlError(profile))

        val bodyJson = buildOllamaChatJson(
            modelId = modelId,
            systemPrompt = systemPrompt,
            userContent = userContent,
            maxOutputTokens = maxOutputTokens,
            temperature = temperature,
            imageAttachments = imageAttachments,
            responseFormat = responseFormat,
            stream = false,
        )
        val reqBuilder = Request.Builder()
            .url("$validatedBase/api/chat")
            .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
        applyAuthHeaders(reqBuilder, profile, apiKey)

        when (val raw = executeWithRetry(reqBuilder.build(), timeoutMs, profile, idempotent = false)) {
            is AppResult.Err -> raw
            is AppResult.Ok -> decodeOllamaResponse(profile, modelId, raw.value)
        }
    }

    private suspend fun embedGeminiNative(
        baseUrl: String,
        profile: AiProviderProfile,
        apiKey: String?,
        modelId: String,
        inputs: List<String>,
        taskHint: EmbeddingTaskHint,
        dimensions: Int?,
        timeoutMs: Long,
    ): AppResult<NormalizedEmbeddings> {
        val cleanModel = modelId.removePrefix("models/")
        val taskType = when (taskHint) {
            EmbeddingTaskHint.DOCUMENT -> "RETRIEVAL_DOCUMENT"
            EmbeddingTaskHint.QUERY -> "RETRIEVAL_QUERY"
        }
        val bodyObj = buildJsonObject {
            put(
                "requests",
                buildJsonArray {
                    inputs.forEach { text ->
                        add(buildJsonObject {
                            put("model", "models/$cleanModel")
                            put("taskType", taskType)
                            dimensions?.let { put("outputDimensionality", it) }
                            put(
                                "content",
                                buildJsonObject {
                                    put("parts", buildJsonArray { add(buildJsonObject { put("text", text) }) })
                                },
                            )
                        })
                    }
                },
            )
        }
        val reqBuilder = Request.Builder()
            .url("$baseUrl/models/$cleanModel:batchEmbedContents")
            .post(bodyObj.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
        applyAuthHeaders(reqBuilder, profile, apiKey)
        return when (val raw = executeWithRetry(reqBuilder.build(), timeoutMs, profile, idempotent = false)) {
            is AppResult.Err -> raw
            is AppResult.Ok -> runCatching {
                val parsed = json.decodeFromString<GeminiBatchEmbedContentsResponse>(raw.value)
                val vectors = parsed.embeddings.map { it.values.toFloatArray() }
                if (vectors.size != inputs.size || vectors.isEmpty()) {
                    return AppResult.Err(AppError.InvalidResponse("${profile.displayName} returned ${vectors.size} embeddings for ${inputs.size} inputs."))
                }
                val dims = vectors.first().size
                if (dims == 0 || vectors.any { it.size != dims }) {
                    return AppResult.Err(AppError.InvalidResponse("${profile.displayName} returned inconsistent embedding dimensions."))
                }
                NormalizedEmbeddings(
                    modelId = cleanModel,
                    vectors = vectors,
                    dimensions = dims,
                    promptTokens = null,
                    totalTokens = null,
                )
            }.fold(
                onSuccess = { AppResult.Ok(it) },
                onFailure = { AppResult.Err(AppError.InvalidResponse("${profile.displayName} returned malformed Gemini embedding JSON")) },
            )
        }
    }

    private suspend fun embedOllamaNative(
        baseUrl: String,
        profile: AiProviderProfile,
        apiKey: String?,
        modelId: String,
        inputs: List<String>,
        timeoutMs: Long,
    ): AppResult<NormalizedEmbeddings> {
        val bodyObj = buildJsonObject {
            put("model", modelId)
            put("input", buildJsonArray { inputs.forEach { add(JsonPrimitive(it)) } })
        }
        val reqBuilder = Request.Builder()
            .url("$baseUrl/api/embed")
            .post(bodyObj.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
        applyAuthHeaders(reqBuilder, profile, apiKey)
        return when (val raw = executeWithRetry(reqBuilder.build(), timeoutMs, profile, idempotent = false)) {
            is AppResult.Err -> raw
            is AppResult.Ok -> runCatching {
                val parsed = json.decodeFromString<OllamaEmbedResponse>(raw.value)
                val vectors = when {
                    parsed.embeddings.isNotEmpty() -> parsed.embeddings.map { it.toFloatArray() }
                    parsed.embedding != null && inputs.size == 1 -> listOf(parsed.embedding.toFloatArray())
                    else -> emptyList()
                }
                val dims = vectors.firstOrNull()?.size ?: 0
                if (vectors.size != inputs.size || dims == 0 || vectors.any { it.size != dims }) {
                    return AppResult.Err(AppError.InvalidResponse("${profile.displayName} returned invalid Ollama embeddings."))
                }
                NormalizedEmbeddings(
                    modelId = parsed.model ?: modelId,
                    vectors = vectors,
                    dimensions = dims,
                    promptTokens = null,
                    totalTokens = null,
                )
            }.fold(
                onSuccess = { AppResult.Ok(it) },
                onFailure = { AppResult.Err(AppError.InvalidResponse("${profile.displayName} returned malformed Ollama embedding JSON")) },
            )
        }
    }

    // ---- JSON payload builders & decoders -------------------------------------

    private fun buildStreamRequest(
        baseUrl: String,
        profile: AiProviderProfile,
        apiKey: String?,
        modelId: String,
        systemPrompt: String?,
        userContent: String,
        maxOutputTokens: Int,
        temperature: Double?,
        imageAttachments: List<AiImageAttachment>,
        responseFormat: StructuredOutputSpec?,
    ): Request {
        val (url, bodyJson, accept) = when (profile.protocol) {
            AiProviderProtocol.ANTHROPIC_MESSAGES -> Triple(
                "$baseUrl/messages",
                buildAnthropicJson(modelId, systemPrompt, userContent, maxOutputTokens, temperature, imageAttachments, stream = true),
                "text/event-stream, application/json",
            )
            AiProviderProtocol.OPENAI_RESPONSES -> Triple(
                "$baseUrl/responses",
                buildOpenAiResponsesJson(modelId, systemPrompt, userContent, maxOutputTokens, temperature, imageAttachments, responseFormat, stream = true),
                "text/event-stream, application/json",
            )
            AiProviderProtocol.GOOGLE_GEMINI_NATIVE -> Triple(
                "$baseUrl/models/${modelId.removePrefix("models/")}:streamGenerateContent?alt=sse",
                buildGeminiNativeJson(systemPrompt, userContent, maxOutputTokens, temperature, imageAttachments, responseFormat),
                "text/event-stream, application/json",
            )
            AiProviderProtocol.OLLAMA_NATIVE -> Triple(
                "$baseUrl/api/chat",
                buildOllamaChatJson(modelId, systemPrompt, userContent, maxOutputTokens, temperature, imageAttachments, responseFormat, stream = true),
                "application/x-ndjson, application/json",
            )
            else -> Triple(
                "$baseUrl/chat/completions",
                buildOpenAiChatJson(
                    modelId = modelId,
                    systemPrompt = systemPrompt,
                    userContent = userContent,
                    maxOutputTokens = maxOutputTokens,
                    temperature = temperature,
                    imageAttachments = imageAttachments,
                    responseFormat = responseFormat,
                    useMaxCompletionTokens = usesMaxCompletionTokens(profile.baseUrl, modelId),
                    stream = true,
                ),
                "text/event-stream, application/json",
            )
        }
        val reqBuilder = Request.Builder()
            .url(url)
            .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
            .header("Content-Type", "application/json")
            .header("Accept", accept)
        applyAuthHeaders(reqBuilder, profile, apiKey)
        return reqBuilder.build()
    }

    private fun buildOpenAiChatJson(
        modelId: String,
        systemPrompt: String?,
        userContent: String,
        maxOutputTokens: Int,
        temperature: Double?,
        imageAttachments: List<AiImageAttachment>,
        responseFormat: StructuredOutputSpec?,
        useMaxCompletionTokens: Boolean,
        stream: Boolean,
    ): String = buildJsonObject {
        put("model", modelId)
        put(
            "messages",
            buildJsonArray {
                if (!systemPrompt.isNullOrBlank()) {
                    add(buildJsonObject {
                        put("role", "system")
                        put("content", systemPrompt)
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
        if (useMaxCompletionTokens) {
            put("max_completion_tokens", maxOutputTokens)
        } else {
            put("max_tokens", maxOutputTokens)
        }
        if (!isReasoningModel(modelId)) {
            (temperature ?: 0.2).let { put("temperature", it) }
        }
        if (stream) {
            put("stream", true)
        }
        if (responseFormat?.requireJsonObject == true) {
            put("response_format", buildJsonObject { put("type", "json_object") })
        }
    }.toString()

    private fun buildOpenAiResponsesJson(
        modelId: String,
        systemPrompt: String?,
        userContent: String,
        maxOutputTokens: Int,
        temperature: Double?,
        imageAttachments: List<AiImageAttachment>,
        responseFormat: StructuredOutputSpec?,
        stream: Boolean,
    ): String = buildJsonObject {
        put("model", modelId)
        if (!systemPrompt.isNullOrBlank()) {
            put("instructions", systemPrompt)
        }
        if (imageAttachments.isEmpty()) {
            put("input", userContent)
        } else {
            put(
                "input",
                buildJsonArray {
                    add(buildJsonObject {
                        put("role", "user")
                        put(
                            "content",
                            buildJsonArray {
                                add(buildJsonObject {
                                    put("type", "input_text")
                                    put("text", userContent)
                                })
                                imageAttachments.forEach { img ->
                                    val b64 = Base64.getEncoder().encodeToString(img.bytes)
                                    add(buildJsonObject {
                                        put("type", "input_image")
                                        put("image_url", "data:${img.mimeType};base64,$b64")
                                    })
                                }
                            },
                        )
                    })
                },
            )
        }
        put("max_output_tokens", maxOutputTokens)
        if (!isReasoningModel(modelId) && temperature != null) {
            put("temperature", temperature)
        }
        if (stream) {
            put("stream", true)
        }
        if (responseFormat?.requireJsonObject == true) {
            put("text", buildJsonObject { put("format", buildJsonObject { put("type", "json_object") }) })
        }
    }.toString()

    private fun buildAnthropicJson(
        modelId: String,
        systemPrompt: String?,
        userContent: String,
        maxOutputTokens: Int,
        temperature: Double?,
        imageAttachments: List<AiImageAttachment>,
        stream: Boolean,
    ): String = buildJsonObject {
        put("model", modelId)
        put("max_tokens", maxOutputTokens)
        if (!systemPrompt.isNullOrBlank()) {
            put("system", systemPrompt)
        }
        temperature?.let { put("temperature", it) }
        if (stream) {
            put("stream", true)
        }
        put(
            "messages",
            buildJsonArray {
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
                                imageAttachments.forEach { img ->
                                    val b64 = Base64.getEncoder().encodeToString(img.bytes)
                                    add(buildJsonObject {
                                        put("type", "image")
                                        put("source", buildJsonObject {
                                            put("type", "base64")
                                            put("media_type", img.mimeType)
                                            put("data", b64)
                                        })
                                    })
                                }
                                add(buildJsonObject {
                                    put("type", "text")
                                    put("text", userContent)
                                })
                            },
                        )
                    })
                }
            },
        )
    }.toString()

    private fun buildGeminiNativeJson(
        systemPrompt: String?,
        userContent: String,
        maxOutputTokens: Int,
        temperature: Double?,
        imageAttachments: List<AiImageAttachment>,
        responseFormat: StructuredOutputSpec?,
    ): String = buildJsonObject {
        if (!systemPrompt.isNullOrBlank()) {
            put(
                "systemInstruction",
                buildJsonObject {
                    put("parts", buildJsonArray { add(buildJsonObject { put("text", systemPrompt) }) })
                },
            )
        }
        put(
            "contents",
            buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put(
                        "parts",
                        buildJsonArray {
                            add(buildJsonObject { put("text", userContent) })
                            imageAttachments.forEach { img ->
                                val b64 = Base64.getEncoder().encodeToString(img.bytes)
                                add(buildJsonObject {
                                    put("inlineData", buildJsonObject {
                                        put("mimeType", img.mimeType)
                                        put("data", b64)
                                    })
                                })
                            }
                        },
                    )
                })
            },
        )
        put(
            "generationConfig",
            buildJsonObject {
                put("maxOutputTokens", maxOutputTokens)
                temperature?.let { put("temperature", it) }
                if (responseFormat?.requireJsonObject == true) {
                    put("responseMimeType", "application/json")
                }
            },
        )
    }.toString()

    private fun buildOllamaChatJson(
        modelId: String,
        systemPrompt: String?,
        userContent: String,
        maxOutputTokens: Int,
        temperature: Double?,
        imageAttachments: List<AiImageAttachment>,
        responseFormat: StructuredOutputSpec?,
        stream: Boolean,
    ): String = buildJsonObject {
        put("model", modelId)
        put("stream", stream)
        if (responseFormat?.requireJsonObject == true) {
            put("format", "json")
        }
        put(
            "messages",
            buildJsonArray {
                if (!systemPrompt.isNullOrBlank()) {
                    add(buildJsonObject {
                        put("role", "system")
                        put("content", systemPrompt)
                    })
                }
                add(buildJsonObject {
                    put("role", "user")
                    put("content", userContent)
                    if (imageAttachments.isNotEmpty()) {
                        put(
                            "images",
                            buildJsonArray {
                                imageAttachments.forEach { img ->
                                    add(JsonPrimitive(Base64.getEncoder().encodeToString(img.bytes)))
                                }
                            },
                        )
                    }
                })
            },
        )
        put(
            "options",
            buildJsonObject {
                put("num_predict", maxOutputTokens)
                temperature?.let { put("temperature", it) }
            },
        )
    }.toString()

    private fun decodeNonStreamResponse(
        profile: AiProviderProfile,
        modelId: String,
        rawBody: String,
    ): AppResult<NormalizedCompletion> = when (profile.protocol) {
        AiProviderProtocol.ANTHROPIC_MESSAGES -> decodeAnthropicResponse(profile, modelId, rawBody)
        AiProviderProtocol.OPENAI_RESPONSES -> decodeOpenAiResponsesResponse(profile, modelId, rawBody)
        AiProviderProtocol.GOOGLE_GEMINI_NATIVE -> decodeGeminiResponse(profile, modelId, rawBody)
        AiProviderProtocol.OLLAMA_NATIVE -> decodeOllamaResponse(profile, modelId, rawBody)
        else -> decodeOpenAiChatResponse(profile, modelId, rawBody)
    }

    private fun decodeOpenAiChatResponse(
        profile: AiProviderProfile,
        modelId: String,
        rawBody: String,
    ): AppResult<NormalizedCompletion> = runCatching {
        val parsed = json.decodeFromString<OpenAiChatResponse>(rawBody)
        val firstChoice = parsed.choices.firstOrNull()
        val rawText = extractOpenAiTextContent(firstChoice?.message?.content)
        val cleanedText = stripThinkingTags(rawText)
        val hadReasoningOnly = cleanedText.isBlank() && (
            !firstChoice?.message?.reasoningContent.isNullOrBlank() ||
                !firstChoice?.message?.reasoning.isNullOrBlank() ||
                rawText.contains("<think>", ignoreCase = true)
            )
        if (hadReasoningOnly) {
            return AppResult.Err(
                AppError.InvalidResponse(
                    "${profile.displayName} exhausted output tokens while reasoning (${firstChoice?.finishReason ?: "length"}). Increase Max output tokens or choose a non-reasoning model.",
                ),
            )
        }
        NormalizedCompletion(
            text = cleanedText,
            modelId = parsed.model ?: modelId,
            finishReason = firstChoice?.finishReason,
            promptTokens = parsed.usage?.promptTokens,
            completionTokens = parsed.usage?.completionTokens,
            totalTokens = parsed.usage?.totalTokens,
        )
    }.fold(
        onSuccess = { completion ->
            if (completion.text.isBlank()) {
                AppResult.Err(AppError.InvalidResponse("${profile.displayName} returned an empty message"))
            } else {
                AppResult.Ok(completion)
            }
        },
        onFailure = { err ->
            SafeLogger.w("$TAG: Malformed chat response from ${profile.id}", err)
            AppResult.Err(AppError.InvalidResponse("${profile.displayName} returned malformed response JSON"))
        },
    )

    private fun decodeOpenAiResponsesResponse(
        profile: AiProviderProfile,
        modelId: String,
        rawBody: String,
    ): AppResult<NormalizedCompletion> = runCatching {
        val parsed = json.decodeFromString<OpenAiResponsesApiResponse>(rawBody)
        val rawText = parsed.outputText?.takeIf { it.isNotBlank() } ?: parsed.output
            .flatMap { it.content }
            .filter { it.type == null || it.type == "output_text" || it.type == "text" }
            .mapNotNull { it.text }
            .joinToString("\n")
        val cleanedText = stripThinkingTags(rawText)
        NormalizedCompletion(
            text = cleanedText,
            modelId = parsed.model ?: modelId,
            finishReason = parsed.status,
            promptTokens = parsed.usage?.inputTokens,
            completionTokens = parsed.usage?.outputTokens,
            totalTokens = parsed.usage?.totalTokens,
        )
    }.fold(
        onSuccess = { completion ->
            if (completion.text.isBlank()) {
                AppResult.Err(AppError.InvalidResponse("${profile.displayName} returned empty response output"))
            } else {
                AppResult.Ok(completion)
            }
        },
        onFailure = { err ->
            SafeLogger.w("$TAG: Malformed Responses API payload", err)
            AppResult.Err(AppError.InvalidResponse("${profile.displayName} returned malformed Responses JSON"))
        },
    )

    private fun decodeAnthropicResponse(
        profile: AiProviderProfile,
        modelId: String,
        rawBody: String,
    ): AppResult<NormalizedCompletion> = runCatching {
        val parsed = json.decodeFromString<AnthropicMessagesResponse>(rawBody)
        val text = parsed.content
            .filter { it.type == null || it.type == "text" }
            .mapNotNull { it.text }
            .joinToString("\n")
        val inputTokens = parsed.usage?.inputTokens
        val outputTokens = parsed.usage?.outputTokens
        val totalTokens = if (inputTokens != null && outputTokens != null) inputTokens + outputTokens else null
        NormalizedCompletion(
            text = stripThinkingTags(text),
            modelId = parsed.model ?: modelId,
            finishReason = parsed.stopReason,
            promptTokens = inputTokens,
            completionTokens = outputTokens,
            totalTokens = totalTokens,
        )
    }.fold(
        onSuccess = { completion ->
            if (completion.text.isBlank()) {
                AppResult.Err(AppError.InvalidResponse("${profile.displayName} returned empty content"))
            } else {
                AppResult.Ok(completion)
            }
        },
        onFailure = { err ->
            SafeLogger.w("$TAG: Malformed Anthropic response", err)
            AppResult.Err(AppError.InvalidResponse("${profile.displayName} returned malformed response JSON"))
        },
    )

    private fun decodeGeminiResponse(
        profile: AiProviderProfile,
        modelId: String,
        rawBody: String,
    ): AppResult<NormalizedCompletion> = runCatching {
        val parsed = json.decodeFromString<GeminiGenerateContentResponse>(rawBody)
        val first = parsed.candidates.firstOrNull()
        val text = first?.content?.parts?.mapNotNull { it.text }?.joinToString("\n").orEmpty()
        NormalizedCompletion(
            text = stripThinkingTags(text),
            modelId = parsed.modelVersion ?: modelId,
            finishReason = first?.finishReason,
            promptTokens = parsed.usageMetadata?.promptTokenCount,
            completionTokens = parsed.usageMetadata?.candidatesTokenCount,
            totalTokens = parsed.usageMetadata?.totalTokenCount,
        )
    }.fold(
        onSuccess = { completion ->
            if (completion.text.isBlank()) {
                AppResult.Err(AppError.InvalidResponse("${profile.displayName} returned empty Gemini content"))
            } else {
                AppResult.Ok(completion)
            }
        },
        onFailure = { err ->
            SafeLogger.w("$TAG: Malformed Gemini response", err)
            AppResult.Err(AppError.InvalidResponse("${profile.displayName} returned malformed Gemini JSON"))
        },
    )

    private fun decodeOllamaResponse(
        profile: AiProviderProfile,
        modelId: String,
        rawBody: String,
    ): AppResult<NormalizedCompletion> = runCatching {
        val parsed = json.decodeFromString<OllamaChatResponse>(rawBody)
        val inputTokens = parsed.promptEvalCount
        val outputTokens = parsed.evalCount
        val totalTokens = if (inputTokens != null && outputTokens != null) inputTokens + outputTokens else null
        NormalizedCompletion(
            text = stripThinkingTags(parsed.message?.content.orEmpty()),
            modelId = parsed.model ?: modelId,
            finishReason = parsed.doneReason ?: if (parsed.done) "stop" else null,
            promptTokens = inputTokens,
            completionTokens = outputTokens,
            totalTokens = totalTokens,
        )
    }.fold(
        onSuccess = { completion ->
            if (completion.text.isBlank()) {
                AppResult.Err(AppError.InvalidResponse("${profile.displayName} returned empty Ollama response"))
            } else {
                AppResult.Ok(completion)
            }
        },
        onFailure = { err ->
            SafeLogger.w("$TAG: Malformed Ollama response", err)
            AppResult.Err(AppError.InvalidResponse("${profile.displayName} returned malformed Ollama JSON"))
        },
    )

    // ---- Auth, Execution, Cancellation & Bounded Retry ------------------------

    private fun applyAuthHeaders(
        builder: Request.Builder,
        profile: AiProviderProfile,
        apiKey: String?,
    ) {
        val cleanKey = apiKey?.trim().orEmpty()
        when (profile.authScheme) {
            AiAuthScheme.BEARER -> if (cleanKey.isNotEmpty()) {
                builder.header("Authorization", "Bearer $cleanKey")
            }
            AiAuthScheme.X_API_KEY -> if (cleanKey.isNotEmpty()) {
                builder.header("x-api-key", cleanKey)
            }
            AiAuthScheme.X_GOOG_API_KEY -> if (cleanKey.isNotEmpty()) {
                builder.header("x-goog-api-key", cleanKey)
            }
            AiAuthScheme.NONE -> Unit
        }
        if (profile.protocol == AiProviderProtocol.ANTHROPIC_MESSAGES) {
            builder.header("anthropic-version", ANTHROPIC_API_VERSION)
        }
    }

    private suspend fun executeWithRetry(
        request: Request,
        timeoutMs: Long,
        profile: AiProviderProfile,
        idempotent: Boolean,
        allowCustom403AsHttp: Boolean = false,
    ): AppResult<String> {
        val maxRetries = if (idempotent) GET_MAX_RETRIES else POST_MAX_RETRIES
        var attempt = 0
        var backoffMs = INITIAL_BACKOFF_MS
        while (true) {
            currentCoroutineContext().ensureActive()
            when (val res = executeOnce(request, timeoutMs, profile, allowCustom403AsHttp)) {
                is AppResult.Ok -> return res
                is AppResult.Err -> {
                    val err = res.error
                    val retryDelay = when (err) {
                        is AppError.RateLimited -> {
                            val retryAfter = err.retryAfterMillis
                            val limit = if (idempotent) MAX_GET_RETRY_AFTER_MS else MAX_POST_RETRY_AFTER_MS
                            if (retryAfter != null && retryAfter <= limit) retryAfter else null
                        }
                        is AppError.Http -> if (err.code == 503) {
                            val retryAfter = err.retryAfterMillis
                            val limit = if (idempotent) MAX_GET_RETRY_AFTER_MS else MAX_POST_RETRY_AFTER_MS
                            if (retryAfter == null || retryAfter <= limit) (retryAfter ?: backoffMs) else null
                        } else {
                            null
                        }
                        is AppError.Network -> if (idempotent) backoffMs else null
                        else -> null
                    }
                    if (retryDelay != null && attempt < maxRetries) {
                        attempt++
                        delay(retryDelay)
                        backoffMs = (backoffMs * 2).coerceAtMost(MAX_BACKOFF_MS)
                        continue
                    }
                    return res
                }
            }
        }
    }

    private suspend fun executeOnce(
        request: Request,
        timeoutMs: Long,
        profile: AiProviderProfile,
        allowCustom403AsHttp: Boolean,
    ): AppResult<String> {
        val boundedMs = timeoutMs.coerceIn(5_000L, 300_000L)
        val client = if (boundedMs == DEFAULT_TIMEOUT_MS) {
            baseClient
        } else {
            baseClient.newBuilder()
                .connectTimeout(minOf(15_000L, boundedMs), TimeUnit.MILLISECONDS)
                .readTimeout(boundedMs, TimeUnit.MILLISECONDS)
                .callTimeout(boundedMs, TimeUnit.MILLISECONDS)
                .build()
        }

        val call = client.newCall(request)
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    val error = when (e) {
                        is SocketTimeoutException -> AppError.Timeout("${profile.displayName} request timed out (${boundedMs / 1000}s)")
                        is InterruptedIOException -> AppError.Timeout("${profile.displayName} request timed out")
                        else -> buildNetworkError(profile, e)
                    }
                    continuation.resume(AppResult.Err(error))
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        response.use { res ->
                            val rawBody = res.body.string()
                            if (res.isSuccessful) {
                                continuation.resume(AppResult.Ok(rawBody))
                            } else if (res.code in 300..399) {
                                continuation.resume(
                                    AppResult.Err(
                                        AppError.Security(
                                            "${profile.displayName} attempted an HTTP ${res.code} redirect. Redirects are blocked to protect API credentials.",
                                        ),
                                    ),
                                )
                            } else {
                                continuation.resume(
                                    AppResult.Err(
                                        mapHttpError(
                                            code = res.code,
                                            body = rawBody,
                                            retryAfterHeader = res.header("Retry-After"),
                                            providerName = profile.displayName,
                                            allowCustom403AsHttp = allowCustom403AsHttp,
                                        ),
                                    ),
                                )
                            }
                        }
                    } catch (e: Exception) {
                        SafeLogger.w("$TAG: Unexpected HTTP response error for ${profile.displayName}", e)
                        continuation.resume(
                            AppResult.Err(AppError.Unknown("Unexpected error contacting ${profile.displayName}", e)),
                        )
                    }
                }
            })
        }
    }

    private fun buildNetworkError(profile: AiProviderProfile, e: IOException): AppError.Network {
        val diagnostic = AiProviderPresets.diagnoseEndpoint(profile.baseUrl, profile.allowCleartextLan || profile.isLocalNetwork)
        val hint = when (diagnostic) {
            EndpointDiagnostic.LOOPBACK_WARNING_ON_ANDROID ->
                " Note: on Android tablets, localhost/127.0.0.1 points to the tablet itself — use your PC/Mac's LAN IP (e.g. http://192.168.x.x:11434) with LAN HTTP enabled or an HTTPS tunnel."
            EndpointDiagnostic.PRIVATE_LAN_HTTP_ALLOWED ->
                " Verify that the local server is bound to 0.0.0.0, reachable on the same Wi-Fi network, and allowed through the host firewall."
            else -> ""
        }
        return AppError.Network("Network error contacting ${profile.displayName}: ${e.message ?: "connection failed"}$hint", e)
    }

    private fun mapHttpError(
        code: Int,
        body: String,
        retryAfterHeader: String?,
        providerName: String,
        allowCustom403AsHttp: Boolean = false,
    ): AppError {
        val extractedMessage = parseErrorMessage(body)
            ?: "HTTP $code from $providerName"
        val retryAfterMillis = retryAfterHeader?.trim()?.toLongOrNull()?.times(1000L)
        return when (code) {
            401 -> AppError.Authentication(extractedMessage)
            403 -> if (allowCustom403AsHttp) AppError.Http(403, extractedMessage) else AppError.Authentication(extractedMessage)
            402 -> AppError.QuotaExceeded(extractedMessage)
            408, 504 -> AppError.Timeout(extractedMessage)
            429 -> {
                val lower = extractedMessage.lowercase()
                if ("insufficient_quota" in lower || "credit balance" in lower || "quota" in lower || "billing" in lower) {
                    AppError.QuotaExceeded(extractedMessage)
                } else {
                    AppError.RateLimited(retryAfterMillis)
                }
            }
            else -> AppError.Http(code, extractedMessage, retryAfterMillis = retryAfterMillis)
        }
    }

    private fun parseErrorMessage(body: String): String? {
        if (body.isBlank()) return null
        val openAiMsg = runCatching {
            val env = json.decodeFromString<OpenAiErrorEnvelope>(body)
            env.error?.message ?: env.message
        }.getOrNull()?.takeIf { it.isNotBlank() }
        if (openAiMsg != null) return openAiMsg

        val anthropicMsg = runCatching {
            json.decodeFromString<AnthropicErrorEnvelope>(body).error?.message
        }.getOrNull()?.takeIf { it.isNotBlank() }
        if (anthropicMsg != null) return anthropicMsg

        val ollamaMsg = runCatching {
            (json.parseToJsonElement(body).jsonObject["error"] as? JsonPrimitive)?.contentOrNull
        }.getOrNull()?.takeIf { it.isNotBlank() }
        if (ollamaMsg != null) return ollamaMsg

        return body.trim().take(240).ifBlank { null }
    }

    companion object {
        private const val TAG = "OpenAiCompatHttp"
        private const val DEFAULT_TIMEOUT_MS = 60_000L
        private const val ANTHROPIC_API_VERSION = "2023-06-01"
        private const val GET_MAX_RETRIES = 2
        private const val POST_MAX_RETRIES = 1
        private const val INITIAL_BACKOFF_MS = 400L
        private const val MAX_BACKOFF_MS = 4_000L
        private const val MAX_GET_RETRY_AFTER_MS = 5_000L
        private const val MAX_POST_RETRY_AFTER_MS = 2_000L
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val THINK_BLOCK_REGEX = Regex("(?is)<think>.*?</think>\\s*")
        private val UNCLOSED_THINK_REGEX = Regex("(?is)<think>.*$")

        fun validateBaseUrl(rawUrl: String, allowPrivateLanHttp: Boolean = false): String? =
            AiProviderPresets.validateEndpointUrl(rawUrl, allowPrivateLanHttp)

        fun validateBaseUrl(profile: AiProviderProfile): String? =
            AiProviderPresets.validateEndpointUrl(
                rawUrl = profile.baseUrl,
                allowPrivateLanHttp = profile.allowCleartextLan || profile.isLocalNetwork,
            )

        private fun invalidUrlError(profile: AiProviderProfile): AppError {
            val diag = AiProviderPresets.diagnoseEndpoint(profile.baseUrl, profile.allowCleartextLan || profile.isLocalNetwork)
            val detail = when (diag) {
                EndpointDiagnostic.PRIVATE_LAN_HTTP_REQUIRES_OPT_IN ->
                    "Cleartext HTTP to private LAN host '${profile.baseUrl}' requires explicit LAN HTTP opt-in in provider settings."
                else ->
                    "Invalid or insecure Base URL: '${profile.baseUrl}'. Remote servers must start with https:// (http:// is only allowed for localhost or explicitly approved private LAN hosts)."
            }
            return AppError.FeatureUnavailable(detail)
        }

        private fun isReasoningModel(modelId: String): Boolean {
            val id = modelId.lowercase().substringAfterLast('/')
            return id.startsWith("o1") || id.startsWith("o3") || id.startsWith("o4") || id.startsWith("gpt-5")
        }

        private fun usesMaxCompletionTokens(baseUrl: String, modelId: String): Boolean =
            "api.openai.com" in baseUrl.lowercase() && isReasoningModel(modelId)

        internal fun stripThinkingTags(raw: String): String =
            raw.replace(THINK_BLOCK_REGEX, "").replace(UNCLOSED_THINK_REGEX, "").trim()
    }
}
