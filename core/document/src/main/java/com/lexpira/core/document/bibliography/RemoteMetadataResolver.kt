package com.lexpira.core.document.bibliography

import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

enum class RemoteMetadataProvider {
    CROSSREF,
    ARXIV,
    OPENALEX,
}

sealed interface MetadataLookupQuery {
    val rawValue: String

    data class Doi(val doi: String) : MetadataLookupQuery {
        override val rawValue: String get() = doi
    }

    data class Arxiv(val arxivId: String) : MetadataLookupQuery {
        override val rawValue: String get() = arxivId
    }

    data class Isbn(val isbn: String) : MetadataLookupQuery {
        override val rawValue: String get() = isbn
    }
}

data class RemoteLookupPreview(
    val provider: RemoteMetadataProvider,
    val identifierLabel: String,
    val identifierValue: String,
    val requestUrl: String,
)

data class ResolvedMetadataCandidate(
    val title: String? = null,
    val authors: List<AuthorName> = emptyList(),
    val publicationYear: Int? = null,
    val venue: String? = null,
    val volume: String? = null,
    val issue: String? = null,
    val pages: String? = null,
    val doi: String? = null,
    val arxivId: String? = null,
    val isbn: String? = null,
    val abstractText: String? = null,
    val source: MetadataSource,
)

/**
 * Explicit-consent bibliographic metadata resolver over Crossref REST, arXiv Atom, and OpenAlex APIs.
 *
 * Strict privacy invariants:
 * 1. Never runs unless [explicitConsent] is `true`.
 * 2. Sends ONLY the bibliographic identifier (DOI, arXiv ID, or ISBN) in a body-less HTTP GET.
 * 3. Never accepts or transmits PDF files, page contents, notes, or API keys.
 */
