# Phase 4 — contextual dictionary and language learning

Date: 2026-11-14. Status: **implementation complete; physical S Pen validation pending**.
This supersedes the historical `PHASE_4_PROGRESS.md` checkpoint. No claim is made
that JVM or emulator tests establish physical pen latency, palm rejection or tablet UX.

## Delivered product flows

1. **Hover and selection lookup.** A 300 ms stationary dwell, 8 px movement tolerance,
   cancellation tokens and viewport/mode invalidation prevent stale hover results.
   The preview shows a local definition and opens the dictionary sheet. Hover respects
   the reading preference; annotations retain their input ownership. Selection and OCR
   words share the same explicit dictionary UI.
2. **Sense-based dictionary.** Pack-backed entries include sourced definitions,
   available bilingual glosses, sense-specific synonyms/examples and pronunciation IPA.
   Transparent lexical-overlap evidence labels senses as possible or unknown, without
   inventing numeric confidence. English/Turkish detection is optional, with manual
   language override and no network inference fallback.
3. **Optional Google language tools.** Bundled Latin-script OCR renders one requested
   PDF page (maximum 2000 px long edge), maps recognized word bounds back to PDF points
   and enables local lookup/hover. Google Translate performs on-device EN↔TR word and
   sentence translation after an explicit Turkish model download. English is the built-in
   pivot. Download/delete controls, Wi-Fi-only preference and cache clearing are exposed
   in Vocabulary. Private OCR/translation caches are bounded to 48 records.
4. **Explicit privacy opt-in.** Google tools default to disabled. Automatic SDK provider
   initialization is removed; the SDK initializes manually only after consent and an
   enabled operation. The application explains Google's diagnostic metrics and model
   update traffic and links to its privacy documentation. Turning tools off blocks new
   operations; it does not claim to stop diagnostics from an SDK already initialized.
   This exception to the original no-telemetry policy was explicitly approved by the
   project owner on 2026-11-14. Dictionary packs, speech and cards remain usable without it.
5. **Structured EVREN translation.** An exact, scrollable request preview precedes every
   send. Existing cloud enablement, selected-text-only settings, provider credentials
   and terms remain enforced. JSON output is bounded and checked against supplied sense
   ids/allowed certainty labels. AI interpretation and machine translation are saved
   with their own provenance, separate from published dictionary facts. AI caching is
   document-scoped and written only with remembered consent.
6. **Offline pronunciation.** Android TTS selects a voice explicitly marked as not
   requiring network access. Missing/initializing engines and missing offline voices
   produce a user-readable state. Clients stop/shut down with their composable owner.
7. **Vocabulary and source repair.** Captures preserve the exact word, sentence, meaning,
   translations and provenance. Source anchors, notebook references and FTS rows are
   atomic. Navigation validates saved text before using geometry, waits for PDF content
   loading and focuses the original passage when possible. Ambiguous/moved text opens
   the source page with a repair action. Native selection and OCR words can repair a
   source, with word/document validation and anchor history.
8. **Flashcards and persistence.** Reveal-before-grade cards expose Again/Hard/Good/Easy.
   A bounded SM-2-style schedule stores due times, repetitions, ease and lapses. New cards
   are due immediately; Again returns after ten minutes. Duplicate/early grading is
   rejected transactionally. Room v5 adds review state with a tested 4→5 migration and
   deletion cascade while retaining prior vocabulary and Phase 1–3 data.
9. **Pack lifecycle.** Users can import, update or remove a local SQLite pack. Schema,
   metadata and supported format are validated. Updates retain the previous version on
   failure; saved vocabulary remains when a pack is removed. Attribution/license details
   are visible. The OEWN builder emits an installable monolingual manifest.

## Verification

Successful commands:

```bash
./gradlew :app:assembleDebug testDebugUnitTest --console=plain --quiet
python3 -m unittest discover -s tools/dictionary-pack-builder -p 'test_*.py'
git diff --check
```

**511 JVM tests: 0 failures, errors or skips.** One Python builder test also passes.
Coverage includes real Room migrations/persistence/FKs/rollback, source resolution and
repair, duplicate grade protection, scheduler boundaries, OCR coordinate mapping,
hover dwell/jitter/cancellation, SDK consent gates, AI privacy/candidate validation/cache
isolation, importer integrity, selection ambiguity and Compose dictionary interactions.

API 37 emulator checks use a synthetic one-page PDF, never private or production data:

- Application startup, library import and actual PDF rendering.
- Disabled-by-default Google tools and explicit privacy dialog/activation.
- Actual Latin OCR recognized the PDF words and preserved their source sentence.
- OCR word → dictionary lookup with automatic English detection and a missing-pack state.
- Downloaded Turkish model translated `bank` to `banka` and the containing sentence
  on-device, with the official Google Translate badge.
- Saved that machine interpretation with its source/provenance and observed one due
  review. Force-stop/restart retained the word, consent and downloaded model state.
- Revealed the flashcard meaning, selected Good, and observed the due count change
  from one to zero. Saved words still retained their source sentence and attribution.
- Opened the saved OCR source from Vocabulary after restarting/updating the app;
  the reader resolved it to `Saved vocabulary passage` rather than the repair fallback.

Debug APK: `app/build/outputs/apk/debug/app-debug.apk`. It includes unoptimized bundled
OCR/native libraries; debug size is approximately 192 MiB. Release ABI/R8/packaging
optimization belongs to Phase 5.

## Limits and remaining validation

- No physical S Pen device is connected. Dwell feel, hover targeting, palm rejection,
  DeX behavior and real-tablet performance still need the hardware checklist in
  `docs/testing/spen-device-test-plan.md`. Existing PDF-export interoperability checks
  also remain pending from Phases 2–3.
- EVREN live inference is not exercised without a configured user key. Its translation
  contract/privacy/cache paths are covered by fake-provider and existing HTTP tests.
- No dictionary corpus is fabricated or bundled in this checkout. Import a licensed
  pack. OEWN supplies English meanings; Turkish dictionary glosses require an actual
  bilingual dataset. Machine translations remain explicitly labeled.
- OCR is Latin-script only; recognition and sentence splitting can be imperfect on
  scans, columns or unusual layouts. The word list exposes the recognized text rather
  than pretending it is authoritative PDF extraction.
- Offline speech depends on installed device voices. Model download failures leave
  reading, dictionary packs and vocabulary functional.
- A changed/ambiguous source with insufficient geometry requires user repair; the app
  does not silently attach an unrelated passage.

## Primary implementation references

- [Google ML Kit Android translation](https://developers.google.com/ml-kit/language/translation/android)
- [ML Kit text recognition](https://developers.google.com/ml-kit/vision/text-recognition/v2/android)
- [ML Kit manual initialization](https://developers.google.com/android/reference/com/google/mlkit/common/MlKit)
- [ML Kit privacy](https://developers.google.com/ml-kit/terms#privacy) and [Android disclosure](https://developers.google.com/ml-kit/android-data-disclosure)
- [Google Translate attribution requirements](https://docs.cloud.google.com/translate/attribution)
- [Android TextToSpeech](https://developer.android.com/reference/android/speech/tts/TextToSpeech)

Official Google Translate badge source:
`https://docs.cloud.google.com/static/translate/images/google-translate-attribution.zip`,
`png/color-regular@3x.png`, included unmodified on a light background.
