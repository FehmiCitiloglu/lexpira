# PDF Editing Performance Measurements (Phase 7 / Master Prompt §33)

Date: 2026-11-24

## 1. Measurement Environment & Honesty Disclosure

- **Measured Host:** macOS JVM + Robolectric SDK 34 (`PdfEditMutationAndRevisionTest`, `PdfAnnotationInteropAndObjectsTest`, `PdfFormAndOcrLayerTest`), JDK bundled with Android Studio JBR.
- **Physical Tablet Hardware (Samsung Galaxy Tab S10 Ultra):** **NOT CONNECTED (`adb devices` returned 0 devices).** All Android hardware metrics (UI 120Hz frame timing, ART native heap, page thumbnail bitmap generation, hardware ML Kit OCR throughput, and S Pen latency) are reported strictly as **UNVERIFIED**—zero numbers are fabricated.

## 2. Measured JVM / Robolectric Operation Timings

Captured directly from `PdfEditMutationAndRevisionTest` (`50-page realistic PDF performance benchmark captures real JVM operation timings`) on a 50-page multi-page PDF fixture:

| Operation (50-Page PDF, JVM / Robolectric) | Measured Duration | Notes |
|---|---|---|
| Open editing session (`openSession` — security inspect + page count + `baseline.pdf`/`working.pdf` copy + Room v11 insert) | **36 ms** | Includes SHA-256 fingerprint & `PdfBoxSignatureInspector` |
| Rotate 3 pages (`RotatePage` on pages 0, 10, 25 -> staged write + validate) | **24 ms** | Non-destructive working copy write |
| Move page (`MovePage` page 49 → 0 -> staged write + validate) | **12 ms** | Full page-tree reorder + `DocumentPageIdentity` update |
| Export copy + structural validation (`exportCopyToFile` + `PdfStructuralValidator`) | **20 ms** | Includes sibling `.tmp` staging, `%PDF-`/`%%EOF`, `PdfCatalogParser`, and PDFBox reload |
| Independent cross-parser verification (`Apache PDFBox 3.0.8` `Loader.loadPDF` + `PDFTextStripper`) | **21 ms** | Post-warm font cache; cold font-cache initialization on macOS host took ~1.6 s once per JVM |
| Split 50 pages into 2 × 25-page PDFs (`SplitStrategy.EveryNPages(25)` + validate both parts) | **21 ms** | Independent validation of both output files |

### Additional Test-Suite Measured Wall-Clock Timings (Single-Document Fixtures)

| Suite / Scenario | Measured Wall-Clock |
|---|---|
| Multi-document Merge (4 sources, mixed A4/Landscape, AcroForm collisions, signature inspection -> 5-page merged PDF + verify) | **54 ms** |
| Interrupted Session Recovery (open + mutate + new engine restart + recover + undo + discard) | **51 ms** |
| Bidirectional Annotation Export (9 subtypes + Editable Ink + Flattened Ink + `/AP` + `/IRT` + independent PDFBox 3.0.8 verify) | **27 ms** |
| AcroForm Inspect + Fill + Refresh Appearances + Flatten + XFA/JS Detection + Independent Verify | **373 ms** (includes Robolectric sandbox overhead) |
| Searchable OCR Text Layer (90°-rotated Turkish scan + mixed digital/scanned + batch coordinator + correction + independent verify) | **134–1972 ms** (varies by cold/warm PDFBox TTF loading) |

## 3. Memory & Scalability Safeguards Implemented

- **Bounded PDFBox Scratch Memory:** `PdfBoxBootstrap.loadDocument(...)` always uses `MemoryUsageSetting.setupMixed(16 MiB)` backed by `cacheDir/pdfbox-scratch`, keeping heap bounded on large documents.
- **File Size Guardrail:** `MAX_PDF_BYTES = 256 MiB` prevents OOM crashes on malformed or oversized inputs.
- **Lazy Bounded Page Organizer Thumbnails:** `PageOrganizerScreen` caches thumbnails lazily with bounded eviction rather than eagerly rasterizing all pages.
- **Single-Page Sequential Batch OCR:** `PdfDocumentOcrCoordinator` renders and recycles one page bitmap at a time (`finally { if (!bitmap.isRecycled) bitmap.recycle() }`).
- **Zero Native `.so` Overhead:** `:core:pdf-edit` adds 0 bytes of native ELF binaries (0 native heap regression, 100% 16 KiB aligned).

## 4. Physical Device Metrics (UNVERIFIED)

| Metric (Galaxy Tab S10 Ultra) | Status |
|---|---|
| 120Hz `HoverButtonScroll` continuous frame timing | **UNVERIFIED** (no physical device connected) |
| Page Organizer lazy thumbnail generation & drag-reorder smoothness | **UNVERIFIED** (no physical device connected) |
| On-device ML Kit OCR throughput (pages/min) & thermal behavior | **UNVERIFIED** (no physical device connected) |
| Large 200+ page PDF save/export duration & ART heap profile | **UNVERIFIED** (no physical device connected) |
