# Lexpira / Tomevo — Academic Reading Ergonomics & Appearance Audit

**Date:** 2026-11-26
**Guardrails Reference:** `AGENTS.md` (§1–§3), Master Prompt §15.

---

## 1. Reading Themes & Non-Destructive Rendering

All 7 built-in reading appearances are preserved and applied purely at render time via `PdfReaderView`'s hardware `ColorMatrixColorFilter` (source PDF bytes are **never** altered and reading themes are **never** baked into exported PDFs):

| Appearance | Mode | Purpose & Visual Comfort |
|---|---|---|
| **Original** | Passthrough (`null` matrix) | Zero filter overhead; exact publisher colors. |
| **Ivory** | Warm luminance duotone | Soft low-glare daylight paper tone. |
| **Sepia** | Warm amber paper tone | Long-form evening reading comfort. |
| **Ice Blue** | Cool subtle tint | Reduces warm eye fatigue under cool lighting. |
| **Sage Green** | `DarkContentMode.KEEP` multiplicative paper tint | Tints white paper sage while preserving black text & colored diagrams (`LuminanceAwareThemeProcessorTest` verified). |
| **Slate Dark** | Dark luminance invert + **Hue-Preserve** option | Low-glare dark canvas preserving natural chart/diagram hues (`1 - 2*L + in_c` matrix). |
| **OLED Dark** | Pure-black background + **Hue-Preserve** option | Maximizes OLED power savings on Galaxy Tab S10 Ultra AMOLED panel without inverting photo/chart colors. |

- **Peek Original:** Press-and-hold bypass (`PdfReaderView.setPeekOriginal(true)`) instantly reveals unfiltered publisher colors for inspecting color-critical microscopy/plots without losing the active dark theme.
- **Auto Night Appearance:** `UserPreferences.autoNightAppearanceId` switches documents without per-document overrides to the preferred dark appearance when system/app theme is dark.

---

## 2. Eye-Tracking Continuity & Safe Stopping (`AGENTS.md` §1–§3)

- **Calm Motion Defaults (14.6" Tablet):**
  - Default hover-button short-tap step fraction: `0.35f` (`35%` viewport height) with `340 ms` `DecelerateInterpolator` smooth animation.
  - Continuous hover scroll base speed: `0.35` viewports/s with gentle edge acceleration and minimum speed down to `0.3x`.
  - Air Actions `swipe_up` / `swipe_down` reuse the exact same calm `35%` / `340 ms` smooth vertical scroll and immediately dismiss stale hover dictionary popups.
- **Strict Pen vs Read Mode Separation:**
  - When `InkMode` is `WRITE` / `ERASE` / `LASSO`, hover-button scroll and Reading Ruler edge auto-scroll are **completely disabled** and `BUTTON_STYLUS_PRIMARY` belongs exclusively to ink actions.
  - When `InkMode` is `READ`, `BUTTON_STYLUS_PRIMARY` never erases strokes or draws the eraser cursor, even when ink exists on the page.
- **Safe Stopping:** Hover scrolling and Reading Ruler auto-scroll immediately cancel on `ACTION_HOVER_EXIT`, `ACTION_DOWN`, drag release, or mode transition so a lifted stylus or parked ruler never causes runaway scrolling.
