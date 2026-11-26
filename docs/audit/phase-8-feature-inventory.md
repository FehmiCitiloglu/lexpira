# Lexpira / Tomevo — Phase 1–9 Feature Inventory & Audit

**Audit Date:** 2026-11-26
**Baseline Commit / Version:** `0.5.0-beta4` (`versionCode = 8`, `com.tomevo.app`, Room Schema `v13`, 26 Gradle modules including `:benchmark`)
**Target Primary Device:** Samsung Galaxy Tab S10 Ultra (14.6", S Pen, DeX)
**Hardware Device Connected During Audit:** **No** (all physical S Pen / DeX / AICore hardware items remain explicitly `UNVERIFIED`).

> Status vocabulary per Phase 8 Master Prompt §2: `WORKING_AND_VERIFIED`, `WORKING_WITH_LIMITATIONS`, `PARTIALLY_IMPLEMENTED`, `BROKEN`, `NOT_IMPLEMENTED`, `UNVERIFIED`.

---

## 1. PDF Foundation & Navigation

| Feature | Implementation Location | Current Status | Tests | Known Defects | Device Validation | Dependencies | Release Criticality | Recommended Action |
|---|---|---|---|---|---|---|---|---|
| Document import (SAF single/multi, `ACTION_VIEW`, `ACTION_SEND`, SHA-256 dedup) | `core/document/DefaultDocumentRepository.kt`, `app/MainActivity.kt`, `app/IntentRouteValidator.kt` | `WORKING_AND_VERIFIED` | `DocumentRepositoryTest`, `IntentRouteValidatorTest` | None (intent allowlist & app-private `file://` block added in Phase 10) | `UNVERIFIED` on S10 Ultra | Room `v13`, Android SAF | **P0** | Validate Sharesheet import from Samsung My Files on tablet |
| PDF rendering & viewport persistence | `core/pdf/AndroidxPdfEngine.kt`, `core/pdf/PdfReaderView.kt` | `WORKING_WITH_LIMITATIONS` | `PdfReaderViewLifecycleTest`, `LargePdfStressAndCacheBenchmarkTest` | `androidx.pdf` is `1.0.0-beta01` (`@ExperimentalPdfApi`); native rotation uses `RotatedPageInspectDialog` | `UNVERIFIED` on S10 Ultra | `androidx.pdf:*:1.0.0-beta01` | **P0** | Verify rapid scroll/zoom on 200–500p PDFs on tablet |
| Page navigation (TOC, heuristic TOC, bookmarks, thumbnails, scrubber, GoTo, internal/external links, history stack) | `core/pdf/PdfCatalogParser.kt`, `HeuristicTocExtractor.kt`, `PdfThumbnailGenerator.kt`, `feature/reader/DocumentInspectorDrawer.kt`, `NavigationHistoryStack.kt` | `WORKING_AND_VERIFIED` | `PdfCatalogParserTest`, `NavigationHistoryStackTest`, `LargePdfStressAndCacheBenchmarkTest` | Thumbnail covers now revision-keyed + 64 MiB disk cap enforced in Phase 10 | `UNVERIFIED` on S10 Ultra | Pure Kotlin parser, Room `v7+` | **P1** | Visual check in 2-page spread & portrait tablet layouts |
| Text selection & in-document search + highlights | `core/pdf/SelectionRangeResolver.kt`, `feature/reader/ReaderViewModel.kt`, `SearchMatchOverlay.kt` | `WORKING_AND_VERIFIED` | `ReaderInteractionRegressionTest`, `ReaderShortcutsTest` | None | `UNVERIFIED` on S10 Ultra | `androidx.pdf` | **P1** | Smoke test drag-selection across 2-column academic PDFs |
| Reading appearances (Original, Ivory, Sepia, Ice Blue, Sage Green, Slate Dark, OLED Dark, Hue-Preserve Dark, Peek Original, Reading Ruler) | `core/document/ReadingAppearance.kt`, `core/pdf/LuminanceAwareThemeProcessor.kt`, `PdfReaderView.kt` | `WORKING_AND_VERIFIED` | `LuminanceAwareThemeProcessorTest` | None (`ID_SAGE_GREEN` fixed in Phase 2) | `UNVERIFIED` on S10 Ultra | Android `ColorMatrix` hardware layer | **P1** | Inspect color diagrams in Hue-Preserve Dark mode on OLED display |
| Offline Read-Aloud TTS + MediaSession | `feature/reader/ReadAloudController.kt`, `ReadAloudMediaBridge.kt`, `core/common/text/PdfTextCleaner.kt` | `WORKING_WITH_LIMITATIONS` | `ReadAloudControllerTest` | Depends on installed offline system TTS voices (EN/TR) | `UNVERIFIED` on S10 Ultra | Android `TextToSpeech` | **P2** | Verify lock-screen MediaSession controls on Samsung One UI |
| Revision-scoped PDF cache separation | `core/pdf/RevisionScopedPdfCaches.kt`, `PdfThumbnailGenerator.kt` | `WORKING_AND_VERIFIED` | `LargePdfStressAndCacheBenchmarkTest` | Added in Phase 10; evicts obsolete revisions on commit | `UNVERIFIED` on S10 Ultra | Android `LruCache` | **P1** | Monitor memory profiler on 500p PDF after page reorder |

---

## 2. S Pen & Stylus Subsystem

| Feature | Implementation Location | Current Status | Tests | Known Defects | Device Validation | Dependencies | Release Criticality | Recommended Action |
|---|---|---|---|---|---|---|---|---|
| Low-latency ink authoring, brushes, pressure/tilt, palm rejection, undo/redo | `core/ink/InkOverlayView.kt`, `CompletedStrokesView.kt`, `InkToolStateMachine.kt`, `StrokeCodec.kt` | `WORKING_AND_VERIFIED` (JVM) / `UNVERIFIED` (hardware) | `InkPipelineEnhancementsTest`, `LassoBugFixesTest`, `SPenCriticalPathBenchmarkTest` | Pen-to-pixel latency cannot be measured without tablet hardware | `UNVERIFIED` on S10 Ultra | `androidx.ink:*:1.0.0`, `input-motionprediction:1.0.0` | **P0** | Execute full human writing checklist in `docs/testing/spen-device-test-plan.md` |
| Hold-to-Snap shapes, straight-line highlighter, partial eraser, extended virtual margin, cross-page lasso clipboard | `core/ink/ShapeSnapRecognizer.kt`, `PartialStrokeEraser.kt`, `ExtendedMarginGeometry.kt`, `InkClipboard.kt` | `WORKING_AND_VERIFIED` | `ShapeSnapRecognizerTest`, `PartialStrokeEraserTest`, `ExtendedMarginGeometryTest`, `InkClipboardTest` | None | `UNVERIFIED` on S10 Ultra | Pure Kotlin geometry | **P1** | Validate 400ms hold threshold ergonomics with physical S Pen |
| Hover side-button scrolling (`ZONE_TAP_HOLD` / `HOVER_DRAG_PAN`) & strict Pen/Read mode isolation | `core/input/HoverButtonScrollController.kt`, `SPenButtonRouter.kt`, `ReadingRulerEdgeScrollController.kt` | `WORKING_AND_VERIFIED` | `HoverButtonScrollTest`, `ReadingRulerEdgeScrollTest`, `Phase5StylusInputTest` | One UI "Open Air command with pen button" may intercept mid-air button press unless disabled (documented tip in Settings) | `UNVERIFIED` on S10 Ultra | Standard EMR/USI `MotionEvent` | **P1** | Verify Air Command interaction on Galaxy Tab S10 Ultra |
| Samsung S Pen Air Actions (all 8 gestures: click, double-click, swipe up/down/left/right, circle CW/CCW) | `app/res/xml/spen_remote_actions.xml`, `core/input/SpenAirActionBridge.kt`, `feature/reader/ReaderScreen.kt` | `WORKING_AND_VERIFIED` (JVM) / `UNVERIFIED` (BLE hardware) | `Phase5StylusInputTest` | Default-off per Samsung policy until user toggles in One UI Settings (or `enable_key` granted by Samsung) | `UNVERIFIED` on S10 Ultra | Manifest `REMOTE_ACTION` XML v1.2 + `KeyEvent` | **P1** | Confirm One UI no longer shows "action not supported" toast on S10 Ultra |

---

## 3. Academic Annotation & Research Workspace 2.0

| Feature | Implementation Location | Current Status | Tests | Known Defects | Device Validation | Dependencies | Release Criticality | Recommended Action |
|---|---|---|---|---|---|---|---|---|
| Highlights, overlaps, custom underline/strikeout, paragraph comments, margin notes, quick tags | `core/annotation/`, `feature/annotate/TextAnnotationLayers.kt`, `MarginNotesPanel.kt` | `WORKING_AND_VERIFIED` | 121 tests in `:core:annotation`, 19 in `:feature:annotate` | None | `UNVERIFIED` on S10 Ultra | Room, FTS4 | **P0** | Spot-check margin note virtual alignment at 150% zoom |
| Document anchors, orphan detection, re-anchoring & page-edit remapping | `core/annotation/anchor/`, `core/pdf-edit/AnchorRemapper.kt` | `WORKING_AND_VERIFIED` | `AnchorRemapperTest`, `AnchorResolverTest` | None | `UNVERIFIED` on S10 Ultra | Room `v11+` | **P0** | Verify orphan re-anchor flow after page deletion on tablet |
| Research Notebook, standalone synthesis notes, figure excerpts, Synthesis Matrix, Knowledge Graph, wiki-links/backlinks, academic templates, offline Markdown + LaTeX | `feature/research/ResearchNotebookScreen.kt`, `SynthesisMatrixScreen.kt`, `KnowledgeGraphScreen.kt`, `RichAcademicMarkdown.kt` | `WORKING_AND_VERIFIED` | 61 tests in `:feature:research` | Zero WebView; pure-Kotlin LaTeX covers academic math subset | `UNVERIFIED` on S10 Ultra | Pure Compose Canvas + Room | **P1** | Verify side-by-side PDF + live Note Editor in landscape & DeX |
| Bibliography (DOI/arXiv/ISBN offline extract, consented Crossref/arXiv/OpenAlex lookup, BibTeX/RIS, APA/IEEE/MLA/Chicago/Harvard/Vancouver/Obsidian) | `core/document/bibliography/`, `core/annotation/export/AcademicCitationStyles.kt` | `WORKING_AND_VERIFIED` | `IdentifierExtractorTest`, `RemoteMetadataResolverTest`, `BibTexRisCodecTest`, `AcademicCitationStylesTest` | None | External Zotero/Obsidian app verification pending | OkHttp, Kotlinx Serialization | **P1** | Import exported `.bib` / Markdown into Zotero & Obsidian |

---

## 4. Dictionary, Translation, OCR & Learning Studio (FSRS-6)

| Feature | Implementation Location | Current Status | Tests | Known Defects | Device Validation | Dependencies | Release Criticality | Recommended Action |
|---|---|---|---|---|---|---|---|---|
| Hover dictionary pipeline, offline packs, multi-sense lookup, optional consented web lookup | `core/input/HoverWordPipeline.kt`, `core/dictionary/`, `feature/dictionary/` | `WORKING_AND_VERIFIED` | 208 tests in `:core:dictionary`, `HoverPipelineBenchmarkTest` | Dictionary packs are user-imported (no bundled corpus) | `UNVERIFIED` on S10 Ultra | SQLite packs, optional ML Kit | **P1** | Test hover dwell & popup pinning with physical S Pen |
| On-device ML Kit OCR (multi-script), Translate, Language ID, GenAI Summarization | `core/dictionary/MlKitLanguageTools.kt`, `LocalSummaryService.kt`, `core/pdf/ConsentGatedPdfOcrProvider.kt` | `WORKING_WITH_LIMITATIONS` | `ConsentGatedPdfOcrProviderTest`, `RuntimeAiCapabilityProbeTest` | Default-off consent; AICore device-gated & English 401–12000 chars only | `UNVERIFIED` on S10 Ultra | Google ML Kit (Apache-2.0 / Google SDK terms) | **P1** | Verify `checkFeatureStatus()` & model download UX on tablet |
| FSRS-6 (v6.1.0), conceptual cards, multi-cloze, formula recall, S Pen Image Occlusion, on-device optimizer, incremental reading, `.apkg` | `core/learning/`, `feature/learning/` | `WORKING_AND_VERIFIED` | 53 tests in `:core:learning` (incl. `FsrsProductionHardeningTest`), 6 in `:feature:learning` | None (DST/timezone/replay verified against `py-fsrs` reference) | External Anki Desktop import pending | Pure Kotlin FSRS-6, Room `v10+` | **P0** | Import `.apkg` with Image Occlusion into Anki Desktop |

---

## 5. Advanced PDF Editing (`:core:pdf-edit`)

| Feature | Implementation Location | Current Status | Tests | Known Defects | Device Validation | Dependencies | Release Criticality | Recommended Action |
|---|---|---|---|---|---|---|---|---|
| Non-destructive revisions, crash recovery, safe staged Save As, Page Organizer (`PAGES` mode), Merge/Split | `core/pdf-edit/DefaultPdfEditEngine.kt`, `PdfBoxPageMutator.kt`, `feature/reader/PageOrganizerScreen.kt` | `WORKING_AND_VERIFIED` | 14 tests in `:core:pdf-edit`, `AccessibilityAndAiReportUiTest` | Direct native PDF text stream editing intentionally disabled (honest FreeText guidance; zero white-box masking) | `UNVERIFIED` on S10 Ultra | Apache-2.0 `pdfbox-android` (JPXFilter omitted for 16 KiB) | **P0** | Open exported PDFs in Adobe Acrobat / Foxit / Samsung Notes |
| Standard PDF Annotation codec, FreeText, Image/Shape insert, AcroForm editor, Batch OCR + Searchable PDF layer, Signature inspection | `core/pdf-edit/PdfBoxAnnotationCodec.kt`, `PdfBoxObjectEditor.kt`, `PdfBoxFormEditor.kt`, `PdfBoxOcrLayerWriter.kt`, `PdfBoxSignatureInspector.kt` | `WORKING_WITH_LIMITATIONS` | `:core:pdf-edit` unit tests (cross-verified with Apache PDFBox 3.0.8) | XFA dynamic forms & embedded PDF JS intentionally blocked with banner; secure redaction intentionally not offered | External Acrobat/Foxit verification pending | `pdfbox-android` | **P1** | Verify FreeText & AcroForm round-trip in Acrobat/Foxit |

---

## 6. Multi-Provider AI 2.0, Hybrid RAG & Backup/BYOS Sync

| Feature | Implementation Location | Current Status | Tests | Known Defects | Device Validation | Dependencies | Release Criticality | Recommended Action |
|---|---|---|---|---|---|---|---|---|
| Multi-provider AI adapters (EVREN, OpenAI Chat/Responses, Anthropic, Gemini Native, Ollama Native, LM Studio, custom HTTPS/LAN), task routing & fallback | `core/ai/api/`, `core/ai/domain/`, `core/ai/provider-evren/`, `core/ai/provider-openai/`, `feature/ai-settings/` | `WORKING_AND_VERIFIED` | 47 (`domain`), 35 (`evren`), 16 (`openai`), 8 (`ai-settings`) | LAN cleartext HTTP requires explicit user opt-in + device LAN reachability | Live LAN Ollama/LM Studio check pending | OkHttp 5, Keystore | **P0** | Test live Ollama LAN connection from Galaxy Tab S10 Ultra |
| Hybrid RAG (FTS4 + BM25 + Exact Float32 Vector Index + RRF + Reranker), Academic Citation Engine, Ask PDF, Socratic, Vision, Prompt-Injection Guard | `core/ai/domain/rag/`, `core/ai/domain/research/`, `feature/reader/AskPdfPanel.kt`, `VisionAcademicUi.kt` | `WORKING_AND_VERIFIED` | `RagEvaluationAndSecurityTest`, `TaskRoutingAndVisionSocraticTest` | None; in-app AI output flagging dialog added across all AI surfaces in Phase 10 | `UNVERIFIED` on S10 Ultra | Pure Kotlin exact vector index (zero `.so`) | **P0** | Verify Ask PDF split pane + citation jumps on tablet |
| Unified `.tomevo-backup` (AES-256-GCM ZIP) & Accountless BYOS Sync (SAF Folder + HTTPS WebDAV, HLC + FSRS replay) | `core/learning/interoperability/workspace/`, `core/learning/sync/`, `feature/settings/BackupAndSyncScreen.kt` | `WORKING_AND_VERIFIED` | `UnifiedWorkspaceBackupTest`, `ByosSyncConflictTest`, `Migration12To13Test` | API keys explicitly excluded from backups & sync by design | `UNVERIFIED` on S10 Ultra | Room `v13`, WorkManager, Keystore | **P0** | Smoke-test full `.tomevo-backup` export/restore on tablet |
