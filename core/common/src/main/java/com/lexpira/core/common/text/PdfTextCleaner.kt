package com.lexpira.core.common.text

/**
 * Cleans PDF-extracted text artifacts before UI display, copy, anchoring, dictionary lookup,
 * or AI context transmission.
 *
 * Handles:
 * - Standard Unicode typographic ligatures (`ﬁ`, `ﬂ`, `ﬀ`, `ﬃ`, `ﬄ`, `ﬅ`, `ﬆ`, `Ĳ`, `ĳ`)
 * - Soft hyphens (`U+00AD`), zero-width formatting marks, and exotic whitespace
 * - Broken PDF font ToUnicode ligature mappings where `fi`/`ffi` render as `)` (e.g. `consulting )rm`
 *   -> `consulting firm`, `o)ce` -> `office`) or `fl`/`ffl` render as `(` (e.g. `re(ect` -> `reflect`),
 *   while leaving balanced parentheses and list markers (`(a)`, `1) first`, `f(x)`) untouched
 * - Jagged PDF visual line wraps (`\n`) and line-end word hyphenations (`manufac-\nturing`)
 */
object PdfTextCleaner {

    private val zeroWidthRegex = Regex("[\u200B-\u200D\u2060\uFEFF]")
    private val exoticSpaceRegex = Regex("[\u00A0\u2000-\u200A\u202F\u205F\u3000\t]+")
    private val multiSpaceRegex = Regex(" {2,}")
    private val whitespaceCollapseRegex = Regex("\\s+")
    private val listItemStartRegex = Regex("""^([•●▪◦\-*]|\d{1,3}[.)]|[A-Za-z][.)])\s+.*""")

    /**
     * Common compound prefixes that intentionally keep their hyphen when wrapped across lines.
     */
    private val compoundHyphenPrefixes = setOf(
        "anti", "auto", "co", "cross", "e", "ex", "fast", "fifty", "first", "forty",
        "four", "full", "half", "high", "inter", "long", "low", "meta", "micro",
        "macro", "mid", "mini", "multi", "ninety", "non", "open", "part", "post",
        "pre", "pseudo", "quasi", "real", "self", "semi", "seventy", "short",
        "sixty", "slow", "sub", "super", "third", "thirty", "three", "twenty",
        "two", "vice", "well",
    )

    /**
     * Lowercase substrings/roots where a broken `)` ligature represents `ffi` rather than `fi`
     * (e.g., `o)ce` -> `office`, `di)cult` -> `difficult`).
     */
    private val ffiRootHints = setOf(
        "offic", "difficul", "efficien", "inefficien", "sufficien", "insufficien",
        "coefficien", "traffic", "affirm", "affinit", "affiliat", "affix",
        "affidav", "diffiden", "effig", "scaffold", "coffin", "muffin",
        "ruffian", "stuffin", "puffin", "snuffin", "riffin",
    )

    /**
     * Lowercase word-initial fragments after a stray unmatched `(` that unambiguously represent
     * broken `fl` (excluding real English words like `our`, `at`, `in`, `on`, `as`, `ash`).
     */
    private val flInitialFragments = setOf(
        "ow", "ows", "owed", "owing",
        "uctuate", "uctuates", "uctuated", "uctuating", "uctuation", "uctuations",
        "uent", "uently", "uency",
        "ex", "exible", "exibly", "exibility",
        "ight", "ights",
        "oor", "oors",
        "agship", "agships",
        "avor", "avors", "avored", "avoring",
        "ashlight", "ashlights",
    )

    private val fflRootHints = setOf(
        "offline", "baffle", "baffl", "shuffle", "shuffl", "ruffle", "ruffl",
        "muffle", "muffl", "sniffle", "sniffl", "scuffle", "scuffl", "waffle",
        "waffl", "affluent", "affluenc", "effluent", "effluenc", "confluent",
        "confluenc",
    )

