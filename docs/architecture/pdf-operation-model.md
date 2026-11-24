# PDF Operation Model & Deterministic Undo/Redo (Phase 7 / Master Prompt §6)

Date: 2026-11-24

## 1. Typed Operation Hierarchy (`PdfDocumentMutation`)

All PDF document mutations are represented as Kotlin `@Serializable` sealed commands in `core/pdf-edit/src/main/java/com/lexpira/core/pdfedit/PdfEditContracts.kt` using explicit class discrimination (`mutationType`):

### Page-Tree Operations
- `AddPage(insertAtIndex, widthPoints, heightPoints, newStablePageId)`
- `DeletePage(pageIndices)`
- `DuplicatePage(sourcePageIndex, insertAtIndex, newStablePageId)`
- `MovePage(fromIndex, toIndex)`
- `RotatePage(pageIndices, deltaDegrees)` (`-90 | 90 | 180 | 270`)
- `InsertImagePage(insertAtIndex, imageFilePath, newStablePageId)`
- `InsertPagesFromDocument(sourceDocumentId, sourceFilePath, sourcePageIndices, insertAtIndex, newStablePageIds, sourcePassword)`
- `MergeDocuments(sources)`
- `SplitDocument(ranges)`

### Annotation & Object Operations (`EDIT` Mode)
- `AddAnnotation`, `UpdateAnnotation`, `DeleteAnnotation`
- `AddTextBox`, `UpdateTextBox`, `DeleteTextBox` (`FreeText`)
- `AddImageObject`, `UpdateImageObject`, `DeleteImageObject`
- `AddShapeObject`, `UpdateShapeObject`, `DeleteShapeObject` (`Square`, `Circle`, `Line`)

### Form & OCR Operations
- `UpdateFormField(fieldName, newValue, selectedOptions, checked)`
- `InsertOcrTextLayer(pageIndex, languageTag, forceOverwriteExistingText)`

Every mutation carries:
- `operationId: String` — unique idempotency/audit identifier persisted in `pdf_pending_operations`.
- `targetRevisionId: String` — optimistic concurrency guard checked against `session.workingRevision.id`.
- `targetStablePageId: String?` — stable identity anchor for single-page edits.

## 2. Why Baseline + Replay Undo/Redo?

PDF mutation is not trivially invertible at the binary byte level (for example, undoing a `DeletePage` or `InsertImagePage` cannot be computed by modifying the mutated PDF unless the deleted page streams and resources were preserved).

Instead, `DefaultPdfEditEngine` implements **deterministic baseline-replay Undo/Redo**:
1. At `openSession()`, `sourceFile` is copied to `baseline.pdf` alongside `working.pdf`.
2. Every applied `PdfDocumentMutation` is serialized into `pdf_pending_operations` with monotonic `sequenceNumber` and `status = APPLIED`.
3. Applying a new mutation after an undo marks any previously `UNDONE` redo tail as pruned (standard linear undo stack semantics).
4. **`undo(sessionId)`**: Marks the latest `APPLIED` operation as `UNDONE`, resets a fresh staged copy from `baseline.pdf` and `sourceRevision.pageIdentities`, and deterministically replays all remaining `APPLIED` operations in `sequenceNumber` order into `working.pdf` while recomputing exact `DocumentPageIdentity` state.
5. **`redo(sessionId)`**: Marks the earliest `UNDONE` operation back to `APPLIED` and executes it on top of `working.pdf` (updating `DocumentPageIdentity` and advancing the working revision ID).

### Advantages
- **100% lossless undo** of destructive operations like `DeletePage`, `RotatePage`, `MovePage`, and `AddImageObject`.
- **Survives process death:** Because `baseline.pdf` and `pdf_pending_operations` live on disk + Room, `undo()` and `redo()` continue working identically even after `recoverSession()` following an app restart (verified in `PdfEditMutationAndRevisionTest`).
- **Staged atomicity:** If any operation fails during execution or fails `PdfStructuralValidator`, the previous `working.pdf` remains intact and the operation is marked `FAILED` without corrupting the session.
