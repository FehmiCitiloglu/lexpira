package com.lexpira.core.pdf

/**
 * Pure text span utilities for expanding an existing selection on a PDF page to the
 * next word, enclosing sentence, or enclosing paragraph.
 */
object TextSelectionSpanFinder {

    data class TextRange(val start: Int, val end: Int) {
        val isEmpty: Boolean get() = end <= start
    }

    /**
     * Locates [query] inside [pageText], picking the occurrence matching [targetOccurrence]
     * (0-based) or closest to [preferredCharIndex] when provided. Falls back to normalized
     * whitespace matching when line breaks differ between the selection and extracted text.
     */
    fun locateOccurrence(
        pageText: String,
        query: String,
        targetOccurrence: Int? = null,
        preferredCharIndex: Int? = null,
    ): TextRange? {
        val needle = query.trim()
        if (pageText.isEmpty() || needle.isEmpty()) return null

        val exactMatches = findAllExactMatches(pageText, needle)
        if (exactMatches.isNotEmpty()) {
            return pickBestMatch(exactMatches, targetOccurrence, preferredCharIndex)
        }

        // Fallback: PDF text runs may contain `\n` or multiple spaces where selection uses `" "`.
        val whitespaceMatches = findNormalizedWhitespaceMatches(pageText, needle)
        if (whitespaceMatches.isNotEmpty()) {
            return pickBestMatch(whitespaceMatches, targetOccurrence, preferredCharIndex)
        }

        // Second fallback: cleaned selection (e.g. `firm`, `office`, joined hyphens) matched against raw PDF text.
        val ligatureMatches = findLigatureTolerantMatches(pageText, needle)
        if (ligatureMatches.isNotEmpty()) {
            return pickBestMatch(ligatureMatches, targetOccurrence, preferredCharIndex)
        }
        return null
    }

    /**
     * Expands `[start, end)` forward across any whitespace and trailing punctuation to include
     * the next word on the page. Returns the original range when already at end of page.
     */
    fun expandNextWord(pageText: String, start: Int, end: Int): TextRange {
        val safeStart = start.coerceIn(0, pageText.length)
        var cursor = end.coerceIn(safeStart, pageText.length)
        while (cursor < pageText.length && pageText[cursor].isWhitespace()) {
            cursor++
        }
        if (cursor >= pageText.length) return TextRange(safeStart, pageText.length)

        while (cursor < pageText.length && !pageText[cursor].isWhitespace()) {
            cursor++
        }
        return TextRange(safeStart, cursor)
    }

    /**
     * Expands `[start, end)` to the full sentence containing the selection.
     */
    fun expandSentence(pageText: String, start: Int, end: Int): TextRange {
        if (pageText.isEmpty()) return TextRange(0, 0)
        val safeStart = start.coerceIn(0, pageText.length)
        val safeEnd = end.coerceIn(safeStart, pageText.length)

        var s = safeStart
        while (s > 0) {
            if (isParagraphGapBefore(pageText, s)) break
            if (isSentenceEndAt(pageText, s - 1)) break
            s--
        }
        while (s < safeStart && pageText[s].isWhitespace()) {
            s++
        }

        var e = safeEnd
        // If current selection itself ends right before closing quote/punctuation, walk to boundary.
        while (e < pageText.length) {
            if (isParagraphGapAfter(pageText, e)) break
            val ch = pageText[e]
            e++
            if (isSentenceTerminator(ch) && isSentenceEndAt(pageText, e - 1)) {
                while (e < pageText.length && pageText[e] in CLOSING_SENTENCE_CHARS) {
                    e++
                }
                break
            }
        }
        while (e > safeEnd && pageText[e - 1].isWhitespace()) {
            e--
        }
        return TextRange(s, maxOf(s, e))
    }

    /**
     * Expands `[start, end)` to the enclosing paragraph, recognizing double line breaks as well
     * as indented starts, list/attribution lines, and short lines ending with terminal punctuation.
     */
    fun expandParagraph(pageText: String, start: Int, end: Int): TextRange {
        if (pageText.isEmpty()) return TextRange(0, 0)
        val safeStart = start.coerceIn(0, pageText.length)
        val safeEnd = end.coerceIn(safeStart, pageText.length)
        val lines = splitLinesWithRanges(pageText)
        if (lines.isEmpty()) return TextRange(safeStart, safeEnd)

        val typicalLineLength = estimateTypicalLineLength(lines)
        val firstLineIdx = lines.indexOfFirst { safeStart <= it.end }.coerceAtLeast(0)
        val lastLineIdx = lines.indexOfLast { safeEnd > it.start || safeEnd == it.start && it.start == pageText.length }
            .coerceAtLeast(firstLineIdx)

        var paraFirst = firstLineIdx
        while (paraFirst > 0) {
            val prev = lines[paraFirst - 1]
            val curr = lines[paraFirst]
            if (isParagraphBoundaryBetween(pageText, prev, curr, typicalLineLength)) break
            paraFirst--
        }

        var paraLast = lastLineIdx
        while (paraLast < lines.lastIndex) {
            val curr = lines[paraLast]
            val next = lines[paraLast + 1]
            if (isParagraphBoundaryBetween(pageText, curr, next, typicalLineLength)) break
            paraLast++
        }

        val rawStart = lines[paraFirst].start
        val rawEnd = lines[paraLast].end
        var trimmedStart = rawStart
        var trimmedEnd = rawEnd
        while (trimmedStart < trimmedEnd && pageText[trimmedStart].isWhitespace()) trimmedStart++
        while (trimmedEnd > trimmedStart && pageText[trimmedEnd - 1].isWhitespace()) trimmedEnd--
        return TextRange(trimmedStart, trimmedEnd)
    }

