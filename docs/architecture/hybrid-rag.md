# Hybrid Academic RAG Architecture

## Retrieval Pipeline (`HybridRetrievalEngine`)

Implemented in `core/ai/domain/src/main/java/com/lexpira/core/ai/domain/rag/HybridRetrievalEngine.kt`, combining offline lexical precision with optional dense semantic recall:

1. **Offline Sparse Channel (Always Available):**
   - Queries Room FTS4 virtual table `research_chunks_fts` using safe Unicode query sanitization (English + Turkish diacritics).
   - Falls back to bounded Unicode token-prefix scan when punctuation/diacritics produce zero FTS hits.
   - Ranks candidates using Okapi BM25 (`k1 = 1.2`, `b = 0.75`).
2. **Optional Dense Semantic Channel:**
   - Activated only when `scope.allowDenseRetrieval == true`, an active `EmbeddingProfile` exists with stored vectors in `VectorIndex`, and `EmbeddingEngine.embedQuery()` returns a vector whose `profileId` and `dimensions` strictly match the active index profile.
3. **Reciprocal Rank Fusion (RRF):**
   - Merges sparse rank `r_s` and dense rank `r_d` via `RRF = 1/(60 + r_s) + 1/(60 + r_d)`.
   - Never adds uncalibrated raw BM25 scores to cosine similarity scores.
4. **Deduplication:**
   - Removes exact `contentHash` duplicates and near-duplicate overlapping chunks on the same page (Jaccard token similarity `>= 0.80`).
5. **Scope Enforcement (`RetrievalScope`):**
   - Supports `documentIds`, `pageRange`, `collectionId`, `tagIds`, `domainHints` (`document_metadata.domainHint`), `includePdfText`, and `includeNotes`.
   - Private FSRS review history (`learning_notes`, `review_events`) is excluded from default RAG indexing.
6. **Optional Dedicated Reranker:**
   - When a `RerankingProvider` is configured for `AiTaskType.RERANKING`, reorders top-N fused candidates.
   - If absent or unavailable, returns RRF ranking cleanly and populates `HybridRetrievalReport.rerankerFallbackReason` (never fabricating reranker usage).
