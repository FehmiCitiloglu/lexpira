# Lexpira — Ink Engine Architecture (Phase 2)

Status: implemented and building. Engine: **Jetpack Ink 1.0.0 stable**
(`androidx.ink:*:1.0.0`, `-android` artifacts), verified against published API
signatures before use (see `docs/research/phase-2-readiness.md`).

## Pipeline

```text
MotionEvent (InkOverlayView.dispatchTouchEvent — overlay owns raw input)
  → input validation (tool kind: stylus/eraser vs finger/mouse)
  → palm/tool filtering (InkToolStateMachine + pen-owns-gesture window)
  → stroke authoring (androidx.ink InProgressStrokesView — low-latency wet ink)
  → sample recording (per-sample PdfPageSpace conversion via InkCoordinateBridge)
  → completed stroke (InProgressStrokesFinishedListener handoff)
  → domain InkStroke (samples + style + bounds + z-order)
  → repository batch write (Room, one transaction per stroke)
  → overlay redraw (CompletedStrokesView + CanvasStrokeRenderer)
```

## Components

| Component | Responsibility |
|---|---|
| `InkOverlayView` | Input policy, wet-ink authoring host, erase/lasso capture, commit events |
| `InProgressStrokesView` (Ink) | Low-latency in-progress stroke rendering (managed by Ink, renders each frame without Compose) |
| `CompletedStrokesView` | Vector rendering of finished strokes via `CanvasStrokeRenderer`; mesh rebuild cache keyed (id, updatedAt) |
| `StrokeRebuilder` | Domain stroke ⇄ androidx.ink `Stroke` (samples → `MutableStrokeInputBatch`) |
| `InkBrushFactory` | BrushSpec → `Brush` (BrushTip shape + BrushBehavior pressure/tilt response) |
| `InkStrokeModel` | Pure domain model (JVM-testable, no engine types) |
| `StrokeCodec` | Durable sample binary (format "LXIS" v1, nullable axes preserved) |
| `InkHistoryManager` | Command-based undo/redo (bounded, redo cleared on divergent edit) |
| `InkSelectionController` | Lasso selection + move/resize/style/delete/duplicate commands |
| `InkToolStateMachine` | Explicit gesture/tool states (see gesture-state-machine.md) |
| `DefaultInkRepository` | Room persistence (batched, transactional) |

## Performance design

- Wet ink never touches the database or Compose: `InProgressStrokesView` renders
  in-progress strokes in its own draw pass (Ink's low-latency path); our overlay is a
  plain Android View stack.
- No per-pointer allocations of note: the sample recorder pre-allocates and appends;
  per-sample work is one bridge lookup + one array append.
- Historical batch samples are consumed (fidelity) — they are appended from
  `getHistorical*`, not re-sampled.
- Completed strokes are rebuilt into Ink meshes only when their `updatedAt` changes
  (cache in `CompletedStrokesView`); scroll/zoom redraws reuse meshes and only re-apply
  the page transform matrix.
- Batched persistence: one transaction per completed stroke / per history command —
  never per event. Serialization runs on the caller's coroutine (IO dispatcher).
- Resource release: `onDetachedFromWindow` drops meshes and listener registrations.

## Brush presets

Ballpoint (light pressure), Fountain (strong pressure + nib slant), Pencil (pressure +
tilt shading), Marker (wide, flat), Highlighter (semitransparent, broad). All built on
`BrushTip` shape parameters + `BrushBehavior` source→target ranges
(`NORMALIZED_PRESSURE`/`TILT_IN_RADIANS` → `SIZE_MULTIPLIER`).

OPT-IN ISOLATION: custom brush construction is `@ExperimentalInkCustomBrushApi` in Ink
1.0.0 and is the only path to pressure-responsive ink. The experimental surface is
confined to `InkBrushFactory`; every call site uses its two factory functions.

## Input fidelity rules

- Pressure/tilt/orientation are recorded only for stylus-class tools; finger/mouse
  samples store null axes (explicitly unknown, never 0-guessed).
- Historical tilt/orientation use `getHistoricalAxisValue` (API 29+); below that they
  are recorded as unknown.
- Eraser-tip events (`TOOL_TYPE_ERASER`) erase in any mode (whole strokes).
- Framework cancellation (`ACTION_CANCEL`/`FLAG_CANCELED`) rolls back the active stroke.

## Known limitations

- Whole-stroke eraser only (partial-stroke eraser requires stable stroke-splitting
  geometry — deferred, see Phase 2 completion report).
- While a pen stroke is active the page does not scroll (finger/palm input is
  swallowed); samples are still mapped per-event, so any residual viewport movement
  cannot corrupt stored coordinates.
- Ink 1.0.0 `InProgressStrokesView` exposes an optional Espresso idling property; left
  unused.