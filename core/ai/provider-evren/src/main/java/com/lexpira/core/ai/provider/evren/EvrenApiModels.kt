package com.lexpira.core.ai.provider.evren

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Wire models for the EVREN (SAYZEK) LLM gateway. Field-for-field against the
 * documented schemas in docs/research/evren-api-capabilities.md; unknown fields are
 * ignored on decode and unknown model ids are representable.
 */

object EvrenConfig {
    const val PROVIDER_ID = "evren"
    const val DEFAULT_BASE_URL = "https://evren-llmapi.ssyz.org.tr/v1"

    const val PATH_MODELS = "/models"
    const val PATH_CHAT = "/chat/completions"
    const val PATH_EMBEDDINGS = "/embeddings"
    const val PATH_RERANK = "/rerank"
    const val PATH_TERMS_STATUS = "/terms/status"
    const val PATH_TERMS_TEXT = "/terms/text"
    const val PATH_TERMS_ACCEPT = "/terms/accept"
    const val PATH_QUOTA = "/quota"

    /** Documented auth header (both this and Authorization: Bearer are accepted). */
    const val HEADER_API_KEY = "X-API-Key"
    const val HEADER_RETRY_AFTER = "Retry-After"

    /** Response headers used for quota/health display (names verified live). */
    const val HEADER_CREDITS_REMAINING = "X-Evren-Credits-Remaining"
    const val HEADER_ROUTED_MODEL = "X-Evren-Routed-Model"
    const val HEADER_RATELIMIT_REMAINING_REQUESTS = "X-RateLimit-Remaining-Requests"
    const val HEADER_RATELIMIT_REMAINING_TOKENS = "X-RateLimit-Remaining-Tokens"
    const val HEADER_DAILY_REMAINING_TOKENS = "X-Evren-Daily-Remaining-Tokens"

    /** Models discontinued by EVREN that should automatically route to `auto`. */
    val RETIRED_MODEL_IDS = setOf(
        "mimo-v2.6-pro",
        "xiaomi/mimo-v2.6-pro",
        "deepseek-v4-flash",
        "deepseek-ai/deepseek-v4-flash",
    )

    val CHAT_TASKS = setOf("chat", "vision_chat", "completion", "instruct")
    val NON_CHAT_TASKS = setOf(
        "ocr",
        "embedding",
        "embeddings",
        "rerank",
        "reranking",
        "stt",
        "asr",
        "transcription",
        "audio_transcription",
        "speech",
        "tts",
        "guard",
        "decision",
    )
}

@Serializable
data class EvrenModelsResponse(
    @SerialName("object") val objectType: String? = null,
    val data: List<EvrenModelEntry> = emptyList(),
)

@Serializable
data class EvrenModelEntry(
    val id: String,
    @SerialName("object") val objectType: String? = null,
    val created: Long? = null,
    @SerialName("owned_by") val ownedBy: String? = null,
    val task: String? = null,
    val modalities: List<String>? = null,
    val pricing: EvrenPricing? = null,
    @SerialName("context_length") val contextLength: Int? = null,
    @SerialName("max_output_tokens") val maxOutputTokens: Int? = null,
)

@Serializable
data class EvrenPricing(
    @SerialName("prompt_token_price") val promptTokenPrice: Double? = null,
    @SerialName("completion_token_price") val completionTokenPrice: Double? = null,
    val currency: String? = null,
    @SerialName("free_until") val freeUntil: String? = null,
)

@Serializable
data class EvrenChatRequest(
    val model: String,
    val messages: List<EvrenMessage>,
    @SerialName("max_tokens") val maxTokens: Int? = null,
    val temperature: Double? = null,
    val stream: Boolean = false,
    /** Disables chain-of-thought reasoning budget on thinking-capable chat models by default. */
    val thinking: Boolean = false,
)

@Serializable
data class EvrenMessage(val role: String, val content: String)

@Serializable
data class EvrenChatResponse(
    val id: String? = null,
    @SerialName("object") val objectType: String? = null,
    val created: Long? = null,
    val model: String? = null,
    val choices: List<EvrenChoice> = emptyList(),
    val usage: EvrenUsage? = null,
)

@Serializable
data class EvrenChoice(
    val index: Int? = null,
    val message: EvrenResponseMessage? = null,
    @SerialName("finish_reason") val finishReason: String? = null,
)

