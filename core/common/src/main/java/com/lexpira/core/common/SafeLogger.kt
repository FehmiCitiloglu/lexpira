package com.lexpira.core.common

import android.util.Log

/**
 * Minimal logging facade with hard redaction rules.
 *
 * Lexpira must never log API keys, credential material, or raw document/prompt content.
 * [redact] is applied to every message; call sites must additionally avoid passing
 * sensitive content at all.
 */
object SafeLogger {

    private const val TAG = "Lexpira"
    private val SECRET_PATTERNS = listOf(
        Regex("(?i)(api[-_]?key|authorization|bearer|x-api-key)\\s*[=:]\\s*\\S+"),
        Regex("(?i)sk-[A-Za-z0-9_-]{8,}"),
        Regex("\\b[A-Za-z0-9_-]{32,}\\b"),
    )

    fun redact(message: String): String {
        var out = message
        for (pattern in SECRET_PATTERNS) {
            out = pattern.replace(out) { match -> "${match.value.take(4)}…[redacted]" }
        }
        return out
    }

    fun d(message: String) {
        Log.d(TAG, redact(message))
    }

    fun w(message: String, throwable: Throwable? = null) {
        Log.w(TAG, redact(message), throwable)
    }

    fun e(message: String, throwable: Throwable? = null) {
        Log.e(TAG, redact(message), throwable)
    }
}