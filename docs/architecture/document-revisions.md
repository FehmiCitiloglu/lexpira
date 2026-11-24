# Document Revisions & Non-Destructive Working Copies (Phase 7 / Master Prompt §7)

Date: 2026-11-24

## 1. Core Data-Safety Invariant

**Lexpira NEVER silently overwrites the original source PDF bytes.**

Every document imported into Lexpira receives an immutable `ORIGINAL` revision record (`document_revisions` table, Room v11) pinned to the source file's SHA-256 hash (`sourceFingerprint`) and initial `0 until pageCount` stable page identities (`document_page_identities`).

## 2. Revision State Machine

```mermaid
stateDiagram-v2
    [*] --> ORIGINAL: Document imported / migrated v10->v11
    ORIGINAL --> WORKING: openSession() copies baseline.pdf + working.pdf
    WORKING --> WORKING: applyMutation() / undo() / redo()
    WORKING --> SAVED_WORKING: saveWorkingRevision() + AnchorRemapper
    WORKING --> EXPORTED: exportCopyToSaf() / exportCopyToFile()
    WORKING --> RECOVERED: process restart -> recoverSession()
    RECOVERED --> SAVED_WORKING: commit recovered work
    WORKING --> DISCARDED: discardSession() deletes session dir
    RECOVERED --> DISCARDED: discardSession()
    SAVED_WORKING --> WORKING: subsequent editing session
```

## 3. Room v11 Persistence Tables

Migration `MIGRATION_10_11` (`core/database/src/main/java/com/lexpira/core/database/Migrations.kt`) adds six tables with foreign-key cascading where appropriate and losslessly backfills `ORIGINAL` revisions and page identities for all pre-existing `documents`:

1. **`document_revisions`**: `revisionId`, `documentId`, `parentRevisionId`, `revisionNumber`, `sourceFingerprint`, `outputFingerprint`, `operationSummary`, `pageIdentityMapJson`, `workingFileName`, `exportLocation`, `revisionState`, `createdAt`.
2. **`document_page_identities`**: `(documentId, revisionId, stablePageId)` -> `currentPageIndex`, `sourcePageId`, `sourceDocumentId`, `pageFingerprint`, `rotationDegrees`, `deleted`.
3. **`pdf_edit_sessions`**: `sessionId`, `documentId`, `sourceRevisionId`, `workingRevisionId`, `workingFileName`, `dirty`, `state` (`ACTIVE | INTERRUPTED | COMMITTED | DISCARDED`), `createdAt`, `updatedAt`.
4. **`pdf_pending_operations`**: Ordered mutation log (`sequenceNumber`, `operationType`, `payloadJson`, `status` = `PENDING | APPLIED | UNDONE | FAILED`, `resultRevisionId`, `errorMessage`, `createdAt`).
5. **`imported_pdf_annotations`**: Provenance table mapping third-party PDF annotations (`pdfAnnotationName`, `pdfFingerprint`, `rawSubtype`, `pageIndex`, `linkedAnnotationId`) to prevent duplicates on document reopen.
6. **`ocr_page_cache`**: Revision-scoped OCR text + word bounding boxes + reading order + `userCorrected` flag.

## 4. Storage Layout (App-Private)

```text
<filesDir>/
  pdf_edit_sessions/
    <sessionId>/
      baseline.pdf     # Immutable snapshot copied at openSession() for deterministic Undo/Redo replay
      working.pdf      # Current mutated PDF previewed and staged for export
  pdf_revisions/
    <documentId>/
      <revisionId>.pdf # Committed working revision snapshot saved on saveWorkingRevision()
```

- Opening a session copies `sourceFile` to both `baseline.pdf` and `working.pdf`.
- Every mutation writes to a sibling `.tmp` file, validates the result structurally (`PdfStructuralValidator`), and only then swaps it into `working.pdf`.
- If the process crashes or is killed by Android mid-session, `baseline.pdf`, `working.pdf`, `pdf_edit_sessions`, and `pdf_pending_operations` remain intact on disk. On next document open, `findInterruptedSessions(documentId)` surfaces a recovery banner offering **Recover** (`recoverSession(sessionId)`) or **Discard** (`discardSession(sessionId)`).

## 5. Concurrency & Stale Revision Protection

- `DefaultPdfEditEngine` holds a per-document `Mutex` (`ConcurrentHashMap<String, Mutex>`). Concurrent edit requests against the same `documentId` serialize cleanly.
- Every `PdfDocumentMutation` carries `targetRevisionId`. If a UI gesture emits a command targeting an older revision (`mutation.targetRevisionId != session.workingRevision.id`), `applyMutation(...)` rejects it immediately with an error instead of applying it to a shifted page index.
