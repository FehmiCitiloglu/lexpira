# EVREN LLM API — Current Model & Capability Research (Phase 4 prep)

Research date: 2026-10-28 (UTC+03). Supersedes/extends `docs/research/evren-api-capabilities.md`
(Phase 1, 2026-10-27). Everything below was re-verified on 2026-10-28 against the live sources listed
in the Evidence log. **No API key was used, requested, or accepted; no inference call was made.**
Every claim carries a source tag `[S#]` or an explicit **UNVERIFIED** marker.

Audience: Android/Kotlin engineers extending the `core/ai` stack for Phase 4
(dictionary/translation features).

---

## 0. What the existing code assumes — and what the docs say today

Code read (Phase 1, written 2026-10-27) in this repo:
`core/ai/provider-evren` (`EvrenConfig`, `EvrenApiModels`, `EvrenHttpClient`, `EvrenProvider`,
`EvrenModelDiscovery`), `core/ai/api` (`AIProvider`, `AIInferenceRequest`, `AIModel`, `AICapability`),
`core/ai/domain` (`ExplainWordService`, `ContextualExplanation`, `ExplanationPromptBuilder`).

| Code assumption | Where | Docs status 2026-10-28 |
|---|---|---|
| Base URL `https://evren-llmapi.ssyz.org.tr/v1` | `EvrenConfig.DEFAULT_BASE_URL` | ✅ confirmed [S2] |
| Auth via `X-API-Key` header (`HEADER_API_KEY`) | `EvrenHttpClient` | ✅ confirmed: "hem `Authorization: Bearer *** düz `X-API-Key` başlığı kabul edilir" [S2] |
| `GET /v1/models` returns `{object, data[{id, object, created, owned_by, task, modalities, pricing}]}` | `EvrenModelsResponse`/`EvrenModelEntry` | ✅ schema unchanged [S2] |
| `POST /v1/chat/completions` with `model`, `messages[{role,content}]`, `max_tokens`, `temperature`, `stream` | `EvrenChatRequest` | ✅ still documented [S2]; docs additionally accept `thinking`, `tools`/`tool_choice`, `stream_options`, multimodal content parts [S2] — code sends none of those yet |
| `auto` is routing mode, not a model | `EvrenProvider.complete` | ✅ "Bu bir model değil, yönlendirme kipidir" [S2] |
| Terms: `GET /v1/terms/status`, `GET /v1/terms/text`, `POST /v1/terms/accept {version}` | `EvrenConfig` paths | ✅ unchanged shapes [S2] |
| `GET /v1/quota` | `EvrenConfig.PATH_QUOTA` | ✅ documented; fields `concurrency_limit`, `concurrent_requests`, `model_concurrency_limit` (when busy), plus daily remaining tokens + reset [S2] |
| Headers `X-Evren-Credits-Remaining`, `X-Evren-Routed-Model`, `X-RateLimit-Remaining-Requests`, `X-RateLimit-Remaining-Tokens`, `X-Evren-Daily-Remaining-Tokens`, `Retry-After` | `EvrenConfig` | ✅ all present in the gateway's live `access-control-expose-headers` list (probe 2026-10-28) [S6]; names identical to Phase 1 |
| Stable `error.code` tokens: `concurrency_limit_exceeded`, `fair_share_limit_exceeded`, `rate_limit_exceeded`, `token_rate_limit_exceeded`, `daily_token_limit_exceeded`, `terms_not_accepted`, `endpoint_mismatch`, `model_capacity_exhausted`, `unauthorized` | `EvrenErrorCodes`, `EvrenHttpClient.mapError` | ✅ all still documented [S2] |

**Differences / additions vs what the code knows (all non-breaking, but actionable):**

1. **New documented endpoint `GET /v1/models/{model}`** — single model card returning
   `context_length`, `default_max_output_tokens`, `capabilities {tools, thinking, reasoning_effort,
   reasoning_effort_values, reasoning_effort_aliases, vision, max_images_per_request, response_format,
   seed, top_k, stop}`, `precision`, `pricing`. Unknown/forbidden model → **404
   `{"error":{"code":"model_not_found","evren":{"suggested_models":["glm-5.3"]},...}}`** [S2].
   `EvrenModelDiscovery` currently only calls `GET /v1/models`; `AIModel.maxContextTokens /
   maxOutputTokens / capabilities` could be filled from this card endpoint. **`model_not_found` is not
   in `EvrenErrorCodes`** — add it (or map to `AppError.Http(404, …)` which the current `mapError`
   already does by fallthrough).
2. **New documented endpoint `POST /v1/responses/input_tokens`** — pre-flight input-token count
   (see §3d) [S2].
