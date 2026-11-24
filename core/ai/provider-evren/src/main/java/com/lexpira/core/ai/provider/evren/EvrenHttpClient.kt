package com.lexpira.core.ai.provider.evren

import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.TreeMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Thin, well-behaved HTTP executor for the EVREN gateway:
 * - single documented auth scheme per request ([EvrenConfig.HEADER_API_KEY]) — never
 *   probe alternative schemes with real credentials,
 * - typed error mapping onto [AppError] using documented `error.code` tokens (never
 *   message text, which is Turkish and unstable),
 * - bounded exponential backoff with hard retry caps (idempotent GETs only; inference
 *   POSTs retry at most once, only for short 429 windows) — no retry storms,
 * - coroutine-cancellation maps to OkHttp call cancellation,
 * - Retry-After honored where present.
 */
@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
class EvrenHttpClient(
    private val baseUrl: String = EvrenConfig.DEFAULT_BASE_URL,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(65, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build(),
    private val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
        explicitNulls = false
    },
) {

    data class HttpResult(
        val code: Int,
        val body: String,
        val headers: Map<String, String>,
    )

    sealed interface SseEvent {
        data class Data(val payload: String) : SseEvent
        data class NonStreamJson(val result: HttpResult) : SseEvent
        data object Done : SseEvent
        data class Error(val error: AppError) : SseEvent
    }

    suspend fun get(
        path: String,
        apiKey: String,
        timeoutMillis: Long,
        maxRetries: Int = GET_MAX_RETRIES,
    ): AppResult<HttpResult> {
        val request = Request.Builder()
            .url(baseUrl.trimEnd('/') + path)
            .header(EvrenConfig.HEADER_API_KEY, apiKey)
            .get()
            .build()
        return executeWithRetry(request, timeoutMillis, maxRetries, idempotent = true)
    }

    suspend fun postJson(
        path: String,
        apiKey: String,
        bodyJson: String,
        timeoutMillis: Long,
        maxRetries: Int = POST_MAX_RETRIES,
    ): AppResult<HttpResult> {
        val request = Request.Builder()
            .url(baseUrl.trimEnd('/') + path)
            .header(EvrenConfig.HEADER_API_KEY, apiKey)
            .header("Content-Type", "application/json")
            .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        return executeWithRetry(request, timeoutMillis, maxRetries, idempotent = false)
    }

    fun <T> decode(body: String, deserializer: kotlinx.serialization.KSerializer<T>): AppResult<T> = try {
        AppResult.Ok(json.decodeFromString(deserializer, body))
    } catch (e: Exception) {
        AppResult.Err(AppError.InvalidResponse("Malformed response: ${e.message}"))
    }

    fun encodeChatRequest(request: EvrenChatRequest): String =
        json.encodeToString(EvrenChatRequest.serializer(), request)

    fun encodeEmbeddingRequest(request: EvrenEmbeddingRequest): String =
        json.encodeToString(EvrenEmbeddingRequest.serializer(), request)

    fun encodeRerankRequest(request: EvrenRerankRequest): String =
        json.encodeToString(EvrenRerankRequest.serializer(), request)

    fun encodeTermsAccept(version: Int): String =
        json.encodeToString(EvrenTermsAcceptRequest.serializer(), EvrenTermsAcceptRequest(version))

    fun postSseStream(
        path: String,
        apiKey: String,
        bodyJson: String,
        timeoutMillis: Long,
    ): Flow<SseEvent> = flow {
        val request = Request.Builder()
            .url(baseUrl.trimEnd('/') + path)
            .header(EvrenConfig.HEADER_API_KEY, apiKey)
            .header("Content-Type", "application/json")
            .header("Accept", "text/event-stream, application/json")
            .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        val readTimeoutMs = timeoutMillis.coerceIn(30_000L, 180_000L)
        val call = client.newBuilder()
            .connectTimeout(20_000L, TimeUnit.MILLISECONDS)
            .readTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
            // Never kill an active SSE stream with a short total wall-clock callTimeout;
            // readTimeout guards stalled streams and coroutine cancellation calls call.cancel().
            .callTimeout(0L, TimeUnit.MILLISECONDS)
            .build()
            .newCall(request)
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
                val headers = TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER)
                for (name in res.headers.names()) {
                    headers[name] = res.header(name).orEmpty()
                }
                if (!res.isSuccessful) {
                    val body = res.body?.string().orEmpty()
                    emit(SseEvent.Error(mapError(HttpResult(res.code, body, headers))))
                    return@flow
                }
                val contentType = res.header("Content-Type").orEmpty().lowercase()
                if ("text/event-stream" !in contentType) {
                    val body = res.body?.string().orEmpty()
                    emit(SseEvent.NonStreamJson(HttpResult(res.code, body, headers)))
                    return@flow
                }
                val source = res.body?.source()
                if (source == null) {
                    emit(SseEvent.Error(AppError.InvalidResponse("Empty EVREN SSE stream")))
                    return@flow
                }
                while (!source.exhausted()) {
                    currentCoroutineContext().ensureActive()
                    val line = source.readUtf8Line() ?: break
                    val trimmed = line.trim()
                    if (trimmed.isEmpty() || trimmed.startsWith(":")) continue
                    if (trimmed.startsWith("data:")) {
                        val payload = trimmed.removePrefix("data:").trim()
                        if (payload == "[DONE]") {
                            emit(SseEvent.Done)
                            return@flow
                        }
                        if (payload.isNotEmpty()) {
                            emit(SseEvent.Data(payload))
                        }
                    }
                }
                emit(SseEvent.Done)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            call.cancel()
            val cause = e.cause
            if (cause is java.io.InterruptedIOException) {
                emit(SseEvent.Error(AppError.Timeout()))
            } else if (cause is IOException) {
                emit(SseEvent.Error(AppError.Network("Network error: ${cause.message}", cause)))
            } else {
                throw e
            }
        } catch (e: java.io.InterruptedIOException) {
            emit(SseEvent.Error(AppError.Timeout()))
        } catch (e: IOException) {
            emit(SseEvent.Error(AppError.Network("Network error: ${e.message}", e)))
        }
    }.flowOn(Dispatchers.IO)

    /** Maps a completed HTTP response (non-2xx) onto the typed error taxonomy. */
    fun mapError(result: HttpResult): AppError {
        val parsed = runCatching {
            json.decodeFromString(EvrenErrorBody.serializer(), result.body)
        }.getOrNull()
        val errorObj = parsed?.error
        val code = errorObj?.code
        val baseMessage = errorObj?.message?.takeIf { it.isNotBlank() } ?: "HTTP ${result.code}"
        val evren = errorObj?.evren
        val hintParts = buildList {
            evren?.alternativeModel?.takeIf { it.isNotBlank() }?.let { add("Alternative: $it") }
            if (evren?.suggestedModels?.isNotEmpty() == true) {
                add("Suggested: ${evren.suggestedModels.take(3).joinToString(", ")}")
            }
            evren?.concurrencyLimit?.let { add("Concurrency: $it") }
            evren?.resetsAt?.takeIf { it.isNotBlank() }?.let { add("Resets at: $it") }
        }
        val message = if (hintParts.isEmpty()) baseMessage else "$baseMessage (${hintParts.joinToString(" · ")})"
        val retryAfter = parseRetryAfter(result.headers[EvrenConfig.HEADER_RETRY_AFTER])

        return when {
            result.code == 401 -> AppError.Authentication(message)
            result.code == 403 && code == EvrenErrorCodes.TERMS_NOT_ACCEPTED ->
                AppError.TermsNotAccepted(message)
            result.code == 429 && code == EvrenErrorCodes.DAILY_TOKEN_LIMIT_EXCEEDED ->
                AppError.QuotaExceeded(message)
            result.code == 429 ->
                AppError.RateLimited(retryAfterMillis = retryAfter)
            result.code == 503 && code == EvrenErrorCodes.MODEL_CAPACITY_EXHAUSTED ->
                AppError.Http(503, message, retryAfterMillis = retryAfter)
            code == EvrenErrorCodes.CONCURRENCY_LIMIT_EXCEEDED ||
                code == EvrenErrorCodes.FAIR_SHARE_LIMIT_EXCEEDED ->
                AppError.RateLimited(retryAfterMillis = retryAfter)
            code == EvrenErrorCodes.ENDPOINT_MISMATCH ->
                AppError.InvalidResponse(message)
            else -> AppError.Http(result.code, message, retryAfterMillis = retryAfter)
        }
    }

    private suspend fun executeWithRetry(
        request: Request,
        timeoutMillis: Long,
        maxRetries: Int,
        idempotent: Boolean,
    ): AppResult<HttpResult> {
        var attempt = 0
        var backoffMillis = INITIAL_BACKOFF_MILLIS
        while (true) {
            when (val outcome = executeOnce(request, timeoutMillis)) {
                is AppResult.Ok -> {
                    val result = outcome.value
                    if (result.code in 200..299) return AppResult.Ok(result)

                    val retryAfter = parseRetryAfter(result.headers[EvrenConfig.HEADER_RETRY_AFTER])
                    // Idempotent GETs retry on 429/503; inference POSTs only ever retry
                    // once on a short 429 window — never a retry storm.
                    val retryable = if (idempotent) {
                        result.code in RETRYABLE_STATUS
                    } else {
                        ((result.code == 429 &&
                            retryAfter != null &&
                            retryAfter <= SHORT_RETRY_AFTER_MILLIS) ||
                            (result.code == 503 &&
                                (retryAfter == null || retryAfter <= SHORT_RETRY_AFTER_MILLIS))) &&
                            maxRetries >= POST_MAX_RETRIES
                    }
                    val canRetry = attempt < maxRetries &&
                        retryable &&
                        (retryAfter == null || retryAfter <= MAX_RETRY_AFTER_MILLIS)
                    if (canRetry) {
                        attempt++
                        kotlinx.coroutines.delay(retryAfter ?: backoffMillis)
                        backoffMillis = (backoffMillis * 2).coerceAtMost(MAX_BACKOFF_MILLIS)
                        continue
                    }
                    return AppResult.Err(mapError(result))
                }
                is AppResult.Err -> {
                    val retriable = idempotent &&
                        attempt < maxRetries &&
                        outcome.error is AppError.Network
                    if (retriable) {
                        attempt++
                        kotlinx.coroutines.delay(backoffMillis)
                        backoffMillis = (backoffMillis * 2).coerceAtMost(MAX_BACKOFF_MILLIS)
                        continue
                    }
                    return outcome
                }
            }
        }
    }

    private suspend fun executeOnce(request: Request, timeoutMillis: Long): AppResult<HttpResult> {
        val bounded = timeoutMillis.coerceIn(1_000L, 120_000L)
        val call = client.newBuilder()
            .readTimeout(bounded, TimeUnit.MILLISECONDS)
            .callTimeout(bounded, TimeUnit.MILLISECONDS)
            .build()
            .newCall(request)
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (!continuation.isActive) return
                    val error = when (e) {
                        // Covers SocketTimeoutException and OkHttp call-timeout
                        // (plain InterruptedIOException: "timeout").
                        is java.io.InterruptedIOException -> AppError.Timeout()
                        else -> AppError.Network("Network error: ${e.message}", e)
                    }
                    continuation.resume(AppResult.Err(error))
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use {
                        if (!continuation.isActive) return
                        val body = it.body?.string().orEmpty()
                        val headers = TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER)
                        for (name in it.headers.names()) {
                            headers[name] = it.header(name).orEmpty()
                        }
                        continuation.resume(
                            AppResult.Ok(HttpResult(code = it.code, body = body, headers = headers))
                        )
                    }
                }
            })
        }
    }

    private fun parseRetryAfter(value: String?): Long? {
        if (value.isNullOrBlank()) return null
        val seconds = value.trim().toLongOrNull() ?: return null
        return (seconds * 1000).coerceIn(0L, 60_000L)
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private const val INITIAL_BACKOFF_MILLIS = 500L
        private const val MAX_BACKOFF_MILLIS = 8_000L
        private const val MAX_RETRY_AFTER_MILLIS = 5_000L
        private const val SHORT_RETRY_AFTER_MILLIS = 2_000L
        const val GET_MAX_RETRIES = 2
        const val POST_MAX_RETRIES = 1
        private val RETRYABLE_STATUS = setOf(429, 503)
    }
}