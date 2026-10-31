# PDF Annotation Compatibility — AndroidX PDF 1.0.0-beta01 (Phase 3)

Date: 2026-10-28. Every API claim below was verified by extracting `classes.jar` from
the published AARs (pdf-core / pdf-viewer / pdf-document-service / pdf-ink,
1.0.0-beta01) and running `javap` — none of it is from memory.

## 1. What the engine supports

| Capability | Verified API | Consequence for Lexpira |
|---|---|---|
| Text selection with geometry | `androidx.pdf.selection.model.TextSelection(CharSequence, List<PdfRect>)` | Selected string + per-line page rects → text-aware highlight geometry ✔ |
| Page text runs + bounds | `PdfPageTextContent(List<RectF>, String)` | Word/line geometry for anchor verification ✔ |
| Selection boundaries + char offsets | `PageSelection` + `SelectionBoundary(index, point, rtl)` | Char-offset anchors ✔ |
| Search match geometry | `PageMatchBounds(List<RectF>, textStartIndex)` | In-document search highlighting ✔ |
| Highlight annotation model | `androidx.pdf.annotation.content.HighlightAnnotation(pageNum, List<RectF>, color)` | **PDF highlight export possible** ✔ |
| Stamp annotation + image object | `StampAnnotation(pageNum, RectF, List<PdfObject>)`, `ImagePdfObject` | Ink appearance export (Phase 2) ✔ |
| Path page objects | `PathPdfObject(color, width, List<PathInput>)` via `addPageObject` | Ink vector export (Phase 2) ✔ |
| Write-out | `EditablePdfDocument.createWriteHandle() → writeTo(ParcelFileDescriptor)` | Safe save-as copies ✔ |

API pitfall (verified the hard way): the engine declares a SECOND
`androidx.pdf.annotation.models` package whose `HighlightAnnotation` is Kotlin
`internal` (public in javap, rejected by the Kotlin compiler). Only the
`androidx.pdf.annotation.content` classes are usable from app code.

## 2. What the engine does NOT support (verified absent)

`javap` over all five AARs shows **no** `TextAnnotation`, `FreeTextAnnotation`,
`InkAnnotation`, `Popup`, `Widget` or reply/thread annotation models — only
`HighlightAnnotation` and `StampAnnotation` exist under
`androidx.pdf.annotation.models` (plus page objects).

Consequences (hard limitations, documented rather than faked):

1. **Comment threads cannot be exported into PDF files.** Lexpira's Medium-style
   comments and replies have no representable target in this engine version; they
   export via Markdown/JSON only. Writing a fabricated annotation dictionary by hand
   is deliberately NOT done (rule: never create malformed PDFs to claim completeness).
2. **Underline/Strikeout annotations** have no model either. Lexpira stores them as
   first-class annotations and renders them in-app; PDF export maps them to
   `HighlightAnnotation` with a documented visual approximation (or omits them in
   strict mode — see the export service) rather than pretending they round-trip.
3. **Margin notes** export as text in Markdown/JSON only.
4. **Ink**: no public API produces pressure-preserving editable PDF Ink annotations
   (Phase 2 finding, unchanged); vector paths / appearance stamps remain the honest
   options.

## 3. Export mapping table (implemented)

| Lexpira type | PDF export target | Fidelity |
|---|---|---|
| TEXT_HIGHLIGHT | `HighlightAnnotation` (per-line quads, stored color) | High: standard /Highlight with quad points |
| TEXT_UNDERLINE / TEXT_STRIKETHROUGH | `HighlightAnnotation` approximation (documented) or omitted | Approximate |
| TEXT_COMMENT / PARAGRAPH_COMMENT | **not exported** (Markdown/JSON only) | — |
| MARGIN_NOTE | **not exported** (Markdown/JSON only) | — |
| RESEARCH_REFERENCE | **not exported** (Markdown/JSON only) | — |
| INK (Phase 2) | `PathPdfObject` (vector) or `StampAnnotation` (appearance) | Per Phase 2 docs |

## 4. Validation status (honest)

- Export writes go to a user-chosen SAF destination; source==destination is refused
  (Phase 2 guard, reused).
- **Structural validation** of exported files is possible on-device/instrumentation
  only (the sandboxed PDF process does not run under JVM tests). No emulator or
  device is attached in this environment, so:
  - writing the export and re-reading annotations through the engine (`getPageContent`
    / `getAnnotationsForPage`) is implemented where possible,
  - **third-party reader interop (Acrobat, Preview, Foxit, Chrome) is UNVERIFIED.**
- Nothing in this report claims cross-reader compatibility; `PHASE_3_COMPLETION.md`
  repeats this caveat.

## 5. Rotation / coordinate notes

Engine coordinates are PDF points, origin top-left, in the engine's normalized page
space (same convention as Phase 2 ink). We do not re-derive page rotation; the
engine's `PdfPoint` mapping is authoritative (limitation: externally-rotated pages
depend on engine semantics, unverified on hardware).