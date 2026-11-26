# Lexpira / Tomevo — Phase 8 Premium UX Design Audit (10 Primary Journeys)

**Date:** 2026-11-26
**Cross-Reference:** `docs/ux/tablet-ux-audit.md`, `docs/ux/reading-ergonomics.md`, `docs/ux/dex-compatibility.md`, `docs/ux/accessibility-audit.md`.

---

## Primary Academic User Journeys Evaluation

| # | User Journey | Interaction Flow & Friction Check | Phase 10 Polish Applied | Status |
|---|---|---|---|---|
| **1** | **Import academic PDF** | Single/multi-select via SAF, `ACTION_VIEW`/`ACTION_SEND` Sharesheet, SHA-256 dedup, automatic offline DOI/arXiv/title extraction, `Ctrl+O` in Library. | Added `Ctrl+O` shortcut in `LibraryScreen` & `ReaderScreen`; hardened external URI validation in `IntentRouteValidator`. | Verified (JVM/UI) |
| **2** | **Read comfortably** | Minimal TopAppBar, 1-tap Immersive fullscreen, 2-page spread & cover-first spread, Column Snap, Hue-Preserve Dark mode, Peek Original, Reading Ruler, offline Read-Aloud TTS. | Expanded Samsung S Pen Air Actions to all 8 gestures (scroll up/down, page turn, zoom) so One UI shows zero "unsupported action" toasts. | Verified (JVM); hardware `UNVERIFIED` |
| **3** | **Use S Pen hover dictionary** | Dwell-filtered hover pipeline (`250–300ms`) → cached text geometry → local dictionary lookup → compact theme-aware preview card with pin-on-hover. | Added revision-scoped quantized 2pt hover word cache in `RevisionScopedPdfCaches` / `AndroidxPdfSession` to eliminate redundant Binder IPC during dwell jitter. | Verified (JVM); hardware `UNVERIFIED` |
| **4** | **Save vocabulary** | 1-tap save from hover card or selection → `directFsrsCardOnWordSave = true` immediately creates FSRS-6 study card linked to document anchor. | Confirmed source preservation even when PDF is edited or deleted (`FsrsProductionHardeningTest`). | Verified (JVM) |
| **5** | **Add academic annotation** | Compact floating contextual bar (Highlight/Underline/Strikeout/Color swatches, Quick Tag Picker, Margin Note, Comment, Send to Matrix, Create Card) + S Pen Ink dock (`WRITE/ERASE/LASSO`). | Confirmed strict Read vs Pen mode separation (`AGENTS.md` §2). | Verified (JVM/UI) |
| **6** | **Create paragraph comment** | Selection → Comment composer sheet → threaded `CommentThreadCard` & `MarginNotesPanel` aligned via `MarginNoteLayoutEngine` with orphan re-anchoring. | Verified FTS4 comment indexing and orphan recovery flow. | Verified (JVM) |
| **7** | **Review research notes** | Dedicated `ResearchNotebookScreen` + side-by-side PDF + live `NoteEditorScreen`, Synthesis Matrix, Knowledge Graph, wiki-links/backlinks, offline Markdown + LaTeX, APA/IEEE/Obsidian export. | Verified zero-WebView rendering and full JSON backup/restore parity. | Verified (JVM) |
| **8** | **Study vocabulary** | `VocabularyStudioScreen` + `StudySessionScreen` (FSRS-6.1.0, conceptual/formula/multi-cloze/Image Occlusion cards, handwriting pad, offline TTS, keyboard shortcuts `1–4`, `Space`, `U`, `R`, `H`, `F`, `/`). | Verified DST/timezone/undo/replay resilience (`FsrsProductionHardeningTest`). | Verified (JVM) |
| **9** | **Ask AI about PDF** | Non-occluding tablet `AskPdfPanel` split pane with explicit scope chips, grounding modes, clickable `[S#]` citation jumps, preview-before-save AI notes, Socratic & Vision consent dialogs. | Added Google Play-compliant in-app `AiContentReportDialog` flagging on every AI output surface + `48dp` header buttons + `liveRegion` indexing announcements. | Verified (JVM/UI) |
| **10** | **Export edited document** | Non-destructive `EDIT` & `PAGES` modes, `PageOrganizerScreen` (multi-select, non-drag move buttons, rotate/duplicate/delete impact dialog), Merge/Split, FreeText/AcroForm, staged Safe Save As. | Localized all Page Organizer copy (EN/TR), upgraded tile buttons to `48dp`, added `Ctrl+S` / `Ctrl+Shift+S` / `Ctrl+Shift+Z`, and evicted stale thumbnail/text caches on revision save. | Verified (JVM/UI) |

---

## Visual Dominance Principle

Across all 10 journeys, the PDF viewport remains visually dominant: toolbars stay compact, side panels dock cleanly on wide tablets instead of covering document columns, and zero new chrome clutter was added beyond the minimal flag affordance required for Google Play AI content policy compliance.
