# EVREN (SAYZEK AI) LLM Inference API — Capabilities Research

Research date: 2026-10-27 (UTC+03). All findings below come from the public EVREN web properties
(`evren.ssyz.org.tr`, its shipped JS bundles, and the public stats/config endpoints of
`api.ssyz.org.tr`) plus two unauthenticated `curl` probes of the LLM gateway. **No API key was used,
requested, or accepted at any point. No inference call was made.** Anything not verifiable from those
sources is marked **UNKNOWN**.

Audience: Android engineers integrating via Kotlin/OkHttp. The gateway is OpenAI-compatible, so most
payload shapes follow the OpenAI REST contract; EVREN-specific extensions are called out explicitly.

> **Fleet disclaimer:** the model fleet, benchmark numbers, context windows and per-model limits below
> are **reported by third-party docs (the EVREN site and its public registry endpoint), not guaranteed**.
> Treat them as a snapshot of 2026-10-27 and re-verify against `GET /v1/models` at runtime.

---

## Overview

EVREN is a Turkish sovereign LLM inference platform ("Türkiye'nin Egemen LLM Çıkarım Katmanı"), developed
under the Turkish Presidency of Defence Industries (SSB / Savunma Sanayii Başkanlığı; platform: SSYZ —
Savunma Sanayii Yapay Zeka Platformu). It serves open-weight models (GLM, DeepSeek, Qwen, Gemma, MiMo,
OCR/ASR/TTS, embedding, rerank, guard, and proprietary "decision" models) behind a single
OpenAI-compatible REST API, hosted on domestic bare-metal H200 GPUs (InfiniBand NDR 400G, tensor-parallel
vLLM). Stated guarantees: request/response/usage data stays in Turkey, no cross-border transfer.

Documented compatibility claims (from the site's "OpenAI API Uyumluluğu" section):
- Implements OpenAI's published REST contract (request/response schema, error body, streaming frame), so
  official OpenAI SDKs (Python, Node, Go, Java, .NET) work unchanged with `base_url` pointed at EVREN.
- Also implements the Anthropic Messages API (`POST /v1/messages`) for Claude Code-style clients, and
  OpenAI's Responses API shape (`POST /v1/responses`) for Codex CLI.
- EVREN-specific extensions are additive and ignored by standard SDKs (see Authentication / Endpoints).

There is **no documented Kotlin/Android SDK**; the docs only show curl, Python (`openai`, `requests`,
`httpx`) and JavaScript (fetch). An Android client must speak raw HTTP (OkHttp) or use an OpenAI-compatible
Kotlin SDK against the custom base URL. **UNKNOWN:** whether any official EVREN Kotlin SDK exists.

---

## Base URLs

| Purpose | URL | Evidence |
|---|---|---|
| LLM inference gateway (OpenAI-compatible) | `https://evren-llmapi.ssyz.org.tr` — REST paths under `/v1` | Hardcoded `https://evren-llmapi.ssyz.org.tr` in the site's docs bundle; live probe answered on `/v1/...` |
| Platform web API (datasets, annotations, profiles — **not** the LLM API) | `https://api.ssyz.org.tr/api/v1` | "Nasıl Çalışır?" (User Guide) page: "Tüm istekler https://api.ssyz.org.tr/api/v1 adresine gönderilir" |
| Public telemetry (unauthenticated) | `https://api.ssyz.org.tr/api/v1/public/llm-stats`, `https://api.ssyz.org.tr/api/v1/configs/public` | Fetched during this research (read-only GETs) |

The docs write the gateway as `${base}/v1/...` in examples. Task-given reported base URL
`https://evren-llmapi.ssyz.org.tr/v1` is consistent with everything observed.

---

## Authentication

**Both header forms are accepted.** Verbatim from the site's docs ("Kimlik doğrulama" note on the API
reference page):

