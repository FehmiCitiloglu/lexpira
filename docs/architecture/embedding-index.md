# Embedding Profiles & Indexing Architecture

## Provider-Independent Contract (`EmbeddingEngine`)

Implemented in `core/ai/domain/src/main/java/com/lexpira/core/ai/domain/rag/EmbeddingEngine.kt`.

## Strict Embedding Profile Isolation (`embedding_profiles`)

Every stored vector is permanently bound to a deterministic `EmbeddingProfile` keyed by a SHA-256 hash of:
- `providerConnectionId`
- `modelId`
- `modelRevision`
- `dimensions`
- `distanceMetric` (`COSINE`)
- `normalizationMethod` (`L2`)
- `taskEncoding`
- `preprocessingVersion`

**Invariant:** Vectors produced by different embedding models, revisions, or dimensions are **never** compared in the same similarity query. Switching the configured embedding model creates/activates a distinct `EmbeddingProfile` and keeps older profiles cleanly isolated until explicitly rebuilt or purged.

## Resumable Indexing & Remote Consent Guard

- `DefaultEmbeddingEngine.indexDocumentChunks()` loads existing `(chunkId, contentHash)` pairs for the active `profileId` and skips unchanged chunks so interrupted jobs resume without wasting tokens or re-uploading data.
- Batch size is capped at 16 chunks per request with cooperative `currentCoroutineContext().ensureActive()` cancellation between batches.
- **Explicit Remote Authorization:** If the routed `EmbeddingProvider` is not a local provider (`!provider.isLocalProvider`) and neither `AiPreferences.allowRemoteBulkEmbedding` nor per-action `explicitRemoteApproval` is granted, bulk embedding is refused with `AppError.FeatureUnavailable`.
- Every embedding batch logs duration and token usage to `ai_usage_metrics`.
