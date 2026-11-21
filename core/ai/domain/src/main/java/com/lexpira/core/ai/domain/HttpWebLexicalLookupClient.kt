package com.lexpira.core.ai.domain

import com.lexpira.core.common.i18n.SupportedLanguages
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * HTTPS-only web lookup across public dictionary and encyclopedia REST endpoints
 * (Wiktionary, Free Dictionary API, Wikipedia) to ground AI translations of rare,
 * domain-specific, neologism, or cross-lingual terms.
 *
 * Strictly transmits only the normalized lookup phrase — never full PDFs, surrounding
 * document pages, or user credentials.
 */
@Singleton
class HttpWebLexicalLookupClient private constructor(
    private val client: OkHttpClient,
    private val wiktionaryBaseUrlTemplate: String,
    private val freeDictionaryBaseUrl: String,
    private val wikipediaBaseUrlTemplate: String,
) : WebLexicalLookupClient {

    @Inject
    constructor() : this(
        client = defaultHttpClient(),
        wiktionaryBaseUrlTemplate = "https://{lang}.wiktionary.org",
        freeDictionaryBaseUrl = "https://api.dictionaryapi.dev",
        wikipediaBaseUrlTemplate = "https://{lang}.wikipedia.org",
    )

    internal constructor(
        client: OkHttpClient,
        baseUrlOverride: String,
    ) : this(
        client = client,
        wiktionaryBaseUrlTemplate = baseUrlOverride.trimEnd('/'),
        freeDictionaryBaseUrl = baseUrlOverride.trimEnd('/'),
        wikipediaBaseUrlTemplate = baseUrlOverride.trimEnd('/'),
    )

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun lookup(
        query: String,
        sourceLanguage: String?,
        targetLanguage: String,
    ): List<WebLookupSource> = withContext(Dispatchers.IO) {
        val term = sanitizeQuery(query) ?: return@withContext emptyList()
        val src = SupportedLanguages.normalizeTag(sourceLanguage)?.substringBefore('-')
        val dst = SupportedLanguages.normalizeTag(targetLanguage)?.substringBefore('-') ?: "en"

        val result = withTimeoutOrNull(4_500L) {
            coroutineScope {
                val jobs = mutableListOf<kotlinx.coroutines.Deferred<WebLookupSource?>>()

                val wiktionaryLangs = buildList {
                    if (!src.isNullOrBlank()) add(src)
                    add("en")
                    if (dst != "en") add(dst)
                }.distinct().take(2)
                wiktionaryLangs.forEach { lang ->
                    jobs += async { fetchWiktionary(term, lang, src) }
                }

                if (src == null || src == "en") {
                    jobs += async { fetchFreeDictionary(term) }
                }

                val wikiLangs = buildList {
                    if (!src.isNullOrBlank()) add(src)
                    if (dst !in this) add(dst)
                    if ("en" !in this) add("en")
                }.take(2)
                wikiLangs.forEach { lang ->
                    jobs += async { fetchWikipediaSummary(term, lang) }
                }

                val raw = jobs.mapNotNull { job ->
                    try {
                        job.await()
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Exception) {
                        null
                    }
                }.distinctBy { "${it.provider}:${it.snippet.take(40)}" }
                val primaryByFamily = raw.distinctBy { it.provider.substringBefore(" (") }
                (primaryByFamily + raw).distinct().take(3)
            }
        }
        result.orEmpty()
    }

    private fun fetchWiktionary(term: String, wikiLang: String, sourceHint: String?): WebLookupSource? {
        val encoded = encodeSegment(term.replace(' ', '_'))
        val base = formatBaseUrl(wiktionaryBaseUrlTemplate, wikiLang)
        val url = "$base/api/rest_v1/page/definition/$encoded"
        val body = executeGet(url) ?: return null
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null

        val preferredKeys = buildList {
            if (!sourceHint.isNullOrBlank()) add(sourceHint)
            add(wikiLang)
            add("en")
        }.distinct()

        val entryArray = preferredKeys.firstNotNullOfOrNull { k -> root[k] as? JsonArray }
            ?: root.values.firstOrNull { it is JsonArray } as? JsonArray
            ?: return null

        val glosses = mutableListOf<String>()
        for (entryEl in entryArray) {
            val entryObj = entryEl as? JsonObject ?: continue
            val pos = entryObj["partOfSpeech"]?.primitiveContent()?.takeIf { it.isNotBlank() }
            val defs = entryObj["definitions"] as? JsonArray ?: continue
            for (defEl in defs.take(2)) {
                val defObj = defEl as? JsonObject ?: continue
                val clean = stripHtml(defObj["definition"]?.primitiveContent().orEmpty())
                if (clean.isNotBlank()) {
                    glosses += if (pos != null) "($pos) $clean" else clean
                }
                if (glosses.size >= 3) break
            }
            if (glosses.size >= 3) break
        }
        val snippet = glosses.joinToString("; ").take(MAX_SNIPPET_CHARS).trim()
        if (snippet.isBlank()) return null

        val publicUrl = "https://$wikiLang.wiktionary.org/wiki/$encoded"
        return WebLookupSource(
            provider = "Wiktionary ($wikiLang)",
            title = term,
            snippet = snippet,
            url = publicUrl,
        )
    }

    private fun fetchFreeDictionary(term: String): WebLookupSource? {
        if (' ' in term && term.split(' ').size > 2) return null
        val encoded = encodeSegment(term)
        val url = "$freeDictionaryBaseUrl/api/v2/entries/en/$encoded"
        val body = executeGet(url) ?: return null
        val arr = runCatching { json.parseToJsonElement(body).jsonArray }.getOrNull() ?: return null
        val first = arr.firstOrNull() as? JsonObject ?: return null
        val meanings = first["meanings"] as? JsonArray ?: return null

        val parts = mutableListOf<String>()
        for (m in meanings.take(2)) {
            val obj = m as? JsonObject ?: continue
            val pos = obj["partOfSpeech"]?.primitiveContent().orEmpty()
            val defs = obj["definitions"] as? JsonArray ?: continue
            val defText = (defs.firstOrNull() as? JsonObject)?.get("definition")?.primitiveContent().orEmpty().trim()
            if (defText.isNotBlank()) {
                parts += if (pos.isNotBlank()) "($pos) $defText" else defText
            }
        }
        val snippet = parts.joinToString("; ").take(MAX_SNIPPET_CHARS).trim()
        if (snippet.isBlank()) return null

        return WebLookupSource(
            provider = "FreeDictionary",
            title = term,
            snippet = snippet,
            url = "https://dictionaryapi.dev/",
        )
    }

    private fun fetchWikipediaSummary(term: String, lang: String): WebLookupSource? {
        val encoded = encodeSegment(term.replace(' ', '_'))
        val base = formatBaseUrl(wikipediaBaseUrlTemplate, lang)
        val url = "$base/api/rest_v1/page/summary/$encoded"
        val body = executeGet(url) ?: return null
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
        val type = root["type"]?.primitiveContent()
        if (type == "disambiguation" && root["extract"]?.primitiveContent().isNullOrBlank()) return null

        val extract = root["extract"]?.primitiveContent()?.trim().orEmpty()
        val description = root["description"]?.primitiveContent()?.trim().orEmpty()
        val combined = when {
            extract.isNotBlank() -> extract
            description.isNotBlank() -> description
            else -> return null
        }.replace(Regex("\\s+"), " ").take(MAX_SNIPPET_CHARS).trim()

        val title = root["title"]?.primitiveContent()?.takeIf { it.isNotBlank() } ?: term
        val canonicalUrl = ((root["content_urls"] as? JsonObject)
            ?.get("desktop") as? JsonObject)
            ?.get("page")
            ?.primitiveContent()
            ?.takeIf { it.startsWith("https://") }
            ?: "https://$lang.wikipedia.org/wiki/$encoded"

        return WebLookupSource(
            provider = "Wikipedia ($lang)",
            title = title,
            snippet = combined,
            url = canonicalUrl,
        )
    }

    private fun executeGet(url: String): String? {
        val parsed = runCatching { java.net.URI(url) }.getOrNull() ?: return null
        val host = parsed.host?.lowercase(Locale.ROOT).orEmpty()
        val isAllowedScheme = parsed.scheme.equals("https", ignoreCase = true) ||
            (host == "127.0.0.1" || host == "localhost") // Only localhost allowed for local tests
        if (!isAllowedScheme) return null

        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .get()
            .build()

        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            val text = resp.body.string()
            if (text.length > MAX_RESPONSE_BYTES) text.take(MAX_RESPONSE_BYTES) else text
        }
    }

    private fun JsonElement.primitiveContent(): String? =
        runCatching { jsonPrimitive.content }.getOrNull()

    internal companion object {
        private const val USER_AGENT = "TomevoAcademicReader/1.0 (+https://tomevo.app)"
        private const val MAX_SNIPPET_CHARS = 260
        private const val MAX_RESPONSE_BYTES = 128_000

        private fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(3500, TimeUnit.MILLISECONDS)
            .callTimeout(4, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()

        private fun formatBaseUrl(template: String, lang: String): String {
            val safeLang = lang.lowercase(Locale.ROOT).filter { it in 'a'..'z' || it == '-' }.ifBlank { "en" }
            return template.replace("{lang}", safeLang).trimEnd('/')
        }

        private fun encodeSegment(value: String): String =
            URLEncoder.encode(value, StandardCharsets.UTF_8.toString())
                .replace("+", "%20")

        private fun stripHtml(raw: String): String = raw
            .replace(Regex("<[^>]+>"), " ")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace(Regex("\\s+"), " ")
            .trim()

        internal fun sanitizeQuery(raw: String): String? {
            val collapsed = raw.trim()
                .replace(Regex("\\s+"), " ")
                .trim('"', '\'', '“', '”', '(', ')', '[', ']', ',', '.', ';', ':', '!', '?')
            if (collapsed.isBlank() || collapsed.length > 80) return null
            // Skip sentences/paragraphs or email/URL strings to protect privacy and lookup hit rate.
            if (collapsed.contains("://") || collapsed.contains('@')) return null
            if (collapsed.split(' ').size > 5) return null
            return collapsed
        }
    }
}
