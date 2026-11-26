package com.lexpira.core.common

import android.util.Log

/**
 * Minimal logging facade with hard redaction rules and release debug-log suppression.
 *
 * Lexpira must never log API keys, credential material, passwords, or raw document/prompt content.
 * [redact] is applied to every message; call sites must additionally avoid passing sensitive content.
 */
object SafeLogger {

    private const val TAG = "Lexpira"

    /**
     * Controlled by `LexpiraApplication.onCreate()` from `ApplicationInfo.FLAG_DEBUGGABLE`.
     * Defaults to `false` so release builds never emit `Log.d` diagnostic noise.
     */
    @Volatile
    var debugLoggingEnabled: Boolean = false

    private val SECRET_PATTERNS = listOf(
        Regex("(?i)(api[-_]?key|authorization|bearer|x-api-key|x-goog-api-key|password|passphrase|secret|token|cookie)\\s*[=:]\\s*\\S+"),
        Regex("(?i)https?://[^/\\s@]+:[^/\\s@]+@"),
        Regex("(?i)sk-(?:ant-|proj-)?[A-Za-z0-9_-]{8,}"),
        Regex("AIza[A-Za-z0-9_-]{20,}"),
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
        if (!debugLoggingEnabled) return
        Log.d(TAG, redact(message))
    }

    fun w(message: String, throwable: Throwable? = null) {
        val safeMsg = redact(message)
        if (debugLoggingEnabled) {
            Log.w(TAG, safeMsg, throwable)
        } else if (throwable != null) {
            Log.w(TAG, "$safeMsg (${throwable.javaClass.simpleName})")
        } else {
            Log.w(TAG, safeMsg)
        }
    }

    fun e(message: String, throwable: Throwable? = null) {
        val safeMsg = redact(message)
        if (debugLoggingEnabled) {
            Log.e(TAG, safeMsg, throwable)
        } else if (throwable != null) {
            Log.e(TAG, "$safeMsg (${throwable.javaClass.simpleName})")
        } else {
            Log.e(TAG, safeMsg)
        }
    }
}
