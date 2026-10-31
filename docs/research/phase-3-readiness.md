# Phase 3 Readiness — Repository & Prerequisite Audit

Date: 2026-10-28. Author: Hermes (orchestrator). This is a factual audit performed
before any Phase 3 code was written. Baseline verified first:

```
./gradlew assembleDebug testDebugUnitTest   → BUILD SUCCESSFUL (2026-10-28, all tasks up to date)
```

Phase 2 baseline test suite: 137 unit tests green (`docs/testing/phase-2-test-results.md`).

> Scope note: the roadmap (`docs/roadmap.md`) previously labelled Phase 3 as the
> dictionary/vocabulary phase. The Phase 3 master spec reassigns Phase 3 to academic
> annotations + research workspace, and moves vocabulary learning to Phase 4. This
> audit follows the master spec; the roadmap is updated accordingly.

## 1. Toolchain (from `gradle/libs.versions.toml`)

| Component | Version | Notes |
|---|---|---|
| Gradle / AGP | 9.8.1 / 9.4.1 | built-in Kotlin (no `kotlin-android` plugin) |
| Kotlin / KSP | 2.4.21 / 2.3.12 | |
| Compose BOM / Material3 | 2026.09.00 / 1.4.x | |
| Room | 2.8.5 | schema JSONs exported (v1.json, v2.json) |
| AndroidX PDF | 1.0.0-beta01 | pdf-core / pdf-viewer / pdf-document-service |
| Jetpack Ink | 1.0.0 | stable |
| minSdk / targetSdk / compileSdk | 28 / 36 / 37 | |

No new third-party dependencies are required for Phase 3 (Room FTS4 ships with the
platform SQLite; kotlinx-serialization is already present for JSON backup).

## 2. Existing components relevant to Phase 3

- `DocumentEngine` / `DocumentSession` / `TextSelectionProvider` / `PageGeometryMapper`
  (`core/document`) — the seam Phase 3 must use. `WordHit` already carries PDF page
  bounds + character offsets; `SearchHit` carries page + char range + context.
- `DocumentAnchor` (domain) + `document_anchors` table (Room v1) — **exists but is
  currently unused by any feature** (forward-compat groundwork from Phase 1). It is
  deliberately **not sufficient** for Phase 3: single point + prefix/suffix, no
  quadrilaterals, no offsets, no revision fingerprint. Phase 3 adds a richer
  `DocumentTextAnchor` model and keeps this table untouched for compatibility.
- Ink system (`core:ink`) — strokes already carry `documentId`, `pageIndex`,
  `documentRevision`, PDF-space bounds. Phase 3 unifies ink as `AnnotationType.INK`
  **without migrating or flattening existing rows** (see §6).
- `AnnotationExportService` (`core/pdf`) — vector-path / appearance-stamp PDF export
  for ink with source-never-overwritten guard. Phase 3 extends this seam.
- Reading themes (`ReadingAppearance` + `LuminanceAwareThemeProcessor`) — six presets;
  Phase 3 must keep highlight/annotation overlays outside the tinted layer.

## 3. Verified PDF engine API surface (javap against published AARs, 2026-10-28)

Verified by extracting `classes.jar` from the resolved 1.0.0-beta01 AARs and running
`javap` (not from memory):

- `androidx.pdf.selection.model.TextSelection(CharSequence text, List<PdfRect> bounds)`
  — **the reader's text selection already provides the selected string AND per-line
  page-coordinate rects** (`PdfRect(pageNum, left, top, right, bottom)`). This is the
  primary source for multi-region text-aware highlight geometry. ✔
- `androidx.pdf.content.PdfPageTextContent(List<RectF>, String)` — per-page text runs
  with **multiple** bounds rects (line boxes). Usable for word/paragraph geometry and
  anchor verification. ✔
- `androidx.pdf.content.PageSelection` + `SelectionBoundary(index, point, rtl)` —
  selection bounds with character indexes (`getSelectionBounds(page, start, stop)`). ✔
- `PageMatchBounds(List<RectF>, textStartIndex)` — search-match geometry. ✔
- Editing (`@ExperimentalPdfApi`): `EditablePdfDocument.addPageObject/applyEdits/
  createWriteHandle`, `HighlightAnnotation(pageNum, List<RectF>, color)`,
  `StampAnnotation`, `PathPdfObject`, `ImagePdfObject`. ✔
