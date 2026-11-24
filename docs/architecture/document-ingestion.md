# Layout-Aware Document Ingestion & Offline Full-Text Search

## Ingestion Pipeline

Implemented in `:core:pdf` (`core/pdf/src/main/java/com/lexpira/core/pdf/rag/`):
- **`LayoutAwareChunker`:**
  - Detects two-column academic page layouts around the horizontal midline (`0.42..0.58 * pageWidth`) and reorders `PageTextBlock`s into true left-column-then-right-column reading order while preserving full-width headers/titles/footers.
  - Tracks hierarchical section paths (`headingPathJson`, e.g., `["1. Introduction", "1.2 Methodology"]`).
  - Identifies tables (`Table N`), figure captions (`Fig. N` / `Figure N`), footnotes, equations, and references.
  - Emits bounded chunks (`target = 1100 chars`, `max = 1500 chars`, controlled intra-section overlap `120 chars`) pinned to `documentRevisionId`, `stablePageIdsJson`, `primaryPageIndex`, character offsets, and serialized `PageRect` geometry quads.
  - Excludes private FSRS review history by default.
- **`PdfFullTextSearchService`:**
  - 100% local and offline — never contacts any AI provider.
  - Extracts embedded PDF text via `DocumentEngine` and reuses cached Phase 7 `ocr_page_cache` text on scanned pages without triggering redundant OCR.
  - Populates `pdf_page_fts` (FTS4), `research_chunks`, `research_chunks_fts` (FTS4), and `pdf_index_status`.
  - Supports English and Turkish Unicode prefix/phrase queries with safe FTS4 escaping and snippet highlight ranges.
- **Background Indexing (`PdfFullTextIndexWorker` & `PdfFullTextIndexScheduler`):**
  - Resumable, pauseable WorkManager worker using `@EntryPoint` DI (`EntryPointAccessors.fromApplication`), constrained by `requiresBatteryNotLow = true`.
  - Surfaced in Library ("PDF İçeriğinde Ara" tab + Pause/Resume/Index All controls) and Research Notebook ("PDF İçeriğinde Ara" tab).
- **Lifecycle Hygiene:**
  - `DefaultDocumentRepository.delete()` purges `pdf_page_fts`, `pdf_index_status`, `research_chunks`, and `research_chunks_fts` for deleted documents.
  - `DefaultPdfEditEngine.commitWorkingRevision()` marks `pdf_index_status = STALE` so modified PDFs are cleanly re-indexed against their new `documentRevisionId` and `stablePageId` map.
