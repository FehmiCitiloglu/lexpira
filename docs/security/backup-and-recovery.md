# Lexpira / Tomevo — Data Integrity, Backup & Recovery Audit

**Date:** 2026-11-26
**Database Schema:** Room `v13` (`LexpiraDatabase`)

---

## 1. Critical User Data Persistence Inventory

| Data Asset | Durable Store | Source Protection / Integrity Guarantee |
|---|---|---|
| **Imported PDFs** | `filesDir/documents/<id>.pdf` (copied) or persistable SAF URI (referenced) | Source PDF bytes are never mutated in place. Revoked SAF URIs set `accessRevoked = true` and surface a clear recovery error instead of crashing. |
| **Working PDF Revisions & Pending Edits** | `document_revisions`, `document_page_identities`, `pdf_edit_sessions`, `pdf_pending_operations` + `filesDir/pdf_revisions/` | Staged writes to temp files + independent PDFBox structural validation before promotion. Interrupted sessions are detected via `findInterruptedSessions(docId)` and offered for recovery or clean discard on reopen. |
| **Ink Strokes & Brush Presets** | `ink_strokes` (`StrokeCodec` binary v1 BLOBs), `ink_brush_presets` | Stored in `PdfPageSpace` (points); zoom/pan/rotation-independent; remapped by `stablePageId` on page edits. |
| **Text Highlights, Comments, Margin Notes, Research Notes, Matrices, Concepts** | `annotations`, `text_anchors`, `anchor_history`, `comment_threads`, `comments`, `tags`, `collections`, `annotation_relations`, `synthesis_matrices`, `figure_excerpts`, `research_concepts` | Deleted PDF pages preserve quoted text and mark anchors `ORPHANED` with an explicit in-app re-anchor flow — research notes are never silently dropped. |
| **Vocabulary & FSRS-6 Study History** | `vocabulary_captures`, `learning_notes`, `study_cards`, `card_review_states`, `review_events`, `scheduler_presets`, `incremental_reading_items` | `review_events` is append-only; deleting a source PDF preserves `learning_notes`, `study_cards`, and `review_events` intact. |
| **AI Provider Configuration** | DataStore `UserPreferences` + Room `ai_provider_connections` / `ai_task_routes` | Non-secret config backed up cleanly; API secrets remain Keystore-only. |

---

## 2. Unified Workspace Backup (`.tomevo-backup`) Verification

- **Format:** Versioned ZIP archive (`manifest.json` with SHA-256 checksums for every entry, `library_metadata.json`, `ink_strokes.json`, `research.json`, `learning.json`, `ai_config.json`, `excerpts/`, optional `pdfs/`).
- **Encryption:** Optional passphrase-derived AES-256-GCM (PBKDF2WithHmacSHA256) authenticated encryption.
- **Defenses Verified (`UnifiedWorkspaceBackupTest`):**
  - Encrypted and unencrypted full round-trip fidelity (documents, metadata, shelves, bookmarks, ink, annotations, synthesis matrices, figure excerpts, FSRS cards & review events, AI routes).
  - Hard assertion that API keys / Keystore secrets are absent from every archive entry.
  - Path-traversal entry rejection (`../evil.txt` rejected before extraction).
  - Dry-run inspection report before mutating local state.
  - Conflict policies: `SKIP_EXISTING`, `MERGE_NEWEST`, and `REPLACE_ALL`.
  - Corrupted archive / wrong passphrase / interrupted restore leaves existing database untouched (transactional staging).

---

## 3. Accountless BYOS Sync (SAF Folder & HTTPS WebDAV) Verification

- **Architecture:** Append-only per-device JSONL delta logs (`device-<installUuid>.jsonl`) with Hybrid Logical Clock (`HLC`) timestamps (`sync_changelog`, `sync_peer_state`).
- **Deterministic Conflict Resolution (`ByosSyncConflictTest`):**
  - Two virtual devices editing notes, ink strokes, and FSRS reviews concurrently converge deterministically.
  - `review_events` merge idempotently by `eventId`, followed by `Fsrs6Scheduler.replayHistory` so zero review history is ever lost or double-applied.
  - Background `WorkManager` sync respects `requiresBatteryNotLow = true` and optional unmetered Wi-Fi constraint (`byosWifiOnly = true`) for WebDAV.

---

## 4. Failure & Recovery Matrix

| Scenario | Verified Behavior | Evidence |
|---|---|---|
| **Process death during PDF edit** | Pending operations & working copy persist in `pdf_edit_sessions` / `pdf_pending_operations`; recovered on reopen | `DefaultPdfEditEngineTest` |
| **Process death during reader session** | Reading position (`pageIndex`, `pageOffsetFraction`, `zoom`) and reading session flushed on `ON_STOP` & viewport settle | `ReaderInteractionRegressionTest` |
| **SAF write failure / low storage** | Staged file write fails cleanly before promoting; temp files removed in `finally`; never claims atomic SAF transactions | `PdfEditEngine` & `UnifiedPdfExportServiceTest` |
| **Revoked document URI** | `DefaultDocumentRepository.resolveSource` catches `SecurityException`/unreadable stream, flags `accessRevoked = true`, returns `AppError.PermissionRevoked` | `DocumentRepositoryTest` |
| **App upgrade (`v1 → v13`)** | Full incremental Room migration chain executes without data loss; all 13 schema JSON snapshots verified | `Migration12To13Test` + `Migration*Test` |
| **Corrupted / wrong-password `.tomevo-backup`** | Fails authentication/SHA-256 check prior to DB mutation; live workspace untouched | `UnifiedWorkspaceBackupTest` |
