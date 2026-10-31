# Lexpira — PHASE_3_COMPLETION

Date: 2026-10-28. Status: **implemented, building, 297 automated tests green; all
hardware/device behavior UNVERIFIED** (no Android device attached — same constraint
as Phases 1–2; nothing below claims otherwise).

## 1. Delivered functionality

**Unified annotation core (`core:annotation`, new)**
- Unified model for TEXT_HIGHLIGHT / TEXT_UNDERLINE / TEXT_STRIKETHROUGH /
  TEXT_COMMENT / PARAGRAPH_COMMENT / MARGIN_NOTE / RESEARCH_REFERENCE with typed
  versioned payloads (unknown payloads degrade safely). Phase 2 ink stays in
  `ink_strokes` as the editable source of truth and is exposed as a read-only INK
  projection — no duplicated rows, no flattened strokes.
- **Semantic text anchoring** (`anchor/`): anchors combine revision, offsets, exact
  quote + SHA-256, normalized fingerprint, 64-char prefix/suffix context and
  per-line PDF-point quadrilaterals; multi-page selections are ordered per-page
  anchors under one annotation. Deterministic resolver with the documented ladder
  (exact range → context → geometry → proximity) and statuses
  RESOLVED_EXACT / RESOLVED_CONTEXTUAL / AMBIGUOUS / GEOMETRY_ONLY / ORPHANED —
  ambiguous quotes are NEVER silently reattached. Re-anchoring is transactional with
  anchor history (`anchor_history`).
- **Undo/redo**: 9 reversible command types over the annotation layer (bounded
  history, redo cleared on divergent edit, soft-delete restores annotations with
  anchors/relations intact, comment delete undo reactivates).

**Reader integration (`feature:reader`, `feature:annotate`)**
- Engine text selection captured as a semantic anchor (per-line quads from
  `TextSelection.bounds`, offsets located in engine page text with quote-only
  fallback).
- Contextual toolbar (5 highlight semantics, Add comment, Copy, Tag, More:
  Underline/Strikethrough/Create research note/Explain with EVREN) positioned near
  the selection, never covering it.
- Text-aware highlights render per-line quads (multiline never collapsed to one
  rectangle) in a dedicated layer ABOVE the PDF bitmap and BELOW ink — reading
  themes never recolor stored annotation colors; deterministic overlap precedence
  with combined-opacity cap 0.75; dark-mode display lift is display-only.
- Comment composer + thread card (replies, edit, soft-delete with tombstones, copy
  quote, navigate to source); interactive comment markers consume a gesture ONLY on
  marker hit so pen strokes can never lose their UP event.
- Academic margin notes panel driven by a real flow layout algorithm (anchor-sorted,
  non-overlapping, gap compression, overflow reporting, virtualization).
- EVREN: explanation flow is explicit-action-only (Phase 1 consent behavior kept);
  new "Save as research note" stores AI content labeled AI-generated with provider
  provenance. Local annotations never depend on EVREN.

**Research workspace (`feature:research`, new)**
- Cross-document notebook: debounced FTS4 search with highlighted snippets, filters
  (document/type/tag/collection/note type/date), 4 sort orders, grouping, unanswered
  questions section, note detail with immutable quote + citation + jump-to-source.
- Note editor: safe markdown-lite (no WebView/HTML), explicit save state + 1 s
  autosave (process-death safe), bounded undo/redo (Ctrl+Z/Y), tags, categories
  (user-editable without migrations), note types, source-context header.
- Tags (normalized dedup), collections (membership references, no data copies),
  typed relationships with ownership-cycle rules and dangling detection.

**Persistence (`core:database` v3)** — annotations, text_anchors, anchor_history,
comment_threads, comments, tags, annotation_tags, collections, collection_items,
annotation_relations, note_categories, research_fts (FTS4). Real `Migration(2→3)`;
v1→v3 and v2→v3 verified by tests seeding exact old schemas through Room schema
validation; ink and Phase 1 data intact.

**Export (`core:annotation/export` + `core:pdf`)**
- Markdown research export: deterministic, minimal escaping, grouped notes with
  sources, tags, nested comment threads, collections, relationships.
