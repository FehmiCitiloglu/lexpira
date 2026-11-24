# Standard PDF Annotation Interoperability (Phase 7 / Master Prompt §§12–15)

Date: 2026-11-24

## 1. Versioned Bidirectional Codec (`PdfBoxAnnotationCodec`)

`PdfBoxAnnotationCodec` (`CODEC_VERSION = 1`) bridges Lexpira's native Room annotation & S Pen ink layers with ISO-32000 standard PDF annotations using `PDFBox-Android 2.0.27.0`.

Every Lexpira-authored PDF annotation carries a stable `/NM` identifier (`lexpira:v1:<lexpiraId>` or `lexpira:v1:ink:<strokeId>`) so re-exporting replaces Lexpira's prior annotation cleanly while leaving every third-party annotation untouched.

## 2. Supported Standard PDF Annotation Subtypes

| PDF Subtype | Export Fidelity | Appearance Stream (`/AP`) | Portability Class | Notes |
|---|---|---|---|---|
| `/Highlight` | Standard `PDAnnotationTextMarkup` + `/QuadPoints` + `/C` + `/CA` | Yes (explicit normal `/AP` with `PDResources` + alpha `ExtGState`) | `FULLY_PORTABLE` | Exact original highlight color (never theme-inverted) |
| `/Underline` | Standard `PDAnnotationTextMarkup` + `/QuadPoints` | Yes | `FULLY_PORTABLE` | Native subtype (replaces Phase 3 AndroidX approximation) |
| `/StrikeOut` | Standard `PDAnnotationTextMarkup` + `/QuadPoints` | Yes | `FULLY_PORTABLE` | Native subtype |
| `/Text` | Standard `PDAnnotationText` sticky note + `/T` author + `/Contents` + `/IRT` + `/RT /R` reply chain | Viewer icon / standard dict | `FULLY_PORTABLE` (standalone) / `PARTIALLY_PORTABLE` (threaded replies) | Reply threads link via ISO-32000 `/IRT`; rich Lexpira notebook relationships remain in Lexpira |
| `/FreeText` | Standard `/Subtype /FreeText` + `/DA` + `/Q` + `/Contents` + embedded Unicode TTF (`PDType0Font`) | Yes (multiline wrapped text, fill, border, alpha) | `FULLY_PORTABLE` | Supports full Turkish Unicode (`çğıİöşüÇĞÖŞÜ`) |
| `/Ink` (Editable Ink) | Standard `/Subtype /Ink` + `/InkList` + `/BS` + `/C` + `/CA` | Yes (vector stroke paths with round caps/joins) | `PARTIALLY_PORTABLE` | Editable in Acrobat/Foxit; standard PDF `/Ink` uses uniform stroke width per stroke, while Lexpira retains full S Pen pressure/tilt calligraphy locally |
| Flattened Ink (Opt-in) | Vector paths rendered into page content stream (`AppendMode.APPEND`) | Page content stream | `PARTIALLY_PORTABLE` | **Explicit user opt-in only** (`InkExportStrategy.FLATTENED_INK`); warns user that ink is permanent artwork in the exported copy while Lexpira's native strokes remain editable |
| `/Square`, `/Circle`, `/Line` | Standard PDF shape annotations + `/IC` fill + `/BS` stroke | Yes | `FULLY_PORTABLE` | Vector bezier ellipse for `/Circle` |
| Unknown / Third-Party (`/Sound`, `/FileAttachment`, `/Redact`, `/Popup`, etc.) | **Preserved untouched** during unrelated exports | Original preserved | `LEXPIRA_ONLY` (not imported into native editor) | Never deleted or stripped |

## 3. Reading Theme Color Separation

Lexpira's dark mode, sepia, and hue-preserving invert filters exist strictly in the reader viewport renderer. `PdfBoxAnnotationCodec` reads raw stored annotation/ink ARGB colors directly from Room and **never** applies reading theme inversions to exported PDF annotations or page content.

## 4. Provenance-Aware Third-Party Annotation Import (Acrobat / Foxit)

When importing annotations from an external PDF (`importThirdPartyAnnotations`):
1. `readAnnotations(...)` parses all page annotations, transforming PDF bottom-left coordinates (`PDRectangle`, `/QuadPoints`, `/InkList`) back into top-left visual coordinates honoring `/CropBox` and `/Rotate`.
2. Each annotation receives a deterministic SHA-256 `pdfFingerprint` over `(pdfName, rawSubtype, pageIndex, quantizedRect, colorArgb, contents, inkPaths)`.
3. Before importing, Lexpira checks `imported_pdf_annotations` by both `pdfFingerprint` and `pdfAnnotationName` (`/NM`). Matching rows are skipped (`deduplicatedSkippedCount++`), guaranteeing **zero duplicates across repeated document reopens**.
4. Unsupported subtypes (such as `/Sound`) are tracked with `preservedRaw = true` (`preservedUnsupportedCount++`), never stripped from the PDF, and never silently converted into fake records.
