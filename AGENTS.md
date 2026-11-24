# Lexpira — Reader UX & S Pen Interaction Guardrails

When designing, modifying, or tuning any reading, scrolling, overlay, or S Pen interaction in Lexpira, maximize calm, uninterrupted academic reading ergonomics above feature cleverness.

## 1. Reader Experience & Eye-Tracking Continuity
- **Avoid abrupt large viewport jumps:** During Reading Ruler auto-scroll, hover scroll, or reading-assist transitions, prefer calm, gradual, few-line smooth movements over sudden full-screen jumps so the reader never loses their place on the page.
- **Calm defaults for large tablet screens (14.6" Galaxy Tab S10 Ultra):** Keep default scroll speeds and animation durations gentle and easy to follow (e.g. continuous hover scroll ~`0.35` viewports/s with mild edge acceleration, animated step duration ~`340 ms`, modest default step fraction ~`35%`, and a low minimum speed setting down to `0.3x`).
- **Keep reading unobtrusive:** Any auto-scroll or overlay feedback should use subtle visual cues and dismiss stale hover dictionary popups when the page moves.

## 2. Strict Mode Separation (Pen Mode vs. Read Mode)
- **When Pen Mode is ON (`InkMode.WRITE` / `ERASE` / `LASSO`):**
  - The S Pen side button (`BUTTON_STYLUS_PRIMARY`) belongs exclusively to ink actions (eraser / lasso / configured stylus action).
  - Disable hover-button scrolling and Reading Ruler edge auto-scrolling completely so bringing the stylus near the screen to erase never shifts the page.
- **When Pen Mode is OFF (`InkMode.READ`):**
  - The S Pen side button must **never** trigger ink erasing or draw the eraser hover cursor, even when ink strokes exist on the page.
  - Allow hover-button scrolling and Reading Ruler edge auto-scrolling (when enabled in preferences and not in `PAGES` mode).

## 3. Safe Stopping & No Runaway Motion
- Immediately cancel active hover scrolling or Reading Ruler edge auto-scrolling on `ACTION_HOVER_EXIT`, `ACTION_DOWN`, handle drag release, or mode transition to Pen/`PAGES` mode so a parked ruler or lifted stylus never causes runaway scrolling.
