package com.lexpira.core.ai.api

import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult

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
)

enum class AIRequestType {
    CONTEXTUAL_EXPLANATION,
    TRANSLATION,
    SUMMARIZATION,
    GENERIC_CHAT,
}

data class AIInferenceResponse(
    val text: String,
    val providerId: String,
    val modelId: String,
    val usage: AIUsageRecord?,
    val finishReason: String?,
    val latencyMillis: Long,
    val fromCache: Boolean = false,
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