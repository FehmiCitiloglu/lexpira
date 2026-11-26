# Lexpira / Tomevo — Memory Management & Bounded Resource Analysis

**Date:** 2026-11-26
**Scope:** Static audit + JVM bounded-cache stress tests (`LargePdfStressAndCacheBenchmarkTest`, `SPenCriticalPathBenchmarkTest`, `LearningPerformanceBenchmarkTest`).
**Physical Android Studio Memory Profiler / Perfetto Heap Dump:** **`UNVERIFIED`** (no physical device connected).

---

## 1. Bounded Memory & Disk Ceilings Across Subsystems

| Subsystem | Resource | Hard Cap / Eviction Strategy | Leak Prevention |
|---|---|---|---|
| **Thumbnails** | In-memory bitmaps | `LruCache` capped at **`12 MiB`** (`PdfThumbnailGenerator.MAX_MEMORY_KB`) | `evictForDocument()`, `evictStaleRevisions()`, `clearMemoryCache()` |
| **Thumbnails** | On-disk WebP files | **`64 MiB`** LRU-by-mtime disk cap (`pruneDiskCacheIfNeeded`) | Auto-pruned every 24 writes + evicted on document delete / revision commit |
| **PDF Text & Geometry** | `RevisionScopedPdfCaches` | `512K chars` text (~1 MiB), `16` text-block pages, `256` hover word entries, `32` overlay snapshots | Strictly revision-keyed; `AndroidxPdfSession.close()` evicts session entries immediately |
| **PDF Catalog Parser** | `PdfCatalogParser` | `8 MiB` max FlateDecode output, `48 MiB` non-seekable URI fallback, `4,096` max outline/name-tree nodes | Seekable `FileChannel` / `RandomAccessFile` avoids loading whole PDF into RAM |
| **Split Workspace Tabs** | `WorkspacePolicy.MAX_OPEN_TABS` | Max **`5`** concurrent open document tabs | Evicts oldest inactive tab & pops its `NavHostController` back stack |
| **Vision Attachments** | `AiImageAttachment` | Max **`1 MiB`** compressed image payload | Validated prior to encoding/transmission; preview bitmaps recycled/scoped |
| **Ink Strokes** | `StrokeCodec` binary v1 | `2,000` strokes (80,000 samples) = **`2.28 MiB`** serialized | Per-page loading & `CompletedStrokesView` reuse |
| **Vector Index** | `RoomExactVectorIndex` | Pure-Kotlin Float32 LE BLOBs in SQLite; zero native `.so` heap | Queried by active `EmbeddingProfile` scope; deleted via FK cascade on doc delete |
| **Shared PDF Cache** | `PdfShareService` | Share copies auto-expire after 24 hours on subsequent share actions | Isolated in `cacheDir/shared_pdfs` via `FileProvider` |

---

## 2. Stress Verification Results (JVM)

- **1,000-Page Cache Sweep (`LargePdfStressAndCacheBenchmarkTest`):** Populating all 1,000 pages kept `blockEntries <= 16`, `hoverEntries <= 256`, and evicted older page text cleanly within the `512K char` ceiling.
- **2,000-Stroke Page (`SPenCriticalPathBenchmarkTest`):** Binary serialization stays compact (`2,283 KB` for 80,000 stylus points) with sub-4 ms partial-erase sweeps.
- **PDFium Native Allocations:** AndroidX PDF runs PDFium in a sandboxed service process (`SandboxedPdfLoader`), isolating native page rendering heap from the main UI process and cleaning up on `AndroidxPdfSession.close()`.
