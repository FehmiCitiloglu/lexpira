package com.lexpira.core.document.bibliography

import com.lexpira.core.document.LibraryDocument
import java.text.Normalizer
import java.util.Locale

data class ParsedBibEntry(
    val entryType: String,
    val citekey: String,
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
)

enum class BibMatchReason {
    DOI,
    ARXIV,
    CITEKEY,
    TITLE,
}

data class BibImportMatch(
    val document: LibraryDocument,
    val entry: ParsedBibEntry,
    val reason: BibMatchReason,
)

data class BibImportMatchReport(
    val matches: List<BibImportMatch>,
    val unmatchedEntries: List<ParsedBibEntry>,
)

/**
 * Deterministic BibTeX (`.bib`) and RIS (`.ris`) exporter + Zotero/Mendeley `.bib` parser & matcher.
 * 100% offline, pure Kotlin.
 */
object BibTexRisCodec {

    fun exportBibTex(items: List<Pair<LibraryDocument, BibliographicMetadata?>>): String {
        if (items.isEmpty()) return ""
        val usedKeys = HashSet<String>()
        return items.joinToString("\n\n") { (doc, meta) ->
            formatSingleBibTexEntry(doc, meta, usedKeys)
        } + "\n"
    }

    fun formatSingleBibTexEntry(
        document: LibraryDocument,
        metadata: BibliographicMetadata?,
        usedKeys: MutableSet<String> = HashSet(),
    ): String {
        val title = metadata?.effectiveTitle(document.title) ?: document.title
        val baseKey = metadata?.effectiveCitekey(document.title)
            ?: BibliographicMetadata.generateCitekey(emptyList(), null, title)
        var citekey = baseKey
        var suffix = 'a'
        while (!usedKeys.add(citekey)) {
            citekey = "$baseKey$suffix"
            suffix++
        }

        val entryType = inferBibEntryType(metadata)
        val lines = mutableListOf<String>()
        lines += "@$entryType{$citekey,"
        if (metadata != null && metadata.authors.isNotEmpty()) {
            val authorsStr = metadata.authors.joinToString(" and ") { it.displayLastFirst() }
            lines += "  author = {${escapeBib(authorsStr)}},"
        }
        lines += "  title = {${escapeBib(title)}},"
        metadata?.publicationYear?.let { lines += "  year = {$it}," }
        metadata?.venue?.takeIf { it.isNotBlank() }?.let { venue ->
            val venueField = when (entryType) {
                "inproceedings" -> "booktitle"
                "book" -> "publisher"
                else -> "journal"
            }
            lines += "  $venueField = {${escapeBib(venue)}},"
        }
        metadata?.volume?.takeIf { it.isNotBlank() }?.let { lines += "  volume = {${escapeBib(it)}}," }
        metadata?.issue?.takeIf { it.isNotBlank() }?.let { lines += "  number = {${escapeBib(it)}}," }
        metadata?.pages?.takeIf { it.isNotBlank() }?.let { lines += "  pages = {${escapeBib(it)}}," }
        metadata?.doi?.takeIf { it.isNotBlank() }?.let { lines += "  doi = {${escapeBib(it)}}," }
        metadata?.arxivId?.takeIf { it.isNotBlank() }?.let { arxiv ->
            lines += "  eprint = {${escapeBib(arxiv)}},"
            lines += "  archivePrefix = {arXiv},"
        }
        metadata?.isbn?.takeIf { it.isNotBlank() }?.let { lines += "  isbn = {${escapeBib(it)}}," }
        metadata?.abstractText?.takeIf { it.isNotBlank() }?.let { lines += "  abstract = {${escapeBib(it)}}," }

        // Remove trailing comma on last field for strict BibTeX compatibility
        if (lines.size > 1) {
            lines[lines.lastIndex] = lines.last().removeSuffix(",")
        }
        lines += "}"
        return lines.joinToString("\n")
    }

    fun exportRis(items: List<Pair<LibraryDocument, BibliographicMetadata?>>): String {
        if (items.isEmpty()) return ""
        return items.joinToString("\n\n") { (doc, meta) ->
            formatSingleRisEntry(doc, meta)
        } + "\n"
    }

