package com.lexpira.feature.research

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lexpira.core.annotation.model.FigureExcerpt
import com.lexpira.core.designsystem.LocalAppStrings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

// ============================================================================
// Pure-Kotlin Rich Academic Markdown AST + Parser (zero HTML, zero WebView)
// ============================================================================

sealed interface InlineNode {
    data class Plain(val text: String) : InlineNode
    data class Bold(val children: List<InlineNode>) : InlineNode
    data class Italic(val children: List<InlineNode>) : InlineNode
    data class Strikethrough(val children: List<InlineNode>) : InlineNode
    data class InlineCode(val code: String) : InlineNode
    data class WikiLink(val target: String, val alias: String? = null) : InlineNode {
        val displayLabel: String get() = alias?.takeIf { it.isNotBlank() } ?: target
    }
    data class InlineMath(val latex: String) : InlineNode
}

sealed interface MarkdownBlock {
    data class Heading(val level: Int, val inlines: List<InlineNode>) : MarkdownBlock
    data class Paragraph(val inlines: List<InlineNode>) : MarkdownBlock
    data class BulletItem(val inlines: List<InlineNode>) : MarkdownBlock
    data class NumberedItem(val marker: String, val inlines: List<InlineNode>) : MarkdownBlock
    data class TaskItem(val checked: Boolean, val lineIndex: Int, val inlines: List<InlineNode>) : MarkdownBlock
    data class BlockQuote(val inlines: List<InlineNode>) : MarkdownBlock
    data class CodeBlock(val language: String?, val code: String) : MarkdownBlock
    data class Table(
        val headers: List<List<InlineNode>>,
        val rows: List<List<List<InlineNode>>>,
    ) : MarkdownBlock
    data class ExcerptImage(val caption: String, val excerptId: String) : MarkdownBlock
    data class MathBlock(val latex: String) : MarkdownBlock
    data object HorizontalRule : MarkdownBlock
}

/**
 * Pure-Kotlin parser for Tomevo's Rich Academic Markdown dialect:
 * H1–H3, bold, italic, strikethrough, inline & fenced code, interactive `- [ ]` / `- [x]` tasks,
 * pipe tables, `![caption](excerpt://<id>)` local figure embeds, `[[wiki-links]]`, and
 * offline `$...$` / `$$...$$` LaTeX math expressions.
 */
object RichAcademicMarkdownParser {

    private val NUMBERED_ITEM = Regex("^(\\d{1,3}\\.)\\s+(.*)$")
    private val TASK_ITEM = Regex("^[-*]\\s+\\[([ xX])]\\s*(.*)$")
    private val EXCERPT_IMAGE = Regex("^!\\[([^\\]]*)]\\(excerpt://([A-Za-z0-9_\\-]+)\\)$")
    private val TABLE_SEPARATOR = Regex("^\\|?(\\s*:?-{3,}:?\\s*\\|)+(\\s*:?-{3,}:?\\s*)?\\|?$")
    private val HORIZONTAL_RULE = Regex("^([-*_])(\\s*\\1){2,}$")

