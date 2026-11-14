# Phase 4 — dictionary and vocabulary progress

Historical checkpoint: 2026-11-13. This records the first integrated slice.
Current status: see `docs/PHASE_4_COMPLETION.md` (2026-11-14).
No device validation is claimed.

## Delivered

- New `feature:dictionary` module, reachable from the library and the reader's text
  selection toolbar. The dictionary action opens a scrollable offline sheet with
  an explicit English/Turkish lookup-language choice.
- Hilt wiring for the existing dictionary repository, pack manager and EN/TR
  normalizer/morphology. No new AI or network action is introduced.
- SAF import of self-describing Lexpira SQLite `.db` packs, with cancellable bounded
  copying (256 MiB), temporary-file cleanup and existing schema/metadata validation.
  Existing packs cannot be silently overwritten. Pack attribution/license text is
  visible in the vocabulary screen and lexical provenance is shown with definitions.
- Sense selection: definitions, available Turkish glosses, pronunciation IPA,
  sense-scoped synonyms and up to two sourced examples. No translations or dictionary
  entries are fabricated when a pack lacks them.
- Vocabulary persistence over the existing Room v4 schema: original selection,
  chosen lemma/sense, meaning, source sentence/page, alternatives, synonyms and
  provenance. Multiple occurrences of the same lemma remain separate records.
- When selection geometry is available on one page, saving creates an owned
  `RESEARCH_REFERENCE`, its text anchor and FTS entry in the **same Room transaction**
  as the vocabulary capture. Each capture gets its own anchor id. Duplicate capture
  ids cannot replace a prior capture or source anchor.
- Searchable vocabulary list with source-document titles, source-page navigation
  and confirmed removal. Missing/revoked source documents disable navigation.
  Removing a vocabulary item keeps its independently manageable research reference.
- Repeated quotes do not silently borrow the first occurrence's sentence: unknown
  offsets/context remain unknown while page-space geometry is retained. Multi-page
  selections use a source-page link without claiming a single-page semantic anchor.
- OEWN pack builder now emits the actual `PackManifest` field names, a discoverable
  `dict_pack.json` sidecar, a null monolingual target language, and capabilities based
  on the data it produced. Previously generated EN→EN packs must be regenerated.

## Verification

Commands run successfully:

```bash
./gradlew :app:assembleDebug testDebugUnitTest --console=plain --quiet
python3 -m unittest discover -s tools/dictionary-pack-builder -p 'test_*.py'
git diff --check
```

Android/JVM: **490 tests, zero failures/errors/skips** (473 baseline + 17 added).
Python builder: **1 passing test** using explicitly synthetic fixtures.

New coverage:

- 6 Room integration tests: persistence/provenance, duplicate-id protection,
  multiple occurrences, atomic anchor + FTS storage, rollback on source failure,
  dangling-anchor rejection, retained references, Turkish casing.
- 2 importer tests: real SQLite monolingual import through `ContentResolver`,
  duplicate/invalid import rejection and cleanup.
- 4 selection-context tests: unique/repeated text, unavailable text and cross-page anchors.
- 3 ViewModel integration tests: selected sense → persisted capture, foreign-sense
  rejection, duplicate save protection, actual entry language/provenance, and stale
  lookup completion after a newer selection/dismissal.
- 2 Compose tests under Robolectric: missing-pack guidance/navigation and explicit
  language choice. These are JVM UI tests, **not device instrumentation**.

Debug APK: `app/build/outputs/apk/debug/app-debug.apk`.

## Remaining scope and limitations

- No lexical corpus ships in this checkout. Import a separately generated pack;
  the old asset JSON is not an installed dictionary. Synthetic tests are never
  used as production dictionary data.
- OEWN is English-only. Turkish lookup UI/morphology does not supply Turkish data;
  bilingual senses require a suitably licensed pack with translations.
- The existing hover-to-word spike remains unchanged. Dwell/stable-target dictionary
  previews and hover-to-expanded-sheet integration are still pending.
- Contextual sense ranking, automatic document-language detection, structured AI
  translation, offline translation/OCR/model management and TTS are pending.
- Spaced repetition/flashcards are pending.
- Source navigation opens the stored page. Exact passage focusing and re-anchoring
  from the vocabulary UI remain to be implemented.
- The pack UI supports import and attribution; update/removal controls remain pending.
- S Pen targeting, real-device sheet/keyboard behavior, process restart on device,
  real OEWN corpus coverage and performance remain unverified. Follow
  `docs/testing/spen-device-test-plan.md` for hardware checks.
