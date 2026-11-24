# PDF Edit Engine Architecture (Phase 7 / Master Prompt §5)

Date: 2026-11-24

## 1. Dual-Engine Separation Principle

Lexpira enforces a strict architectural boundary between **reading/rendering** and **PDF mutation/export**:

```text
┌─────────────────────────────────────────────────────────────┐
│                    :feature:reader (UI)                     │
│  READ | ANNOTATE | EDIT | PAGES + Hover-Button Scroll       │
└──────────────┬───────────────────────────────┬──────────────┘
               │                               │
               ▼                               ▼
┌──────────────────────────────┐ ┌──────────────────────────────┐
│     :core:pdf (Reading)      │ │   :core:pdf-edit (Editing)   │
│  DocumentEngine              │ │  PdfEditEngine               │
│  AndroidX PDF 1.0.0-beta01   │ │  PDFBox-Android 2.0.27.0     │
│  Sandboxed PDF renderer      │ │  Pure-JVM / zero .so libs    │
│  Tile & text-selection cache │ │  Apache-2.0 + MIT-style BC   │
└──────────────────────────────┘ └──────────────┬───────────────┘
                                                │
                                                ▼
                                 ┌──────────────────────────────┐
                                 │  :core:database (Room v11)   │
                                 │  Revisions, Page Identities, │
                                 │  Edit Sessions, Pending Ops, │
                                 │  Imported Annots, OCR Cache  │
                                 └──────────────────────────────┘
```

### Why Separate Modules?
1. **Cache Isolation:** Reading caches (page tiles, bitmap thumbnails, text geometry, AndroidX PDF sandbox process state) never mix with active editing working copies. When a working revision commits or exports, the reader reloads cleanly against the new revision.
2. **Engine Replaceability:** All callers depend exclusively on interfaces in `core/pdf-edit/src/main/java/com/lexpira/core/pdfedit/PdfEditContracts.kt` — `PDFBox-Android` types never leak outside `:core:pdf-edit`.
3. **16 KiB Native Page-Size Safety:** `:core:pdf-edit` introduces **zero native `.so` binaries**, preserving 100% 16 KiB ELF alignment on Android 15+/16+.
4. **Zero AI Dependency:** PDF editing, page manipulation, annotation interoperability, AcroForms, and searchable OCR PDF generation work 100% offline with zero dependency on any AI provider (`NoAiProvider` default preserved).

## 2. Core Contracts (`PdfEditContracts.kt`)

| Contract | Implementation | Responsibility |
|---|---|---|
| `PdfEditEngine` | `DefaultPdfEditEngine` | Session lifecycle, per-document `Mutex` serialization, stale-revision rejection, deterministic Undo/Redo replay, save/export/discard |
| `PdfDocumentRevisionManager` | `DefaultPdfDocumentRevisionManager` | Original & working revision persistence, app-private session directories, interrupted session detection, staged SAF export |
| `PdfPageMutation` | `PdfBoxPageMutator` | Blank page, delete, duplicate, reorder, rotate, EXIF-aware image-as-page, import pages, merge + compatibility report, split + preservation summary |
| `PdfAnnotationCodec` | `PdfBoxAnnotationCodec` | Versioned bidirectional Lexpira ↔ ISO-32000 PDF annotation export/import, editable vs flattened Ink, `/AP` streams, provenance deduplication |
| `PdfObjectEditor` | `PdfBoxObjectEditor` | `EDIT` mode user objects: `FreeText` CRUD (Unicode TTF + `/AP`), EXIF-aware user images, `Square`/`Circle`/`Line` shapes |
| `PdfFormEditor` | `PdfBoxFormEditor` | AcroForm inspection, filling, appearance refresh, explicit opt-in flattening, XFA/JS detection without JS execution |
| `PdfOcrLayerWriter` | `PdfBoxOcrLayerWriter` | Real invisible selectable/searchable PDF text layer (`RenderingMode.NEITHER` / `3 Tr`) with Unicode TTF & rotation awareness |
| `PdfValidationService` | `PdfStructuralValidator` | Staged output validation: `%PDF-`, `startxref`/`%%EOF`, independent `PdfCatalogParser`, PDFBox reload/text/form verification |
| `PdfSignatureInspector` | `PdfBoxSignatureInspector` | Encryption/access states, `AccessPermission` inspection, cryptographic `/Sig` detection, XFA & JS detection |
| `AnchorRemapper` | `AnchorRemapper` | Deterministic `stablePageId` page-index remapping & safe orphan preservation across all Room study/research tables |
| `PdfDocumentOcrCoordinator` | `PdfDocumentOcrCoordinator` | Bounded batch OCR via existing `LanguageTools`, two-column `AcademicOcrReadingOrder`, `ocr_page_cache`, user OCR correction, validated searchable PDF export |

## 3. Coordinate Space & Resource Management

- **Coordinate Bridge (`PdfCoordinateTransform.kt`):** Converts deterministically between Lexpira's top-left visual point space (`PageRect`, normalized for page `/Rotate`) and ISO-32000 bottom-left PDF user space (`PDRectangle`, `/QuadPoints`, `/InkList`), respecting `/CropBox` vs `/MediaBox` and `/Rotate ∈ {0, 90, 180, 270}`.
- **Bounded Memory (`PdfBoxBootstrap.kt`):** Initializes `PDFBoxResourceLoader` lazily and opens every `PDDocument` with `MemoryUsageSetting.setupMixed(16 MiB)` backed by an app-private scratch directory (`cacheDir/pdfbox-scratch`), enforcing a 256 MiB file guardrail to prevent OOM on tablets.
- **Unicode / Turkish Font Strategy:** `PdfBoxBootstrap.resolveFont(...)` prefers embedding a subset `PDType0Font` TTF (scanning bundled assets, Android `/system/fonts/Roboto-Regular.ttf` / `NotoSans-Regular.ttf`, and JVM test host fonts) so Turkish glyphs (`çğıİöşüÇĞÖŞÜ`) render and extract accurately across viewers, falling back cleanly to Standard-14 `PDType1Font.HELVETICA` with an explicit `fontSubstituted` notice if no TTF is present.

## 4. Hilt DI Wiring (`PdfEditModule.kt`)

All 11 abstractions are bound as `@Singleton` in `core/pdf-edit/src/main/java/com/lexpira/core/pdfedit/di/PdfEditModule.kt`, consumed by `PdfEditViewModel` in `:feature:reader`.
