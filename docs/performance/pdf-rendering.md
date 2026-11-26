# Lexpira / Tomevo — PDF Rendering & Caching Performance Report

**Date:** 2026-11-26
**Environment:** Host JVM (JDK 21, macOS arm64, Robolectric 4.17 SDK 34); **Physical Galaxy Tab S10 Ultra hardware measurements: `UNVERIFIED`**.

---

## 1. Architecture & Cache Layer Separation (Phase 10)

Prior to Phase 10, `PdfThumbnailGenerator` persisted cover thumbnails under unversioned `<docId>.webp` without a disk size ceiling, and `AndroidxPdfSession` repeated Binder IPC (`getPageContent`, `getSelectionBounds`) on consecutive page-text and hover lookups.

Phase 10 separates caches cleanly by access layer and document revision:

| Cache Layer | Implementation | Policy / Ceiling | Revision Isolation |
|---|---|---|---|
| **Thumbnails (Memory)** | `PdfThumbnailGenerator.memoryCache` | Bounded `LruCache` (`12 MiB`) | Keyed by `(docId, contentHashPrefix, pageIndex, widthPx)`; `evictStaleRevisions()` purges superseded revisions |
| **Thumbnails (Disk)** | `PdfThumbnailGenerator` | `<cacheDir>/thumbnails/<docId>_<hash>.webp` & `<docId>_<hash>/p<idx>_w<w>.webp`; **64 MiB LRU-by-mtime disk cap** (`pruneDiskCacheIfNeeded`) | Cover & page thumbnails versioned by revision hash; `PdfEditViewModel.saveWorkingRevision()` immediately evicts stale revisions |
| **Visible Page Tiles** | `androidx.pdf.view.PdfView` (Sandboxed PDFium process) | Managed natively by `PdfView` viewport visibility; zero app-side full-res bitmap retention for off-screen pages | `AndroidxPdfEngine.open` isolates each revision session |
| **Page Text** | `RevisionScopedPdfCaches.pageTextCache` | Bounded `LruCache` (`512K chars` ≈ `1 MiB` UTF-16; max `128K chars` per page) | Keyed by `(docId, revisionKey, pageIndex)`; evicted on `onRevisionChanged()` & `session.close()` |
| **Text Geometry Blocks** | `RevisionScopedPdfCaches.pageTextBlocksCache` | Bounded `LruCache` (`16` pages max) | Same revision key & eviction contract |
| **Hover Word Geometry** | `RevisionScopedPdfCaches.hoverWordCache` | Bounded `LruCache` (`256` entries, 2 pt quantized grid, negative-hit caching) | Same revision key & eviction contract |
| **Annotation Overlay Layout** | `RevisionScopedPdfCaches.annotationOverlayCache` | Bounded `LruCache` (`32` pages max, signature-keyed) | Same revision key & eviction contract |
| **OCR Cache** | Room `ocr_page_cache` | Persisted per `(documentId, revisionId, pageIndex)` | `invalidateOcrCacheExceptRevision()` on `saveWorkingRevision()` |

---

## 2. Measured Large-PDF Stress & Throughput Metrics (JVM, 5 Repetitions Each)

Executed via `./gradlew :core:pdf:testDebugUnitTest --tests "com.lexpira.core.pdf.LargePdfStressAndCacheBenchmarkTest"`:

| Scenario | Payload Size | P50 | P90 | P95 | Result |
|---|---:|---:|---:|---:|---|
| `PdfCatalogParser.parse` — 5-page PDF | `1 KB` | `0.48 ms` | `15.22 ms` | `15.22 ms` | PASS (JIT warmup in iter 1) |
| `PdfCatalogParser.parse` — 50-page PDF | `10 KB` | `1.64 ms` | `2.32 ms` | `2.32 ms` | PASS |
| `PdfCatalogParser.parse` — 200-page PDF | `24 KB` | `1.87 ms` | `2.57 ms` | `2.57 ms` | PASS |
| `PdfCatalogParser.parse` — 500-page PDF | `54 KB` | `3.40 ms` | `10.07 ms` | `10.07 ms` | PASS |
| `PdfCatalogParser.parse` — 1,000-page PDF | `103 KB` | `15.00 ms` | `17.87 ms` | `17.87 ms` | PASS |
| `LayoutAwareChunker` — 500-page 2-column book (`1,000` chunks) | 500 pages | `23.11 ms` | `62.31 ms` | `62.31 ms` | PASS |
| `RevisionScopedPdfCaches` — 1,000-page sweep memory cap check | 1,000 pages | `< 16` block pages, `<= 256` hover entries, `< 300` text pages retained | — | — | PASS |

---

## 3. On-Device Metrics Pending Physical Hardware

First document open, first page visible, rapid 120 Hz pinch-zoom, and PDFium tile frame timing (`FrameTimingMetric`) are instrumented via `:benchmark:StartupAndReaderBenchmark` and require a connected Galaxy Tab S10 Ultra to record live `timeToInitialDisplayMs` / `frameDurationCpuMs` values (**currently `UNVERIFIED`**).