    fun formatSingleRisEntry(
        document: LibraryDocument,
        metadata: BibliographicMetadata?,
    ): String {
        val title = metadata?.effectiveTitle(document.title) ?: document.title
        val risType = when {
            !metadata?.isbn.isNullOrBlank() -> "BOOK"
            metadata?.venue != null && CONFERENCE_VENUE_REGEX.containsMatchIn(metadata.venue) -> "CONF"
            !metadata?.venue.isNullOrBlank() -> "JOUR"
            else -> "GEN"
        }
        val lines = mutableListOf<String>()
        lines += "TY  - $risType"
        lines += "TI  - ${cleanRisLine(title)}"
        metadata?.authors.orEmpty().forEach { author ->
            lines += "AU  - ${cleanRisLine(author.displayLastFirst())}"
        }
        metadata?.publicationYear?.let { lines += "PY  - $it" }
        metadata?.venue?.takeIf { it.isNotBlank() }?.let { lines += "JO  - ${cleanRisLine(it)}" }
        metadata?.volume?.takeIf { it.isNotBlank() }?.let { lines += "VL  - ${cleanRisLine(it)}" }
        metadata?.issue?.takeIf { it.isNotBlank() }?.let { lines += "IS  - ${cleanRisLine(it)}" }
        metadata?.pages?.takeIf { it.isNotBlank() }?.let { pages ->
            val parts = pages.split(Regex("""\s*[-–—]+\s*"""), limit = 2)
            if (parts.size == 2) {
                lines += "SP  - ${cleanRisLine(parts[0])}"
                lines += "EP  - ${cleanRisLine(parts[1])}"
            } else {
                lines += "SP  - ${cleanRisLine(pages)}"
            }
        }
        metadata?.doi?.takeIf { it.isNotBlank() }?.let { lines += "DO  - ${cleanRisLine(it)}" }
        metadata?.isbn?.takeIf { it.isNotBlank() }?.let { lines += "SN  - ${cleanRisLine(it)}" }
        metadata?.arxivId?.takeIf { it.isNotBlank() }?.let { lines += "UR  - https://arxiv.org/abs/${cleanRisLine(it)}" }
        metadata?.abstractText?.takeIf { it.isNotBlank() }?.let { lines += "AB  - ${cleanRisLine(it)}" }
        val key = metadata?.effectiveCitekey(document.title)
        if (!key.isNullOrBlank()) lines += "ID  - ${cleanRisLine(key)}"
        lines += "ER  - "
        return lines.joinToString("\n")
    }

    // ---- BibTeX parser (Zotero / Mendeley / BibLaTeX compatible) ---------------

    fun parseBibTex(raw: String): List<ParsedBibEntry> {
        val entries = mutableListOf<ParsedBibEntry>()
        val n = raw.length
        var i = 0
        while (i < n) {
            val at = raw.indexOf('@', i)
            if (at < 0) break
            var pos = at + 1
            while (pos < n && raw[pos].isWhitespace()) pos++
            val typeStart = pos
            while (pos < n && (raw[pos].isLetterOrDigit() || raw[pos] == '_' || raw[pos] == '-')) pos++
            val entryType = raw.substring(typeStart, pos).lowercase(Locale.ROOT)
            while (pos < n && raw[pos].isWhitespace()) pos++
            if (pos >= n || (raw[pos] != '{' && raw[pos] != '(')) {
                i = pos + 1
                continue
            }
            val openDelim = raw[pos]
            val closeDelim = if (openDelim == '{') '}' else ')'
            pos++ // skip opening delimiter

            // Find matching closing delimiter while respecting nested braces and quoted strings
            val bodyStart = pos
            var depth = 1
            var inQuotes = false
            while (pos < n && depth > 0) {
                val c = raw[pos]
                if (c == '\\' && pos + 1 < n) {
                    pos += 2
                    continue
                }
                if (c == '"' && depth == 1) {
                    inQuotes = !inQuotes
                } else if (!inQuotes) {
                    if (c == openDelim || c == '{') depth++
                    else if (c == closeDelim || c == '}') depth--
                }
                pos++
            }
            val bodyEnd = (pos - 1).coerceAtLeast(bodyStart)
            i = pos

            if (entryType in setOf("comment", "preamble", "string") || entryType.isBlank()) continue
            val body = raw.substring(bodyStart, bodyEnd)
            parseEntryBody(entryType, body)?.let { entries += it }
        }
        return entries
    }

