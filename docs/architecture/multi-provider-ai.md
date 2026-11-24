# Multi-Provider AI 2.0 Architecture

## Overview

Lexpira (Tomevo) Phase 8 upgrades the AI subsystem into a protocol-native, capability-verified, local-first multi-provider platform while preserving `NoAiProvider` (`"disabled"`) as the strict default invariant.

## Supported Protocols (`AiProviderProtocol`)

| Protocol | Endpoint Pattern | Auth Scheme | Streaming | Vision | Embeddings | Reranking |
|---|---|---|---|---|---|---|
| `OPENAI_COMPATIBLE` | `/chat/completions`, `/models`, `/embeddings`, `/rerank` | `BEARER` / `NONE` / `CUSTOM_HEADER` | SSE | Yes (`image_url` data URI) | Yes (`/embeddings`) | Optional (`/rerank`) |
| `OPENAI_RESPONSES` | `/responses`, `/models`, `/embeddings` | `BEARER` | SSE (`response.output_text.delta`) | Yes (`input_image`) | Yes (`/embeddings`) | Honestly rejected |
| `ANTHROPIC_MESSAGES` | `/messages`, `/models` | `X_API_KEY` (`x-api-key`) | SSE (`content_block_delta`) | Yes (`base64` source) | Honestly rejected (`FeatureUnavailable`) | Honestly rejected |
| `GOOGLE_GEMINI_NATIVE` | `/models/{m}:generateContent`, `:streamGenerateContent?alt=sse`, `:batchEmbedContents` | `X_GOOG_API_KEY` (`x-goog-api-key` header only) | SSE | Yes (`inlineData`) | Yes (`batchEmbedContents`) | Honestly rejected |
| `OLLAMA_NATIVE` | `/api/tags`, `/api/chat`, `/api/embed` | `NONE` / optional `BEARER` | NDJSON | Yes (`images` base64) | Yes (`/api/embed`) | Honestly rejected |
| `LM_STUDIO` | OpenAI-compatible local/LAN server (`/v1/*`) | `NONE` / optional `BEARER` | SSE | Yes | Yes | Optional |
| Built-in `EvrenProvider` | `/chat/completions`, `/models`, `/embeddings`, `/rerank` | `BEARER` (Keystore) | SSE | Yes | Yes | Optional |

## Composable Provider Interfaces (`:core:ai:api`)

Defined in `core/ai/api/src/main/java/com/lexpira/core/ai/api/ProviderArchitecture.kt`:
- `TextGenerationProvider`
- `StreamingProvider` (`AIProvider.streamComplete(): Flow<AIStreamEvent>`)
- `VisionProvider` (`supportsVisionModel`, `analyzeVision`)
- `StructuredOutputProvider`
- `EmbeddingProvider` (`embed(EmbeddingRequest)`)
- `RerankingProvider` (`rerank(RerankRequest)`)

## HTTP Transport Hardening

- **Cancellable Async OkHttp (`OpenAiCompatibleHttpClient`):** Uses `suspendCancellableCoroutine` with `call.cancel()` on coroutine cancellation.
- **No Credential-Leaking Redirects:** Both `OpenAiCompatibleHttpClient` and `EvrenHttpClient` enforce `followRedirects(false)` and `followSslRedirects(false)`.
- **Case-Insensitive HTTP/2 Headers:** `EvrenHttpClient` uses `TreeMap(String.CASE_INSENSITIVE_ORDER)` so lowercase `retry-after` headers parse accurately.
- **Blank System Prompt Omission:** Empty/whitespace `systemPrompt` values are omitted across all protocols.
- **Bounded Retries:** GET retries max 2 times; POST retries max 1 time on HTTP 429/503 only when `Retry-After <= 2s`.
- **Android Loopback & Private LAN Diagnostics:** `AiProviderPresets.diagnoseEndpoint()` warns tablet users when entering `localhost`/`127.0.0.1` and requires explicit `allowPrivateLanHttp` opt-in for RFC1918 LAN HTTP while always rejecting public cleartext HTTP.
