# Lexpira — Roadmap

Product: premium academic PDF reader, research companion and language-learning app for
Samsung Galaxy Tab S10 Ultra (S Pen first). Offline-first, no account, no ads or app-owned analytics. Optional ML Kit SDK diagnostics require explicit privacy opt-in.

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

## Phase 4 — Contextual Dictionary & Language Learning ✅ implemented (2026-11-14)

Delivered stable hover/selection dictionary lookup; contextual sense evidence and
EN/TR language detection; optional on-device OCR and Google Translate with explicit
privacy opt-in/model downloads; previewed, structured EVREN translations; offline
Android TTS; vocabulary with semantic source anchors and repair; persistent flashcard
scheduling; dictionary pack import/update/removal and language-cache controls.
Room v5 adds review schedules with a tested 4→5 migration. Debug build, **511 JVM
tests** and **1 Python builder test** pass. Physical S Pen checks remain pending.
See `docs/PHASE_4_COMPLETION.md` for verified behavior and limitations.

## Phase 5 — Premium Polish & Release Engineering ✅ implemented (2026-11-14)

Delivered Read/Study modes; isolated two-document sessions with wide split layout
and narrow tabs; keyboard commands and Ctrl+wheel zoom; standard read-only PDF
sharing for Samsung Notes or other installed receivers; optional capability-checked
English AICore summaries; accessible overflow controls; in-app privacy/license pages.
Release and preview builds enable R8/resource shrinking, exact dependency notice
gating and optional environment-based upload signing. Version: **0.5.0-beta1**.

**520 JVM tests**, **4 Python tests**, Android Lint (0 errors), optimized APK/AAB
builds and 64-bit native 16 KiB alignment checks pass. The preview app has separate
storage and was exercised on an API 37 emulator. Physical S Pen/DeX/accessibility
acceptance belongs to the owner's later device session; actual AICore inference
requires supported hardware. Play publication needs the publisher's real contact,
public privacy policy, upload signing and store declarations.
See `docs/PHASE_5_COMPLETION.md`, `docs/release/PLAY_RELEASE.md` and
`docs/testing/phase-5-device-checklist.md`.

## Phase 6 — Advanced PDF Editing & Document Intelligence ⏳ planned

Master prompt: `docs/prompts/phase6-advanced-pdf-editing-documentation-intelligence.md`
(scheduled in the active `next-phase` execution plan as **Faz 7** in
`docs/implementation_plan.md` and `docs/task.md`).

Scope: separate `PdfEditEngine` mutation layer (Apache-2.0/MIT candidates evaluated
alongside AndroidX PDF; no GPL/AGPL without licensing decision), non-destructive
document revisions and staged Safe Save / Save As, `DocumentPageIdentity` and
academic anchor remapping, Page Organizer (`PAGES` mode), PDF Merge & Split,
bidirectional standard PDF annotation interoperability (Acrobat/Foxit import &
export), `FreeText` text box & safe object/image editing (`EDIT` mode), AcroForm
filling, honest existing-text editing feasibility, document-level OCR & verified
searchable PDF text layer, encryption/signature awareness, and strict ban on fake
redaction.

## Phase 7 — Multi-Provider AI Research Assistant, Hybrid RAG & Semantic Knowledge Engine ⏳ planned

Master prompt: `docs/prompts/phase7-multi-provider-ai-research-assistant-semantic-knowledge-engine.md`
(merged with AI 2.0 & multilingual OCR in the active `next-phase` execution plan as
**Faz 8** in `docs/implementation_plan.md` and `docs/task.md`).

Scope: provider-independent multi-provider AI architecture (preserving EVREN,
OpenAI, Anthropic, Gemini, Ollama/LM Studio LAN and custom endpoints with isolated
Keystore credentials), composable capability interfaces, SSE streaming, per-task
model routing and privacy-aware fallback policies (`LOCAL_ONLY`, etc.), layout-aware
semantic chunking, profile-isolated `EmbeddingEngine` & `VectorIndex`, Hybrid RAG
(BM25/FTS + Dense + RRF + optional reranking), verified `AcademicCitationEngine`
with PDF source navigation, supporting-pane Ask PDF UX, multi-document comparison,
hierarchical long-document summarization, BYOK vision & Socratic reading, prompt
injection defenses, and reproducible RAG evaluation metrics.

## Phase 8 — Production Hardening, Samsung Optimization & Store Release ⏳ planned

Master prompt: `docs/prompts/phase8-production-hardening-samsung-optimization-store-release.md`
(scheduled in the active `next-phase` execution plan as **Faz 10** in
`docs/implementation_plan.md` and `docs/task.md`, following unified `.tomevo-backup`
and BYOS sync in **Faz 9**).

Scope: full feature inventory audit and P0/P1 release quality gates, Jetpack
Macrobenchmark & Baseline Profiles, large PDF (up to 1,000 pages) and S Pen
low-latency optimization, full Samsung S Pen Air Actions motion gestures
(`swipe_up` / `swipe_down` / `swipe_left` / `swipe_right` / circular gestures in
`spen_remote_actions.xml` + `SpenAirActionBridge`), Samsung DeX & Material 3 adaptive UX audit, TalkBack /
keyboard / alternative-input accessibility audit, multi-provider AI / RAG / FSRS
regression & public Galaxy AI capability audit, Android security hardening, 16 KiB
native ELF alignment check, Google Play (API 36+ & AI-Generated Content Policy) and
Samsung Galaxy Store readiness, GitHub Actions release CI, and physical Samsung
Galaxy Tab S10 Ultra acceptance (no automatic store publishing without explicit
owner approval).

## Active `next-phase` Execution Plan (Faz 1–10)

The `.agents/skills/next-phase/SKILL.md` workflow executes phases sequentially from
`docs/task.md` and `docs/implementation_plan.md` (and automatically loads any linked
`docs/prompts/phase*.md` master prompt):

- **Faz 1** ✅ — Core Stabilization, Hidden Gems, Localization & Privacy Alignment
- **Faz 2–6** ⏳ — Reader 2.0, Library/Bibliography & Split Workspace 2.0, Research Workspace 2.0, S Pen & Ink 2.0, Unified FSRS-6 Ecosystem & Image Occlusion
- **Faz 7** ⏳ — ChatGPT Phase 6: Advanced PDF Editing & Document Intelligence
- **Faz 8** ⏳ — AI 2.0 + ChatGPT Phase 7: Multi-Provider AI Research Assistant & Hybrid RAG
- **Faz 9** ⏳ — Unified `.tomevo-backup` (ZIP) & Accountless Sync (BYOS)
- **Faz 10** ⏳ — ChatGPT Phase 8: Production Hardening, Samsung Optimization & Store Release

## Standing constraints (all phases)

- Offline-first; AI optional and user-controlled; no whole-document uploads.
- No GPL/AGPL dependencies without an explicit licensing decision.
- Evidence-based capability claims only; hardware features marked unverified until
  tested on a real device.