    private val flMedialRootHints = setOf(
        "reflect", "deflect", "inflect", "influent", "influenc", "conflict",
        "afflict", "inflict", "inflate", "inflat", "deflate", "deflat",
        "conflat", "overflow", "underflow", "workflow", "cashflow", "inflow",
        "outflow", "superflu", "camoufl", "flood", "floor", "fluid", "fluent",
        "flux", "fluctu", "float", "flower", "flourish", "flash", "flex",
    )

    /**
     * Joins extracted PDF text segments (such as `PdfPageTextContent` items) and cleans them.
     */
    fun joinSegments(
        segments: Iterable<String>,
        preserveParagraphBreaks: Boolean = false,
    ): String {
        val nonEmpty = segments.filter { it.isNotEmpty() }
        if (nonEmpty.isEmpty()) return ""
        return cleanExtractedText(
            raw = nonEmpty.joinToString(separator = "\n"),
            preserveParagraphBreaks = preserveParagraphBreaks,
        )
    }

    /**
     * Cleans PDF-extracted text for human reading, copying, anchoring, and AI prompts.
     */
    fun cleanExtractedText(
        raw: String,
        preserveParagraphBreaks: Boolean = true,
    ): String {
        if (raw.isEmpty()) return raw

        val lineNormalized = raw
            .replace("\r\n", "\n")
            .replace('\r', '\n')

        val cleanedChars = normalizeLigaturesAndInvisibles(lineNormalized)
        val ligaturesRepaired = repairBrokenParenLigatures(cleanedChars)
        val unwrapped = unwrapLineBreaks(
            text = ligaturesRepaired,
            preserveParagraphBreaks = preserveParagraphBreaks,
        )
        return unwrapped.trim()
    }

    /**
     * Finds the character range `[start, endExclusive)` of [query] inside [haystack], falling back
     * from exact matching to whitespace/ligature-normalized matching while mapping offsets back
     * into [haystack].
     */
    fun locateMatchRange(
        haystack: String,
        query: String,
        preferredCenter: Int? = null,
    ): IntRange? {
        if (haystack.isEmpty() || query.isBlank()) return null

        val exactMatches = collectExactMatches(haystack, query)
        if (exactMatches.isNotEmpty()) {
            return pickClosestMatch(exactMatches, preferredCenter)
        }

        val cleanedQuery = normalizeForMatching(query)
        if (cleanedQuery.isEmpty()) return null

        val normHaystack = StringBuilder(haystack.length)
        val normToOrigStart = ArrayList<Int>(haystack.length)
        val normToOrigEnd = ArrayList<Int>(haystack.length)

        var lastWasSpace = true
        var i = 0
        while (i < haystack.length) {
            val ch = haystack[i]
            if (ch.isWhitespace() || ch == '\u00A0' || ch == '\u2007' || ch == '\u202F') {
                if (!lastWasSpace && normHaystack.isNotEmpty()) {
                    normHaystack.append(' ')
                    normToOrigStart.add(i)
                    normToOrigEnd.add(i + 1)
                    lastWasSpace = true
                }
                i++
                continue
            }
            if (ch in ZERO_WIDTH_AND_SOFT_HYPHEN) {
                i++
                continue
            }
            val cleanedCharSeq = when (ch) {
                '\uFB00' -> "ff"
                '\uFB01' -> "fi"
                '\uFB02' -> "fl"
                '\uFB03' -> "ffi"
                '\uFB04' -> "ffl"
                '\uFB05', '\uFB06' -> "st"
                '\u0132' -> "IJ"
                '\u0133' -> "ij"
                else -> ch.toString()
            }
            for (c in cleanedCharSeq) {
                normHaystack.append(c)
                normToOrigStart.add(i)
                normToOrigEnd.add(i + 1)
            }
            lastWasSpace = false
            i++
        }

        val normStr = normHaystack.toString().trimEnd()
        if (normStr.isEmpty()) return null
        val normMatches = collectExactMatches(normStr, cleanedQuery)
            .ifEmpty { collectExactMatches(normStr.lowercase(), cleanedQuery.lowercase()) }
        if (normMatches.isEmpty()) return null

        val origMatches = normMatches.map { range ->
            normToOrigStart[range.first] until normToOrigEnd[range.last]
        }
        return pickClosestMatch(origMatches, preferredCenter)
    }

