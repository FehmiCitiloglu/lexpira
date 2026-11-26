# Lexpira / Tomevo — Galaxy AI & On-Device Intelligence Capability Audit

**Date:** 2026-11-26
**Runtime Probe Implementation:** `core/ai/domain/src/main/java/com/lexpira/core/ai/domain/RuntimeAiCapabilityProbe.kt`
**Unit Test:** `core/ai/domain/src/test/java/com/lexpira/core/ai/domain/RuntimeAiCapabilityProbeTest.kt`
**Prior Research Basis:** `docs/research/galaxy-ai-public-api-matrix.md`

> **Policy:** Lexpira **never** uses private Samsung services, undocumented Galaxy AI intents, hidden APIs, or accessibility scraping. Read-only ADB inspection of the owner's connected Samsung Galaxy Tab S10 Ultra (`SM-X920`, Android 16 / API 36, One UI 8.5 `80500`) confirmed `com.samsung.android.aircommandmanager`, `com.samsung.android.service.aircommand`, and `com.samsung.android.aicore` (not `com.google.android.aicore`) are present on-device. Because interactive on-device AI/S Pen acceptance tests were intentionally not run during the user's active session, **`SUPPORTED_AND_TESTED` is not claimed for any hardware capability**.

---

## Public API & Runtime Capability Classification

| Capability | Public API Surface | Runtime Discovery Implemented | Classification (2026-11-26) | Notes |
|---|---|---|---|---|
| **Samsung Galaxy AI (Note Assist, Writing Assist, Drawing Assist, Samsung Translate/Summarize)** | **None** — no public third-party Samsung SDK exists on `developer.samsung.com`; Samsung Neural SDK was withdrawn from third parties. | Explicit non-claim entry in `RuntimeAiCapabilityProbe` | `API_UNAVAILABLE` | Lexpira remains 100% useful without Galaxy AI via its independent offline & multi-provider AI architecture. |
| **Samsung S Pen Air Command Radial Menu** | **None** — no third-party registration API. | N/A | `API_UNAVAILABLE` | Users can pin Tomevo manually in One UI settings. |
| **Samsung S Pen Remote Actions (Air Actions)** | Public `com.samsung.android.support.REMOTE_ACTION` XML v1.2 + standard Android `KeyEvent` delivery (`app/res/xml/spen_remote_actions.xml`, 8 gestures). | `SpenAirActionBridge.inspectCapabilities()` + `RuntimeAiCapabilityProbe` | `PUBLIC_API_AVAILABLE_NOT_TESTED` (Samsung) / `DEVICE_UNSUPPORTED` (non-Samsung) | Safe zero-crash fallback on non-Samsung devices; default-off in One UI until enabled by user or Samsung `enable_key`. |
| **ML Kit Text Recognition v2 (On-Device OCR)** | `com.google.mlkit:text-recognition` (+ optional Latin/CJK/Devanagari/Japanese/Korean scripts). | `RuntimeAiCapabilityProbe` + explicit consent gate | `PUBLIC_API_AVAILABLE_NOT_TESTED` | Runs on-device behind default-off Google Tools consent; `MlKitInitProvider` removed from manifest. |
| **ML Kit On-Device Translation & Language ID** | `com.google.mlkit:translate`, `com.google.mlkit:language-id`. | `RuntimeAiCapabilityProbe` + model download manager | `PUBLIC_API_AVAILABLE_NOT_TESTED` | 50+ languages offline after explicit consent & model download; official Google Translate badge preserved unmodified. |
| **ML Kit GenAI Summarization (AICore / Gemini Nano)** | `com.google.mlkit:genai-summarization` (beta). | `LocalSummaryService.checkAvailability()` (`checkFeatureStatus()`) + determinate download progress UI | `PUBLIC_API_AVAILABLE_NOT_TESTED` | Strictly device-gated (AICore hardware); English 401–12,000 chars only; zero silent cloud fallback. |
| **Android `ACTION_PROCESS_TEXT` & Sharesheet** | Standard Android `Intent.ACTION_PROCESS_TEXT` & `Intent.ACTION_SEND` (`SystemTranslateLauncher`). | `PackageManager.queryIntentActivities` in `RuntimeAiCapabilityProbe` | `PUBLIC_API_AVAILABLE_NOT_TESTED` | Sanctioned OS bridge allowing users to invoke any installed AI/translation app on selected text. |
