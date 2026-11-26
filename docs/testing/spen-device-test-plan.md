# Lexpira — Samsung Galaxy Tab S10 Ultra Test Plan (Phase 2)

Target: Samsung Galaxy Tab S10 Ultra (SM-X920), Android 16 (API 36), S Pen.
Device status in this environment: **attached once over wireless ADB (2026-10-27) —
`dumpsys input` confirmed the STYLUS source device with PRESSURE/ORIENTATION/TILT/DISTANCE
axes (evidence below), then the connection dropped before the app-install session.**
Everything below is the plan to execute with a connected device + human S Pen; items
marked UNVERIFIED remain unverified until actually run. Do not treat any of these as
passed without execution.

## Observed device evidence (real, 2026-10-27)

```
samsung / SM-X920 / Android 16 (API 36)
Input device: KEYBOARD | TOUCHSCREEN | STYLUS
  PRESSURE 0..1 · ORIENTATION -3.142..3.142 · DISTANCE 0..255 · TILT 0..1.571
```

## A. Automated on-device checks (scriptable; run when device reachable)

| # | Check | Method | Status |
|---|---|---|---|
| A1 | App installs and launches | `adb install -r` + `am start` | UNVERIFIED (connection lost) |
| A2 | PDF import via Sharesheet/VIEW intent | `am start -a VIEW -d content://… -t application/pdf` | UNVERIFIED |
| A3 | Synthetic stroke draws ink | `input motionevent DOWN/MOVE…/UP` with `debug.input.simulate_stylus_with_touch` | UNVERIFIED |
| A4 | Stroke persists across process death | `run-as com.lexpira sqlite3 databases/lexpira.db "SELECT … FROM ink_strokes"` | UNVERIFIED |
| A5 | Undo removes the stroke row | toolbar tap + DB row count | UNVERIFIED |
| A6 | Ink anchored at expected PDF coordinates | stored bounds vs page size sanity | UNVERIFIED |
| A7 | Export writes a second file | toolbar export + `content query` on Downloads | UNVERIFIED |

## B. Human S Pen tests (require a person writing; never claim without doing)

| # | Test | Expected | Status |
|---|---|---|---|
| B1 | Natural handwriting feel | Continuous ink, no visible latency during ordinary note-taking | UNVERIFIED |
| B2 | Pressure response | Thin/light upstrokes, thick/pressed downstrokes (Ballpoint light, Fountain strong) | UNVERIFIED |
| B3 | Tilt response (Pencil) | Broader shading when tilted | UNVERIFIED |
| B4 | Hover | Hover preview works in Read mode, suppressed while annotating | UNVERIFIED |
| B5 | Pen button | Eraser-tip works; button mappings don't break system shortcuts | UNVERIFIED |
| B6 | Stylus-only drawing | Finger draws nothing (default settings) | UNVERIFIED |
| B7 | Finger scrolling | Finger scrolls/pinches in Read mode and between strokes | UNVERIFIED |
| B8 | Palm rejection | Resting palm while writing produces no ink and no scrolling | UNVERIFIED |
| B9 | Fast writing | No dropped strokes during rapid writing | UNVERIFIED |
| B10 | Small text annotation | Legible at high zoom, stays anchored when zooming out | UNVERIFIED |
| B11 | Highlighter blending | Underlying text readable through highlighter | UNVERIFIED |
| B12 | Whole-stroke erasing | Tapping a stroke removes exactly it | UNVERIFIED |
| B13 | Lasso selection + move | Selection moves as a unit; undo restores position | UNVERIFIED |
| B14 | Undo/redo chains | Alternating undo/redo leaves no phantom strokes | UNVERIFIED |
| B15 | Zoom/scroll with ink | Ink stays glued to its page content at all zoom levels | UNVERIFIED |
| B16 | Page rotation (device rotate) | Ink stays anchored after rotation | UNVERIFIED |
| B17 | Long document rendering | 100+ page PDF with annotations scrolls smoothly | UNVERIFIED |
| B18 | Split screen / multi-window | Reader + notes app side by side; ink coordinates unaffected | UNVERIFIED |
| B19 | DeX | App usable in DeX with mouse/keyboard; drawing still pen-first | UNVERIFIED |
| B20 | Persistence after restart | Annotations visible after force-stop + relaunch | UNVERIFIED |
| B21 | Export verification | Open exported PDF in an independent reader (Drive/Samsung Notes); annotations aligned, page rotation correct | UNVERIFIED |
| B22 | Theme + ink contrast | Dark appearance keeps ink legible; page recoloring never touches ink | UNVERIFIED |

## C. Performance measurements (collect on device; do not invent numbers)

Input-to-render latency (perceived and, where possible, `dumpsys gfxinfo` frame timing),
dropped frames during B9/B17, memory with thousands of strokes, stroke serialization
time, reopening time of a heavily annotated file, export duration for both modes.
Template results are recorded in `docs/testing/ink-performance.md` — all entries
currently marked UNVERIFIED with empty measurement columns.

## D. Safety checks (any environment)

- Source PDF bytes unchanged after annotation + export (hash comparison).
- Airplane mode: drawing, erasing, undo, lasso, persistence all work (no network).
- EVREN features remain fully functional and independent (Phase 1 regression).
# Phase 4 physical-device follow-up (2026-11-14)

These checks remain **UNVERIFIED on physical S Pen hardware**. API 37 emulator
startup/OCR/translation/vocabulary/review checks are recorded in
`../PHASE_4_COMPLETION.md` and do not replace this checklist.

- First launch: Google language tools disabled; opening a PDF, local dictionary packs,
  TTS and flashcards do not require Google tool consent. Review/accept the separate
  SDK privacy dialog, disable it again, and confirm new ML Kit operations are blocked.