    fun parseBlocks(text: String): List<MarkdownBlock> {
        val rawLines = text.split('\n').map { it.trimEnd('\r') }
        val blocks = mutableListOf<MarkdownBlock>()
        var i = 0
        while (i < rawLines.size) {
            val line = rawLines[i]
            val trimmed = line.trim()
            if (trimmed.isEmpty()) {
                i++
                continue
            }

            // 1. Fenced code block ```lang ... ```
            if (trimmed.startsWith("```")) {
                val lang = trimmed.removePrefix("```").trim().takeIf { it.isNotEmpty() }
                val codeLines = mutableListOf<String>()
                i++
                while (i < rawLines.size && !rawLines[i].trim().startsWith("```")) {
                    codeLines += rawLines[i]
                    i++
                }
                if (i < rawLines.size) i++ // consume closing fence
                blocks += MarkdownBlock.CodeBlock(lang, codeLines.joinToString("\n"))
                continue
            }

            // 2. Display math block $$...$$ (single-line or multi-line)
            if (trimmed.startsWith("$$")) {
                if (trimmed.length >= 4 && trimmed.endsWith("$$")) {
                    val body = trimmed.removePrefix("$$").removeSuffix("$$").trim()
                    blocks += MarkdownBlock.MathBlock(body)
                    i++
                    continue
                }
                val mathLines = mutableListOf<String>()
                val firstRemainder = trimmed.removePrefix("$$").trim()
                if (firstRemainder.isNotEmpty()) mathLines += firstRemainder
                i++
                while (i < rawLines.size) {
                    val cur = rawLines[i].trim()
                    if (cur.endsWith("$$")) {
                        val before = cur.removeSuffix("$$").trim()
                        if (before.isNotEmpty()) mathLines += before
                        i++
                        break
                    }
                    mathLines += cur
                    i++
                }
                blocks += MarkdownBlock.MathBlock(mathLines.joinToString("\n").trim())
                continue
            }

            // 3. Local figure excerpt image ![caption](excerpt://<id>)
            EXCERPT_IMAGE.matchEntire(trimmed)?.let { match ->
                blocks += MarkdownBlock.ExcerptImage(
                    caption = match.groupValues[1].trim(),
                    excerptId = match.groupValues[2].trim(),
                )
                i++
                continue
            }

            // 4. Horizontal rule
            if (HORIZONTAL_RULE.matches(trimmed)) {
                blocks += MarkdownBlock.HorizontalRule
                i++
                continue
            }

            // 5. Headings H1–H3
            when {
                trimmed.startsWith("### ") -> {
                    blocks += MarkdownBlock.Heading(3, parseInlines(trimmed.substring(4).trim()))
                    i++
                    continue
                }
                trimmed.startsWith("## ") -> {
                    blocks += MarkdownBlock.Heading(2, parseInlines(trimmed.substring(3).trim()))
                    i++
                    continue
                }
                trimmed.startsWith("# ") -> {
                    blocks += MarkdownBlock.Heading(1, parseInlines(trimmed.substring(2).trim()))
                    i++
                    continue
                }
            }

            // 6. GFM Pipe table (header row + separator row + 0..N body rows)
            if (line.contains('|') && i + 1 < rawLines.size && TABLE_SEPARATOR.matches(rawLines[i + 1].trim())) {
                val headers = splitTableRow(line).map { parseInlines(it) }
                val rows = mutableListOf<List<List<InlineNode>>>()
                i += 2
                while (i < rawLines.size && rawLines[i].trim().isNotEmpty() && rawLines[i].contains('|')) {
                    val cells = splitTableRow(rawLines[i])
                    val padded = List(headers.size) { colIdx ->
                        parseInlines(cells.getOrElse(colIdx) { "" })
                    }
                    rows += padded
                    i++
                }
                blocks += MarkdownBlock.Table(headers = headers, rows = rows)
                continue
            }

            // 7. Interactive checklist item `- [ ] ` / `- [x] `
            TASK_ITEM.matchEntire(trimmed)?.let { match ->
                val checked = match.groupValues[1].equals("x", ignoreCase = true)
                val body = match.groupValues[2]
                blocks += MarkdownBlock.TaskItem(checked = checked, lineIndex = i, inlines = parseInlines(body))
                i++
                continue
            }

            // 8. Bullet list item `- ` or `* `
            if (trimmed.startsWith("- ") || trimmed.startsWith("* ")) {
                blocks += MarkdownBlock.BulletItem(parseInlines(trimmed.substring(2).trimStart()))
                i++
                continue
            }

            // 9. Numbered list item `1. `
            NUMBERED_ITEM.matchEntire(trimmed)?.let { match ->
                blocks += MarkdownBlock.NumberedItem(
                    marker = match.groupValues[1],
                    inlines = parseInlines(match.groupValues[2]),
                )
                i++
                continue
            }

            // 10. Block quote `> `
            if (trimmed == ">" || trimmed.startsWith("> ")) {
                blocks += MarkdownBlock.BlockQuote(parseInlines(trimmed.removePrefix(">").trimStart()))
                i++
                continue
            }

            // 11. Paragraph
            blocks += MarkdownBlock.Paragraph(parseInlines(line))
            i++
        }
        return blocks
    }

    /** Toggles a checklist item (`- [ ]` ↔ `- [x]`) at 0-based [lineIndex] cleanly. */
    fun toggleTaskAtLine(text: String, lineIndex: Int): String {
        val lines = text.split('\n').toMutableList()
        if (lineIndex !in lines.indices) return text
        val line = lines[lineIndex]
        val replaced = when {
            line.contains("- [ ]") -> line.replaceFirst("- [ ]", "- [x]")
            line.contains("- [x]") -> line.replaceFirst("- [x]", "- [ ]")
            line.contains("- [X]") -> line.replaceFirst("- [X]", "- [ ]")
            line.contains("* [ ]") -> line.replaceFirst("* [ ]", "* [x]")
            line.contains("* [x]") -> line.replaceFirst("* [x]", "* [ ]")
            line.contains("* [X]") -> line.replaceFirst("* [X]", "* [ ]")
            else -> line
        }
        lines[lineIndex] = replaced
        return lines.joinToString("\n")
    }