3. **New documented endpoint `POST /v1/moderations`** — OpenAI moderation contract backed by
   `qwen3-guard-4b`; free (not counted against daily quota) [S2].
4. **Responses API is richer than Phase 1 recorded**: `POST /v1/responses` supports
   `previous_response_id` chaining with server-side storage (7-day retention, see §4),
   `GET /v1/responses/{id}`, `DELETE /v1/responses/{id}`, `GET /v1/responses/{id}/input_items`;
   `background: true` and `conversation` are rejected with `400 unsupported_parameter` [S2].
5. **`error.evren` sub-object** (quota remainder, alternative model, terms version,
   `concurrency_limit`, `resets_at`, `suggested_models`) is documented; official SDKs ignore it [S2].
   `EvrenErrorBody` has no `evren` field (decode ignores unknown keys — safe, but the data is unused).
6. **Pricing/free window moved**: `free_until` / daily-quota validity is now **2026-12-01**
   (was 2026-11-01) — see §2/§3d. The docs' example payloads still literally show `"free_until":
   "2026-11-01"` but the page replaces that date with the live config value at render time [S2][S5].
7. Nothing the code assumes has been removed or renamed. The 2026-10-28 unauthenticated probe of
   `GET /v1/models` returns exactly the Phase 1 401 envelope
   `{"error":{"message":"API anahtarı eksik","type":"authentication_error","param":null,"code":"unauthorized"}}`
   with the same exposed-header list [S6].

---

## 1. Currently documented endpoints

Base for OpenAI-compatible clients: `https://evren-llmapi.ssyz.org.tr/v1`
(Anthropic clients: base `https://evren-llmapi.ssyz.org.tr` — the client appends `/v1/messages`) [S2].
All shapes below are from the docs' own API reference [S2] unless marked.

| Endpoint | Method | Documented request shape | Documented response shape |
|---|---|---|---|
| `/v1/models` | GET | auth header only | `{object:"list", data:[{id, object, created, owned_by, task, modalities, pricing{prompt_token_price, completion_token_price, currency("CR"), free_until}}]}` [S2] |
| `/v1/models/{model}` | GET | auth header only | model card: `context_length`, `default_max_output_tokens`, `capabilities{tools, thinking, reasoning_effort, reasoning_effort_values, reasoning_effort_aliases, vision, max_images_per_request, response_format, seed, top_k, stop}`, `precision`, `pricing`; 404 `model_not_found` + `error.evren.suggested_models` [S2] |
| `/v1/chat/completions` | POST | `model`, `messages[{role, content}]` (content = string or multimodal parts: `text`, `image_url` as **base64 data URL only**), `max_tokens`, `stream`, `stream_options{include_usage}`, `thinking` (bool), `tools`/`tool_choice` (nested `type:"function"` form) [S2] | `{id, object:"chat.completion", created, model (resolved repo name), choices[{index, message{role,content}, finish_reason}], usage{prompt_tokens, completion_tokens, total_tokens}}` [S2] |
| `/v1/responses` | POST | OpenAI Responses shape: `model`, `input`, flat `tools` (`type:"function"`, `name`, `parameters`), `previous_response_id`, `store:false` opt-out; `background:true` / `conversation` → `400 unsupported_parameter` [S2] | OpenAI Responses shape (**UNVERIFIED** beyond the chaining example: `id`, `output_text`, `usage.input_tokens`) [S2] |
| `/v1/responses/input_tokens` | POST | `{model (concrete — `auto` not accepted), instructions?, input, previous_response_id?}` [S2] | `{"object":"response.input_tokens","input_tokens":30}` [S2] |
| `/v1/responses/{id}` | GET/DELETE | — | read/delete a stored response [S2] |
| `/v1/responses/{id}/input_items` | GET | — | paginated input items of one turn [S2] |
| `/v1/messages` | POST | Anthropic Messages contract (streaming, tool calling, images, `count_tokens`) [S2] | Anthropic shape (**UNVERIFIED**) [S2] |
| `/v1/embeddings` | POST | `{model:"qwen3-embedding-8b", input:[...]}` [S2] | **UNVERIFIED** (OpenAI embeddings contract implied) |
| `/v1/rerank` | POST | `{model:"qwen3-reranker-8b", query, documents:[...]}` — text documents only at the gateway [S2][S3] | **UNVERIFIED** (Cohere/Jina-compatible per docs) |
| `/v1/ocr` | POST | `{model:"dots-ocr"\|"deepseek-ocr-2", image:"data:image/...;base64,..."}`; OCR models on any other endpoint → `400 endpoint_mismatch` [S2] | **UNVERIFIED** |
| `/v1/audio/transcriptions` | POST | `multipart/form-data`: `file`, `model:"qwen3-asr-1.7b"`, `response_format: srt\|json\|text\|verbose_json` [S2] | **UNVERIFIED** |
| `/v1/audio/speech` | POST | `{model:"voxcpm2"` (alias `tts-1`), `input`, `voice` ("default"; OpenAI names accepted), `instructions`, `response_format: mp3\|wav\|flac\|opus\|pcm`, `speed 0.25–4.0}`; ≤4,096 chars/req; `stream:true` + `pcm` → headerless 16-bit mono 48 kHz PCM [S2] | binary file / PCM stream; errors as JSON `{"error":{...}}` [S2] |
| `/v1/moderations` | POST | OpenAI moderation shape: `{model:"omni-moderation-latest"\|"text-moderation-latest"\|"qwen3-guard-4b"?, input}`; input = string, list (≤32 items, ≤32k chars each, ≤128k total) or one `{"type":"text"}` part list; no image parts (→ 400) [S2] | `{id, model:"qwen3-guard-4b", results:[{flagged, categories, category_scores (discrete 0.0/0.5/1.0), category_applied_input_types, evren{safety, guard_categories}}]}` [S2] |
| `/v1/systemone` (+`/v1/systemone/batch`) | POST | typed decision ("Jev contract"): `model:"laya"\|"clef"`, `state` (string or `{body}`), `questions{key: {type: choice\|score\|noul, instructions, criteria}}`; ≤64 questions/request; `laya` batch: ≤64 states; `clef`: ≤4 embedded images, no batch [S2] | `{id, model, answers{key: {type, choice/score/noul, probabilities, confidence, answer_confidence, legend}}, usage{input_tokens, output_tokens, truncated, evren{…}}, routing{model}}` [S2] |
| `/v1/terms/status` | GET | auth header | `{current_version, is_material, doc_path, accepted}` [S2] |
| `/v1/terms/text` | GET | auth header | `{version, doc_path, content}` (full ToS text; **only** place the ToS exists) [S2][S7] |
| `/v1/terms/accept` | POST | `{version}` (echo `current_version` as-is) | `{accepted_version, accepted_at}` [S2] |
| `/v1/quota` | GET | `?model=<api_name>` optional | documented fields: `concurrency_limit`, `concurrent_requests`, `model_concurrency_limit` (when the model is busy), daily remaining tokens + reset time; full schema **UNVERIFIED** (no example given) [S2] |

