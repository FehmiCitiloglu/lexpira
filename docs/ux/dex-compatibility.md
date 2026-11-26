# Lexpira / Tomevo — Samsung DeX & Desktop Compatibility Audit

**Date:** 2026-11-26
**Reference:** `https://developer.samsung.com/samsung-dex/overview.html`
**Hardware Verification:** `UNVERIFIED` on physical DeX display (code & Robolectric shortcut verification complete).

---

## 1. Multi-Window & Freeform Compliance

- `targetSdk = 36`, `android:resizeableActivity="true"` on `MainActivity` (no locked `screenOrientation`).
- `android:configChanges="orientation|screenSize|screenLayout|keyboard|keyboardHidden|navigation|smallestScreenSize"` prevents Activity tear-down and PDF reload when resizing DeX freeform windows, switching to an external monitor, or plugging/unplugging hardware keyboards and mice.
- `ReaderWorkspaceScreen` keeps tab and split-pane `NavHostController`s above adaptive width branches (`>= 1000dp` side-by-side vs `< 1000dp` tabbed), preserving scroll/zoom/annotations across live window resizes.

---

## 2. Hardware Keyboard Shortcuts Matrix

All reader shortcuts are bubble-only (editable text inputs get first refusal) and support both `Ctrl` and `Meta` modifiers:

| Shortcut | Scope | Action | Verification |
|---|---|---|---|
| `Ctrl+O` | Library / Reader | Open PDF import picker (Library) / Return to Library to open document (Reader) | `ReaderShortcutsTest` (PASS) |
| `Ctrl+F` | Library / Reader | Open search bar / In-document search panel | `ReaderShortcutsTest` (PASS) |
| `Ctrl+S` | Reader / Page Organizer | Save working PDF revision (non-destructive) when edits are pending | `ReaderShortcutsTest` (PASS) |
| `Ctrl+Shift+S` | Reader / Page Organizer | Save As verified PDF copy via SAF `CreateDocument` | `ReaderShortcutsTest` (PASS) |
| `Ctrl+Z` | Reader / Page Organizer | Undo (ink, text annotation, or PDF page edit) | `ReaderShortcutsTest` (PASS) |
| `Ctrl+Y` / `Ctrl+Shift+Z` | Reader / Page Organizer | Redo | `ReaderShortcutsTest` (PASS) |
| `Ctrl+G` / `Ctrl+B` | Reader | Go to page dialog / Toggle bookmark | `ReaderShortcutsTest` (PASS) |
| `Ctrl++` / `Ctrl+-` / `Ctrl+0` | Reader | Zoom in / Zoom out / Fit page | `ReaderShortcutsTest` (PASS) |
| `Alt+Left` / `Alt+Right` | Reader | Navigate back / forward through jump history stack | `ReaderShortcutsTest` (PASS) |
| `PgUp` / `PgDn` | Reader | Previous / Next page | `ReaderShortcutsTest` (PASS) |
| `Ctrl+1..5` / `Ctrl+W` / `Ctrl+Tab` | Split Workspace | Switch open tab / Close tab / Toggle active split pane | `ReaderShortcutsTest` (PASS) |
| `Ctrl+D` / `Ctrl+/` | Reader | Toggle Read / Study mode / Show keyboard shortcuts help dialog | `ReaderShortcutsTest` (PASS) |
| `Ctrl+A` / `Delete` | Page Organizer | Select all pages / Delete selected pages (with impact confirmation) | Verified in `PageOrganizerScreen` |
| `Esc` | Library / Reader | Dismiss active overlay, search, hover card, or cancel active ink stroke | `ReaderShortcutsTest` (PASS) |
| `Space`, `1–4`, `U`, `R`, `H`, `F`, `/` | Study Session | Reveal, grade, undo, pronounce, toggle handwriting/focus, help (suppressed when typing text answer) | `LearningPhase1UiAndLocalizationTest` (PASS) |

---

## 3. Mouse, Hover, Pointer Icons & Context Menu

- **Mouse Wheel & Zoom:** Standard `AXIS_VSCROLL` scrolls PDF pages; `Ctrl + Mouse Wheel` smoothly zooms (`PdfReaderView.dispatchGenericMotionEvent`).
- **Right-Click (`BUTTON_SECONDARY`):** Both `PdfReaderView` and `InkOverlayView` intercept `TOOL_TYPE_MOUSE` + `BUTTON_SECONDARY` to open the desktop context menu (Paste ink, Toggle bookmark, Toggle Study Mode, Extended margin, Export PDF).
- **Dynamic Pointer Icons (`PointerIconResolver`):** Resolves `TYPE_ARROW`, `TYPE_GRAB` (lasso body), `TYPE_TOP_LEFT_DIAGONAL_DOUBLE_ARROW` (resize handle), `TYPE_ALL_SCROLL` (rotate handle), and Android 14+ `TYPE_HANDWRITING` / `TYPE_NULL` (custom eraser ring) — verified by `Phase5StylusInputTest`.
- **Discoverability:** All DeX shortcuts are listed in `ReaderScreen`'s Keyboard Shortcuts dialog (`Ctrl+/`) in both English and Turkish.