- JSON backup: versioned envelope, size-capped, unknown-key tolerant, future-version
  rejecting, referential-integrity validation (comment cycles/orphans, membership
  integrity, dangling relations counted) with `RestoreReport`; no paths/credentials
  in the format (tested). One on-disk format app-wide (research UI binds to the core
  services through a mapping adapter).
- PDF export: TEXT_HIGHLIGHT → standard `HighlightAnnotation` (exact per-line quads,
  stored colors); underline/strikeout = documented THIN-STRIP approximations, OPT-IN
  (otherwise skipped and counted); ink unchanged from Phase 2; source never
  overwritten.
- Citations: `[Document title, p. N]` + quote + note; `CitationStyle` extension point
  ready; explicitly NOT APA/MLA/Chicago compliant.

## 2. Build & tests (2026-10-28)

- `./gradlew assembleDebug testDebugUnitTest` → **BUILD SUCCESSFUL** (18 modules;
  APK at `app/build/outputs/apk/debug/app-debug.apk`).
- **297 unit tests, 0 failures** — core:annotation 97, core:ink 51,
  feature:research 56, core:ai:provider-evren 23, core:ai:domain 17, core:input 15,
  core:database 12, core:pdf 12, core:document 9, core:security 5. Details:
  `docs/testing/phase-3-test-results.md`.
- Database migration tests seed exact v1/v2 schemas and open them through Room's
  schema validation (data intact, ink editable, FTS functional post-migration).

## 3. Definition of Done (spec §26 mapping)

| Criterion | Status |
|---|---|
| Select text in a real PDF | ✅ implemented via engine selection — **device UNVERIFIED** |
| Highlight actual selected text | ✅ implemented (per-line quads) — device UNVERIFIED |
| Highlights persistently anchored | ✅ semantic anchors + persistence + migration tested |
| Paragraph comment created | ✅ implemented |
| Comments survive restart | ✅ persistence tested (Room), restart check UNVERIFIED |
| Multiple comments per passage | ✅ supported |
| Edit/delete comments | ✅ implemented + tested (soft delete + undo) |
| Margin notes usable | ✅ implemented with real layout algorithm |
| Notes have source references | ✅ SourceReference + citation |
| Notebook aggregates across documents | ✅ implemented + tested |
| Notes searchable | ✅ FTS4 + sanitizer + tests |
| Tags and categories work | ✅ implemented + tested |
| Navigate note → original passage | ✅ `reader/{docId}?page=N` navigation |
| Relationships between annotation types | ✅ relation repository + validation tested |
| Phase 2 handwriting still works | ✅ code path untouched — **device UNVERIFIED** |
| S Pen hover functional | ✅ untouched — device UNVERIFIED |
| Finger scrolling works | ✅ untouched — device UNVERIFIED |
| No accidental ink in Read mode | ✅ state machine untouched + tested |
| Note editing consumes no drawing events | ✅ standard text fields only — device UNVERIFIED |
| Reading themes functional | ✅ engine untouched; overlays outside tint layer |
| Highlights aligned at zoom | ✅ engine-mapping-based by construction — device UNVERIFIED |
| PDFs not corrupted | ✅ source-never-overwritten guards + tests |
| Export capabilities accurately documented | ✅ this report + `docs/research/pdf-annotation-compatibility.md` |
| Project builds / tests pass | ✅ 297/297 |
| Migrations tested | ✅ v1→v3, v2→v3 |
| Phase 1/2 intact | ✅ all prior suites green |
| Limitations documented | ✅ §5–§8 below |
| Hardware results truthful | ✅ all device items marked UNVERIFIED |

## 4. Architecture decisions

- Render-layer separation: PDF bitmap → highlight canvas → ink → interactive markers
  → UI. Marker input consumes only on hit (pen-safety invariant).
- Ink not migrated: read-only INK projection instead (no duplication, no re-edit
  risk). Legacy `document_anchors` table kept untouched for compatibility.
- Anchors store PDF page points only (never screen coordinates); engine mapping is
  authoritative for conversions (single conversion at input time).
- FTS index maintained by repositories (single writer) instead of SQLite triggers —
  migrations stay declarative and testable.
