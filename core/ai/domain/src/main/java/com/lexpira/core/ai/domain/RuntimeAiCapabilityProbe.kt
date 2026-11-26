package com.lexpira.core.ai.domain

import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * Evidence-backed classification of public on-device & platform AI capabilities.
 * Matches Phase 10 / Master Prompt §20 vocabulary strictly; never probes private Samsung APIs.
 */
enum class RuntimeCapabilityStatus {
    SUPPORTED_AND_TESTED,
    PUBLIC_API_AVAILABLE_NOT_TESTED,
    DEVICE_UNSUPPORTED,
    API_UNAVAILABLE,
    UNKNOWN,
}

data class RuntimeCapabilityEntry(
    val capabilityId: String,
    val displayName: String,
    val status: RuntimeCapabilityStatus,
    val evidence: String,
)

/**
 * Runtime discovery probe restricted strictly to documented public Android, ML Kit, AICore,
 * and Samsung S Pen Remote surfaces. Never reflects into private Samsung Galaxy AI services.
 */
object RuntimeAiCapabilityProbe {

    private val MLKIT_OCR_CLASS = "com.google.mlkit.vision.text.TextRecognition"
    private val MLKIT_TRANSLATE_CLASS = "com.google.mlkit.nl.translate.Translation"
    private val MLKIT_LANGID_CLASS = "com.google.mlkit.nl.languageid.LanguageIdentification"
    private val MLKIT_GENAI_SUMMARY_CLASS = "com.google.mlkit.genai.summarization.Summarization"
    private val SPEN_REMOTE_CLASS = "com.samsung.android.sdk.penremote.SpenRemote"

    fun inspect(
        context: Context?,
        manufacturer: String = Build.MANUFACTURER.orEmpty(),
        classPresent: (String) -> Boolean = ::isClassPresent,
    ): List<RuntimeCapabilityEntry> {
        val entries = ArrayList<RuntimeCapabilityEntry>(8)

        entries += RuntimeCapabilityEntry(
            capabilityId = "mlkit_ocr_v2",
            displayName = "ML Kit Text Recognition v2 (On-Device OCR)",
            status = if (classPresent(MLKIT_OCR_CLASS)) {
                RuntimeCapabilityStatus.PUBLIC_API_AVAILABLE_NOT_TESTED
            } else {
                RuntimeCapabilityStatus.API_UNAVAILABLE
            },
            evidence = "Public com.google.mlkit:text-recognition artifact; gated by explicit user consent.",
        )

        entries += RuntimeCapabilityEntry(
            capabilityId = "mlkit_translate",
            displayName = "ML Kit On-Device Translation",
            status = if (classPresent(MLKIT_TRANSLATE_CLASS)) {
                RuntimeCapabilityStatus.PUBLIC_API_AVAILABLE_NOT_TESTED
            } else {
                RuntimeCapabilityStatus.API_UNAVAILABLE
            },
            evidence = "Public com.google.mlkit:translate artifact; gated by explicit consent & model download.",
        )

        entries += RuntimeCapabilityEntry(
            capabilityId = "mlkit_language_id",
            displayName = "ML Kit On-Device Language Identification",
            status = if (classPresent(MLKIT_LANGID_CLASS)) {
                RuntimeCapabilityStatus.PUBLIC_API_AVAILABLE_NOT_TESTED
            } else {
                RuntimeCapabilityStatus.API_UNAVAILABLE
            },
            evidence = "Public com.google.mlkit:language-id artifact; gated by explicit consent.",
        )

        entries += RuntimeCapabilityEntry(
            capabilityId = "mlkit_genai_aicore_summary",
            displayName = "ML Kit GenAI Summarization (AICore / Gemini Nano)",
            status = if (classPresent(MLKIT_GENAI_SUMMARY_CLASS)) {
                RuntimeCapabilityStatus.PUBLIC_API_AVAILABLE_NOT_TESTED
            } else {
                RuntimeCapabilityStatus.API_UNAVAILABLE
            },
            evidence = "Public beta ML Kit GenAI Summarization API; runtime checkFeatureStatus() gates device support.",
        )

        val processTextCount = runCatching {
            val intent = Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain")
            context?.packageManager?.queryIntentActivities(intent, 0)?.size ?: -1
        }.getOrDefault(-1)
        entries += RuntimeCapabilityEntry(
            capabilityId = "android_process_text",
            displayName = "Android ACTION_PROCESS_TEXT & Sharesheet",
            status = when {
                processTextCount > 0 -> RuntimeCapabilityStatus.PUBLIC_API_AVAILABLE_NOT_TESTED
                processTextCount == 0 -> RuntimeCapabilityStatus.DEVICE_UNSUPPORTED
                else -> RuntimeCapabilityStatus.UNKNOWN
            },
            evidence = "Standard Android text-processing and share intent bridge (observed handlers: $processTextCount).",
        )

        val isSamsung = manufacturer.equals("samsung", ignoreCase = true)
        entries += RuntimeCapabilityEntry(
            capabilityId = "samsung_spen_remote_actions",
            displayName = "Samsung S Pen Remote Actions (Air Actions XML + KeyEvent)",
            status = when {
                !isSamsung -> RuntimeCapabilityStatus.DEVICE_UNSUPPORTED
                classPresent(SPEN_REMOTE_CLASS) -> RuntimeCapabilityStatus.PUBLIC_API_AVAILABLE_NOT_TESTED
                else -> RuntimeCapabilityStatus.PUBLIC_API_AVAILABLE_NOT_TESTED
            },
            evidence = "Manifest REMOTE_ACTION XML (v1.2, 8 gestures) + standard KeyEvent delivery; no private APIs.",
        )

        // Explicitly document Samsung Galaxy AI internal product features as unavailable to third-party apps.
        entries += RuntimeCapabilityEntry(
            capabilityId = "samsung_galaxy_ai_internal",
            displayName = "Samsung Galaxy AI (Note Assist / Writing Assist / Drawing Assist)",
            status = RuntimeCapabilityStatus.API_UNAVAILABLE,
            evidence = "No public third-party Samsung SDK exists; Lexpira never calls private Samsung services.",
        )

        return entries
    }

    private fun isClassPresent(name: String): Boolean =
        runCatching { Class.forName(name, false, RuntimeAiCapabilityProbe::class.java.classLoader) != null }
            .getOrDefault(false)
}
