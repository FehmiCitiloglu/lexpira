package com.lexpira.core.common.preferences

import kotlinx.serialization.Serializable
import java.net.URI

/**
 * Wire protocol used by a configured AI provider profile.
 */
@Serializable
enum class AiProviderProtocol {
    EVREN,
    OPENAI_COMPATIBLE,
    OPENAI_RESPONSES,
    ANTHROPIC_MESSAGES,
    GOOGLE_GEMINI_NATIVE,
    OLLAMA_NATIVE,
    LM_STUDIO,
}

/**
 * HTTP authentication header scheme for a configured AI provider.
 */
@Serializable
enum class AiAuthScheme {
    BEARER,
    X_API_KEY,
    X_GOOG_API_KEY,
    NONE,
}

/**
 * Task categories for independent per-task provider/model routing.
 */
@Serializable
enum class AiTaskType {
    DOCUMENT_QA,
    DOCUMENT_SUMMARIZATION,
    ACADEMIC_EXPLANATION,
    CONTEXTUAL_TRANSLATION,
    EMBEDDING,
    RERANKING,
    VISION_ANALYSIS,
    OCR_ASSISTANCE,
    RESEARCH_COMPARISON,
    NOTE_SYNTHESIS,
    KNOWLEDGE_EXTRACTION,
}

/**
 * Explicit privacy-aware provider fallback policy.
 * Never silently escalates from local-only or unapproved endpoints to external cloud providers.
 */
@Serializable
enum class AiFallbackPolicy {
    DISABLED,
    SAME_PROVIDER_ONLY,
    APPROVED_PROVIDERS_ONLY,
    LOCAL_ONLY,
}

/**
 * Persisted user-configured route binding an [AiTaskType] to a specific provider connection & model.
 */
@Serializable
data class AiTaskRoutePref(
    val providerId: String,
    val modelId: String? = null,
    val enabled: Boolean = true,
)

/**
 * Diagnostic classification for a provider endpoint URL (including Android tablet loopback vs LAN guidance).
 */
enum class EndpointDiagnostic {
    HTTPS_OK,
    LOOPBACK_WARNING_ON_ANDROID,
    PRIVATE_LAN_HTTP_REQUIRES_OPT_IN,
    PRIVATE_LAN_HTTP_ALLOWED,
    INSECURE_PUBLIC_HTTP_REJECTED,
    MALFORMED_URL,
}

/**
 * Persisted non-secret configuration for a remote or local AI provider connection.
 * API keys are NEVER stored inside this object — they live exclusively in Keystore-backed
 * [com.lexpira.core.security.CredentialStore] keyed by [id].
 */
@Serializable
data class AiProviderProfile(
    val id: String,
    val displayName: String,
    val baseUrl: String,
    val protocol: AiProviderProtocol = AiProviderProtocol.OPENAI_COMPATIBLE,
    val authScheme: AiAuthScheme = AiAuthScheme.BEARER,
    val defaultModelId: String? = null,
    val supportsModelDiscovery: Boolean = true,
    val requiresApiKey: Boolean = true,
    val isBuiltInPreset: Boolean = false,
    val definitionId: String? = null,
    val enabled: Boolean = true,
    val isLocalNetwork: Boolean = false,
    val allowCleartextLan: Boolean = false,
    val defaultEmbeddingModelId: String? = null,
    val defaultRerankModelId: String? = null,
    val defaultVisionModelId: String? = null,
) {
    /** True when this connection targets a local loopback or user-configured LAN server. */
    fun isLocalEndpoint(): Boolean {
        if (isLocalNetwork || protocol == AiProviderProtocol.OLLAMA_NATIVE || protocol == AiProviderProtocol.LM_STUDIO) {
            return true
        }
        val host = runCatching { URI(baseUrl.trim()).host?.lowercase() }.getOrNull() ?: return false
        return AiProviderPresets.isLoopbackHost(host) || AiProviderPresets.isPrivateLanHost(host)
    }
}

/**
 * Template shown in the "Add / Configure Provider" gallery.
 */