    fun matchImportedEntries(
        entries: List<ParsedBibEntry>,
        documents: List<LibraryDocument>,
        existingMetadata: Map<String, BibliographicMetadata>,
    ): BibImportMatchReport {
        val matches = mutableListOf<BibImportMatch>()
        val unmatched = mutableListOf<ParsedBibEntry>()
        val matchedDocIds = HashSet<String>()

        for (entry in entries) {
            val match = findBestMatch(entry, documents, existingMetadata, matchedDocIds)
            if (match != null) {
                matchedDocIds.add(match.document.id.value)
                matches += match
            } else {
                unmatched += entry
            }
        }
        return BibImportMatchReport(matches = matches, unmatchedEntries = unmatched)
    }

    private fun findBestMatch(
        entry: ParsedBibEntry,
        documents: List<LibraryDocument>,
        existingMetadata: Map<String, BibliographicMetadata>,
        alreadyMatched: Set<String>,
    ): BibImportMatch? {
        val available = documents.filter { it.id.value !in alreadyMatched }
        if (available.isEmpty()) return null

        // 1. DOI exact match
        val entryDoi = entry.doi?.let(IdentifierExtractor::cleanDoi)?.lowercase(Locale.ROOT)
        if (entryDoi != null) {
            available.firstOrNull { doc ->
                existingMetadata[doc.id.value]?.doi?.let(IdentifierExtractor::cleanDoi)?.lowercase(Locale.ROOT) == entryDoi
            }?.let { return BibImportMatch(it, entry, BibMatchReason.DOI) }
        }

        // 2. arXiv ID exact match (ignoring version suffix vN)
        val entryArxiv = entry.arxivId?.let(::stripArxivVersion)?.lowercase(Locale.ROOT)
        if (entryArxiv != null) {
            available.firstOrNull { doc ->
                existingMetadata[doc.id.value]?.arxivId?.let(::stripArxivVersion)?.lowercase(Locale.ROOT) == entryArxiv
            }?.let { return BibImportMatch(it, entry, BibMatchReason.ARXIV) }
        }

        // 3. Citekey match
        val entryKey = entry.citekey.trim().lowercase(Locale.ROOT)
        if (entryKey.isNotEmpty()) {
            available.firstOrNull { doc ->
                val existingKey = existingMetadata[doc.id.value]?.citekey?.trim()?.lowercase(Locale.ROOT)
                existingKey != null && existingKey == entryKey
            }?.let { return BibImportMatch(it, entry, BibMatchReason.CITEKEY) }
        }

        // 4. Normalized title match (exact or high token Jaccard >= 0.72)
        val entryTitle = entry.title?.let(::normalizeTitleForMatch)?.takeIf { it.isNotEmpty() } ?: return null
        val entryTokens = titleTokens(entryTitle)
        var bestDoc: LibraryDocument? = null
        var bestScore = 0.0
        for (doc in available) {
            val candidateTitle = normalizeTitleForMatch(
                existingMetadata[doc.id.value]?.effectiveTitle(doc.title) ?: doc.title,
            )
            if (candidateTitle == entryTitle) {
                return BibImportMatch(doc, entry, BibMatchReason.TITLE)
            }
            val candidateTokens = titleTokens(candidateTitle)
            if (entryTokens.isNotEmpty() && candidateTokens.isNotEmpty()) {
                val overlap = entryTokens.intersect(candidateTokens).size.toDouble()
                val union = entryTokens.union(candidateTokens).size.toDouble()
                val score = overlap / union
                if (score > bestScore) {
                    bestScore = score
                    bestDoc = doc
                }
            }
        }
        return if (bestDoc != null && bestScore >= 0.72) {
            BibImportMatch(bestDoc, entry, BibMatchReason.TITLE)
        } else {
            null
        }
    }

