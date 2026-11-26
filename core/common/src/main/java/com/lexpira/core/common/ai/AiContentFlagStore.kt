package com.lexpira.core.common.ai

import com.lexpira.core.common.SafeLogger
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * Categories for Google Play AI-Generated Content Policy in-app flagging.
 */
@Serializable
enum class AiContentFlagCategory {
    OFFENSIVE_OR_HARMFUL,
    INACCURATE_OR_HALLUCINATED,
    UNSAFE_OR_POLICY_VIOLATING,
    WRONG_LANGUAGE_OR_FORMATTING,
}

/**
 * Honest delivery status for an in-app AI content flag.
 * Lexpira has no silent reporting backend; reports are either saved locally on-device
 * or explicitly shared by the user via Android Sharesheet / email client.
 */
@Serializable
enum class AiFlagDeliveryStatus {
    LOCAL_ONLY,
    EXPORTED_BY_USER,
}

/**
 * Privacy-minimized AI output flag record.
 *
 * Strictly excludes private PDF document text, user prompt passages, and API credentials.
 * Any user-supplied note is passed through [SafeLogger.redact] and bounded to 500 characters.
 */
@Serializable
data class AiContentFlagRecord(
    val id: String,
    val createdAtMillis: Long,
    val surface: String,
    val providerId: String,
    val modelId: String,
    val category: AiContentFlagCategory,
    val userNote: String = "",
    val deliveryStatus: AiFlagDeliveryStatus = AiFlagDeliveryStatus.LOCAL_ONLY,
)

/**
 * App-private append-only JSONL store for in-app AI content flags (`filesDir/safety/ai_content_flags.jsonl`).
 *
 * Guarantees:
 * - Never transmits reports silently to any server or third-party provider.
 * - Never attaches private PDF contents, prompt text, or API credentials.
 * - Redacts accidental secrets in optional user notes before persistence or export.
 */
class AiContentFlagStore(
    private val storageFile: File,
    private val nowMillis: () -> Long = { System.currentTimeMillis() },
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Synchronized
    fun recordFlag(
        surface: String,
        providerId: String,
        modelId: String,
        category: AiContentFlagCategory,
        userNote: String = "",
        deliveryStatus: AiFlagDeliveryStatus = AiFlagDeliveryStatus.LOCAL_ONLY,
    ): AiContentFlagRecord {
        val sanitizedNote = SafeLogger.redact(userNote.trim()).take(MAX_NOTE_CHARS)
        val record = AiContentFlagRecord(
            id = "flag-${UUID.randomUUID()}",
            createdAtMillis = nowMillis(),
            surface = surface.trim().take(64).ifBlank { "unknown" },
            providerId = providerId.trim().take(64).ifBlank { "unknown" },
            modelId = modelId.trim().take(128).ifBlank { "unknown" },
            category = category,
            userNote = sanitizedNote,
            deliveryStatus = deliveryStatus,
        )
        storageFile.parentFile?.mkdirs()
        storageFile.appendText(json.encodeToString(record) + "\n")
        return record
    }

    @Synchronized
    fun listFlags(): List<AiContentFlagRecord> {
        if (!storageFile.exists()) return emptyList()
        return storageFile.readLines()
            .filter { it.isNotBlank() }
            .mapNotNull { line -> runCatching { json.decodeFromString<AiContentFlagRecord>(line) }.getOrNull() }
            .sortedByDescending { it.createdAtMillis }
    }

    @Synchronized
    fun clearAll() {
        if (storageFile.exists()) {
            storageFile.delete()
        }
    }

    /**
     * Produces a human-readable, privacy-redacted plain-text summary suitable for explicit
     * user-initiated sharing (e.g. Android Sharesheet / email to support contact).
     */
    fun formatRedactedShareReport(record: AiContentFlagRecord, appVersion: String = ""): String = buildString {
        appendLine("Tomevo / Lexpira — AI-Generated Content Report (Privacy-Redacted)")
        if (appVersion.isNotBlank()) appendLine("App version: $appVersion")
        appendLine("Report ID: ${record.id}")
        appendLine("Timestamp (UTC ms): ${record.createdAtMillis}")
        appendLine("Feature surface: ${record.surface}")
        appendLine("AI provider ID: ${record.providerId}")
        appendLine("AI model ID: ${record.modelId}")
        appendLine("Category: ${record.category.name}")
        appendLine("Privacy guarantee: Private PDF contents, prompts, and API keys are intentionally omitted.")
        if (record.userNote.isNotBlank()) {
            appendLine("User note (redacted): ${SafeLogger.redact(record.userNote)}")
        }
    }

    companion object {
        const val MAX_NOTE_CHARS = 500
        const val RELATIVE_PATH = "safety/ai_content_flags.jsonl"
        const val SUPPORT_EMAIL = "fehmi@kaizokuoni.com"

        fun defaultForFilesDir(filesDir: File): AiContentFlagStore =
            AiContentFlagStore(File(filesDir, RELATIVE_PATH))
    }
}