Error contract: every 429 carries `Retry-After` + `error.code`; documented codes (2026-10-28):
`concurrency_limit_exceeded`, `fair_share_limit_exceeded` (share in `error.evren.concurrency_limit`),
`rate_limit_exceeded`, `token_rate_limit_exceeded` (`error.evren.resets_at`),
`daily_token_limit_exceeded`, `terms_not_accepted` (403), `endpoint_mismatch` (400),
`model_capacity_exhausted` (503 = fleet momentarily full; 429 = account quota),
`model_not_found` (404, `/v1/models/{model}`), `previous_response_not_found` (400),
`unsupported_parameter` (400, `error.param` names the param), `unauthorized` (401) [S2][S6].
Messages are Turkish; `type`/`code` are stable English tokens [S2][S6][S7].

Streaming: `stream:true` → standard `text/event-stream`; server emits `: keep-alive` SSE comment every
10 s during long thinking (hand-rolled parsers must skip `:` lines); reasoning deltas arrive as
`delta.reasoning` or `delta.reasoning_content`, final text in `delta.content`;
`stream_options.include_usage:true` puts usage in the stream [S2].

Reasoning caveat: `max_tokens` **includes thinking tokens** (shared budget); docs recommend ≥2048,
prefer 4096 for DeepSeek/Qwen reasoning models; `thinking:false` disables thinking on all chat models;
per-key "Düşünme modu" toggle on `/api-keys` (explicit request param wins);
`<think>`/`</think>` are special tokens in DeepSeek-family models — escape them [S2].
`deepseek-v4.1-flash` model card claims an adjustable thinking budget 1–100; the model card endpoint
reports `reasoning_effort: true` with `reasoning_effort_values: null` and aliases
`{"medium":"high","minimal":"low"}` for glm-5.3 — exact parameter name/range **UNVERIFIED** [S2][S3].

---

## 2. Current model fleet (registry snapshot 2026-10-28)

Source: live public registry `https://api.ssyz.org.tr/api/v1/public/llm-stats` (16 online / 16 total),
cross-checked against the `/llm-inference/` fleet section and model-catalog metadata [S1][S3][S4].
Fleet composition is identical to Phase 1's 2026-10-27 snapshot — no model added or removed in 24 h.
Treat all figures as a snapshot; re-verify via `GET /v1/models` / `GET /v1/models/{model}` at runtime.

