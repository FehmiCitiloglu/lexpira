# AI Provider Transport & Credential Security

## Keystore Credential Isolation

- Every provider connection stores its API key solely in Android Keystore-backed `CredentialStore` keyed by its unique `providerId` (never inside `UserPreferences`, Room, logs, or error strings).
- Simultaneous connections to multiple providers (e.g., OpenAI + Anthropic + Gemini + local Ollama) load only their own `providerId` key per request (`MultiProviderProtocolV2Test` verified).
- Deleting a custom provider immediately purges its Keystore credential (`AiSettingsViewModelTest` verified).

## Protocol Auth Hardening

- **Google Gemini Native:** API key is transmitted exclusively in the `x-goog-api-key` HTTP header — **never** appended as a `?key=...` query parameter (preventing URL/proxy log leakage).
- **Anthropic Messages:** Transmitted in `x-api-key` header with `anthropic-version`.
- **OpenAI / EVREN / Compatible:** Transmitted in `Authorization: Bearer ...` header.

## Redirect & Transport Policy

- **No Automatic Redirects:** Both `OpenAiCompatibleHttpClient` and `EvrenHttpClient` explicitly set `followRedirects(false)` and `followSslRedirects(false)` so an endpoint returning HTTP 301/302/307/308 cannot trick OkHttp into forwarding `Authorization` or `x-goog-api-key` headers to a third-party host.
- **TLS & Private LAN Opt-In:** Public endpoints strictly require `https://` and reject embedded `userInfo`. Loopback (`localhost`, `127.0.0.1`, `10.0.2.2`, `::1`) is permitted with an explicit Android tablet loopback diagnostic warning. RFC1918 private LAN HTTP (`10.x`, `172.16-31.x`, `192.168.x`, `*.local`) is rejected by default unless the user explicitly enables `allowCleartextLan` on that profile.
- **Zero Cleartext Telemetry:** No analytics SDKs, crash telemetry uploading prompts/PDFs, or hidden background network requests exist.
