package com.lexpira.core.ai.domain.rag

import com.lexpira.core.database.LexpiraDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.ln
import kotlin.math.sqrt

data class RelatedNoteCandidate(
    val annotationId: String,
    val title: String,
    val body: String,
    val quote: String? = null,
    val documentId: String? = null,
    val tags: List<String> = emptyList(),
)

data class RelatedNoteSuggestion(
    val annotationId: String,
    val title: String,
    val documentId: String?,
    val score: Double,
    val sharedTerms: List<String>,
    val method: RelatedNoteMethod,
)

enum class RelatedNoteMethod {
    OFFLINE_TFIDF_COSINE,
    HYBRID_TFIDF_AND_EMBEDDING,
}

/**
 * Local-first related notes recommender:
 * - Default mode is 100% offline using Unicode-aware TF-IDF cosine similarity (English + Turkish).
 * - When dense `note_embeddings` exist under the active [EmbeddingProfile], optionally blends
 *   dense cosine similarity with offline TF-IDF via Reciprocal Rank Fusion.
 */
@Singleton
class RelatedNotesEngine @Inject constructor(
    private val database: LexpiraDatabase,
) {

    suspend fun findRelatedNotes(
        sourceAnnotationId: String,
        limit: Int = 6,
    ): List<RelatedNoteSuggestion> = withContext(Dispatchers.IO) {
        val allRows = database.annotationDao().withAnchorsAll(includeDeleted = false)
        val candidates = allRows.map { row ->
            val ann = row.annotation
            val tagNames = database.tagDao().tagsFor(ann.annotationId).map { it.name }
            RelatedNoteCandidate(
                annotationId = ann.annotationId,
                title = ann.title?.takeIf { it.isNotBlank() }
                    ?: row.anchors.firstOrNull()?.selectedText?.take(60)
                    ?: ann.content?.take(60)
                    ?: "Note",
                body = ann.content.orEmpty(),
                quote = row.anchors.firstOrNull()?.selectedText,
                documentId = ann.documentId,
                tags = tagNames,
            )
        }

        // Check optional dense note embeddings under active profile
        val activeProfile = database.researchRagDao().activeEmbeddingProfile()
        val denseByAnnotation = if (activeProfile != null) {
            database.researchRagDao()
                .noteEmbeddingsForProfile(activeProfile.profileId)
                .filter { it.dimensions == activeProfile.dimensions }
                .associate { it.annotationId to VectorMath.decodeFloat32(it.vectorBlob) }
        } else {
            emptyMap()
        }

        rankRelatedNotes(
            sourceAnnotationId = sourceAnnotationId,
            candidates = candidates,
            denseEmbeddings = denseByAnnotation,
            limit = limit,
        )
    }

    companion object {
        private val NON_WORD = Regex("[^\\p{L}\\p{N}]+")
        private val STOP_WORDS = setOf(
            "the", "and", "for", "that", "this", "with", "from", "are", "was", "were", "have", "has",
            "not", "but", "into", "their", "which", "about", "also", "more", "than", "been", "such",
            "bir", "ve", "ile", "için", "bu", "şu", "daha", "olan", "olarak", "gibi", "ancak", "fakat",
        )

        fun rankRelatedNotes(
            sourceAnnotationId: String,
            candidates: List<RelatedNoteCandidate>,
            denseEmbeddings: Map<String, FloatArray> = emptyMap(),
            limit: Int = 6,
            minScore: Double = 0.05,
        ): List<RelatedNoteSuggestion> {
            val source = candidates.firstOrNull { it.annotationId == sourceAnnotationId } ?: return emptyList()
            val others = candidates.filter { it.annotationId != sourceAnnotationId }
            if (others.isEmpty()) return emptyList()

            val allDocs = listOf(source) + others
            val tokenLists = allDocs.map { doc -> tokenize(doc) }
            val n = allDocs.size.toDouble()

            val df = HashMap<String, Int>()
            tokenLists.forEach { tokens ->
                tokens.distinct().forEach { term -> df[term] = (df[term] ?: 0) + 1 }
            }

            fun toTfIdf(tokens: List<String>): Map<String, Double> {
                if (tokens.isEmpty()) return emptyMap()
                val counts = HashMap<String, Int>()
                tokens.forEach { counts[it] = (counts[it] ?: 0) + 1 }
                val total = tokens.size.toDouble()
                val vec = HashMap<String, Double>(counts.size)
                counts.forEach { (term, cnt) ->
                    val idf = ln((n + 1.0) / ((df[term] ?: 0) + 1.0)) + 1.0
                    vec[term] = (cnt / total) * idf
                }
                return vec
            }

            val sourceVec = toTfIdf(tokenLists[0])
            val sourceDense = denseEmbeddings[sourceAnnotationId]

            val lexicalScored = others.mapIndexed { idx, candidate ->
                val vec = toTfIdf(tokenLists[idx + 1])
                val cos = sparseCosine(sourceVec, vec)
                val shared = sourceVec.keys.intersect(vec.keys)
                    .sortedByDescending { (sourceVec[it] ?: 0.0) * (vec[it] ?: 0.0) }
                    .take(5)
                Triple(candidate, cos, shared)
            }.sortedByDescending { it.second }

            val hasUsableDense = sourceDense != null &&
                others.any { denseEmbeddings[it.annotationId]?.size == sourceDense.size }

            if (!hasUsableDense) {
                return lexicalScored
                    .filter { it.second >= minScore }
                    .take(limit)
                    .map { (cand, score, shared) ->
                        RelatedNoteSuggestion(
                            annotationId = cand.annotationId,
                            title = cand.title,
                            documentId = cand.documentId,
                            score = score,
                            sharedTerms = shared,
                            method = RelatedNoteMethod.OFFLINE_TFIDF_COSINE,
                        )
                    }
            }

            val sourceDenseVec = sourceDense ?: return lexicalScored
                .filter { it.second >= minScore }
                .take(limit)
                .map { (cand, score, shared) ->
                    RelatedNoteSuggestion(
                        annotationId = cand.annotationId,
                        title = cand.title,
                        documentId = cand.documentId,
                        score = score,
                        sharedTerms = shared,
                        method = RelatedNoteMethod.OFFLINE_TFIDF_COSINE,
                    )
                }
            val lexRank = lexicalScored.mapIndexed { idx, triple -> triple.first.annotationId to (idx + 1) }.toMap()
            val denseScored = others.mapNotNull { cand ->
                val vec = denseEmbeddings[cand.annotationId] ?: return@mapNotNull null
                if (vec.size != sourceDenseVec.size) return@mapNotNull null
                cand.annotationId to VectorMath.cosineSimilarity(sourceDenseVec, vec)
            }.sortedByDescending { it.second }
            val denseRank = denseScored.mapIndexed { idx, pair -> pair.first to (idx + 1) }.toMap()
            val sharedById = lexicalScored.associate { it.first.annotationId to it.third }
            val lexScoreById = lexicalScored.associate { it.first.annotationId to it.second }
            val denseScoreById = denseScored.toMap()

            return others.mapNotNull { cand ->
                val lr = lexRank[cand.annotationId]
                val dr = denseRank[cand.annotationId]
                val lexScore = lexScoreById[cand.annotationId] ?: 0.0
                val dScore = denseScoreById[cand.annotationId] ?: 0.0
                if (lexScore < minScore && dScore < 0.25) return@mapNotNull null
                val rrf = HybridRetrievalEngine.reciprocalRankFusion(lr, dr)
                RelatedNoteSuggestion(
                    annotationId = cand.annotationId,
                    title = cand.title,
                    documentId = cand.documentId,
                    score = rrf,
                    sharedTerms = sharedById[cand.annotationId].orEmpty(),
                    method = RelatedNoteMethod.HYBRID_TFIDF_AND_EMBEDDING,
                )
            }.sortedByDescending { it.score }.take(limit)
        }

        private fun tokenize(cand: RelatedNoteCandidate): List<String> {
            val combined = buildString {
                append(cand.title).append(' ')
                append(cand.title).append(' ') // mild title weight
                cand.tags.forEach { append(it).append(' ').append(it).append(' ') }
                cand.quote?.let { append(it).append(' ') }
                append(cand.body)
            }
            return combined.lowercase(Locale.ROOT)
                .split(NON_WORD)
                .filter { it.length >= 3 && it !in STOP_WORDS }
        }

        private fun sparseCosine(a: Map<String, Double>, b: Map<String, Double>): Double {
            if (a.isEmpty() || b.isEmpty()) return 0.0
            var dot = 0.0
            var normA = 0.0
            var normB = 0.0
            a.forEach { (k, v) ->
                normA += v * v
                b[k]?.let { dot += v * it }
            }
            b.values.forEach { normB += it * it }
            val denom = sqrt(normA) * sqrt(normB)
            return if (denom <= 1e-12) 0.0 else (dot / denom).coerceIn(0.0, 1.0)
        }
    }
}
