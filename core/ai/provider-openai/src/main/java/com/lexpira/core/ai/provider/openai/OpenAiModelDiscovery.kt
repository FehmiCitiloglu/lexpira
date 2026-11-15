package com.lexpira.core.ai.provider.openai

import com.lexpira.core.ai.api.AICapability
import com.lexpira.core.ai.api.AIModel
import com.lexpira.core.ai.api.AIModelDiscovery
import com.lexpira.core.ai.api.CapabilityClaim
import com.lexpira.core.ai.api.CapabilityEvidence
import com.lexpira.core.ai.api.ModelRefreshResult
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.common.preferences.AiProviderProfile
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
                val mapped = buildModelList(remote.value)
                if (mapped.isEmpty()) {
                    fallbackSnapshotResult(note = "empty_remote_list")
                } else {
                    val fresh = ModelRefreshResult(
                        models = mapped,
                        refreshedAtMillis = timeProvider.nowMillis(),
                    )
                    snapshot = fresh
                    AppResult.Ok(fresh)
                }
            }
            is AppResult.Err -> {
                val err = remote.error
                // Some OpenAI-compatible gateways do not expose GET /models or restrict it; allow configured default model.
                val canFallback = (err is AppError.Http && (err.code == 404 || err.code == 405 || err.code == 501 || (!profile.isBuiltInPreset && err.code == 403)))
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
        val fresh = ModelRefreshResult(
            models = listOf(toAiModel(id = defaultId, displayName = defaultId)),
            refreshedAtMillis = timeProvider.nowMillis(),
        )
        snapshot = fresh
        return AppResult.Ok(fresh)
    }

    private fun buildModelList(entries: List<OpenAiModelEntry>): List<AIModel> {
        val models = entries
            .filter { it.id.isNotBlank() }
            .filterNot { isNonChatUtilityModel(it.id) }
            .distinctBy { it.id }
            .map { entry ->
                toAiModel(
                    id = entry.id,
                    displayName = entry.displayName ?: entry.name ?: entry.id,
                    maxContextTokens = entry.contextLength,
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
                models.add(0, toAiModel(id = defaultId, displayName = defaultId))
            }
        }
        return models
    }

    private fun toAiModel(
        id: String,
        displayName: String,
        maxContextTokens: Int? = null,
    ): AIModel = AIModel(
        id = id,
        providerId = profile.id,
        displayName = displayName,
        capabilities = CHAT_CLAIMS,
        maxContextTokens = maxContextTokens,
    )

    companion object {
        private val CHAT_CLAIMS = listOf(
            CapabilityClaim(AICapability.CONTEXT_EXPLANATION, CapabilityEvidence.INFERRED_FROM_NAME),
            CapabilityClaim(AICapability.TEXT_GENERATION, CapabilityEvidence.INFERRED_FROM_NAME),
            CapabilityClaim(AICapability.TEXT_TRANSLATION, CapabilityEvidence.INFERRED_FROM_NAME),
        )

        private fun isNonChatUtilityModel(rawId: String): Boolean {
            val id = rawId.lowercase()
            return "embedding" in id ||
                id.contains("whisper") ||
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
    }
}
