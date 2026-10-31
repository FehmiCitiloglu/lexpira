# Lexpira — Roadmap

Product: premium academic PDF reader, research companion and language-learning app for
Samsung Galaxy Tab S10 Ultra (S Pen first). Offline-first, no account, no ads/analytics.

## Phase 1 — Native Reader Foundation + EVREN AI Provider + Samsung Capability Discovery ✅ (2026-10-27)

- Multi-module Android project (Kotlin, Compose, Hilt, Room, DataStore) building and
  passing 81 unit tests.
- AndroidX PDF engine behind `DocumentEngine` abstraction: import (SAF + Sharesheet),
  continuous scroll, zoom, page navigation, text selection, in-document search,
  reading-position persistence, password/corruption/permission-revocation handling.
- Reading appearance engine with 6 Foxit-style presets (pixel-level luminance-aware
  engine + live-viewer duotone filter; limitations documented).
- S Pen foundation: capability discovery (observed-only), event decoding (pressure,
  tilt, orientation, distance, buttons, eraser, history), gesture arbitration state
  machine, hover-to-word technical spike (local-only, never guesses words).
- AI provider architecture (capability-based, no-AI first-class) + full EVREN adapter:
  BYOK Keystore credentials, dynamic model discovery, terms review/explicit consent,
  documented error/quota contract, bounded retries.
- "Explain selected word" end-to-end feature with consent preview and privacy controls.
- See `docs/PHASE_1_COMPLETION.md` for details and `docs/testing/phase-1-results.md`
  for evidence.

## Phase 2 — Handwriting & Annotations ✅ implemented (2026-10-27, device verification pending)

See `docs/PHASE_2_COMPLETION.md`. Delivered: native ink engine on Jetpack Ink 1.0.0
stable (low-latency authoring, pressure/tilt brushes, highlighter, whole-stroke
eraser, vector lasso + transforms, undo/redo), PdfPageSpace stroke persistence
(Room v2 + real migration), Read/Annotate modes with the formal gesture state machine,
floating academic toolbar, and dual PDF export (vector paths / appearance stamps) with
a never-overwrite-source guard.

Deferred from Phase 2 (prerequisites for Phase 3 work): partial-stroke (split) eraser,
TEXT_HIGHLIGHT/TEXT_COMMENT annotation types (schema v3), and the full hardware
validation script (`docs/testing/spen-device-test-plan.md` — device dropped off
wireless ADB before the session; all device items UNVERIFIED).

## Phase 3 — Academic Annotations & Research Workspace ✅ implemented (2026-10-28)

See `docs/PHASE_3_COMPLETION.md`. Delivered: unified annotation model (Room v3 +
real 1→2→3 migrations), semantic text anchors with deterministic resolution and
user-driven re-anchoring, text-aware highlights (multi-line quads, overlap policy),
Medium-style paragraph comments with local threads, academic margin notes with a real
layout algorithm, tags/collections/relationships, FTS4 research search, research
notebook + note editor, Markdown/JSON exports (validated) + PDF text-mark export
(highlights exact; underline/strikeout documented approximations), reversible undo
history, and the EVREN "save explanation as research note" workflow.

## Phase 4 — Contextual Dictionary & Language Learning (next)

- Hover/selection dictionary: dictionary senses, translations, example sentences
  (EVREN-powered, cached locally with provenance).
- Vocabulary book: save words with source sentences and `DocumentAnchor` back-links.
- Flashcards (spaced repetition) over saved vocabulary.
- Tureng-style bilingual sense listing; per-document language detection.

## Phase 5 — Premium Polish & Release Engineering

- Read/Study modes, DeX + keyboard/mouse optimization, split view (two documents).
- On-device models where public APIs allow (ML Kit translate/OCR, AICore GenAI —
  see `docs/research/galaxy-ai-public-api-matrix.md`).
- Optional open-in-Samsung-Notes export via documented share intents.
- Play Store preparation: R8, licensing report, privacy policy, BYOK disclosure,
  accessibility pass.

## Standing constraints (all phases)

- Offline-first; AI optional and user-controlled; no whole-document uploads.
- No GPL/AGPL dependencies without an explicit licensing decision.
- Evidence-based capability claims only; hardware features marked unverified until
  tested on a real device.