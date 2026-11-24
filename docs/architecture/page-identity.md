# Stable Page Identity & Anchor Remapping (Phase 7 / Master Prompt §10)

Date: 2026-11-24

## 1. The Page-Index Fragility Problem

PDF page numbers (`0, 1, 2, ...`) are positional indices, not identities. Without stable identity tracking, inserting a cover page, rotating a figure, reordering chapters, or deleting an appendix silently shifts or destroys every highlight, S Pen ink drawing, bookmark, vocabulary capture, and FSRS-6 study card anchored to subsequent pages.

## 2. `DocumentPageIdentity` Data Model

Room v11 introduces `document_page_identities`:

```text
documentId        : String   (FK -> documents.documentId)
revisionId        : String   (FK -> document_revisions.revisionId)
stablePageId      : String   (UUID / deterministic initial pg-<docId>-<idx>)
currentPageIndex  : Int      (0-based index in this revision, or -1 if deleted)
sourcePageId      : String?  (populated on duplicate/import provenance)
sourceDocumentId  : String?  (populated on cross-document page import)
pageFingerprint   : String
rotationDegrees   : Int      (0 | 90 | 180 | 270)
deleted           : Boolean
```

## 3. Page Lifecycle Transitions

| Operation | `stablePageId` Behavior |
|---|---|
| **Initial Import / v10→v11 Backfill** | Assigns deterministic `pg-<docId>-<idx>` for `0 until pageCount`. |
| **Reorder (`MovePage`)** | Preserves every `stablePageId`; updates `currentPageIndex` deterministically. |
| **Rotate (`RotatePage`)** | Preserves `stablePageId` and `currentPageIndex`; updates `rotationDegrees`. |
| **Duplicate (`DuplicatePage`)** | Original page retains its `stablePageId`; duplicate receives a brand-new `stablePageId` with `sourcePageId = original.stablePageId`. |
| **Add Blank / Insert Image Page** | New page receives a fresh `stablePageId`; trailing pages shift `currentPageIndex` without changing `stablePageId`. |
| **Import Pages from Another PDF** | Imported pages receive fresh `stablePageId`s recording `sourceDocumentId` and `sourcePageId`. Lexpira sidecar notes from the external document are **not** silently copied. |
| **Delete (`DeletePage`)** | Marks `deleted = true`, `currentPageIndex = -1`. |

## 4. Transactional Remapping & Non-Destructive Deletion (`AnchorRemapper`)

When a working revision commits (`saveWorkingRevision`), `AnchorRemapper.computeRemapPlan(oldIds, newIds)` derives:
- `oldToNewIndex: Map<Int, Int>`
- `deletedOldIndices: Set<Int>`
- `duplicatedOldToNewIndices: Map<Int, List<Int>>`
- `rotatedNewIndices: Map<Int, Int>`

`AnchorRemapper.remapDocumentData(...)` runs inside a single Room `database.withTransaction`:

| Lexpira Data Table | Page Reordered / Shifted | Page Deleted | SQL Safety Rule |
|---|---|---|---|
| **`annotations` + `text_anchors`** | Updates `startPageIndex`, `endPageIndex`, `documentRevision`, and remaps `"pageIndex"` inside `pageGeometryJson`. | **NEVER deleted.** Verbatim `selectedText`, `prefixText`, `suffixText`, title, and comments stay intact; anchor is marked `startPageIndex = -1, endPageIndex = -1` and an `ORPHANED_PAGE_DELETED` entry is appended to `anchor_history` for user-guided recovery/reattachment. | Uses `@Update` (`updateAnnotation`)—never `INSERT OR REPLACE`—so SQLite `ON DELETE CASCADE` on `text_anchors` & `comment_threads` is NEVER triggered! |
| **`ink_strokes`** | Moves `pageIndex` + `documentRevision` to the new page index. | Preserved with `pageIndex = -1` (never silently destroyed). | `upsertAll` (no child cascade). |
| **`vocabulary_captures`** | Updates `pageIndex` + `documentRevision` via `UPDATE`. | **NEVER deleted.** `sourceSentence` preserved verbatim; `pageIndex = -1`. | Explicit SQL `UPDATE`. |
| **`learning_notes` + `study_cards` + `card_scheduling_states`** | Updates `pageIndex` + `documentRevision` via `@Upsert`. | **NEVER deleted.** FSRS-6 stability, difficulty, review history, and cards remain 100% intact; `pageIndex = -1`. | `@Upsert` (no `DELETE` -> zero cascade on `study_cards` / `card_scheduling_states`). |
| **`incremental_reading_items`** | Updates `pageIndex`. | Preserved with `pageIndex = -1`. | `@Upsert`. |
| **`imported_pdf_annotations`** | Updates `pageIndex` via `UPDATE`. | Flagged `pageIndex = -1`. | Explicit SQL `UPDATE`. |
| **`document_bookmarks`** | Updates `pageIndex`. | Removed for deleted pages (reported beforehand in `analyzeDeletionImpact`). | Explicit delete only on bookmarks. |
| **`reading_positions`** | Remapped to new index or clamped within `0 until newPageCount`. | Clamped safely to valid page bounds. | Upsert. |

Before any `DeletePage` executes in `PageOrganizerScreen`, `analyzeDeletionImpact(documentId, pageIndices)` counts affected highlights, ink strokes, bookmarks, vocabulary captures, and FSRS learning notes so the user sees an explicit warning before confirming.
