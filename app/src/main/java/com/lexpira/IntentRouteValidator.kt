package com.lexpira

import android.net.Uri
import java.io.File

/**
 * Security boundary validating incoming external Intents, notification deep-link routes,
 * `tomevo://doc/{id}#page={p}` URIs, and shared PDF URIs received by exported [MainActivity].
 */
object IntentRouteValidator {

    private val SAFE_ID_REGEX = Regex("^[A-Za-z0-9._-]{1,128}$")
    private val ALLOWED_STATIC_ROUTES = setOf(
        Routes.LIBRARY,
        Routes.VOCABULARY,
        Routes.RESEARCH_NOTEBOOK,
        Routes.SETTINGS,
        Routes.BACKUP_SYNC,
        Routes.AI_SETTINGS,
        Routes.ABOUT,
        Routes.DICTIONARY_PACKS,
        Routes.LEARNING_SETTINGS,
        Routes.SYNTHESIS_MATRIX,
        Routes.KNOWLEDGE_GRAPH,
    )

    private const val MAX_PAGE_NUMBER = 100_000

    /**
     * Validates an `EXTRA_NAVIGATE_ROUTE` string against an explicit allowlist.
     * Returns the safe normalized route or `null` if rejected.
     */
    fun validateNavigateRoute(rawRoute: String?): String? {
        val route = rawRoute?.trim()?.takeIf { it.isNotEmpty() && it.length <= 256 } ?: return null
        if (route.any { it.isISOControl() || it == '\n' || it == '\r' }) return null
        if (route in ALLOWED_STATIC_ROUTES) return route

        if (route.startsWith("reader/")) {
            val pathAndQuery = route.removePrefix("reader/")
            val docId = pathAndQuery.substringBefore('?')
            if (!isSafeDocumentId(docId)) return null
            val query = pathAndQuery.substringAfter('?', "")
            val params = parseQueryParams(query)
            val page = params["page"]?.toIntOrNull()?.coerceIn(-1, MAX_PAGE_NUMBER) ?: -1
            val captureId = params["captureId"]?.takeIf { it.isNotEmpty() }
            if (captureId != null && !isSafeDocumentId(captureId)) return null
            return "reader/$docId?page=$page&captureId=${captureId.orEmpty()}"
        }

        if (route.startsWith("study_session")) {
            val query = route.substringAfter('?', "")
            val params = parseQueryParams(query)
            val deckId = params["deckId"]?.takeIf { it.isNotEmpty() }
            if (deckId != null && !isSafeDocumentId(deckId)) return null
            val resume = params["resume"]?.toBooleanStrictOrNull() ?: true
            return "study_session?deckId=${deckId.orEmpty()}&resume=$resume"
        }

        return null
    }

    /**
     * Validates and converts a `tomevo://doc/{documentId}#page={oneBasedPage}` deep link
     * into a safe reader route string, rejecting path traversal or oversized IDs.
     */
    fun parseTomevoDocDeepLink(uri: Uri): String? {
        if (!uri.scheme.equals("tomevo", ignoreCase = true)) return null
        if (!uri.host.equals("doc", ignoreCase = true)) return null
        val docId = uri.pathSegments.firstOrNull()?.trim() ?: return null
        if (!isSafeDocumentId(docId)) return null

        val rawPage = uri.fragment
            ?.split('&')
            ?.firstOrNull { it.startsWith("page=", ignoreCase = true) }
            ?.substringAfter('=')
            ?.toIntOrNull()
            ?: uri.getQueryParameter("page")?.toIntOrNull()
        val zeroBased = rawPage?.coerceIn(1, MAX_PAGE_NUMBER)?.minus(1)
        return "reader/$docId?page=${zeroBased ?: -1}&captureId="
    }

    /**
     * Ensures an external `ACTION_VIEW` / `ACTION_SEND` URI cannot trick the app into reading
     * its own private data directory (`filesDir`, `cacheDir`, `/data/data/...`, `/data/user/...`).
     */
    fun isSafeExternalDocumentUri(
        uri: Uri,
        appDataDirCanonicalPath: String?,
    ): Boolean {
        val scheme = uri.scheme?.lowercase() ?: return false
        return when (scheme) {
            "content" -> true
            "file" -> {
                val rawPath = uri.path?.takeIf { it.isNotBlank() } ?: return false
                val canonical = runCatching { File(rawPath).canonicalPath }.getOrNull() ?: return false
                if (canonical.startsWith("/data/data/") || canonical.startsWith("/data/user/") || canonical.startsWith("/proc/")) {
                    return false
                }
                if (!appDataDirCanonicalPath.isNullOrBlank()) {
                    val normalizedPrivate = appDataDirCanonicalPath.trimEnd('/') + "/"
                    if (canonical == appDataDirCanonicalPath.trimEnd('/') || canonical.startsWith(normalizedPrivate)) {
                        return false
                    }
                }
                true
            }
            else -> false
        }
    }

    fun isSafeDocumentId(id: String): Boolean =
        SAFE_ID_REGEX.matches(id) && id != "." && id != ".." && !id.contains("..")

    private fun parseQueryParams(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        return buildMap {
            for (part in query.split('&')) {
                val eq = part.indexOf('=')
                if (eq > 0) {
                    val key = part.substring(0, eq)
                    val value = part.substring(eq + 1)
                    put(key, value)
                }
            }
        }
    }
}
