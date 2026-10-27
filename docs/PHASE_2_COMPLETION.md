# Lexpira — PHASE_2_COMPLETION

Date: 2026-10-27. Status: **implemented and building; automated tests green; device
verification partially blocked** (details §5 — the Tab S10 Ultra attached once for
capability capture, then dropped off wireless ADB before the install/draw session).

## 1. Delivered

**Native ink engine (`core:ink`, Jetpack Ink 1.0.0 stable)**
- Low-latency authoring on `InProgressStrokesView` (wet ink rendered in Ink's own view
  pass; no Compose per sample), completed strokes rendered as vectors by
  `CanvasStrokeRenderer` in `CompletedStrokesView` with mesh rebuild caching.
- Pressure-aware brushes: Ballpoint, Fountain (nib slant + strong pressure), Pencil
  (pressure + tilt shading), Marker, Highlighter (semitransparent) via `BrushTip`
  shapes + `BrushBehavior` source→target ranges; user brush presets persist.
  (`@ExperimentalInkCustomBrushApi` opt-in isolated to `InkBrushFactory` with
  justification — the only path to pressure response.)
- Stylus samples preserved with explicit unknown-ness (pressure/tilt/orientation null
  when unreported; historical axes read via `getHistoricalAxisValue`, API<29 → null,
  never invented zeros).
- Whole-stroke eraser (constant screen-size hit radius), vector lasso selection with
  move/resize/delete/duplicate/recolor, command-based undo/redo (bounded, redo cleared
  on divergent edit).

**PDF integration**
- Stroke storage in PdfPageSpace (engine coordinates, `coordinateSpaceVersion` 1) via
  `PdfViewInkBridge` over the engine's own mapping — same mapping as text selection and
  hover. Samples converted exactly once at input time; no round-trip drift.
- Separate render pass from the PDF bitmap layer: the reading-appearance engine can
  never recolor ink (sibling view layer), with a deliberate dark-page contrast policy
  (render-only lightening of very dark ink; stored colors untouched).
- Read/Annotate modes with the formal state machine: no accidental ink in Read mode,
  fingers scroll (never draw), palm contacts swallowed while the pen owns the gesture,
  hover dictionary suppressed while annotating, ACTION_CANCEL rolls strokes back.

**Persistence**
- Room v2 (`ink_strokes`, `ink_brush_presets`) with a real `Migration(1→2)` — verified
  by a test that seeds an exact v1 schema with library data and opens it through Room's
  schema validation (data intact, ink tables usable).
- Batched, transactional writes per completed stroke/command; corrupted rows dropped
  safely on read.

**Export (`AnnotationExportService`)**
- Native editable sidecar (always, full fidelity).
- **Vector copy**: `PathPdfObject` per stroke via `EditablePdfDocument.addPageObject`.
- **Appearance copy**: rendered `StampAnnotation` + `ImagePdfObject` per stroke (public
  APIs; same renderer as on-screen). pdf-ink's `Stroke.toStampAnnotation` is internal
  API and was deliberately NOT used.
- Source-never-overwritten guard (source==output refused), atomic write-out, typed
  failure states. Honest limitation: public engine APIs cannot produce
  pressure-preserving editable PDF Ink annotations — documented in
  `docs/research/pdf-export-strategy.md`.

**UX**
- Floating academic toolbar (Pen, Highlighter, Eraser, Lasso, size, color swatches,
  presets, Undo, Redo, Read/Annotate, Export), accessible labels on every control,
  selection actions row, docked bottom with hideable state.

**EVREN preserved untouched** — no changes to provider, credentials, privacy consent;
handwriting never transmits content (future interfaces named in §7, not implemented).

## 2. Build & tests (2026-10-27)

- `./gradlew assembleDebug testDebugUnitTest` → **BUILD SUCCESSFUL** (whole project,
  16+2 modules).
- Unit tests: **137 passing, 0 failures** (core:ink 51 — stroke model, sample codec
  with null-axis fidelity, affine transforms, undo/redo across all seven commands,
  lasso + transforms, full tool-state machine; core:ai:provider-evren 23,
  core:ai:domain 17, core:input 15, core:document 9, core:database 9 incl. the real
  v1→v2 migration + ink persistence, core:pdf 8 incl. export guardrails,
  core:security 5). Details: `docs/testing/phase-2-test-results.md`.

