# Lexpira / Tomevo — Accessibility & Alternative Input Audit

**Date:** 2026-11-26
**Scope:** TalkBack semantics, Switch Access, keyboard-only navigation, touch targets (`>= 48dp`), contrast & dynamic font scaling, live-region announcements, and accessible alternatives to hover/stylus/drag gestures.

---

## 1. Accessible Alternatives to Hover / S Pen / Gesture-Only Flows

| Stylus / Gesture Flow | Accessible Touch / Keyboard / Switch Alternative | Verified |
|---|---|---|
| **S Pen Hover Dictionary** | Long-press or drag text selection → tap Dictionary / Translate / Explain in contextual toolbar; Vocabulary Studio lookup tab. | Yes (`ReaderScreen`, `DictionarySheet`) |
| **S Pen Handwriting Notes** | Text Highlights, Paragraph Comments, Margin Notes, Research Notebook Markdown editor, FreeText boxes, and Study Session typed-answer mode work 100% via touch or hardware keyboard. | Yes |
| **Drag-Based Page Reordering** | `PageOrganizerScreen` exposes dedicated **Move page earlier (`←`)** and **Move page later (`→`)** `48dp` `IconButton`s on every page tile + `Ctrl+A` / `Delete` / `Ctrl+Z` / `Ctrl+Y` / `Ctrl+S`. | Yes (`AccessibilityAndAiReportUiTest`) |
| **Lasso Area OCR / Figure Clip** | Document-level Batch OCR (`EDIT` mode), single-page `OcrPageSheet`, and `CitationPeekCard` figure clipping provide non-lasso entry points. | Yes |
| **S Pen Air Actions / Hover Side-Button Scroll** | `PgUp`/`PgDn`, clickable `Page X / Y` Go-To dialog, `DocumentInspectorDrawer`, and Filmstrip scrubber provide full touch/keyboard parity. | Yes |
| **Draggable Split Divider** | Top pane switcher tabs & `Ctrl+Tab` switch active panes; double-tap resets `50/50`. | Yes |

---

## 2. Phase 10 Accessibility Fixes & Verification

1. **TalkBack Live Regions (`LiveRegionMode.Polite`):**
   - `AskPdfPanel`: Added `liveRegion = LiveRegionMode.Polite` + localized EN/TR status descriptions on local indexing, document summarization, and vector embedding progress bars.
   - `RegionOcrSheet`: Added `liveRegion = LiveRegionMode.Polite` on OCR recognition progress indicator.
   - `PageOrganizerScreen`: Added `liveRegion = LiveRegionMode.Polite` + localized `organizerBusyAnnouncement` on PDF page mutation progress indicator.
2. **Minimum `48.dp` Touch Targets:**
   - `PageOrganizerScreen`: Upgraded page selection checkbox button (`32dp` → `48dp`) and Move Earlier / Move Later reorder buttons (`28dp` → `48dp`).
   - `AskPdfPanel`: Upgraded header Settings & Close buttons (`34dp` → standard `48dp` `IconButton`) and Summary Close / Flag buttons (`26dp` → standard `48dp` `IconButton`).
3. **Complete Localization & Content Descriptions:**
   - Eliminated hardcoded English strings in `PageOrganizerScreen` (`Select all`, `Page X`, `Thumbnail page X`, `Select page X`, `Move page earlier`, `Move page later`); all decorative icons keep `contentDescription = null` while every interactive control carries a localized semantic label.
   - Verified `SettingsScreen` `.selectableGroup()` is scoped strictly to radio groups; all switches carry explicit `contentDescription`.
4. **Dynamic Font Scaling & Contrast:**
   - All dialogs (`AiContentReportDialog`, `VisionAcademicHost`, `SocraticReadingSheet`, `AskPdfPanel` dialogs, `SettingsScreen`) use scrollable containers (`verticalScroll` / `LazyColumn`) and Material 3 color-scheme tokens (`onSurface`, `onSurfaceVariant`, `onPrimaryContainer`, `errorContainer`/`onErrorContainer`) so 200% font scale does not clip primary actions.
   - App chrome theme (`SYSTEM | LIGHT | DARK`) stays decoupled from PDF `ReadingAppearance` so controls remain high-contrast regardless of paper tint.

---

## 3. Physical TalkBack / Switch Access Status

- **Automated Compose Semantics Tests:** `AccessibilityAndAiReportUiTest`, `LearningPhase1UiAndLocalizationTest`, `ReaderInteractionRegressionTest` — **PASS**.
- **Physical TalkBack + Switch Access + 200% Display Scaling Walkthrough on Galaxy Tab S10 Ultra:** **UNVERIFIED** (no physical device connected; tracked in `docs/testing/phase-5-device-checklist.md` item #8).