- One backup format app-wide via an adapter (research UI ↔ core DTOs).
- Docs: `docs/architecture/{annotation-system,document-anchors,research-notebook,
  annotation-relationships,comment-threading,annotation-export}.md`,
  `docs/ux/research-workspace.md`, `docs/research/{phase-3-readiness,
  pdf-annotation-compatibility}.md`.

## 5. PDF engine limitations (verified via javap, not assumptions)

- Only `HighlightAnnotation` and `StampAnnotation` exist (package
  `androidx.pdf.annotation.content`; the parallel `annotation.models` classes are
  Kotlin-internal and unusable). NO Text/FreeText/Ink annotation models, no reply
  model → **comment threads cannot round-trip into PDF files** (Markdown/JSON only).
- Underline/strikeout have no PDF model → opt-in thin-strip highlight approximations.
- No public API yields pressure-preserving editable PDF Ink annotations (Phase 2
  finding, unchanged).
- Whether `PdfView` renders PDF-native annotations from files is unverified.

## 6. Export compatibility

- Markdown/JSON: round-trip tested on JVM (determinism, integrity rules, caps).
- PDF text marks: mapping unit-tested; engine write path requires the sandboxed PDF
  process (device only). **Third-party reader interop is UNVERIFIED** — no file is
  claimed interoperable without those checks.

## 7. Performance findings

`docs/testing/annotation-performance.md`: complexity bounds and optimizations are
recorded (page-scoped queries, FTS matching in SQLite, virtualized margin cards,
debounced search, bounded histories). **No benchmark numbers are published** — the
device benchmark plan is documented and awaits hardware.

## 8. Security findings

- No new permissions; annotations/notes live in app-private storage only.
- Exports contain no credentials/paths/URIs (DTO shape + test asserting no
  apiKey/password/token/secret fields).
- Import caps size before parsing, tolerates unknown keys, rejects future versions,
  validates referential integrity before any restore.
- AI content is labeled and provenance-tracked; PDF content is sent to EVREN only
  through the existing explicit-consent flow.

## 9. Known issues / honest gaps

1. All device behavior UNVERIFIED (see §3) — the largest open risk.
2. UI instrumentation tests (spec §25 UI list) are NOT written; UI logic is covered
   by 56 pure-JVM tests instead. Compose instrumentation needs a device/emulator.
3. Cross-page anchor matching assumes continuation segments start near the top of
   following pages (how continuous PDF text flows); exotic layouts may fall back to
   AMBIGUOUS/ORPHANED — user repair flow exists.
4. Marker-tap vs pen-draw interplay follows Compose dispatch semantics and is
   code-reviewed + logic-gated but not hardware-verified.
5. Note editor markdown preview recognizes `#`/`##`/`- `/`1. `/`> ` only (documented).
6. `feature:research` backup restores run through the core integrity validator;
   a full UI-level restore of every entity class is exercised at the JSON layer
   (round-trip tests) but not end-to-end on device.

## 10. Deferred scope (deliberate, per spec)

- Vocabulary/flashcards/dictionary (Phase 4+ by spec ordering).
- Citation styles APA/MLA/Chicago (interface reserved).
- Graph visualization of relationships; multiuser/social features.
- Partial-stroke eraser (still Phase 2 deferral).
- PDF comment-thread export (engine cannot represent it — not faked).

## 11. Recommended Phase 4 priorities

1. **Hardware validation session** (persistence of the whole flow on the Tab S10
   Ultra: selection → highlight/comment/margin → notebook → jump-back; S Pen with
   marker layer; export files in 2+ third-party readers) — before any new feature.
2. Compose UI instrumentation for the §25 UI flow list (needs emulator/device).
3. Then the roadmap's Phase 4 dictionary/vocabulary work, which reuses the anchor
   machinery (`DocumentTextAnchor` already carries semantic hooks) for vocabulary
   cards.
4. Performance benchmark run per `docs/testing/annotation-performance.md` §2.

## 12. Device testing status (truthful)

No Android device/emulator attached at any point during Phase 3 (`adb devices`
empty). Every functional claim above is backed by JVM tests or code-path evidence;
every hardware claim is marked UNVERIFIED. Nothing else is asserted.