package com.lexpira.core.ai.provider.openai

import com.lexpira.core.ai.api.AICapability
import com.lexpira.core.ai.api.AIModality
import com.lexpira.core.ai.api.AIModel
import com.lexpira.core.ai.api.AIModelDiscovery
import com.lexpira.core.ai.api.CapabilityClaim
import com.lexpira.core.ai.api.CapabilityEvidence
import com.lexpira.core.ai.api.ModelDescriptor
import com.lexpira.core.ai.api.ModelRefreshResult
import com.lexpira.core.ai.api.ModelVerificationStatus
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.common.preferences.AiProviderProfile
import com.lexpira.core.common.preferences.AiProviderProtocol
import com.lexpira.core.security.CredentialStore

class OpenAiModelDiscovery(
    private val profile: AiProviderProfile,
    private val credentials: CredentialStore,
    private val httpClient: OpenAiCompatibleHttpClient,
    private val timeProvider: TimeProvider,
) : AIModelDiscovery {

    @Volatile
    private var snapshot: ModelRefreshResult? = null

    override fun cached(): ModelRefreshResult? = snapshot

    override fun descriptors(): List<ModelDescriptor> =
        snapshot?.let { snap ->
            snap.descriptors.ifEmpty { snap.models.map { it.toDescriptor(snap.refreshedAtMillis) } }
        }.orEmpty()

    override suspend fun refresh(): AppResult<ModelRefreshResult> {
        val apiKey = if (credentials.hasApiKey(profile.id)) {
            when (val res = credentials.readApiKey(profile.id)) {
                is AppResult.Ok -> res.value.trim().ifEmpty { null }
                is AppResult.Err -> if (profile.requiresApiKey) return res else null
            }
        } else {
            null
        }

        if (profile.requiresApiKey && apiKey == null) {
            return AppResult.Err(
                AppError.Authentication("${profile.displayName} API key is required before loading models."),
            )
        }

        if (!profile.supportsModelDiscovery) {
            return fallbackSnapshotResult(note = "manual_model_only")
        }

        return when (val remote = httpClient.listModels(profile, apiKey)) {
            is AppResult.Ok -> {
                val now = timeProvider.nowMillis()
                val descriptors = buildDescriptorList(remote.value, now)
                val chatModels = buildChatModelList(remote.value)
                if (chatModels.isEmpty() && descriptors.isEmpty()) {
                    fallbackSnapshotResult(note = "empty_remote_list")
                } else {
                    val fresh = ModelRefreshResult(
                        models = chatModels,
                        refreshedAtMillis = now,
                        descriptors = descriptors,
                    )
                    snapshot = fresh
                    AppResult.Ok(fresh)
                }
            }
            is AppResult.Err -> {
                val err = remote.error
                // Some OpenAI-compatible gateways do not expose GET /models or restrict it; allow configured default model.
                val canFallback = err is AppError.Http && (
                    err.code == 404 ||
                        err.code == 405 ||
                        err.code == 501 ||
                        (!profile.isBuiltInPreset && err.code == 403)
                    )
                if (canFallback && !profile.defaultModelId.isNullOrBlank()) {
                    fallbackSnapshotResult(note = "models_endpoint_unsupported")
                } else {
                    remote
                }
            }
        }
    }

    private fun fallbackSnapshotResult(note: String): AppResult<ModelRefreshResult> {
        val defaultId = profile.defaultModelId?.takeIf { it.isNotBlank() }
            ?: return AppResult.Err(AppError.FeatureUnavailable("No models returned by ${profile.displayName} ($note)"))
        val now = timeProvider.nowMillis()
        val model = toAiModel(
            id = defaultId,
            displayName = defaultId,
            status = ModelVerificationStatus.CONFIGURED_BY_USER,
        )
        val descriptors = buildList {
            add(model.toDescriptor(now))
            profile.defaultEmbeddingModelId?.takeIf { it.isNotBlank() }?.let { embId ->
                add(
                    ModelDescriptor(
                        providerConnectionId = profile.id,
                        modelId = embId,
                        displayName = embId,
                        inputModalities = setOf(AIModality.TEXT),
                        outputModalities = setOf(AIModality.EMBEDDING),
                        capabilities = listOf(CapabilityClaim(AICapability.EMBEDDING, CapabilityEvidence.INFERRED_FROM_NAME)),
                        discoveryTimestamp = now,
                        verificationStatus = ModelVerificationStatus.CONFIGURED_BY_USER,
                    ),
                )
            }
        }
        val fresh = ModelRefreshResult(
            models = listOf(model),
            refreshedAtMillis = now,
            descriptors = descriptors,
        )
        snapshot = fresh
        return AppResult.Ok(fresh)
    }

    private fun buildChatModelList(entries: List<OpenAiModelEntry>): List<AIModel> {
        val models = entries
            .filter { it.id.isNotBlank() }
            .filterNot { isNonChatUtilityModel(it.id, it.supportedGenerationMethods) }
            .distinctBy { it.id }
            .map { entry ->
                toAiModel(
                    id = entry.id,
                    displayName = entry.displayName ?: entry.name ?: entry.id,
                    maxContextTokens = entry.contextLength,
                    maxOutputTokens = entry.maxOutputTokens,
                    supportedMethods = entry.supportedGenerationMethods,
                    status = ModelVerificationStatus.REPORTED_BY_API,
                )
            }
            .toMutableList()

        val defaultId = profile.defaultModelId?.takeIf { it.isNotBlank() }
        if (defaultId != null) {
            val existingIdx = models.indexOfFirst { it.id == defaultId }
            if (existingIdx > 0) {
                val item = models.removeAt(existingIdx)
                models.add(0, item)
            } else if (existingIdx < 0) {
                models.add(
                    0,
                    toAiModel(
                        id = defaultId,
                        displayName = defaultId,
                        status = ModelVerificationStatus.CONFIGURED_BY_USER,
                    ),
                )
            }
        }
        return models
    }

    private fun buildDescriptorList(entries: List<OpenAiModelEntry>, now: Long): List<ModelDescriptor> {
        val seen = linkedMapOf<String, ModelDescriptor>()
        entries.filter { it.id.isNotBlank() }.forEach { entry ->
            if (isUnsupportedMediaUtility(entry.id)) return@forEach
            val claims = inferCapabilities(entry.id, entry.supportedGenerationMethods)
            val inputs = buildSet {
                add(AIModality.TEXT)
                if (claims.any { it.capability == AICapability.VISION }) add(AIModality.IMAGE)
            }
            val outputs = buildSet {
                if (claims.any { it.capability == AICapability.EMBEDDING }) add(AIModality.EMBEDDING)
                if (claims.any { it.capability == AICapability.TEXT_GENERATION }) add(AIModality.TEXT)
            }.ifEmpty { setOf(AIModality.TEXT) }
            seen[entry.id] = ModelDescriptor(
                providerConnectionId = profile.id,
                modelId = entry.id,
                displayName = entry.displayName ?: entry.name ?: entry.id,
                contextWindow = entry.contextLength,
                maximumOutputTokens = entry.maxOutputTokens,
                inputModalities = inputs,
                outputModalities = outputs,
                capabilities = claims,
                discoveryTimestamp = now,
                verificationStatus = ModelVerificationStatus.REPORTED_BY_API,
            )
        }
        return seen.values.toList()
    }

    private fun toAiModel(
        id: String,
        displayName: String,
        maxContextTokens: Int? = null,
        maxOutputTokens: Int? = null,
        supportedMethods: List<String> = emptyList(),
        status: ModelVerificationStatus = ModelVerificationStatus.UNKNOWN,
    ): AIModel = AIModel(
        id = id,
        providerId = profile.id,
        displayName = displayName,
        capabilities = inferCapabilities(id, supportedMethods),
        maxContextTokens = maxContextTokens,
        maxOutputTokens = maxOutputTokens,
        verificationStatus = status,
    )

    private fun inferCapabilities(
        rawId: String,
        supportedMethods: List<String>,
    ): List<CapabilityClaim> {
        val id = rawId.lowercase()
        val claims = mutableListOf<CapabilityClaim>()
        if (supportedMethods.isNotEmpty()) {
            if ("embedContent" in supportedMethods || "batchEmbedContents" in supportedMethods) {
                claims += CapabilityClaim(AICapability.EMBEDDING, CapabilityEvidence.CONFIRMED_BY_API)
            }
            if ("generateContent" in supportedMethods) {
                claims += CapabilityClaim(AICapability.TEXT_GENERATION, CapabilityEvidence.CONFIRMED_BY_API)
                claims += CapabilityClaim(AICapability.CONTEXT_EXPLANATION, CapabilityEvidence.CONFIRMED_BY_API)
                claims += CapabilityClaim(AICapability.TEXT_TRANSLATION, CapabilityEvidence.INFERRED_FROM_NAME)
                claims += CapabilityClaim(AICapability.STREAMING, CapabilityEvidence.CONFIRMED_BY_API)
                if ("gemini" in id) {
                    claims += CapabilityClaim(AICapability.VISION, CapabilityEvidence.INFERRED_FROM_NAME)
                }
            }
            if (claims.isNotEmpty()) return claims.distinctBy { it.capability }
        }

        if (isEmbeddingModelId(id)) {
            claims += CapabilityClaim(AICapability.EMBEDDING, CapabilityEvidence.INFERRED_FROM_NAME)
            return claims
        }
        if (isRerankModelId(id)) {
            claims += CapabilityClaim(AICapability.RERANKING, CapabilityEvidence.INFERRED_FROM_NAME)
            return claims
        }
        claims += CHAT_CLAIMS
        if (profile.protocol != AiProviderProtocol.EVREN) {
            claims += CapabilityClaim(AICapability.STREAMING, CapabilityEvidence.INFERRED_FROM_NAME)
        }
        if (isLikelyVisionModelId(id)) {
            claims += CapabilityClaim(AICapability.VISION, CapabilityEvidence.INFERRED_FROM_NAME)
        }
        return claims.distinctBy { it.capability }
    }

    companion object {
        private val CHAT_CLAIMS = listOf(
            CapabilityClaim(AICapability.CONTEXT_EXPLANATION, CapabilityEvidence.INFERRED_FROM_NAME),
            CapabilityClaim(AICapability.TEXT_GENERATION, CapabilityEvidence.INFERRED_FROM_NAME),
            CapabilityClaim(AICapability.TEXT_TRANSLATION, CapabilityEvidence.INFERRED_FROM_NAME),
        )

        internal fun isEmbeddingModelId(lowerId: String): Boolean =
            "embedding" in lowerId || "embed" in lowerId || lowerId.startsWith("bge-") || lowerId.startsWith("nomic-embed")

        internal fun isRerankModelId(lowerId: String): Boolean =
            "rerank" in lowerId

        internal fun isLikelyVisionModelId(lowerId: String): Boolean =
            "gpt-4o" in lowerId ||
                "gpt-4.1" in lowerId ||
                "gpt-4.5" in lowerId ||
                "gpt-5" in lowerId ||
                "claude-3" in lowerId ||
                "claude-sonnet-4" in lowerId ||
                "claude-opus-4" in lowerId ||
                "claude-haiku-4" in lowerId ||
                "gemini-1.5" in lowerId ||
                "gemini-2" in lowerId ||
                "gemini-2.5" in lowerId ||
                "vision" in lowerId ||
                "-vl" in lowerId ||
                "llava" in lowerId ||
                "pixtral" in lowerId ||
                "gemma-3" in lowerId ||
                "gemma-4" in lowerId

        private fun isUnsupportedMediaUtility(rawId: String): Boolean {
            val id = rawId.lowercase()
            return id.contains("whisper") ||
                id.contains("tts") ||
                id.contains("dall-e") ||
                id.contains("gpt-image") ||
                id.contains("omni-moderation") ||
                id.contains("moderation") ||
                id.contains("transcribe") ||
                id.contains("realtime") ||
                id.contains("imagen") ||
                id.contains("veo") ||
                id.contains("sora")
        }

        private fun isNonChatUtilityModel(rawId: String, supportedMethods: List<String>): Boolean {
            val id = rawId.lowercase()
            if (supportedMethods.isNotEmpty() && "generateContent" !in supportedMethods) {
                return true
            }
            return isEmbeddingModelId(id) || isRerankModelId(id) || isUnsupportedMediaUtility(id)
        }
    }
}
