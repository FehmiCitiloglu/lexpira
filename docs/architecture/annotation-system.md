# Lexpira — Annotation System Architecture (Phase 3)

Status: implemented (see `docs/PHASE_3_COMPLETION.md` for verification status of each
part). This document describes the design and its guarantees.

## 1. Layering

```
feature:reader        reader integration (selection capture, layers, toolbar, sheets)
feature:annotate      ink (Phase 2) + text-annotation UI (Phase 3)
feature:research      research notebook, note editor, tags/collections, export UI
core:annotation       domain model, anchors, resolver, geometry, history, export
core:database         Room v3: annotations, text_anchors, comments, tags, FTS
core:pdf              PDF engine seam (rendering, ink bridge, ink PDF export)
core:ink              ink engine (UNCHANGED; source of truth for editable ink)
```

Hard rules enforced by the module graph:

- The PDF engine never owns research notes; everything goes through domain models and
  repository interfaces (`core:annotation/repository/Repositories.kt`).
- The ink system never owns comment threads. Ink strokes stay in `ink_strokes`
  (Phase 2 schema) and are exposed to the annotation world as a read-only `INK`
  projection — no migration, no duplicated rows, strokes remain editable.
- Render layers are strictly separated (order bottom→top):
  1. PDF bitmap layer (reading-appearance transform lives here),
  2. `HighlightCanvas` (text marks — outside the tinted layer, so themes never
     destructively recolor stored annotation colors),
  3. ink overlay (Phase 2; handwriting draws over highlights),
  4. `CommentMarkerLayer` (interactive indicators; consumes input ONLY on marker hit),
  5. Compose UI (toolbars, sheets, panels).

## 2. Unified annotation model

`AnnotationType`: INK (read-only projection), TEXT_HIGHLIGHT, TEXT_UNDERLINE,
TEXT_STRIKETHROUGH, TEXT_COMMENT, PARAGRAPH_COMMENT, MARGIN_NOTE, RESEARCH_REFERENCE.
Future types (SHAPE, IMAGE, VOCABULARY_REFERENCE, AI_EXPLANATION) are reserved and
deliberately unimplemented.

`Annotation` carries: stable `AnnotationId`, `documentId`, `documentRevision`, type,
ordered `anchors: List<DocumentTextAnchor>`, author, color, opacity, title, content,
a **typed versioned payload** (`AnnotationPayload` sealed: TextMark / MarginNote /
ResearchNote / None — kotlinx-serialization, unknown payloads degrade to `None`
instead of crashing), timestamps, soft-delete timestamp, `annotationVersion`.

Multiple comments per passage = multiple `Annotation` rows sharing similar anchors;
comment bodies live in `CommentThread`/`Comment` rows attached to one annotation.

## 3. Persistence (Room v3)

New tables (all additive; see `core/database/.../Migrations.kt`):
`annotations`, `text_anchors`, `anchor_history`, `comment_threads`, `comments`,
`tags`, `annotation_tags`, `collections`, `collection_items`, `annotation_relations`,
`note_categories`, `research_fts` (FTS4).

- Anchors are stored per-page-segment with JSON-encoded page-point geometry —
  **never screen coordinates**.
- Migration 2→3 is a real migration validated by tests that seed exact v1 and v2
  schemas and open them through Room's schema validation
  (`core/database/src/test/.../AnnotationMigrationTest.kt`).
- The FTS index is maintained by the repository layer (single writer, no triggers) so
  migrations stay declarative and testable.

## 4. Commands and undo

`core:annotation/history` defines reversible commands (CreateAnnotation,
ChangeHighlightColor, DeleteAnnotation, CreateComment, EditComment, DeleteComment,
MoveOrReanchorNote, AttachTag, DetachTag) and a bounded `AnnotationHistoryManager`
(redo cleared on divergent edit — same convention as the Phase 2 ink history).
Only successfully executed commands enter history. Deletion is soft and undo restores
the annotation with anchors/relations intact; deleting a note never touches ink.

## 5. Text marks and precedence

Highlights/underlines/strikethroughs render per-line quads from anchor geometry
(multiline selections are NEVER collapsed into one rectangle). Overlap precedence is
deterministic (later-created on top; combined overlay opacity capped at 0.75) and
documented in `core:annotation/geometry/HighlightRegionBuilder`. Dark reading themes
get a contrast-preserving display lift; the **stored** semantic color is never
rewritten, and exports use stored colors only.

## 6. Interaction rules (S Pen safety)

- Read mode: no ink possible (Phase 2 state machine untouched); text selection opens
  the contextual toolbar; hover dictionary still works.
- The contextual toolbar appears after a valid selection and includes only
  implemented actions: 5 highlight semantics, Add comment, Copy, Tag, More
  (Underline, Strikethrough, Create research note, Explain with EVREN).
- The interactive marker layer consumes a gesture only when the DOWN lands on a
  marker; every other gesture falls through to the ink layer untouched (pen strokes
  can never lose their UP event).
- Margin notes panel is a standard scrolling column; it never intercepts drawing.

## 7. EVREN privacy

The explanation flow remains explicit-action-only with consent preview (Phase 1
behavior). Phase 3 adds exactly one AI workflow: "Save as research note" on an
already-produced explanation — user reviewable, labeled AI-generated, provenance
stored, attached to the actual selection. Local annotations never depend on EVREN.

## 8. Known limitations (honest)

1. AndroidX PDF 1.0.0-beta01 exposes no comment/FreeText/ink annotation model, so
   comment threads cannot round-trip into PDF files — Markdown/JSON export only
   (see `docs/research/pdf-annotation-compatibility.md`).
2. Highlight alignment is exact at any zoom because geometry converts through the
   engine's own mapping per draw; during an active pinch gesture the overlay updates
   on viewport-change events (sub-frame lag possible).
3. Anchor resolution runs when annotations are opened/inspected; page-rendered marks
   use stored geometry, which is exact for unchanged documents (the normal case).
4. Everything device-related is implemented and unit-tested at the logic level;
   hardware behavior on the Tab S10 Ultra remains UNVERIFIED (no device attached).