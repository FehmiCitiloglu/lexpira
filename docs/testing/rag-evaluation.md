# Fixed-Corpus RAG Evaluation Report

## Evaluation Harness

Implemented in `core/ai/domain/src/test/java/com/lexpira/core/ai/domain/RagEvaluationAndSecurityTest.kt` running against a real in-memory Android Room v12 database (`LexpiraDatabase` via Robolectric SDK 34) with real SQLite FTS4 (`research_chunks_fts`), Okapi BM25, `RoomExactVectorIndex`, `DefaultEmbeddingEngine`, and `HybridRetrievalEngine`.

## Benchmark Design

- **Corpus:** 8 distinct multilingual academic domain chunks (FSRS memory stability, Transformer self-attention, Hybrid BM25+RRF, CRISPR-Cas9 off-target cleavage, Superconducting qubits, Permafrost climate albedo, On-device ML Kit OCR, Android Keystore local-first privacy).
- **Query Set (12 manually labeled queries):**
  - 6 English lexical queries (exact academic terms present in chunks)
  - 6 pure Turkish cross-lingual queries (`"aralıklı tekrar"`, `"dikkat mekanizması"`, `"hibrit arama"`, `"kuantum dolanıklık"`, `"tarama optik"`, `"gizlilik şifreleme"`) with zero exact English lexical overlap.
- **Deterministic Embedder:** 8-dimensional topic-semantic vector space bridging English/Turkish equivalents without calling external live APIs so results are 100% deterministic and reproducible in CI.

## Real Measured Results (JVM / Robolectric Room v12)

| Configuration | Recall@3 | Precision@3 | MRR | nDCG@5 | Notes |
|---|---:|---:|---:|---:|---|
| Sparse Only (FTS4 + Okapi BM25) | `0.500` | `0.167` | `0.500` | `0.500` | 6/6 on English lexical queries; 0/6 on zero-overlap Turkish cross-lingual queries |
| Hybrid Sparse + Dense (RRF `k=60`) | `1.000` | `0.333` | `1.000` | `1.000` | Bridges all 6 cross-lingual queries via dense cosine + RRF fusion |
| Hybrid RRF + Reranker | `1.000` | `0.333` | `1.000` | `1.000` | Verified exact ranking preserved; graceful fallback tested on reranker failure |
| Reranker Network Failure Fallback | PASS | PASS | PASS | PASS | `usedReranker = false`, `rerankerFallbackReason = "reranker_error:Network"`, top hit `c-rag` preserved |

*Note: Precision@3 ceiling is `0.333` (`1/3`) because each query in the labeled set has exactly 1 ground-truth relevant chunk.*

## Embedding Isolation & Resumable Indexing Checks

- Cross-profile vector isolation verified (`prof-A` dim 4 vs `prof-B` dim 6).
- Dimension mismatch (`6` vs `4`) fails fast with `IllegalArgumentException`.
- Remote bulk embedding rejected with `0` provider calls unless explicitly approved.
- Resumable indexing skips `3/3` cached chunks (`newlyEmbedded = 0`, `skippedCached = 3`) on second pass.