@Serializable
data class EvrenResponseMessage(
    val role: String? = null,
    val content: String? = null,
    val reasoning: String? = null,
    @SerialName("reasoning_content") val reasoningContent: String? = null,
)

@Serializable
data class EvrenUsage(
    @SerialName("prompt_tokens") val promptTokens: Int? = null,
    @SerialName("completion_tokens") val completionTokens: Int? = null,
    @SerialName("total_tokens") val totalTokens: Int? = null,
)

/** OpenAI-style error envelope; `code`/`type` are stable English tokens. */
@Serializable
data class EvrenErrorBody(val error: EvrenError? = null)

@Serializable
data class EvrenError(
    val message: String? = null,
    val type: String? = null,
    val param: String? = null,
    val code: String? = null,
    val evren: EvrenErrorExtension? = null,
)

@Serializable
data class EvrenErrorExtension(
    @SerialName("alternative_model") val alternativeModel: String? = null,
    @SerialName("suggested_models") val suggestedModels: List<String> = emptyList(),
    @SerialName("resets_at") val resetsAt: String? = null,
    @SerialName("concurrency_limit") val concurrencyLimit: Int? = null,
    @SerialName("terms_version") val termsVersion: Int? = null,
)

@Serializable
data class EvrenTermsStatus(
    @SerialName("current_version") val currentVersion: Int? = null,
    @SerialName("is_material") val isMaterial: Boolean? = null,
    @SerialName("doc_path") val docPath: String? = null,
    val accepted: Boolean = false,
)

@Serializable
data class EvrenTermsText(
    val version: Int? = null,
    @SerialName("doc_path") val docPath: String? = null,
    val content: String? = null,
)

@Serializable
data class EvrenTermsAcceptRequest(val version: Int)

@Serializable
data class EvrenTermsAcceptResponse(
    @SerialName("accepted_version") val acceptedVersion: Int? = null,
    @SerialName("accepted_at") val acceptedAt: String? = null,
)

/** Documented EVREN error codes (error.code tokens). */
object EvrenErrorCodes {
    const val CONCURRENCY_LIMIT_EXCEEDED = "concurrency_limit_exceeded"
    const val FAIR_SHARE_LIMIT_EXCEEDED = "fair_share_limit_exceeded"
    const val RATE_LIMIT_EXCEEDED = "rate_limit_exceeded"
    const val TOKEN_RATE_LIMIT_EXCEEDED = "token_rate_limit_exceeded"
    const val DAILY_TOKEN_LIMIT_EXCEEDED = "daily_token_limit_exceeded"
    const val TERMS_NOT_ACCEPTED = "terms_not_accepted"
    const val ENDPOINT_MISMATCH = "endpoint_mismatch"
    const val MODEL_CAPACITY_EXHAUSTED = "model_capacity_exhausted"
    const val MODEL_NOT_FOUND = "model_not_found"
    const val UNAUTHORIZED = "unauthorized"
}

@Serializable
data class EvrenStreamChunk(
    val id: String? = null,
    val model: String? = null,
    val choices: List<EvrenStreamChoice> = emptyList(),
    val usage: EvrenUsage? = null,
)

@Serializable
data class EvrenStreamChoice(
    val index: Int? = null,
    val delta: EvrenStreamDelta? = null,
    @SerialName("finish_reason") val finishReason: String? = null,
)

@Serializable
data class EvrenStreamDelta(
    val role: String? = null,
    val content: String? = null,
    val reasoning: String? = null,
    @SerialName("reasoning_content") val reasoningContent: String? = null,
)

@Serializable
data class EvrenEmbeddingRequest(
    val model: String,
    val input: List<String>,
)

@Serializable
data class EvrenEmbeddingResponse(
    val model: String? = null,
    val data: List<EvrenEmbeddingItem> = emptyList(),
    val usage: EvrenUsage? = null,
)

@Serializable
data class EvrenEmbeddingItem(
    val index: Int = 0,
    val embedding: List<Float> = emptyList(),
)

@Serializable
data class EvrenRerankRequest(
    val model: String,
    val query: String,
    val documents: List<String>,
    @SerialName("top_n") val topN: Int? = null,
)

@Serializable
data class EvrenRerankResponse(
    val model: String? = null,
    val results: List<EvrenRerankItem> = emptyList(),
)

@Serializable
data class EvrenRerankItem(
    val index: Int,
    @SerialName("relevance_score") val relevanceScore: Float,
)