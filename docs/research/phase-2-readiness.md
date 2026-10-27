# Phase 2 Readiness Report (compatibility audit)

Date: 2026-10-27. Auditor: orchestrator (before any Phase 2 code changes).

## 1. Phase 1 state (verified, not assumed)

- Repo: `/Users/alien/Development/lexpira`, git clean at `ebbbb9b` (6 commits).
- `./gradlew assembleDebug testDebugUnitTest` → **BUILD SUCCESSFUL**, 81/81 unit tests
  green (verified again at Phase 2 start).
- Working functionality confirmed present in code: PDF import (SAF + Sharesheet),
  reader with zoom/scroll/search/selection, reading-appearance presets, reading-position
  persistence, stylus diagnostics, hover-to-word pipeline, EVREN provider + AI settings,
  Keystore credentials.
- Phase 1 docs audited: `docs/PHASE_1_COMPLETION.md`, `docs/roadmap/phase-2-handwriting-architecture.md`.

## 2. Test environment — MAJOR CHANGE: real device connected

- **Samsung Galaxy Tab S10 Ultra (SM-X920), Android 16 (API 36) attached over wireless
  ADB** (`adb-R52XA02NSFK-...`). Phase 1 had no device; Phase 2 hardware verification is
  therefore partially realizable.
- `dumpsys input` on the device confirms a STYLUS-source input device with axes:
  PRESSURE (0..1), ORIENTATION (−π..π), TILT (0..1.571 rad), DISTANCE (0..255) — full
  stylus axis support, hover bit tracking present.
- Limitation: automation can inject synthetic motion events (`adb shell input
  motionevent`, `debug.input.simulate_stylus_with_touch`), but genuine pressure curves,
  tilt feel, latency perception and palm physics require a human with the S Pen —
  those remain in the manual plan and will be marked UNVERIFIED unless performed.

## 3. PDF engine constraints (AndroidX PDF 1.0.0-beta01, unchanged)

Verified via AAR inspection (`javap`) this session:
- `SandboxedPdfDocument implements EditablePdfDocument` — the loaded document supports
  edits directly (no separate editor class needed).
- Vector page objects: `PathPdfObject(brushColor: Int, brushWidth: Float,
  inputs: List<PathInput(x, y, command = MOVE_TO|LINE_TO)>)` addable via
  `EditablePdfDocument.addPageObject(pageNum, PdfObject): String` (returns object key),
  readable back through `getPageObjects`.
- Annotation-style edits: `MutableEditsDraft.insert(PdfAnnotation)` / `update` / `remove`
  → `applyEdits(draft)`; annotations include `HighlightAnnotation(pageNum, bounds, color)`
  and `StampAnnotation`.
- Write-out: `createWriteHandle(): PdfWriteHandle` → `writeTo(ParcelFileDescriptor)` —
  writes a modified copy; the source file is never the target unless we explicitly pass
  its descriptor (we will not).
- **Ink export reality check**: the AndroidX pdf-ink artifact itself converts finished
  Ink strokes via `Stroke.toStampAnnotation(pageNum)` (a `StampAnnotation`) — i.e. the
  official path is appearance-preserving stamps, not vector Ink annotations. Vector
  `PathPdfObject` keeps editability but has ONE color+width per path (per-stroke pressure
  profile is not representable). Export will therefore offer: (a) vector path copy,
  (b) appearance-preserving stamp copy (AndroidX helper), (c) Lexpira-native sidecar
  (full fidelity, always maintained). This satisfies "do not flatten by default when
  editable export is available" with honest mode labeling.
- Unchanged constraints: engine beta status, `@ExperimentalPdfApi` on editing APIs,
  page rotation API still undocumented (UNKNOWN) — annotation coordinates use the
  engine's own page coordinate space (points, origin top-left).

## 4. Jetpack Ink availability (researched today)

- **`androidx.ink` 1.0.0 stable exists** (after beta02/rc01); 1.1.0-alpha10 is the
  newest but alpha — Phase 2 uses **1.0.0 stable** per the "stable release" preference.
- Artifacts (verified on Google Maven): ink-strokes(-android), ink-brush(-android),
  ink-geometry(-android), ink-authoring(-android), ink-rendering-android,
  ink-storage(-android). The `-android` variants are the real Android libraries.
