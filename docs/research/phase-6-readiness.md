# Phase 7 (Master Prompt Phase 6) Readiness & Repository Audit

- **Audit Date:** 2026-11-24
- **Target Device:** Samsung Galaxy Tab S10 Ultra (14.6", S Pen, DeX)
- **Baseline Build:** 24 Gradle modules (`:app`, 15 `:core:*`, 8 `:feature:*`), Kotlin `2.4.21`, AGP `9.4.1`, `compileSdk = 37`, `targetSdk = 36`, `minSdk = 28`, Room schema `v10`.
- **Baseline Verification:** `./gradlew testDebugUnitTest --console=plain` **PASSED** (**860 tests**, 0 failures, 0 errors, 0 skips).
- **Connected Physical Hardware:** None (`adb devices` returned 0 attached devices). All physical S Pen, DeX, and on-device OEM behaviors remain `Requires physical device verification`.

---

## 1. Existing Architecture & Prerequisite Classification

| Prerequisite | Module(s) | Classification | Verified Evidence |
|---|---|---|---|
| Native PDF Reading & Rendering (`AndroidX PDF 1.0.0-beta01`) | `:core:document`, `:core:pdf` | **Verified and functional** | `AndroidxPdfEngine`, `PdfReaderView`, `LinearPageGeometryMapper`, `DocumentEngine`/`DocumentSession` abstractions intact; sandboxed parsing via `SandboxedPdfLoader`. |
| Pure-Kotlin PDF Catalog / Outline / Metadata Reader | `:core:pdf` | **Verified and functional** | `PdfCatalogParser` reads classic `xref`, PDF 1.5+ `/XRef` streams, `/ObjStm`, `/Outlines`, `/Info`, XMP read-only (`PdfCatalogParserTest`). |
| Reading Themes & Hue-Preserving Dark Mode | `:core:document`, `:core:pdf` | **Verified and functional** | `ReadingAppearance` (Original, Ivory, Sepia, Sage Green, Ice Blue, Slate Dark, OLED Dark, Hue-Preserving Dark), `LuminanceAwareThemeProcessor`, Peek Original. |
| S Pen Ink Authoring, Lasso, Partial Eraser, Hold-to-Snap, Virtual Margin | `:core:ink`, `:core:input`, `:feature:annotate` | **Verified and functional** (JVM/Robolectric); **Requires physical device verification** (EMR/palm rejection) | `InkOverlayView`, `InkToolStateMachine`, `ShapeSnapRecognizer`, `PartialStrokeEraser`, `ExtendedMarginGeometry`, `InkClipboard`, `SPenButtonRouter`. |
| Academic Highlights, Comments, Margin Notes, Research Notebook, Synthesis Matrix, Knowledge Graph | `:core:annotation`, `:feature:annotate`, `:feature:research` | **Verified and functional** | `AnchorResolver`, `ReanchorService`, `HighlightRegionBuilder`, `MarginNoteLayoutEngine`, `SynthesisMatrixRepository`, `KnowledgeGraphBuilder`, `JsonBackupService`, `AcademicCitationStyles`. |
| Contextual Dictionary, Hover Translation, On-Device ML Kit OCR | `:core:dictionary`, `:feature:dictionary`, `:feature:reader` | **Verified and functional** (single-page/region OCR); **Partially implemented** (batch multi-page OCR + correction UI) | `MlKitLanguageTools.recognize(...)`, `OcrPageSheet`, `RegionOcrSheet`, `VocabularySourceResolver`. |
| Vocabulary Studio & FSRS-6 Ecosystem | `:core:learning`, `:feature:learning` | **Verified and functional** | Room v10 `learning_notes` (vocabulary, concept, cloze, formula, image occlusion), `Fsrs6Scheduler`, `Fsrs6ParameterOptimizer`, `ApkgCodec`, `LearningCaptureBridge`. |
| Multi-Provider AI (BYOK, Offline Default `NoAiProvider`) | `:core:ai:api`, `:core:ai:domain`, `:core:ai:provider-evren`, `:core:ai:provider-openai` | **Verified and functional** | `NoAiProvider` default, explicit consent previews, EVREN + OpenAI-compatible multi-provider support, zero automatic PDF upload. |
| Room Schema & Migration Chain (`v1 → v10`) | `:core:database` | **Verified and functional** | Exported schemas `1.json`–`10.json`; `Migration6To7Test`..`Migration9To10Test` passing. |
| Existing PDF Export (`AnnotationExportService`, `TextMarkPdfExportService`, `UnifiedPdfExportService`) | `:core:pdf` | **Partially implemented / Unsupported by existing PDF engine** for full editing | Uses AndroidX `EditablePdfDocument` (`HighlightAnnotation`, `StampAnnotation`, `PathPdfObject`) and framework `PdfDocument` canvas fallback. Cannot perform lossless page reordering/rotation/merge/split, AcroForm editing, `FreeText`/`Ink`/`Text`/`Square`/`Circle`/`Line` standard PDF annotations, third-party annotation import, or invisible OCR text-layer insertion. |
| PDF Page Mutations (Reorder, Rotate, Delete, Duplicate, Insert Blank/Image, Import Pages, Merge, Split) | — | **Missing / Requires an additional engine** | AndroidX PDF `1.0.0-beta01` exposes no page-tree mutation APIs (`javap`-verified). |
| Document Revisions, Working Copy Recovery & Stable Page Identity (`AnchorRemapper`) | — | **Missing** | `documents.documentRevision` is an integer counter only; no `document_revisions`, `document_page_identities`, `pdf_edit_sessions`, or anchor remapping across page ops. |
| Bidirectional Standard PDF Annotation Interoperability (Acrobat/Foxit) | — | **Missing / Unsupported by existing PDF engine** | AndroidX PDF lacks `Ink`, `Text`, `FreeText`, `Underline`, `StrikeOut`, `Square`, `Circle`, `Line` annotation models and provenance-aware import. |
| AcroForm Editing & Appearance Generation | — | **Missing / Requires an additional engine** | Requires real AcroForm widget inspection, value updates, appearance stream regeneration, optional flattening, and XFA/JS detection without executing JS. |
| Document-Level Batch OCR & True Searchable PDF Text Layer (`3 Tr`) | — | **Missing / Requires an additional engine** | ML Kit OCR exists per-page/region, but no batch coordinator, 2-column reading-order sorter, `ocr_page_cache`, OCR correction UI, or invisible PDF text-layer writer. |
| Cryptographic Digital Signature & Permission Inspection | — | **Missing / Requires an additional engine** | `PdfCatalogParser` detects `/Encrypt` presence only; no permission flags (`canModify`, `canFillInForm`) or `/Sig` dictionary inspection. |
| 4-Mode Adaptive Workspace (`READ | ANNOTATE | EDIT | PAGES`) & S Pen Hover-Button Scroll | `:core:input`, `:feature:reader`, `:feature:settings` | **Missing** | Current reader toggles Study/Read ink modes only; lacks formal `EDIT`/`PAGES` modes, object handles, and `HoverButtonScrollController`. |
| Physical Samsung Galaxy Tab S10 Ultra Hardware Validation | Device / Emulator | **Requires physical device verification** | No device connected during Phase 7 implementation. |

---

## 2. Release & Compliance Constraints Audited

1. **License Gate (`tools/release/build_notices.py` & `:app:verifyReleaseNotices`):**
   - Every runtime Maven artifact must resolve license metadata with `Unresolved license metadata: 0` and `Copyleft metadata flags: 0` (no GPL/AGPL/LGPL).
2. **16 KiB ELF Alignment Gate (`tools/release/audit_native_alignment.py` & `zipalign -c -P 16 4`):**
   - Any added native `.so` libraries must be 64-bit compatible and 16 KiB aligned. Pure-JVM/Java libraries (`PDFBox-Android`) add **zero** native `.so` binaries.
3. **Data Safety & Non-Destructive Invariants:**
   - Original source PDFs are never overwritten silently.
   - Research notes, highlights, ink strokes, and FSRS-6 vocabulary cards must never be silently destroyed by page operations.
   - Multi-provider AI remains strictly opt-in (`NoAiProvider` default); zero AI dependency is introduced for PDF editing.