@Singleton
class RemoteMetadataResolver private constructor(
    private val client: OkHttpClient,
    private val crossrefBaseUrl: String,
    private val arxivBaseUrl: String,
    private val openAlexBaseUrl: String,
) {
    @Inject
    constructor() : this(
        client = defaultClient(),
        crossrefBaseUrl = DEFAULT_CROSSREF_BASE_URL,
        arxivBaseUrl = DEFAULT_ARXIV_BASE_URL,
        openAlexBaseUrl = DEFAULT_OPENALEX_BASE_URL,
    )

    internal constructor(
        client: OkHttpClient = defaultClient(),
        crossrefBaseUrl: String = DEFAULT_CROSSREF_BASE_URL,
        arxivBaseUrl: String = DEFAULT_ARXIV_BASE_URL,
        openAlexBaseUrl: String = DEFAULT_OPENALEX_BASE_URL,
        @Suppress("UNUSED_PARAMETER") forTesting: Boolean = true,
    ) : this(
        client = client,
        crossrefBaseUrl = crossrefBaseUrl.trimEnd('/'),
        arxivBaseUrl = arxivBaseUrl.trimEnd('/'),
        openAlexBaseUrl = openAlexBaseUrl.trimEnd('/'),
    )

    /** Builds a human-reviewable preview of the exact GET URL before asking for user consent. */
    fun previewRequest(
        query: MetadataLookupQuery,
        preferredProvider: RemoteMetadataProvider? = null,
    ): RemoteLookupPreview {
        val provider = resolvePrimaryProvider(query, preferredProvider)
        return when (query) {
            is MetadataLookupQuery.Doi -> {
                val cleaned = IdentifierExtractor.cleanDoi(query.doi) ?: query.doi.trim()
                val url = when (provider) {
                    RemoteMetadataProvider.OPENALEX -> openAlexDoiUrl(cleaned)
                    else -> crossrefDoiUrl(cleaned)
                }
                RemoteLookupPreview(provider, "DOI", cleaned, url)
            }
            is MetadataLookupQuery.Arxiv -> {
                val cleaned = cleanArxivId(query.arxivId)
                RemoteLookupPreview(RemoteMetadataProvider.ARXIV, "arXiv", cleaned, arxivUrl(cleaned))
            }
            is MetadataLookupQuery.Isbn -> {
                val cleaned = IdentifierExtractor.normalizeAndValidateIsbn(query.isbn) ?: query.isbn.trim()
                RemoteLookupPreview(RemoteMetadataProvider.CROSSREF, "ISBN", cleaned, crossrefIsbnUrl(cleaned))
            }
        }
    }

    suspend fun resolve(
        query: MetadataLookupQuery,
        explicitConsent: Boolean,
        preferredProvider: RemoteMetadataProvider? = null,
    ): AppResult<ResolvedMetadataCandidate> {
        if (!explicitConsent) {
            return AppResult.Err(
                AppError.FeatureUnavailable("Explicit user consent is required before remote bibliographic lookup."),
            )
        }
        return withContext(Dispatchers.IO) {
            when (query) {
                is MetadataLookupQuery.Doi -> resolveDoi(query.doi, preferredProvider)
                is MetadataLookupQuery.Arxiv -> resolveArxiv(query.arxivId)
                is MetadataLookupQuery.Isbn -> resolveIsbn(query.isbn)
            }
        }
    }

    private fun resolvePrimaryProvider(
        query: MetadataLookupQuery,
        preferredProvider: RemoteMetadataProvider?,
    ): RemoteMetadataProvider = when (query) {
        is MetadataLookupQuery.Arxiv -> RemoteMetadataProvider.ARXIV
        is MetadataLookupQuery.Isbn -> RemoteMetadataProvider.CROSSREF
        is MetadataLookupQuery.Doi -> when (preferredProvider) {
            RemoteMetadataProvider.OPENALEX -> RemoteMetadataProvider.OPENALEX
            else -> RemoteMetadataProvider.CROSSREF
        }
    }

    private fun resolveDoi(
        rawDoi: String,
        preferredProvider: RemoteMetadataProvider?,
    ): AppResult<ResolvedMetadataCandidate> {
        val doi = IdentifierExtractor.cleanDoi(rawDoi)
            ?: return AppResult.Err(AppError.InvalidResponse("Invalid DOI format: $rawDoi"))

        val order = if (preferredProvider == RemoteMetadataProvider.OPENALEX) {
            listOf(RemoteMetadataProvider.OPENALEX, RemoteMetadataProvider.CROSSREF)
        } else {
            listOf(RemoteMetadataProvider.CROSSREF, RemoteMetadataProvider.OPENALEX)
        }

        var lastError: AppError = AppError.NotFound("No bibliographic record found for DOI $doi")
        for (provider in order) {
            val result = when (provider) {
                RemoteMetadataProvider.CROSSREF -> fetchCrossrefDoi(doi)
                RemoteMetadataProvider.OPENALEX -> fetchOpenAlexDoi(doi)
                RemoteMetadataProvider.ARXIV -> continue
            }
            when (result) {
                is AppResult.Ok -> return result
                is AppResult.Err -> lastError = result.error
            }
        }
        return AppResult.Err(lastError)
    }

    private fun fetchCrossrefDoi(doi: String): AppResult<ResolvedMetadataCandidate> {
        val body = when (val http = executeGet(crossrefDoiUrl(doi), accept = "application/json")) {
            is AppResult.Ok -> http.value
            is AppResult.Err -> return http
        }
        return parseCrossrefWorkJson(body, fallbackDoi = doi)
    }

    private fun resolveIsbn(rawIsbn: String): AppResult<ResolvedMetadataCandidate> {
        val isbn = IdentifierExtractor.normalizeAndValidateIsbn(rawIsbn)
            ?: return AppResult.Err(AppError.InvalidResponse("Invalid ISBN format: $rawIsbn"))
        val body = when (val http = executeGet(crossrefIsbnUrl(isbn), accept = "application/json")) {
            is AppResult.Ok -> http.value
            is AppResult.Err -> return http
        }
        return parseCrossrefSearchJson(body, fallbackIsbn = isbn)
    }

    private fun fetchOpenAlexDoi(doi: String): AppResult<ResolvedMetadataCandidate> {
        val body = when (val http = executeGet(openAlexDoiUrl(doi), accept = "application/json")) {
            is AppResult.Ok -> http.value
            is AppResult.Err -> return http
        }
        return parseOpenAlexJson(body, fallbackDoi = doi)
    }

    private fun resolveArxiv(rawArxiv: String): AppResult<ResolvedMetadataCandidate> {
        val arxivId = cleanArxivId(rawArxiv)
        if (arxivId.isBlank()) {
            return AppResult.Err(AppError.InvalidResponse("Invalid arXiv ID: $rawArxiv"))
        }
        val body = when (val http = executeGet(arxivUrl(arxivId), accept = "application/atom+xml, application/xml")) {
            is AppResult.Ok -> http.value
            is AppResult.Err -> return http
        }
        return parseArxivAtomXml(body, fallbackArxivId = arxivId)
    }

    private fun executeGet(url: String, accept: String): AppResult<String> {
        return try {
            val request = Request.Builder()
                .url(url)
                .get()
                .header("Accept", accept)
                .header("User-Agent", USER_AGENT)
                .build()
            client.newCall(request).execute().use { response ->
                val text = response.body.string()
                when {
                    response.isSuccessful -> AppResult.Ok(text)
                    response.code == 404 -> AppResult.Err(AppError.NotFound("Record not found (HTTP 404)"))
                    response.code == 429 -> AppResult.Err(AppError.RateLimited(retryAfterMillis = null))
                    else -> AppResult.Err(AppError.Http(response.code, "HTTP ${response.code}"))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SocketTimeoutException) {
            AppResult.Err(AppError.Timeout("Metadata lookup timed out"))
        } catch (e: IOException) {
            AppResult.Err(AppError.Network("Network error during metadata lookup: ${e.message}", e))
        } catch (e: Exception) {
            AppResult.Err(AppError.Unknown("Metadata lookup failed: ${e.message}", e))
        }
    }

    // ---- Parsers ---------------------------------------------------------------

    internal fun parseCrossrefWorkJson(rawJson: String, fallbackDoi: String? = null): AppResult<ResolvedMetadataCandidate> {
        return runCatching {
            val root = json.parseToJsonElement(rawJson).jsonObject
            val msg = root["message"]?.jsonObject
                ?: return AppResult.Err(AppError.InvalidResponse("Missing Crossref message object"))
            AppResult.Ok(parseCrossrefItem(msg, fallbackDoi = fallbackDoi, fallbackIsbn = null))
        }.getOrElse { e ->
            AppResult.Err(AppError.InvalidResponse("Could not parse Crossref response: ${e.message}"))
        }
    }

    internal fun parseCrossrefSearchJson(rawJson: String, fallbackIsbn: String? = null): AppResult<ResolvedMetadataCandidate> {
        return runCatching {
            val root = json.parseToJsonElement(rawJson).jsonObject
            val items = root["message"]?.jsonObject?.get("items")?.jsonArray
            val first = items?.firstOrNull()?.jsonObject
                ?: return AppResult.Err(AppError.NotFound("No Crossref match for ISBN $fallbackIsbn"))
            AppResult.Ok(parseCrossrefItem(first, fallbackDoi = null, fallbackIsbn = fallbackIsbn))
        }.getOrElse { e ->
            AppResult.Err(AppError.InvalidResponse("Could not parse Crossref search response: ${e.message}"))
        }
    }

    private fun parseCrossrefItem(
        msg: JsonObject,
        fallbackDoi: String?,
        fallbackIsbn: String?,
    ): ResolvedMetadataCandidate {
        val title = msg.firstStringInArray("title")?.let(::cleanText)
        val venue = msg.firstStringInArray("container-title")?.let(::cleanText)
            ?: msg.firstStringInArray("short-container-title")?.let(::cleanText)
        val authors = (msg["author"] as? JsonArray)?.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val family = obj.stringOrNull("family")?.trim().orEmpty()
            val given = obj.stringOrNull("given")?.trim().orEmpty()
            val literal = obj.stringOrNull("name")?.trim().orEmpty()
            when {
                family.isNotEmpty() -> AuthorName(family = family, given = given)
                literal.isNotEmpty() -> AuthorName.parse(literal)
                else -> null
            }
        }.orEmpty()

        val year = extractCrossrefYear(msg, "published-print")
            ?: extractCrossrefYear(msg, "published-online")
            ?: extractCrossrefYear(msg, "issued")
            ?: extractCrossrefYear(msg, "created")

        val abstractRaw = msg.stringOrNull("abstract")?.let(::stripXmlAndNormalize)
        val doi = msg.stringOrNull("DOI")?.let(IdentifierExtractor::cleanDoi) ?: fallbackDoi
        val isbn = msg.firstStringInArray("ISBN")?.let(IdentifierExtractor::normalizeAndValidateIsbn) ?: fallbackIsbn

        return ResolvedMetadataCandidate(
            title = title,
            authors = authors,
            publicationYear = year,
            venue = venue,
            volume = msg.stringOrNull("volume")?.trim()?.takeIf { it.isNotEmpty() },
            issue = msg.stringOrNull("issue")?.trim()?.takeIf { it.isNotEmpty() },
            pages = msg.stringOrNull("page")?.trim()?.takeIf { it.isNotEmpty() },
            doi = doi,
            arxivId = null,
            isbn = isbn,
            abstractText = abstractRaw,
            source = MetadataSource.CROSSREF,
        )
    }

    private fun extractCrossrefYear(msg: JsonObject, field: String): Int? {
        val dateParts = msg[field]?.jsonObject?.get("date-parts") as? JsonArray ?: return null
        val firstTuple = dateParts.firstOrNull() as? JsonArray ?: return null
        val year = (firstTuple.firstOrNull() as? JsonPrimitive)?.intOrNull ?: return null
        return year.takeIf { it in 1800..2100 }
    }

    internal fun parseOpenAlexJson(rawJson: String, fallbackDoi: String? = null): AppResult<ResolvedMetadataCandidate> {
        return runCatching {
            val obj = json.parseToJsonElement(rawJson).jsonObject
            val title = (obj.stringOrNull("title") ?: obj.stringOrNull("display_name"))?.let(::cleanText)
            val year = (obj["publication_year"] as? JsonPrimitive)?.intOrNull?.takeIf { it in 1800..2100 }
            val authors = (obj["authorships"] as? JsonArray)?.mapNotNull { elem ->
                val authorship = elem as? JsonObject ?: return@mapNotNull null
                val rawName = authorship["author"]?.jsonObject?.stringOrNull("display_name")
                    ?: authorship.stringOrNull("raw_author_name")
                    ?: return@mapNotNull null
                AuthorName.parse(rawName)
            }.orEmpty()

            val primaryLoc = obj["primary_location"] as? JsonObject
            val venue = (primaryLoc?.get("source") as? JsonObject)?.stringOrNull("display_name")?.let(::cleanText)
            val biblio = obj["biblio"] as? JsonObject
            val volume = biblio?.stringOrNull("volume")?.takeIf { it.isNotBlank() }
            val issue = biblio?.stringOrNull("issue")?.takeIf { it.isNotBlank() }
            val firstPage = biblio?.stringOrNull("first_page")?.takeIf { it.isNotBlank() }
            val lastPage = biblio?.stringOrNull("last_page")?.takeIf { it.isNotBlank() }
            val pages = when {
                firstPage != null && lastPage != null && firstPage != lastPage -> "$firstPage-$lastPage"
                firstPage != null -> firstPage
                else -> null
            }
            val doi = obj.stringOrNull("doi")?.let(IdentifierExtractor::cleanDoi) ?: fallbackDoi
            val abstractText = reconstructOpenAlexAbstract(obj["abstract_inverted_index"] as? JsonObject)

            AppResult.Ok(
                ResolvedMetadataCandidate(
                    title = title,
                    authors = authors,
                    publicationYear = year,
                    venue = venue,
                    volume = volume,
                    issue = issue,
                    pages = pages,
                    doi = doi,
                    arxivId = null,
                    isbn = null,
                    abstractText = abstractText,
                    source = MetadataSource.OPENALEX,
                ),
            )
        }.getOrElse { e ->
            AppResult.Err(AppError.InvalidResponse("Could not parse OpenAlex response: ${e.message}"))
        }
    }

    private fun reconstructOpenAlexAbstract(invertedIndex: JsonObject?): String? {
        if (invertedIndex == null || invertedIndex.isEmpty()) return null
        val positions = mutableListOf<Pair<Int, String>>()
        for ((word, elem) in invertedIndex) {
            val arr = elem as? JsonArray ?: continue
            for (posElem in arr) {
                val pos = (posElem as? JsonPrimitive)?.intOrNull ?: continue
                positions += pos to word
            }
        }
        if (positions.isEmpty()) return null
        return positions.sortedBy { it.first }
            .joinToString(" ") { it.second }
            .let(::cleanText)
    }

    internal fun parseArxivAtomXml(rawXml: String, fallbackArxivId: String? = null): AppResult<ResolvedMetadataCandidate> {
        val entryMatch = Regex("""(?is)<entry\b[^>]*>(.*?)</entry>""").find(rawXml)
            ?: return AppResult.Err(AppError.NotFound("No arXiv entry found"))
        val entry = entryMatch.groupValues[1]

        val title = extractXmlTag(entry, "title")?.let(::cleanText)
        if (title.isNullOrBlank()) {
            return AppResult.Err(AppError.NotFound("arXiv entry has no title"))
        }
        val authors = Regex("""(?is)<author\b[^>]*>.*?<name\b[^>]*>(.*?)</name>.*?</author>""")
            .findAll(entry)
            .mapNotNull { AuthorName.parse(unescapeXml(it.groupValues[1])) }
            .toList()
        val published = extractXmlTag(entry, "published")
        val year = published?.let { Regex("""^(\d{4})""").find(it)?.groupValues?.get(1)?.toIntOrNull() }
        val summary = extractXmlTag(entry, "summary")?.let(::cleanText)
        val doi = extractXmlTag(entry, "arxiv:doi")?.let(IdentifierExtractor::cleanDoi)
        val journalRef = extractXmlTag(entry, "arxiv:journal_ref")?.let(::cleanText)
        val idTag = extractXmlTag(entry, "id")
        val parsedArxivId = idTag?.let(IdentifierExtractor::extractArxiv) ?: fallbackArxivId

        return AppResult.Ok(
            ResolvedMetadataCandidate(
                title = title,
                authors = authors,
                publicationYear = year,
                venue = journalRef ?: "arXiv preprint",
                doi = doi,
                arxivId = parsedArxivId,
                abstractText = summary,
                source = MetadataSource.ARXIV,
            ),
        )
    }

    // ---- URL & string helpers --------------------------------------------------

    private fun crossrefDoiUrl(doi: String): String =
        "$crossrefBaseUrl/works/${urlEncode(doi)}"

    private fun crossrefIsbnUrl(isbn: String): String =
        "$crossrefBaseUrl/works?filter=isbn:${urlEncode(isbn)}&rows=1"

    private fun openAlexDoiUrl(doi: String): String =
        "$openAlexBaseUrl/works/https://doi.org/${doi.split('/').joinToString("/") { urlEncode(it) }}"

    private fun arxivUrl(arxivId: String): String =
        "$arxivBaseUrl/api/query?id_list=${urlEncode(arxivId)}"

    private fun cleanArxivId(raw: String): String =
        IdentifierExtractor.extractArxiv(raw)
            ?: raw.trim().removePrefix("arXiv:").removePrefix("arxiv:").trim()

    private fun urlEncode(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name())

    private fun JsonObject.stringOrNull(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.firstStringInArray(key: String): String? {
        val arr = this[key] as? JsonArray ?: return null
        return (arr.firstOrNull() as? JsonPrimitive)?.contentOrNull
    }

    private fun extractXmlTag(xml: String, tag: String): String? {
        val escaped = Regex.escape(tag)
        val raw = Regex("""(?is)<$escaped\b[^>]*>(.*?)</$escaped>""").find(xml)?.groupValues?.get(1) ?: return null
        return unescapeXml(raw).trim().takeIf { it.isNotEmpty() }
    }

    private fun stripXmlAndNormalize(raw: String): String? =
        cleanText(unescapeXml(raw.replace(Regex("""<[^>]+>"""), " ")))

    private fun cleanText(raw: String): String? =
        raw.replace(Regex("""\s+"""), " ").trim().takeIf { it.isNotEmpty() }

    private fun unescapeXml(input: String): String = input
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")

    companion object {
        const val DEFAULT_CROSSREF_BASE_URL = "https://api.crossref.org"
        const val DEFAULT_ARXIV_BASE_URL = "https://export.arxiv.org"
        const val DEFAULT_OPENALEX_BASE_URL = "https://api.openalex.org"
        private const val USER_AGENT = "Tomevo/1.0 (Academic PDF Reader; offline-first)"

        private val json = Json { ignoreUnknownKeys = true }

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }
}