    private fun collectExactMatches(haystack: String, needle: String): List<IntRange> {
        if (needle.isEmpty() || haystack.length < needle.length) return emptyList()
        val results = mutableListOf<IntRange>()
        var searchFrom = 0
        while (searchFrom <= haystack.length - needle.length) {
            val hit = haystack.indexOf(needle, startIndex = searchFrom)
            if (hit < 0) break
            results += hit until (hit + needle.length)
            searchFrom = hit + 1
        }
        return results
    }

    private fun pickClosestMatch(matches: List<IntRange>, preferredCenter: Int?): IntRange {
        if (matches.size == 1 || preferredCenter == null) return matches.first()
        return matches.minBy { range ->
            val center = (range.first + range.last) / 2
            kotlin.math.abs(center - preferredCenter)
        }
    }

    private val ZERO_WIDTH_AND_SOFT_HYPHEN = setOf('\u00AD', '\u200B', '\u200C', '\u200D', '\u2060', '\uFEFF')

    private val standalonePageNumberRegex = Regex("""^\s*(?:[-–—]\s*)?(?:(?:page|sayfa|p\.|pp\.)\s*)?\d{1,5}(?:\s*(?:/|of)\s*\d{1,5})?(?:\s*[-–—])?\s*$""", RegexOption.IGNORE_CASE)
    private val bracketCitationRegex = Regex("""\s*\[\s*\d{1,4}(?:\s*[,;–\-]\s*\d{1,4})*\s*]""")
    private val readAloudAbbreviations = setOf(
        "dr", "mr", "mrs", "ms", "prof", "sr", "jr", "st", "fig", "figs", "eq", "eqs",
        "no", "nos", "vol", "vols", "pp", "al", "et", "vs", "etc", "e.g", "i.e", "approx",
        "inc", "ltd", "dept", "univ", "sec", "ch", "tab", "ref", "refs", "bk", "bkz", "vb", "vs",
    )

    data class ReadAloudSentence(
        val text: String,
        val startOffset: Int,
        val endOffset: Int,
    )

    /**
     * Cleans extracted PDF page text specifically for offline Read-Aloud TTS playback:
     * removes running headers/footers, standalone page numbers, broken ligatures,
     * soft hyphens, and (optionally) inline numeric citation brackets like `[12, 13]`.
     */
    fun cleanForReadAloud(
        raw: String,
        stripCitations: Boolean = true,
        headerFooterLines: Set<String> = emptySet(),
    ): String {
        if (raw.isBlank()) return ""
        val normalizedHeaderFooter = headerFooterLines
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()
        val filteredLines = raw
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .split('\n')
            .filter { line ->
                val trimmed = line.trim()
                if (trimmed.isEmpty()) return@filter true
                if (standalonePageNumberRegex.matches(trimmed)) return@filter false
                if (normalizedHeaderFooter.isNotEmpty() && trimmed.lowercase() in normalizedHeaderFooter) {
                    return@filter false
                }
                true
            }
            .joinToString("\n")

        var cleaned = cleanExtractedText(filteredLines, preserveParagraphBreaks = true)
        if (stripCitations) {
            cleaned = cleaned.replace(bracketCitationRegex, "")
        }
        return cleaned
            .replace(Regex("""[ \t]{2,}"""), " ")
            .replace(Regex(""" +([,.;:!?])"""), "$1")
            .trim()
    }