    fun parseInlines(input: String): List<InlineNode> {
        val out = mutableListOf<InlineNode>()
        val buf = StringBuilder()
        var i = 0

        fun flushPlain() {
            if (buf.isNotEmpty()) {
                out += InlineNode.Plain(buf.toString())
                buf.clear()
            }
        }

        while (i < input.length) {
            val ch = input[i]

            // Escaped dollar or markdown delimiter
            if (ch == '\\' && i + 1 < input.length && input[i + 1] in charArrayOf('$', '*', '_', '`', '~', '[', ']')) {
                buf.append(input[i + 1])
                i += 2
                continue
            }

            // Inline code `...`
            if (ch == '`') {
                val end = input.indexOf('`', i + 1)
                if (end > i + 1) {
                    flushPlain()
                    out += InlineNode.InlineCode(input.substring(i + 1, end))
                    i = end + 1
                    continue
                }
            }

            // Wiki-link [[Target]] or [[Target|Alias]]
            if (ch == '[' && i + 1 < input.length && input[i + 1] == '[') {
                val end = input.indexOf("]]", i + 2)
                if (end > i + 2) {
                    val raw = input.substring(i + 2, end)
                    if (!raw.contains('\n')) {
                        val target = raw.substringBefore('|').trim()
                        val alias = if ('|' in raw) raw.substringAfter('|').trim().takeIf { it.isNotEmpty() } else null
                        if (target.isNotEmpty()) {
                            flushPlain()
                            out += InlineNode.WikiLink(target, alias)
                            i = end + 2
                            continue
                        }
                    }
                }
            }

            // Inline math $...$ (single dollar, not followed by whitespace at open or preceded by whitespace at close)
            if (ch == '$' && (i + 1 >= input.length || input[i + 1] != '$')) {
                val end = findClosingInlineDollar(input, i + 1)
                if (end > i + 1) {
                    val expr = input.substring(i + 1, end)
                    if (expr.isNotBlank() && !expr.startsWith(" ") && !expr.endsWith(" ")) {
                        flushPlain()
                        out += InlineNode.InlineMath(expr)
                        i = end + 1
                        continue
                    }
                }
            }

            // Bold **...**
            if (ch == '*' && i + 1 < input.length && input[i + 1] == '*') {
                val end = input.indexOf("**", i + 2)
                if (end > i + 2) {
                    flushPlain()
                    out += InlineNode.Bold(parseInlines(input.substring(i + 2, end)))
                    i = end + 2
                    continue
                }
            }

            // Strikethrough ~~...~~
            if (ch == '~' && i + 1 < input.length && input[i + 1] == '~') {
                val end = input.indexOf("~~", i + 2)
                if (end > i + 2) {
                    flushPlain()
                    out += InlineNode.Strikethrough(parseInlines(input.substring(i + 2, end)))
                    i = end + 2
                    continue
                }
            }

            // Italic *...*
            if (ch == '*' && (i + 1 >= input.length || input[i + 1] != '*')) {
                val end = input.indexOf('*', i + 1)
                if (end > i + 1) {
                    flushPlain()
                    out += InlineNode.Italic(parseInlines(input.substring(i + 1, end)))
                    i = end + 1
                    continue
                }
            }

            buf.append(ch)
            i++
        }
        flushPlain()
        return out
    }

    private fun findClosingInlineDollar(input: String, fromIndex: Int): Int {
        var idx = fromIndex
        while (idx < input.length) {
            if (input[idx] == '\\') {
                idx += 2
                continue
            }
            if (input[idx] == '$') return idx
            idx++
        }
        return -1
    }

    private fun splitTableRow(line: String): List<String> {
        val trimmed = line.trim().removePrefix("|").removeSuffix("|")
        val cells = mutableListOf<String>()
        val cur = StringBuilder()
        var idx = 0
        while (idx < trimmed.length) {
            if (trimmed[idx] == '\\' && idx + 1 < trimmed.length && trimmed[idx + 1] == '|') {
                cur.append('|')
                idx += 2
            } else if (trimmed[idx] == '|') {
                cells += cur.toString().trim()
                cur.clear()
                idx++
            } else {
                cur.append(trimmed[idx])
                idx++
            }
        }
        cells += cur.toString().trim()
        return cells
    }
}

// ============================================================================
// Pure-Kotlin Offline LaTeX Math AST & Unicode/Compose Renderer (Zero WebView)
// ============================================================================

sealed interface MathNode {
    data class Row(val items: List<MathNode>) : MathNode
    data class Symbol(val text: String, val italic: Boolean = false) : MathNode
    data class Text(val text: String) : MathNode
    data class Fraction(val numerator: MathNode, val denominator: MathNode) : MathNode
    data class Sqrt(val radicand: MathNode, val degree: MathNode? = null) : MathNode
    data class Script(val base: MathNode, val sup: MathNode? = null, val sub: MathNode? = null) : MathNode
    data class Accent(val accentMark: String, val target: MathNode) : MathNode
    data class Matrix(val rows: List<List<MathNode>>, val leftDelim: String, val rightDelim: String) : MathNode
}

object OfflineLatexMathParser {

