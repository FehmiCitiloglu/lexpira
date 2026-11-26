# Lexpira / Tomevo — AI Model Routing, Fallback & Privacy Validation

**Date:** 2026-11-26
**Implementation:** `core/ai/domain/TaskBasedAiRouter.kt`, `core/common/preferences/UserPreferences.kt`, `feature/ai-settings/AiSettingsViewModel.kt`.

---

## 1. Supported Task Routes (`AiTaskType`)

All 11 specialized task types support independent `(providerConnectionId, modelId)` routing:

`DOCUMENT_QA`, `DOCUMENT_SUMMARIZATION`, `ACADEMIC_EXPLANATION`, `CONTEXTUAL_TRANSLATION`, `EMBEDDING`, `RERANKING`, `VISION_ANALYSIS`, `OCR_ASSISTANCE`, `RESEARCH_COMPARISON`, `NOTE_SYNTHESIS`, `KNOWLEDGE_EXTRACTION`.

---

## 2. Privacy-Aware Fallback Policy Matrix

| `AiFallbackPolicy` | Behavior on Primary Failure / Unavailability | Verified Guarantee |
|---|---|---|
| **`DISABLED` (Default)** | Fails explicitly with actionable error and recovery guidance; zero automatic switching. | Tested in `TaskRoutingAndVisionSocraticTest` |
| **`SAME_PROVIDER_ONLY`** | May retry only verified compatible models on the **same** provider connection; never crosses provider boundaries. | Tested in `TaskRoutingAndVisionSocraticTest` |
| **`APPROVED_PROVIDERS_ONLY`** | Falls back exclusively to providers explicitly listed in `approvedFallbackProviderIds`. | Tested in `TaskRoutingAndVisionSocraticTest` |
| **`LOCAL_ONLY`** | Strictly restricts execution to loopback/local/on-device providers; **hard-blocks any silent cloud fallback**. | Tested in `TaskRoutingAndVisionSocraticTest` |

---

## 3. Hard Capability & Consent Invariants

1. **Zero Vision-to-Text Silent Downgrade:** `VISION_ANALYSIS` requires a model verified for `VISION`; if none is configured, the router returns a clear error instead of stripping the image or sending text-only prompts.
2. **Removed / Unavailable Model Handling:** If a selected model disappears or fails live test, `TaskBasedAiRouter` surfaces a descriptive error rather than silently mutating `UserPreferences.ai`.
3. **Consent Defaults:** `cloudProcessingEnabled = false`, `rememberConsent = false`, `sendSelectedTextOnly = true`, `showDataPreview = true`, `allowRemoteBulkEmbedding = false` remain strict defaults; saving an API key never silently flips consent flags (`AiSettingsViewModel`).
4. **Context Budget Respect:** `prefs.contextLengthChars` is respected faithfully without artificial floor inflation.
5. **Daily Token Budget & Usage Observability:** `ai_usage_metrics` logs real provider-reported token counts, latency, and TTFT (never fabricated estimates) and enforces optional `dailyTokenBudget`.