| api_name | Upstream (hf_repo) | Task | Context | Max out | Model concurrency | tools | thinking | resp_format | reasoning_effort | other input | License |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `auto` | evren/auto | routing mode | 32K (registry) | 16K | — (dynamic) | — | — | — | — | — | — |
| `glm-5.3` | zai/glm-5.3-fp8 | chat | 512K (registry; model card nominal 1M) | 16K | 96 | ✔ | ✔ | ✔ | ✔ | — | zai-glm |
| `deepseek-v4.1-flash` | deepseek/deepseek-v4.1-flash | chat | 1M | 64K | 256 | ✔ | ✔ | ✔ | ✔ | image | MIT |
| `mimo-v2.6-pro` | xiaomi/mimo-v2.6-pro | chat | 1M | 16K | 64 | ✔ | ✔ | ✔ | ✖ | image, video, audio (embedded) | MIT |
| `qwen3.8-flash-next` | qwen/qwen3.8-flash-next | chat | 256K | 16K | 217 | ✔ | ✔ | ✔ | ✔ | image | Apache-2.0 |
| `gemma-4-31b` | google/gemma-4-31b | chat | 256K | 16K | 200 | ✔ | ✔ | ✔ | ✖ | image | gemma |
| `qwen3-vl-30b` | qwen/qwen3-vl-30b-a3b | vision_chat | 256K | 16K | 108 | ✔ | ✖ | ✔ | ✖ | image (video input currently **off** at gateway) | Apache-2.0 |
| `qwen3-embedding-8b` | qwen/qwen3-embedding-8b | embedding | 40K | — | 108 | — | — | — | — | — | Apache-2.0 |
| `qwen3-reranker-8b` | qwen/qwen3-vl-reranker-8b | rerank | 4K | — | 108 | — | — | — | — | text docs only | Apache-2.0 |
| `qwen3-guard-4b` | qwen/qwen3guard-gen-4b | guard | 32K | — | 108 | — | — | ✔ | — | — | Apache-2.0 |
| `laya` | evren/laya-tr-v5 | decision | 8K (1K default reading window; `max_len` → 8K) | — | 64 | — | — | typed answers | — | — | Apache-2.0 |
| `clef` | Cloudflare/clef | decision | 16K | — | 64 | — | — | typed answers | — | ≤4 images | Apache-2.0 |
| `deepseek-ocr-2` | deepseek/deepseek-ocr-2 | ocr (batch queue) | 8K | — | 108 | — | — | ✔ | — | image | MIT |
| `dots-ocr` | rednote/dots.mocr | ocr (interactive, SVG out) | 128K | — | 108 | — | — | ✔ | — | image | MIT |
| `qwen3-asr-1.7b` | qwen/qwen3-asr-1.7b | audio_transcription | 32K (audio ≈30 s) | — | 108 | — | — | srt/json/text/verbose_json | — | audio file | Apache-2.0 |
| `voxcpm2` | openbmb/VoxCPM2 | tts | 4,096 chars/req | — | 24 | — | — | mp3/wav/flac/opus/pcm | — | — | Apache-2.0 |

- `response_format` = registry `capabilities.response_format` flag [S4]; per-model tool/thinking/
  reasoning-effort flags likewise [S4]. See §3c for what is and isn't documented about JSON output.
- Named in catalog metadata but **not** in the live registry [S3]: `deepseek-v4-flash` — retired
  ("Emekliye ayrıldı"), old name redirects to `deepseek-v4.1-flash` until **2027-01-01**; `clef-flash`
  — fast image-capable decision model, `/v1/systemone` only; live availability **UNVERIFIED**.
- `deepseek-v4.1-flash` carries revision note "17 Ekim 2026 sürümü — 18 Ekim 2026'dan beri hizmette" [S3].
- Marketing/benchmark card claims (params, DeepSWE/Terminal-Bench/OSWorld/TR-TEB/olmOCR/WER figures)
  are as published on the model cards [S3] — unverified third-party claims.

### Rate / concurrency limits (2026-10-28)

| Limit | Documented value | Source |
|---|---|---|
| Daily token quota | **15,000,000 tokens/day**, now valid until **2026-12-01 03:00 TSİ** (`daily_token_quota_until`) — covers LLM+OCR+embedding+rerank+decision models summed over all keys; more keys do not raise it; resets 03:00 TSİ daily | [S1][S4] |
| Throughput | **500k TPM burst**; single huge requests (>500k tokens on 1M-context models) pass without rate limiting | [S1][S2] |
| Account concurrency | **32 simultaneous requests per API key** | [S1] |
| Per-model concurrency | registry `concurrency_limit` 24–256 (dynamic "Dinamik kota" when absent) | [S4] |
| Minute-limit backoff | max **60 s** wait; account never locked | [S2] |
| Prefix-cache discount | cached input tokens count **3%** toward quota | [S1][S2] |
| Free pricing | all inference free independent of credit balance; `llmapi.pricing_free_until = 2026-12-01` (public config, changed from 2026-11-01 since Phase 1) | [S1][S5] |

