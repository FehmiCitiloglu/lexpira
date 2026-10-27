# Lexpira — Gesture & Tool State Machine (Phase 2)

One formal machine (`InkToolStateMachine` in core:ink) owns gesture state — no
scattered booleans across composables. Unit-tested transition by transition.

## Modes and states

Modes: `READ`, `WRITE`, `ERASE`, `LASSO` (tool selection is mode-level).

States:

```text
READ_IDLE → READ_SCROLL          pen/finger down (READ mode scrolls)
READ_IDLE → HOVER_WORD           hover start (Read mode only)
READ_IDLE → TEXT_SELECTION       text selection started
→ POPUP_VISIBLE                  popup shown (Read mode only)
INK_READY → INK_DRAWING          pen down in WRITE
INK_READY → INK_ERASING          pen down in ERASE (or eraser tip in any mode)
INK_READY → LASSO_DRAWING        pen down in LASSO
LASSO_DRAWING → LASSO_SELECTED   lasso closed
LASSO_SELECTED → INK_TRANSFORMING  drag/transform selected strokes
INK_TRANSFORMING → LASSO_SELECTED  transform ended
```

## Guarantees (test-covered)

| Guarantee | Enforcement |
|---|---|
| No accidental ink in Read mode | `READ` + pen-down = READ_SCROLL, never INK_DRAWING |
| Fingers never draw | FINGER events from INK_READY go to READ_SCROLL (scroll/zoom), never INK_DRAWING |
| No accidental scrolling during pen strokes | While `activeStrokes` is non-empty, finger/palm events are swallowed by `InkOverlayView` (no ink, no scroll) |
| Lasso never creates pen strokes | LASSO mode routes pen input exclusively to lasso capture |
| Eraser never scrolls | ERASE mode consumes pen input exclusively for erasing |
| Hover dictionary off while annotating | `hoverDictionaryAllowed` is true only in `READ_IDLE` + READ mode; ReaderScreen gates the hover pipeline on mode |
| Cancellation restores a consistent state | `Cancel` event (ACTION_CANCEL / FLAG_CANCELED) → active stroke cancelled + rolled back (never committed), lasso cleared, state returns to READ_IDLE/INK_READY |
| Mode switches reset cleanly | ModeChanged → READ_IDLE (READ) or INK_READY (tools); lasso cleared; active work cancelled on entering READ |

## Input routing summary

```text
Pen (STYLUS/ERASER tip):
  READ   → scroll/select/hover (reader owns)
  WRITE  → ink authoring (InkOverlayView → InProgressStrokesView)
  ERASE  → whole-stroke erase
  LASSO  → freeform selection
Finger / palm:
  pen stroke active → swallowed (palm rejection window)
  otherwise         → reader scroll/pinch-zoom
Mouse/keyboard:
  all non-drawing controls keyboard-navigable; drawing requires pen (or finger when the
  user explicitly enables finger drawing)
Hover: always forwarded to the reader (Read mode uses it; Write mode ignores it)
```

## Palm rejection (layered)

1. Device/framework: vendor palm rejection may cancel palm events — `ACTION_CANCEL`
   handling rolls back any affected stroke.
2. App arbitration: pen-owns-gesture window (500 ms, Phase 1 `StylusGestureController`)
   plus the swallow rule above.
3. Explicit user setting: "Draw with S Pen only" (default) vs "Allow finger drawing".

See `docs/research/spen-capabilities.md` for what the platform actually guarantees
(rollback-after-the-fact; `TOOL_TYPE_PALM` is hidden API and unused).