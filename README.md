# Tomevo

An offline-first academic PDF reader, annotation and research workspace for Android —
built for large-screen tablets and the Samsung S Pen, with an optional bring-your-own-key
AI provider (EVREN).

Designed for reading papers and textbooks: highlight, comment, take margin notes, build a
cross-document research notebook, look words up, and read a page without ever leaving it.
No account, no ads or app-owned analytics — annotation and research data stays in a
local Room database. Cloud AI is off until you configure your own provider key.
Optional Google ML Kit language tools require a separate privacy opt-in: text/images
are processed on-device, while Google's SDK collects usage/performance diagnostics.

## Feature status

| Phase | Scope | Status |
|---|---|---|
| 1 — Reader foundation | Multi-module app, PDF engine abstraction, continuous scroll + zoom, text selection, in-document search, reading-position persistence, 6 appearance presets, EVREN provider (BYOK, consent, dynamic model discovery, bounded retries) | ✅ implemented, 81 tests |
| 2 — Handwriting & ink | Jetpack Ink 1.0.0 stable ink engine (pressure/tilt brushes, highlighter, whole-stroke eraser, vector lasso + transform, undo/redo), PdfPageSpace stroke persistence (Room v2 + real migration), Read/Annotate modes, gesture state machine, dual PDF export with never-overwrite-source guard | ✅ implemented, device verification pending |
| 3 — Academic annotations & research | Unified annotation model (Room v3/v4), semantic text anchors with deterministic resolution and re-anchoring, text-aware highlights (per-line quads, overlap policy), threaded paragraph comments, margin notes with real layout algorithm, tags/collections/relationships, FTS4 search, research notebook + note editor, Markdown/JSON/PDF export, reversible undo history | ✅ implemented, 297 tests, device verification pending |
| 4 — Dictionary & language learning | Stable hover/selection dictionary, contextual senses, EN/TR language detection, optional ML Kit OCR/translation, consented EVREN translation, offline TTS, vocabulary source navigation/repair, flashcards, pack/model management | ✅ implemented; physical S Pen verification pending |
| 5 — Premium polish | Read/Study modes, adaptive two-PDF workspace, keyboard/mouse commands, standard PDF sharing, optional AICore summaries, optimized release builds and privacy/license screens | ✅ implemented; owner device acceptance pending |

**Verification (2026-11-14):** debug and optimized preview APKs plus a release AAB
build; **520 JVM tests** and **4 Python tests** pass. Android Lint has no errors.
The optimized preview was checked on an API 37 emulator for adaptive split view,
pane-specific keyboard commands and PDF sharing. However,
physical S Pen behavior, ink latency and PDF export interoperability remain
**unverified**: no physical tablet was available on ADB. The device
test plans in `docs/testing/phase-5-device-checklist.md` and
`docs/testing/spen-device-test-plan.md` list exactly what still needs
checking. Nothing in this repository claims device validation it does not have.

## Architecture

Kotlin · Jetpack Compose · Hilt · Room · DataStore · Coroutines/Flow · Kotlin Serialization
· AGP 9.4 / Kotlin 2.4 / compileSdk 37 / minSdk 28.

```
app/                     Application shell, navigation, DI entry points
core/common/             Shared primitives
core/designsystem/       Theme, typography, reusable UI
core/database/           Room entities, DAOs, migrations (v1 → v5), FTS4, review schedules
core/document/           DocumentEngine abstraction + document models
core/pdf/                AndroidX PDF implementation, export services
core/input/              S Pen capability discovery and event decoding
core/ink/                Ink model, codec, coordinate spaces, history, lasso
core/annotation/         Unified annotation model, anchors, history, export
core/dictionary/         Morphology, packs, vocabulary/reviews, optional ML Kit/AICore
core/security/           Keystore-backed credential storage
core/ai/{api,domain,provider-evren}  Capability-based AI provider architecture
feature/library/         Library and import (SAF + sharesheet)
feature/reader/          Adaptive PDF workspace, shortcuts, selection, sharing, overlays
feature/annotate/        Ink authoring session, toolbar
feature/research/        Notebook, note editor, search, exports
feature/dictionary/      Lookup, translation, OCR sheet, vocabulary, flashcards, language settings
feature/settings/        Reading/appearance settings
feature/ai-settings/     Provider configuration and consent
tools/                   Dictionary pack builder and reproducible release checks
```