    private val SYMBOL_MAP: Map<String, String> = mapOf(
        // Lowercase Greek
        "alpha" to "α", "beta" to "β", "gamma" to "γ", "delta" to "δ",
        "epsilon" to "ϵ", "varepsilon" to "ε", "zeta" to "ζ", "eta" to "η",
        "theta" to "θ", "vartheta" to "ϑ", "iota" to "ι", "kappa" to "κ",
        "lambda" to "λ", "mu" to "μ", "nu" to "ν", "xi" to "ξ",
        "pi" to "π", "varpi" to "ϖ", "rho" to "ρ", "sigma" to "σ",
        "tau" to "τ", "upsilon" to "υ", "phi" to "ϕ", "varphi" to "φ",
        "chi" to "χ", "psi" to "ψ", "omega" to "ω",
        // Uppercase Greek
        "Gamma" to "Γ", "Delta" to "Δ", "Theta" to "Θ", "Lambda" to "Λ",
        "Xi" to "Ξ", "Pi" to "Π", "Sigma" to "Σ", "Upsilon" to "Υ",
        "Phi" to "Φ", "Psi" to "Ψ", "Omega" to "Ω",
        // Big operators & calculus
        "sum" to "∑", "prod" to "∏", "coprod" to "∐",
        "int" to "∫", "iint" to "∬", "iiint" to "∭", "oint" to "∮",
        "partial" to "∂", "nabla" to "∇", "infty" to "∞",
        "lim" to "lim", "log" to "log", "ln" to "ln", "exp" to "exp",
        "sin" to "sin", "cos" to "cos", "tan" to "tan", "arg" to "arg",
        "min" to "min", "max" to "max", "sup" to "sup", "inf" to "inf",
        "det" to "det", "Pr" to "Pr",
        // Binary operators
        "pm" to "±", "mp" to "∓", "times" to "×", "div" to "÷",
        "cdot" to "·", "cdots" to "⋯", "ldots" to "…", "dots" to "…",
        "circ" to "∘", "bullet" to "•", "oplus" to "⊕", "otimes" to "⊗",
        "star" to "⋆", "ast" to "∗",
        // Relations & logic
        "le" to "≤", "leq" to "≤", "ge" to "≥", "geq" to "≥",
        "ne" to "≠", "neq" to "≠", "approx" to "≈", "equiv" to "≡",
        "sim" to "∼", "simeq" to "≃", "cong" to "≅", "propto" to "∝",
        "ll" to "≪", "gg" to "≫", "perp" to "⊥", "parallel" to "∥",
        "in" to "∈", "notin" to "∉", "ni" to "∋",
        "subset" to "⊂", "subseteq" to "⊆", "supset" to "⊃", "supseteq" to "⊇",
        "cup" to "∪", "cap" to "∩", "setminus" to "∖", "emptyset" to "∅", "varnothing" to "∅",
        "forall" to "∀", "exists" to "∃", "nexists" to "∄",
        "neg" to "¬", "lnot" to "¬", "land" to "∧", "lor" to "∨",
        "top" to "⊤", "bot" to "⊥", "vdash" to "⊢", "models" to "⊨",
        "therefore" to "∴", "because" to "∵",
        // Arrows
        "to" to "→", "rightarrow" to "→", "leftarrow" to "←", "leftrightarrow" to "↔",
        "Rightarrow" to "⇒", "Leftarrow" to "⇐", "Leftrightarrow" to "⇔",
        "implies" to "⟹", "iff" to "⟺", "mapsto" to "↦",
        "uparrow" to "↑", "downarrow" to "↓",
        // Delimiters / spacing
        "langle" to "⟨", "rangle" to "⟩", "lceil" to "⌈", "rceil" to "⌉",
        "lfloor" to "⌊", "rfloor" to "⌋", "lvert" to "|", "rvert" to "|",
        "lVert" to "‖", "rVert" to "‖", "quad" to "  ", "qquad" to "    ",
        "," to " ", ";" to " ", ":" to " ", " " to " ",
        "{" to "{", "}" to "}", "%" to "%", "_" to "_", "&" to "&",
    )

    private val BLACKBOARD_MAP: Map<Char, String> = mapOf(
        'R' to "ℝ", 'N' to "ℕ", 'Z' to "ℤ", 'Q' to "ℚ",
        'C' to "ℂ", 'E' to "𝔼", 'P' to "ℙ", 'F' to "𝔽", 'H' to "ℍ",
    )

    fun parse(latex: String): MathNode = ParserState(latex).parseSequence(stopAt = null)

    /** Renders a [MathNode] into clean plain Unicode text (useful for summaries and inline fallback). */
    fun toPlainUnicode(node: MathNode): String = when (node) {
        is MathNode.Row -> node.items.joinToString("") { toPlainUnicode(it) }
        is MathNode.Symbol -> node.text
        is MathNode.Text -> node.text
        is MathNode.Fraction -> "(${toPlainUnicode(node.numerator)}) / (${toPlainUnicode(node.denominator)})"
        is MathNode.Sqrt -> {
            val deg = node.degree?.let { toPlainUnicode(it) }.orEmpty()
            "${deg}√(${toPlainUnicode(node.radicand)})"
        }
        is MathNode.Script -> buildString {
            append(toPlainUnicode(node.base))
            node.sub?.let { append("_").append(toPlainUnicode(it)) }
            node.sup?.let { append("^").append(toPlainUnicode(it)) }
        }
        is MathNode.Accent -> "${toPlainUnicode(node.target)}${node.accentMark}"
        is MathNode.Matrix -> buildString {
            append(node.leftDelim)
            append(
                node.rows.joinToString("; ") { r -> r.joinToString(", ") { toPlainUnicode(it) } },
            )
            append(node.rightDelim)
        }
    }

    /** Formats inline LaTeX into an [AnnotatedString] with crisp super/subscript baseline shifts. */
    fun toInlineAnnotatedString(latex: String): AnnotatedString = buildAnnotatedString {
        appendNode(parse(latex))
    }

