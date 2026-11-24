# Provider Capabilities & Dynamic Model Discovery

## Capability Evidence Levels (`CapabilityEvidence`)

Lexpira never maintains a hardcoded authoritative fleet of model capabilities and never claims an unverified model supports vision or embeddings.

| Level | Meaning |
|---|---|
| `CONFIRMED_BY_TEST` | Verified by a live user-initiated probe (e.g., `AiSettingsViewModel.testChatCompletion()`) and persisted in `AiPreferences.confirmedCapabilities`. |
| `CONFIRMED_BY_API` | Explicitly returned by the provider's model metadata endpoint. |
| `INFERRED_FROM_NAME` | Conservative heuristic hint only (never treated as verified proof for Vision-only routing). |
| `UNKNOWN` | Unverified; displayed honestly in UI. |

## `ModelDescriptor` & Discovery (`AIModelDiscovery`)

- Defined in `core/ai/api/src/main/java/com/lexpira/core/ai/api/Models.kt`.
- Captures `modelId`, `providerConnectionId`, `displayName`, `capabilities`, `inputModalities`, `outputModalities`, `contextWindow`, `maximumOutputTokens`, `embeddingDimensions`, and `ModelVerificationStatus` (`VERIFIED | REPORTED_BY_API | CONFIGURED_BY_USER | UNKNOWN | UNSUPPORTED`).
- `ModelRefreshResult` exposes both `models` (chat-generation models for backwards compatibility with existing UI/tests) and `descriptors` (including embedding and reranking models discovered from `/models`, `/api/tags`, etc.).
- `AiSettingsViewModel.validateConnection()` executes a single `refresh()` call per validation (eliminating duplicate `GET /models` requests).

## On-Device ML Kit GenAI Summarization

- `LocalSummaryService` exposes `checkAvailability(): LocalSummaryAvailability` (`AVAILABLE | DOWNLOADABLE | DOWNLOADING | UNAVAILABLE | CONSENT_REQUIRED`) and `summarizeWithProgress(): Flow<LocalSummaryProgress>`.
- `ReaderScreen` displays real availability status when opening the summary preview and renders a determinate `LinearProgressIndicator` driven by ML Kit's `DownloadCallback` progress events.