    /**
     * Splits cleaned text into speakable sentences while avoiding splits after academic
     * abbreviations (`Fig.`, `Eq.`, `Dr.`, `et al.`, `e.g.`) and decimal numbers (`3.14`).
     */
    fun splitSentencesForReadAloud(cleanedText: String): List<ReadAloudSentence> {
        if (cleanedText.isBlank()) return emptyList()
        val result = mutableListOf<ReadAloudSentence>()
        var sentenceStart = 0
        var i = 0
        val n = cleanedText.length

        while (i < n) {
            val ch = cleanedText[i]
            val isParagraphBreak = ch == '\n' && i + 1 < n && cleanedText[i + 1] == '\n'
            val isTerminalPunct = (ch == '.' || ch == '!' || ch == '?' || ch == '…') &&
                !isAbbreviationOrDecimal(cleanedText, i)

            if (isParagraphBreak) {
                emitSentence(cleanedText, sentenceStart, i, result)
                while (i < n && cleanedText[i].isWhitespace()) i++
                sentenceStart = i
                continue
            }

            if (isTerminalPunct) {
                var end = i + 1
                while (end < n && cleanedText[end] in charArrayOf('"', '”', '\'', '’', ')', ']')) {
                    end++
                }
                val followedBySpaceOrEnd = end >= n || cleanedText[end].isWhitespace()
                if (followedBySpaceOrEnd) {
                    emitSentence(cleanedText, sentenceStart, end, result)
                    i = end
                    while (i < n && cleanedText[i].isWhitespace()) i++
                    sentenceStart = i
                    continue
                }
            }
            i++
        }
        if (sentenceStart < n) {
            emitSentence(cleanedText, sentenceStart, n, result)
        }
        return result
    }

    private fun emitSentence(
        source: String,
        rawStart: Int,
        rawEnd: Int,
        out: MutableList<ReadAloudSentence>,
    ) {
        var s = rawStart
        var e = rawEnd
        while (s < e && source[s].isWhitespace()) s++
        while (e > s && source[e - 1].isWhitespace()) e--
        if (e <= s) return
        val text = source.substring(s, e).replace(Regex("""\s+"""), " ").trim()
        if (text.any { it.isLetterOrDigit() }) {
            out += ReadAloudSentence(text = text, startOffset = s, endOffset = e)
        }
    }

    private fun isAbbreviationOrDecimal(text: String, dotIndex: Int): Boolean {
        if (text[dotIndex] != '.') return false
        val prev = text.getOrNull(dotIndex - 1)
        val next = text.getOrNull(dotIndex + 1)
        if (prev != null && prev.isDigit() && next != null && next.isDigit()) return true
        // Single-letter initials like "J. Smith"
        if (prev != null && prev.isUpperCase()) {
            val beforePrev = text.getOrNull(dotIndex - 2)
            if (beforePrev == null || beforePrev.isWhitespace() || beforePrev == '(') return true
        }
        var tokenStart = dotIndex
        while (tokenStart > 0 && (text[tokenStart - 1].isLetter() || text[tokenStart - 1] == '.')) {
            tokenStart--
        }
        val token = text.substring(tokenStart, dotIndex).lowercase()
        return token in readAloudAbbreviations
    }

    /**
     * Produces a single-line, cleaned representation suitable for resilient substring matching.
     */
    fun normalizeForMatching(raw: String): String {
        if (raw.isBlank()) return ""
        return cleanExtractedText(raw, preserveParagraphBreaks = false)
            .replace(whitespaceCollapseRegex, " ")
            .trim()
    }

    private fun normalizeLigaturesAndInvisibles(text: String): String {
        val noZeroWidth = text
            .replace(zeroWidthRegex, "")
            .replace(exoticSpaceRegex, " ")

        val sb = StringBuilder(noZeroWidth.length + 16)
        var i = 0
        while (i < noZeroWidth.length) {
            val ch = noZeroWidth[i]
            when (ch) {
                '\uFB00' -> sb.append("ff")
                '\uFB01' -> sb.append("fi")
                '\uFB02' -> sb.append("fl")
                '\uFB03' -> sb.append("ffi")
                '\uFB04' -> sb.append("ffl")
                '\uFB05', '\uFB06' -> sb.append("st")
                '\u0132' -> sb.append("IJ")
                '\u0133' -> sb.append("ij")
                '\u00AD' -> {
                    // Soft hyphen followed by optional spaces + newline marks a syllable break.
                    var j = i + 1
                    while (j < noZeroWidth.length && noZeroWidth[j] == ' ') j++
                    if (j < noZeroWidth.length && noZeroWidth[j] == '\n') {
                        j++
                        while (j < noZeroWidth.length && noZeroWidth[j] == ' ') j++
                        i = j - 1
                    }
                    // Otherwise strip the soft hyphen directly.
                }
                else -> sb.append(ch)
            }
            i++
        }
        return sb.toString()
    }

