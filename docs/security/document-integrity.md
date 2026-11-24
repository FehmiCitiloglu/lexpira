# Document Integrity, Encryption, Digital Signatures & Redaction Policy (Phase 7 / Master Prompt §§24–25)

Date: 2026-11-24

## 1. Access & Encryption Enforcement (`PdfBoxSignatureInspector`)

Lexpira strictly respects ISO-32000 encryption dictionaries and owner `AccessPermission` flags. **It never bypasses password requirements or owner restrictions.**

| `PdfAccessState` | Trigger Condition | Lexpira Behavior |
|---|---|---|
| `UNPROTECTED` | `doc.isEncrypted == false` | Full editing permitted (subject to signature warnings). |
| `PASSWORD_REQUIRED` | `InvalidPasswordException` thrown on open | Editing blocked; prompts user for password. |
| `OPENED_WITH_PERMISSIONS` | Opened with password AND at least one of `canModify`, `canModifyAnnotations`, or `canFillInForm` is true | Permits only the operations allowed by `AccessPermission`; individual mutators (`PdfBoxPageMutator`, `PdfBoxAnnotationCodec`, `PdfBoxObjectEditor`, `PdfBoxFormEditor`, `PdfBoxOcrLayerWriter`) enforce fine-grained checks (`canAssembleDocument`, `canModifyAnnotations`, `canFillInForm`, `canModify`). |
| `EDITING_NOT_ALLOWED` | Opened with user password, but owner denied all modification/annotation/form permissions | Read-only mode; editing sessions rejected with explicit banner explaining owner restrictions. |
| `UNSUPPORTED_ENCRYPTION` | Unsupported/corrupted security handler | Read-only / rejected cleanly with diagnostic message. |

## 2. Cryptographic Digital Signature Awareness

`PdfBoxSignatureInspector` scans `doc.signatureDictionaries` and `AcroForm` `PDSignatureField`s to extract:
- `fieldName`, `signerName` (`/Name`), `reason` (`/Reason`), `location` (`/Location`), `signDateMillis` (`/M`), `subFilter` (`/SubFilter`), and `coversWholeDocument` (from `/ByteRange` compared against file byte length).

When `isDigitallySigned == true`:
1. `ReaderScreen` displays a prominent **Digitally Signed PDF Warning Banner** listing the signer name(s).
2. Editing operations explicitly warn that modifying or re-saving the PDF **invalidates existing cryptographic digital signatures**.
3. Original signed source bytes are **never** overwritten silently; exports produce a separate copy so the original signed PDF remains legally and cryptographically intact.

## 3. Strict Anti-Fake Redaction Policy

**Policy: Lexpira does NOT offer "Secure Redaction" in Phase 7.**

Drawing a black opaque rectangle annotation or filled black shape over PDF text **does NOT remove underlying text operators, glyphs, vector paths, embedded metadata, thumbnails, or incremental update history**. Any text extractor (`PDFTextStripper`, `pdftotext`, or simple copy-paste) trivially extracts text hidden beneath a black box.

Because true ISO-32000 secure redaction requires:
- Parsing and slicing content-stream glyph runs, XObjects, images, and form streams intersecting the redaction rect,
- Scrubbing XMP metadata, Document Info, thumbnails, and incremental xref history,
- Verifying post-redaction extraction returns zero redacted substrings,

Lexpira **refuses to ship fake black-box redaction**. Shapes (`Square`, `Circle`, `Line`) are explicitly labeled as visual drawing annotations only, never redaction.

## 4. Academic Data Integrity Invariants

1. **Zero Silent Cascade Loss:** `AnchorRemapper` uses Room `@Update` and `@Upsert` (never `INSERT OR REPLACE` on parent rows) so updating `annotations` or `learning_notes` during page remapping **never** triggers SQLite `ON DELETE CASCADE` on `text_anchors`, `comment_threads`, `study_cards`, or `card_scheduling_states`.
2. **Page Deletion Never Deletes Research or FSRS History:** Deleting a PDF page warns with exact affected counts (`analyzeDeletionImpact`), preserves verbatim quotes and comments, flags affected anchors `startPageIndex = -1` (`ORPHANED_PAGE_DELETED` in `anchor_history`), and preserves all `vocabulary_captures`, `learning_notes`, `study_cards`, and `card_scheduling_states` intact.
3. **Stale Command Rejection:** Mutations carrying an outdated `targetRevisionId` are rejected immediately before touching disk.
