package com.lexpira.core.ai.domain.rag

import com.lexpira.core.ai.api.AICapability
import com.lexpira.core.ai.api.EmbeddingProvider
import com.lexpira.core.ai.api.EmbeddingRequest
import com.lexpira.core.ai.api.EmbeddingTaskHint
import com.lexpira.core.ai.api.TaskRouter
import com.lexpira.core.ai.api.TaskRoutingRequest
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.common.preferences.AiTaskType
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.AiUsageMetricsEntity
import com.lexpira.core.database.entity.EmbeddingProfileEntity
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

data class EmbeddingProfile(
    val profileId: String,
    val providerConnectionId: String,
    val modelId: String,
    val modelRevision: String,
    val dimensions: Int,
    val distanceMetric: String = "COSINE",
    val normalizationMethod: String = "L2",
    val taskEncoding: String = "default",
    val preprocessingVersion: Int = 1,
    val active: Boolean = true,
    val createdAt: Long = 0L,
) {
    fun toEntity(): EmbeddingProfileEntity = EmbeddingProfileEntity(
        profileId = profileId,
        providerConnectionId = providerConnectionId,
        modelId = modelId,
        modelRevision = modelRevision,
        dimensions = dimensions,
        distanceMetric = distanceMetric,
        normalizationMethod = normalizationMethod,
        taskEncoding = taskEncoding,
        preprocessingVersion = preprocessingVersion,
        active = active,
        createdAt = createdAt,
    )

    companion object {
        fun fromEntity(e: EmbeddingProfileEntity): EmbeddingProfile = EmbeddingProfile(
            profileId = e.profileId,
            providerConnectionId = e.providerConnectionId,
            modelId = e.modelId,
            modelRevision = e.modelRevision,
            dimensions = e.dimensions,
            distanceMetric = e.distanceMetric,
            normalizationMethod = e.normalizationMethod,
            taskEncoding = e.taskEncoding,
            preprocessingVersion = e.preprocessingVersion,
            active = e.active,
            createdAt = e.createdAt,
        )

        fun computeProfileId(
            providerConnectionId: String,
            modelId: String,
            modelRevision: String,
            dimensions: Int,
            distanceMetric: String = "COSINE",
            normalizationMethod: String = "L2",
            taskEncoding: String = "default",
            preprocessingVersion: Int = 1,
        ): String {
            val raw = "$providerConnectionId|$modelId|$modelRevision|$dimensions|$distanceMetric|$normalizationMethod|$taskEncoding|$preprocessingVersion"
            val hash = MessageDigest.getInstance("SHA-256")
                .digest(raw.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
                .take(16)
            return "emb-$hash"
        }
    }
}

data class EmbeddedBatch(
    val profile: EmbeddingProfile,
    val vectors: List<FloatArray>,
)

data class EmbeddingIndexResult(
    val profile: EmbeddingProfile,
    val totalChunks: Int,
    val newlyEmbedded: Int,
    val skippedCached: Int,
)

/**
 * Provider-independent embedding contract (Master Prompt §17).
 * Enforces strict profile isolation, resumable indexing, and explicit user authorization
 * before sending document corpora to remote embedding providers.
 */
interface EmbeddingEngine {
    suspend fun activeProfile(): EmbeddingProfile?
    suspend fun embedDocuments(texts: List<String>, explicitRemoteApproval: Boolean = false): AppResult<EmbeddedBatch>
    suspend fun embedQuery(query: String): AppResult<Pair<EmbeddingProfile, FloatArray>>
    suspend fun indexDocumentChunks(
        documentId: String,
        explicitRemoteApproval: Boolean = false,
        onProgress: ((completed: Int, total: Int) -> Unit)? = null,
    ): AppResult<EmbeddingIndexResult>
}

@Singleton
class DefaultEmbeddingEngine @Inject constructor(
    private val taskRouter: TaskRouter,
    private val database: LexpiraDatabase,
    private val vectorIndex: VectorIndex,
    private val preferencesStore: UserPreferenceSource,
    private val timeProvider: TimeProvider,
) : EmbeddingEngine {

    override suspend fun activeProfile(): EmbeddingProfile? =
        database.researchRagDao().activeEmbeddingProfile()?.let(EmbeddingProfile::fromEntity)

    override suspend fun embedDocuments(
        texts: List<String>,
        explicitRemoteApproval: Boolean,
    ): AppResult<EmbeddedBatch> {
        if (texts.isEmpty()) {
            return AppResult.Err(AppError.InvalidResponse("No texts supplied for embedding."))
        }
        val (provider, modelId) = when (val routed = resolveEmbeddingProvider()) {
            is AppResult.Ok -> routed.value
            is AppResult.Err -> return routed
        }
        val aiPrefs = preferencesStore.preferences.first().ai
        if (!provider.isLocalProvider && !explicitRemoteApproval && !aiPrefs.allowRemoteBulkEmbedding) {
            return AppResult.Err(
                AppError.FeatureUnavailable(
                    "Bulk remote embedding with '${provider.displayName}' requires explicit user approval in AI Settings or the embedding dialog.",
                ),
            )
        }
        val embeddingProvider = provider as EmbeddingProvider
        val started = timeProvider.nowMillis()
        val response = embeddingProvider.embed(
            EmbeddingRequest(
                providerId = provider.providerId,
                modelId = modelId,
                inputs = texts,
                taskHint = EmbeddingTaskHint.DOCUMENT,
            ),
        )
        return when (response) {
            is AppResult.Err -> {
                recordMetric(provider.providerId, modelId, started, null, response.error)
                response
            }
            is AppResult.Ok -> {
                val res = response.value
                recordMetric(provider.providerId, res.modelId, started, res.usage?.promptTokens, null)
                val profile = ensureAndActivateProfile(
                    providerConnectionId = provider.providerId,
                    modelId = res.modelId,
                    dimensions = res.dimensions,
                )
                AppResult.Ok(EmbeddedBatch(profile = profile, vectors = res.vectors))
            }
        }
    }

    override suspend fun embedQuery(query: String): AppResult<Pair<EmbeddingProfile, FloatArray>> {
        val clean = query.trim()
        if (clean.isEmpty()) {
            return AppResult.Err(AppError.InvalidResponse("Embedding query is empty."))
        }
        val (provider, modelId) = when (val routed = resolveEmbeddingProvider()) {
            is AppResult.Ok -> routed.value
            is AppResult.Err -> return routed
        }
        val embeddingProvider = provider as EmbeddingProvider
        val started = timeProvider.nowMillis()
        val response = embeddingProvider.embed(
            EmbeddingRequest(
                providerId = provider.providerId,
                modelId = modelId,
                inputs = listOf(clean),
                taskHint = EmbeddingTaskHint.QUERY,
            ),
        )
        return when (response) {
            is AppResult.Err -> {
                recordMetric(provider.providerId, modelId, started, null, response.error)
                response
            }
            is AppResult.Ok -> {
                val res = response.value
                val vector = res.vectors.firstOrNull()
                    ?: return AppResult.Err(AppError.InvalidResponse("Provider returned no query embedding vector."))
                recordMetric(provider.providerId, res.modelId, started, res.usage?.promptTokens, null)
                val profile = findOrCreateProfile(
                    providerConnectionId = provider.providerId,
                    modelId = res.modelId,
                    dimensions = res.dimensions,
                    activate = false,
                )
                AppResult.Ok(profile to vector)
            }
        }
    }

    override suspend fun indexDocumentChunks(
        documentId: String,
        explicitRemoteApproval: Boolean,
        onProgress: ((completed: Int, total: Int) -> Unit)?,
    ): AppResult<EmbeddingIndexResult> {
        val chunks = database.researchRagDao().chunksForDocument(documentId)
        if (chunks.isEmpty()) {
            return AppResult.Err(AppError.NotFound("No indexed research chunks found for document '$documentId'. Index the PDF first."))
        }
        val (provider, modelId) = when (val routed = resolveEmbeddingProvider()) {
            is AppResult.Ok -> routed.value
            is AppResult.Err -> return routed
        }
        val aiPrefs = preferencesStore.preferences.first().ai
        if (!provider.isLocalProvider && !explicitRemoteApproval && !aiPrefs.allowRemoteBulkEmbedding) {
            return AppResult.Err(
                AppError.FeatureUnavailable(
                    "Bulk remote embedding for '${provider.displayName}' requires explicit user authorization.",
                ),
            )
        }

        // Check existing matching profile to support resumable indexing across interruptions.
        val existingProfile = database.researchRagDao().allEmbeddingProfiles()
            .firstOrNull { it.providerConnectionId == provider.providerId && it.modelId == modelId }
        val existingHashesByChunk = if (existingProfile != null) {
            database.researchRagDao()
                .chunkEmbeddingsForProfileAndDocuments(existingProfile.profileId, listOf(documentId))
                .associate { it.chunkId to it.contentHash }
        } else {
            emptyMap()
        }

        val pending = chunks.filter { existingHashesByChunk[it.chunkId] != it.contentHash }
        val skipped = chunks.size - pending.size
        if (pending.isEmpty() && existingProfile != null) {
            database.researchRagDao().deactivateAllEmbeddingProfiles()
            database.researchRagDao().activateEmbeddingProfile(existingProfile.profileId)
            onProgress?.invoke(chunks.size, chunks.size)
            return AppResult.Ok(
                EmbeddingIndexResult(
                    profile = EmbeddingProfile.fromEntity(existingProfile.copy(active = true)),
                    totalChunks = chunks.size,
                    newlyEmbedded = 0,
                    skippedCached = skipped,
                ),
            )
        }

        var activeProfile: EmbeddingProfile? = existingProfile?.let(EmbeddingProfile::fromEntity)
        var newlyEmbedded = 0
        val batches = pending.chunked(MAX_BATCH_SIZE)

        for (batch in batches) {
            currentCoroutineContext().ensureActive()
            val batchRes = embedDocuments(
                texts = batch.map { it.text.take(MAX_EMBED_INPUT_CHARS) },
                explicitRemoteApproval = true, // Already authorized above for this indexing run
            )
            when (batchRes) {
                is AppResult.Err -> return batchRes
                is AppResult.Ok -> {
                    val profile = batchRes.value.profile
                    activeProfile = profile
                    val now = timeProvider.nowMillis()
                    val entries = batch.zip(batchRes.value.vectors).map { (chunk, vec) ->
                        VectorIndexEntry(
                            chunkId = chunk.chunkId,
                            documentId = chunk.documentId,
                            vector = vec,
                            contentHash = chunk.contentHash,
                            createdAt = now,
                        )
                    }
                    vectorIndex.upsertChunkVectors(profile.profileId, entries)
                    newlyEmbedded += entries.size
                    onProgress?.invoke(skipped + newlyEmbedded, chunks.size)
                }
            }
        }

        val finalProfile = activeProfile
            ?: return AppResult.Err(AppError.Unknown("Embedding completed without an active profile."))
        return AppResult.Ok(
            EmbeddingIndexResult(
                profile = finalProfile,
                totalChunks = chunks.size,
                newlyEmbedded = newlyEmbedded,
                skippedCached = skipped,
            ),
        )
    }

    private suspend fun resolveEmbeddingProvider(): AppResult<Pair<com.lexpira.core.ai.api.AIProvider, String>> {
        val routed = taskRouter.resolveCandidates(
            TaskRoutingRequest(
                taskType = AiTaskType.EMBEDDING,
                requiredCapability = AICapability.EMBEDDING,
            ),
        )
        return when (routed) {
            is AppResult.Err -> routed
            is AppResult.Ok -> {
                val first = routed.value.firstOrNull()
                    ?: return AppResult.Err(AppError.FeatureUnavailable("No embedding provider configured."))
                val modelId = first.modelId?.takeIf { it.isNotBlank() }
                    ?: return AppResult.Err(AppError.FeatureUnavailable("Select an embedding model for ${first.provider.displayName}."))
                if (first.provider !is EmbeddingProvider) {
                    return AppResult.Err(AppError.FeatureUnavailable("${first.provider.displayName} does not support embeddings."))
                }
                AppResult.Ok(first.provider to modelId)
            }
        }
    }

    private suspend fun ensureAndActivateProfile(
        providerConnectionId: String,
        modelId: String,
        dimensions: Int,
    ): EmbeddingProfile = findOrCreateProfile(
        providerConnectionId = providerConnectionId,
        modelId = modelId,
        dimensions = dimensions,
        activate = true,
    )

    private suspend fun findOrCreateProfile(
        providerConnectionId: String,
        modelId: String,
        dimensions: Int,
        activate: Boolean,
    ): EmbeddingProfile {
        val profileId = EmbeddingProfile.computeProfileId(
            providerConnectionId = providerConnectionId,
            modelId = modelId,
            modelRevision = "default",
            dimensions = dimensions,
        )
        val existing = database.researchRagDao().embeddingProfile(profileId)
        if (existing != null) {
            if (activate && !existing.active) {
                database.researchRagDao().deactivateAllEmbeddingProfiles()
                database.researchRagDao().activateEmbeddingProfile(profileId)
            }
            return EmbeddingProfile.fromEntity(existing.copy(active = activate || existing.active))
        }
        val created = EmbeddingProfile(
            profileId = profileId,
            providerConnectionId = providerConnectionId,
            modelId = modelId,
            modelRevision = "default",
            dimensions = dimensions,
            active = activate,
            createdAt = timeProvider.nowMillis(),
        )
        if (activate) {
            database.researchRagDao().deactivateAllEmbeddingProfiles()
        }
        database.researchRagDao().insertEmbeddingProfile(created.toEntity())
        return created
    }

    private suspend fun recordMetric(
        providerId: String,
        modelId: String,
        startedAt: Long,
        inputTokens: Int?,
        error: AppError?,
    ) {
        val now = timeProvider.nowMillis()
        database.aiV2MetricsDao().recordMetric(
            AiUsageMetricsEntity(
                providerConnectionId = providerId,
                modelId = modelId,
                taskType = AiTaskType.EMBEDDING.name,
                requestDurationMs = (now - startedAt).coerceAtLeast(0L),
                inputTokens = inputTokens,
                outputTokens = 0,
                errorType = error?.let { it::class.simpleName },
                cancelled = error is AppError.Cancelled,
                fallbackUsed = false,
                createdAt = now,
            ),
        )
    }

    companion object {
        private const val MAX_BATCH_SIZE = 16
        private const val MAX_EMBED_INPUT_CHARS = 6_000
    }
}