    private fun AnnotatedString.Builder.appendNode(node: MathNode) {
        when (node) {
            is MathNode.Row -> node.items.forEach { appendNode(it) }
            is MathNode.Symbol -> {
                if (node.italic) {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(node.text) }
                } else {
                    append(node.text)
                }
            }
            is MathNode.Text -> append(node.text)
            is MathNode.Fraction -> {
                append("(")
                appendNode(node.numerator)
                append("⁄")
                appendNode(node.denominator)
                append(")")
            }
            is MathNode.Sqrt -> {
                node.degree?.let { deg ->
                    withStyle(SpanStyle(baselineShift = BaselineShift.Superscript, fontSize = 10.sp)) {
                        appendNode(deg)
                    }
                }
                append("√(")
                appendNode(node.radicand)
                append(")")
            }
            is MathNode.Script -> {
                appendNode(node.base)
                node.sub?.let { sub ->
                    withStyle(SpanStyle(baselineShift = BaselineShift.Subscript, fontSize = 11.sp)) {
                        appendNode(sub)
                    }
                }
                node.sup?.let { sup ->
                    withStyle(SpanStyle(baselineShift = BaselineShift.Superscript, fontSize = 11.sp)) {
                        appendNode(sup)
                    }
                }
            }
            is MathNode.Accent -> {
                appendNode(node.target)
                append(node.accentMark)
            }
            is MathNode.Matrix -> {
                append(node.leftDelim)
                node.rows.forEachIndexed { rIdx, r ->
                    if (rIdx > 0) append("; ")
                    r.forEachIndexed { cIdx, cell ->
                        if (cIdx > 0) append(", ")
                        appendNode(cell)
                    }
                }
                append(node.rightDelim)
            }
        }
    }

    private class ParserState(private val src: String) {
        private var pos = 0

        fun parseSequence(stopAt: Char?): MathNode {
            val items = mutableListOf<MathNode>()
            while (pos < src.length) {
                val ch = src[pos]
                if (stopAt != null && ch == stopAt) {
                    pos++
                    break
                }
                if (ch.isWhitespace()) {
                    pos++
                    continue
                }
                if (ch == '^' || ch == '_') {
                    val base = if (items.isNotEmpty()) items.removeAt(items.lastIndex) else MathNode.Symbol("")
                    var sup: MathNode? = null
                    var sub: MathNode? = null
                    if (base is MathNode.Script) {
                        sup = base.sup
                        sub = base.sub
                    }
                    val actualBase = if (base is MathNode.Script) base.base else base
                    while (pos < src.length && (src[pos] == '^' || src[pos] == '_')) {
                        val kind = src[pos++]
                        val arg = parseAtom()
                        if (kind == '^') sup = arg else sub = arg
                    }
                    items += MathNode.Script(actualBase, sup = sup, sub = sub)
                    continue
                }
                items += parseAtom()
            }
            return if (items.size == 1) items.first() else MathNode.Row(items)
        }

        private fun parseAtom(): MathNode {
            skipWhitespace()
            if (pos >= src.length) return MathNode.Symbol("")
            val ch = src[pos]
            return when {
                ch == '{' -> {
                    pos++
                    parseSequence(stopAt = '}')
                }
                ch == '\\' -> parseCommand()
                ch in 'a'..'z' || ch in 'A'..'Z' -> {
                    pos++
                    MathNode.Symbol(ch.toString(), italic = true)
                }
                ch == '-' -> {
                    pos++
                    MathNode.Symbol(" − ")
                }
                ch in charArrayOf('+', '=', '<', '>') -> {
                    pos++
                    MathNode.Symbol(" $ch ")
                }
                else -> {
                    pos++
                    MathNode.Symbol(ch.toString())
                }
            }
        }

        private fun parseCommand(): MathNode {
            pos++ // consume '\'
            if (pos >= src.length) return MathNode.Symbol("\\")
            val first = src[pos]
            if (!first.isLetter()) {
                pos++
                val single = first.toString()
                return MathNode.Symbol(SYMBOL_MAP[single] ?: single)
            }
            val start = pos
            while (pos < src.length && src[pos].isLetter()) pos++
            val cmd = src.substring(start, pos)
            return when (cmd) {
                "frac", "dfrac", "tfrac" -> {
                    val num = parseAtom()
                    val den = parseAtom()
                    MathNode.Fraction(num, den)
                }
                "sqrt" -> {
                    skipWhitespace()
                    val degree = if (pos < src.length && src[pos] == '[') {
                        pos++
                        parseSequence(stopAt = ']')
                    } else {
                        null
                    }
                    MathNode.Sqrt(radicand = parseAtom(), degree = degree)
                }
                "text", "mathrm", "operatorname", "mathbf", "mathit" -> {
                    MathNode.Text(extractRawBraceText())
                }
                "mathbb" -> {
                    val raw = extractRawBraceText()
                    val mapped = raw.map { BLACKBOARD_MAP[it] ?: it.toString() }.joinToString("")
                    MathNode.Symbol(mapped)
                }
                "bar", "overline" -> MathNode.Accent("\u0304", parseAtom())
                "hat", "widehat" -> MathNode.Accent("\u0302", parseAtom())
                "vec" -> MathNode.Accent("\u20D7", parseAtom())
                "tilde", "widetilde" -> MathNode.Accent("\u0303", parseAtom())
                "dot" -> MathNode.Accent("\u0307", parseAtom())
                "left", "right" -> {
                    skipWhitespace()
                    if (pos < src.length) {
                        val delim = src[pos++]
                        if (delim == '.') MathNode.Symbol("") else MathNode.Symbol(delim.toString())
                    } else {
                        MathNode.Symbol("")
                    }
                }
                "begin" -> parseEnvironment()
                else -> MathNode.Symbol(SYMBOL_MAP[cmd] ?: "\\$cmd")
            }
        }

        private fun parseEnvironment(): MathNode {
            val envName = extractRawBraceText()
            val endTag = "\\end{$envName}"
            val endIdx = src.indexOf(endTag, pos)
            val body = if (endIdx >= 0) {
                val slice = src.substring(pos, endIdx)
                pos = endIdx + endTag.length
                slice
            } else {
                val slice = src.substring(pos)
                pos = src.length
                slice
            }
            val (leftDelim, rightDelim) = when (envName) {
                "pmatrix" -> "(" to ")"
                "bmatrix" -> "[" to "]"
                "Bmatrix" -> "{" to "}"
                "vmatrix" -> "|" to "|"
                "Vmatrix" -> "‖" to "‖"
                "cases" -> "{" to ""
                else -> "" to ""
            }
            val rows = body.split("\\\\")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .map { rowStr ->
                    rowStr.split("&").map { cell -> parse(cell.trim()) }
                }
            return MathNode.Matrix(rows = rows, leftDelim = leftDelim, rightDelim = rightDelim)
        }

        private fun extractRawBraceText(): String {
            skipWhitespace()
            if (pos >= src.length) return ""
            if (src[pos] != '{') return src[pos++].toString()
            pos++ // '{'
            var depth = 1
            val sb = StringBuilder()
            while (pos < src.length && depth > 0) {
                val c = src[pos++]
                when {
                    c == '{' -> {
                        depth++
                        sb.append(c)
                    }
                    c == '}' -> {
                        depth--
                        if (depth > 0) sb.append(c)
                    }
                    else -> sb.append(c)
                }
            }
            return sb.toString()
        }

        private fun skipWhitespace() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }
    }
}

