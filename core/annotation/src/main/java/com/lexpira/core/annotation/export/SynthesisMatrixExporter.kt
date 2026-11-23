package com.lexpira.core.annotation.export

import com.lexpira.core.annotation.model.SynthesisMatrixDetail
import com.lexpira.core.document.DocumentId

/**
 * Deterministic exporters for [SynthesisMatrixDetail] in three academic formats:
 * - GitHub-Flavored Markdown pipe table
 * - RFC-4180 CSV
 * - LaTeX `tabular` (`booktabs` style)
 */
object SynthesisMatrixExporter {

    /**
     * Exports [detail] as a clean Markdown pipe table. Paper rows are sorted deterministically
     * by display title (case-insensitive) then document ID.
     */
    fun toMarkdownTable(
        detail: SynthesisMatrixDetail,
        documentTitles: Map<String, String>,
        paperHeader: String = "Paper",
    ): String {
        val columns = detail.columns.sortedWith(compareBy({ it.sortOrder }, { it.id.value }))
        val rows = sortedDocumentIds(detail, documentTitles)
        val out = StringBuilder()
        out.appendLine("# ${detail.matrix.title}")
        detail.matrix.description?.takeIf { it.isNotBlank() }?.let { desc ->
            out.appendLine()
            out.appendLine(desc)
        }
        out.appendLine()
        val headers = listOf(paperHeader) + columns.map { it.title }
        out.appendLine(headers.joinToString(prefix = "| ", separator = " | ", postfix = " |") { escapeMarkdownCell(it) })
        out.appendLine(headers.joinToString(prefix = "| ", separator = " | ", postfix = " |") { "---" })
        for (docId in rows) {
            val paperTitle = documentTitles[docId.value] ?: docId.value
            val values = buildList {
                add(paperTitle)
                for (col in columns) {
                    add(detail.cellAt(docId, col.id)?.content.orEmpty())
                }
            }
            out.appendLine(values.joinToString(prefix = "| ", separator = " | ", postfix = " |") { escapeMarkdownCell(it) })
        }
        return out.toString()
    }

    /**
     * Exports [detail] as RFC-4180 CSV (`\r\n` line endings, double-quoted fields when containing
     * comma, quote, CR, or LF; embedded quotes doubled).
     */
    fun toCsv(
        detail: SynthesisMatrixDetail,
        documentTitles: Map<String, String>,
        paperHeader: String = "Paper",
    ): String {
        val columns = detail.columns.sortedWith(compareBy({ it.sortOrder }, { it.id.value }))
        val rows = sortedDocumentIds(detail, documentTitles)
        val out = StringBuilder()
        val headerFields = listOf(paperHeader) + columns.map { it.title }
        out.append(headerFields.joinToString(",") { escapeCsvField(it) }).append("\r\n")
        for (docId in rows) {
            val paperTitle = documentTitles[docId.value] ?: docId.value
            val fields = buildList {
                add(paperTitle)
                for (col in columns) {
                    add(detail.cellAt(docId, col.id)?.content.orEmpty())
                }
            }
            out.append(fields.joinToString(",") { escapeCsvField(it) }).append("\r\n")
        }
        return out.toString()
    }

    /**
     * Exports [detail] as a LaTeX `tabular` environment (`booktabs` rules, escaped special tokens).
     */
    fun toLatexTabular(
        detail: SynthesisMatrixDetail,
        documentTitles: Map<String, String>,
        paperHeader: String = "Paper",
    ): String {
        val columns = detail.columns.sortedWith(compareBy({ it.sortOrder }, { it.id.value }))
        val rows = sortedDocumentIds(detail, documentTitles)
        val colSpec = buildString {
            append("l")
            repeat(columns.size) { append("p{3.2cm}") }
        }
        val out = StringBuilder()
        out.appendLine("\\begin{table}[htbp]")
        out.appendLine("\\centering")
        out.appendLine("\\caption{${escapeLatex(detail.matrix.title)}}")
        out.appendLine("\\begin{tabular}{$colSpec}")
        out.appendLine("\\toprule")
        val headers = listOf(paperHeader) + columns.map { it.title }
        out.appendLine(headers.joinToString(" & ") { "\\textbf{${escapeLatex(it)}}" } + " \\\\")
        out.appendLine("\\midrule")
        for (docId in rows) {
            val paperTitle = documentTitles[docId.value] ?: docId.value
            val cells = buildList {
                add(paperTitle)
                for (col in columns) {
                    add(detail.cellAt(docId, col.id)?.content.orEmpty())
                }
            }
            out.appendLine(cells.joinToString(" & ") { escapeLatex(it) } + " \\\\")
        }
        out.appendLine("\\bottomrule")
        out.appendLine("\\end{tabular}")
        out.appendLine("\\end{table}")
        return out.toString()
    }

    private fun sortedDocumentIds(
        detail: SynthesisMatrixDetail,
        documentTitles: Map<String, String>,
    ): List<DocumentId> =
        detail.documentIds.sortedWith(
            compareBy(
                { (documentTitles[it.value] ?: it.value).lowercase() },
                { it.value },
            ),
        )

    internal fun escapeMarkdownCell(raw: String): String =
        raw.trim()
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .replace("|", "\\|")
            .replace("\n", "<br>")

    internal fun escapeCsvField(raw: String): String {
        val needsQuoting = raw.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        if (!needsQuoting) return raw
        return "\"" + raw.replace("\"", "\"\"") + "\""
    }

    internal fun escapeLatex(raw: String): String {
        val sb = StringBuilder(raw.length + 16)
        val normalized = raw.trim().replace("\r\n", "\n").replace("\r", "\n")
        for (ch in normalized) {
            when (ch) {
                '\\' -> sb.append("\\textbackslash{}")
                '&' -> sb.append("\\&")
                '%' -> sb.append("\\%")
                '$' -> sb.append("\\$")
                '#' -> sb.append("\\#")
                '_' -> sb.append("\\_")
                '{' -> sb.append("\\{")
                '}' -> sb.append("\\}")
                '~' -> sb.append("\\textasciitilde{}")
                '^' -> sb.append("\\textasciicircum{}")
                '\n' -> sb.append(" \\newline ")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }
}
