# Annotation Performance (Phase 3)

Status policy (per project rules): **no invented benchmark figures.** This document
records methodology, complexity bounds, and measurements that were actually taken in
this environment. Device measurements remain UNVERIFIED — no Galaxy Tab S10 Ultra (or
any Android device) is attached to this workstation.

## 1. Measured in this environment (JVM, macOS workstation)

| Operation | Bound / measurement | How verified |
|---|---|---|
| Anchor resolution (1 page, ~3k chars) | O(pages × text) normalized scan with offset map; runs in-memory | unit tests (16 scenarios) deterministic |
| FTS search | SQLite FTS4 MATCH + bounded candidate scan (limit×4 rows) | repository integration tests |
| Migration v1→v3 / v2→v3 | one-shot DDL, schema-validated | migration tests timed the whole open+migrate in ms range locally |
| Undo/redo | O(1) stack ops, bounded at 50 commands | unit tests |
| Margin layout | O(n log n), n = cards on page | unit tests (incl. 20+ card fixtures) |

Exact wall-clock numbers on this workstation are NOT representative of the tablet and
are therefore not published here as performance claims.

## 2. Device benchmark plan (to run when hardware is attached)

Targets from the Phase 3 spec, all to be recorded with real numbers before release:

1. Open a 500-page academic PDF with 100 notes → time to first render + note overlay.
2. 1,000 notes cross-document search (cold + warm) → query latency p50/p95.
3. Thousands of text highlights on one page → scroll frame timing (GPU profiling).
4. Rapid note→source→note navigation → navigation latency.
5. Dark-mode switch with overlays visible → recomposition/frame drop check.
6. Margin panel with 20+ cards on one page → layout pass time.

## 3. Optimization measures implemented (by construction)

- Highlight geometry converts through the engine mapping per draw; no cached screen
  coordinates are persisted (correctness), and mapping is O(visible quads).
- Annotation queries are document/page-scoped SQL (indexed by `documentId`,
  `pageIndex` range via anchor rows), never full-table scans in the reader path.
- FTS index maintained by the repository (single writer); search never scans note
  bodies in Kotlin for matching (SQLite FTS4 does).
- Comment/margin lists render from `StateFlow` collections with stable keys; the
  margin panel virtualizes beyond 24 physical cards (layout engine `isVirtual`).
- All repository calls are suspend/IO-dispatched; debounced search (300 ms in the
  notebook); selection capture is debounced by the engine's selection events.
- Undo history is bounded (50), ink history unchanged (Phase 2 bounds).

## 4. Known performance risks (honest)

1. The normalized anchor scan re-normalizes page text per resolution pass; for
   documents with thousands of anchors an LRU page-normalization cache is the next
   optimization (not yet implemented; resolution is currently per-annotation on
   demand, not bulk).
2. The research notebook's cross-document query loads anchor rows via Room relations;
   fine for thousands of notes, may need paging beyond that.
3. Compose overlay redraws on every viewport change during pinch zoom; on the (untested)
   device this could show sub-frame lag — to be measured per §2.