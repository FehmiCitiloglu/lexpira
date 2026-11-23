package com.lexpira.core.annotation.graph

import com.lexpira.core.annotation.model.AnnotationRelation
import com.lexpira.core.annotation.model.RefType
import com.lexpira.core.annotation.model.RelationType

/** A candidate note or library document that `[[wiki-links]]` can autocomplete and link to. */
data class WikiLinkCandidate(
    val refType: RefType,
    val id: String,
    val title: String,
    val subtitle: String = "",
)

/** One resolved `[[target]]` reference inside a note's Markdown text. */
data class ResolvedWikiLink(
    val rawTarget: String,
    val refType: RefType,
    val targetId: String,
)

/** Active unclosed `[[query` span at the user's cursor in the note editor. */
data class WikiLinkAutocompleteMatch(
    /** Index of the opening `[[` in the text. */
    val startIndex: Int,
    /** Index of the cursor (end of the typed query). */
    val endIndex: Int,
    /** Typed text after `[[`. */
    val query: String,
)

/** Diff to synchronize outgoing [RelationType.REFERENCES] edges for a note. */
data class WikiLinkSyncDiff(
    val toAdd: List<Pair<RefType, String>>,
    val toRemoveRelationIds: List<String>,
)

/**
 * Pure-Kotlin wiki-link (`[[Title]]` / `[[Title|Alias]]`) parser, autocomplete detector,
 * target resolver, and outgoing `REFERENCES` relation synchronizer.
 */
object WikiLinkSync {

    private val FENCED_CODE_BLOCK = Regex("```[\\s\\S]*?```")
    private val INLINE_CODE = Regex("`[^`\\n]+`")
    private val WIKI_LINK_REGEX = Regex("\\[\\[([^\\[\\]\\n]+)]]")

    /**
     * Extracts unique wiki-link target names from [markdown], ignoring fenced code blocks
     * and inline code spans. Supports `[[Target]]` and `[[Target|Display Alias]]`.
     */
    fun extractTargets(markdown: String): List<String> {
        if (markdown.isBlank()) return emptyList()
        val stripped = markdown
            .replace(FENCED_CODE_BLOCK, "")
            .replace(INLINE_CODE, "")
        val seen = LinkedHashSet<String>()
        for (match in WIKI_LINK_REGEX.findAll(stripped)) {
            val raw = match.groupValues[1]
            val targetPart = raw.substringBefore('|').trim()
            if (targetPart.isNotEmpty()) {
                seen += targetPart
            }
        }
        return seen.toList()
    }

    /**
     * Detects if [cursorIndex] is inside an unclosed `[[query` token on the current line,
     * returning the span to replace when the user picks an autocomplete candidate.
     */
    fun activeAutocompleteQuery(text: String, cursorIndex: Int): WikiLinkAutocompleteMatch? {
        val safeCursor = cursorIndex.coerceIn(0, text.length)
        val lineStart = text.lastIndexOf('\n', startIndex = (safeCursor - 1).coerceAtLeast(0))
            .let { if (it < 0) 0 else it + 1 }
        val beforeCursor = text.substring(lineStart, safeCursor)
        val openPos = beforeCursor.lastIndexOf("[[")
        if (openPos < 0) return null
        val afterOpen = beforeCursor.substring(openPos + 2)
        if (afterOpen.contains("]]") || afterOpen.contains('[') || afterOpen.contains(']')) {
            return null
        }
        return WikiLinkAutocompleteMatch(
            startIndex = lineStart + openPos,
            endIndex = safeCursor,
            query = afterOpen.substringBefore('|'),
        )
    }

    /** Filters and ranks [candidates] for an autocomplete [query]. */
    fun filterCandidates(
        candidates: List<WikiLinkCandidate>,
        query: String,
        excludeAnnotationId: String? = null,
        limit: Int = 8,
    ): List<WikiLinkCandidate> {
        val q = query.trim().lowercase()
        return candidates
            .asSequence()
            .filter { !(it.refType == RefType.ANNOTATION && it.id == excludeAnnotationId) }
            .filter { it.title.isNotBlank() }
            .filter { q.isEmpty() || it.title.lowercase().contains(q) || it.subtitle.lowercase().contains(q) }
            .sortedWith(
                compareByDescending<WikiLinkCandidate> { q.isNotEmpty() && it.title.lowercase().startsWith(q) }
                    .thenBy { it.refType != RefType.ANNOTATION }
                    .thenBy { it.title.lowercase() }
                    .thenBy { it.id },
            )
            .take(limit)
            .toList()
    }

    /**
     * Resolves raw wiki-link target strings to matching [WikiLinkCandidate]s by exact ID
     * or case-insensitive trimmed title (preferring notes over documents on tie).
     */
    fun resolveTargets(
        rawTargets: List<String>,
        candidates: List<WikiLinkCandidate>,
        excludeAnnotationId: String? = null,
    ): List<ResolvedWikiLink> {
        val eligible = candidates.filter { !(it.refType == RefType.ANNOTATION && it.id == excludeAnnotationId) }
        val byId = eligible.associateBy { it.id }
        val byNormalizedTitle = eligible
            .sortedWith(compareBy({ it.refType != RefType.ANNOTATION }, { it.id }))
            .groupBy { normalizeTitle(it.title) }

        val resolved = LinkedHashMap<Pair<RefType, String>, ResolvedWikiLink>()
        for (raw in rawTargets) {
            val match = byId[raw] ?: byNormalizedTitle[normalizeTitle(raw)]?.firstOrNull()
            if (match != null) {
                resolved.putIfAbsent(
                    match.refType to match.id,
                    ResolvedWikiLink(raw, match.refType, match.id),
                )
            }
        }
        return resolved.values.toList()
    }

    /**
     * Computes exact additions and removals needed to keep outgoing [RelationType.REFERENCES]
     * links in sync with `[[wiki-links]]` in [sourceAnnotationId].
     *
     * Never touches incoming edges or non-REFERENCES relation types (`SUPPORTS`, `CONTRADICTS`, etc.).
     */
    fun computeSyncDiff(
        sourceAnnotationId: String,
        resolvedLinks: List<ResolvedWikiLink>,
        existingRelations: List<AnnotationRelation>,
    ): WikiLinkSyncDiff {
        val desiredEndpoints = resolvedLinks
            .map { it.refType to it.targetId }
            .filterNot { (type, id) -> type == RefType.ANNOTATION && id == sourceAnnotationId }
            .toSet()

        val existingOutgoingRefs = existingRelations.filter { rel ->
            rel.fromType == RefType.ANNOTATION &&
                rel.fromId == sourceAnnotationId &&
                rel.relation == RelationType.REFERENCES
        }
        val existingEndpoints = existingOutgoingRefs.map { it.toType to it.toId }.toSet()

        val toAdd = desiredEndpoints.filter { it !in existingEndpoints }
            .sortedWith(compareBy({ it.first.name }, { it.second }))
        val toRemove = existingOutgoingRefs
            .filter { (it.toType to it.toId) !in desiredEndpoints }
            .map { it.id }
            .sorted()

        return WikiLinkSyncDiff(toAdd = toAdd, toRemoveRelationIds = toRemove)
    }

    private fun normalizeTitle(value: String): String =
        value.trim().replace(Regex("\\s+"), " ").lowercase()
}
