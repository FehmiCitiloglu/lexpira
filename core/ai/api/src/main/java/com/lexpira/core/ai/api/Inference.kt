package com.lexpira.core.ai.api

import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Bounded image attachment for multimodal vision requests (strictly capped at 1 MiB).
 */
data class AiImageAttachment(
    val mimeType: String,
    val bytes: ByteArray,
    val widthPx: Int? = null,
    val heightPx: Int? = null,
    val caption: String? = null,
) {
    fun validate(): AppError? = when {
        bytes.isEmpty() -> AppError.InvalidResponse("Image attachment is empty.")
        bytes.size > MAX_BYTES -> AppError.FeatureUnavailable(
            "Image attachment exceeds maximum size (${bytes.size} bytes > $MAX_BYTES bytes).",
        )
        mimeType !in ALLOWED_MIME_TYPES -> AppError.FeatureUnavailable(
            "Unsupported image MIME type: $mimeType",
        )
        else -> null
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AiImageAttachment) return false
        return mimeType == other.mimeType &&
            bytes.contentEquals(other.bytes) &&
            widthPx == other.widthPx &&
            heightPx == other.heightPx &&
            caption == other.caption
    }

    override fun hashCode(): Int {
        var result = mimeType.hashCode()
        result = 31 * result + bytes.contentHashCode()
        result = 31 * result + (widthPx ?: 0)
        result = 31 * result + (heightPx ?: 0)
        result = 31 * result + (caption?.hashCode() ?: 0)
        return result
    }

    companion object {
        const val MAX_BYTES: Int = 1_048_576 // 1 MiB strict guardrail
        val ALLOWED_MIME_TYPES: Set<String> = setOf("image/png", "image/jpeg", "image/webp")
    }
}

/**
 * Optional structured output request contract.
 * Callers must still validate returned JSON in application code.
 */
data class StructuredOutputSpec(
    val schemaName: String,
    val jsonSchema: String? = null,
    val requireJsonObject: Boolean = true,
)

/**
 * Streaming token/completion events emitted by [AIProvider.streamComplete] and [StreamingProvider].
 */
sealed interface AIStreamEvent {
    data class TokenDelta(val text: String) : AIStreamEvent
    data class Completed(val response: AIInferenceResponse) : AIStreamEvent
    data class Failed(val error: AppError) : AIStreamEvent
}

data class AIInferenceRequest(
    /** High-level intent; providers may adapt prompts but must honor semantics. */
    val requestType: AIRequestType,
    val providerId: String,
    /** null = auto routing mode (never a specific foundation model). */
    val modelId: String?,
    val systemPrompt: String?,
    val userContent: String,
    /** BCP-47; null = provider default. */
    val targetLanguage: String? = null,
    val maxOutputTokens: Int = 1024,
    val temperature: Double? = null,
    val stream: Boolean = false,
    /** Hash of the full request shape, used for local cache lookup. */
    val requestHash: String,
    /** Hash of transmitted context only, stored as cache provenance. */
    val contextHash: String,
    val metadata: Map<String, String> = emptyMap(),
    /** Optional bounded multimodal image attachments (<= 1 MiB each). */
    val imageAttachments: List<AiImageAttachment> = emptyList(),
    /** Optional structured JSON output instruction. */
    val responseFormat: StructuredOutputSpec? = null,
)

enum class AIRequestType {
    CONTEXTUAL_EXPLANATION,
    TRANSLATION,
    SUMMARIZATION,
    GENERIC_CHAT,
    DOCUMENT_QA,
    DOCUMENT_COMPARISON,
    NOTE_SYNTHESIS,
    KNOWLEDGE_EXTRACTION,
    VISION_ANALYSIS,
    SOCRATIC_READING,
}

data class AIInferenceResponse(
    val text: String,
    val providerId: String,
    val modelId: String,
    val usage: AIUsageRecord?,
    val finishReason: String?,
    val latencyMillis: Long,
    val fromCache: Boolean = false,
    val timeToFirstTokenMillis: Long? = null,
)