**Observed 429 "max 4 concurrent requests" vs documented 32:** the docs do **not** document a
4-request concurrency limit anywhere [S1][S2][S4]. Two documented mechanisms could explain the
observation (both **UNVERIFIED** as the actual cause): (a) `fair_share_limit_exceeded` — when a model
is busy ("yoğun"): "Model yoğunken her hesabın o modelde açabileceği istek sayısı paylaştırılır"
(the account's share of a busy model is divided; registry `load` shows `glm-5.3`,
`deepseek-v4.1-flash`, `qwen3-guard-4b` as `yogun` today) [S2][S4]; (b) a per-account effective
concurrency lower than the advertised 32 ("Dinamik kota" policy). Documented remedy: query
`GET /v1/quota?model=<api_name>` for the real `concurrency_limit` / `concurrent_requests` and bound
parallelism to it; on 429 wait `Retry-After` and retry; on `503 model_capacity_exhausted` retry
shortly [S2]. Phase 4 client design should assume **≤4 concurrent until `/v1/quota` confirms
otherwise** and carry a request semaphore.

---

## 3. Phase 4 dictionary/translation needs

### (a) Sense disambiguation & short structured explanations
- Plain-text explain-in-context via `POST /v1/chat/completions` is fully supported on all six chat
  models; `glm-5.3`, `deepseek-v4.1-flash`, `mimo-v2.6-pro` are the strongest documented reasoners [S2][S3][S4].
- **Documented structured alternative:** `/v1/systemone` typed answers — `choice` (pick sense from
  criteria map, with `probabilities`, `confidence`, `answer_confidence`), `noul` (yes-probability),
  `score` (ordinal) — answered in one pass, `laya` TR fine-tuned (1K window, `max_len` → 8K;
  `clef` 16K window, ≤4 images) [S2][S3]. Well matched to "which sense fits this sentence?"
  disambiguation with a confidence value. Caveats documented: indirect cancel/churn threats are a
  known laya weakness (validate thresholds on own data); `max_len`, `lang`, `min_confidence` are
  ignored on `clef` [S2].
- Current `ExplanationPromptBuilder` asks for plain text with no JSON — safe with any model and
  remains a valid fallback (see §3c).

### (b) Sentence translation
- No dedicated translation endpoint or translation-specific model exists in the fleet [S3][S4].
  Translation is generic chat generation; `AICapability.TEXT_TRANSLATION` in code is claimed
  `INFERRED_FROM_NAME` and the docs neither confirm nor deny translation benchmarks — translation
  quality is **UNVERIFIED**. `mimo-v2.6-pro` and the Qwen/Gemma models are multilingual per cards [S3].
- Request shape: chat completions as today; short sentences fit easily in all context windows.

### (c) Structured output (response_format / JSON schema / tool calling)
- **Documented:** per-model capability flag `capabilities.response_format` — `true` for all six chat
  models, both OCR models and `qwen3-guard-4b` [S4]; the single-model card (`GET /v1/models/{model}`)
  lists `response_format` among "the parameters it accepts", alongside `seed`, `top_k`, `stop` [S2];
  the platform markets "yapılandırılmış JSON çıktı" (structured JSON output) as a supported work-area
  [S1]; the gateway claims full OpenAI REST-contract compatibility [S2].
- **NOT documented (UNVERIFIED):** the request shape — no example anywhere in the docs uses
  `response_format` on `/v1/chat/completions`; the strings `json_schema` and `json_object` do not
  appear in the docs. Whether strict JSON-schema mode works, and per-model JSON reliability, are
  **UNVERIFIED**.
- **Tool calling IS documented**: standard `tools`/`tool_choice` (nested function form) on
  `/v1/chat/completions` and the flat form on `/v1/responses`, with a full worked example; gateway
  emits empty arguments objects for parameterless functions; `tools: true` for the six chat models
  [S2][S4].
- **Documented structured fallback:** `/v1/systemone` typed answers (guaranteed schema) [S2], and
  `POST /v1/moderations` for classification-style checks (discrete scores, free) [S2].
- Practical Phase 4 recommendation: keep the current "prompt for plain text, sanitize" pipeline as
  the baseline; add an opt-in structured path behind `AICapability.STRUCTURED_OUTPUT` with tolerant
  extraction + plain-text fallback, since the JSON-mode contract is not documented.

### (d) Token & quota accounting
- Chat responses carry `usage{prompt_tokens, completion_tokens, total_tokens}` [S2]; code already maps
  these to `AIUsageRecord`.
