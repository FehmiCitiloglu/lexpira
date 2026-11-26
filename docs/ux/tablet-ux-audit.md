# Lexpira / Tomevo — Adaptive Tablet UX Audit

**Date:** 2026-11-26
**Primary Target:** Samsung Galaxy Tab S10 Ultra (14.6", 2960×1848, 16:10, S Pen, Samsung DeX)
**Hardware Verification:** `UNVERIFIED` on physical device (code + Compose Robolectric layout audit completed).

---

## 1. Adaptive Window & Layout Coverage

| Window Mode | Layout Adaptation Verified in Code | State Preservation Guarantee |
|---|---|---|
| **Large Landscape (`>= 1000dp`)** | `LibraryScreen` uses `NavigationRail` (`>= 600dp`); `ReaderWorkspaceScreen` opens side-by-side split pane (`WorkspacePolicy.sideBySide(widthDp >= 1000)`), draggable `30%..70%` split divider (double-tap resets `50/50`), non-occluding `AskPdfPanel` / `NoteEditor` / `ResearchNotebook` / same-PDF second pane, pinned `340dp` `DocumentInspectorDrawer`, compact top bar with breathing room for document title. | `NavHostController` instances per tab (`tabControllers`) and `secondaryController` live **above** adaptive `BoxWithConstraints` branches; `PdfReaderView.saveViewportState()` / `restoreViewportState()` retains scroll/zoom without reparsing the PDF. |
| **Portrait Tablet (`600dp..999dp`)** | `LibraryScreen` uses `NavigationRail`; `ReaderWorkspaceScreen` switches split panes to top pane tabs without tearing down either `ViewModelStore`; `DocumentInspectorDrawer` becomes bounded modal sheet; `MarginNotesPanel` uses bounded container surface (`280–460dp`). | `MainActivity` declares `android:configChanges="orientation|screenSize|screenLayout|keyboard|keyboardHidden|navigation|smallestScreenSize"`, preventing Activity destruction on rotation or DeX resize. |
| **Split Screen / Floating Window (`< 600dp`)** | `LibraryScreen` switches cleanly to `NavigationBar`; `ReaderScreen` switches `TopAppBar` to `isCompactTopBar` mode with single compact mode chip and grouped overflow menu (`<= 8` items). | Zero fixed screen coordinates; all overlays compute positions from live `BoxWithConstraints` / `onSizeChanged` dimensions. |

---

## 2. Anti-"Engineer-UI" Guardrails Check (`AGENTS.md`)

1. **Bounded Overlays & Contained Side Panels:** `DocumentInspectorDrawer`, `MarginNotesPanel`, `SearchPanel`, `AskPdfPanel`, and `VisionAcademicUi` use explicit Material 3 container surfaces (`surface`, `surfaceContainerLow`, borders/elevation, explicit close `X` affordance) and never float transparently over PDF text.
2. **Icon/Swatch-First Toolbars:** Contextual annotation bar and S Pen pen dock use compact icons and bordered color swatches with active indicators rather than scrolling text-chip strips.
3. **Top-Level Navigation Discoverability:** Library, Research Notebook, Vocabulary Studio, AI Settings, and Settings are surfaced directly in `NavigationRail` / `NavigationBar` instead of buried inside overflow menus.
4. **Destructive Action Safety:** Document deletion (`LibraryScreen`) and page deletion (`PageOrganizerScreen`) show explicit impact summaries (count of affected annotations, ink strokes, vocabulary, and FSRS preservation notice) before confirming.
5. **Single-Language Copy Consistency:** Phase 10 eliminated remaining hardcoded English strings in `PageOrganizerScreen` (`Select all`, `Page X`, `Move page earlier/later`, busy status) — verified in Turkish & English via `AccessibilityAndAiReportUiTest`.
6. **Touch Target Hygiene:** Phase 10 upgraded sub-48dp icon buttons in `PageOrganizerScreen` (`28dp`/`32dp` → `48dp`) and `AskPdfPanel` (`34dp`/`26dp` → standard `48dp` `IconButton`).
