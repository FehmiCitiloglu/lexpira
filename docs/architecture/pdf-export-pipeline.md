# PDF Export Pipeline (Phase 7 / Master Prompt §§7, 12–13, 28)

Date: 2026-11-24

## 1. End-to-End Staged Export Pipeline

Every PDF export in Lexpira (`DefaultPdfEditEngine.exportCopyToFile`, `exportCopyToSaf`, `PdfBoxPageMutator.mergeDocuments`, `splitDocument`, `PdfDocumentOcrCoordinator.exportSearchablePdf`) follows a strict 6-stage pipeline:

```text
[1. Working PDF Snapshot]
          │
          ▼
[2. Optional Annotation & Ink Layer Codec]
   - Standard PDF annotations (Highlight, Underline, StrikeOut, Text+/IRT, FreeText, Shapes)
   - Explicit Ink Strategy: EDITABLE_PDF_INK (default) | FLATTENED_INK (opt-in) | NONE
   - Unknown/third-party annotations preserved untouched
          │
          ▼
[3. Optional Form Appearance Refresh / Explicit Opt-in Flattening]
   - Default flatten = false (forms remain fillable in Acrobat/Foxit)
          │
          ▼
[4. Write to App-Private Sibling Staging File (.tmp) + Flush]
   - Source == Destination strictly refused
          │
          ▼
[5. PdfStructuralValidator Gate]
   - File size >= 64 bytes
   - ISO-32000 `%PDF-` header & `startxref` / `%%EOF` trailer
   - Independent pure-Kotlin `PdfCatalogParser` check
   - Full PDFBox reload: page count, boxes, annotations, text/form expectations
          │
          ▼
[6. Commit to Destination (File Rename or SAF ContentResolver Stream)]
   - Compute output SHA-256
   - Record `EXPORTED` revision in `document_revisions`
   - Surface honest SAF provider non-atomicity warning when writing via SAF
```

## 2. Export Modes & User Control

- **Save Working Revision (`saveWorkingRevision`):** Commits staged `working.pdf` into app-private `filesDir/pdf_revisions/<documentId>/<revisionId>.pdf`, runs `AnchorRemapper` transactionally to remap all highlights, notes, ink, vocabulary, and FSRS cards, and leaves the original imported PDF bytes untouched.
- **Export Copy / Save As (`exportCopyToSaf`):** Launches Android `ACTION_CREATE_DOCUMENT` (`application/pdf`). Streams the already-validated staging file to the chosen `Uri`. If the staging validation fails, the export aborts cleanly before touching the SAF target.
- **Original Preservation Guarantee:** At no point in the pipeline is the original source PDF opened for in-place modification. `PdfBoxPageMutator`, `PdfBoxAnnotationCodec`, `PdfBoxObjectEditor`, `PdfBoxFormEditor`, and `PdfBoxOcrLayerWriter` all explicitly reject `sourceFile.canonicalPath == outputFile.canonicalPath`.
