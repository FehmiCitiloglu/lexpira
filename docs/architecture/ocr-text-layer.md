# Document OCR & Real Searchable PDF Text Layer (Phase 7 / Master Prompt §§21–22)

Date: 2026-11-24

## 1. Architecture Overview

Lexpira turns scanned academic PDFs into genuinely searchable and selectable PDFs **entirely on-device** without altering the scanned page imagery:

1. **Bounded Batch OCR (`PdfDocumentOcrCoordinator`):**
   - Processes selected pages or all pages sequentially, rendering and recycling **one page bitmap at a time** so tablet RAM never spikes on multi-hundred-page scans.
   - Delegates recognition to Lexpira's existing offline on-device `LanguageTools.recognize(...)` (ML Kit Text Recognition).
   - Exposes live `StateFlow<BatchOcrProgress>` (`running`, `completedPages`, `totalPages`, `currentPageIndex`, `failedPages`, `cancelled`) and honors Kotlin coroutine `CancellationException` cleanly between and inside pages.
   - Persists results in Room v11 `ocr_page_cache`, scoped by `(documentId, revisionId, pageIndex)` and linked to `stablePageId`.

2. **Two-Column Academic Reading Order (`AcademicOcrReadingOrder`):**
   - Inspects recognized word bounding boxes against a central vertical gutter (`midX ± 3%` of page width).
   - Classifies a page as `TWO_COLUMN` when both columns have `>= 3` distinct vertically overlapping lines and `< 30%` of words cross the center gutter.
   - Orders text cleanly as: **Full-Width Top Banner/Title → Left Column (top-to-bottom) → Mid-Page Spanning Captions → Right Column (top-to-bottom) → Full-Width Footer**.
   - Single-column pages fall back deterministically to `SINGLE_COLUMN` line grouping.

3. **User OCR Correction (`saveUserCorrection`):**
   - Users can review and correct OCR typos in `DocumentOcrSheet`.
   - Corrections update `ocr_page_cache` (`userCorrected = true`) **without modifying the scanned image** and **without silently rewriting or remapping existing saved vocabulary captures or FSRS notes**.
   - If the corrected word count matches existing word boxes, each word box updates in place; otherwise stale bounding boxes are cleared honestly and the corrected text is emitted cleanly on export.

4. **Real Invisible Selectable Text Layer (`PdfBoxOcrLayerWriter`):**
   - Appends a PDF content stream (`PDPageContentStream.AppendMode.APPEND`) with `RenderingMode.NEITHER` (ISO-32000 operator `3 Tr` — invisible but selectable and searchable by all compliant PDF readers).
   - Maps each word's visual bounding box into rotated PDF user space via `PdfCoordinateTransform` (explicitly handling `/Rotate ∈ {0, 90, 180, 270}` using affine rotation matrices `Matrix.getRotateInstance(...)`) and scales horizontal text width (`setHorizontalScaling`) to align selection bounds accurately over the scanned glyphs.
   - Embeds a subset Unicode TrueType font (`PDType0Font`) via `PdfBoxBootstrap.resolveFont(...)` so Turkish and Latin-Extended diacritics (`çğıİöşüÇĞÖŞÜ`) extract accurately via independent text extractors (`PDFTextStripper`).
   - **Mixed Digital + Scanned Protection:** Before writing a page, checks existing embedded text (`PDFTextStripper` alphanumeric character count `>= 24`). Pages with an existing digital text layer are **skipped automatically** (`pagesSkippedExistingText++`) unless `forceEvenIfEmbeddedTextExists = true`, preventing duplicate overlapping text layers.

5. **Independent Verification Gate:**
   - `exportSearchablePdf(...)` validates the generated file with `PdfValidationService` (confirming searchable sample tokens actually extract from the written PDF).
   - Unit tests (`PdfFormAndOcrLayerTest`) additionally verify scanned 90°-rotated Turkish PDFs and mixed digital+scanned PDFs using completely independent **Apache PDFBox 3.0.8** (`org.apache.pdfbox.Loader` + `PDFTextStripper`), confirming both accurate text extraction and `100%` preserved scanned image XObjects.