- **No** `TextAnnotation`/`FreeText`/`InkAnnotation`/reply models exist in
  1.0.0-beta01 (`javap` confirms only Highlight/Stamp + page objects). PDF export of
  comment threads is therefore **not possible** without fabricating unsupported
  structures; comments export via Markdown/JSON only. Documented as a hard limitation.
- Unknown/unverified (documented, not claimed): whether `PdfView` renders PDF-native
  annotations that already exist in a file; behavior of `HighlightAnnotation` in
  third-party readers; selection menu item interplay with custom items.

## 4. Coordinate & geometry findings

- All stored ink and anchor geometry is in **PDF page points, origin top-left**
  (`PdfViewInkBridge` converts once at input time via the engine's own mapping).
  Phase 3 reuses exactly this convention for highlight/margin geometry. Screen
  coordinates are never persisted.
- `PageGeometryMapper` handles zoom/scroll/density via `ViewportTransform`; the
  engine's `PdfView.viewToPdfPoint/pdfToViewPoint` is authoritative in the reader.
- Page rotation: `PdfPoint`/`PdfRect` from the engine are already in the engine's
  normalized page space; per-page `pageSizePoints` is stable. Rotation handling is
  delegated to the engine mapping (same as ink) — a documented limitation for
  externally-rotated pages is that we trust engine semantics.

## 5. Gaps that Phase 3 must fill (integration risks)

1. **No text-anchor model with quadrilaterals/fingerprints** — must be built and
   tested in pure Kotlin (`core:annotation/anchor`). Highest-risk correctness area.
2. **No annotation schema** — Room v2 → v3 migration adds annotations, anchors,
   comment threads, tags, collections, relations, research FTS index. Must be a real
   migration with schema tests (v1→v3, v2→v3) using the exported JSON baselines.
3. **Selection UX**: `PdfView`'s native selection menu exists (Phase 1 hooks a menu
   item preparer for "Explain"). The Phase 3 contextual toolbar must coexist with the
   native selection handles and must not steal ink gestures (Read/Annotate state
   machine owns input).
4. **Multi-column / hyphenation**: engine `pageText` joins text runs with spaces;
   offsets stored in anchors are relative to that engine-derived page text. If a
   future engine version changes tokenization, resolution degrades to quote/context
   matching — the resolver must handle this (by design).
5. **Overlapping highlights**: no engine support for per-word geometry beyond run
   bounds; precedence rules must be defined in our render layer (documented).
6. **Performance**: FTS4 sync must be repository-driven (single writer) — no triggers,
   to keep migration testable.

## 6. Backward compatibility decisions

- Existing `ink_strokes` rows stay as-is; the unified `annotations` table gains
  `INK`-typed rows only for **new** metadata needs? **Decision: NO duplication.** Ink
  strokes remain the source of truth for ink; the unified annotation model exposes a
  read-only `INK` projection built from `ink_strokes` rows (stable `strokeId` as
  annotation id). No data migration, no flattened bitmaps, strokes stay editable.
- `document_anchors` (v1) untouched; new `text_anchors` table carries Phase 3 anchors.
  `DocumentAnchorDao` stays for compatibility.

## 7. Test infrastructure

- JVM unit tests (JUnit4 + Robolectric 4.17 + Turbine) are the established pattern;
  Room in-memory + schema-validation migration tests exist (`InkPersistenceAndMigrationTest`
  seeds an exact v1 schema). Phase 3 reuses this recipe for v3.
- No instrumentation/emulator/device is attached; PDF export and UI behavior will be
  validated as far as JVM tests allow and reported honestly.

## 8. Risks register

| Risk | Mitigation |
|---|---|
| Anchor resolution wrong on re-open | deterministic resolver + status taxonomy + exhaustive tests |
| Migration corrupts ink data | schema-test both paths, transactional writes |
| New UI breaks S Pen flows | input state machine untouched; new tools go through `InkToolStateMachine` gating |
| PDF export misrepresents data | export only what public APIs support; per-type loss table |
| FTS mismatch on migration | FTS4 table created in migration + Room validation test |
| Scope explosion | vertical slices with tests; hard cut lines recorded in PHASE_3_COMPLETION.md |