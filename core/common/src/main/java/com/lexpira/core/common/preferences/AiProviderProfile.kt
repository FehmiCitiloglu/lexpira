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
    ANTHROPIC_MESSAGES,
}

/**
 * HTTP authentication header scheme for a configured AI provider.
 */
@Serializable
enum class AiAuthScheme {
    BEARER,
    X_API_KEY,
    NONE,
}

/**
 * Persisted non-secret configuration for a remote or local AI provider.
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
)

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
     * Remote servers must use `https://`; `http://` is restricted strictly to loopback addresses.
     * Returns the trimmed URL (without trailing slash) or `null` if invalid/unsafe.
     */
    fun validateEndpointUrl(rawUrl: String): String? {
        val clean = rawUrl.trim().trimEnd('/')
        if (clean.isEmpty()) return null
        val uri = runCatching { URI(clean) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        val host = uri.host?.lowercase() ?: return null
        return when (scheme) {
            "https" -> clean
            "http" -> if (isLoopbackHost(host)) clean else null
            else -> null
        }
    }

    fun isLoopbackHost(host: String): Boolean =
        host == "localhost" || host == "127.0.0.1" || host == "10.0.2.2" || host == "::1" || host == "[::1]"
}
