# Lexpira / Tomevo — Battery, Thermal & Background Work Audit

**Date:** 2026-11-26
**Physical Battery Historian / Thermal State Measurement:** **`UNVERIFIED`** (no physical device connected; no fabricated power numbers).

---

## 1. Background Work Inventory & Safeguards

| Background Job / Workload | Mechanism | Battery & Thermal Controls Verified in Code |
|---|---|---|
| **Cross-PDF Full-Text & Chunk Indexing** | `PdfFullTextIndexWorker` (`WorkManager`) | `Constraints(requiresBatteryNotLow = true)`, bounded batch (`MAX_DOCS_PER_RUN = 10`), `MAX_ATTEMPTS = 2`, explicit `pauseIndexing()` / `resumeIndexing()`, checks `isStopped || service.isPaused()` between every document, indexes only `PENDING`/`STALE` documents (never re-indexes unchanged PDFs on every app open). |
| **BYOS Periodic Sync** | `ByosSyncWorker` (`WorkManager`) | Default **OFF** (`byosSyncEnabled = false`); user-configurable interval (`1h / 6h / 12h / 24h`); `requiresBatteryNotLow = true`; optional `byosWifiOnly = true` (`NetworkType.UNMETERED`) for HTTPS WebDAV; delta-only append-only JSONL. |
| **Study Review Reminders** | `StudyReminderWorker` (`WorkManager`) | Default **OFF**; respects configured quiet hours and notification opt-in; zero persistent wake locks or foreground polling. |
| **PDF Thumbnail Generation** | `PdfThumbnailGenerator` (`Dispatchers.IO`) | Concurrency capped via `Semaphore(permits = 2)` for page thumbs and `Semaphore(permits = 1)` for cover opens so background thumbnail decoding never starves the live reader; cached on disk across launches. |
| **Document Batch OCR & Bulk Embeddings** | Explicit user-triggered coroutines (`PdfDocumentOcrCoordinator`, `DefaultEmbeddingEngine`) | Strictly user-initiated (never runs silently at startup); cancellable mid-batch (`batchOcrJob?.cancel()`); resumable from cached pages/chunks (`ocr_page_cache`, `chunk_embeddings`). |
| **Hover Scrolling & Reading Ruler Animation** | `withFrameNanos` / `ValueAnimator` | Runs ONLY while actively held/scrolling; immediately cancelled on `ACTION_HOVER_EXIT`, `ACTION_DOWN`, handle release, or mode transition — zero idle frame loops. |

---

## 2. Wake Lock & Polling Audit

- Zero `WAKE_LOCK` permissions in `AndroidManifest.xml` (neither direct nor required).
- Zero continuous background polling loops or busy-wait threads in any module.
- Reading session persistence flushes cleanly on `Lifecycle.Event.ON_STOP` rather than running background timers.
