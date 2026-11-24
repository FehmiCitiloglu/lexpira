# Phase 8 (Master Prompt Phase 7) Readiness Audit

Date: 2026-11-24
Scope: Repository readiness for Multi-Provider AI 2.0, Hybrid RAG, Source-Grounded Academic Research Assistant, Multilingual OCR, and Cross-PDF Search.

---

## 1. Baseline Build & Test Health
- **Active Gradle modules:** 25 (`:app`, `:core:{common,designsystem,database,document,pdf,pdf-edit,input,ink,annotation,dictionary,learning,security}`, `:core:ai:{api,domain,provider-evren,provider-openai}`, `:feature:{library,reader,settings,ai-settings,annotate,research,dictionary,learning}`).
- **Baseline release gate (Phase 7 / `docs/PHASE_6_COMPLETION.md`):** 883 JVM/Robolectric unit tests + 5 Python release-tool tests passing, 0 Lint errors, 239 release runtime dependencies with 0 unresolved POM licenses and 0 copyleft flags, 14/14 64-bit native `.so` libraries aligned to 16 KiB pages.
- **Pre-Phase-8 AI suite check:** `./gradlew :core:ai:api:testDebugUnitTest :core:ai:domain:testDebugUnitTest :core:ai:provider-evren:testDebugUnitTest :core:ai:provider-openai:testDebugUnitTest :feature:ai-settings:testDebugUnitTest` passed (`BUILD SUCCESSFUL`).

---

## 2. Subsystem Readiness Summary

| Subsystem | Current State (Room `v11`) | Readiness | Required Phase 8 Extension |
|---|---|---|---|
| **Multi-Provider AI** (`:core:ai:*`) | `NoAiProvider` default, built-in `EvrenProvider`, dynamic `OpenAiCompatibleProvider` (`OPENAI_COMPATIBLE` & `ANTHROPIC_MESSAGES` protocols), Keystore-encrypted `CredentialStore`. | Partial | Composable capability interfaces (`TextGenerationProvider`, `EmbeddingProvider`, `RerankingProvider`, `VisionProvider`, `StructuredOutputProvider`, `StreamingProvider`), `ProviderDefinition`/`ProviderConnection`, native Gemini & Ollama/LM Studio adapters, OpenAI Responses/Embeddings, SSE streaming, multimodal `AiImageAttachment` (≤1 MB), per-task routing & privacy-aware fallback policy. |
| **Database** (`:core:database`) | Room `v11` (50 tables, `exportSchema = true`, `1.json..11.json`, `Migration10To11Test` verified). | Ready | `MIGRATION_11_12` adding 12 tables (`pdf_page_fts`, `pdf_index_status`, `ai_provider_connections`, `ai_task_routes`, `research_chunks`, `research_chunks_fts`, `embedding_profiles`, `chunk_embeddings`, `note_embeddings`, `research_concepts`, `concept_occurrences`, `ai_usage_metrics`), `version = 12`, `12.json`, and `Migration11To12Test` (`v11→v12` + `v1→v12`). |
| **PDF & Revisions** (`:core:pdf`, `:core:pdf-edit`) | `AndroidxPdfEngine` (`1.0.0-beta01`), `renderRegionBitmap`, `DocumentRevisionEntity`, `DocumentPageIdentityEntity` (`stablePageId`), `AnchorRemapper`, `ocr_page_cache`, `AcademicOcrReadingOrder`. | Ready | Wire `PdfView.setOcrProvider(...)` via `ConsentGatedPdfOcrProvider`; add `PdfFullTextIndexWorker` (using `@EntryPoint` pattern from `StudyReminderWorker`); hook `DefaultPdfEditEngine.commitWorkingRevision` and `DefaultDocumentRepository.delete` for FTS/chunk invalidation and cleanup. |
| **Annotations & Research** (`:core:annotation`, `:feature:research`) | `AnchorResolver`, `ResearchIndexer`, `research_fts` (standalone FTS4), `AnnotationPayload.ResearchNote` (already has `isAiGenerated` & `aiProvenance`), `KnowledgeGraphScreen`, `SynthesisMatrixScreen`. | Ready | Add `RelatedNotesEngine` (offline BM25/TF-IDF + optional dense), PDF content search tab, `ResearchConcept`/`ConceptOccurrence` UI, `DocumentComparisonEngine`, and citation-backed preview-before-save note synthesis. |
| **Reader & Split Workspace** (`:feature:reader`) | `ReaderWorkspaceScreen` with `WorkspacePane` split panes (`30%..70%`), `DocumentInspectorDrawer`, `ExplanationCard`, `RegionOcrSheet`, `SearchMatchOverlay`, `LocalSummaryService`. | Ready | Add non-occluding `AskPdfPanel` (side pane on tablets), `VisionConsentDialog` + `VisionAcademicService`, `SocraticReadingService` using `document_metadata.domainHint`, `LocalSummaryService` `checkFeatureStatus()` + download progress bar, and revision/stable-page verified citation jump + highlight. |
| **Dictionary & OCR** (`:core:dictionary`) | `MlKitLanguageTools` (Latin-only OCR, translate, language ID), `LocalSummaryService` (AICore GenAI Summarization), `PackCapability` (hardcoded EN/TR enum), broken orphan `app/src/main/assets/dictionary/oewn-en-2025.json`. | Needs Cleanup | Add optional non-Latin OCR script selection (with honest availability reporting & zero unaligned `.so` risk), generalize `PackCapability`/`PackValidator` for all `SupportedLanguages`, and remove broken/orphaned `oewn-en-2025.json`. |
| **Security & Privacy** (`:core:security`, `:app`) | `AndroidKeystoreCipher` (AES-256-GCM), `SafeLogger` redaction, `allowBackup="false"`, `network_security_config.xml` (cleartext restricted to loopback). | Ready | Enforce strict host/redirect/header isolation across connections, add explicit LAN opt-in diagnostics (`localhost` vs LAN IP warning on tablets), enforce prompt-injection boundaries (data-not-instructions, citation ID allowlisting, Markdown/URL sanitization, JSON schema validation). |

