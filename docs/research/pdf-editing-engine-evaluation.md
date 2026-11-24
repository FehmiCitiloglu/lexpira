# PDF Editing Engine Evaluation (Phase 7 / Master Prompt Phase 6)

- **Evaluation Date:** 2026-11-24
- **Scope:** Select a verified, license-safe PDF mutation engine to pair alongside Lexpira's existing `AndroidX PDF 1.0.0-beta01` rendering engine (`DocumentEngine`), strictly separating read/render caches from mutation state.

---

## 1. Candidates Evaluated

1. **AndroidX PDF (`androidx.pdf:*` `1.0.0-beta01`)** — Already integrated in `:core:pdf` as the sandboxed `DocumentEngine`.
   - Verified via `javap` over published AARs (`docs/research/pdf-annotation-compatibility.md`): supports sandboxed rendering, text selection geometry, search, `HighlightAnnotation`, `StampAnnotation`, `PathPdfObject`, `ImagePdfObject`, `EditablePdfDocument` / `PdfWriteHandle` (`@ExperimentalPdfApi`).
   - **Verified Gaps:** No page-tree manipulation (delete/reorder/rotate/duplicate/insert/merge/split), no `FreeText`/`Text`/`Ink`/`Underline`/`StrikeOut`/`Square`/`Circle`/`Line` annotation models, no lossless third-party annotation import/dedup, no PDF content-stream invisible OCR text-layer writer, no cryptographic signature inspection, and `EditablePdfViewerFragment` requires `@RequiresExtension(extension = 31, version = 18)`.
2. **Candidate A — `PDFBox-Android` (`com.tom-roush:pdfbox-android:2.0.27.0`)**
   - Port of Apache PDFBox 2.0.27 to Android.
   - **License:** Apache-2.0; transitive cryptographic dependencies (`org.bouncycastle:bcprov-jdk15to18:1.72`, `bcpkix-jdk15to18:1.72`, `bcutil-jdk15to18:1.72`) use the MIT-style permissive Bouncy Castle Licence (**0 GPL/AGPL/LGPL**).
   - **Binary / ABI:** Pure Java/Dalvik bytecode (**0 native `.so` files** → guaranteed 100% 64-bit & 16 KiB ELF page-size compliant).
   - **Capabilities:** Full COS/PD object tree manipulation, page insertion/deletion/duplication/reordering/rotation, `PDFMergerUtility` & `Splitter`, full standard PDF annotation creation/modification/reading (preserving unknown annotations), `PDAcroForm` reading/filling/appearance generation/flattening, XFA & JS detection, `PDType0Font` TTF subset embedding (full Unicode/Turkish support), invisible searchable OCR text layer (`RenderingMode.NEITHER` = `3 Tr`), `PDImageXObject` embedding, encryption/permission inspection (`AccessPermission`), cryptographic `/Sig` dictionary detection, and full JVM/Robolectric testability.
   - **Trade-offs:** Higher heap usage on very large PDFs if loaded eagerly (mitigated via `MemoryUsageSetting.setupTempFileOnly()` / `setupMixed(...)` and bounded concurrency); does not provide hardware-accelerated tablet reader UI (handled by AndroidX PDF).
3. **Candidate B — `qpdf`** (`https://github.com/qpdf/qpdf`)
   - **License:** Apache-2.0 (permissive).
   - **Capabilities:** Best-in-class structural PDF operations (merge, split, linearization, encryption/decryption, structural validation/repair).
   - **Trade-offs:** Native C++ library requiring custom Android NDK cross-compilation for `arm64-v8a` / `armeabi-v7a` / `x86_64` + JNI wrapper maintenance + 16 KiB ELF alignment enforcement; provides **no** high-level AcroForm appearance stream generator, **no** font subsetting/embedding for Unicode `FreeText` or invisible OCR text layers, and **no** annotation appearance rendering.
4. **Candidate C — `MuPDF`** (`https://github.com/ArtifexSoftware/mupdf`)
   - **License:** **AGPL-3.0** (or paid commercial Artifex license).
   - **Decision:** **DISQUALIFIED.** Violates Lexpira's non-negotiable zero-GPL/AGPL license policy (`docs/implementation_plan.md` §0.3 and `:app:verifyReleaseNotices` copyleft gate). Not integrated.

---

## 2. 20-Criterion Evaluation Matrix

