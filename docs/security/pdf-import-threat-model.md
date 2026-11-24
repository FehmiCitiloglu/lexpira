# Untrusted PDF Import & Editing Threat Model (Phase 7 / Master Prompt §26)

Date: 2026-11-24

## 1. Threat Surface

Users import PDFs from email attachments, journal websites, cloud drives, and external editors (Acrobat, Foxit, Chrome). Every external PDF is treated as **untrusted input**.

| Threat Vector | Risk | Lexpira Mitigation (Implemented) |
|---|---|---|
| **Embedded PDF JavaScript (`/OpenAction`, `/AA`, `/Names/JavaScript`, Widget JS)** | Arbitrary script execution, phishing dialogs, covert form mutation | `PdfBoxSignatureInspector.detectEmbeddedJavaScript(doc)` detects JS across document catalog, `/Names`, and widget/annotation actions; `PdfBoxFormEditor` flags `ACROFORM_WITH_JS_IGNORED` and warns the user. **Lexpira contains NO PDF JavaScript runtime and NEVER executes embedded PDF scripts.** |
| **XFA Dynamic Forms (XML/XDP)** | XML entity expansion (XXE), dynamic scriptable layouts, silent data corruption on save | `PdfBoxFormEditor` detects `acroForm.hasXFA()`, never parses XFA XML as executable DOM, marks `FormCompatibilityStatus.XFA_UNSUPPORTED`, and refuses mutations. |
| **Memory Exhaustion / Decompression Bombs / Giant PDFs** | Tablet OOM crash when opening crafted or 500 MB PDFs | `PdfBoxBootstrap` enforces `MAX_PDF_BYTES = 256 MiB` guardrail and opens every `PDDocument` with `MemoryUsageSetting.setupMixed(16 MiB)` backed by app-private disk scratch (`cacheDir/pdfbox-scratch`). Batch OCR renders and recycles **one page bitmap at a time**. |
| **Malformed / Truncated / Polyglot PDFs** | Crash during edit, corrupt saved output overwriting good copy | Every load runs inside structured `runCatching` returning typed `AppError.DocumentCorrupted`; every output passes `PdfStructuralValidator` (`>= 64 B`, `%PDF-`, `startxref`/`%%EOF`, independent `PdfCatalogParser`, full PDFBox reload) before replacing working copy or streaming to SAF. |
| **External Launch / URI Actions in Annotations** | Unintended external navigation on tap | Lexpira imports only visual geometry, subtype, color, and plain text `contents` from third-party annotations (`PdfBoxAnnotationCodec`); `/Launch`, `/GoToR`, and `/JavaScript` action dictionaries are never executed. |
| **Path Traversal / Source Overwrite via Filenames** | Overwriting original user PDF or escaping app-private session directories | Session directories use UUID names (`pdf_edit_sessions/<sessionId>/`); every writer refuses `sourceFile.canonicalPath == outputFile.canonicalPath`; split outputs sanitize `baseFileName`. |
| **Silent Annotation Injection / Duplication on Reopen** | Flooding user's notebook with duplicate third-party notes | `imported_pdf_annotations` enforces deterministic SHA-256 fingerprint + `/NM` deduplication (`importThirdPartyAnnotations`). |
| **Unauthorized Cloud Upload / AI Leakage** | Sending confidential manuscripts to remote AI servers during PDF editing | `:core:pdf-edit` has **zero network permissions and zero AI provider dependencies**. All editing, forms, annotation import/export, and OCR run 100% locally offline. |

## 2. Residual Risks & Ongoing Hardening (Phase 10 Tracked)

- PDFBox-Android 2.0.27.0 parses PDF streams in-process on the JVM (unlike AndroidX PDF's isolated sandboxed service process). While protected by the 256 MiB guardrail, mixed scratch memory, and `runCatching`, deeply crafted malicious PDFs targeting upstream PDFBox parser edge cases should be fuzz-tested during Phase 10 security hardening.
- External SAF provider interruptions mid-stream remain outside Android's transactional filesystem boundary; mitigated by staging + validating locally first and warning the user clearly.