## 3. Definition of Done mapping

| Requirement | Status |
|---|---|
| Project builds | ✅ verified |
| PDF reader still works | ✅ Phase 1 tests green + code path unchanged (additive integration) |
| Reading themes still work | ✅ (engine untouched; ink render layer separate) |
| EVREN unaffected | ✅ untouched; Phase 1 tests green |
| Write on a PDF with S Pen | ✅ implemented — **device execution UNVERIFIED** (§5) |
| Pressure-sensitive drawing | ✅ implemented (BrushBehavior) — **feel UNVERIFIED without human S Pen** |
| Pen/finger behavior correct | ✅ implemented + state-machine tested — device UNVERIFIED |
| Palm rejection | ✅ layered (framework cancel rollback + swallow window) — device UNVERIFIED |
| Ink anchored to PDF position | ✅ by construction (single conversion) + affine tests — device UNVERIFIED |
| Eraser works | ✅ implemented + logic tested — device UNVERIFIED |
| Lasso works | ✅ implemented + tested — device UNVERIFIED |
| Undo/redo works | ✅ implemented + extensively tested |
| Notes survive close/reopen | ✅ persistence + migration tested; device restart check UNVERIFIED |
| Export capability + limitations documented | ✅ `docs/research/pdf-export-strategy.md` |
| Tests pass in available environment | ✅ all green |
| Real hardware tests truthfully reported | ✅ §5 + `docs/testing/spen-device-test-plan.md` |

## 4. Known limitations

1. Whole-stroke eraser only; partial-stroke (split) eraser deferred (needs stable
   stroke-splitting geometry).
2. Vector export loses per-point pressure shading (PDF path semantics); appearance
   export preserves visuals but is not vector-editable. No public API yields
   pressure-preserving editable PDF Ink annotations (documented, not faked).
3. Page does not scroll while a pen stroke is active (deliberate palm policy).
4. Lasso is single-page by design.
5. Text-highlight/paragraph-comment annotation types are future schema additions (v3).
6. `InProgressStrokesView` (Ink 1.0.0) is a young API; experimental brush surface
   isolated in one file.

## 5. Device testing status (truthful)

- The actual target device **was attached** over wireless ADB: Samsung SM-X920
  (Galaxy Tab S10 Ultra), Android 16/API 36. `dumpsys input` captured real evidence of
  the STYLUS input device with PRESSURE (0..1), ORIENTATION (±π), TILT (0..π/2),
  DISTANCE (0..255) axes — recorded in `docs/testing/spen-device-test-plan.md`.
- The connection dropped before the app-install/draw session (wireless debugging
  disappeared from mDNS; reconnect requires the device side). **All functional device
  tests in the plan are therefore UNVERIFIED**, including synthetic-stroke automation
  (A1–A7) and every human S Pen item (B1–B22). Nothing in this report claims otherwise.
- Performance table (`docs/testing/ink-performance.md`) contains methodology only —
  no invented numbers.

## 6. Remaining risks

- Ink 1.0.0 → 1.1.x API drift (mitigated: engine calls isolated in `core:ink`);
  `@ExperimentalInkCustomBrushApi` may change — only `InkBrushFactory` moves.
- Unverified device behaviors (§5) are the largest unknown for release readiness.
- Export alignment across third-party readers unverified until B21 runs.

## 7. Phase 3 handoff (see `docs/roadmap.md`)

Interfaces reserved for later handwriting intelligence (domain contracts only, no
provider claims): `HandwritingRecognitionRequest`, `HandwritingExplanationRequest`,
`HandwrittenNoteSummaryRequest`, `AnnotationContext` — to be defined in `core:ai:api`
when Phase 3 starts. Recognition planning: ML Kit on-device paths are the documented
supportable route (`docs/research/galaxy-ai-public-api-matrix.md`); EVREN chat models
are NOT claimed to do handwriting recognition (its OCR endpoint is separate and
unimplemented here). Every ink annotation already carries document/page/source-region
semantic hooks (`documentId`, `pageIndex`, bounds, timestamps, `documentRevision`) for
paragraph comments, margin notes, tags, citations and vocabulary cards.

Next up (Phase 3): hover/selection dictionary + vocabulary book + flashcards, plus the
deferred ink items (partial eraser, text-highlight annotations) as prerequisites.