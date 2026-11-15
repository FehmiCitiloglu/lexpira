package com.lexpira.core.ai.provider.evren

import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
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
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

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

    fun encodeTermsAccept(version: Int): String =
        json.encodeToString(EvrenTermsAcceptRequest.serializer(), EvrenTermsAcceptRequest(version))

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
        val call = client.newBuilder()
            .callTimeout(timeoutMillis.coerceIn(1_000L, 120_000L), TimeUnit.MILLISECONDS)
            .build()
            .newCall(request)
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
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
                        val body = it.body?.string().orEmpty()
                        val headers = HashMap<String, String>()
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