// ============================================================================
// Compose Rich Academic Markdown & Offline LaTeX Math Renderer
// ============================================================================

@Composable
fun RichAcademicMarkdownView(
    text: String,
    modifier: Modifier = Modifier,
    excerptsById: Map<String, FigureExcerpt> = emptyMap(),
    resolveExcerptFile: (FigureExcerpt) -> File? = { null },
    onToggleTask: ((lineIndex: Int) -> Unit)? = null,
    onWikiLinkClick: ((target: String) -> Unit)? = null,
    onExcerptClick: ((FigureExcerpt) -> Unit)? = null,
) {
    val blocks = remember(text) { RichAcademicMarkdownParser.parseBlocks(text) }
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        blocks.forEach { block ->
            when (block) {
                is MarkdownBlock.Heading -> {
                    val style = when (block.level) {
                        1 -> MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                        2 -> MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        else -> MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                    }
                    RichInlineText(
                        inlines = block.inlines,
                        style = style,
                        onWikiLinkClick = onWikiLinkClick,
                    )
                }
                is MarkdownBlock.Paragraph -> {
                    RichInlineText(
                        inlines = block.inlines,
                        style = MaterialTheme.typography.bodyMedium,
                        onWikiLinkClick = onWikiLinkClick,
                    )
                }
                is MarkdownBlock.BulletItem -> {
                    Row(verticalAlignment = Alignment.Top) {
                        Text("•  ", style = MaterialTheme.typography.bodyMedium)
                        RichInlineText(
                            inlines = block.inlines,
                            style = MaterialTheme.typography.bodyMedium,
                            onWikiLinkClick = onWikiLinkClick,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                is MarkdownBlock.NumberedItem -> {
                    Row(verticalAlignment = Alignment.Top) {
                        Text("${block.marker} ", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        RichInlineText(
                            inlines = block.inlines,
                            style = MaterialTheme.typography.bodyMedium,
                            onWikiLinkClick = onWikiLinkClick,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                is MarkdownBlock.TaskItem -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Checkbox(
                            checked = block.checked,
                            onCheckedChange = if (onToggleTask != null) {
                                { onToggleTask(block.lineIndex) }
                            } else {
                                null
                            },
                            modifier = Modifier.size(32.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        val taskStyle = if (block.checked) {
                            MaterialTheme.typography.bodyMedium.copy(
                                textDecoration = TextDecoration.LineThrough,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            MaterialTheme.typography.bodyMedium
                        }
                        RichInlineText(
                            inlines = block.inlines,
                            style = taskStyle,
                            onWikiLinkClick = onWikiLinkClick,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                is MarkdownBlock.BlockQuote -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .fillMaxHeight()
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)),
                        )
                        Spacer(Modifier.width(8.dp))
                        RichInlineText(
                            inlines = block.inlines,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontStyle = FontStyle.Italic,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                            onWikiLinkClick = onWikiLinkClick,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                is MarkdownBlock.CodeBlock -> {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            block.language?.let { lang ->
                                Text(
                                    text = lang,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Spacer(Modifier.height(4.dp))
                            }
                            Text(
                                text = block.code,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                            )
                        }
                    }
                }
                is MarkdownBlock.Table -> {
                    MarkdownTableBlock(
                        table = block,
                        onWikiLinkClick = onWikiLinkClick,
                    )
                }
                is MarkdownBlock.MathBlock -> {
                    DisplayMathBlockView(latex = block.latex)
                }
                is MarkdownBlock.ExcerptImage -> {
                    ExcerptImageCard(
                        caption = block.caption,
                        excerptId = block.excerptId,
                        excerpt = excerptsById[block.excerptId],
                        resolveExcerptFile = resolveExcerptFile,
                        onClick = onExcerptClick,
                    )
                }
                MarkdownBlock.HorizontalRule -> HorizontalDivider()
            }
        }
    }
}

@Suppress("DEPRECATION")
@Composable
private fun RichInlineText(
    inlines: List<InlineNode>,
    style: TextStyle,
    onWikiLinkClick: ((String) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val codeBg = MaterialTheme.colorScheme.surfaceContainerHighest
    val mathColor = MaterialTheme.colorScheme.tertiary
    val textColor = if (style.color == Color.Unspecified) MaterialTheme.colorScheme.onSurface else style.color

    val annotated = remember(inlines, primaryColor, codeBg, mathColor) {
        buildAnnotatedString {
            appendInlineNodes(inlines, primaryColor, codeBg, mathColor)
        }
    }
    val hasLinks = remember(annotated) {
        annotated.getStringAnnotations(tag = WIKI_LINK_TAG, start = 0, end = annotated.length).isNotEmpty()
    }
    if (hasLinks && onWikiLinkClick != null) {
        ClickableText(
            text = annotated,
            style = style.copy(color = textColor),
            modifier = modifier,
            onClick = { offset ->
                annotated.getStringAnnotations(tag = WIKI_LINK_TAG, start = offset, end = offset)
                    .firstOrNull()?.let { onWikiLinkClick(it.item) }
            },
        )
    } else {
        Text(
            text = annotated,
            style = style.copy(color = textColor),
            modifier = modifier,
        )
    }
}

private fun AnnotatedString.Builder.appendInlineNodes(
    nodes: List<InlineNode>,
    linkColor: Color,
    codeBg: Color,
    mathColor: Color,
) {
    for (node in nodes) {
        when (node) {
            is InlineNode.Plain -> append(node.text)
            is InlineNode.Bold -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                appendInlineNodes(node.children, linkColor, codeBg, mathColor)
            }
            is InlineNode.Italic -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                appendInlineNodes(node.children, linkColor, codeBg, mathColor)
            }
            is InlineNode.Strikethrough -> withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) {
                appendInlineNodes(node.children, linkColor, codeBg, mathColor)
            }
            is InlineNode.InlineCode -> withStyle(
                SpanStyle(
                    fontFamily = FontFamily.Monospace,
                    background = codeBg,
                ),
            ) {
                append(" ${node.code} ")
            }
            is InlineNode.WikiLink -> {
                pushStringAnnotation(tag = WIKI_LINK_TAG, annotation = node.target)
                withStyle(
                    SpanStyle(
                        color = linkColor,
                        fontWeight = FontWeight.Medium,
                        textDecoration = TextDecoration.Underline,
                    ),
                ) {
                    append(node.displayLabel)
                }
                pop()
            }
            is InlineNode.InlineMath -> {
                val formatted = OfflineLatexMathParser.toInlineAnnotatedString(node.latex)
                withStyle(
                    SpanStyle(
                        color = mathColor,
                        fontFamily = FontFamily.Serif,
                    ),
                ) {
                    append(formatted)
                }
            }
        }
    }
}

@Composable
private fun MarkdownTableBlock(
    table: MarkdownBlock.Table,
    onWikiLinkClick: ((String) -> Unit)?,
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(vertical = 6.dp),
            ) {
                table.headers.forEach { header ->
                    Box(
                        modifier = Modifier
                            .width(132.dp)
                            .padding(horizontal = 8.dp),
                    ) {
                        RichInlineText(
                            inlines = header,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            onWikiLinkClick = onWikiLinkClick,
                        )
                    }
                }
            }
            table.rows.forEach { row ->
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                Row(modifier = Modifier.padding(vertical = 6.dp)) {
                    row.forEach { cell ->
                        Box(
                            modifier = Modifier
                                .width(132.dp)
                                .padding(horizontal = 8.dp),
                        ) {
                            RichInlineText(
                                inlines = cell,
                                style = MaterialTheme.typography.bodySmall,
                                onWikiLinkClick = onWikiLinkClick,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DisplayMathBlockView(latex: String) {
    val ast = remember(latex) { OfflineLatexMathParser.parse(latex) }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            MathNodeCompose(node = ast, fontSizeSp = 17f)
        }
    }
}

@Composable
private fun MathNodeCompose(node: MathNode, fontSizeSp: Float) {
    val baseStyle = MaterialTheme.typography.bodyLarge.copy(
        fontFamily = FontFamily.Serif,
        fontSize = fontSizeSp.sp,
        color = MaterialTheme.colorScheme.onSurface,
    )
    when (node) {
        is MathNode.Row -> Row(verticalAlignment = Alignment.CenterVertically) {
            node.items.forEach { child -> MathNodeCompose(child, fontSizeSp) }
        }
        is MathNode.Symbol -> Text(
            text = node.text,
            style = baseStyle.copy(fontStyle = if (node.italic) FontStyle.Italic else FontStyle.Normal),
        )
        is MathNode.Text -> Text(
            text = node.text,
            style = baseStyle.copy(fontFamily = FontFamily.SansSerif),
        )
        is MathNode.Fraction -> Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .width(IntrinsicSize.Max)
                .padding(horizontal = 4.dp),
        ) {
            MathNodeCompose(node.numerator, (fontSizeSp * 0.85f).coerceAtLeast(11f))
            HorizontalDivider(
                thickness = 1.2.dp,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp),
            )
            MathNodeCompose(node.denominator, (fontSizeSp * 0.85f).coerceAtLeast(11f))
        }
        is MathNode.Sqrt -> Row(verticalAlignment = Alignment.CenterVertically) {
            node.degree?.let { deg ->
                Box(modifier = Modifier.padding(bottom = 8.dp)) {
                    MathNodeCompose(deg, (fontSizeSp * 0.65f).coerceAtLeast(10f))
                }
            }
            Text("√", style = baseStyle.copy(fontSize = (fontSizeSp * 1.15f).sp))
            Column(modifier = Modifier.width(IntrinsicSize.Max)) {
                HorizontalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth(),
                )
                Box(modifier = Modifier.padding(horizontal = 3.dp, vertical = 1.dp)) {
                    MathNodeCompose(node.radicand, fontSizeSp)
                }
            }
        }
        is MathNode.Script -> Row(verticalAlignment = Alignment.CenterVertically) {
            MathNodeCompose(node.base, fontSizeSp)
            Column(
                verticalArrangement = Arrangement.spacedBy(0.dp),
                horizontalAlignment = Alignment.Start,
            ) {
                node.sup?.let { sup ->
                    MathNodeCompose(sup, (fontSizeSp * 0.68f).coerceAtLeast(10f))
                }
                node.sub?.let { sub ->
                    MathNodeCompose(sub, (fontSizeSp * 0.68f).coerceAtLeast(10f))
                }
            }
        }
        is MathNode.Accent -> Text(
            text = OfflineLatexMathParser.toPlainUnicode(node),
            style = baseStyle,
        )
        is MathNode.Matrix -> Row(verticalAlignment = Alignment.CenterVertically) {
            if (node.leftDelim.isNotEmpty()) {
                Text(node.leftDelim, style = baseStyle.copy(fontSize = (fontSizeSp * 1.6f).sp))
            }
            Column(
                modifier = Modifier.padding(horizontal = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                node.rows.forEach { r ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        r.forEach { cell ->
                            MathNodeCompose(cell, (fontSizeSp * 0.9f).coerceAtLeast(11f))
                        }
                    }
                }
            }
            if (node.rightDelim.isNotEmpty()) {
                Text(node.rightDelim, style = baseStyle.copy(fontSize = (fontSizeSp * 1.6f).sp))
            }
        }
    }
}

@Composable
private fun ExcerptImageCard(
    caption: String,
    excerptId: String,
    excerpt: FigureExcerpt?,
    resolveExcerptFile: (FigureExcerpt) -> File?,
    onClick: ((FigureExcerpt) -> Unit)?,
) {
    val strings = LocalAppStrings.current
    val w2 = strings.research.workspace2
    var imageBitmap by remember(excerptId, excerpt) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(excerpt) {
        imageBitmap = if (excerpt != null) {
            withContext(Dispatchers.IO) {
                val file = resolveExcerptFile(excerpt)
                if (file != null && file.isFile) {
                    BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap()
                } else {
                    null
                }
            }
        } else {
            null
        }
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = excerpt != null && onClick != null) {
                if (excerpt != null && onClick != null) onClick(excerpt)
            },
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val bmp = imageBitmap
            if (bmp != null) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color.White,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Image(
                        bitmap = bmp,
                        contentDescription = caption.ifBlank { excerpt?.caption ?: excerptId },
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .padding(4.dp),
                    )
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(vertical = 8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.BrokenImage,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = w2.figureMissingFile,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = caption.ifBlank { excerpt?.caption ?: excerptId },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (excerpt != null) {
                        Text(
                            text = w2.figureSourceLabel(excerpt.documentTitleSnapshot, excerpt.pageIndex + 1),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                if (excerpt?.documentId != null && onClick != null) {
                    Icon(
                        imageVector = Icons.Default.OpenInNew,
                        contentDescription = strings.research.navigateToSource,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

private const val WIKI_LINK_TAG = "WIKI_LINK"
