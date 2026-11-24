package com.lexpira.core.ai.domain.rag

import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.ChunkEmbeddingEntity
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.sqrt

/**
 * Pure-Kotlin little-endian Float32 vector codec & similarity math.
 * Zero native `.so` dependencies -> 100% 16 KiB ELF compliant and identical on JVM/Android.
 */
object VectorMath {

    fun encodeFloat32(vector: FloatArray): ByteArray {
        val buf = ByteBuffer.allocate(vector.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (v in vector) buf.putFloat(v)
        return buf.array()
    }

    fun decodeFloat32(bytes: ByteArray): FloatArray {
        if (bytes.isEmpty() || bytes.size % 4 != 0) return FloatArray(0)
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val out = FloatArray(bytes.size / 4)
        for (i in out.indices) out[i] = buf.float
        return out
    }

    fun l2Normalize(vector: FloatArray): FloatArray {
        var sumSq = 0.0
        for (v in vector) sumSq += v.toDouble() * v.toDouble()
        val norm = sqrt(sumSq)
        if (norm <= 1e-12) return vector.copyOf()
        val out = FloatArray(vector.size)
        val inv = (1.0 / norm).toFloat()
        for (i in vector.indices) out[i] = vector[i] * inv
        return out
    }

    fun dotProduct(a: FloatArray, b: FloatArray): Double {
        require(a.size == b.size) { "Vector dimension mismatch: ${a.size} vs ${b.size}" }
        var sum = 0.0
        for (i in a.indices) sum += a[i].toDouble() * b[i].toDouble()
        return sum
    }

    fun cosineSimilarity(a: FloatArray, b: FloatArray): Double {
        require(a.size == b.size) { "Vector dimension mismatch: ${a.size} vs ${b.size}" }
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in a.indices) {
            val av = a[i].toDouble()
            val bv = b[i].toDouble()
            dot += av * bv
            normA += av * av
            normB += bv * bv
        }
        val denom = sqrt(normA) * sqrt(normB)
        return if (denom <= 1e-12) 0.0 else (dot / denom).coerceIn(-1.0, 1.0)
    }

    fun negativeSquaredL2(a: FloatArray, b: FloatArray): Double {
        require(a.size == b.size) { "Vector dimension mismatch: ${a.size} vs ${b.size}" }
        var distSq = 0.0
        for (i in a.indices) {
            val d = a[i].toDouble() - b[i].toDouble()
            distSq += d * d
        }
        return -distSq
    }
}

data class VectorIndexEntry(
    val chunkId: String,
    val documentId: String?,
    val vector: FloatArray,
    val contentHash: String,
    val createdAt: Long,
)

data class VectorSearchHit(
    val chunkId: String,
    val documentId: String?,
    val score: Double,
)

/**
 * Replaceable vector storage abstraction (see `docs/research/android-vector-index-options.md`).
 * Strictly isolated by [profileId]; incompatible profiles or dimensions are never compared.
 */
interface VectorIndex {
    suspend fun upsertChunkVectors(profileId: String, entries: List<VectorIndexEntry>)
    suspend fun deleteByDocument(profileId: String, documentId: String)
    suspend fun deleteByProfile(profileId: String)
    suspend fun countForProfile(profileId: String): Int
    suspend fun search(
        profileId: String,
        queryVector: FloatArray,
        topK: Int,
        documentIds: Set<String>? = null,
    ): List<VectorSearchHit>
}

/**
 * Default Room-backed exact vector index (`chunk_embeddings` BLOBs).
 * Zero native dependencies, ACID persistence, immediate delete/update support,
 * and strict profile + dimensionality verification on every query.
 */
@Singleton
class RoomExactVectorIndex @Inject constructor(
    private val database: LexpiraDatabase,
) : VectorIndex {

    override suspend fun upsertChunkVectors(profileId: String, entries: List<VectorIndexEntry>) {
        if (entries.isEmpty()) return
        val profile = database.researchRagDao().embeddingProfile(profileId)
            ?: throw IllegalStateException("Embedding profile '$profileId' does not exist.")
        val normalize = profile.normalizationMethod.equals("L2", ignoreCase = true)
        val entities = entries.map { entry ->
            require(entry.vector.size == profile.dimensions) {
                "Vector dimensions (${entry.vector.size}) do not match profile '$profileId' (${profile.dimensions})."
            }
            val finalVec = if (normalize) VectorMath.l2Normalize(entry.vector) else entry.vector
            ChunkEmbeddingEntity(
                embeddingId = "$profileId:${entry.chunkId}",
                profileId = profileId,
                chunkId = entry.chunkId,
                documentId = entry.documentId,
                dimensions = profile.dimensions,
                vectorBlob = VectorMath.encodeFloat32(finalVec),
                contentHash = entry.contentHash,
                createdAt = entry.createdAt,
            )
        }
        database.researchRagDao().upsertChunkEmbeddings(entities)
    }

    override suspend fun deleteByDocument(profileId: String, documentId: String) {
        database.researchRagDao().deleteChunkEmbeddingsForDocument(profileId, documentId)
    }

    override suspend fun deleteByProfile(profileId: String) {
        database.researchRagDao().deleteChunkEmbeddingsForProfile(profileId)
    }

    override suspend fun countForProfile(profileId: String): Int =
        database.researchRagDao().chunkEmbeddingCount(profileId)

    override suspend fun search(
        profileId: String,
        queryVector: FloatArray,
        topK: Int,
        documentIds: Set<String>?,
    ): List<VectorSearchHit> {
        if (topK <= 0 || queryVector.isEmpty()) return emptyList()
        val profile = database.researchRagDao().embeddingProfile(profileId) ?: return emptyList()
        if (queryVector.size != profile.dimensions) {
            throw IllegalArgumentException(
                "Query vector dimensions (${queryVector.size}) do not match profile '$profileId' (${profile.dimensions}).",
            )
        }
        val rows = if (documentIds.isNullOrEmpty()) {
            database.researchRagDao().chunkEmbeddingsForProfile(profileId)
        } else {
            database.researchRagDao().chunkEmbeddingsForProfileAndDocuments(profileId, documentIds.toList())
        }
        if (rows.isEmpty()) return emptyList()

        val metric = profile.distanceMetric.uppercase()
        val preparedQuery = if (profile.normalizationMethod.equals("L2", ignoreCase = true)) {
            VectorMath.l2Normalize(queryVector)
        } else {
            queryVector
        }

        val scored = ArrayList<VectorSearchHit>(rows.size)
        for (row in rows) {
            if (row.dimensions != profile.dimensions) continue
            val candidate = VectorMath.decodeFloat32(row.vectorBlob)
            if (candidate.size != profile.dimensions) continue
            val score = when (metric) {
                "DOT" -> VectorMath.dotProduct(preparedQuery, candidate)
                "L2" -> VectorMath.negativeSquaredL2(preparedQuery, candidate)
                else -> VectorMath.cosineSimilarity(preparedQuery, candidate)
            }
            scored += VectorSearchHit(
                chunkId = row.chunkId,
                documentId = row.documentId,
                score = score,
            )
        }
        return scored.sortedByDescending { it.score }.take(topK)
    }
}
