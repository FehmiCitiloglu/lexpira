# Existing AI Provider Architecture Audit

Date: 2026-11-24

---

## 1. Existing Providers & Adapters

| Provider ID | Adapter Class | Module | Protocol | Auth Mechanism | Default? |
|---|---|---|---|---|---|
| `disabled` (`NoAi.PROVIDER_ID`) | `NoAiProvider` (singleton) | `:core:ai:api` | None (Offline) | None | **YES (Invariant Default)** |
| `evren` | `EvrenProvider` (`@IntoSet`) | `:core:ai:provider-evren` | EVREN OpenAI-like (`/v1/chat/completions`, `/v1/models`, `/v1/terms/*`) | `X-API-Key` header via `CredentialStore` | No |
| `openai`, `gemini`, `anthropic`, `openrouter`, `groq`, `deepseek`, `mistral`, `ollama`, `custom-*` | `OpenAiCompatibleProvider` (instantiated via `OpenAiCustomProviderFactory`) | `:core:ai:provider-openai` | `OPENAI_COMPATIBLE` (`/chat/completions`, `/models`) & `ANTHROPIC_MESSAGES` (`/messages`) | `Authorization: Bearer`, `x-api-key`, or `NONE` via `CredentialStore` | No |

> **Architectural Invariant Preserved:** `NoAiProvider` (`"disabled"`) remains the default. `EvrenProvider` and every user-configured `AiProviderProfile` stored in `UserPreferences.ai.customProviders` (and their Keystore keys in `KeystoreCredentialStore` under `"api_key_<id>"`) are preserved across upgrades without data loss.

---

## 2. Supported Endpoint Families (Before Phase 8)
- **EVREN:** `GET /v1/models`, `POST /v1/chat/completions`, `GET /v1/terms/status`, `GET /v1/terms/text`, `POST /v1/terms/accept`.
- **OpenAI-Compatible:** `GET {baseUrl}/models`, `POST {baseUrl}/chat/completions`.
- **Anthropic:** `POST {baseUrl}/messages` (`anthropic-version: 2023-06-01`).
- **Web Lexical Lookup (non-LLM):** `HttpWebLexicalLookupClient` (Wiktionary / FreeDictionary / Wikipedia HTTPS).
- **On-Device ML Kit / AICore:** `MlKitLanguageTools` (translate, language-id, Latin OCR) & `LocalSummaryService` (GenAI Summarization).

---

## 3. Credential & Configuration Storage
- **Secrets:** `KeystoreCredentialStore` (`:core:security`) encrypts API keys with `AndroidKeystoreCipher` (AES-256-GCM, 12-byte random IV, 128-bit tag, Keystore alias `"lexpira_credentials_v1"`) into DataStore `"lexpira_credentials"`, keyed by `"api_key_<providerId>"`. Zero plaintext fallback; `android:allowBackup="false"`.
- **Non-secret config:** `UserPreferences.ai` (`UserPreferencesStore` DataStore) persists `providerId`, `modelId`, `cloudProcessingEnabled`, `sendSelectedTextOnly`, `showDataPreview`, `rememberConsent`, `requestTimeoutMs`, `maxOutputTokens`, `responseLanguage`, `translationTargetLanguage`, `webSearchForTranslation`, `contextLengthChars`, `customProviders` (`List<AiProviderProfile>`), and `providerModels` (`Map<String, String>`).

---

## 4. Model Discovery & Capability Tracking
- **Discovery:** `AIModelDiscovery.refresh()` & `cached()` return `ModelRefreshResult(models, refreshedAtMillis, unknownModelIds)`.
  - `EvrenModelDiscovery` parses `/v1/models` `task` and `modalities` into `CapabilityEvidence.CONFIRMED_BY_API`, filters retired model IDs.
  - `OpenAiModelDiscovery` parses `/models`, filters out utility models (currently including `embedding` models — must be relaxed to classify embedding/vision/rerank models instead of discarding embeddings!), and tags capabilities as `INFERRED_FROM_NAME`.
- **Verification gaps:**
  - `CapabilityEvidence.CONFIRMED_BY_TEST` exists in `:core:ai:api` but is never recorded or persisted after successful live tests.
  - No rich `ModelDescriptor` with `VerificationStatus` (`VERIFIED | REPORTED_BY_API | CONFIGURED_BY_USER | UNKNOWN | UNSUPPORTED`), modalities, `embeddingDimensions`, or `supportedParameters`.

---

## 5. Verified vs. Missing Capabilities

| Capability | Status Before Phase 8 |
|---|---|
| Single active text-completion provider (`complete()`) | Verified |
| Keystore-encrypted per-provider credentials | Verified |
| Explicit data-preview & consent gates (`ExplainWordService`, `ContextualTranslationService`) | Verified |
| Multi-instance connections of the same provider type (`ProviderDefinition` vs `ProviderConnection`) | **Missing** |
| Composable capability interfaces (`TextGenerationProvider`, `EmbeddingProvider`, `RerankingProvider`, `VisionProvider`, `StructuredOutputProvider`, `StreamingProvider`) | **Missing** |
| SSE Streaming (`streamComplete(): Flow<AIStreamEvent>`) | **Missing** |
| Multimodal Vision image attachments (`AiImageAttachment`, ≤1 MB) | **Missing** |
| Native Google Gemini API (`generateContent`, `streamGenerateContent`, `embedContent`) | **Missing** (only OpenAI-compat endpoint) |
| OpenAI Responses API (`/responses`) & Embeddings API (`/embeddings`) | **Missing** |
| Dedicated Ollama / LM Studio native API (`/api/tags`, `/api/chat`, `/api/embed`) & LAN diagnostics | **Missing** |
| Per-task model routing (`DOCUMENT_QA`, `EMBEDDING`, `RERANKING`, `VISION_ANALYSIS`, etc.) | **Missing** |
| Privacy-aware fallback policy (`DISABLED | SAME_PROVIDER_ONLY | APPROVED_PROVIDERS_ONLY | LOCAL_ONLY`) | **Missing** |
| Per-task usage & TTFT observability (`ai_usage_metrics`) | **Missing** |

---

## 6. Compatibility Risks & Incremental Migration Strategy
1. **Preserve existing `AIProvider` & `UserPreferences.ai`:** Keep `AIProvider`, `AIInferenceRequest`, `AIInferenceResponse`, `AIProviderRegistry`, and `UserPreferences.ai.customProviders` fully backwards-compatible. Layer composable capability interfaces (`TextGenerationProvider`, `EmbeddingProvider`, `RerankingProvider`, `VisionProvider`, `StructuredOutputProvider`, `StreamingProvider`) and default `streamComplete()` on `AIProvider`, plus Room-backed `ai_provider_connections` and `ai_task_routes` synchronized smoothly with `UserPreferences.ai.customProviders`.
2. **Never copy credentials across connections or domains:** Each `ProviderConnection` owns a stable `connectionId` used strictly as its Keystore key (`api_key_<connectionId>`). Redirects to a different host drop authorization headers.
3. **Avoid breaking existing tests:** All existing `:core:ai:*` and `:feature:ai-settings` unit tests must remain green while new Phase 8 tests cover streaming, vision, embeddings, reranking, multi-connection isolation, task routing, and privacy fallback enforcement.
