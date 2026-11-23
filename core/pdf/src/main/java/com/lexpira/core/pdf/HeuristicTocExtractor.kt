package com.lexpira.core.pdf

import com.lexpira.core.document.TocEntry
import kotlinx.coroutines.yield

/**
 * Fallback Table of Contents extractor for PDFs that do not embed a `/Outlines` tree.
 *
 * Scans extracted page texts for numbered academic headings (`1. Introduction`, `2.1 Methods`,
 * `III. Related Work`, `Chapter 1 ...`, `Bölüm 1 ...`) and canonical standalone section titles
 * (`Abstract`, `References`, `Özet`, `Kaynakça`, etc.), assembling a clean nested hierarchy.
 */
object HeuristicTocExtractor {

    private val numberedHeadingRegex = Regex(
        """^(\d{1,2}(?:\.\d{1,2}){0,2})\.?\s+([A-ZÇĞİÖŞÜ][^\n]{2,88})$""",
    )
    private val chapterHeadingRegex = Regex(
        """^(?:Chapter|Section|Part|Appendix|Bölüm|Kısım|Ek)\s+([0-9A-Z]+)[.:—–-]?\s*(.*)$""",
        RegexOption.IGNORE_CASE,
    )
    private val romanHeadingRegex = Regex(
        """^([IVX]{1,5})\.\s+([A-ZÇĞİÖŞÜ][^\n]{2,80})$""",
    )

    private val standaloneHeadings = setOf(
        "abstract",
        "introduction",
        "background",
        "related work",
        "literature review",
        "preliminaries",
        "methodology",
        "methods",
        "materials and methods",
        "experimental setup",
        "experiments",
        "evaluation",
        "results",
        "discussion",
        "limitations",
        "conclusion",
        "conclusions",
        "future work",
        "acknowledgments",
        "acknowledgements",
        "references",
        "bibliography",
        "appendix",
        "table of contents",
        "contents",
        "özet",
        "giriş",
        "yöntem",
        "materyal ve yöntem",
        "bulgular",
        "tartışma",
        "sonuç",
        "sonuçlar",
        "teşekkür",
        "kaynakça",
        "ekler",
        "içindekiler",
    )

    private data class FlatHeading(
        val id: String,
        val title: String,
        val pageIndex: Int,
        val level: Int,
    )

    suspend fun extract(
        pageCount: Int,
        maxPagesToScan: Int = 80,
        pageTextProvider: suspend (pageIndex: Int) -> String?,
    ): List<TocEntry> {
        if (pageCount <= 0) return emptyList()
        val scanLimit = minOf(pageCount, maxPagesToScan)
        val flat = mutableListOf<FlatHeading>()
        val seenKeys = HashSet<String>()

        for (pageIndex in 0 until scanLimit) {
            yield()
            val text = pageTextProvider(pageIndex) ?: continue
            val lines = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
            for (rawLine in lines) {
                val line = rawLine.trim().replace(Regex("""\s+"""), " ")
                if (line.length < 3 || line.length > 96) continue
                // Reject lines ending like regular sentences or containing table-of-contents dot leaders
                if (line.endsWith('.') && !line.endsWith("...")) continue
                if (line.contains("....") || line.contains(". . .")) continue

                val detected = detectHeading(line) ?: continue
                val normalizedKey = "${detected.first.lowercase()}@$pageIndex"
                if (!seenKeys.add(normalizedKey)) continue
                flat += FlatHeading(
                    id = "heuristic-${flat.size}",
                    title = detected.first,
                    pageIndex = pageIndex,
                    level = detected.second,
                )
                if (flat.size >= 250) break
            }
            if (flat.size >= 250) break
        }

        return nestHeadings(flat)
    }

    private fun detectHeading(line: String): Pair<String, Int>? {
        val lower = line.lowercase()
        if (lower in standaloneHeadings) {
            return line to 0
        }

        chapterHeadingRegex.matchEntire(line)?.let { m ->
            val rest = m.groupValues[2].trim()
            if (rest.length <= 80 && !looksLikeBodySentence(rest)) {
                return line to 0
            }
        }

        numberedHeadingRegex.matchEntire(line)?.let { m ->
            val numberPart = m.groupValues[1]
            val titlePart = m.groupValues[2].trim()
            if (looksLikeBodySentence(titlePart)) return null
            // Reject dates/years like "2024 Something..." or measurements
            val firstSegment = numberPart.substringBefore('.').toIntOrNull() ?: return null
            if (firstSegment <= 0 || firstSegment > 40) return null
            val level = numberPart.count { it == '.' }.coerceAtMost(2)
            return "$numberPart $titlePart" to level
        }

        romanHeadingRegex.matchEntire(line)?.let { m ->
            val titlePart = m.groupValues[2].trim()
            if (!looksLikeBodySentence(titlePart)) {
                return "${m.groupValues[1]}. $titlePart" to 0
            }
        }

        return null
    }

    private fun looksLikeBodySentence(text: String): Boolean {
        if (text.isEmpty()) return false
        val wordCount = text.split(' ').count { it.isNotBlank() }
        if (wordCount > 12) return true
        if (text.contains(", ") && wordCount > 7) return true
        if (text.endsWith(',') || text.endsWith(';') || text.endsWith(':')) return true
        return false
    }

    private fun nestHeadings(flat: List<FlatHeading>): List<TocEntry> {
        if (flat.isEmpty()) return emptyList()
        data class MutableNode(
            val id: String,
            val title: String,
            val pageIndex: Int,
            val level: Int,
            val children: MutableList<MutableNode> = mutableListOf(),
        ) {
            fun freeze(): TocEntry = TocEntry(
                id = id,
                title = title,
                pageIndex = pageIndex,
                level = level,
                children = children.map { it.freeze() },
            )
        }

        val roots = mutableListOf<MutableNode>()
        val stack = ArrayDeque<MutableNode>()

        for (item in flat) {
            val node = MutableNode(item.id, item.title, item.pageIndex, item.level)
            while (stack.isNotEmpty() && stack.last().level >= node.level) {
                stack.removeLast()
            }
            if (stack.isEmpty()) {
                roots += node
            } else {
                stack.last().children += node
            }
            stack.addLast(node)
        }

        return roots.map { it.freeze() }
    }
}