data class AiProviderPresetTemplate(
    val id: String,
    val displayName: String,
    val subtitle: String,
    val baseUrl: String,
    val protocol: AiProviderProtocol,
    val authScheme: AiAuthScheme,
    val defaultModelId: String?,
    val requiresApiKey: Boolean,
    val supportsModelDiscovery: Boolean = true,
    val apiKeyPlaceholder: String = "sk-...",
    val keyHelpUrl: String? = null,
) {
    fun toProfile(
        customId: String = id,
        customName: String = displayName,
        customBaseUrl: String = baseUrl,
        customModelId: String? = defaultModelId,
        customAuthScheme: AiAuthScheme = authScheme,
        customRequiresKey: Boolean = requiresApiKey,
    ): AiProviderProfile = AiProviderProfile(
        id = customId.trim(),
        displayName = customName.trim().ifEmpty { displayName },
        baseUrl = normalizeBaseUrl(customBaseUrl),
        protocol = protocol,
        authScheme = customAuthScheme,
        defaultModelId = customModelId?.trim()?.takeIf { it.isNotEmpty() },
        supportsModelDiscovery = supportsModelDiscovery,
        requiresApiKey = customRequiresKey && customAuthScheme != AiAuthScheme.NONE,
        isBuiltInPreset = customId == id,
    )

    companion object {
        fun normalizeBaseUrl(rawUrl: String): String =
            rawUrl.trim().trimEnd('/')
    }
}

/**
 * Curated templates for major LLM providers and arbitrary OpenAI-compatible gateways.
 */
object AiProviderPresets {