- Every response exposes `X-RateLimit-Limit/Remaining-Tokens|Requests`, `X-RateLimit-Reset`,
  `X-Evren-Daily-Limit/Remaining-Tokens`, `X-Evren-Daily-Reset`, `X-Evren-Credits-Held/Remaining`
  (live header list [S6]); `GET /v1/quota` returns remaining daily tokens + reset + concurrency
  fields [S2].
- **New since Phase 1:** `POST /v1/responses/input_tokens` counts input tokens before sending
  (instructions + tool schemas included; chain counted via `previous_response_id`); result matches
  `usage.input_tokens` exactly (measured on glm-5.3, deepseek-v4.1-flash, qwen3.8-flash-next,
  mimo-v2.6-pro per docs); **free, not written to the daily quota**; does not accept `auto` [S2].
- `POST /v1/moderations` and `POST /v1/responses/input_tokens` are the only documented calls that do
  not consume daily quota; moderation still counts toward the per-minute request limit and the
  concurrency share [S2].
- Prefix-cache: cached input tokens weigh 3% toward quota [S1][S2].
- Daily quota window moved to 2026-12-01; pricing after that date is **UNVERIFIED** (credit economy:
  `llm_rate_per_1k_tokens: 2.0`, `inference_cr_per_call: 0.001`, welcome 1000 CR [S5]).

### (e) OCR / embeddings / rerank for future dictionary features
- `POST /v1/ocr` (`dots-ocr` interactive + SVG for figures/tables/chemistry; `deepseek-ocr-2` batch
  queue) — usable later for scanned-page dictionary lookup; request shape documented; **response
  schema UNVERIFIED** [S2][S3].