- Verified API signatures (javap on the 1.0.0 AARs — nothing below is guessed):
  - `androidx.ink.authoring.InProgressStrokesView` (FrameLayout): `startStroke(MotionEvent,
    pointerId, Brush, strokeToViewTransform, viewToScreenTransform)`,
    `addToStroke(MotionEvent, pointerId, strokeId, lastEvent)`, `finishStroke(...)`,
    `cancelStroke(strokeId, ...)`, `cancelUnfinishedStrokes()`,
    `addFinishedStrokesListener { Map<InProgressStrokeId, Stroke> }`, `getFinishedStrokes()`,
    `setMotionEventToViewTransform(Matrix)`, `eagerInit()`, `flush(...)`. This is the
    production low-latency authoring surface (managed in-progress stroke rendering).
  - `Stroke(Brush, StrokeInputBatch)` — reconstructs shape from inputs (no baked bitmap);
    `stroke.copy(brush)` for style changes.
  - `StrokeInput.create(x, y, elapsedTimeMillis, InputToolType, strokeUnitLengthCm,
    pressure, tilt, orientation)` with explicit `NO_PRESSURE / NO_TILT / NO_ORIENTATION`
    sentinels + `hasPressure()/hasTilt()/hasOrientation()` — matches the "unknown values
    must be represented explicitly" requirement exactly.
  - Rendering: `CanvasStrokeRenderer.create(...)` + `draw(canvas, stroke, Matrix, alpha)`
    for completed strokes (used by our overlay view).
  - Persistence: `StrokeInputBatchSerialization.encode/decode(stream)` and
    `BrushFamilySerialization.encode/decode(stream)` — we store editable samples +
    brush family bytes, never a flattened bitmap.
  - Brushes: `Brush(BrushFamily, size, epsilon)` + `copyWithColorIntArgb`,
    `BrushFamily(BrushTip[, BrushPaint])`, `BrushTip`/`BrushCoat`/`BrushBehavior`
    (pressure/tilt behaviors — used for the pen presets).
- Risk: Ink 1.0.0 is young; `InProgressStrokesView` references an espresso idling type in
  an optional property (harmless but couples test libs) — noted, isolated behind our
  `InkEngine` facade.

## 5. Existing S Pen infrastructure (Phase 1) — reused, not rewritten

`core:input`: `StylusEvent`/`AndroidStylusInputSource` (tool types, axes, history,
buttons, eraser, FLAG_CANCELED), `StylusGestureController` (hover/pen arbitration,
palm-rejection window, cancellation), `StylusCoordinateMapper`, `HoverWordPipeline`.
Phase 2 adds ink tool-state on top of this; hover-to-word stays available in Read mode
and is suppressed while drawing (per the state machine).

## 6. EVREN integration — preserved untouched

No Phase 2 change to `core:ai:*`, credentials, or AI settings. Handwriting is fully
local; future recognition interfaces (`HandwritingRecognitionRequest` etc.) will be
defined as domain contracts only (Phase 3+), with no provider claims (EVREN chat models
are NOT claimed to do OCR/handwriting — `docs/research/evren-api-capabilities.md` marks
per-model OCR endpoints as separate, unimplemented endpoints).

## 7. Missing prerequisites (found)

1. No ink storage schema → Room migration v1→v2 (strokes + brush presets) required.
2. No annotation overlay host → extend `feature:reader` (PdfReaderView sibling view)
   — planned as additive changes; no Phase 1 behavior replaced.
3. Export needs `androidx.pdf:pdf-ink` (for `Stroke.toStampAnnotation`) — added as an
   optional dependency of the export service only.
4. `minSdk 28` already ≥ Ink's requirements; compileSdk 37 confirmed sufficient.

## 8. Inking integration risks

- Mid-stroke viewport movement (two-handed scroll while writing): mitigate by mapping
  each input sample through the live screen→PDF transform at input time.
- Coordinate drift on repeated transforms: store PDF-space samples once (single
  conversion at finish), never round-trip.
- Ink beta→1.x API differences vs samples found online (most samples target alpha APIs
  like `StrokeAuthoringScene` which no longer exist) — everything here is javap-verified
  against 1.0.0.
- Performance: `InProgressStrokesView` renders wet ink internally (low-latency path);
  completed strokes drawn by our own view with `CanvasStrokeRenderer` — must avoid
  per-sample DB writes (batch on stroke finish) and full-view invalidation per sample.

## 9. Decision summary

Proceed as planned in `docs/roadmap/phase-2-handwriting-architecture.md` with adjustments:
use Ink 1.0.0 stable, `InProgressStrokesView` as the authoring surface, PDF-space stroke
storage (coordinateSpaceVersion 1), Room v2, command-based undo/redo, dual PDF export
modes (vector path + stamp) plus native sidecar. No PDF engine replacement; no Phase 1
rewrites.