    private fun parseEntryBody(entryType: String, body: String): ParsedBibEntry? {
        val commaIdx = body.indexOf(',')
        if (commaIdx < 0) return null
        val citekey = body.substring(0, commaIdx).trim()
        if (citekey.isEmpty()) return null

        val fields = parseBibFields(body.substring(commaIdx + 1))
        val title = fields["title"]?.let(::cleanBibValue)
        val authors = fields["author"]?.let(::splitBibAuthors).orEmpty()
        val year = (fields["year"] ?: fields["date"])?.let { raw ->
            Regex("""(19\d{2}|20\d{2})""").find(raw)?.groupValues?.get(1)?.toIntOrNull()
        }
        val venue = (fields["journal"] ?: fields["journaltitle"] ?: fields["booktitle"] ?: fields["publisher"])
            ?.let(::cleanBibValue)
        val volume = fields["volume"]?.let(::cleanBibValue)
        val issue = (fields["number"] ?: fields["issue"])?.let(::cleanBibValue)
        val pages = fields["pages"]?.let(::cleanBibValue)?.replace("--", "-")
        val doi = fields["doi"]?.let(::cleanBibValue)?.let(IdentifierExtractor::cleanDoi)
        val arxivId = (fields["eprint"] ?: fields["arxivid"] ?: fields["url"])
            ?.let(::cleanBibValue)
            ?.let { raw ->
                IdentifierExtractor.extractArxiv(raw)
                    ?: if (fields["archiveprefix"]?.equals("arxiv", ignoreCase = true) == true) raw else null
            }
        val isbn = fields["isbn"]?.let(::cleanBibValue)?.let(IdentifierExtractor::normalizeAndValidateIsbn)
        val abstractText = fields["abstract"]?.let(::cleanBibValue)

        return ParsedBibEntry(
            entryType = entryType,
            citekey = citekey,
            title = title,
            authors = authors,
            publicationYear = year,
            venue = venue,
            volume = volume,
            issue = issue,
            pages = pages,
            doi = doi,
            arxivId = arxivId,
            isbn = isbn,
            abstractText = abstractText,
        )
    }

    private fun parseBibFields(input: String): Map<String, String> {
        val fields = LinkedHashMap<String, String>()
        val n = input.length
        var i = 0
        while (i < n) {
            while (i < n && (input[i].isWhitespace() || input[i] == ',')) i++
            if (i >= n) break
            val nameStart = i
            while (i < n && (input[i].isLetterOrDigit() || input[i] == '_' || input[i] == '-')) i++
            val name = input.substring(nameStart, i).lowercase(Locale.ROOT)
            while (i < n && input[i].isWhitespace()) i++
            if (name.isEmpty() || i >= n || input[i] != '=') {
                // Skip to next comma
                while (i < n && input[i] != ',') i++
                continue
            }
            i++ // skip '='
            val valueParts = mutableListOf<String>()
            while (i < n) {
                while (i < n && input[i].isWhitespace()) i++
                if (i >= n) break
                val part = when (input[i]) {
                    '{' -> {
                        val start = ++i
                        var depth = 1
                        while (i < n && depth > 0) {
                            when {
                                input[i] == '\\' && i + 1 < n -> i += 2
                                input[i] == '{' -> { depth++; i++ }
                                input[i] == '}' -> { depth--; i++ }
                                else -> i++
                            }
                        }
                        input.substring(start, (i - 1).coerceAtLeast(start))
                    }
                    '"' -> {
                        val start = ++i
                        var depth = 0
                        while (i < n) {
                            when {
                                input[i] == '\\' && i + 1 < n -> i += 2
                                input[i] == '{' -> { depth++; i++ }
                                input[i] == '}' && depth > 0 -> { depth--; i++ }
                                input[i] == '"' && depth == 0 -> { i++; break }
                                else -> i++
                            }
                        }
                        input.substring(start, (i - 1).coerceAtLeast(start))
                    }
                    else -> {
                        val start = i
                        while (i < n && input[i] != ',' && input[i] != '#' && !input[i].isWhitespace()) i++
                        input.substring(start, i)
                    }
                }
                valueParts += part
                while (i < n && input[i].isWhitespace()) i++
                if (i < n && input[i] == '#') {
                    i++
                    continue
                }
                break
            }
            fields[name] = valueParts.joinToString("")
        }
        return fields
    }