data class AIUsageRecord(
    val providerId: String,
    val modelId: String,
    val promptTokens: Int? = null,
    val completionTokens: Int? = null,
    val totalTokens: Int? = null,
    val createdAtMillis: Long = 0L,
)

/**
 * A remote AI provider. Implementations must never throw: every failure is an
 * [AppError]. Provider failures must not affect PDF reading in any way.
 */
interface AIProvider {
    val providerId: String
    val displayName: String

    /** Capability claims with their evidence level. */
    suspend fun capabilities(): List<CapabilityClaim>

    val modelDiscovery: AIModelDiscovery

    suspend fun health(): AIProviderHealth

    suspend fun complete(request: AIInferenceRequest): AppResult<AIInferenceResponse>

    /**
     * Streams completion tokens progressively. Providers implementing native SSE / NDJSON
     * streaming override this; others transparently emit the completed response as a single delta.
     */
    fun streamComplete(request: AIInferenceRequest): Flow<AIStreamEvent> = flow {
        when (val result = complete(request.copy(stream = false))) {
            is AppResult.Ok -> {
                if (result.value.text.isNotEmpty()) {
                    emit(AIStreamEvent.TokenDelta(result.value.text))
                }
                emit(AIStreamEvent.Completed(result.value))
            }
            is AppResult.Err -> emit(AIStreamEvent.Failed(result.error))
        }
    }

    /** True when this provider runs locally or on user-managed LAN rather than a public cloud API. */
    val isLocalProvider: Boolean get() = false

    suspend fun termsStatus(): AppResult<TermsStatus>

    suspend fun termsText(): AppResult<String>

    /**
     * Records explicit user acceptance of current terms. Providers must never call
     * this automatically — acceptance is a user action in the AI settings screen.
     */
    suspend fun acceptTerms(): AppResult<TermsStatus>
}

data class AIProviderHealth(
    val providerId: String,
    val state: ProviderState,
    val checkedAtMillis: Long?,
    val detail: String? = null,
    val quota: AIQuotaInfo? = null,
)

enum class ProviderState {
    /** User switched remote AI off. */
    DISABLED,

    /** No credentials entered yet. */
    NOT_CONFIGURED,

    /** Credentials exist but provider terms are not accepted. */
    NEEDS_TERMS_ACCEPTANCE,

    /** Credentials rejected by the provider. */
    UNAUTHENTICATED,

    /** Ready to serve requests. */
    READY,

    /** Provider unreachable or failing. */
    UNAVAILABLE,
}

data class AIQuotaInfo(
    val remainingRequests: Long? = null,
    val remainingTokens: Long? = null,
    val resetsAtMillis: Long? = null,
)

data class TermsStatus(
    val requiresAcceptance: Boolean,
    val accepted: Boolean,
    val version: String? = null,
    /** Whether the full text can be fetched via [AIProvider.termsText]. */
    val textAvailable: Boolean = false,
)

/**
 * Scoped access to a provider credential. The plaintext key only exists inside [block],
 * so it can be handed to the HTTP layer for request signing and nothing else.
 */
interface AIProviderCredentials {
    val providerId: String
    suspend fun isPresent(): Boolean
    suspend fun <T> withApiKey(block: suspend (String) -> AppResult<T>): AppResult<T>
}

/** Registry of every provider the app can talk to, including the no-AI mode. */
interface AIProviderRegistry {
    fun providers(): List<AIProvider>
    fun provider(id: String): AIProvider?

    /**
     * The provider selected in settings. Returns [NoAiProvider] when remote AI is
     * switched off or the selection is unknown — never null, so no-AI mode is a
     * first-class state rather than a special case.
     */
    suspend fun active(): AIProvider
}

object NoAi {
    const val PROVIDER_ID = "disabled"
}