| # | Criterion | AndroidX PDF (`1.0.0-beta01`) | `PDFBox-Android` (`2.0.27.0`) | `qpdf` (C++/JNI) | `MuPDF` (AGPL) |
|---|---|---|---|---|---|
| 1 | **Rendering** | High (sandboxed `PdfRenderer`, tiled) | Basic (`PDFRenderer`, slower than native) | None | High |
| 2 | **Text extraction** | Yes (run bounds, selection) | Yes (`PDFTextStripper`, glyph positions) | Raw streams only | Yes |
| 3 | **Annotation creation** | `Highlight`, `Stamp` only (`@ExperimentalPdfApi`) | Full (`Ink`, `Highlight`, `Underline`, `StrikeOut`, `Text`, `FreeText`, `Square`, `Circle`, `Line`) | Low-level COS dict only | Full |
| 4 | **Annotation modification** | Experimental/limited | Full CRUD + appearance streams (`/AP`) | Low-level COS only | Full |
| 5 | **Form filling** | Experimental viewer widgets | Full `PDAcroForm` read/edit/AP/flatten + XFA detect | COS only (no AP gen) | Full |
| 6 | **Text box creation (`FreeText`)** | Absent | Full (`PDAnnotationFreeText` + `/AP` + TTF) | Low-level only | Full |
| 7 | **Existing text modification** | Absent | Unsafe for arbitrary subset-font streams (deferred) | Unsafe / low-level | Limited/risky |
| 8 | **Page operations** | Absent | Full (add/delete/dup/move/rotate/import) | Full | Full |
| 9 | **Merge / Split** | Absent | Full (`PDFMergerUtility`, `Splitter`, custom range) | Full | Full |
| 10 | **OCR text-layer insertion** | Viewer-only `OcrProvider` (no PDF write) | Full (`RenderingMode.NEITHER` / `3 Tr` + `PDType0Font`) | Manual stream assembly | Supported |
| 11 | **Image operations** | `ImagePdfObject` on stamps | Full (`PDImageXObject`, lossless/JPEG, aspect/EXIF) | Low-level XObject | Full |
| 12 | **Encryption & permissions** | Open with password only | Open, full `AccessPermission` inspection, optional AES protect | Full | Full |
| 13 | **Digital signature inspection** | Absent | Full (`signatureDictionaries`, `PDSignatureField`, byte range) | COS inspection | Supported |
| 14 | **Incremental saves** | Via `PdfWriteHandle` | Supported (`saveIncremental`) + full rewrite | Supported | Supported |
| 15 | **License** | Apache-2.0 | **Apache-2.0** (+ BouncyCastle permissive) | Apache-2.0 | **AGPL-3.0 (Blocked)** |
| 16 | **Binary size / Native ABIs** | Platform/Jetpack (~small AAR) | ~4–6 MB DEX/assets, **0 `.so` native libs** | Native `.so` per ABI (~4–8 MB) | Large `.so` (~15+ MB) |
| 17 | **Performance** | Native C++ PDFium/PdfRenderer | Moderate JVM; temp-file backed memory mode (`setupTempFileOnly`) | Fast native C++ | Fast native C |
| 18 | **Android compatibility** | `minSdk 28` (`Editable` needs ext 31v18) | `minSdk 21+` (100% compatible with Lexpira `minSdk 28`) | NDK r27+ 16 KiB build | NDK build |
| 19 | **Maintenance** | Active (beta) | Mature stable Android port of Apache PDFBox 2.0.27 | Very active | Active (Artifex) |
| 20 | **Testability (JVM / CI)** | Requires Android IPC service (not JVM) | **100% JVM/Robolectric testable** | Requires JNI / host binary | Requires JNI |

---

## 3. Selected Architecture: Dual-Engine Separation

Lexpira adopts a **strictly separated dual-engine architecture**:

1. **Reading & Rendering Engine (`:core:pdf` → `DocumentEngine`):**
   - Retains `AndroidX PDF 1.0.0-beta01` (`AndroidxPdfEngine`, `PdfReaderView`, `PdfThumbnailGenerator`, `ReadingAppearance` GPU `ColorMatrix`) untouched for low-latency tablet reading, sandboxed viewing, and text selection.
2. **Document Mutation Engine (`:core:pdf-edit` → `PdfEditEngine`):**
   - Backed by **`PDFBox-Android 2.0.27.0`** (`com.tom_roush.pdfbox.*`).
   - Owns `PdfEditEngine`, `PdfEditSession`, `PdfDocumentMutation`, `PdfPageMutation`, `PdfAnnotationCodec`, `PdfObjectEditor`, `PdfFormEditor`, `PdfOcrLayerWriter`, `PdfValidationService`, `PdfSignatureInspector`, `PdfDocumentRevisionManager`, and `AnchorRemapper`.
   - Zero mixing between rendering caches and mutation sessions.
3. **Independent Verification Layer:**
   - **Runtime staged validation (`PdfValidationService`):** Cross-checks every staged PDF before publishing using Lexpira's independent pure-Kotlin `PdfCatalogParser` + `PdfStructuralInspector` (header, `%EOF`, xref/trailer, page tree, non-zero byte verification) alongside PDFBox structure verification.
   - **Automated test independent parser (`testImplementation` only):** Uses upstream **Apache PDFBox 3.0.8** (`org.apache.pdfbox.*` — distinct major version 3.x rewritten parser/IO stack, zero package collision with `com.tom_roush.pdfbox.*`) plus pure-Kotlin `PdfCatalogParser` to independently verify page counts, text extraction (`PDFTextStripper`), annotation counts/subtypes/quads, form field values, page rotations, and signatures on exported PDFs.