    /**
     * Extracts clean start and end search anchors for a substring [range] so `PdfDocument.searchDocument`
     * can resolve authoritative PDF coordinates for both edges.
     */
    fun extractSearchEdgeNeedles(pageText: String, range: TextRange): Pair<String, String>? {
        if (range.isEmpty) return null
        val sub = pageText.substring(range.start, range.end).trim()
        if (sub.isEmpty()) return null

        // Work with whitespace-normalized tokens from the first and last non-blank lines.
        val tokens = sub.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return null

        val firstToken = cleanSearchToken(tokens.first())
        val lastToken = cleanSearchToken(tokens.last())
        if (firstToken.isEmpty() || lastToken.isEmpty()) return null

        // Use two-word anchors when short enough to stay single-line and unique.
        val startNeedle = if (tokens.size >= 2 && firstToken.length + tokens[1].length < 24 && '\n' !in sub.take(30)) {
            val second = cleanSearchToken(tokens[1])
            if (second.isNotEmpty() && !firstToken.endsWith("-")) "$firstToken $second" else firstToken
        } else {
            firstToken
        }
        val endNeedle = if (tokens.size >= 2 && lastToken.length + tokens[tokens.size - 2].length < 24) {
            val prev = cleanSearchToken(tokens[tokens.size - 2])
            if (prev.isNotEmpty() && !prev.endsWith("-")) "$prev $lastToken" else lastToken
        } else {
            lastToken
        }
        return startNeedle to endNeedle
    }

    private fun cleanSearchToken(token: String): String {
        val stripped = token.trim { !it.isLetterOrDigit() }
        return stripped.ifEmpty { token.trim() }
    }

    private fun findAllExactMatches(text: String, needle: String): List<TextRange> {
        val out = ArrayList<TextRange>()
        var from = 0
        while (from <= text.length - needle.length) {
            val idx = text.indexOf(needle, startIndex = from)
            if (idx < 0) break
            out += TextRange(idx, idx + needle.length)
            from = idx + maxOf(1, needle.length)
        }
        return out
    }

    private fun findNormalizedWhitespaceMatches(text: String, needle: String): List<TextRange> {
        val parts = needle.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (parts.isEmpty()) return emptyList()
        val pattern = Regex(parts.joinToString("\\s+") { Regex.escape(it) })
        return pattern.findAll(text).map { TextRange(it.range.first, it.range.last + 1) }.toList()
    }

    private fun findLigatureTolerantMatches(text: String, needle: String): List<TextRange> {
        val parts = needle.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (parts.isEmpty()) return emptyList()
        val patternStr = parts.joinToString("(?:\\s+|\u00AD\\s*)") { token ->
            buildLigatureTolerantTokenRegex(token)
        }
        return Regex(patternStr).findAll(text)
            .map { TextRange(it.range.first, it.range.last + 1) }
            .toList()
    }

    private fun buildLigatureTolerantTokenRegex(token: String): String {
        val sb = StringBuilder(token.length * 2)
        val literal = StringBuilder()
        fun flushLiteral() {
            if (literal.isNotEmpty()) {
                sb.append(Regex.escape(literal.toString()))
                literal.clear()
            }
        }
        var i = 0
        while (i < token.length) {
            val rest = token.substring(i)
            val alt = when {
                rest.startsWith("ffi") -> "(?:ffi|\uFB03|\\)|f\\)|f\uFB01)"
                rest.startsWith("ffl") -> "(?:ffl|\uFB04|\\(|f\\(|f\uFB02)"
                rest.startsWith("fi") -> "(?:fi|\uFB01|\\))"
                rest.startsWith("fl") -> "(?:fl|\uFB02|\\()"
                rest.startsWith("ff") -> "(?:ff|\uFB00)"
                rest.startsWith("st") -> "(?:st|\uFB05|\uFB06)"
                else -> null
            }
            if (alt != null) {
                flushLiteral()
                sb.append(alt)
                i += when {
                    rest.startsWith("ffi") || rest.startsWith("ffl") -> 3
                    else -> 2
                }
            } else {
                literal.append(token[i])
                i++
            }
        }
        flushLiteral()
        return sb.toString()
    }