> "hem SDK'ların otomatik gönderdiği `Authorization: Bearer <key>` başlığı hem de düz `X-API-Key` başlığı
> kabul edilir."
> ("both the `Authorization: Bearer <key>` header SDKs send automatically and a plain `X-API-Key` header
> are accepted")

Additional documented facts:

- **Key format:** LLM gateway keys look like `evren_llm_...` (created at `/api-keys`). The *platform* web
  API uses separate keys prefixed `evren_` sent as `X-API-Key`. Do not conflate the two key spaces.
- The site's quick-start shows `X-API-Key` in curl/Postman examples; every endpoint card and SDK example
  uses `Authorization: Bearer`. Both work — pick one per request, or send both (effect unspecified —
  **UNKNOWN** which wins if they disagree).
- **Terms gate:** before the first inference call you must accept the API terms once per account
  (see Terms & quotas). Without acceptance you get `403 terms_not_accepted`.
- The portal offers a "Test Alanı" (playground) whose key box performs the three terms steps in one click
  (requires e-Devlet login — not exercised here).
- The "API Anahtarı Oluştur" flow requires **e-Devlet (e-Government) login** (`kimlik.ssb.gov.tr` via
  Keycloak). Per the architecture blurb: "Keycloak tabanlı API anahtarı doğrulaması; kapsam, rol ve
  organizasyon izolasyonu" (Keycloak-based API key auth, scope/role/org isolation).
- Per-key controls visible on the API-keys page (login-gated): key name, optional per-key daily token
  cap ("Günlük token tavanı (opsiyonel)"), a "Düşünme modu" (thinking mode) on/off toggle per key
  (when off, requests on that key run with thinking disabled unless the request explicitly asks for it —
  useful for clients that cannot send extra params), and key rotation ("yeni anahtar üretir; kullanım
  sayacını yenilemez"; old key dies after a grace period).

### Unauthenticated probe evidence (2026-10-27 12:32 UTC, curl, no key)

Both `GET /v1/models` and `GET /v1/terms/status` return identically:

```
HTTP/2 401
content-type: application/json
{"error":{"message":"API anahtarı eksik","type":"authentication_error","param":null,"code":"unauthorized"}}
```

- Status: **401**; body is an OpenAI-style error object with a **Turkish** message ("API anahtarı eksik" =
  "API key missing"). Parse `error.code`/`error.type`, never the message text.
- `www-authenticate` header: not present. No anonymous access to any `/v1` endpoint.
- The 401 response's `access-control-expose-headers` enumerates the gateway's real response headers
  (strong evidence for what an authenticated client will see):
  `X-Request-ID`, `X-Evren-Credits-Held`, `X-Evren-Credits-Remaining`, `X-Evren-Routed-Model`,
  `X-Evren-Media-Id`, `X-Evren-Quota-Weight`, `X-Evren-Routing-Reason`, `X-Evren-Images-Dropped`,
  `Retry-After`, `X-RateLimit-Limit-Tokens`, `X-RateLimit-Remaining-Tokens`, `X-RateLimit-Reset`,
  `X-RateLimit-Limit-Requests`, `X-RateLimit-Remaining-Requests`, `X-Evren-Daily-Limit-Tokens`,
  `X-Evren-Daily-Remaining-Tokens`, `X-Evren-Daily-Reset`.
- No public demo key was found anywhere in the docs (all examples show masked placeholders), so no
  authenticated probe was possible or attempted.

---

## Endpoints

All examples below are the docs' own curl, with the key replaced by the placeholder `$EVREN_API_KEY`
(the docs display the key masked). Base = `https://evren-llmapi.ssyz.org.tr`.

### GET /v1/models — model catalog + pricing

```bash
curl "https://evren-llmapi.ssyz.org.tr/v1/models" \
  -H "X-API-Key: $EVREN_API_KEY"
```

Documented response (verbatim schema example from the docs):

```json
{
  "object": "list",
  "data": [
    {
      "id": "glm-5.3",
      "object": "model",
      "created": 1757900000,
      "owned_by": "evren",
      "task": "chat",
      "modalities": ["text"],
      "pricing": {
        "prompt_token_price": 0.0,
        "completion_token_price": 0.0,
        "currency": "CR",
        "free_until": "2026-11-01"
      }
    },
    {
      "id": "deepseek-v4.1-flash",
      "object": "model",
      "created": 1757900000,
      "owned_by": "evren",
      "task": "chat",
      "modalities": ["text", "image"],
      "pricing": { "prompt_token_price": 0.0, "completion_token_price": 0.0, "currency": "CR", "free_until": "2026-11-01" }
    },
    {
      "id": "auto",
      "object": "model",
      "created": 1757900000,
      "owned_by": "evren",
      "task": "chat",
      "modalities": ["text"],
      "pricing": { "prompt_token_price": 0.0, "completion_token_price": 0.0, "currency": "CR", "free_until": "2026-11-01" }
    }
  ]
}
```

Fields: `id` (short model id), `object`, `created`, `owned_by`, plus EVREN extensions `task`
(e.g. `chat`), `modalities` (e.g. `["text","image"]`), `pricing` (`prompt_token_price`,
`completion_token_price`, `currency` — "CR" = platform credits — and `free_until`). The docs describe
this endpoint as "Hesaba tanımlı model kataloğu ve fiyatlandırma" (account model catalog and pricing) —
i.e. it is account-scoped. **UNKNOWN:** whether `id` also carries full repo names in this response (the
docs say both short id and full repo name work as request `model` values).

### POST /v1/chat/completions — chat (streaming via SSE)

```bash
curl -X POST "https://evren-llmapi.ssyz.org.tr/v1/chat/completions" \
  -H "X-API-Key: $EVREN_API_KEY" \
  -H "Content-Type: application/json" \
  -d '{"model": "auto", "messages": [{"role": "user", "content": "Merhaba"}]}'
```

Documented response (verbatim):

```json
{
  "id": "chatcmpl-87fa178ae2a2b84a",
  "object": "chat.completion",
  "created": 1757900000,
  "model": "zai/glm-5.3-fp8",
  "choices": [
    { "index": 0, "message": { "role": "assistant", "content": "Merhaba! Size nasıl yardımcı olabilirim?" }, "finish_reason": "stop" }
  ],
  "usage": { "prompt_tokens": 12, "completion_tokens": 9, "total_tokens": 21 }
}
```

Note `model` in the response is the **resolved repo name** (`zai/glm-5.3-fp8`) even when you asked for
`auto` (also visible via the `X-Evren-Routed-Model` response header). Token usage fields:
`usage.prompt_tokens`, `usage.completion_tokens`, `usage.total_tokens`.

Streaming (documented):

```bash
curl -N "https://evren-llmapi.ssyz.org.tr/v1/chat/completions" \
  -H "Authorization: Bearer $EVREN_..." \
  -H "Content-Type: application/json" \
  -d '{
    "model": "deepseek-v4.1-flash",
    "messages": [{"role": "user", "content": "Algoritmanın karmaşıklığını ve adımlarını açıkla."}],
    "max_tokens": 4096,
    "stream": true,
    "stream_options": {"include_usage": true}
  }'
```

- `stream: true` returns standard `text/event-stream` (SSE) — "SDK'nın kendi akış iteratörü doğrudan
  çalışır" (the SDK's own stream iterator works directly).
- **Heartbeat:** the server sends a `: keep-alive` SSE comment every 10 seconds during long thinking.
  A custom SSE parser (e.g. hand-rolled on OkHttp) **must skip lines starting with `:`** before JSON
  parsing. Standard EventSource/SSE libraries handle this natively.
- `stream_options.include_usage: true` puts the usage block in the stream (OpenAI convention).
- Reasoning deltas: thinking text arrives as `delta.reasoning` or `delta.reasoning_content`; final text in
  `delta.content` (documented in the Python stream example).

Multimodal request shape (nested content parts, documented):

```bash
curl -s "https://evren-llmapi.ssyz.org.tr/v1/chat/completions" \
  -H "Authorization: Bearer $EVREN_API_KEY" \
  -H "Content-Type: application/json" \
  -d '{
    "model": "gemma-4-31b",
    "messages": [
      {
        "role": "user",
        "content": [
          {"type": "text", "text": "Bu görseldeki nesneleri ve metinleri listele."},
          {
            "type": "image_url",
            "image_url": {"url": "data:image/jpeg;base64,/9j/4AAQSkZJRg..."}
          }
        ]
      }
    ],
    "max_tokens": 1024
  }'
```

- Images must be **base64 data URLs** (`data:image/...`); remote HTTP(S) image URLs are **not fetched** —
  the request returns **400** (security policy). Same for systemone and (by extension) any image part.
- `mimo-v2.6-pro` additionally accepts `video_url` and `input_audio` / `audio_url` parts, also embedded
  only. Max **8 images** per request for gemma-4-31b / qwen3-vl-30b / mimo-v2.6-pro (more → 400).
- Image token accounting (documented): images are counted at native resolution, 1 token per 32×32 tile
  (1024×1024 ≈ 1,000 tokens, 2048×2048 ≈ 4,100); images and text share the context window; an image that
  alone fills the window is rejected with **400**; downscaling the long edge to 1024 px is recommended.
  A `X-Evren-Images-Dropped` response header exists (per CORS expose list) — exact semantics **UNKNOWN**.

Reasoning-model caveats (documented "Düşünen (reasoning) modellerde dikkat"):
- `max_tokens` **includes thinking tokens**. If the model spends the budget thinking, the reply arrives
  empty/half with `finish_reason: "length"`. Set a high ceiling (docs: at least 2048, recommended 4096
  for DeepSeek/Qwen reasoning models where thinking and answer share the budget) or send
  `thinking: false` to disable thinking on all chat models.
- Per-key "Düşünme modu" toggle on the API-keys page disables thinking for clients that can't send
  extra params (explicit request param still wins).
- DeepSeek-family models treat `<think>` / `</think>` as special tokens — escape them if you need literal
  text (`&lt;/think&gt;` or `<\/think>`).
- `deepseek-v4.1-flash` supports an adjustable thinking budget of 1–100 (model card text); exact
  parameter name **UNKNOWN** (likely `reasoning_effort` given the registry capability flag).

Tool calling: standard OpenAI `tools` / `tool_choice` (nested `type: "function"` form on
`/v1/chat/completions`) and the flat Responses-API form on `/v1/responses`. Docs note the gateway emits
empty arguments objects for parameterless functions.

### POST /v1/responses — OpenAI Responses API shape (Codex CLI)

```bash
curl -s "https://evren-llmapi.ssyz.org.tr/v1/responses" \
  -H "Authorization: Bearer $EVREN_API_KEY" \
  -H "Content-Type: application/json" \
  -d '{
    "model": "glm-5.3",
    "input": "Hava durumu kontrolü"
  }'
```

Request uses `input` (flat tool form: `type: "function"`, `name`, `parameters`). Full response schema
**UNKNOWN** beyond "OpenAI Responses API shape".

### POST /v1/messages — Anthropic Messages API (Claude Code compatibility)

Documented as implemented ("Geçit Anthropic Messages API'sini de uygular (POST /v1/messages): akış, araç
çağırma, görsel ..."). Configured via `ANTHROPIC_BASE_URL`/`ANTHROPIC_AUTH_TOKEN` env vars for Claude
Code. Claude model names are not recognized — map them to EVREN ids. Schema **UNKNOWN** (Anthropic
Messages contract implied).

### GET /v1/terms/status, GET /v1/terms/text, POST /v1/terms/accept — terms gate

The documented 3-step onboarding (verbatim curl, key placeholder substituted):

```bash
# 1) note the current_version number
curl "https://evren-llmapi.ssyz.org.tr/v1/terms/status" \
  -H "X-API-Key: $EVREN_API_KEY"
```

```json
{
  "current_version": 1,
  "is_material": true,
  "doc_path": "docs/legal/LLM_TERMS_OF_SERVICE_v1.md",
  "accepted": false
}
```

```bash
# 2) read the text
curl "https://evren-llmapi.ssyz.org.tr/v1/terms/text" \
  -H "X-API-Key: $EVREN_API_KEY"
```

```json
{
  "version": 1,
  "doc_path": "docs/legal/LLM_TERMS_OF_SERVICE_v1.md",
  "content": "# EVREN LLM Gateway — Kullanım Şartları ...\n\n(tam metin)"
}
```

```bash
# 3) send back the number you noted as-is
curl -X POST "https://evren-llmapi.ssyz.org.tr/v1/terms/accept" \
  -H "X-API-Key: $EVREN_API_KEY" \
  -H "Content-Type: application/json" \
  -d '{"version": 1}'
```

```json
{
  "accepted_version": 1,
  "accepted_at": "2026-09-15T16:21:24.012042+00:00"
}
```

Documented behavior: required **once per account**; not asked again unless a new *material* version is
published (`is_material` flag). Skipping it → **`403 terms_not_accepted`** on inference calls. The docs
stress this gate has "no counterpart in OpenAI's contract — EVREN-specific".

### POST /v1/embeddings

```bash
curl -s "https://evren-llmapi.ssyz.org.tr/v1/embeddings" \
  -H "Authorization: Bearer $EVREN_API_KEY" \
  -H "Content-Type: application/json" \
  -d '{
    "model": "qwen3-embedding-8b",
    "input": ["Örnek arama metni"]
  }'
```

Model card: Matryoshka, adjustable vector dimension 32–4096. Response schema **UNKNOWN** (OpenAI
embeddings contract implied); how the dimension is requested (`dimensions` param?) is **UNKNOWN**.

### POST /v1/rerank — document reranking (not in OpenAI; "Cohere/Jina-compatible")

```bash
curl -s "https://evren-llmapi.ssyz.org.tr/v1/rerank" \
  -H "Authorization: Bearer $EVREN_API_KEY" \
  -H "Content-Type: application/json" \
  -d '{
    "model": "qwen3-reranker-8b",
    "query": "Sorgu metni",
    "documents": ["Belge 1", "Belge 2"]
  }'
```

Request: `query` (string), `documents` (string array). Response schema **UNKNOWN** (Cohere/Jina-style
implied). The underlying model is multimodal but the gateway currently accepts **text documents only**.

### POST /v1/ocr — document OCR

```bash
curl -s "https://evren-llmapi.ssyz.org.tr/v1/ocr" \
  -H "Authorization: Bearer $EVREN_API_KEY" \
  -H "Content-Type: application/json" \
  -d '{
    "model": "dots-ocr",
    "image": "data:image/png;base64,iVBORw0KGgo..."
  }'
```

- `dots-ocr` and `deepseek-ocr-2` are served **only** on `/v1/ocr`; calling them via
  `/v1/chat/completions` returns **`400 endpoint_mismatch`**.
- Request: `model`, `image` (base64 data URL). Response schema **UNKNOWN**.
- `deepseek-ocr-2` runs in a batch queue ("Toplu iş kuyruğunda çalışır") — latency characteristics
  **UNKNOWN**; `dots-ocr` is the interactive path and can emit SVG for figures/tables.

### POST /v1/audio/transcriptions — speech → text (Whisper-compatible)

```bash
curl -s "https://evren-llmapi.ssyz.org.tr/v1/audio/transcriptions" \
  -H "Authorization: Bearer $EVREN_API_KEY" \
  -F "file=@ornek.wav" \
  -F "model=qwen3-asr-1.7b" \
  -F "response_format=srt"
```

- `multipart/form-data` (on Android: OkHttp `MultipartBody`).
- `response_format`: `srt` | `json` | `text` | `verbose_json`.
- Model: `qwen3-asr-1.7b`, 30 languages (Turkish confirmed). Audio window ≈ 30 s per model card;
  behavior for longer files **UNKNOWN**.

### POST /v1/audio/speech — text → speech (OpenAI TTS-compatible)

```bash
curl -s "https://evren-llmapi.ssyz.org.tr/v1/audio/speech" \
  -H "Authorization: Bearer $EVREN_API_KEY" \
  -H "Content-Type: application/json" \
  -d '{"model": "voxcpm2", "input": "Merhaba, EVREN!", "response_format": "mp3"}' \
  --output merhaba.mp3
```

- "OpenAI'nin ses üretim sözleşmesini birebir izler" — fields `model`, `input`, `voice` ("default"; OpenAI
  voice names like `alloy`, `nova` also accepted), `instructions` (English voice description),
  `response_format`, `speed`. Formats: **mp3, wav, flac, opus, pcm**.
- Max 4,096 characters per request; longer text is split at sentence boundaries and concatenated into one
  file. Voice cloning / voice upload disabled on this endpoint.
- Streaming: `"stream": true` with `response_format: "pcm"` streams headerless **16-bit mono 48 kHz** PCM
  as sentences are produced (first audio ≈ 1 s). For Android, that's a raw PCM feed you can write to an
  `AudioTrack`.
- Errors come back as JSON `{"error":{"message":...}}` even on this binary endpoint (per the JS example).

### POST /v1/systemone — typed decision engine (EVREN-only; "Jev contract")

Not a text generator: given one text (optionally up to 4 embedded images, `clef` only) it answers typed
questions in one pass.

```bash
curl -s "https://evren-llmapi.ssyz.org.tr/v1/systemone" \
  -H "Authorization: Bearer $EVREN_API_KEY" \
  -H "Content-Type: application/json" \
  -d '{
    "model": "laya",
    "state": "Kargom iki haftadır gelmedi, iade istiyorum.",
    "questions": {
      "iade_talebi": {"type": "noul", "instructions": "Müşteri iade istiyor mu?"}
    }
  }'
```

Richer documented request (`state` may be an object like `{"body": "..."}`; question types `choice`
(with `criteria` map), `score` (with ordered `criteria` list), `noul` (yes/no probability)):

```json
{
  "model": "laya",
  "state": {"body": "Faturamdan iki kez ücret çekildi, iade etmezseniz aboneliği iptal edeceğim."},
  "questions": {
    "birim": {"type": "choice", "instructions": "Talebi hangi birim ele almalı?",
              "criteria": {"fatura": "ödeme, iade, ücret", "teknik": "hata, kesinti", "diger": "diğer"}},
    "aciliyet": {"type": "score", "instructions": "Ne kadar acil?",
                 "criteria": ["acil değil", "yakında", "kritik"]},
    "iptal_riski": {"type": "noul", "instructions": "Müşteri ayrılmakla veya iptal etmekle tehdit ediyor mu?"}
  }
}
```

Documented response (shortened example, verbatim):

```json
{
  "id": "…", "model": "laya",
  "answers": {
    "birim": {"type": "choice", "choice": "fatura",
              "probabilities": {"fatura": 0.97, "teknik": 0.02, "diger": 0.01},
              "confidence": 0.86, "answer_confidence": 0.97},
    "aciliyet": {"type": "score", "score": 1.4, "legend": {"0": "acil değil", "1": "yakında", "2": "kritik"}},
    "iptal_riski": {"type": "noul", "noul": 0.61}
  },
  "usage": {"input_tokens": 212, "output_tokens": 0, "truncated": false, "evren": {…}},
  "routing": {"model": "multilingual"}
}
```

- Limits: max **64 questions** per request. `laya`: default reading window 1,024 tokens (extendable to
  8,192 with `max_len`), overflow silently truncated + `truncated: true`. `clef`: 16,384-token window;
  max 4 embedded images (`data:image/...`, PNG/JPEG/WebP, 4 MiB each / 8 MiB total; remote URLs → 400);
  sending images to `laya` → 400; sending to chat endpoint → 400. No batch endpoint for `clef`.
- Batch variant: `POST /v1/systemone/batch` — `{"model": "laya", "states": [...up to 64 texts...], "questions": {...}}`
  → `{"results": [{"answers": {...}, ...}]}`.
- `laya` routes between an original checkpoint (English) and EVREN's Turkish fine-tuned checkpoint
  (`routing.model` in the response shows which answered). Known weakness per docs: indirect
  cancel/churn threats; validate thresholds on your own data.
- Use threshold on `answer_confidence` / `probabilities` for decisioning; `noul` = probability of "yes".

### GET /v1/quota — limits & current usage

Documented: `GET /v1/quota?model=<api_name>` returns `concurrency_limit`, `current_requests`/`concurrent_requests`,
and (when the model is busy) `model_concurrency_limit`. Daily remaining tokens and reset time are also
readable here, and come on every response as `X-Evren-Daily-Remaining-Tokens` (plus `X-Evren-Daily-Limit-Tokens`
/ `X-Evren-Daily-Reset` per the live header list). Full response schema **UNKNOWN** (no example given).

### Error contract (documented)

Every 429 carries a `Retry-After` header and an `error.code`. Documented codes:

| `error.code` | Meaning (per docs) |
|---|---|
| `concurrency_limit_exceeded` | Account's total concurrent-request cap is full |
| `fair_share_limit_exceeded` | Per-model fair-share slot exhausted while the model is busy; your share is in `error.evren.concurrency_limit` |
| `rate_limit_exceeded` | The API key's per-minute request limit exceeded |
| `token_rate_limit_exceeded` | Short token window full; `error.evren.resets_at` gives the reset instant |
| `daily_token_limit_exceeded` | Daily token quota exhausted (sum over all your keys) |
| `terms_not_accepted` | (HTTP 403) Terms not accepted yet |
| `endpoint_mismatch` | (HTTP 400) OCR model called on `/v1/chat/completions` |
| `model_capacity_exhausted` | (HTTP **503**) Fleet momentarily full — retry shortly |

Also documented:
- **`error.evren`** — EVREN-specific sub-object in error bodies (remaining quota, alternative model,
  terms version to accept, `concurrency_limit`, `resets_at`). Official SDKs silently ignore it.
- **`X-Evren-Credits-*`** response headers — HOLD/remaining balance info ("kredi ekonomisinin
  şeffaflığı için"); observed names `X-Evren-Credits-Held`, `X-Evren-Credits-Remaining`.
- 429 vs 503 distinction: 429 = account quota; 503 = momentary server saturation.
- Error messages are Turkish; error `type`/`code` are stable English tokens.

---

## Model fleet

**Reported by third-party docs (EVREN site + public registry endpoint), not guaranteed.** Snapshot of
2026-10-27 from `GET https://api.ssyz.org.tr/api/v1/public/llm-stats` (`online_models: 16,
total_models: 16`) cross-checked against the `/llm-inference#model-fleet` cards. All models run on
domestic H200 hardware. The registry exposes: `api_name`, `hf_repo`, `task`, `context_length`,
`max_output_tokens`, `concurrency_limit`, `capabilities{tools, thinking, image_input, video_input,
response_format, reasoning_effort}`, `is_auto_candidate`, `is_flagship`, `license_name`, `load`,
`speed_tps`.

| api_name | Upstream (hf_repo) | Task | Context | Max out | Concurrency | License (as labeled) |
|---|---|---|---|---|---|---|
| `auto` | evren/auto | routing mode, not a model | — | — | — | — |
| `glm-5.3` (flagship) | zai/glm-5.3-fp8 | chat | 512K | 16K | 96 | zai-glm |
| `deepseek-v4.1-flash` | deepseek/deepseek-v4.1-flash | chat | 1M | 64K | 256 | MIT |
| `mimo-v2.6-pro` | xiaomi/mimo-v2.6-pro | chat | 1M | 16K | 64 | MIT |
| `qwen3.8-flash-next` | qwen/qwen3.8-flash-next | chat | 256K | 16K | 217 | Apache-2.0 |
| `gemma-4-31b` | google/gemma-4-31b | chat | 256K | 16K | 200 | gemma |
| `qwen3-vl-30b` | qwen/qwen3-vl-30b-a3b | vision_chat | 256K | 16K | 108 | Apache-2.0 |
| `qwen3-embedding-8b` | qwen/qwen3-embedding-8b | embedding | 40K | — | 108 | Apache-2.0 |
| `qwen3-reranker-8b` | qwen/qwen3-vl-reranker-8b | rerank | 4K | — | 108 | Apache-2.0 |
| `qwen3-guard-4b` | qwen/qwen3guard-gen-4b | guard | 32K | — | 108 | Apache-2.0 |
| `laya` | evren/laya-tr-v5 | decision | 1K (8K with `max_len`) | — | 64 | Apache-2.0 |
| `clef` | Cloudflare/clef | decision | 16K | — | 64 | Apache-2.0 |
| `deepseek-ocr-2` | deepseek/deepseek-ocr-2 | ocr (batch queue) | 8K | — | 108 | MIT |
| `dots-ocr` | rednote/dots.mocr | ocr (interactive, SVG) | 128K | — | 108 | MIT |
| `qwen3-asr-1.7b` | qwen/qwen3-asr-1.7b | audio_transcription | 32K (audio ~30 s) | — | 108 | Apache-2.0 |
| `voxcpm2` | openbmb/VoxCPM2 | tts | 4,096 chars/req | — | 24 | Apache-2.0 |

Also named in the docs but **not** in the live registry:
- `deepseek-v4-flash` — **retired** ("Emekliye ayrıldı"): the old name redirects to `deepseek-v4.1-flash`
  until **2027-01-01**. Still visible in 30-day usage history.
- `clef-flash` — "Clef ailesinin hızlı üyesi" (Qwen3.5-9B backbone + shared decision head, Cloudflare):
  fast image-capable decision model, max 4 images, `/v1/systemone` only. Present in the site's catalog
  metadata but not in the current registry — availability **UNKNOWN**.

Model-card claims (marketing/benchmark figures from the docs, unverified): glm-5.3 "most capable model in
the fleet"; deepseek-v4.1-flash DeepSWE 77.0 / Terminal-Bench 4.0 42.3, adjustable thinking budget 1–100;
mimo-v2.6-pro "largest model" 1,020B params (~42B active MoE), DeepSWE 71.9, OSWorld-Verified 82.0,
accepts text+image+video+audio; qwen3.8-flash-next 180B/~6B active MoE; gemma-4-31b 31.3B dense with
vision encoder; qwen3-embedding-8b "1st on Turkish TR-TEB (64.58)", Matryoshka 32–4096 dims;
dots-ocr olmOCR 83.9; voxcpm2 48 kHz, Turkish WER 0.82%, ~8× realtime, first audio ≈1 s; laya 0.32B
mmBERT-base Turkish fine-tune; deepseek-v4.1-flash params "763B · 552B backbone + 196B Engram · ~16B
active" (as written on the card).

`auto` routing: "İsteğin yetenek, bağlam ve anlık filo yükünü değerlendirir" — picks a model by
capability, context and live load; resolved model is echoed in response `model` and
`X-Evren-Routed-Model`. `is_auto_candidate` models: glm-5.3, deepseek-v4.1-flash, mimo-v2.6-pro,
qwen3.8-flash-next, gemma-4-31b, qwen3-vl-30b.

---

## Capability matrix

From registry `capabilities` flags + the fleet cards' capability tags (2026-10-27):

| Model | Text gen | Chat | Tools | Thinking | Reasoning effort | Structured output | Image in | Video in | Audio in | Streaming | Notes |
|---|---|---|---|---|---|---|---|---|---|---|---|
| glm-5.3 | ✔ | ✔ | ✔ | ✔ | ✔ (1–100?) | ✔ (`response_format`) | ✖ | ✖ | ✖ | ✔ | flagship; no vision |
| deepseek-v4.1-flash | ✔ | ✔ | ✔ | ✔ | ✔ | ✔ | ✔ | ✖ | ✖ | ✔ | 64K max out; `<think>` special tokens |
| mimo-v2.6-pro | ✔ | ✔ | ✔ | ✔ | ✖ | ✔ | ✔ (≤8) | ✔ | ✔ | ✔ | `video_url`, `input_audio`, `audio_url` (embedded only) |
| qwen3.8-flash-next | ✔ | ✔ | ✔ | ✔ | ✔ | ✔ | ✔ (≤8) | ✖ | ✖ | ✔ | highest concurrency |
| gemma-4-31b | ✔ | ✔ | ✔ | ✔ | ✖ | ✔ | ✔ (≤8) | ✖ | ✖ | ✔ | low-latency daily driver |
| qwen3-vl-30b | ✔ | ✔ (vision) | ✔ | ✖ | ✖ | ✔ | ✔ (≤8) | model-capable, gateway video input currently **off** | ✖ | ✔ | doc/chart/screenshot understanding |
| qwen3-embedding-8b | — | — | — | — | — | — | ✖ | ✖ | ✖ | — | embeddings, dims 32–4096 |
| qwen3-reranker-8b | — | — | — | — | — | — | ✖ | ✖ | ✖ | — | rerank; text documents only at gateway |
| qwen3-guard-4b | classify | ✔ (guard via chat) | — | — | — | ✔ | ✖ | ✖ | ✖ | ✔ | prompt check (user msg) or response check (user+assistant) |
| laya | ✖ (no text out) | — | — | — | — | typed answers | ✖ | ✖ | ✖ | — | `/v1/systemone` only; TR fine-tune |
| clef | ✖ (no text out) | — | — | — | — | typed answers | ✔ (≤4) | ✖ | ✖ | — | `/v1/systemone` only |
| deepseek-ocr-2 | OCR out | ✖ | — | — | — | ✔ | ✔ (as `image`) | ✖ | ✖ | — | `/v1/ocr` only, batch queue |
| dots-ocr | OCR out + SVG | ✖ | — | — | — | ✔ | ✔ (as `image`) | ✖ | ✖ | — | `/v1/ocr` only, interactive |
| qwen3-asr-1.7b | transcript | ✖ | — | — | — | srt/json/text/verbose_json | ✖ | ✖ | ✔ (file) | — | `/v1/audio/transcriptions` |
| voxcpm2 | speech | ✖ | — | — | — | mp3/wav/flac/opus/pcm | ✖ | ✖ | ✖ | ✔ (PCM stream) | `/v1/audio/speech`; `instructions` voice prompt |

Streaming (SSE) is supported on `/v1/chat/completions` (`stream: true`) and by extension `/v1/responses`;
documented explicitly for chat. Guard output is rendered as plain text lines like `Safety: Unsafe`,
`Categories: Non-violent Illegal Acts`, `Refusal: Yes` inside `message.content` (exact structure
**UNKNOWN** — appears to be a text block, not JSON).

---

## Terms & quotas

### Rate limits / quotas (server-driven config — verify at runtime)

| Limit | Value (2026-10-27) | Source |
|---|---|---|
| Daily token quota | **15,000,000 tokens/day**, "valid until 2026-11-01" (`daily_token_quota_until: 2026-11-01T03:00+03:00`) | `/llm-inference` quota block + public llm-stats endpoint. Covers LLM + OCR + embedding + rerank + decision models, summed over **all** API keys; creating more keys does not raise it. Resets daily at **03:00 TSİ (UTC+3)** |
| Throughput | **500k TPM** burst ("Dakikalık Hacim (TPM Burst)"); single huge requests (>500k tokens, 1M-context models) are let through without hitting the rate limit | landing page + docs card |
| Concurrency | **32** simultaneous requests per API key | landing page |
| Per-model concurrency | registry `concurrency_limit` (24–256; "Dinamik kota" if null) | registry |
| Minute-limit backoff | Max **60 s** wait; the account is never locked | docs |
| Prefix-cache discount | Cached input tokens count **3%** toward quota | docs |
| Errors | 429 = account quota (with `Retry-After`), 503 = fleet full | docs |

Quota values are dynamic ("Dinamik kota"); earlier same-day fetches showed a different daily figure, so
read `GET /v1/quota` and the `X-Evren-Daily-*` headers at runtime instead of hardcoding.

### Pricing / costs

- All inference is currently **free** independent of credit balance: "1 Kasım 2026 tarihine kadar tüm
  çıkarım istekleri kredi bakiyesinden bağımsız, ücretsiz sunulur" (free until **2026-11-01**).
  `/v1/models` `pricing` shows 0.0 with `currency: "CR"`, `free_until: "2026-11-01"`.
- After that date: **UNKNOWN**. The platform has a credit ("CR") economy — public config lists
  `credit_economy.llm_rate_per_1k_tokens: 2.0`, `inference_cr_per_call: 0.001`,
  `welcome_credits/initial_grant_cr: 1000`, but the exact LLM token pricing after 2026-11-01 is not
  documented. The `X-Evren-Credits-Held` / `X-Evren-Credits-Remaining` headers will report balance holds.
- Credits are earned by contributions (labeling, dataset sharing) or granted (1000 CR on signup);
  e-Devlet identity required. Training GPU pricing exists separately (tiered) — irrelevant to inference.

### API terms / licensing (commercial integration relevance)

- **Gateway ToS** ("EVREN LLM Gateway — Kullanım Şartları", `docs/legal/LLM_TERMS_OF_SERVICE_v1.md`) is
  delivered **only through the API** (`GET /v1/terms/text`). There is no public web copy: the site footer's
  "Kullanım Şartları" and "Gizlilik" links are `mailto:ssyz@ssb.gov.tr` links. A commercial integrator must
  fetch the text via the API and evaluate it there. The full text is therefore **UNKNOWN** to this research.
- Acceptance is per-account and mandatory before first call (`403 terms_not_accepted` otherwise);
  re-acceptance only on a new *material* version (`is_material: true`).
- **Per-model licenses** (as labeled in the registry — verify against the upstream repos before shipping):
  MIT (`mimo-v2.6-pro`, `deepseek-v4.1-flash`, `deepseek-ocr-2`, `dots-ocr`), Apache-2.0 (Qwen family,
  `voxcpm2`, `laya`, `clef`), `gemma` (Gemma license — has its own use restrictions),
  `zai-glm` (Z.ai GLM license — terms not public here).
- Data sovereignty claims (marketing, but contract-relevant for public-sector work): request, response and
  usage records processed and stored in Turkey on national bare-metal infrastructure, no transfer abroad;
  auditable usage/cost records; user/org credit isolation. Platform operated under SSB.
- Identity: e-Devlet login with one account per TCKN (Turkish national ID) per the credit-economy rules —
  relevant if you expected anonymous/self-serve signup for an international app. **UNKNOWN:** whether
  non-citizen or corporate API access exists (contact `ssyz@ssb.gov.tr`).

---

## Gaps & risks for an Android client

1. **Terms gate is a hard 403** — build the 3-step `terms/status` → `terms/text` → `terms/accept` flow
   (or at least the accept call) into onboarding; surface the Turkish ToS text to the user. Re-check
   `is_material` on app start.
2. **Auth header choice:** docs accept `X-API-Key` or `Authorization: Bearer`. OpenAI-compatible Kotlin
   SDKs will send Bearer automatically. Store the `evren_llm_...` key in Android Keystore/EncryptedSharedPreferences;
   keys are shown once at creation ("Bu anahtarı şimdi kopyalayın. Bir daha gösterilmeyecek.") and can be
   rotated with a grace period. Optional per-key daily token cap is a useful safety valve for a shipped app.
3. **SSE keep-alive comments:** server emits `: keep-alive` every 10 s. OkHttp's `EventSource` handles
   comments; a hand-rolled line parser must skip lines starting with `:`. Expect long silent stretches on
   thinking models before first token.
4. **Image payloads are base64-only** — remote URLs return 400. That means bigger request bodies on mobile:
   downscale to ≤1024 px long edge before encoding (docs recommend this; also cheaper tokens). Watch the
   `X-Evren-Images-Dropped` header (semantics unverified) and the ≤8-image cap. `X-Evren-Media-Id` /
   `X-Evren-Quota-Weight` / `X-Evren-Routing-Reason` headers also exist but are undocumented.
5. **429/503 retry policy:** honor `Retry-After`; distinguish `daily_token_limit_exceeded` (wait for
   03:00 TSİ reset) from `fair_share_limit_exceeded`/`concurrency_limit_exceeded` (back off, lower
   parallelism; `GET /v1/quota` gives your concurrency ceiling) and `503 model_capacity_exhausted`
   (transient). `error.evren.resets_at` / `error.evren.concurrency_limit` give specifics — parse
   defensively since official SDKs ignore these fields.
6. **Turkish user-facing error messages**; switch on `error.code`/`error.type`, not `message`.
7. **`max_tokens` includes thinking** — budget generously (≥4096 on reasoning models) or send
   `thinking: false` / use the per-key thinking toggle, or responses come back empty with
   `finish_reason: "length"`. Handle `delta.reasoning` / `delta.reasoning_content` separately from
   `delta.content` if you render thinking.
8. **Endpoint pinning:** OCR models only on `/v1/ocr` (`endpoint_mismatch` otherwise); `laya`/`clef` only
   on `/v1/systemone` (`400` on chat). TTS returns binary (or raw PCM stream) — different OkHttp response
   handling than JSON.
9. **Long-term pricing unknown** after 2026-11-01; quota values are server-side config that already
   changed during this research. Fetch limits at runtime (`GET /v1/quota`, `X-Evren-Daily-*`) and design
   for graceful degradation.
10. **Turkish identity (e-Devlet) requirement** for account creation may block consumer apps targeting
    non-Turkish users; confirm access model with the operator.
11. **No published SLA/status page contract** beyond live telemetry (`health: "iyi"`, `wait: "kisa"` on
    the public stats endpoint) — plan offline behavior accordingly. Fleet composition changes
    (models get retired, e.g. `deepseek-v4-flash` with a redirect window) — don't hardcode model ids;
    prefer `auto` or resolve via `GET /v1/models`.
12. **TLS only, HSTS enabled** (`max-age=31536000; includeSubDomains`) — certificate pinning feasible
    but note the gateway is on its own subdomain (`evren-llmapi.ssyz.org.tr`) separate from the portal API.

---

## Open questions

- Full text of the LLM Gateway ToS (`docs/legal/LLM_TERMS_OF_SERVICE_v1.md`) — API-only; commercial-use
  rights/obligations unverified. **UNKNOWN**
- Post-2026-11-01 pricing and whether credits are consumed per token or per call. **UNKNOWN**
- Response schemas for `/v1/embeddings`, `/v1/rerank`, `/v1/ocr`, `/v1/quota`, `/v1/responses`,
  `/v1/messages` — request shapes documented, responses not. **UNKNOWN**
- Exact reasoning-effort parameter name/range on `deepseek-v4.1-flash` / `qwen3.8-flash-next` / `glm-5.3`
  ("1–100 adjustable thinking budget" on the model card). **UNKNOWN**
- Semantics of `X-Evren-Images-Dropped`, `X-Evren-Media-Id`, `X-Evren-Quota-Weight`,
  `X-Evren-Routing-Reason`, `X-Evren-Credits-Held` (names confirmed via CORS expose list; behavior not
  documented). **UNKNOWN**
- Max request body size, max audio file size/duration for `/v1/audio/transcriptions`, per-request timeouts.
  **UNKNOWN**
- Whether `GET /v1/models` returns short ids or repo names (docs say both are accepted as `model` input).
  **UNKNOWN**
- Availability of `clef-flash` (in site catalog metadata, absent from live registry). **UNKNOWN**
- Whether both auth headers are accepted on every endpoint simultaneously / precedence. **UNKNOWN**
- CORS-exposed but undocumented: nothing indicates an official Kotlin SDK or mobile best-practice guide.
  **UNKNOWN**

---

## Evidence log

| Source | What it confirmed |
|---|---|
| `https://evren.ssyz.org.tr/llm-inference/` (rendered DOM, 2026-10-27) | Product claims; live telemetry (1.1T tokens, 16/16 online models, ~10k tok/s); quota block (15M tokens/day until 2026-11-01, 500k TPM burst, 32 concurrent, free until 2026-11-01); full model fleet cards with capabilities, context windows, concurrency, licenses, benchmark claims; `auto` routing; architecture (Keycloak auth, vLLM on H200/InfiniBand, SSE streaming); data-sovereignty statements; Python SDK sample |
| Site JS bundle `assets/LlmModelCatalogPage-CvZ3UAU5.js` (publicly served) | API reference content: auth note (Bearer **and** X-API-Key both accepted), endpoint cards (paths, content types, exact curl), documented response schemas for `/v1/models`, `/v1/chat/completions`, `/v1/terms/*`, `/v1/systemone`, terms-gate 3-step flow + `403 terms_not_accepted`, error-code table, `error.evren` / `X-Evren-Credits-*` extensions, `GET /v1/quota` fields, rate-limit/quota card (15M/day dynamic, 500k TPM, 60 s max backoff, 3% cache weight), SSE `: keep-alive` heartbeat, reasoning-model caveats, multimodal limits (≤8 images, base64-only), OCR endpoint mismatch rule, Whisper/TTS request formats, Claude Code / Anthropic compatibility, tool-calling shapes |
| Site JS bundle `assets/modelCatalogMeta-CdBs5onl.js` | Per-model descriptions, retired `deepseek-v4-flash` (redirect to `deepseek-v4.1-flash` until 2027-01-01), `clef-flash` existence, param counts, thinking-budget 1–100, image token accounting |
| Site JS bundles `assets/LlmInferencePublicPage-*.js`, `assets/usePublicConfigs-*.js`, `assets/usePublicLlmStats-*.js` | Fleet card data source (registry fields), "Dinamik kota" note, public stats/config endpoints |
| Site JS bundle `assets/UserGuidePage-RNVWTwIQ.js` | Platform API base `https://api.ssyz.org.tr/api/v1`, `X-API-Key` + `evren_`-prefixed platform keys (distinct from `evren_llm_...` gateway keys) |
| Site JS bundle `assets/ApiKeysPage-WaI6vgo2.js` | Per-key daily cap, thinking-mode toggle, key rotation with grace period, show-once secret |
| `curl https://api.ssyz.org.tr/api/v1/public/llm-stats` (public GET, 2026-10-27) | Live fleet registry: 16/16 online entries with `api_name`, `hf_repo`, `task`, `context_length`, `max_output_tokens`, `concurrency_limit`, `capabilities{tools,thinking,image_input,video_input,response_format,reasoning_effort}`, `license_name`; `daily_token_quota: 15000000` until `2026-11-01T03:00+03:00`; traffic stats (1.11T tokens, 25.1M requests, peak 32,195 tok/s) |
| `curl https://api.ssyz.org.tr/api/v1/configs/public` (public GET) | `llmapi.pricing_free_until: 2026-11-01`; credit-economy rates (e.g. `llm_rate_per_1k_tokens: 2.0`, welcome 1000 CR) |
| `curl -i https://evren-llmapi.ssyz.org.tr/v1/models` (no key, 2026-10-27 12:32 UTC) | **401**, `{"error":{"message":"API anahtarı eksik","type":"authentication_error","param":null,"code":"unauthorized"}}`; full response-header inventory via `access-control-expose-headers`; HSTS |
| `curl -i https://evren-llmapi.ssyz.org.tr/v1/terms/status` (no key, same time) | Identical 401 + body — no anonymous access to any `/v1` endpoint |
| `https://evren.ssyz.org.tr/` footer HTML/JS | "Kullanım Şartları" / "Gizlilik" are `mailto:ssyz@ssb.gov.tr` links — no public legal pages |

Not done (by design): no authenticated requests, no inference calls, no use of any demo/real key,
no account creation (e-Devlet login not attempted).