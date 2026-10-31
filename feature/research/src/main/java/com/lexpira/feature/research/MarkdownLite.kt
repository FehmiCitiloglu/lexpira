package com.lexpira.feature.research

/**
 * SAFE markdown-lite: a deliberately tiny, line-based text convention for research
 * notes. It is NEVER parsed as HTML and never rendered in a WebView; it only
 * classifies each line so the preview can style it with plain Compose text.
 *
 * Recognised line markers (the marker must be followed by a space, or be the whole
 * line in the case of `>`):
 * - `# ` heading level 1
 * - `## ` heading level 2
 * - `- ` bullet list item
 * - `1. ` numbered list item (1–3 digits followed by a dot and whitespace)
 * - `> ` (or a bare `>`) block quote
 *
 * Anything else — including `###`, `#Heading` (no space), `1.item` (no space) and
 * any inline markup — is [LineKind.PLAIN] and is shown verbatim. Only the leading
 * marker is stripped for display; nothing else in the line is interpreted or
 * removed.
 */
enum class LineKind {
    HEADING_1,
    HEADING_2,
    BULLET,
    NUMBERED,
    QUOTE,
    PLAIN,
}

/**
 * One classified line of a markdown-lite note.
 *
 * @property kind how the line should be styled in the preview.
 * @property displayText the line with its leading marker stripped (identical to
 * [sourceText] for [LineKind.PLAIN]).
 * @property sourceText the original line exactly as typed.
 */
data class ClassifiedLine(
    val kind: LineKind,
    val displayText: String,
    val sourceText: String,
)

/** Line classifier for the markdown-lite convention. Pure Kotlin, no Android. */
object MarkdownLite {

    /** `1. ` … `999. ` at the start of a line. */
    private val NUMBERED_MARKER = Regex("^\\d{1,3}\\.\\s")

    /** Classifies a single line (without its line terminator). */
    fun classify(line: String): ClassifiedLine {
        val t = line.trimStart()
        val numberedMarker = NUMBERED_MARKER.find(t)?.value
        val kind: LineKind
        val display: String
        when {
            t.startsWith("## ") -> {
                kind = LineKind.HEADING_2
                display = t.substring(3).trimStart()
            }
            t.startsWith("# ") -> {
                kind = LineKind.HEADING_1
                display = t.substring(2).trimStart()
            }
            t.startsWith("- ") -> {
                kind = LineKind.BULLET
                display = t.substring(2).trimStart()
            }
            numberedMarker != null -> {
                kind = LineKind.NUMBERED
                display = t.substring(numberedMarker.length).trimStart()
            }
            t == ">" || t.startsWith("> ") -> {
                kind = LineKind.QUOTE
                display = t.substring(1).trimStart()
            }
            else -> {
                kind = LineKind.PLAIN
                display = line
            }
        }
        return ClassifiedLine(kind = kind, displayText = display, sourceText = line)
    }

    /**
     * Classifies every line of [text]. Line terminators (`\n`, `\r\n`, `\r`) are not
     * preserved; an empty note yields a single plain empty line.
     */
    fun classifyAll(text: String): List<ClassifiedLine> =
        text.split('\n').map { classify(it.trimEnd('\r')) }
}