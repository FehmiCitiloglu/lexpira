# Safe-Save, Interrupted Recovery & SAF Export Policy (Phase 7 / Master Prompt §28)

Date: 2026-11-24

## 1. Fundamental Safe-Save Rules

1. **Original PDFs Are Never Overwritten Silently:** Every editing session creates an isolated `baseline.pdf` and `working.pdf` under app-private `filesDir/pdf_edit_sessions/<sessionId>/`.
2. **Source == Destination Explicitly Refused:** Every mutation and export method checks `sourceFile.canonicalPath == outputFile.canonicalPath` and returns `AppResult.Err(AppError.Storage(...))` if equal.
3. **Sibling Staging + Validation Before Swap:** All file writes stream to a hidden sibling `.tmp` file (`outputFile.parentFile/.name.<nanos>.tmp`), flush and close the `PDDocument`, validate via `PdfStructuralValidator`, and only then rename/swap into the target path. Failed writes delete the `.tmp` file and leave the previous valid file untouched.
4. **Honest Android SAF Atomicity Disclosure:** Android's Storage Access Framework (`ContentResolver.openOutputStream(uri, "wt")`) does not guarantee POSIX atomic replace across external document providers (Google Drive, OneDrive, USB OTG, SD cards). Therefore:
   - Lexpira writes and validates the complete PDF in app-private storage **first** (`PdfStructuralValidator`).
   - Only after structural validation passes does `DefaultPdfDocumentRevisionManager.exportStagedToSaf(...)` stream the verified bytes into the SAF `OutputStream` and flush.
   - `SaveExportResult.safAtomicityWarning` explicitly reports that SAF providers may not perform atomic file replacement and recommends keeping Lexpira's local working copy until external verification completes.

## 2. Interrupted Session Recovery Flow

If Android terminates the app mid-editing (low memory, battery exhaustion, crash, or forced close):
1. `pdf_edit_sessions` retains `state = ACTIVE` (or `INTERRUPTED`), `workingFileName`, and `dirty = true`.
2. `pdf_pending_operations` retains every serialized `PdfDocumentMutation` in `sequenceNumber` order.
3. `baseline.pdf` and `working.pdf` remain intact on disk.
4. On next document open, `PdfEditViewModel` queries `revisionManager.findInterruptedSessions(documentId)` and shows a prominent recovery banner in `ReaderScreen`:
   - **Recover (`recoverSession(sessionId)`):** Restores `PdfEditSession` (including full Undo/Redo history back to `baseline.pdf`).
   - **Discard (`discardSession(sessionId)`):** Marks session `DISCARDED` and deletes the temporary session directory cleanly without touching the original PDF or committed revisions.

## 3. Revision & Room Consistency

When `saveWorkingRevision(sessionId)` commits:
1. `working.pdf` is validated with `PdfStructuralValidator` and copied to `filesDir/pdf_revisions/<documentId>/<revisionId>.pdf`.
2. `AnchorRemapper.remapDocumentData(...)` runs inside a single Room `withTransaction` updating `text_anchors`, `annotations`, `ink_strokes`, `document_bookmarks`, `vocabulary_captures`, `learning_notes`, `incremental_reading_items`, `imported_pdf_annotations`, and `reading_positions`.
3. `document_revisions` marks the revision `SAVED_WORKING` with its SHA-256 `outputFingerprint`.
4. `ocr_page_cache` entries belonging to older revisions are preserved or invalidated cleanly per revision ID (`revisionId`).
