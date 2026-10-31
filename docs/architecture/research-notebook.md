# Research Notebook (Phase 3)

Cross-document research workspace aggregating everything extracted from PDFs.
Implementation: `feature:research` (UI) over `core:annotation` repositories; entry
points from the library top bar, the reader top bar, and note-to-source navigation.

## 1. What the notebook aggregates

Note-bearing annotations (`AnnotationType.isNoteBearing`): paragraph/text comments,
margin notes and research references — across EVERY document in the library. Each row
shows: highlighted search snippet (when searching), document title, page number
(displayed 1-based as `p. N` — internal indexes are 0-based; documented in the UI
KDoc), note-type badge, tags, timestamp.

## 2. Organization

- **Search**: 300 ms debounce → `ResearchSearchEngine` (SQLite FTS4 over note titles,
  bodies, quoted source text, tags and document titles; injection-safe query
  sanitizer; Unicode-aware).
- **Filters**: document, annotation type, tag, collection, note type, date range.
- **Sort**: date desc/asc, by page, by document (deterministic tie-breaks).
- **Grouping**: flat or by document.
- **Collections**: cross-document note groups (references, never copies).
- **Unanswered questions**: notes with noteType `QUESTION`, date-sorted (rule stated
  in `ResearchNotebookScreen` KDoc).
- **Categories/note types**: user-editable category rows (`note_categories`) —
  renameable WITHOUT schema migrations; note types are the typed enum
  (INSIGHT, QUESTION, DEFINITION, EVIDENCE, COUNTER_ARGUMENT, SUMMARY, TO_REVIEW,
  GENERAL).

## 3. Note detail and source awareness

Every anchored note shows: document title, page number, the IMMUTABLE source quote,
created timestamp, tags, and actions — Navigate to source (opens the reader at the
passage), Copy citation (`[Document title, p. N]` + quote + note; explicitly NOT
APA/MLA/Chicago — `CitationStyle` extension point exists), Edit, Delete (soft, undo
via snackbar). Editing note text NEVER silently changes the anchor.

## 4. Editor

Markdown-lite plain text (headings `#`/`##`, bullets `- `, numbers `1. `, quotes `> `)
with a safe line-classifier preview — no WebView, no HTML. Explicit save state
(Saving/Saved/Error) + 1 s-debounced autosave persisted through the repository
(process-death safe via `SavedStateHandle` draft ids). Local bounded undo/redo
(toolbar + Ctrl+Z / Ctrl+Shift+Z / Ctrl+Y). Source-context header; tag chips;
category + note-type selectors; Return-to-source.

## 5. Export/import from the notebook

Markdown + JSON via the core export services (single on-disk backup format:
versioned `ResearchBackup` with referential-integrity validation on restore).
Delivery via Sharesheet or SAF CREATE_DOCUMENT (user-chosen destination only).
Import via SAF OPEN_DOCUMENT with a `RestoreReport` surfacing validation errors and
dangling relations.

## 6. Data rules

- Deleting a note is soft (`deletedAt`) — recoverable via undo; relationships and
  anchors survive.
- Tags deduplicate by normalized key (NFKC + whitespace collapse + Locale.ROOT
  lowercase); deleting a tag never deletes notes.
- The FTS index is repository-maintained (single writer) and refreshes on every
  text/tag mutation.

## 7. Verified status

Logic and persistence are covered by JVM tests (56 UI-logic tests in `feature:research`,
9 repository integration tests, 12 export tests). On-device UI behavior is UNVERIFIED
(no hardware attached) — see `docs/testing/phase-3-test-results.md`.