    private fun pickBestMatch(
        matches: List<TextRange>,
        targetOccurrence: Int?,
        preferredCharIndex: Int?,
    ): TextRange {
        if (targetOccurrence != null && targetOccurrence in matches.indices) {
            return matches[targetOccurrence]
        }
        if (preferredCharIndex != null && preferredCharIndex >= 0) {
            return matches.minBy { kotlin.math.abs(it.start - preferredCharIndex) }
        }
        return matches.first()
    }

    private fun isSentenceTerminator(c: Char): Boolean = c == '.' || c == '!' || c == '?' || c == '…'

    private fun isSentenceEndAt(text: String, idx: Int): Boolean {
        if (idx !in text.indices) return false
        val ch = text[idx]
        if (!isSentenceTerminator(ch)) return false
        if (ch == '.') {
            // Avoid splitting decimal numbers like "1.5" or URLs/abbreviations without trailing space.
            val prev = text.getOrNull(idx - 1)
            var nextIdx = idx + 1
            while (nextIdx < text.length && text[nextIdx] in CLOSING_SENTENCE_CHARS) nextIdx++
            val next = text.getOrNull(nextIdx)
            if (prev != null && prev.isDigit() && next != null && next.isDigit()) return false
            if (next != null && !next.isWhitespace()) return false
        }
        return true
    }

    private fun isParagraphGapBefore(text: String, idx: Int): Boolean {
        var i = idx - 1
        var newlines = 0
        while (i >= 0 && text[i].isWhitespace()) {
            if (text[i] == '\n') newlines++
            i--
        }
        return newlines >= 2
    }

    private fun isParagraphGapAfter(text: String, idx: Int): Boolean {
        var i = idx
        var newlines = 0
        while (i < text.length && text[i].isWhitespace()) {
            if (text[i] == '\n') newlines++
            i++
        }
        return newlines >= 2
    }

    private data class LineSpan(val start: Int, val end: Int, val rawText: String) {
        val trimmed: String get() = rawText.trim()
        val isBlank: Boolean get() = trimmed.isEmpty()
    }

    private fun splitLinesWithRanges(text: String): List<LineSpan> {
        val result = ArrayList<LineSpan>()
        var start = 0
        var i = 0
        while (i < text.length) {
            if (text[i] == '\n') {
                result += LineSpan(start, i, text.substring(start, i))
                start = i + 1
            }
            i++
        }
        if (start <= text.length) {
            result += LineSpan(start, text.length, text.substring(start))
        }
        return result
    }

    private fun estimateTypicalLineLength(lines: List<LineSpan>): Int {
        val nonBlank = lines.map { it.trimmed.length }.filter { it >= 20 }.sorted()
        if (nonBlank.isEmpty()) return 60
        // 75th percentile approximates normal full column line width better than median if short lines exist.
        return nonBlank[((nonBlank.size - 1) * 3) / 4].coerceAtLeast(32)
    }

    private fun isParagraphBoundaryBetween(
        fullText: String,
        prev: LineSpan,
        curr: LineSpan,
        typicalLineLength: Int,
    ): Boolean {
        if (prev.isBlank || curr.isBlank) return true
        val prevTrimmed = prev.trimmed
        val currTrimmed = curr.trimmed
        if (currTrimmed.startsWith("—") || currTrimmed.startsWith("•") ||
            currTrimmed.startsWith("- ") || currTrimmed.startsWith("* ") ||
            curr.rawText.startsWith("  ") || curr.rawText.startsWith("\t")
        ) {
            return true
        }
        // Check if previous line stopped clearly short of column width with sentence-ending punctuation.
        val prevLast = prevTrimmed.lastOrNull() ?: return false
        val endsSentence = isSentenceTerminator(prevLast) || prevLast in CLOSING_SENTENCE_CHARS &&
            prevTrimmed.dropLast(1).lastOrNull()?.let(::isSentenceTerminator) == true
        if (endsSentence && prevTrimmed.length < (typicalLineLength * 0.80f).toInt()) {
            return true
        }
        // Check multi-line blank separator encoded as \r\n\r\n where prev ended cleanly.
        val gapBetween = fullText.substring(prev.end, curr.start)
        return gapBetween.count { it == '\n' } >= 2
    }

    private val CLOSING_SENTENCE_CHARS = charArrayOf('"', '”', '\'', '’', ')', ']')
}
