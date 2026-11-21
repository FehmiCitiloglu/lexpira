# Anki Interoperability & APKG Evaluation

Date: 2026-11-20

## Verified Interoperability Delivered

Lexpira Phase 5 delivers tested, spec-compliant **Anki 2.1.54+ Headered Tab-Separated Text Exports** (`AnkiTextExporter`) alongside RFC 4180 **CSV** and **TSV** exports:

- **Basic (`#notetype:Basic`):** Maps `GUID`, `Front` (word + IPA + context), `Back` (contextual meaning, alternatives, synonyms, context, translation, document/page source), `Tags`.
- **Basic & Reversed (`#notetype:Basic (and reversed card)`):** Generates bidirectional cards without requiring custom Anki note types.
- **Cloze (`#notetype:Cloze`):** Maps `GUID`, `Text` (`{{c1::target::meaning hint}}`), `Back Extra` (meaning, translation, source reference), `Tags`. Ambiguous cloze items are skipped with explicit warnings rather than producing malformed clozes.
- **Update-Safe Re-imports:** `#guid column:1` assigns deterministic note GUIDs (`lexpira-<format>-<noteId>`) so repeated exports update existing Anki notes rather than duplicating them.
- **UTF-8 & Turkish Support:** Verified UTF-8 without BOM preserving `ğüşıöçĞÜŞİÖÇ`, quotes, commas, and multiline fields.

## Binary `.apkg` Evaluation & Deferral Decision

Per Phase 5 Section 28 and Rule 27:

> "An APKG is not just a renamed ZIP file. It requires compatible note, card, model, collection, and media structures. Only implement APKG if a verified, maintainable exporter is available or an adequately tested implementation can be built safely. If APKG export is implemented: Test with real Anki... If APKG cannot be implemented correctly, deliver tested CSV/TSV exports and document APKG as deferred."

- **Environment Check:** Anki Desktop (`anki`) is not installed in this build environment, so real Anki `.apkg` client import verification (zstd/anki21b `collection.anki21b` protobuf schemas vs legacy `collection.anki2` JSON `col.models` schema, media numbering, and duplicate import behavior) cannot be executed truthfully here.
- **Decision:** **`.apkg` binary export is explicitly DEFERRED.** Scheduling history is **not** claimed as portable to Anki via text files; full FSRS-6 scheduling states and review events are preserved in Lexpira's versioned JSON backup (`LearningBackupService`).
