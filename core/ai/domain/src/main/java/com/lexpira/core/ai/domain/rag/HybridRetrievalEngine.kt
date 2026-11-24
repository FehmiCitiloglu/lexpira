package com.lexpira.core.ai.domain.rag

import com.lexpira.core.ai.api.AICapability
import com.lexpira.core.ai.api.RerankDocument
import com.lexpira.core.ai.api.RerankRequest
import com.lexpira.core.ai.api.RerankingProvider
import com.lexpira.core.ai.api.TaskRouter
import com.lexpira.core.ai.api.TaskRoutingRequest
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.common.preferences.AiTaskType
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.AiUsageMetricsEntity
import com.lexpira.core.database.entity.ResearchChunkEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.ln

data class RetrievalScope(
    val documentIds: Set<String>? = null,
    val pageRange: IntRange? = null,
    val collectionId: String? = null,
    val tagIds: Set<String>? = null,
    val domainHints: Set<String>? = null,
    val includePdfText: Boolean = true,
    val includeNotes: Boolean = true,
    val allowDenseRetrieval: Boolean = true,
    val allowReranking: Boolean = true,
)

data class RetrievedEvidence(
    val chunk: ResearchChunkEntity,
    val documentTitle: String,
    val sparseRank: Int?,
    val denseRank: Int?,
    val bm25Score: Double?,
    val denseScore: Double?,
    val rrfScore: Double,
    val rerankScore: Float?,
    val finalScore: Double,
)

data class HybridRetrievalReport(
    val query: String,
    val evidence: List<RetrievedEvidence>,
    val usedDense: Boolean,
    val usedReranker: Boolean,
    val denseProfileId: String?,
    val rerankerModelId: String?,
    val rerankerFallbackReason: String?,
    val latencyMs: Long,
)

/**
 * Hybrid Academic RAG retrieval engine (Master Prompt §16, §19, §20):
 * 1. Local sparse retrieval (`research_chunks_fts` + Okapi BM25 scoring, 100% offline).
 * 2. Optional dense vector retrieval over the active matching [EmbeddingProfile].
 * 3. Reciprocal Rank Fusion (`1 / (k + rank)`, never raw score addition).
 * 4. Content-hash & page-overlap deduplication.
 * 5. Scope enforcement (document, collection, tags, academic domain, notes-only vs PDF).
 * 6. Optional dedicated [RerankingProvider] with documented non-reranked RRF fallback.
 */
