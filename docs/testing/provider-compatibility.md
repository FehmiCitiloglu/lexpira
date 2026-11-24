# Multi-Provider Protocol Compatibility Test Report

## Automated MockWebServer Verification Matrix

All protocol adapters were verified with OkHttp `MockWebServer` in `:core:ai:provider-openai` (`OpenAiCompatibleProviderTest`, `MultiProviderProtocolV2Test`) and `:core:ai:provider-evren` (`EvrenHttpClientTest`, `EvrenProviderTest`, `EvrenV2StreamingAndVisionTest`):

| Provider / Protocol | Discovery | Non-Stream Chat | Streaming (SSE/NDJSON) | Vision | Embeddings | Rerank | Auth Isolation & Security |
|---|---|---|---|---|---|---|---|
| OpenAI Chat Compatible | PASS (`/models`, preserves embedding descriptors) | PASS (blank systemPrompt omitted, temperature honored) | PASS (SSE) | PASS (`image_url`) | PASS (`/embeddings`) | PASS (`/rerank`) | PASS (`Bearer`, 302 blocked) |
| OpenAI Responses API | PASS (`/models`) | PASS (`/responses`) | PASS (`response.output_text.delta`) | PASS (`input_image`) | PASS (`/embeddings`) | PASS (honestly returns `FeatureUnavailable`) | PASS (`Bearer`, 302 blocked) |
| Anthropic Messages | PASS (`/models` + fallback) | PASS (`/messages`, blank `system` omitted) | PASS (`content_block_delta` SSE) | PASS (`base64` source) | PASS (honestly returns `FeatureUnavailable`) | PASS (honestly returns `FeatureUnavailable`) | PASS (`x-api-key` isolated from `Authorization`) |
| Google Gemini Native | PASS (`/models`) | PASS (`:generateContent`) | PASS (`:streamGenerateContent?alt=sse`) | PASS (`inlineData`) | PASS (`:batchEmbedContents`) | PASS (honestly returns `FeatureUnavailable`) | PASS (`x-goog-api-key` header ONLY, never in URL query) |
| Ollama Native | PASS (`/api/tags`) | PASS (`/api/chat`) | PASS (NDJSON stream) | PASS (`images` base64) | PASS (`/api/embed`) | PASS (honestly returns `FeatureUnavailable`) | PASS (local `isLocalProvider=true`, tablet localhost warning) |
| Built-in `EvrenProvider` | PASS (`/models`) | PASS (populates `usage.modelId`) | PASS (SSE + TTFT) | PASS (`image_url`) | PASS (`/embeddings`) | PASS (`/rerank`) | PASS (case-insensitive HTTP/2 `retry-after`, 302 blocked) |

## Endpoint Diagnostics & LAN Policy Verification

Verified in `MultiProviderProtocolV2Test` and `AiSettingsViewModelTest`:
- `http://localhost:11434` -> `EndpointDiagnostic.LOOPBACK_WARNING_ON_ANDROID`
- `http://192.168.1.42:11434` (`allowPrivateLanHttp = false`) -> `EndpointDiagnostic.PRIVATE_LAN_HTTP_REQUIRES_OPT_IN`
- `http://192.168.1.42:11434` (`allowPrivateLanHttp = true`) -> `EndpointDiagnostic.PRIVATE_LAN_HTTP_ALLOWED`
- `http://api.example.com/v1` -> `EndpointDiagnostic.INSECURE_PUBLIC_HTTP_REJECTED`