- Hover: stable dwell preview; hand jitter; crossing word/page boundaries; off-page
  points; scroll/zoom cancellation; selection vs writing mode; pen-down and palm input;
  opening the expanded card during its dismissal grace period.
- OCR: request only one page, test scanned/rotated/column layouts, compare word bounds
  at multiple zoom levels, select recognized words and reopen saved source anchors
  after process death. Repair a source using native selection and an OCR word.
- Translation: download/delete Turkish with Wi-Fi preference, disconnect networking,
  translate English↔Turkish, inspect the machine-source label/badge. Test model absence
  and interrupted downloads without affecting reading.
- Speech: installed offline EN/TR voices; missing voice/engine; screen dismissal and
  app background behavior. No network-only voice should be selected.
- Cards: reveal before grade, rapid double-taps, Again ten-minute rescheduling,
  next-day Good review, process death, deleted word cascade and changed device time.
- EVREN: with a configured user key, inspect the exact bounded preview and selected-
  text-only setting; test cancelled preview, malformed JSON and provider failure.

---

# Phase 10 (Phases 5–10 Consolidated) Galaxy Tab S10 Ultra Acceptance Follow-Up (2026-11-26)

> **Device Status:** **UNVERIFIED** — no physical Samsung Galaxy Tab S10 Ultra was connected during Phase 10 execution (`adb devices` returned empty). Run `./tools/connect-tablet.sh --install` on physical hardware to execute and sign off every item below.

| # | Area | Physical Verification Step | Expected Behavior | Status |
|---|---|---|---|---|
| **P10-1** | **S Pen Air Actions (8 Gestures)** | Enable Tomevo in One UI Settings → Advanced features → S Pen → Air actions; test `click`, `double_click`, `swipe_up`, `swipe_down`, `swipe_left`, `swipe_right`, `circle_cw`, `circle_ccw`. | Zero *"This screen does not support this action"* One UI toast; smooth scroll up/down, page turn, and zoom respond cleanly; disabling toggle in Tomevo Settings suppresses all 8 gestures. | **UNVERIFIED** |
| **P10-2** | **Hover Side-Button Scroll & Air Command** | In Read mode (`InkMode.READ`), hover S Pen in upper/lower viewport band and press/hold barrel button; switch to Pen mode (`InkMode.WRITE`) and verify eraser takes precedence. | Calm 35% step / 340 ms smooth scroll in Read mode; zero page shift in Pen mode; immediate stop on `ACTION_HOVER_EXIT` or `ACTION_DOWN`. Note One UI Air Command tip in Settings if intercepted. | **UNVERIFIED** |
| **P10-3** | **Hold-to-Snap, Partial Eraser & Extended Margin** | Hold S Pen still ≥400ms at end of line/arrow/rect/ellipse/margin bracket; test Partial Eraser splitting + single Undo; enable 25%/40% Extended Virtual Margin and verify handwriting & unified PDF export. | Clean snapped vector strokes; partial split undoable in one step; margin strokes persist across zoom/rotation and widen exported PDF pages when selected. | **UNVERIFIED** |
| **P10-4** | **Large PDF & Hue-Preserving Dark Mode** | Open 200–500 page textbook with colored figures in OLED Dark (Hue-Preserve) mode; press-and-hold Peek Original; scroll/zoom rapidly and switch to 2-page spread & Column Snap. | Smooth frame pacing without ANR/OOM; charts retain natural hues; Peek Original restores publisher colors instantly; original PDF bytes unchanged. | **UNVERIFIED** |
| **P10-5** | **Split Workspace 2.0 & Samsung DeX** | Open same PDF side-by-side AND PDF + live Note Editor; drag split divider (`30%..70%`, double-tap `50/50`); test DeX resizing, mouse wheel + `Ctrl+wheel`, right-click context menu, `Ctrl+O/F/S/Shift+S/Z/Y/Esc`. | Zero PDF reload on resize/rotate/keyboard plug; active pane receives shortcuts accurately. | **UNVERIFIED** |
| **P10-6** | **PDF Editing, Page Organizer & Interop** | Reorder/rotate/delete a page in `PAGES` mode (verify anchor impact warning), fill an AcroForm, Safe Save As, and open output in **Adobe Acrobat / Foxit / Samsung Notes**. | Original PDF untouched; working revision remaps surviving annotations & marks deleted-page quotes `ORPHANED`; external readers display pages/annotations/form values cleanly. | **UNVERIFIED** |
| **P10-7** | **Read-Aloud TTS & Multi-Provider AI / RAG** | Run offline Read-Aloud TTS (EN/TR) + lock-screen MediaSession; test Ask PDF split pane with `[S#]` citation jumps, Socratic streaming, cropped Vision consent preview, in-app **Flag output** dialog, and LAN Ollama/LM Studio connectivity. | TTS highlights sentences and flips pages offline; AI outputs cite valid pages; flagging stores local redacted record without PDF/key leak. | **UNVERIFIED** |
| **P10-8** | **TalkBack, Switch Access & 200% Font Scale** | Enable TalkBack + 200% font scaling; navigate Library, Reader, Page Organizer (`Move page earlier/later`), Ask PDF (indexing liveRegion announcements), Study Session, and Settings without S Pen/hover. | Complete focus order, `≥48dp` targets, zero clipped buttons, localized EN/TR announcements. | **UNVERIFIED** |
| **P10-9** | **External App Interop (Anki / Zotero / Obsidian)** | Export `.apkg` (with Image Occlusion), `.bib`, and Obsidian Markdown; import into **Anki Desktop**, **Zotero**, and **Obsidian**. | Media/masks render in Anki Desktop; bibliography fields import cleanly in Zotero; `[[wiki-link]]` & `tomevo://doc/...` links validate in Obsidian. | **UNVERIFIED** |
