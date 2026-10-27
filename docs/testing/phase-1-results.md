# Lexpira — Phase 1 Test Results

Date: 2026-10-27. Environment: macOS (Apple Silicon), JDK 17 (Zulu 17.0.20.1),
Android SDK 36/36.1/37.0, Gradle 9.8.1, AGP 9.4.1 (built-in Kotlin), Kotlin 2.4.21.

## Build commands and actual results

| Command | Result |
|---|---|
| `./gradlew assembleDebug testDebugUnitTest` | **BUILD SUCCESSFUL** (5m 7s, 2026-10-27) |
| `./gradlew :app:assembleDebug` | **BUILD SUCCESSFUL** — `app/build/outputs/apk/debug/app-debug.apk` produced (77 MB debug APK) |
| `./gradlew :core:database:testDebugUnitTest` (Robolectric/Room) | BUILD SUCCESSFUL (55 s) |

## Unit tests executed: 81 total, 0 failures

| Module | Tests | Coverage |
|---|---|---|
| core:database | 7 | Document persistence (real Room on Robolectric): round-trip, reading-position upsert, cascade delete (positions + anchors), anchor ordering, AI cache scoping, usage counts, library recency query with joined positions |
| core:document | 9 | PDF coordinate mapping (zoom/scroll/origin, round-trip, out-of-page → null, degenerate scale), reading-appearance preset serialization/fallbacks |
| core:input | 15 | Hover session state machine (start/move/exit), dwell + debounce word-lookup eligibility, cancellation (ACTION_CANCEL + FLAG_CANCELED semantics) resetting state, palm rejection window, eraser tool kind, historical batch forwarding; hover-to-word pipeline popup/dismiss/supersede/dispose |
| core:pdf | 5 | Luminance-aware theme engine: Original passthrough, Sepia duotone mapping, image-region preservation heuristic, OLED inversion (white→near-black, text→near-white), Soften blend policy |
| core:security | 5 | Keystore credential store: save/read round-trip, **no plaintext on disk** (byte-level assertion), key removal, Keystore-unavailable → typed Security error with nothing stored, blank-key rejection, delete-all |
| core:ai:domain | 17 | No-AI mode blocks calls, cloud-disabled blocks calls, consent enforcement + remembered consent, **context minimization** (word + one sentence only, no document id), send-selected-text-only stripping (domain-level invariant), cache-first behavior, empty-response rejection, provider error propagation + usage recording (no prompt text in usage), routing (confirmed-evidence preference, unknown model ids honored, empty fleet, disabled mode), prompt builder |
| core:ai:provider-evren | 23 | MockWebServer fixtures: chat request building + response/usage parsing, `auto` model routing, missing credentials → error with zero network calls, key removal → NOT_CONFIGURED, terms status/accept schemas, model discovery (modalities/task → capability claims, unknown ids), malformed JSON → InvalidResponse, empty choices rejected, `endpoint_mismatch` mapping, health 401→UNAUTHENTICATED, 403 terms→NEEDS_TERMS_ACCEPTANCE; HTTP contract: 401/403 terms/429 rate-limit (+Retry-After)/429 daily-quota/503 capacity/500 mappings, bounded GET retries (exactly 1+2 attempts), POST never retries long rate-limit windows, timeout → typed Timeout, coroutine cancellation cancels the call, `X-API-Key` header used and key absent from URL |

### Spec test checklist mapping

Document persistence ✅ · Theme serialization ✅ · PDF coordinate mapping ✅ ·
Hover event state ✅ · Hover cancellation ✅ · AI provider selection ✅ ·
AI request building ✅ · AI response parsing ✅ · Unknown model identifiers ✅ ·
Missing credentials ✅ · Terms-not-accepted response ✅ · HTTP 401/403/429/500 ✅ ·
Network timeout ✅ · Request cancellation ✅ · Key removal ✅ · Offline mode ✅
(no-AI + cloud-disabled gates) · No-AI mode ✅ · Cloud consent enforcement ✅ ·
Context minimization ✅. Fixture responses via MockWebServer (mockwebserver3 5.5.1).

## Live EVREN integration — UNVERIFIED (not completed)

No user-owned EVREN credentials were available in this environment. All EVREN behavior
is verified against documented schemas + fixture responses (evidence:
`docs/research/evren-api-capabilities.md`, incl. unauthenticated 401 probes). A real
end-to-end explanation with a valid account requires: enter key in Settings → AI,
Validate connection, review + accept terms, select text → Explain. Per Phase 1 rules
this is marked **unverified**, not completed.

## Hardware tests — UNVERIFIED

No device is attached (`adb devices` empty). The following require a Galaxy Tab S10 Ultra
(or any S Pen device) and are explicitly unverified:

- S Pen hover capture, pressure/tilt/orientation/distance reporting (the diagnostics
  screen reports only observed capabilities once a device is connected),
- hover-to-word popup latency/accuracy on hardware,
- palm rejection behavior (app-side arbitration is unit-tested; device-side rejection
  is vendor behavior),
- live reader appearance (ColorMatrix layer) rendering quality on the Tab's display,
- PDF rendering performance with large academic PDFs.

Acceptance criteria 6 and 7 are therefore implemented and unit-tested but marked
**UNVERIFIED on hardware**. Nothing is claimed about the Galaxy Tab S10 Ultra beyond
public API availability (see `docs/research/galaxy-ai-public-api-matrix.md`).

Partial verification path without an S Pen (documented in
`docs/research/spen-capabilities.md`, not yet executed): the Android emulator supports
`debug.input.simulate_stylus_with_touch` for synthetic stylus input, plus
`dumpsys input` inspection and synthetic `MotionEvent` instrumentation tests; these can
validate the event pipeline and diagnostics screen but not real hover/pressure/palm
behavior.

## Known test limitations

- Reader/feature UI flows (Compose) have no UI-test coverage yet (no emulator run in
  this environment); ViewModels' domain logic is covered through core tests.
- AndroidX PDF engine behavior is exercised only through our abstraction's unit tests;
  engine integration points (PdfView rendering, selection bounds) are exercised on
  device/emulator only — unverified here.
- `EditPDF`/annotation APIs intentionally untested (Phase 2).