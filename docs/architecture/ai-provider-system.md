# Lexpira — AI Provider System (Phase 1)

The AI subsystem is capability-based, optional, and strictly subordinate to the
reader. It is fully implemented and unit-tested; the EVREN adapter is verified against
fixture responses (live calls require user-owned credentials — see
`docs/testing/phase-1-results.md`).

## Contracts (`core:ai:api`)

| Interface | Role |
|---|---|
| `AIProvider` | One remote/on-device backend: capabilities, model discovery, health, `complete`, terms lifecycle |
| `AIProviderRegistry` | All bound providers + the always-present `NoAiProvider`; `active()` follows user settings |
| `AIModelDiscovery` | Runtime `GET /v1/models`-style refresh + timestamped cache |
| `AIRequestRouter` | Resolves a model for a capability; manual ids honored verbatim |
| `AIInferenceRequest/Response` | Provider-neutral inference payload/result with usage |
| `AIUsageRecord` | Token usage metadata (never content) |
| `AIProviderHealth` | `DISABLED / NOT_CONFIGURED / NEEDS_TERMS_ACCEPTANCE / UNAUTHENTICATED / READY / UNAVAILABLE` |
| `AIProviderCredentials` | Scoped key access (`withApiKey`) — the plaintext key never escapes the request-signing scope |

## Capability model

`AICapability`: TEXT_GENERATION, TEXT_TRANSLATION, CONTEXT_EXPLANATION, VISION, OCR,
EMBEDDING, RERANKING, SPEECH_RECOGNITION, STREAMING, STRUCTURED_OUTPUT.

Every claim carries `CapabilityEvidence`:
- `CONFIRMED_BY_API` — stated by a provider API response or documentation schema,
- `CONFIRMED_BY_TEST` — an actual request through this app succeeded,
- `INFERRED_FROM_NAME` — guessed from identifiers; shown as unverified,
- `UNKNOWN`.
Routing prefers confirmed claims; UI shows the evidence level. The system never
branches on provider names.

## No-AI mode

`NoAiProvider` is a first-class registry entry ("Disabled (offline only)"). With it
active, every AI action returns a typed `FeatureUnavailable` error and nothing touches
the network. Reading, appearance, hover-to-word and all local features are unaffected.

## Routing semantics

- Manual selection: any identifier is honored — the fleet is never hardcoded and
  unknown ids remain representable.
- `auto` = the provider's routing mode, never a specific foundation model.
- Auto-selection order: confirmed capability claim → any claim → provider `auto`
  entry → first listed model.

## EVREN adapter (`core:ai:provider-evren`)

Facts verified against `docs/research/evren-api-capabilities.md` (2026-10-27):

- Base `https://evren-llmapi.ssyz.org.tr/v1`; OpenAI-shaped.
- Auth: `X-API-Key` header exactly (the documented `Authorization: Bearer` alternative
  is equally valid but only one scheme is ever used — never probed with real keys).
- `GET /v1/models` — account-scoped fleet + pricing; `id`, `task`, `modalities` map to
  capability claims (`CONFIRMED_BY_API`); entries without claims are reported as
  `unknownModelIds`.
- `POST /v1/chat/completions` — non-streaming in Phase 1; `usage` and the resolved
  `model` are captured (`auto` resolves to the routed repo name).
- Terms gate: `GET /v1/terms/status` (`current_version`, `is_material`, `accepted`),
  `GET /v1/terms/text`, `POST /v1/terms/accept {"version": n}`. Acceptance is only ever
  triggered from an explicit user action in AI settings; a material version change
  makes `accepted` false again and inference returns `403 terms_not_accepted`.
- Error contract mapped from stable `error.code` tokens (messages are Turkish and
  never parsed): `terms_not_accepted` → `TermsNotAccepted`,
  `daily_token_limit_exceeded` → `QuotaExceeded`, other 429s → `RateLimited` with
  `Retry-After`, `model_capacity_exhausted` (503) → `Http(503)`,
  `endpoint_mismatch` → `InvalidResponse`, 401 → `Authentication`.
- Retry policy: bounded exponential backoff (500 ms → 8 s cap) for idempotent GETs
  (max 2 retries, only 429/503, only when `Retry-After` ≤ 5 s); inference POSTs retry
  at most once and only for a short (≤ 2 s) 429 window. No retry storms.
- Quota/limits surface from response headers (`X-Evren-Credits-Remaining`,
  `X-RateLimit-*`, `X-Evren-Daily-*`) into `AIProviderHealth.quota`.

Streaming (SSE + `: keep-alive` comments) and the extra endpoints (`/v1/ocr`,
`/v1/embeddings`, `/v1/rerank`, `/v1/audio/*`, `/v1/systemone`, `/v1/quota`) are
documented in the research file and intentionally out of Phase 1 scope; the streaming
capability claim is `CONFIRMED_BY_API` but not requested by any Phase 1 flow.

Cost/limits note (research snapshot 2026-10-27, server-driven and volatile): pricing is
`0.0 CR` with `free_until = 2026-11-01`; after that date a credit ("CR") economy applies
at **undocumented** rates. Quotas reported at research time: 15M tokens/day (valid until
2026-11-01), 500k TPM, 32 concurrent requests per key. Because costs change and rates
are unknown, AI settings warns about provider limits/costs and surfaces live
quota/limit headers on every connection check rather than embedding any numbers.

## ExplainWordService

End-to-end orchestrator for "Explain selected word": offline/consent gates →
local cache → router → provider → validation. Model output is untrusted: control
characters are stripped, length bounded (8 000 chars), and the result is rendered as
plain text only (no markup, no JSON parsing of model output). The answer is never
written into the PDF.