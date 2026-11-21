package com.lexpira.core.ai.provider.openai

import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.SafeLogger
import com.lexpira.core.common.preferences.AiAuthScheme
import com.lexpira.core.common.preferences.AiProviderPresets
import com.lexpira.core.common.preferences.AiProviderProfile
import com.lexpira.core.common.preferences.AiProviderProtocol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

data class NormalizedCompletion(
    val text: String,
    val modelId: String,
    val finishReason: String?,
    val promptTokens: Int?,
    val completionTokens: Int?,
    val totalTokens: Int?,
)

@Singleton
class OpenAiCompatibleHttpClient @Inject constructor() {

    private val baseClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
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
        val validatedBase = validateBaseUrl(profile.baseUrl)
            ?: return@withContext AppResult.Err(invalidUrlError(profile.baseUrl))

        val reqBuilder = Request.Builder()
            .url("$validatedBase/models")
            .get()
            .header("Accept", "application/json")
        applyAuthHeaders(reqBuilder, profile, apiKey)

        when (val raw = execute(reqBuilder.build(), timeoutMs, profile.displayName)) {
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

    suspend fun complete(
        profile: AiProviderProfile,
        apiKey: String?,
        modelId: String,
        systemPrompt: String,
        userContent: String,
        maxOutputTokens: Int,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): AppResult<NormalizedCompletion> = when (profile.protocol) {
        AiProviderProtocol.ANTHROPIC_MESSAGES -> completeAnthropic(
            profile = profile,
            apiKey = apiKey,
            modelId = modelId,
            systemPrompt = systemPrompt,
            userContent = userContent,
            maxOutputTokens = maxOutputTokens,
            timeoutMs = timeoutMs,
        )
        AiProviderProtocol.OPENAI_COMPATIBLE,
        AiProviderProtocol.EVREN,
        -> completeOpenAi(
            profile = profile,
            apiKey = apiKey,
            modelId = modelId,
            systemPrompt = systemPrompt,
            userContent = userContent,
            maxOutputTokens = maxOutputTokens,
            timeoutMs = timeoutMs,
        )
    }

    private suspend fun completeOpenAi(
        profile: AiProviderProfile,
        apiKey: String?,
        modelId: String,
        systemPrompt: String,
        userContent: String,
        maxOutputTokens: Int,
        timeoutMs: Long,
    ): AppResult<NormalizedCompletion> = withContext(Dispatchers.IO) {
        val validatedBase = validateBaseUrl(profile.baseUrl)
            ?: return@withContext AppResult.Err(invalidUrlError(profile.baseUrl))

        val useCompletionTokens = usesMaxCompletionTokens(profile.baseUrl, modelId)
        val firstAttempt = executeOpenAiChat(
            baseUrl = validatedBase,
            profile = profile,
            apiKey = apiKey,
            modelId = modelId,
            systemPrompt = systemPrompt,
            userContent = userContent,
            maxOutputTokens = maxOutputTokens,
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
                    useMaxCompletionTokens = true,
                    timeoutMs = timeoutMs,
                )
            }
        }
        firstAttempt
    }

    private fun executeOpenAiChat(
        baseUrl: String,
        profile: AiProviderProfile,
        apiKey: String?,
        modelId: String,
        systemPrompt: String,
        userContent: String,
        maxOutputTokens: Int,
        useMaxCompletionTokens: Boolean,
        timeoutMs: Long,
    ): AppResult<NormalizedCompletion> {
        val payload = OpenAiChatRequest(
            model = modelId,
            messages = listOf(
                OpenAiChatMessage(role = "system", content = systemPrompt),
                OpenAiChatMessage(role = "user", content = userContent),
            ),
            maxTokens = if (useMaxCompletionTokens) null else maxOutputTokens,
            maxCompletionTokens = if (useMaxCompletionTokens) maxOutputTokens else null,
            temperature = if (isReasoningModel(modelId)) null else 0.2,
        )
        val body = json.encodeToString(payload).toRequestBody(JSON_MEDIA_TYPE)
        val reqBuilder = Request.Builder()
            .url("$baseUrl/chat/completions")
            .post(body)
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
        applyAuthHeaders(reqBuilder, profile, apiKey)

        return when (val raw = execute(reqBuilder.build(), timeoutMs, profile.displayName)) {
            is AppResult.Err -> raw
            is AppResult.Ok -> runCatching {
                val parsed = json.decodeFromString<OpenAiChatResponse>(raw.value)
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
        }
    }

    private suspend fun completeAnthropic(
        profile: AiProviderProfile,
        apiKey: String?,
        modelId: String,
        systemPrompt: String,
        userContent: String,
        maxOutputTokens: Int,
        timeoutMs: Long,
    ): AppResult<NormalizedCompletion> = withContext(Dispatchers.IO) {
        val validatedBase = validateBaseUrl(profile.baseUrl)
            ?: return@withContext AppResult.Err(invalidUrlError(profile.baseUrl))

        val payload = AnthropicMessagesRequest(
            model = modelId,
            maxTokens = maxOutputTokens,
            system = systemPrompt,
            messages = listOf(AnthropicInputMessage(role = "user", content = userContent)),
        )
        val body = json.encodeToString(payload).toRequestBody(JSON_MEDIA_TYPE)
        val reqBuilder = Request.Builder()
            .url("$validatedBase/messages")
            .post(body)
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
        applyAuthHeaders(reqBuilder, profile, apiKey)

        when (val raw = execute(reqBuilder.build(), timeoutMs, profile.displayName)) {
            is AppResult.Err -> raw
            is AppResult.Ok -> runCatching {
                val parsed = json.decodeFromString<AnthropicMessagesResponse>(raw.value)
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
        }
    }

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
            AiAuthScheme.NONE -> Unit
        }
        if (profile.protocol == AiProviderProtocol.ANTHROPIC_MESSAGES) {
            builder.header("anthropic-version", ANTHROPIC_API_VERSION)
        }
    }

    private fun execute(
        request: Request,
        timeoutMs: Long,
        providerName: String,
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

        return try {
            client.newCall(request).execute().use { response ->
                val rawBody = response.body.string()
                if (response.isSuccessful) {
                    AppResult.Ok(rawBody)
                } else {
                    AppResult.Err(
                        mapHttpError(
                            code = response.code,
                            body = rawBody,
                            retryAfterHeader = response.header("Retry-After"),
                            providerName = providerName,
                        ),
                    )
                }
            }
        } catch (e: SocketTimeoutException) {
            AppResult.Err(AppError.Timeout("$providerName request timed out (${boundedMs / 1000}s)"))
        } catch (e: InterruptedIOException) {
            AppResult.Err(AppError.Timeout("$providerName request timed out"))
        } catch (e: IOException) {
            AppResult.Err(AppError.Network("Network error contacting $providerName: ${e.message ?: "connection failed"}"))
        } catch (e: Exception) {
            SafeLogger.w("$TAG: Unexpected HTTP client error for $providerName", e)
            AppResult.Err(AppError.Unknown("Unexpected error contacting $providerName", e))
        }
    }

    private fun mapHttpError(
        code: Int,
        body: String,
        retryAfterHeader: String?,
        providerName: String,
    ): AppError {
        val extractedMessage = parseErrorMessage(body)
            ?: "HTTP $code from $providerName"
        return when (code) {
            401, 403 -> AppError.Authentication(extractedMessage)
            402 -> AppError.QuotaExceeded(extractedMessage)
            408, 504 -> AppError.Timeout(extractedMessage)
            429 -> {
                val lower = extractedMessage.lowercase()
                if ("insufficient_quota" in lower || "credit balance" in lower || "quota" in lower || "billing" in lower) {
                    AppError.QuotaExceeded(extractedMessage)
                } else {
                    val retryAfterMillis = retryAfterHeader?.toLongOrNull()?.times(1000L)
                    AppError.RateLimited(retryAfterMillis)
                }
            }
            else -> AppError.Http(code, extractedMessage)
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

        return body.trim().take(240).ifBlank { null }
    }

    companion object {
        private const val TAG = "OpenAiCompatHttp"
        private const val DEFAULT_TIMEOUT_MS = 60_000L
        private const val ANTHROPIC_API_VERSION = "2023-06-01"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val THINK_BLOCK_REGEX = Regex("(?is)<think>.*?</think>\\s*")
        private val UNCLOSED_THINK_REGEX = Regex("(?is)<think>.*$")

        fun validateBaseUrl(rawUrl: String): String? =
            AiProviderPresets.validateEndpointUrl(rawUrl)

        private fun invalidUrlError(rawUrl: String): AppError = AppError.FeatureUnavailable(
            "Invalid or insecure Base URL: '$rawUrl'. Remote servers must start with https:// (http:// is only allowed for localhost/127.0.0.1).",
        )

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
