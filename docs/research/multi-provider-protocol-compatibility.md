# Multi-Provider API Protocol Compatibility Matrix

Date: 2026-11-24

---

## 1. Evaluated Protocol Families

Lexpira does **not** assume all OpenAI-compatible servers implement the same subset of endpoints or parameters. Each protocol is handled by a verified adapter contract in `:core:ai:provider-openai` (extending the multi-protocol provider engine without unnecessary module sprawl) and `:core:ai:provider-evren`:

| Protocol (`AiProviderProtocol`) | Discovery Endpoint | Text Generation | Streaming (SSE / NDJSON) | Multimodal Vision | Embeddings | Reranking | Auth Header |
|---|---|---|---|---|---|---|---|
| `OPENAI_COMPATIBLE` (Chat Completions) | `GET /models` | `POST /chat/completions` | `stream: true` (`data: {...}\n\n`, `[DONE]`) | `content: [{type: "text"}, {type: "image_url", image_url: {url: "data:..."}}]` | `POST /embeddings` | Optional `POST /rerank` (explicitly probed/configured, never assumed) | `Authorization: Bearer` / `x-api-key` / `NONE` |
| `OPENAI_RESPONSES` | `GET /models` | `POST /responses` (`input`, `instructions`, `max_output_tokens`) | `stream: true` (`response.output_text.delta`, `response.completed`) | `input_image` content item (`data:image/...;base64,...`) | `POST /embeddings` | Not part of Responses API | `Authorization: Bearer` |
| `ANTHROPIC_MESSAGES` | `GET /models` (optional fallback) | `POST /messages` (`anthropic-version: 2023-06-01`, omits `system` when blank) | `stream: true` (`content_block_delta`, `message_delta`, `message_stop`) | `content: [{type: "image", source: {type: "base64", media_type, data}}]` | **Unsupported** (honestly reported) | **Unsupported** | `x-api-key` |
| `GOOGLE_GEMINI_NATIVE` | `GET /v1beta/models` | `POST /v1beta/models/{model}:generateContent` | `POST /v1beta/models/{model}:streamGenerateContent?alt=sse` | `inlineData: {mimeType, data}` | `POST /v1beta/models/{model}:embedContent` / `batchEmbedContents` | **Unsupported** | `x-goog-api-key` (never put key in URL query string to prevent proxy/log leaks) |
| `OLLAMA_NATIVE` | `GET /api/tags` | `POST /api/chat` | NDJSON streaming (`stream: true`, `message.content`, `done: true`) | `messages[].images: [base64]` | `POST /api/embed` (fallback `/api/embeddings`) | **Unsupported** unless custom proxy | `NONE` (or optional Bearer) |
| `LM_STUDIO` (Local Compatible) | `GET /v1/models` | `POST /v1/chat/completions` | OpenAI SSE (`stream: true`) | OpenAI `image_url` data URI | `POST /v1/embeddings` | Optional | `NONE` (or optional Bearer) |
| `EVREN` | `GET /v1/models` | `POST /v1/chat/completions` | OpenAI SSE (`stream: true`, graceful non-stream fallback if server returns JSON) | OpenAI `image_url` data URI (when model claims `VISION`) | `POST /v1/embeddings` (only when model claims `EMBEDDING`) | **Unsupported** unless advertised | `X-API-Key` |

---

## 2. Protocol Divergence Rules Enforced in Code
1. **No silent `/chat/completions` ↔ `/responses` substitution:** `OPENAI_RESPONSES` uses `/responses` explicitly; `OPENAI_COMPATIBLE` uses `/chat/completions`.
2. **Empty `systemPrompt` omission:** Never send `{"role":"system","content":""}` or `"system":""` when `systemPrompt` is null or blank.
3. **Temperature & reasoning model handling:** Honor `request.temperature` when provided; omit `temperature` for known reasoning models (`o1*`, `o3*`, `o4*`, `gpt-5*`) and retry with `max_completion_tokens` only when OpenAI returns HTTP 400 referencing `max_completion_tokens`.
4. **Structured outputs:** Send `response_format` (`json_object` / `json_schema`) only when requested on protocols/models supporting it, and always validate parsed JSON in application code.
5. **Cancellation & bounded retries:** Every HTTP call uses `suspendCancellableCoroutine` with `call.cancel()` on coroutine cancellation; retries are strictly bounded (max 2 for idempotent GET, max 1 for POST on HTTP 429/503/transient I/O with clamped `Retry-After` backoff, never retrying 400/401/403/404/422).
6. **Redirect & header security:** OkHttp redirects are disabled (`followRedirects(false)`) or restricted strictly to same-origin HTTPS so `Authorization` / `x-api-key` / `x-goog-api-key` headers can never be forwarded to a different host.
7. **Tablet LAN diagnostics for Ollama & LM Studio:** On Android tablets, `localhost` / `127.0.0.1` refers to the tablet itself — not a desktop PC/Mac running Ollama/LM Studio. `AiProviderPresets` and `AiSettingsScreen` detect loopback vs private RFC-1918 LAN addresses (`10.0.0.0/8`, `172.16.0.0/12`, `192.168.0.0/16`), require explicit user opt-in for non-loopback `http://` LAN servers with a clear cleartext warning, and surface actionable LAN connectivity diagnostics.
