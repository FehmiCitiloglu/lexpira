package com.lexpira.core.annotation.export

/**
 * Deterministic Markdown research export. Guarantees:
 *
 * - Byte-identical output for identical bundles (no "now" timestamps — only bundle
 *   fields; stable order: documents by title then id, notes by first-anchor page,
 *   creation time then id, tags/collections/relations sorted by id).
 * - LF line endings.
 * - Minimal escaping policy: user text has markdown-sensitive LEADING characters
 *   (`#`, `>`, `-`, `+`, `*`, digits before `.`, backticks) escaped with a backslash
 *   at line start only; everything else is emitted verbatim so notes stay readable.
 *   (Full markdown escaping would mangle academic text; this is a deliberate trade.)
 *
 * Intentionally omitted: PDF page images, ink strokes (they export via the PDF
 * exporter), and any file-system locations.
 */
object MarkdownExporter {

    fun export(bundle: ResearchExportBundle): String {
        val out = StringBuilder()
        out.appendLine("# Lexpira Research Export")

        out.appendLine()
        out.appendLine("## Summary")
        out.appendLine()
        out.appendLine("- Documents: ${bundle.documents.size}")
        out.appendLine("- Notes: ${bundle.annotations.count { !isDeleted(it) }}")
        out.appendLine("- Comment threads: ${bundle.threads.size}")
        out.appendLine("- Tags: ${bundle.tags.size}")
        out.appendLine("- Collections: ${bundle.collections.size}")

        val documents = bundle.documents.sortedWith(compareBy({ it.title }, { it.documentId }))
        val anchorsByAnnotation = bundle.anchors.groupBy { it.annotationId }

        for (document in documents) {
            out.appendLine()
            out.appendLine("## ${escapeLine(document.title)}")
            if (document.originalFileName != null) {
                out.appendLine()
                out.appendLine("File: ${escapeLine(document.originalFileName)}")
            }

            val notes = bundle.annotations
                .filter { it.documentId == document.documentId && !isDeleted(it) }
                .sortedWith(
                    compareBy(
                        { anchorsByAnnotation[it.annotationId]?.minOfOrNull { a -> a.startPageIndex } ?: Int.MAX_VALUE },
                        { it.createdAt },
                        { it.annotationId },
                    )
                )

            for (note in notes) {
                val anchor = anchorsByAnnotation[note.annotationId]?.minByOrNull { it.ordinal }
                out.appendLine()
                out.appendLine("### ${escapeLine(note.title ?: noteTypeName(note))}")
                out.appendLine()
                out.appendLine("- Type: ${noteTypeName(note)}")
                if (note.noteType != null) out.appendLine("- Category: ${note.noteType}")
                val tags = tagNamesFor(bundle, note.annotationId)
                if (tags.isNotEmpty()) out.appendLine("- Tags: ${tags.joinToString(" ") { "#$it" }}")
                val page = anchor?.startPageIndex?.plus(1)
                if (page != null) out.appendLine("- Source: [${document.title}, p. $page]")
                out.appendLine()
                if (anchor != null && anchor.selectedText.isNotBlank()) {
                    out.appendLine("> ${escapeLine(anchor.selectedText.replace("\n", " "))}")
                    out.appendLine()
                }
                note.content?.takeIf { it.isNotBlank() }?.let { body ->
                    out.appendLine(escapeMultiline(body))
                }

                val threads = bundle.threads
                    .filter { it.annotationId == note.annotationId }
                    .sortedBy { it.createdAt }
                for (thread in threads) {
                    val comments = bundle.comments
                        .filter { it.threadId == thread.threadId && it.status != "DELETED" }
                        .sortedWith(compareBy({ it.createdAt }, { it.commentId }))
                    for (comment in comments) {
                        val depth = depthOf(bundle, comment)
                        val indent = "  ".repeat(depth)
                        out.appendLine("$indent- ${escapeLine(comment.body)}")
                    }
                }
            }
        }

        // Cross-document organization sections (kept stable and flat).
        if (bundle.collections.isNotEmpty()) {
            out.appendLine()
            out.appendLine("## Collections")
            for (collection in bundle.collections.sortedBy { it.name }) {
                out.appendLine()
                out.appendLine("### ${escapeLine(collection.name)}")
                val memberIds = bundle.collectionItems
                    .filter { it.collectionId == collection.collectionId }
                    .map { it.annotationId }
                    .toSet()
                val members = bundle.annotations
                    .filter { it.annotationId in memberIds && !isDeleted(it) }
                    .sortedBy { it.annotationId }
                for (member in members) {
                    out.appendLine("- ${escapeLine(member.title ?: memberTypeName(member))}")
                }
            }
        }

        if (bundle.relations.isNotEmpty()) {
            out.appendLine()
            out.appendLine("## Relationships")
            for (relation in bundle.relations.sortedBy { it.relationId }) {
                out.appendLine("- ${relation.fromType}:${relation.fromId} --${relation.relation}--> ${relation.toType}:${relation.toId}")
            }
        }

        return out.toString()
    }

    // ---- helpers ---------------------------------------------------------------

    private fun isDeleted(annotation: BackupAnnotation): Boolean = annotation.deletedAt != null

    private fun noteTypeName(note: BackupAnnotation): String =
        note.noteType ?: note.type.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }

    private fun memberTypeName(note: BackupAnnotation): String = note.type

    private fun tagNamesFor(bundle: ResearchExportBundle, annotationId: String): List<String> {
        val tagIds = bundle.tagAssignments.filter { it.annotationId == annotationId }.map { it.tagId }.toSet()
        return bundle.tags.filter { it.tagId in tagIds }.map { it.name }.sorted()
    }

    private fun depthOf(bundle: ResearchExportBundle, comment: BackupComment): Int {
        val byId = bundle.comments.associateBy { it.commentId }
        var depth = 0
        var current = comment
        while (current.parentCommentId != null && depth < 16) {
            current = byId[current.parentCommentId] ?: break
            depth++
        }
        return depth
    }

    /**
     * Escapes markdown-sensitive characters at line start only (see class KDoc).
     * A blank line becomes a literal backslash-space so structure survives.
     */
    internal fun escapeLine(text: String): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return "\\ "
        val first = trimmed.first()
        val needsEscape = first in charArrayOf('#', '>', '-', '+', '*', '`', '_', '[', '!', '|') ||
            (first.isDigit() && trimmed.takeWhile { it.isDigit() || it == '.' }.endsWith('.'))
        return if (needsEscape) "\\" + trimmed else trimmed
    }

    internal fun escapeMultiline(text: String): String =
        text.split("\n").joinToString("\n") { escapeLine(it.ifBlank { " " }) }
}