- `POST /v1/embeddings` (`qwen3-embedding-8b`, 40K context, Matryoshka **32–4096 dims**, "1st on
  Turkish TR-TEB 64.58" per card) — usable for glossary/sense similarity; request shape documented,
  **response schema and dimension parameter UNVERIFIED** [S2][S3][S4].
- `POST /v1/rerank` (`qwen3-reranker-8b`, 4K context) — usable for ranking candidate senses/synonyms
  by relevance to a query; request `query` + `documents[]`, text only; **response schema
  UNVERIFIED** [S2][S3].

---

## 4. Privacy-relevant facts

1. **Data sovereignty (documented):** "istek, yanıt ve kullanım kayıtları Türkiye'de, milli bare-metal
   altyapıda yürütülür; yurt dışına veri aktarımı yapılmaz" — request, response and usage records are
   processed and stored in Turkey, no cross-border transfer; "denetlenebilir kullanım ve maliyet
   kayıtları" (auditable usage and cost records); user/org credit isolation [S1].
2. **Server-side response storage (documented):** the Responses API stores every response on the
   gateway ("Geçit her yanıtı kendi deposunda saklar"); records are kept **7 days** (the window
   refreshes on each continuation), a chain can grow to max **1,000 turns**; `store: false` prevents
   storage (that response can't be chained); stored responses are readable via `GET /v1/responses/{id}`
   and deletable via `DELETE /v1/responses/{id}`; expired/deleted/foreign ids →
   `400 previous_response_not_found` [S2]. *Scope note: this retention statement is documented for the
   Responses API chain-store; retention for plain `/v1/chat/completions` requests is **UNVERIFIED** /
   **docs are silent**.*
3. **Terms acceptance flow (documented):** 3 API steps — `GET /v1/terms/status` (read `current_version`
   + `is_material`), `GET /v1/terms/text` (full ToS; the only place the ToS text exists — the site
   footer "Kullanım Şartları"/"Gizlilik" are `mailto:ssyz@ssb.gov.tr` links), `POST /v1/terms/accept`
   echoing the version. Required once per account; re-required only on a new **material** version;
   skipping → `403 terms_not_accepted` on inference. EVREN-specific gate, no OpenAI counterpart [S2][S7].
4. **Training-data policy: docs are silent.** Neither the public pages, the API reference, nor the
   model catalog say whether request/response content may be used for training or evaluation. Only
   related hint: the laya benchmark card notes "jevalt-bench TR (1.019 örnek, eğitimde yok)" (that
   benchmark set was not in training) — about the benchmark, not about user traffic [S2][S3].
   The actual policy may live in the API-only ToS text (`docs/legal/LLM_TERMS_OF_SERVICE_v1.md`) —
   **UNVERIFIED**, requires an authenticated `GET /v1/terms/text`.
5. **Account identity:** e-Devlet (Turkish e-Government) login, one account per TCKN; Keycloak-based
   key auth with scope/role/org isolation [S1][S7]. Relevant to shipping a consumer app.
6. Transmitted data per request is client-controlled; the Phase 1 privacy invariant in
   `ExplainWordService` (word + one sentence only) is unaffected by any API change.

---

## 5. Phase 4 integration implications

Operations to add: **explain word in context** (exists), **translate sentence**, **grammar notes**,
**synonym comparison**.

### Interface extensions needed
- `core/ai/api`:
  - `AIRequestType` already has `TRANSLATION`; add (or generalize) types for grammar/synonym
    operations, or introduce an operation-typed request model — `AIInferenceRequest` is already
    generic enough (systemPrompt + userContent) to carry all four operations without change.
  - `AICapability.STRUCTURED_OUTPUT` exists but is claimed `UNKNOWN` in `EvrenProvider`. Per
    `GET /v1/models/{model}` the docs now expose `capabilities.response_format` per model [S2][S4] —
    upgrade the claim to `CONFIRMED_BY_API` **for models whose card reports `response_format: true`**
    (evidence source: the model-card endpoint, discoverable by `EvrenModelDiscovery`).
  - Optional: add `SYNONYM`/`GRAMMAR`-style capabilities only if routing must distinguish them;
    capability-based routing (`AIRequestRouter`) can reuse `TEXT_GENERATION`/`TEXT_TRANSLATION`.
  - `AIQuotaInfo` lacks a concurrency field; `GET /v1/quota`'s `concurrency_limit` /
    `concurrent_requests` would extend it usefully (Phase 4 batch translation needs a semaphore).
- `core/ai/domain`:
  - `ContextualExplanationRequest`/`ContextualExplanation` are word-explanation-shaped. Either add
    sibling request/response types (e.g. `SentenceTranslationRequest`, `GrammarNoteRequest`,
    `SynonymComparisonRequest`) or generalize to a sealed operation + typed result; keep the shared
    consent/cache/usage pipeline in `ExplainWordService` (extract a common base rather than
    duplicating the consent + cache + sanitize invariants).
  - `ExplanationPromptBuilder` should become one prompt builder per operation (translation prompt =
    different rules: no paraphrase, keep terminology; synonym comparison = list format).
  - `AIInferenceRequest` needs a structured-output hook (`responseSchema`/`jsonMode: Boolean`) plus a
    tolerant parse in the response path — **only if** the JSON path is adopted; see fallback below.
- `core/ai/provider-evren`:
  - `EvrenChatRequest` currently sends `model, messages, max_tokens, temperature, stream` only.
    For structured output it would need `response_format` (shape **UNVERIFIED** — implement behind a
    capability probe with graceful downgrade) and/or `tools`/`tool_choice` (documented [S2]).
  - `EvrenModelDiscovery` should call the new `GET /v1/models/{model}` per selected model to fill
    `maxContextTokens`, `maxOutputTokens`, capability flags (`tools`, `response_format`, `thinking`,
    `vision`) — that endpoint is exactly the "capabilities per model" source Phase 1 lacked.
  - Add `model_not_found` handling (404 with `error.evren.suggested_models`) and consider parsing
    `error.evren` (`resets_at`, `concurrency_limit`, `suggested_models`) into `AppError` metadata.
  - Concurrency: wrap `complete()` calls in a client-side semaphore (start ≤4 — see §2 observed-429
    note) and keep the existing Retry-After-honoring retry policy in `EvrenHttpClient`.
  - `thinking: false` is worth adding to chat requests for short dictionary answers (documented to
    disable thinking on all chat models [S2]) — shortens latency and avoids the shared
    `max_tokens`-includes-thinking trap.

### Capability gaps forcing fallback design
1. **No documented JSON-schema/JSON-mode request contract** (§3c) → structured payloads (sense lists,
   grammar tables) cannot be guaranteed. Fallback chain: (i) documented `/v1/systemone` typed answers
   for disambiguation-class questions (guaranteed schema, confidence values [S2]); (ii) prompt-for-
   plain-text + sanitize (current `ExplainWordService.sanitize` design) for explanations/translations;
   (iii) optional experimental `response_format` path behind capability detection, with parse-failure
   falling back to plain text.
2. **No translation-specific endpoint/model** → translation quality unverifiable in advance; keep
   `AIRequestType.TRANSLATION` routed to chat models and treat quality as user-visible risk.
3. **`/v1/embeddings`, `/v1/rerank`, `/v1/ocr` response schemas undocumented** → any dictionary
   feature built on them (glossary similarity, sense ranking, scanned lookup) needs defensive
   parsing and a no-op fallback; do not depend on them for the core dictionary loop yet.
4. **Concurrency 429s at low parallelism (observed)** vs documented 32/key → batch operations
   (e.g. per-page translation) must be serialized/throttled client-side and surfaced as "busy"
   rather than failing; `GET /v1/quota?model=` is the documented source of truth.
5. **Quota window now ends 2026-12-01; post-date pricing undocumented** → read `X-Evren-Daily-*` /
   `GET /v1/quota` at runtime and degrade gracefully; never hardcode free pricing.
6. **Guard/moderation** (`/v1/moderations`, free [S2]) can pre-screen user-generated dictionary
   content if needed — no gap, listed for completeness.

---

## Evidence log (2026-10-28)

| Tag | Source | What it confirmed |
|---|---|---|
| [S1] | `https://evren.ssyz.org.tr/llm-inference/` (rendered DOM via extraction, 2026-10-28) | Quota block: 500k TPM burst, 32 concurrent/key, daily total quota reset 03:00 TSİ, prefix-cache 3% weight, free inference; data-sovereignty statement (request/response/usage records in Turkey, no cross-border transfer, auditable usage/cost records); "yapılandırılmış JSON çıktı" work-area claim; fleet section fed by the model registry; architecture blurb (Keycloak, vLLM/H200, SSE) |
| [S2] | Site bundle `https://evren.ssyz.org.tr/assets/LlmModelCatalogPage-CNFsEaiN.js` (publicly served; the API-reference page content) | Full endpoint table incl. **new** `GET /v1/models/{model}` (capabilities block + `model_not_found` 404), `POST /v1/responses/input_tokens` (`{"object":"response.input_tokens","input_tokens":N}`, free, no `auto`), `POST /v1/moderations` (OpenAI shape, qwen3-guard-4b, limits, discrete scores, free-but-rate-limited), Responses chaining (`previous_response_id`, **7-day retention**, 1000-turn chains, `store:false`, `GET/DELETE /v1/responses/{id}`, `input_items`, `unsupported_parameter`/`previous_response_not_found`), terms 3-step flow + schemas, chat/streaming/tools/multimodal shapes, `thinking:false`, `: keep-alive` 10 s, error-code table (5 429-codes) + `endpoint_mismatch`/`model_capacity_exhausted`, `error.evren` + `X-Evren-Credits-*` extension notes, quota fields (`concurrency_limit`, `concurrent_requests`, `model_concurrency_limit`), 500k TPM / 15M daily (live-config-driven) / 60 s max backoff / 3% cache weight, Claude Code/Anthropic `POST /v1/messages` (+`count_tokens`), laya/clef systemone limits, OCR endpoint-mismatch rule, TTS/ASR shapes |
| [S3] | Site bundle `https://evren.ssyz.org.tr/assets/modelCatalogMeta-DglucY39.js` | Per-model params/categories/descriptions, glm-5.3 nominal 1M context (served 512K), deepseek-v4.1-flash rev "17 Ekim 2026", retired `deepseek-v4-flash` (redirect until 2027-01-01), `clef-flash` catalog entry, laya `max_len`→8K note, TR-TEB/olmOCR/WER claims |
| [S4] | `https://api.ssyz.org.tr/api/v1/public/llm-stats` (public GET, 2026-10-28) | Live registry: 16/16 online; per-model `context_length`, `max_output_tokens`, `concurrency_limit`, `capabilities{tools, thinking, image_input, video_input, response_format, reasoning_effort}`, license, load; `daily_token_quota: 15000000` until **2026-12-01T03:00:00+03:00** |
| [S5] | `https://api.ssyz.org.tr/api/v1/configs/public` (public GET, 2026-10-28) | `llmapi.pricing_free_until: 2026-12-01` (changed from 2026-11-01 at Phase 1); credit-economy rates (`llm_rate_per_1k_tokens: 2.0`, `inference_cr_per_call: 0.001`, welcome 1000 CR) |
| [S6] | `curl -i https://evren-llmapi.ssyz.org.tr/v1/models` and `/v1` (no key, 2026-10-28 20:33 UTC) | `/v1/models`: 401 `{"error":{"message":"API anahtarı eksik","type":"authentication_error","param":null,"code":"unauthorized"}}`; `access-control-expose-headers` list identical to Phase 1 (all `X-Evren-*`, `X-RateLimit-*`, `Retry-After` names); `/v1` root: 404 `{"error":{"message":"Not Found","type":"invalid_request_error","code":"http_404"}}` — no unauthenticated info beyond error envelopes |
| [S7] | `docs/research/evren-api-capabilities.md` (this repo, Phase 1, 2026-10-27) | Previous-phase baseline; earlier quota figures (15M/day until 2026-11-01), fleet snapshot unchanged, ToS-only-via-API, e-Devlet identity |

Not done (by design): no authenticated requests, no inference calls, no account creation. Gateway
`https://evren-llmapi.ssyz.org.tr/v1` exposes **no** unauthenticated information beyond typed error
bodies and the CORS-exposed header list [S6].