@Singleton
class HybridRetrievalEngine @Inject constructor(
    private val database: LexpiraDatabase,
    private val vectorIndex: VectorIndex,
    private val embeddingEngine: EmbeddingEngine,
    private val taskRouter: TaskRouter,
    private val timeProvider: TimeProvider,
) {

    suspend fun retrieve(
        query: String,
        scope: RetrievalScope = RetrievalScope(),
        topK: Int = 8,
    ): HybridRetrievalReport = withContext(Dispatchers.IO) {
        val started = timeProvider.nowMillis()
        val trimmedQuery = query.trim()
        if (trimmedQuery.isEmpty() || topK <= 0) {
            return@withContext HybridRetrievalReport(
                query = trimmedQuery,
                evidence = emptyList(),
                usedDense = false,
                usedReranker = false,
                denseProfileId = null,
                rerankerModelId = null,
                rerankerFallbackReason = null,
                latencyMs = 0L,
            )
        }

        val resolvedDocIds = resolveScopedDocumentIds(scope)
        val allowedAnnotationIds = resolveScopedAnnotationIds(scope)
        val candidateLimit = (topK * 5).coerceIn(24, 80)

        // 1. Sparse FTS + Okapi BM25 ranking (always works 100% offline).
        // When explicitly scoped to specific page(s) of a single document (e.g. "Page 21"),
        // read that page range directly from SQLite so large books (1000+ pages) never drop
        // open-page chunks behind global FTS LIMIT truncation, and meta-prompts such as
        // "summarize this page" or cross-lingual queries still receive the page's passages.
        val singleDocPageScoped = scope.pageRange != null && resolvedDocIds?.size == 1
        val sparseChunks = if (singleDocPageScoped) {
            val docId = resolvedDocIds!!.first()
            val range = scope.pageRange!!
            database.researchRagDao()
                .chunksForDocumentInPageRange(docId, range.first, range.last)
                .filter { passesScope(it, resolvedDocIds, allowedAnnotationIds, scope) }
        } else {
            fetchSparseCandidates(trimmedQuery, resolvedDocIds, candidateLimit)
                .filter { passesScope(it, resolvedDocIds, allowedAnnotationIds, scope) }
        }
        val bm25Ranked = rankWithBm25(trimmedQuery, sparseChunks)
        val sparseRankById = bm25Ranked.mapIndexed { idx, (chunk, score) -> chunk.chunkId to (idx + 1 to score) }.toMap()

        // 2. Optional Dense Vector retrieval (only if active profile & matching embedding model available)
        var usedDense = false
        var denseProfileId: String? = null
        val denseRankById = LinkedHashMap<String, Pair<Int, Double>>()
        val denseChunksById = HashMap<String, ResearchChunkEntity>()

        if (scope.allowDenseRetrieval) {
            val activeProfile = embeddingEngine.activeProfile()
            if (activeProfile != null && vectorIndex.countForProfile(activeProfile.profileId) > 0) {
                when (val queryEmb = embeddingEngine.embedQuery(trimmedQuery)) {
                    is AppResult.Ok -> {
                        val (queryProfile, queryVec) = queryEmb.value
                        // Never compare vectors across incompatible embedding profiles!
                        if (queryProfile.profileId == activeProfile.profileId && queryVec.size == activeProfile.dimensions) {
                            val hits = vectorIndex.search(
                                profileId = activeProfile.profileId,
                                queryVector = queryVec,
                                topK = candidateLimit,
                                documentIds = resolvedDocIds,
                            )
                            if (hits.isNotEmpty()) {
                                val loaded = database.researchRagDao()
                                    .chunksByIds(hits.map { it.chunkId })
                                    .filter { passesScope(it, resolvedDocIds, allowedAnnotationIds, scope) }
                                    .associateBy { it.chunkId }
                                var rank = 1
                                hits.forEach { hit ->
                                    val chunk = loaded[hit.chunkId] ?: return@forEach
                                    denseChunksById[chunk.chunkId] = chunk
                                    denseRankById[chunk.chunkId] = rank to hit.score
                                    rank++
                                }
                                if (denseRankById.isNotEmpty()) {
                                    usedDense = true
                                    denseProfileId = activeProfile.profileId
                                }
                            }
                        }
                    }
                    is AppResult.Err -> Unit // Clean sparse-only fallback when offline / unconfigured
                }
            }
        }

        // 3. Reciprocal Rank Fusion (RRF, k = 60) — never adds unscaled BM25 & cosine scores!
        val allChunksById = LinkedHashMap<String, ResearchChunkEntity>()
        bm25Ranked.forEach { (chunk, _) -> allChunksById[chunk.chunkId] = chunk }
        denseChunksById.forEach { (id, chunk) -> allChunksById.putIfAbsent(id, chunk) }

        val fused = allChunksById.values.map { chunk ->
            val sparseInfo = sparseRankById[chunk.chunkId]
            val denseInfo = denseRankById[chunk.chunkId]
            val rrf = reciprocalRankFusion(
                sparseRank = sparseInfo?.first,
                denseRank = denseInfo?.first,
                k = RRF_K,
            )
            FusedCandidate(
                chunk = chunk,
                sparseRank = sparseInfo?.first,
                denseRank = denseInfo?.first,
                bm25Score = sparseInfo?.second,
                denseScore = denseInfo?.second,
                rrfScore = rrf,
            )
        }.sortedByDescending { it.rrfScore }

        // 4. Deduplication (exact contentHash & high overlap on same document+page)
        val deduplicated = deduplicateCandidates(fused).take((topK * 3).coerceAtLeast(topK))

        // 5. Optional Dedicated Reranking (with documented fallback to RRF)
        var usedReranker = false
        var rerankerModelId: String? = null
        var rerankerFallbackReason: String? = null
        var finalOrdered: List<Pair<FusedCandidate, Float?>> = deduplicated.map { it to null }

        if (scope.allowReranking && deduplicated.size > 1) {
            when (val routed = taskRouter.resolveCandidates(
                TaskRoutingRequest(
                    taskType = AiTaskType.RERANKING,
                    requiredCapability = AICapability.RERANKING,
                ),
            )) {
                is AppResult.Err -> {
                    rerankerFallbackReason = "reranker_not_configured"
                }
                is AppResult.Ok -> {
                    val candidateRoute = routed.value.firstOrNull()
                    val reranker = candidateRoute?.provider as? RerankingProvider
                    val modelId = candidateRoute?.modelId
                    if (reranker != null && !modelId.isNullOrBlank()) {
                        val rerankStart = timeProvider.nowMillis()
                        val rerankRes = reranker.rerank(
                            RerankRequest(
                                providerId = reranker.providerId,
                                modelId = modelId,
                                query = trimmedQuery,
                                documents = deduplicated.map { RerankDocument(it.chunk.chunkId, it.chunk.text.take(2_500)) },
                                topN = topK,
                            ),
                        )
                        val rerankDuration = (timeProvider.nowMillis() - rerankStart).coerceAtLeast(0L)
                        when (rerankRes) {
                            is AppResult.Ok -> {
                                val scoreById = rerankRes.value.results.associate { it.id to it.score }
                                if (scoreById.isNotEmpty()) {
                                    usedReranker = true
                                    rerankerModelId = rerankRes.value.modelId
                                    finalOrdered = deduplicated
                                        .map { cand -> cand to scoreById[cand.chunk.chunkId] }
                                        .sortedWith(
                                            compareByDescending<Pair<FusedCandidate, Float?>> { it.second != null }
                                                .thenByDescending { it.second?.toDouble() ?: it.first.rrfScore },
                                        )
                                } else {
                                    rerankerFallbackReason = "reranker_empty_results"
                                }
                                database.aiV2MetricsDao().recordMetric(
                                    AiUsageMetricsEntity(
                                        providerConnectionId = reranker.providerId,
                                        modelId = rerankRes.value.modelId,
                                        taskType = AiTaskType.RERANKING.name,
                                        requestDurationMs = rerankDuration,
                                        createdAt = timeProvider.nowMillis(),
                                    ),
                                )
                            }
                            is AppResult.Err -> {
                                rerankerFallbackReason = "reranker_error:${rerankRes.error::class.simpleName}"
                                database.aiV2MetricsDao().recordMetric(
                                    AiUsageMetricsEntity(
                                        providerConnectionId = reranker.providerId,
                                        modelId = modelId,
                                        taskType = AiTaskType.RERANKING.name,
                                        requestDurationMs = rerankDuration,
                                        errorType = rerankRes.error::class.simpleName,
                                        cancelled = rerankRes.error is AppError.Cancelled,
                                        createdAt = timeProvider.nowMillis(),
                                    ),
                                )
                            }
                        }
                    } else {
                        rerankerFallbackReason = "reranker_not_configured"
                    }
                }
            }
        }

        val docTitleCache = HashMap<String, String>()
        val results = finalOrdered.take(topK).map { (cand, rerankScore) ->
            val docId = cand.chunk.documentId
            val title = if (docId == null) {
                "Research Note"
            } else {
                docTitleCache.getOrPut(docId) {
                    database.documentDao().getById(docId)?.title ?: docId
                }
            }
            RetrievedEvidence(
                chunk = cand.chunk,
                documentTitle = title,
                sparseRank = cand.sparseRank,
                denseRank = cand.denseRank,
                bm25Score = cand.bm25Score,
                denseScore = cand.denseScore,
                rrfScore = cand.rrfScore,
                rerankScore = rerankScore,
                finalScore = rerankScore?.toDouble() ?: cand.rrfScore,
            )
        }

        HybridRetrievalReport(
            query = trimmedQuery,
            evidence = results,
            usedDense = usedDense,
            usedReranker = usedReranker,
            denseProfileId = denseProfileId,
            rerankerModelId = rerankerModelId,
            rerankerFallbackReason = rerankerFallbackReason,
            latencyMs = (timeProvider.nowMillis() - started).coerceAtLeast(0L),
        )
    }

    private suspend fun fetchSparseCandidates(
        rawQuery: String,
        scopedDocIds: Set<String>?,
        limit: Int,
    ): List<ResearchChunkEntity> {
        val ftsQuery = buildSafeFtsQuery(rawQuery)
        val ftsHits = if (ftsQuery != null) {
            runCatching {
                if (scopedDocIds.isNullOrEmpty()) {
                    database.researchRagDao().searchChunksFts(ftsQuery, limit)
                } else {
                    database.researchRagDao().searchChunksFtsInDocuments(scopedDocIds.toList(), ftsQuery, limit)
                }
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        val loaded = if (ftsHits.isNotEmpty()) {
            database.researchRagDao().chunksByIds(ftsHits.map { it.chunkId }.distinct())
        } else {
            emptyList()
        }
        if (loaded.isNotEmpty()) return loaded

        // Fallback scan for punctuation-heavy queries or short/stemmed tokens when scoped to specific docs.
        val fallbackPool = if (!scopedDocIds.isNullOrEmpty()) {
            database.researchRagDao().chunksForDocuments(scopedDocIds.toList()).take(400)
        } else {
            database.researchRagDao().chunksBySourceTypes(
                listOf("PDF_TEXT", "OCR_TEXT", "HIGHLIGHT", "COMMENT", "MARGIN_NOTE", "RESEARCH_NOTE", "QUOTATION"),
                limit = 400,
            )
        }
        val qTokens = extractSearchTerms(rawQuery).toSet()
        if (qTokens.isEmpty()) return emptyList()
        return fallbackPool.filter { chunk ->
            val chunkTokens = tokenizeUnicode(chunk.text).toSet()
            qTokens.any { qt -> chunkTokens.any { ct -> ct == qt || ct.startsWith(qt) } }
        }
    }

    private suspend fun resolveScopedDocumentIds(scope: RetrievalScope): Set<String>? {
        var result = scope.documentIds
        if (!scope.domainHints.isNullOrEmpty()) {
            val wanted = scope.domainHints.map { it.trim().lowercase(Locale.ROOT) }.toSet()
            val allMeta = database.documentMetadataDao().getAll()
            val matching = allMeta
                .filter { meta -> meta.domainHint?.trim()?.lowercase(Locale.ROOT) in wanted }
                .map { it.documentId }
                .toSet()
            result = if (result == null) matching else result.intersect(matching)
        }
        return result
    }

    private suspend fun resolveScopedAnnotationIds(scope: RetrievalScope): Set<String>? {
        var allowed: Set<String>? = null
        if (!scope.collectionId.isNullOrBlank()) {
            val colIds = database.researchRagDao().annotationIdsInCollection(scope.collectionId).toSet()
            allowed = colIds
        }
        if (!scope.tagIds.isNullOrEmpty()) {
            val tagged = database.researchRagDao().annotationIdsWithTags(scope.tagIds.toList()).toSet()
            allowed = if (allowed == null) tagged else allowed.intersect(tagged)
        }
        return allowed
    }

    private fun passesScope(
        chunk: ResearchChunkEntity,
        scopedDocIds: Set<String>?,
        scopedAnnotationIds: Set<String>?,
        scope: RetrievalScope,
    ): Boolean {
        val isPdfSource = chunk.sourceType == "PDF_TEXT" || chunk.sourceType == "OCR_TEXT"
        if (isPdfSource && !scope.includePdfText) return false
        if (scope.pageRange != null && chunk.primaryPageIndex !in scope.pageRange) return false
        if (!isPdfSource && !scope.includeNotes) return false
        if (scopedDocIds != null) {
            if (chunk.documentId == null || chunk.documentId !in scopedDocIds) return false
        }
        if (scopedAnnotationIds != null) {
            if (isPdfSource) {
                // Keep PDF chunks only if scopedDocIds matches; for annotation-level collection/tag filter, restrict to matching annotations.
                return false
            }
            if (chunk.sourceEntityId == null || chunk.sourceEntityId !in scopedAnnotationIds) return false
        }
        return true
    }

    private fun deduplicateCandidates(sorted: List<FusedCandidate>): List<FusedCandidate> {
        val kept = mutableListOf<FusedCandidate>()
        val seenHashes = HashSet<String>()
        for (cand in sorted) {
            if (!seenHashes.add(cand.chunk.contentHash)) continue
            val dup = kept.any { prev ->
                prev.chunk.documentId == cand.chunk.documentId &&
                    prev.chunk.primaryPageIndex == cand.chunk.primaryPageIndex &&
                    jaccardTokenSimilarity(prev.chunk.text, cand.chunk.text) >= 0.85
            }
            if (!dup) kept += cand
        }
        return kept
    }

    private data class FusedCandidate(
        val chunk: ResearchChunkEntity,
        val sparseRank: Int?,
        val denseRank: Int?,
        val bm25Score: Double?,
        val denseScore: Double?,
        val rrfScore: Double,
    )

    companion object {
        const val RRF_K = 60.0
        private val NON_WORD = Regex("[^\\p{L}\\p{N}]+")
        private val FTS_OPERATORS = setOf("AND", "OR", "NOT", "NEAR")
        private val QUERY_STOP_WORDS = setOf(
            // English instruction & function words that pollute FTS/BM25 in Ask PDF queries
            "summarize", "summary", "explain", "describe", "tell", "about", "please",
            "this", "that", "these", "those", "what", "which", "where", "when", "how",
            "does", "from", "with", "into", "the", "and", "for", "are", "was", "were",
            "can", "you", "paragraph", "page", "section", "text", "passage", "document",
            // Turkish instruction & function words
            "özetle", "özet", "açıkla", "anlat", "hakkında", "nedir", "nasıl", "lütfen",
            "sayfa", "sayfayı", "sayfadaki", "paragraf", "paragrafı", "paragraftaki",
            "bölümü", "metni", "belge", "belgede", "belgeyi", "için", "olan", "bunu",
            "şunu", "bana", "kısaca",
        )

        fun reciprocalRankFusion(
            sparseRank: Int?,
            denseRank: Int?,
            k: Double = RRF_K,
            sparseWeight: Double = 1.0,
            denseWeight: Double = 1.0,
        ): Double {
            var score = 0.0
            if (sparseRank != null && sparseRank > 0) score += sparseWeight / (k + sparseRank.toDouble())
            if (denseRank != null && denseRank > 0) score += denseWeight / (k + denseRank.toDouble())
            return score
        }

        fun rankWithBm25(
            query: String,
            chunks: List<ResearchChunkEntity>,
            k1: Double = 1.5,
            b: Double = 0.75,
        ): List<Pair<ResearchChunkEntity, Double>> {
            if (chunks.isEmpty()) return emptyList()
            val queryTerms = extractSearchTerms(query)
            if (queryTerms.isEmpty()) return chunks.map { it to 0.0 }

            val docTokens = chunks.map { tokenizeUnicode(it.text) }
            val avgLen = docTokens.map { it.size }.average().coerceAtLeast(1.0)
            val n = chunks.size.toDouble()

            val df = HashMap<String, Int>()
            queryTerms.forEach { term ->
                df[term] = docTokens.count { tokens -> tokens.any { it == term || it.startsWith(term) } }
            }

            return chunks.indices.map { i ->
                val tokens = docTokens[i]
                val dl = tokens.size.toDouble().coerceAtLeast(1.0)
                var score = 0.0
                for (term in queryTerms) {
                    val tf = tokens.count { it == term || it.startsWith(term) }.toDouble()
                    if (tf <= 0.0) continue
                    val docFreq = (df[term] ?: 0).toDouble()
                    val idf = ln(((n - docFreq + 0.5) / (docFreq + 0.5)) + 1.0)
                    score += idf * ((tf * (k1 + 1.0)) / (tf + k1 * (1.0 - b + b * (dl / avgLen))))
                }
                chunks[i] to score
            }.sortedByDescending { it.second }
        }

        fun tokenizeUnicode(text: String): List<String> =
            text.lowercase(Locale.ROOT)
                .split(NON_WORD)
                .filter { it.length >= 2 && it.uppercase(Locale.ROOT) !in FTS_OPERATORS }

        fun extractSearchTerms(rawQuery: String): List<String> {
            val all = tokenizeUnicode(rawQuery).distinct()
            val filtered = all.filter { it !in QUERY_STOP_WORDS }
            return (if (filtered.isNotEmpty()) filtered else all).take(8)
        }

        fun buildSafeFtsQuery(rawQuery: String): String? {
            val terms = extractSearchTerms(rawQuery)
            if (terms.isEmpty()) return null
            return terms.joinToString(" OR ") { "\"$it\"*" }
        }

        internal fun jaccardTokenSimilarity(a: String, b: String): Double {
            val setA = tokenizeUnicode(a).toSet()
            val setB = tokenizeUnicode(b).toSet()
            if (setA.isEmpty() || setB.isEmpty()) return 0.0
            val inter = setA.intersect(setB).size.toDouble()
            val union = (setA.size + setB.size - inter).coerceAtLeast(1.0)
            return inter / union
        }
    }
}
