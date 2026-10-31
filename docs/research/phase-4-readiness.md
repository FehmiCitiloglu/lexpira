# Phase 4 Readiness — Repository & Prerequisite Audit

Date: 2026-10-28. Baseline verified immediately before Phase 4 work:
`./gradlew assembleDebug testDebugUnitTest` → BUILD SUCCESSFUL; **297 unit tests, 0
failures** (Phase 1–3 suites all green; see `docs/testing/phase-3-test-results.md`).
Working tree holds the uncommitted Phase 3 implementation (73 files).

Classification per the Phase 4 master prompt §2. This audit is based on reading the
actual code in the working tree (Phases 1–3 were implemented in this repository, not
assumed from prompts).

## 1. Available and tested

| Prerequisite | Where | Evidence |
|---|---|---|
| PDF reader + engine seam | `core/document` (`DocumentEngine`, `DocumentSession`), `core/pdf` (`AndroidxPdfEngine`) | Phase 1 suites green |
| Word hit-testing in PDF space | `TextSelectionProvider.wordAt()` (engine-authoritative selection semantics, returns `WordHit` with bounds + char offsets) | `core:input` hover tests |
| Sentence extraction | `TextSelectionProvider.sentenceContaining()` (punctuation-based; see §3) | unit-tested |
| Page geometry mapping | `PageGeometryMapper` + engine `PdfView.viewToPdfPoint/pdfToViewPoint` | ink affine tests |
| S Pen hover input | `core/input` (`AndroidStylusInputSource`, `HoverWordPipeline`, `StylusGestureController`) — hover ENTER/MOVE/EXIT decode, lifecycle-aware, cancelable | 15 tests green |
| Hover-to-word spike (Phase 1) | `ReaderViewModel.resolveHoverWord` + `HoverWordCard` | implemented; **device UNVERIFIED** |
| Ink + S Pen handwriting (Phase 2) | `core/ink` state machine, brushes, undo/lasso | 51 tests green |
| Annotations + semantic anchors (Phase 3) | `core/annotation` — `DocumentTextAnchor`, `AnchorResolver`, repositories, undo commands | 97 tests green |
| Research notebook + note saving | `feature:research` + `core:annotation` repos | 56 + 9 tests green |
| Room database schema v3 + migrations | `core/database` (v1→v3 tested) | 12 tests green |
| EVREN provider (BYOK) | `core/ai/*`: provider contract, model discovery, consent, usage tracking, Keystore credentials | 23 + 17 + 5 tests green |
| Contextual explanation flow | `ExplainWordService` + consent preview + "save as research note" | Phase 1+3 |
| Reading themes | `ReadingAppearance` + overlays outside tint layer | green |
| Test infrastructure | JUnit4 + Robolectric 4.17 + MockWebServer3 + Turbine | proven |

## 2. Available but incomplete (Phase 4 must extend)

| Prerequisite | State | Gap |
|---|---|---|
| Word/sentence extraction | word hit-test exists | no lemma/morphology, no paragraph context, sentence split is naive (`.!?`), no multiword expression awareness, no column-awareness |
| Hover lifecycle | pipeline exists with debounce | no stable DWELL detection (300 ms), no movement tolerance policy, no dictionary-preview binding |
| Text context pipeline | `HoverWordPipeline` resolves word+sentence | no `WordOccurrence` model, no anchor-backed occurrence capture |
| AI domain layer | one operation ("explain word") | no structured contextual-translation operations, no candidate-sense validation, no request-shape minimization per operation |
| Vocabulary hooks | Phase 3 anchors + notebook | no `VocabularyCapture` storage (Phase 5 consumer) |
| Caching | AI response cache only | no layered dictionary/OCR/translation caches |

## 3. Missing (Phase 4 scope)

- Dictionary domain (senses, lexical entries, provenance), dictionary pack system,
  local SQLite lexical index, normalization/lemmatization, sense ranking.
- Translation engine (offline ML Kit + EVREN orchestration), language detection.
- OCR (ML Kit text recognition) + OCR geometry mapping + page cache.
- Dictionary UI (instant preview, expanded card, full workspace), translation sheet,
  study mode, language settings/model management UI.
- Vocabulary capture persistence (Room v4) + saved-word list.
- Pronunciation (Android TTS wrapper).

## 4. Unsupported by the current PDF engine (verified via javap, see
`docs/research/pdf-annotation-compatibility.md`)

- Per-character text geometry: `PdfPageTextContent` exposes RUN-level text with
  multi-rect bounds; per-character quads are NOT available. Word boundaries must be
  derived from run text + bounds (documented approximation).
- Built-in OCR: `DocumentEngineCapabilities.ocr = false`; OCR must be layered on
  rendered page bitmaps (ML Kit) with our own coordinate mapping.
- Text extraction from image-only PDFs returns empty content — the OCR fallback is
  the only route.

## 5. Requires device verification (all hardware items — no device attached)

S Pen hover targeting accuracy, dwell feel, popup stability while scrolling/zooming,
palm-rejection interplay with dictionary popups, TTS voices on device, ML Kit model
downloads, OCR quality on real scans, DeX/split-screen. (Constraint unchanged from
Phases 1–3: `adb devices` empty; `docs/testing/spen-device-test-plan.md` is the
device checklist.)

## 6. Lexical data readiness (in progress)

The dictionary corpus research (licenses, WordNet/Kaikki/Tatoeba/FreeDict coverage,
EN-TR reality) is being produced as `docs/research/dictionary-data-sources.md`;
API research lands as `docs/research/evren-model-capabilities.md`. The Phase 4 data
model and pack architecture are designed to be source-agnostic so ingestion can be
finalized when those documents land. **No lexical content will be fabricated** —
empty-pack states are first-class UI states.

## 7. Risks register

| Risk | Mitigation |
|---|---|
| EN-TR sense-level data scarcity | sense-based model keeps EN-EN senses authoritative; TR glosses layered per source; UI shows coverage honestly |
| CC BY-SA share-alike obligations | prefer CC BY/MIT bundles; SA sources only as separately-installed packs with attribution UI (pending research doc) |
| ML Kit size/battery | model download management + Wi-Fi-only preference; OCR strictly on-demand + per-page cache; no per-hover remote calls |
| Hover popup spam | dwell-based activation + stable-target tracking + cancellation |
| Prompt injection from PDFs | untrusted-text framing, narrow prompts, output sanitization, adversarial fixtures |
| Concurrent subagent edits | strict per-agent file ownership + central merge (Phase 3 proven pattern) |
| API rate limits (EVREN 429 observed: 4 concurrent) | explicit-action-only AI, bounded concurrency, offline path unaffected |

## 8. Build/test gate

All Phase 4 work lands behind the standing gate: `./gradlew assembleDebug
testDebugUnitTest` green with Phase 1–3 suites unchanged. No Phase 4 claim is made
without a real test run; hardware claims remain UNVERIFIED until a device is present.