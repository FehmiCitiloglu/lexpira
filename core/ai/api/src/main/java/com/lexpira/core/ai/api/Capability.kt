package com.lexpira.core.ai.api

/**
 * Capability-based AI model. The system routes on capabilities, never on provider or
 * model names, so new providers (on-device, Samsung, OpenAI-compatible) slot in without
 * name-based branching.
 */
enum class AICapability {
    TEXT_GENERATION,
    TEXT_TRANSLATION,
    CONTEXT_EXPLANATION,
    VISION,
    OCR,
    EMBEDDING,
    RERANKING,
    SPEECH_RECOGNITION,
    STREAMING,
    STRUCTURED_OUTPUT,
}

/**
 * How a capability claim was established. Claims inferred from a model name are shown
 * to the user as unverified and are never treated as equivalent to confirmed ones.
 */
enum class CapabilityEvidence {
    /** Confirmed by a provider API response (e.g. /v1/models field). */
    CONFIRMED_BY_API,

    /** Confirmed by an actual completed request in this app. */
    CONFIRMED_BY_TEST,

    /** Guessed from the model identifier; not authoritative. */
    INFERRED_FROM_NAME,

    /** No information available. */
    UNKNOWN,
}

data class CapabilityClaim(
    val capability: AICapability,
    val evidence: CapabilityEvidence,
)