    val PRESET_TEMPLATES: List<AiProviderPresetTemplate> = listOf(
        AiProviderPresetTemplate(
            id = "openai",
            displayName = "OpenAI",
            subtitle = "GPT-4o, GPT-4.1, o-series",
            baseUrl = "https://api.openai.com/v1",
            protocol = AiProviderProtocol.OPENAI_COMPATIBLE,
            authScheme = AiAuthScheme.BEARER,
            defaultModelId = "gpt-4o-mini",
            requiresApiKey = true,
            apiKeyPlaceholder = "sk-proj-...",
            keyHelpUrl = "https://platform.openai.com/api-keys",
        ),
        AiProviderPresetTemplate(
            id = "gemini",
            displayName = "Google Gemini",
            subtitle = "Gemini 2.5 Flash / Pro (OpenAI-compatible endpoint)",
            baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
            protocol = AiProviderProtocol.OPENAI_COMPATIBLE,
            authScheme = AiAuthScheme.BEARER,
            defaultModelId = "gemini-2.5-flash",
            requiresApiKey = true,
            apiKeyPlaceholder = "AIza...",
            keyHelpUrl = "https://aistudio.google.com/apikey",
        ),
        AiProviderPresetTemplate(
            id = "anthropic",
            displayName = "Anthropic Claude",
            subtitle = "Claude Sonnet / Haiku / Opus",
            baseUrl = "https://api.anthropic.com/v1",
            protocol = AiProviderProtocol.ANTHROPIC_MESSAGES,
            authScheme = AiAuthScheme.X_API_KEY,
            defaultModelId = "claude-sonnet-4-20250514",
            requiresApiKey = true,
            apiKeyPlaceholder = "sk-ant-...",
            keyHelpUrl = "https://console.anthropic.com/settings/keys",
        ),
        AiProviderPresetTemplate(
            id = "openrouter",
            displayName = "OpenRouter",
            subtitle = "300+ models with a single API key",
            baseUrl = "https://openrouter.ai/api/v1",
            protocol = AiProviderProtocol.OPENAI_COMPATIBLE,
            authScheme = AiAuthScheme.BEARER,
            defaultModelId = "openai/gpt-4o-mini",
            requiresApiKey = true,
            apiKeyPlaceholder = "sk-or-v1-...",
            keyHelpUrl = "https://openrouter.ai/keys",
        ),
        AiProviderPresetTemplate(
            id = "groq",
            displayName = "Groq",
            subtitle = "High-speed Llama / Qwen / DeepSeek inference",
            baseUrl = "https://api.groq.com/openai/v1",
            protocol = AiProviderProtocol.OPENAI_COMPATIBLE,
            authScheme = AiAuthScheme.BEARER,
            defaultModelId = "llama-3.3-70b-versatile",
            requiresApiKey = true,
            apiKeyPlaceholder = "gsk_...",
            keyHelpUrl = "https://console.groq.com/keys",
        ),
        AiProviderPresetTemplate(
            id = "deepseek",
            displayName = "DeepSeek",
            subtitle = "DeepSeek Chat & Reasoner",
            baseUrl = "https://api.deepseek.com/v1",
            protocol = AiProviderProtocol.OPENAI_COMPATIBLE,
            authScheme = AiAuthScheme.BEARER,
            defaultModelId = "deepseek-chat",
            requiresApiKey = true,
            apiKeyPlaceholder = "sk-...",
            keyHelpUrl = "https://platform.deepseek.com/api_keys",
        ),
        AiProviderPresetTemplate(
            id = "mistral",
            displayName = "Mistral AI",
            subtitle = "Mistral Small / Medium / Large",
            baseUrl = "https://api.mistral.ai/v1",
            protocol = AiProviderProtocol.OPENAI_COMPATIBLE,
            authScheme = AiAuthScheme.BEARER,
            defaultModelId = "mistral-small-latest",
            requiresApiKey = true,
            apiKeyPlaceholder = "...",
            keyHelpUrl = "https://console.mistral.ai/api-keys/",
        ),
        AiProviderPresetTemplate(
            id = "ollama",
            displayName = "Ollama / Local Server",
            subtitle = "OpenAI-compatible server on local network or device",
            baseUrl = "http://127.0.0.1:11434/v1",
            protocol = AiProviderProtocol.OPENAI_COMPATIBLE,
            authScheme = AiAuthScheme.NONE,
            defaultModelId = "llama3.2",
            requiresApiKey = false,
            apiKeyPlaceholder = "Optional API key",
        ),
        AiProviderPresetTemplate(
            id = "gemini-native",
            displayName = "Google Gemini (Native)",
            subtitle = "Native generateContent, SSE streaming, vision & embeddings",
            baseUrl = "https://generativelanguage.googleapis.com/v1beta",
            protocol = AiProviderProtocol.GOOGLE_GEMINI_NATIVE,
            authScheme = AiAuthScheme.X_GOOG_API_KEY,
            defaultModelId = "gemini-2.5-flash",
            requiresApiKey = true,
            apiKeyPlaceholder = "AIza...",
            keyHelpUrl = "https://aistudio.google.com/apikey",
        ),
        AiProviderPresetTemplate(
            id = "openai-responses",
            displayName = "OpenAI (Responses API)",
            subtitle = "OpenAI /v1/responses + /v1/embeddings",
            baseUrl = "https://api.openai.com/v1",
            protocol = AiProviderProtocol.OPENAI_RESPONSES,
            authScheme = AiAuthScheme.BEARER,
            defaultModelId = "gpt-4o-mini",
            requiresApiKey = true,
            apiKeyPlaceholder = "sk-proj-...",
            keyHelpUrl = "https://platform.openai.com/api-keys",
        ),
        AiProviderPresetTemplate(
            id = "ollama-native",
            displayName = "Ollama (Native API)",
            subtitle = "Local / LAN Ollama (/api/tags, /api/chat, /api/embed)",
            baseUrl = "http://127.0.0.1:11434",
            protocol = AiProviderProtocol.OLLAMA_NATIVE,
            authScheme = AiAuthScheme.NONE,
            defaultModelId = "llama3.2",
            requiresApiKey = false,
            apiKeyPlaceholder = "Optional API key",
        ),
        AiProviderPresetTemplate(
            id = "lmstudio",
            displayName = "LM Studio (Local / LAN)",
            subtitle = "Local LM Studio server on device or desktop LAN",
            baseUrl = "http://127.0.0.1:1234/v1",
            protocol = AiProviderProtocol.LM_STUDIO,
            authScheme = AiAuthScheme.NONE,
            defaultModelId = null,
            requiresApiKey = false,
            apiKeyPlaceholder = "Optional API key",
        ),
    )

    val CUSTOM_OPENAI_TEMPLATE: AiProviderPresetTemplate = AiProviderPresetTemplate(
        id = "custom",
        displayName = "Custom OpenAI-Compatible",
        subtitle = "Together, Fireworks, LM Studio, vLLM, or enterprise gateway",
        baseUrl = "https://",
        protocol = AiProviderProtocol.OPENAI_COMPATIBLE,
        authScheme = AiAuthScheme.BEARER,
        defaultModelId = null,
        requiresApiKey = true,
        apiKeyPlaceholder = "API key (if required)",
    )

    fun findTemplate(id: String): AiProviderPresetTemplate? =
        PRESET_TEMPLATES.firstOrNull { it.id == id }

