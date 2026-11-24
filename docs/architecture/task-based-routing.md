# Task-Based AI Routing

## Purpose

Academic workflows have distinct latency, cost, privacy, and modality needs. Lexpira routes each AI task independently via `TaskBasedAiRouter` (`core/ai/domain/src/main/java/com/lexpira/core/ai/domain/TaskBasedAiRouter.kt`).

## Supported Task Types (`AiTaskType`)

1. `DOCUMENT_QA` — Source-grounded Ask PDF question answering
2. `DOCUMENT_SUMMARIZATION` — Passage and hierarchical long-document summarization
3. `CONTEXTUAL_TRANSLATION` — Context-aware hover & selection translation
4. `ACADEMIC_EXPLANATION` — Contextual explanation & Socratic reading assistance
5. `VISION_ANALYSIS` — BYOK cropped equation-to-LaTeX, table-to-Markdown/CSV, and figure analysis
6. `RESEARCH_COMPARISON` — Structured multi-document synthesis & comparison
7. `KNOWLEDGE_EXTRACTION` — Source-backed research concept extraction
8. `EMBEDDING` — Document chunk & note vector generation
9. `RERANKING` — Post-RRF candidate passage reranking
10. `LEARNING_CARD_PROPOSAL` — FSRS flashcard proposal generation
11. `GENERAL` — Default fallback task classification

## Resolution Order

1. Explicit `TaskRoutingRequest.preferredProviderId` / `preferredModelId` if supplied.
2. Persisted per-task route in `AiPreferences.taskRoutes[taskType.name]` (configurable in `AiSettingsScreen`).
3. Active default `AiPreferences.providerId` and its effective default model (or `defaultEmbeddingModelId` / `defaultVisionModelId` / `defaultRerankModelId`).
4. Candidate models within a provider are ordered prioritizing `CONFIRMED_BY_TEST` > `CONFIRMED_BY_API` > user-selected model > inferred.

## Strict Modality & Privacy Guards

- **No Vision-to-Text Downgrade:** If `requiredCapability == AICapability.VISION` and no candidate implements `VisionProvider` with verified vision capability, `TaskBasedAiRouter` returns `AppError.FeatureUnavailable` instead of silently falling back to a text-only model.
- **Cloud Isolation:** When `cloudProcessingEnabled == false`, `requireLocalOnly == true`, or `fallbackPolicy == LOCAL_ONLY`, all remote providers (`!provider.isLocalProvider`) are excluded; local endpoints (Ollama/LM Studio) remain selectable.
- **No-AI Invariant:** When `providerId == "disabled"` and no task route overrides it, `NoAiProvider` is honored and zero network calls are attempted.