    private fun repairBrokenParenLigatures(text: String): String {
        if (text.indexOf(')') < 0 && text.indexOf('(') < 0) return text

        val paired = computePairedParenFlags(text)
        val sb = StringBuilder(text.length + 8)
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            if (ch == ')') {
                val replacement = tryRepairClosingParenAsFi(text, i)
                if (replacement != null) {
                    sb.append(replacement)
                    i++
                    continue
                }
            } else if (ch == '(') {
                val replacement = tryRepairOpeningParenAsFl(text, i, isPaired = paired[i])
                if (replacement != null) {
                    sb.append(replacement)
                    i++
                    continue
                }
            }
            sb.append(ch)
            i++
        }
        return sb.toString()
    }

    private fun computePairedParenFlags(text: String): BooleanArray {
        val paired = BooleanArray(text.length)
        val openStack = ArrayDeque<Int>()
        for (i in text.indices) {
            when (text[i]) {
                '(' -> openStack.addLast(i)
                ')' -> if (openStack.isNotEmpty()) {
                    val openIdx = openStack.removeLast()
                    paired[openIdx] = true
                    paired[i] = true
                }
            }
        }
        return paired
    }

    private fun tryRepairClosingParenAsFi(text: String, index: Int): String? {
        val next = text.getOrNull(index + 1) ?: return null
        if (!next.isLetter() || !next.isLowerCase()) return null

        val prev = text.getOrNull(index - 1)
        if (prev != null && (prev.isDigit() || prev == ':' || prev == ';' || prev == '=')) {
            return null
        }

        val tokenStart = findTokenStart(text, index)
        val tokenEnd = findTokenEnd(text, index)
        val left = text.substring(tokenStart, index)
        val right = text.substring(index + 1, tokenEnd)

        // Never alter legitimate intra-token parentheticals such as `(sub)section` or `item(s)a`.
        if ('(' in left) return null

        val letterPrefix = left.takeLastWhile { it.isLetter() }
        val letterSuffix = right.takeWhile { it.isLetter() }
        if (letterSuffix.isEmpty()) return null

        if (letterPrefix.isEmpty()) {
            // Word-initial `)rm`, `)rst`, `)gure`, etc. A closing paren cannot validly open a word.
            if (prev != null && !prev.isWhitespace() && !isAllowedWordOpeningPunctuation(prev)) {
                return null
            }
            if (letterSuffix.length == 1 && !isValidSingleSuffixFiWord(letterSuffix)) {
                return null
            }
            return "fi"
        }

        // Word-medial `de)ne`, `bene)t`, `o)ce`, `di)cult`, `ef)cient`
        if (letterSuffix.length == 1 && !isValidSingleSuffixMedialWord(letterPrefix, letterSuffix)) {
            return null
        }
        if (letterPrefix.endsWith("f", ignoreCase = true)) {
            return "fi"
        }
        val candidateFfi = "${letterPrefix.lowercase()}ffi${letterSuffix.lowercase()}"
        if (ffiRootHints.any { candidateFfi.contains(it) }) {
            return "ffi"
        }
        return "fi"
    }

    private fun tryRepairOpeningParenAsFl(
        text: String,
        index: Int,
        isPaired: Boolean,
    ): String? {
        val next = text.getOrNull(index + 1) ?: return null
        if (!next.isLetter() || !next.isLowerCase()) return null

        val prev = text.getOrNull(index - 1)
        if (prev != null && prev.isDigit()) return null

        val tokenStart = findTokenStart(text, index)
        val tokenEnd = findTokenEnd(text, index)
        val left = text.substring(tokenStart, index)
        val right = text.substring(index + 1, tokenEnd)

        // Protect `item(s)`, `f(x)`, `word(a)b`, etc.
        if (')' in right) return null

        val letterPrefix = left.takeLastWhile { it.isLetter() }
        val letterSuffix = right.takeWhile { it.isLetter() }.lowercase()
        if (letterSuffix.length < 2) return null

        if (letterPrefix.isEmpty()) {
            if (isPaired) return null
            if (prev != null && !prev.isWhitespace() && !isAllowedWordOpeningPunctuation(prev)) {
                return null
            }
            return if (letterSuffix in flInitialFragments) "fl" else null
        }

        if (letterPrefix.endsWith("f", ignoreCase = true)) {
            val combined = "${letterPrefix.lowercase()}fl$letterSuffix"
            return if (fflRootHints.any { combined.contains(it) }) "fl" else null
        }

        val combinedFfl = "${letterPrefix.lowercase()}ffl$letterSuffix"
        if (fflRootHints.any { combinedFfl.contains(it) }) {
            return "ffl"
        }

        val combinedFl = "${letterPrefix.lowercase()}fl$letterSuffix"
        if (flMedialRootHints.any { combinedFl.contains(it) }) {
            return "fl"
        }

        return if (!isPaired && letterPrefix.length >= 2) "fl" else null
    }

    private fun unwrapLineBreaks(text: String, preserveParagraphBreaks: Boolean): String {
        val rawLines = text.split('\n')
        val out = StringBuilder(text.length)
        var pendingBlankLine = false

        for (rawLine in rawLines) {
            val line = rawLine.replace(multiSpaceRegex, " ").trim()
            if (line.isEmpty()) {
                if (out.isNotEmpty()) {
                    pendingBlankLine = true
                }
                continue
            }

            if (out.isEmpty()) {
                out.append(line)
                continue
            }

            if (pendingBlankLine) {
                out.append(if (preserveParagraphBreaks) "\n\n" else " ")
                out.append(line)
                pendingBlankLine = false
                continue
            }

            if (preserveParagraphBreaks && listItemStartRegex.matches(line)) {
                out.append('\n').append(line)
                continue
            }

            val lastCh = out[out.lastIndex]
            if (lastCh == '-' || lastCh == '\u2010') {
                val wordBeforeHyphen = out.substring(0, out.length - 1).takeLastWhile { it.isLetter() }
                val nextWord = line.takeWhile { it.isLetter() }
                if (wordBeforeHyphen.length >= 2 && nextWord.length >= 2 && nextWord.all { it.isLowerCase() }) {
                    if (wordBeforeHyphen.lowercase() !in compoundHyphenPrefixes) {
                        // Remove the visual line-wrap hyphen and join the broken syllable directly.
                        out.setLength(out.length - 1)
                    }
                    out.append(line)
                    continue
                }
            }

            out.append(' ').append(line)
        }

        return out.toString()
    }

    private fun findTokenStart(text: String, index: Int): Int {
        var i = index
        while (i > 0 && !text[i - 1].isWhitespace()) i--
        return i
    }

    private fun findTokenEnd(text: String, index: Int): Int {
        var i = index + 1
        while (i < text.length && !text[i].isWhitespace()) i++
        return i
    }

    private fun isAllowedWordOpeningPunctuation(ch: Char): Boolean =
        ch == '"' || ch == '\'' || ch == '“' || ch == '‘' ||
            ch == '—' || ch == '–' || ch == '-' || ch == '/' || ch == '('

    private fun isValidSingleSuffixFiWord(suffix: String): Boolean =
        suffix == "t" || suffix == "x" || suffix == "b"

    private fun isValidSingleSuffixMedialWord(prefix: String, suffix: String): Boolean {
        val candidate = "${prefix.lowercase()}fi${suffix.lowercase()}"
        val candidateFfi = "${prefix.lowercase()}ffi${suffix.lowercase()}"
        return candidate == "afix" || candidate == "unfit" || candidate == "misfit" ||
            candidate == "outfit" || candidate == "refit" || candidate == "elfin" ||
            candidateFfi == "affix"
    }
}
