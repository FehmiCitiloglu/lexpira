# Research Workspace UX (Phase 3)

Tablet-first academic workspace for Samsung Galaxy Tab S10 Ultra (landscape primary).
Design targets: precision, durability, simplicity, pen-first interaction. Material 3
via the existing `core:designsystem` theme; adaptive behavior by WINDOW SIZE, never
by device name.

## 1. Reading modes

| Mode | PDF | Controls | Side content |
|---|---|---|---|
| Read | maximum space | minimal top bar; hover word preview | annotation indicators (toggleable), margin panel off |
| Annotate | primary | floating ink toolbar (Phase 2) + contextual text toolbar | selected annotation card |
| Research | main pane | search/filter in side pane | research notebook two-pane (note list + detail) |

Mode switching preserves reading position and never re-parses the PDF (session stays
open; only overlays toggle).

## 2. Selection → annotation flow (reader)

1. User selects a sentence/paragraph (finger or S Pen; selection is an engine
   interaction and never produces ink).
2. The contextual toolbar floats near the selection, clamped to the viewport and
   positioned ABOVE the first selected line when space allows (never covers it):
   5 highlight semantics, Add comment, Copy, Tag, More (Underline, Strikethrough,
   Create research note, Explain with EVREN), Dismiss.
3. "Add comment" opens a bottom-sheet composer showing the immutable quote —
   dismissible, never permanently obstructing the passage.
4. Saving renders: highlight under the ink layer, a small comment marker beside the
   passage (interactive), and (optionally) a margin card.
5. Tapping a marker reopens the thread: reply / edit / delete / copy quote /
   navigate to source / close.

## 3. Margin notes panel

- Toggle from the reader top bar; cards are laid out by the real flow algorithm
  (`MarginNoteLayoutEngine`): anchor-sorted, non-overlapping, gap-compressed at the
  edge, overflowed cards reachable by scrolling, offscreen cards virtualized.
- Cards show type badge, immutable quote (2 lines), commentary (6 lines), and a
  jump-to-source action.
- Positions derive from stored page/anchor coordinates — panels follow the document
  under scroll/zoom, never screen pixels.

## 4. Research notebook (feature:research)

- Wide window (>=840.dp): two panes — filters + result list left, note detail right.
- Narrow: single-pane list; detail as modal bottom sheet.
- Search field (300 ms debounce) with highlighted match snippets; filter chips
  (document, type, tag, collection, note type, date); sort (date/page/document);
  grouping (by document / flat); "unanswered questions" section (noteType QUESTION,
  date-sorted).
- Note detail: blockquoted immutable source quote, body, tags, timestamp, actions —
  navigate to source (opens the reader at the passage via `reader/{docId}?page=N`),
  copy citation (plain-text `[Title, p. N]` shape — NOT APA/MLA/Chicago), edit, delete
  with undo snackbar.
- Note editor: markdown-lite (headings/bullets/numbers/quotes as plain text with a
  safe line-classifier preview — no WebView, no HTML), explicit save state +
  1s-debounced autosave through the repository, local undo/redo, source-context
  header, tag chips, category + note-type selectors.

## 5. S Pen / input rules (unchanged guarantees)

- Ink state machine owns drawing: Read mode produces no ink; fingers scroll/zoom;
  palm rejection and eraser/lasso tools are untouched from Phase 2.
- The marker layer consumes a gesture ONLY when the pen/finger lands on a marker
  (down-to-up consumed as a unit) — every other gesture falls through to ink/reader,
  so a stroke can never lose its UP event.
- Note editing uses standard text fields (IME handwriting-to-text where the system
  provides it); no drawing interception in editors or panels.

## 6. Accessibility & adaptive details

- contentDescription on every icon button; ≥48dp touch targets; keyboard navigation
  (arrow keys page-turn in the reader; Ctrl+Z/Y in the editor).
- DeX/windowed/split-screen: layout keys off available width; the reader keeps the
  document pane usable down to phone-portrait widths (side content becomes sheets).
- Reading themes apply to the PDF layer only; annotation overlays render with stored
  colors plus a documented dark-mode contrast lift (display-only).

## 7. Verified vs unverified

All flows above are implemented and logic-tested (see
`docs/testing/phase-3-test-results.md`). On-device behavior (S Pen hover, palm
rejection with the new marker layer, frame timing, DeX) is **UNVERIFIED** — no
hardware attached in this environment (see
`docs/testing/spen-device-test-plan.md`).