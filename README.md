# Lexpira

An offline-first academic PDF reader, annotation and research workspace for Android —
built for large-screen tablets and the Samsung S Pen, with an optional bring-your-own-key
AI provider (EVREN).

Designed for reading papers and textbooks: highlight, comment, take margin notes, build a
cross-document research notebook, look words up, and read a page without ever leaving it.
No account, no ads, no telemetry — all annotation and research data stays in a local Room
database, and AI features are off until you configure your own provider key.

## Feature status

| Phase | Scope | Status |
|---|---|---|
| 1 — Reader foundation | Multi-module app, PDF engine abstraction, continuous scroll + zoom, text selection, in-document search, reading-position persistence, 6 appearance presets, EVREN provider (BYOK, consent, dynamic model discovery, bounded retries) | ✅ implemented, 81 tests |
| 2 — Handwriting & ink | Jetpack Ink 1.0.0 stable ink engine (pressure/tilt brushes, highlighter, whole-stroke eraser, vector lasso + transform, undo/redo), PdfPageSpace stroke persistence (Room v2 + real migration), Read/Annotate modes, gesture state machine, dual PDF export with never-overwrite-source guard | ✅ implemented, device verification pending |
| 3 — Academic annotations & research | Unified annotation model (Room v3/v4), semantic text anchors with deterministic resolution and re-anchoring, text-aware highlights (per-line quads, overlap policy), threaded paragraph comments, margin notes with real layout algorithm, tags/collections/relationships, FTS4 search, research notebook + note editor, Markdown/JSON/PDF export, reversible undo history | ✅ implemented, 297 tests, device verification pending |
| 4 — Dictionary & language learning | Hover/selection dictionary, vocabulary book with anchor back-links, spaced repetition | 🔜 next |
| 5 — Premium polish | DeX + keyboard/mouse, split view, release engineering | 📋 planned |

**Honest status:** everything is verified by JVM unit tests (297 green as of Phase 3), but
all on-device behaviour — S Pen latency/gestures, ink rendering, PDF export on real files —
is **unverified**: no physical device was available on ADB during development. The device
test plan in `docs/testing/spen-device-test-plan.md` lists exactly what still needs
checking. Nothing in this repository claims device validation it does not have.

## Architecture

Kotlin · Jetpack Compose · Hilt · Room · DataStore · Coroutines/Flow · Kotlin Serialization
· AGP 9.4 / Kotlin 2.4 / compileSdk 37 / minSdk 28.

```
app/                     Application shell, navigation, DI entry points
core/common/             Shared primitives
core/designsystem/       Theme, typography, reusable UI
core/database/           Room entities, DAOs, migrations (v1 → v4), FTS4
core/document/           DocumentEngine abstraction + document models
core/pdf/                AndroidX PDF implementation, export services
core/input/              S Pen capability discovery and event decoding
core/ink/                Ink model, codec, coordinate spaces, history, lasso
core/annotation/         Unified annotation model, anchors, history, export
core/dictionary/         Morphology (EN/TR), dictionary packs, SQLite provider
core/security/           Keystore-backed credential storage
core/ai/{api,domain,provider-evren}  Capability-based AI provider architecture
feature/library/         Library and import (SAF + sharesheet)
feature/reader/          Reader, selection, annotation overlays
feature/annotate/        Ink authoring session, toolbar
feature/research/        Notebook, note editor, search, exports
feature/settings/        Reading/appearance settings
feature/ai-settings/     Provider configuration and consent
tools/                   Dictionary pack builder (OEWN → SQLite pack)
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
```

The English dictionary pack (`app/src/main/assets/dictionary/*.pack`) is generated data and
is intentionally not committed — rebuild it with
`python3 tools/dictionary-pack-builder/build_oewn_pack.py`.

## Privacy

- No analytics, no crash reporting, no network calls unless you explicitly invoke an AI
  action and have configured a provider key.
- API keys live in the Android Keystore, never in the database or logs.
- Annotations, notes and AI outputs are stored locally with provenance; local features
  never depend on the AI provider being configured.

## Documentation

- `docs/roadmap.md` — phase plan and current state
- `docs/PHASE_1_COMPLETION.md`, `docs/PHASE_2_COMPLETION.md`, `docs/PHASE_3_COMPLETION.md` — delivery reports
- `docs/testing/` — test results and the on-device verification plan
- `docs/architecture/` — subsystem design documents
- `docs/ux/` — interaction design