Design decisions and their trade-offs are documented rather than implied — see
`docs/architecture/` (annotation model, document anchors, comment threading, coordinate
mapping, gesture state machine, ink engine, AI provider system) and `docs/research/` for
engine/provider evaluation notes.

## Building

Requirements: JDK 17+, Android SDK with API 37 platform, Android Studio or the Gradle
wrapper.

```bash
./gradlew :app:assembleDebug     # debug APK
./gradlew test                   # all JVM unit tests
./gradlew :core:ink:test         # a single module
./gradlew :app:assembleSmoke    # optimized Tomevo Preview (separate app storage)
```

The preview APK is `app/build/outputs/apk/smoke/app-smoke.apk`. Version
`0.5.0-beta3-smoke` uses a debug certificate for device testing. Production upload
signing, exact dependency notices, store metadata and the repeatable release check
are documented in `docs/release/PLAY_RELEASE.md`. No Play submission has been made.

For a previously paired tablet, discover its current Wi-Fi address and port via
mDNS, or keep reconnecting while the script runs in the foreground:

```bash
./tools/connect-tablet.sh                       # automatic discovery and connection
./tools/connect-tablet.sh --install             # discover, build debug APK, install on tablet
./tools/connect-tablet.sh --install --watch     # install once, then keep reconnecting
./tools/connect-tablet.sh --watch               # keep connected; Ctrl+C to stop
./tools/connect-tablet.sh 34879                  # manual port, default IP 192.168.1.22
./tools/connect-tablet.sh 192.168.1.22:34879     # explicit IP and connection port
./tools/connect-tablet.sh --pair 192.168.1.22:PAIRING_PORT  # only if pairing is needed
```

The pairing port comes from **Pair device with pairing code**, and differs from
the connection port. ADB prompts for the pairing code; then rerun the script with
the main screen's connection port. Automatic discovery targets tablet serial
`R52XA02NSFK`; override with `TABLET_SERIAL` for another tablet. The script uses
the project's SDK and verifies the device is online. If connection fails and no
device is online, it restarts ADB once to refresh stale network discovery; it
does not restart ADB while another device is online. `--install` runs
`:app:assembleDebug` from the project root and installs the APK with `adb install -r`
on the selected tablet, checking its hardware serial before building and installing.
It preserves existing app data and stops if the build or installation fails.
With `--watch`, installation happens once per invocation, even after reconnections.
Flags can also be combined with a manual connection address. Wireless
debugging must stay enabled, and the network must allow device-to-device traffic.

Dictionary data is generated and is not included in this checkout. After obtaining
the Open English WordNet JSON source described in `docs/research/dictionary-data-sources.md`, build a pack:

```bash
python3 tools/dictionary-pack-builder/build_oewn_pack.py /path/to/oewn-json /path/to/output
python3 -m unittest discover -s tools/dictionary-pack-builder -p 'test_*.py'
```

Transfer the generated `dict_pack.db` to the Android device, then choose
**Library → Vocabulary → Import dictionary pack**. The `.db` is self-describing;
the generated `dict_pack.json` sidecar supports validation by local tooling but is
not required by the SAF import flow. Old packs declaring English as both source
and translation target must be regenerated with the current builder. OEWN provides
English definitions; this does not add an English–Turkish translation dataset.

## Privacy

- No app-owned analytics or crash reporting. Remote AI requires a configured provider
  and consent. Optional ML Kit processing has a separate opt-in; its SDK sends
  diagnostics to Google and may contact Google for model updates. Translation model
  downloads are explicit, Wi-Fi-only by default. See `docs/security/ai-data-privacy.md`.
- Optional English article summaries use the public AICore API with the same Google
  tools consent and an explicit processing/model-download preview. Device support
  is checked at runtime; there is no automatic cloud fallback.
- API keys live in the Android Keystore, never in the database or logs.
- Annotations, notes and AI outputs are stored locally with provenance; local features
  never depend on the AI provider being configured.

## Documentation

- `docs/roadmap.md` — phase plan and current state
- `docs/PHASE_1_COMPLETION.md`, `docs/PHASE_2_COMPLETION.md`, `docs/PHASE_3_COMPLETION.md` — delivery reports
- `docs/PHASE_4_COMPLETION.md` — Phase 4 implementation, verification and hardware limits
- `docs/PHASE_5_COMPLETION.md` — Phase 5 delivery and release verification
- `docs/release/PLAY_RELEASE.md` — artifacts, signing and publisher checklist
- `docs/testing/` — test results and the on-device verification plan
- `docs/architecture/` — subsystem design documents
- `docs/ux/` — interaction design
