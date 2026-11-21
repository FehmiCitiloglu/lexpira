# Import, Export & Versioned Backup Architecture

## 1. UTF-8 CSV / TSV (`CsvTsvCodec`)

- RFC 4180 compliant quoting, `""` escaping, embedded newlines, Unicode, and Turkish characters (`ğüşıöçĞÜŞİÖÇ`).
- UTF-8 without BOM.
- Columns: `StableId, Deck, Word, Lemma, PartOfSpeech, SourceLanguage, TargetLanguage, ContextualMeaning, AlternativeMeanings, Synonyms, SourceSentence, TranslatedSentence, SourceDocument, SourcePage, LexicalSenseId, Tags, CardType`.
- Round-trip import (`DeckImportService.importDelimited`) skips duplicates by `StableId` and creates clean FSRS-6 `NEW` cards for imported entries.
- Never exports private PDF bytes or API credentials.

## 2. Anki Headered Text Export (`AnkiTextExporter`)

Conforms to Anki 2.1.54+ text import directives (`https://docs.ankiweb.net/importing/text-files.html`):

- `#separator:tab`, `#html:false`, `#deck:<name>` (for single-deck exports), `#notetype:Basic` / `#notetype:Basic (and reversed card)` / `#notetype:Cloze`, `#guid column:1`, `#tags column:4`, `#columns:...`.
- Cloze exports emit valid `{{c1::answer::hint}}` syntax and skip ambiguous notes with explicit warnings.
- Anki Import Guide is surfaced directly inside Learning Settings (`AnkiTextExporter.importGuideMarkdown()`).

## 3. Versioned Learning JSON Backup & Restore (`LearningBackupService`)

- Envelope: `format = "lexpira-learning-backup"`, `schemaVersion = 1`, `exportedAtMillis`, `schedulerVersion`.
- Includes: presets, decks, card templates, learning notes (with tags, user edits, and textual source references), study cards, FSRS `card_scheduling_states`, active `review_events`, and `learning_settings`.
- Excludes: API keys/credentials, SAF URIs (`content://`, `file://`), and PDF file bytes.
- Defenses verified by automated tests:
  - Pre-parse 32 MiB size limit (`MAX_BACKUP_BYTES`).
  - Rejects corrupted JSON, wrong format tokens, future `schemaVersion`, unsupported scheduler versions (e.g. `FSRS-7.0.0`), duplicate IDs, dangling card/state/event references, invalid FSRS memory states, and path-traversal strings (`../`, `file://`, `content://`).
  - Dry-run `validate(envelope)` preview report before restore.
  - Transactional Room restore (`db.withTransaction`) with `SKIP_EXISTING`, `MERGE_KEEP_HISTORY`, and `REPLACE_ALL` conflict policies.
