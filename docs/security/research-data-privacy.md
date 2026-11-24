# Research Data Privacy & Consent Controls

## Local-First Privacy Invariants

1. **Disabled by Default (`NoAiProvider`):** Fresh installs default to `AiPreferences.PROVIDER_DISABLED` (`"disabled"`). All PDF reading, ink, annotations, Research Notebook, offline FTS4 PDF search, offline TF-IDF related notes, and local heuristic concept extraction function 100% offline with zero network access.
2. **No Silent Cloud Uploads:** Local indexing (`PdfFullTextSearchService` / `PdfFullTextIndexWorker`) writes exclusively to local Room tables (`pdf_page_fts`, `research_chunks`, `research_chunks_fts`). Full PDFs are never uploaded silently.
3. **Explicit Remote Consent Gates:**
   - **Ask PDF & Socratic Reading:** Displays provider, model, and scope preview before sending retrieved passages when `rememberConsent == false` and provider is remote.
   - **BYOK Vision (`VisionConsentDialog`):** Mandatory visible preview of the exact cropped `Bitmap` + byte count (`<= 1 MiB`) before every vision request (`explicitConsent = true` required in `VisionAcademicService`).
   - **Remote Bulk Embeddings:** Blocked unless `AiPreferences.allowRemoteBulkEmbedding == true` OR the user explicitly approves the remote embedding confirmation dialog.
   - **Document Comparison & Hierarchical Summaries:** Explicit consent dialog detailing selected documents and bounded passage scope.
4. **Private Learning History Exclusion:** `learning_notes` and `review_events` (FSRS study history) are excluded from default RAG chunk ingestion.
5. **Cloud Isolation & Fallback Policies:** `cloudProcessingEnabled = false` or `fallbackPolicy = LOCAL_ONLY` blocks all cloud providers while keeping local Ollama/LM Studio operational.
6. **Deletion Hygiene:** Deleting a document (`DefaultDocumentRepository.delete`) purges all associated FTS4 rows, `research_chunks`, `chunk_embeddings`, and `pdf_index_status`.
