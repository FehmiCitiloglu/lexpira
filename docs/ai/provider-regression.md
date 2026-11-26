# Lexpira / Tomevo — Multi-Provider AI Regression Audit

**Date:** 2026-11-26
**Critical Requirement Check:** Multi-provider AI architecture is **100% preserved**. `NoAiProvider` (`"disabled"`) remains the default; EVREN is one optional provider among all supported adapters and is never hardcoded as sole or mandatory provider.

---

## 1. Preserved Provider Adapters & Verification

| Provider / Protocol | Module | Protocol Features Verified | Credential Isolation | Automated Test Suite |
|---|---|---|---|---|
| **NoAiProvider (`"disabled"`)** | `:core:ai:api` / `:core:ai:domain` | Safe offline default; zero network traffic | N/A | `AiRoutingTest` |
| **EVREN** (Built-in optional) | `:core:ai:provider-evren` | Chat completion, SSE streaming, Vision (`<= 1 MiB`), model discovery, case-insensitive HTTP/2 headers, `usage.modelId`, disabled redirects | Dedicated Keystore slot `"api_key_evren"` | `EvrenHttpClientTest`, `EvrenProviderTest`, `EvrenV2StreamingAndVisionTest` (35 tests) |
| **OpenAI Chat & OpenAI Responses** | `:core:ai:provider-openai` | `/v1/chat/completions`, `/v1/responses`, `/v1/embeddings`, `/v1/rerank`, SSE streaming, `max_completion_tokens` fallback, Vision, Structured Output | Isolated per-connection Keystore slot | `OpenAiCompatibleProviderTest`, `MultiProviderProtocolV2Test` (16 tests) |
| **Anthropic Messages** | `:core:ai:provider-openai` | `/v1/messages`, `x-api-key` header, `anthropic-version`, SSE `content_block_delta` / `message_delta`, Vision, explicit `FeatureUnavailable` on embeddings/rerank | Isolated per-connection Keystore slot | `MultiProviderProtocolV2Test` |
| **Google Gemini Native** | `:core:ai:provider-openai` | `x-goog-api-key` header ONLY (never in URL), `:generateContent`, `:streamGenerateContent?alt=sse`, `:batchEmbedContents`, Vision | Isolated per-connection Keystore slot | `MultiProviderProtocolV2Test` |
| **Ollama Native (Loopback / LAN)** | `:core:ai:provider-openai` | `/api/tags`, `/api/chat` NDJSON streaming, `/api/embed`, tablet `localhost` vs LAN IP diagnostic messaging | Optional per-connection Keystore slot | `MultiProviderProtocolV2Test` |
| **LM Studio & Custom OpenAI-Compatible** | `:core:ai:provider-openai` | Multi-instance `ProviderConnection`, custom `baseUrl` HTTPS validation, model verification states (`VERIFIED`, `CONFIRMED_BY_TEST`, `REPORTED_BY_API`, `CONFIGURED_BY_USER`, `UNKNOWN`, `UNSUPPORTED`) | Isolated per-connection Keystore slot | `OpenAiCompatibleProviderTest`, `MultiProviderProtocolV2Test` |

---

## 2. Preservation & Non-Regression Guarantees

- Existing provider IDs and user-configured `AiPreferences.customProviders`, `providerModels`, `taskRoutes`, and `confirmedCapabilities` are preserved untouched across upgrades.
- Unknown or custom user-defined provider profiles are treated as first-class participants and are never deleted or overwritten.
- Cancellable async OkHttp calls (`suspendCancellableCoroutine` + `call.cancel()`) ensure UI cancellation stops in-flight network streams cleanly.
- LAN / local server diagnostics explicitly warn Android tablet users that `localhost` / `127.0.0.1` points to the tablet itself and guide them toward reachable LAN IPs or HTTPS tunnels without weakening global cleartext security.
- **Physical LAN Server Check (Mac/PC Ollama → Galaxy Tab S10 Ultra):** `UNVERIFIED` without tablet hardware on LAN; HTTP protocol behavior is verified via `MockWebServer`.