    private fun splitBibAuthors(raw: String): List<AuthorName> {
        // Split on top-level case-insensitive " and " outside braces
        val parts = mutableListOf<String>()
        val current = StringBuilder()
        var depth = 0
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '{') {
                depth++
                current.append(c)
                i++
            } else if (c == '}' && depth > 0) {
                depth--
                current.append(c)
                i++
            } else if (depth == 0 && i + 5 <= raw.length &&
                raw[i].isWhitespace() &&
                raw.regionMatches(i + 1, "and", 0, 3, ignoreCase = true) &&
                raw[i + 4].isWhitespace()
            ) {
                parts += current.toString()
                current.setLength(0)
                i += 5
            } else {
                current.append(c)
                i++
            }
        }
        if (current.isNotEmpty()) parts += current.toString()
        return parts.mapNotNull { cleanBibValue(it)?.let(AuthorName::parse) }
    }

    private fun cleanBibValue(raw: String): String? {
        var s = raw
            .replace("\\\"a", "ä").replace("\\\"{a}", "ä")
            .replace("\\\"o", "ö").replace("\\\"{o}", "ö")
            .replace("\\\"u", "ü").replace("\\\"{u}", "ü")
            .replace("\\\"A", "Ä").replace("\\\"O", "Ö").replace("\\\"U", "Ü")
            .replace("\\'e", "é").replace("\\'{e}", "é")
            .replace("\\'a", "á").replace("\\'i", "í").replace("\\'o", "ó").replace("\\'u", "ú")
            .replace("\\c{c}", "ç").replace("\\c{C}", "Ç")
            .replace("\\c{s}", "ş").replace("\\c{S}", "Ş")
            .replace("\\u{g}", "ğ").replace("\\u{G}", "Ğ")
            .replace("\\.{I}", "İ").replace("{\\i}", "ı")
            .replace("\\&", "&")
            .replace("\\%", "%")
            .replace("\\_", "_")
            .replace("~", " ")
        s = s.replace("{", "").replace("}", "")
        return s.replace(Regex("""\s+"""), " ").trim().takeIf { it.isNotEmpty() }
    }

    private val CONFERENCE_VENUE_REGEX = Regex(
        """\b(proceedings|proc\.|conference|conf\.|symposium|workshop|neurips|nips|icml|iclr|cvpr|iccv|eccv|acl|emnlp|naacl|kdd|sigir|chi|aaai|ijcai)\b""",
        RegexOption.IGNORE_CASE,
    )

    private fun inferBibEntryType(metadata: BibliographicMetadata?): String = when {
        !metadata?.isbn.isNullOrBlank() -> "book"
        metadata?.venue != null && CONFERENCE_VENUE_REGEX.containsMatchIn(metadata.venue) -> "inproceedings"
        !metadata?.venue.isNullOrBlank() || !metadata?.doi.isNullOrBlank() -> "article"
        else -> "misc"
    }

    private fun escapeBib(raw: String): String =
        raw.replace("\r\n", " ").replace("\n", " ").replace(Regex("""\s+"""), " ").trim()

    private fun cleanRisLine(raw: String): String =
        raw.replace("\r\n", " ").replace("\n", " ").replace(Regex("""\s+"""), " ").trim()

    private fun stripArxivVersion(arxivId: String): String =
        arxivId.trim().replace(Regex("""v\d+$""", RegexOption.IGNORE_CASE), "")

    private fun normalizeTitleForMatch(title: String): String {
        val noExt = title.trim().removeSuffix(".pdf").removeSuffix(".PDF")
        val nfd = Normalizer.normalize(noExt, Normalizer.Form.NFD)
            .replace(Regex("""\p{InCombiningDiacriticalMarks}+"""), "")
        return nfd.lowercase(Locale.ROOT)
            .replace(Regex("""[^a-z0-9\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun titleTokens(normalized: String): Set<String> =
        normalized.split(' ').filter { it.length >= 2 }.toSet()
}