    /**
     * Suggests a matching preset template when a user pastes an API key with a recognizable prefix.
     * Never overrides user input automatically — intended only as an optional UI suggestion.
     */
    fun suggestTemplateForApiKey(rawKey: String): AiProviderPresetTemplate? {
        val trimmed = rawKey.trim()
        if (trimmed.length < 6) return null
        return when {
            trimmed.startsWith("sk-ant-") -> findTemplate("anthropic")
            trimmed.startsWith("sk-or-v1-") -> findTemplate("openrouter")
            trimmed.startsWith("AIza") -> findTemplate("gemini")
            trimmed.startsWith("gsk_") -> findTemplate("groq")
            trimmed.startsWith("sk-proj-") || trimmed.startsWith("sk-svcacct-") -> findTemplate("openai")
            else -> null
        }
    }

    /**
     * Builds a safe, URL-friendly provider identifier for user-defined providers.
     */
    fun generateCustomId(displayName: String, existingIds: Set<String>): String {
        val slug = displayName.lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .ifEmpty { "custom-ai" }
        val base = "custom-$slug".take(36)
        if (base !in existingIds) return base
        var idx = 2
        while ("$base-$idx" in existingIds) idx++
        return "$base-$idx"
    }

    /**
     * Normalizes and validates an AI endpoint base URL.
     * Remote servers must use `https://`; `http://` is restricted strictly to loopback addresses
     * unless [allowPrivateLanHttp] is explicitly enabled for a user-managed private LAN host
     * (RFC 1918 / `.local`). Never allows cleartext `http://` to public internet hosts.
     */
    fun validateEndpointUrl(rawUrl: String, allowPrivateLanHttp: Boolean = false): String? {
        val clean = rawUrl.trim().trimEnd('/')
        if (clean.isEmpty()) return null
        val uri = runCatching { URI(clean) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        val host = uri.host?.lowercase() ?: return null
        if (uri.userInfo != null) return null
        return when (scheme) {
            "https" -> clean
            "http" -> when {
                isLoopbackHost(host) -> clean
                allowPrivateLanHttp && isPrivateLanHost(host) -> clean
                else -> null
            }
            else -> null
        }
    }

    /**
     * Classifies an endpoint URL to surface tablet-specific localhost vs LAN warnings.
     * On Android tablets, `localhost` / `127.0.0.1` refers to the tablet itself, not a PC/Mac.
     */
    fun diagnoseEndpoint(rawUrl: String, allowPrivateLanHttp: Boolean = false): EndpointDiagnostic {
        val clean = rawUrl.trim().trimEnd('/')
        if (clean.isEmpty()) return EndpointDiagnostic.MALFORMED_URL
        val uri = runCatching { URI(clean) }.getOrNull() ?: return EndpointDiagnostic.MALFORMED_URL
        val scheme = uri.scheme?.lowercase() ?: return EndpointDiagnostic.MALFORMED_URL
        val host = uri.host?.lowercase() ?: return EndpointDiagnostic.MALFORMED_URL
        return when (scheme) {
            "https" -> if (isLoopbackHost(host)) {
                EndpointDiagnostic.LOOPBACK_WARNING_ON_ANDROID
            } else {
                EndpointDiagnostic.HTTPS_OK
            }
            "http" -> when {
                isLoopbackHost(host) -> EndpointDiagnostic.LOOPBACK_WARNING_ON_ANDROID
                isPrivateLanHost(host) -> if (allowPrivateLanHttp) {
                    EndpointDiagnostic.PRIVATE_LAN_HTTP_ALLOWED
                } else {
                    EndpointDiagnostic.PRIVATE_LAN_HTTP_REQUIRES_OPT_IN
                }
                else -> EndpointDiagnostic.INSECURE_PUBLIC_HTTP_REJECTED
            }
            else -> EndpointDiagnostic.MALFORMED_URL
        }
    }

    fun isLoopbackHost(host: String): Boolean =
        host == "localhost" || host == "127.0.0.1" || host == "10.0.2.2" || host == "::1" || host == "[::1]"

    fun isPrivateLanHost(host: String): Boolean {
        val clean = host.trim().lowercase().removePrefix("[").removeSuffix("]")
        if (clean.endsWith(".local")) return true
        val parts = clean.split('.')
        if (parts.size != 4) return false
        val octets = parts.map { it.toIntOrNull() ?: return false }
        if (octets.any { it !in 0..255 }) return false
        val a = octets[0]
        val b = octets[1]
        return a == 10 || (a == 172 && b in 16..31) || (a == 192 && b == 168)
    }
}
