# Research & RAG Performance Characteristics

## Architectural Performance Budgets & Safeguards

1. **Zero Main-Thread Blocking:**
   - All PDF extraction, layout chunking, FTS4 indexing (`PdfFullTextSearchService`), embedding batching (`DefaultEmbeddingEngine`), vector cosine scans (`RoomExactVectorIndex`), hybrid retrieval (`HybridRetrievalEngine`), and related-note TF-IDF scoring (`RelatedNotesEngine`) execute exclusively on `Dispatchers.IO` or WorkManager background threads.
2. **Bounded Indexing & Battery Awareness:**
   - `PdfFullTextIndexWorker` runs with `Constraints(requiresBatteryNotLow = true)`, supports pause/resume, skips unchanged documents whose `revisionId` matches `pdf_index_status`, and reuses cached Phase 7 `ocr_page_cache` entries instead of re-running OCR.
   - `DefaultEmbeddingEngine` batches at most 16 chunks per API call, checks `currentCoroutineContext().ensureActive()` between batches, and skips already-embedded `(chunkId, contentHash)` pairs on resume.
3. **Bounded Prompt & Memory Footprints:**
   - `LayoutAwareChunker` targets `1100` chars (`max 1500` chars, `120` chars overlap) per chunk.
   - `AcademicCitationEngine` bounds conversation history to `800` estimated tokens and caps retrieved passages per request (`topK = 8`).
   - `DocumentComparisonEngine.summarizeDocumentHierarchically()` groups sections into bounded batches (`MAX_SECTIONS_TO_SUMMARIZE = 6`, up to 3 chunks/section) rather than concatenating full PDFs.
   - `VisionAcademicService` and `ReaderAiV2ViewModel.encodeWithinLimit()` strictly cap image payloads at `<= 1 MiB` (`1,048,576` bytes).
   - `RoomExactVectorIndex` stores compact Float32 LE BLOBs (`4 * D` bytes; e.g., `1536` dims = `6 KiB` per chunk -> ~`6 MiB` for `1,000` chunks).
4. **Native Footprint & 16 KiB Alignment:**
   - Pure-Kotlin vector math + SQLite FTS4 adds **zero** native `.so` binaries. `tools/release/check_release.sh` confirmed `14 64-bit native libraries checked; 0 failures` on both smoke APK and release AAB.

## Hardware Benchmark Status

- **JVM / Robolectric Verification:** Full 913-test suite completes cleanly; 12-query bilingual RAG evaluation harness executes in-memory in < 200 ms on host JVM.
- **Physical Tablet Benchmarks (Galaxy Tab S10 Ultra):** **UNVERIFIED** (no physical device connected during this run; live TTFT, battery drain over 100-PDF indexing, and real-device scrolling frame pacing require on-device testing when hardware is attached).
