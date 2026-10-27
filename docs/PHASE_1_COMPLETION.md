# Lexpira — PHASE_1_COMPLETION

Date: 2026-10-27. Status: **Phase 1 complete within the available environment**, with
live EVREN integration and hardware testing explicitly **UNVERIFIED** (no credentials,
no connected device — see "Device testing status").

## 1. Implemented features

**Reader foundation**
- PDF import via Storage Access Framework and Android Sharesheet (`ACTION_VIEW`,
  `application/pdf`), defaulting to byte-for-byte copy into app storage (configurable
  "reference in place" with persisted SAF permission).
- Continuous scrolling reader over `androidx.pdf.view.PdfView` (AndroidX PDF
  1.0.0-beta01): pinch zoom, page navigation (buttons/keyboard), fit-width (engine
  default) and fit-page (derived from the engine's own point mapping), text selection,
  in-document search with match count + jump-to-page.
- Reading-position persistence (page index + page-relative offset + zoom — never
  screen pixels), lifecycle-safe document closure (idempotent), corrupted-file,
  password-protected-file and revoked-permission handling with actionable UI states.
- Recently-opened library: title, page count, progress bar %, search, sorting
  (recent/title/progress), removal, empty state, adaptive tablet grid.

**Reading appearance engine**
- Six presets (Original, Ivory, Sepia, Ice Blue, Slate Dark, OLED Dark), independent
  from the Material theme, applied at render time — source PDF bytes never modified,
  never written into exports.
- Pixel-level `LuminanceAwareThemeProcessor` (per-pixel luminance ramp + image-region
  preservation heuristic) as the authoritative engine; live viewer renders through a
  luminance-based duotone ColorMatrix layer filter (documented limitation: images
  follow the ramp on the live layer). Global default + per-document override persisted.

**S Pen foundation**
- `StylusCapabilities`/`StylusInputSource`/`StylusEvent`/`StylusGestureController`/
  `StylusCoordinateMapper`: tool types (stylus/eraser/finger/mouse), pressure, tilt,
  orientation, distance, buttons, historical batch points, hover enter/move/exit,
  ACTION_CANCEL + FLAG_CANCELED handling, pen/finger arbitration with palm-rejection
  window.
- Developer diagnostics screen reporting only capabilities/events actually observed on
  the connected device.
- Hover-to-word spike: hover → viewport → PDF coordinates → engine word hit-test
  (selection semantics: word at point) → sentence extraction → compact local popup;
  cancels obsolete lookups, dismisses on session end, shows nothing when geometry is
  unreliable, no network involvement. Touch selection is the fallback path.

**AI provider architecture + EVREN**
- Full provider contract set (`AIProvider`, `AIProviderRegistry`, `AIModelDiscovery`,
  `AIModelCapabilities` via `CapabilityClaim`, `AIRequestRouter`, `AIInferenceRequest`,
  `AIInferenceResponse`, `AIUsageRecord`, `AIProviderHealth`, `AIProviderCredentials`)
  with capability+evidence model (CONFIRMED_BY_API / CONFIRMED_BY_TEST /
  INFERRED_FROM_NAME / UNKNOWN) and first-class No-AI mode.
- EVREN adapter (base `https://evren-llmapi.ssyz.org.tr/v1`): `X-API-Key` auth (single
  documented scheme), `GET /v1/models` runtime discovery (unknown ids representable),
  `POST /v1/chat/completions` with usage + resolved-model capture, terms
  status/text/accept with explicit user consent only, health/quota from documented
  response headers, error mapping from stable `error.code` tokens, bounded retries
  (GET ≤2, POST ≤1 short-window), timeouts and coroutine cancellation.
- AI settings screen: provider select (Disabled/EVREN), API key entry (masked) —
  validate / remove / status, terms review + accept, model refresh + auto/manual
  selection with evidence display, privacy controls (cloud on/off, selected-text-only,
  payload preview, remembered consent with revoke+cache clear), usage counts (requests,
  tokens, cache entries), advanced (timeout, max output tokens, response language,
  context length).
- "Explain selected word" reader feature: selection → consent preview with the exact
  payload → EVREN explanation in a dismissible card; validated plain-text rendering,
  model output never trusted as structured data, never written into the PDF.

**Data**
- Room schema v1 (documents, reading positions, `DocumentAnchor` forward-compatible
  anchor, AI usage metadata, AI response cache with provenance) with exported schema
  JSON; DataStore for non-secret preferences; Keystore-encrypted credential storage.

## 2. Build commands and actual results

| Command | Result (2026-10-27) |
|---|---|
| `./gradlew assembleDebug testDebugUnitTest` | **BUILD SUCCESSFUL** (5m 7s) |
| `./gradlew :app:assembleDebug` | **BUILD SUCCESSFUL**, APK at `app/build/outputs/apk/debug/app-debug.apk` |
| `./gradlew wrapper` | wrapper generated (Gradle 9.8.1) |

Toolchain: Gradle 9.8.1, AGP 9.4.1 (built-in Kotlin — `kotlin-android` plugin
deliberately not applied), Kotlin 2.4.21, KSP 2.3.12, compileSdk 37, minSdk 28,
targetSdk 36, JDK 17.

## 3. Tests executed

81 unit tests, 0 failures (details in `docs/testing/phase-1-results.md`):
core:ai:provider-evren 23 (MockWebServer fixtures), core:ai:domain 17,
core:input 15, core:document 9, core:database 7 (real Room on Robolectric),
core:security 5, core:pdf 5. Every spec-mandated test category is covered.

## 4. Dependencies selected (current, verified resolvable)

AGP 9.4.1 · Kotlin 2.4.21 · KSP 2.3.12 · Compose BOM 2026.09.00 · Material3 1.4.0 ·
Activity-Compose 1.13.0 · Navigation-Compose 2.10.2 · Lifecycle 2.11.0 ·
Core-KTX 1.19.1 · Hilt 2.60.1 · Room 2.8.5 · DataStore 1.3.0 ·
AndroidX PDF 1.0.0-beta01 (pdf-core/pdf-viewer/pdf-document-service) ·
Coroutines 1.11.0 · kotlinx-serialization 1.12.0 · OkHttp 5.5.1 ·
JUnit 4.13.2 · Turbine 1.2.1 · MockWebServer3 5.5.1 · Robolectric 4.17.
Licensing: all Apache-2.0/MIT — no GPL/AGPL components (MuPDF rejected on AGPL
grounds; see `docs/research/pdf-engine-evaluation.md`).

## 5. API endpoints verified

Via official documentation + unauthenticated probes (2026-10-27, no key used):
`GET /v1/models`, `POST /v1/chat/completions` (incl. SSE streaming docs),
`GET /v1/terms/status`, `GET /v1/terms/text`, `POST /v1/terms/accept`,
`GET /v1/quota`, plus documented error contract and response headers
(`X-Evren-*`, `X-RateLimit-*`, `Retry-After`). Full evidence:
`docs/research/evren-api-capabilities.md`. Implemented and fixture-tested: models,
chat completions, terms ×3. Untested-by-choice (out of Phase 1 scope): OCR,
embeddings, rerank, audio, systemone, responses/messages shapes.

## 6. EVREN integration status

**Adapter implemented and verified against documented schemas and fixture responses.
Live end-to-end inference: UNVERIFIED — no user-owned credentials available.**
To verify on a real account: Settings → AI → enter key → Validate → review/accept
terms → select text in a PDF → "Explain" (requires cloud processing enabled).
`auto` is treated as EVREN's routing mode, never as a foundation model.

## 7. Security findings

- Credentials: AES-256-GCM via Android Keystore; only `[version][IV][ciphertext]` on
  disk (byte-level test assertion); no plaintext fallback when Keystore fails
  (recoverable `Security` error); removal tested; `allowBackup=false`.
- No secrets in source/APK/logs; `SafeLogger` redacts key-shaped strings; no crash SDK.
- One permission only (`INTERNET`); no broad storage permissions (SAF only).
- Prompt/selection content: minimization enforced at domain level (tested);
  usage records contain counts/tokens only (tested); cache is opt-in and clearable.
- Terms consent is explicit-user-action-only; material version changes re-gate
  inference (403 mapped to a typed state).

## 8. Device testing status

**UNVERIFIED — no Android device attached** (`adb devices` empty; no emulator run).
Hardware-dependent items (S Pen events, hover-to-word on device, palm rejection,
rendering performance, live appearance quality) are implemented and unit-tested at the
logic level but not device-verified. Nothing is claimed about Galaxy Tab S10 Ultra
behavior beyond public API availability
(`docs/research/galaxy-ai-public-api-matrix.md`).

## 9. Known limitations

1. Live viewer appearance uses a whole-layer duotone filter (images follow the ramp);
   the luminance-aware image-preserving engine applies where we own the bitmap
   pipeline. Region detection is heuristic.
2. Word hit-testing relies on engine selection semantics; sentence extraction uses
   resolved character indexes when available, else the word alone (never a wrong word).
3. Streaming inference not implemented (documented and capability-claimed, unused).
4. Fit-page zoom is derived (no engine fit API); edge-case page sizes may round.
5. No Compose UI tests yet; feature screens verified by compilation + domain tests.
6. AndroidX PDF is 1.0.0-beta01 (API churn risk), minSdk 28.
7. Language setting exists as AI response language; full app localization is future work.

## 10. Remaining risks

- AndroidX PDF beta API changes on upgrade (mitigated by `DocumentEngine` seam).
- EVREN gateway schema drift (mitigated by tolerant decoding + stable `error.code`
  mapping; unknown models remain representable).
- Unverified hardware behaviors (see §8) — the largest unknown for Phase 2.
- Compose viewer vs View-based PdfView trade-off if deeper Compose integration is
  desired later (pdf-compose artifact available behind the same abstraction).

## 11. Phase 2 prerequisites

See `docs/roadmap/phase-2-handwriting-architecture.md`. Summary: `core:ink` +
`feature:annotate` modules, Room migration v2 (strokes anchored to `DocumentAnchor`),
Jetpack Ink + `androidx.pdf:pdf-ink` (experimental; verify
`@RequiresExtension(31, 18)` coverage on the Tab S10 Ultra first), explicit Read/
Annotate mode switch, and a connected device for pressure/palm-rejection/latency
validation.

## 12. Acceptance criteria mapping

| # | Criterion | Status |
|---|---|---|
| 1 | Application builds | ✅ verified (assembleDebug) |
| 2 | Real PDF import | ✅ implemented (SAF + Sharesheet) — engine path unverified on device |
| 3 | Read/scroll/zoom | ✅ implemented |
| 4 | Appearance themes with documented limitations | ✅ documented (§9.1) |
| 5 | Reading progress saved | ✅ implemented + persistence tested |
| 6 | S Pen events captured | ✅ implemented — **hardware UNVERIFIED** |
| 7 | Hover-to-word PoC | ✅ implemented + unit-tested — **hardware UNVERIFIED** |
| 8 | EVREN provider adapter | ✅ implemented + fixture-tested |
| 9 | Credentials securely stored/removable | ✅ implemented + tested |
| 10 | Dynamic model discovery | ✅ implemented + tested |
| 11 | Terms + auth states handled | ✅ implemented + tested |
| 12 | Real selected-text explanation with valid account | ⚠ **UNVERIFIED** (no credentials; mocked end-to-end tested) |
| 13 | Works without AI/network | ✅ (no-AI mode tested; reader has no network dependency) |
| 14 | Tests pass | ✅ 81/81 |
| 15 | Hardware-only tests marked unverified | ✅ (this report §8) |
| 16 | Galaxy AI availability report | ✅ `docs/research/galaxy-ai-public-api-matrix.md` |
| 17 | Phase 2 handwriting architecture documented | ✅ `docs/roadmap/phase-2-handwriting-architecture.md` |