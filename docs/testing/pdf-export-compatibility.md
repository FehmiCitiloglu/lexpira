# PDF Export Compatibility & Independent Validation Report (Phase 7 / Master Prompt §33)

Date: 2026-11-24

## 1. Independent Verification Architecture

To satisfy Master Prompt §33 ("Do not rely only on the same library that generated the output"), Lexpira validates exported PDFs across **three distinct codebases**:

1. **Producer (`:core:pdf-edit` production code):** `com.tom-roush:pdfbox-android:2.0.27.0` (`com.tom_roush.pdfbox.*`).
2. **Runtime Structural Cross-Check (`PdfStructuralValidator`):** Pure-Kotlin ISO-32000 header/trailer parser + Lexpira's independent `PdfCatalogParser` (`:core:pdf`, zero shared code with PDFBox).
3. **Independent Automated Verifier (`PdfTestFixtureFactory.verifyIndependently`):** Upstream desktop **Apache PDFBox 3.0.8** (`org.apache.pdfbox:pdfbox:3.0.8`, `testImplementation` only — completely distinct major version and package namespace `org.apache.pdfbox.*`).

> **Environment Note:** External CLI tools (`qpdf`, `pdftotext`, `pdfinfo`, `mutool`) and external GUI viewers (Adobe Acrobat, Foxit PDF Editor, macOS Preview, Chrome PDFium) are not executed in this automated test run. Manual GUI cross-reader inspection is explicitly tracked as **UNVERIFIED** pending physical tablet & desktop sign-off.

## 2. Independent Verification Matrix (Apache PDFBox 3.0.8)

| Export Scenario | Verified Properties (Apache PDFBox 3.0.8 `Loader.loadPDF`) | Automated Test | Result |
|---|---|---|---|
| **Page Mutations** (`AddPage`, `RotatePage`, `DuplicatePage`, `MovePage`, `InsertImagePage`, `InsertPagesFromDocument`, `DeletePage`) | Exact page count (`3→4→5→6→7→6`), exact `/Rotate` angles (`90°` follows moved page), embedded Image XObject count `>= 1`, imported text `"IMPORTED_APPENDIX_PAGE"`, Undo/Redo replay, original SHA-256 unchanged | `PdfEditMutationAndRevisionTest` | **PASS** |
| **Multi-PDF Merge** (mixed A4/Landscape, AcroForm collisions, signed source) | Exact output page count (`5`), all source text intact, compatibility report flags mixed sizes, mixed orientations, duplicate field `"applicant_name"`, and signed source `"Signed D"` | `PdfEditMutationAndRevisionTest` | **PASS** |
| **PDF Split** (`EveryNPages(2)`, `SelectedPages`, `ByRanges`) | Exact per-part page counts (`[2, 2, 1]`, `[3]`, `[2, 3]`) and exact per-part chapter text boundaries | `PdfEditMutationAndRevisionTest` | **PASS** |
| **Standard PDF Annotations** (`Highlight`, `Underline`, `StrikeOut`, `Text`, `/IRT` reply, `FreeText`, `Square`, `Circle`, `Line`, Editable `Ink`) | All 9 subtypes present, `/NM` IDs, `/IRT` reply reference, `/InkList` array, `/AP` normal appearance streams on `Ink` & `FreeText`, Turkish Unicode `"Çağdaş araştırma yöntemi — ışıl"` preserved | `PdfAnnotationInteropAndObjectsTest` | **PASS** |
| **Flattened Ink (Explicit Opt-in)** | Zero `/Subtype /Ink` annotations emitted; ink drawn directly to page content stream; unknown third-party `/Sound` preserved | `PdfAnnotationInteropAndObjectsTest` | **PASS** |
| **Unknown Third-Party Annotation Preservation** | External `/Sound` annotation (`external-sound-99`) preserved untouched after Lexpira annotation export & flattened ink export | `PdfAnnotationInteropAndObjectsTest` | **PASS** |
| **Third-Party Import Deduplication** | Acrobat `/Highlight` + Foxit `/Text` imported cleanly (`newlyImportedCount = 2`), `/Sound` tracked raw (`preservedUnsupportedCount = 1`); second import yields `0` new items and `3` deduplicated skips | `PdfAnnotationInteropAndObjectsTest` | **PASS** |
| **EDIT Mode Objects (`FreeText`, User Image, `Square`)** | Upsert updates existing FreeText in-place (count stays `1`, zero duplicates), Turkish Unicode round-trips, Image XObject embedded preserving aspect ratio, delete removes cleanly | `PdfAnnotationInteropAndObjectsTest` | **PASS** |
| **AcroForm Save (Editable Default)** | `applicant_name = "Dr. Selin Yilmaz"`, read-only `immutable_id = "ID-LOCKED-99"` untouched, `department` contains `"Computer Science"`, `agree_terms = "Yes"`, `review_mode = "Blind"`, JS ignored without execution | `PdfFormAndOcrLayerTest` | **PASS** |
| **AcroForm Explicit Flatten** | Zero interactive AcroForm fields remaining; rendered text `"Dr. Selin Yilmaz"` extracted cleanly by `PDFTextStripper` | `PdfFormAndOcrLayerTest` | **PASS** |
| **Searchable OCR PDF (90°-Rotated Turkish Scan)** | Invisible text layer (`3 Tr`) extracts `"Bilimsel"` & `"yöntemleri"` via independent `PDFTextStripper`, `/Rotate = 90` preserved, original scanned image XObject (`imageXObjectCount = 1`) intact | `PdfFormAndOcrLayerTest` | **PASS** |
| **Searchable OCR PDF (Mixed Digital + Scanned)** | Digital page 0 skipped (no duplicate OCR text `"SHOULD_NOT_DUPLICATE"`), original digital text intact, scanned page 1 now searchable (`"SCANNED_ARCHIVE"`), scan image intact | `PdfFormAndOcrLayerTest` | **PASS** |

## 3. Manual Cross-Viewer Verification Status

| External Application | Status | Notes |
|---|---|---|
| Adobe Acrobat Reader / Pro | **UNVERIFIED** | Requires manual opening of exported artifacts outside CLI sandbox |
| Foxit PDF Editor | **UNVERIFIED** | Requires manual verification of `/AP` streams, `/IRT` replies, and AcroForm editing |
| macOS Preview / Chrome PDFium | **UNVERIFIED** | Requires manual visual rendering verification |
