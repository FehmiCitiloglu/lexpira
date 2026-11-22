package com.lexpira.core.annotation.repository.search

import com.lexpira.core.annotation.model.AnnotationId
import com.lexpira.core.annotation.model.AnnotationPayload
import com.lexpira.core.annotation.model.ResearchFilter
import com.lexpira.core.annotation.model.SearchResult
import com.lexpira.core.annotation.repository.AnnotationRepository
import com.lexpira.core.annotation.repository.ResearchSearchEngine
import com.lexpira.core.database.dao.AnnotationDao
import com.lexpira.core.database.dao.ResearchFtsDao
import com.lexpira.core.database.dao.TagDao

/**
 * Local full-text search over research material (note titles/bodies, comment text
 * lives in note bodies, quoted source text, tags, document titles) using SQLite FTS4
 * with a repository-maintained index. All work is suspend (never main-thread);
 * FTS matching is done in SQLite, filters are applied to a bounded candidate set.
 */
class FtsResearchSearchEngine(
    private val ftsDao: ResearchFtsDao,
    private val annotationDao: AnnotationDao,
    private val tagDao: TagDao,
    private val collectionDao: com.lexpira.core.database.dao.CollectionDao,
    private val mappers: com.lexpira.core.annotation.repository.impl.AnnotationMappers =
        com.lexpira.core.annotation.repository.impl.AnnotationMappers(),
) : ResearchSearchEngine {

    override suspend fun search(filter: ResearchFilter, limit: Int): List<SearchResult> {
        val matchQuery = QuerySanitizer.sanitize(filter.query)
        if (matchQuery.isEmpty()) return emptyList()

        val rows = ftsDao.matchRows(matchQuery, limit * 4)
        val results = ArrayList<SearchResult>(limit)
        for (row in rows) {
            val annotationRow = annotationDao.withAnchors(row.annotationId) ?: continue
            val annotation = mappers.toDomain(annotationRow)
            if (annotation.isDeleted) continue
            if (!annotation.type.isNoteBearing && annotation.type.isTextMark.not()) continue

            // Filters (bounded candidate scan; documented in docs/architecture).
            if (filter.documentId != null && annotation.documentId != filter.documentId) continue
            if (filter.types != null && annotation.type !in filter.types) continue
            if (filter.noteTypes != null) {
                val noteType = (annotation.payload as? AnnotationPayload.ResearchNote)?.noteType
                if (noteType == null || noteType !in filter.noteTypes) continue
            }
            if (filter.createdAfter != null && annotation.createdAt < filter.createdAfter) continue
            if (filter.createdBefore != null && annotation.createdAt > filter.createdBefore) continue
            if (filter.tagIds != null && filter.tagIds.isNotEmpty()) {
                val tagIds = tagDao.tagsFor(annotation.id.value).map { it.tagId }.toSet()
                if (filter.tagIds.none { it.value in tagIds }) continue
            }
            if (filter.collectionId != null) {
                val member = collectionDao.membershipsFor(annotation.id.value)
                    .any { it.collectionId == filter.collectionId.value }
                if (!member) continue
            }

            val snippetSource = listOf(
                row.title,
                row.body,
                row.quote,
                row.tags,
                row.documentTitle,
            ).firstOrNull { field ->
                QuerySanitizer.terms(filter.query).any { term ->
                    field.contains(term, ignoreCase = true)
                }
            } ?: row.body
            val (snippet, ranges) = buildSnippet(snippetSource, QuerySanitizer.terms(filter.query))

            results += SearchResult(
                annotationId = AnnotationId(row.annotationId),
                documentId = annotation.documentId,
                documentTitle = row.documentTitle,
                pageIndex = annotation.anchors.firstOrNull()?.startPageIndex ?: 0,
                type = annotation.type,
                noteType = (annotation.payload as? AnnotationPayload.ResearchNote)?.noteType,
                snippet = snippet,
                matchRanges = ranges,
                updatedAt = annotation.updatedAt,
                title = annotation.title,
            )
            if (results.size >= limit) break
        }
        return results
    }

    /**
     * Builds a ±60 char snippet around the FIRST term occurrence with match ranges
     * expressed as character offsets inside the snippet. Ellipses mark truncation.
     */
    internal fun buildSnippet(text: String, terms: List<String>): Pair<String, List<IntRange>> {
        if (text.isEmpty()) return "" to emptyList()
        val firstIndex = terms
            .mapNotNull { term -> text.indexOf(term, ignoreCase = true).takeIf { it >= 0 } }
            .minOrNull() ?: 0
        val start = (firstIndex - SNIPPET_RADIUS).coerceAtLeast(0)
        val end = (firstIndex + SNIPPET_RADIUS).coerceAtMost(text.length)
        val prefix = if (start > 0) "…" else ""
        val suffix = if (end < text.length) "…" else ""
        val core = text.substring(start, end)
        val snippet = prefix + core + suffix
        val ranges = terms.flatMap { term ->
            var index = core.indexOf(term, ignoreCase = true)
            val found = ArrayList<IntRange>()
            while (index >= 0 && found.size < 8) {
                found += (prefix.length + index) until (prefix.length + index + term.length)
                index = core.indexOf(term, ignoreCase = true, startIndex = index + term.length)
            }
            found
        }.sortedBy { it.first }
        return snippet to ranges
    }

    companion object {
        const val SNIPPET_RADIUS = 60
    }
}