---

## 3. Confirmed Pre-Existing Defects To Fix In Phase 8
1. **`OpenAiCompatibleHttpClient`**: Sends blank `"system": ""` messages, ignores `request.temperature`, performs blocking `.execute()` without coroutine cancellation, and lacks bounded retry/backoff for 429/503/network failures.
2. **`OpenAiModelDiscovery`**: Dead `403` fallback check because `mapHttpError` maps HTTP 403 to `AppError.Authentication`, not `AppError.Http`.
3. **`EvrenHttpClient` & `EvrenProvider`**: Case-sensitive header lookups break on HTTP/2 lowercase headers; `EvrenUsage.toUsageRecord()` leaves `modelId = ""`; creates two `EvrenHttpClient` instances; claims `STREAMING` without implementing SSE streaming.
4. **`AiSettingsViewModel`**: `validateConnection()` triggers duplicate `GET /models` requests (inside `health()` and again immediately after); `CapabilityEvidence.CONFIRMED_BY_TEST` is never persisted after `testChatCompletion()`; deleting an active custom provider falls back to `EVREN` instead of `NoAi.PROVIDER_ID` (`"disabled"`).
5. **`ContextualTranslationService`**: Error copy hardcodes `"Configure EVREN in AI settings."`.
6. **`LocalSummaryService` & `ReaderViewModel`**: `SummaryUi.Preview` does not pre-check `checkFeatureStatus()`, and `DownloadCallback` progress callbacks are ignored (`= Unit`).
7. **`oewn-en-2025.json`**: Broken orphaned asset with no `.db` file, invalid schema keys (`id`/`version`), and invalid `en -> en` language pair.
8. **`PackCapability` & `PackValidator`**: Hardcoded EN/TR enum values and hardcoded `EN_*`/`TR_*` derivation ignoring actual `meta.source_language` and `meta.target_language`.
9. **`ReaderWorkspaceScreen.openOrFocusTab`**: Ignores `targetPage` when switching to an already-open tab, which must be fixed for cross-document citation jumps.
