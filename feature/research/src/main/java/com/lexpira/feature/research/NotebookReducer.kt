package com.lexpira.feature.research

import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.model.AnnotationId
import com.lexpira.core.annotation.model.AnnotationPayload
import com.lexpira.core.annotation.model.AnnotationType
import com.lexpira.core.annotation.model.CollectionId
import com.lexpira.core.annotation.model.NoteType
import com.lexpira.core.annotation.model.ResearchFilter
import com.lexpira.core.annotation.model.ResearchSortOrder
import com.lexpira.core.annotation.model.SearchResult
import com.lexpira.core.annotation.model.Tag
import com.lexpira.core.annotation.model.TagId
import com.lexpira.core.document.DocumentId

/** How the notebook result list is organised. */
enum class NotebookGrouping {
    /** One section per document, sections ordered by document title. */
    BY_DOCUMENT,

    /** A single flat section in the chosen sort order. */
    FLAT,
}

/**
 * One row of the research notebook result list. Derived from either a browsed
 * [Annotation] or a [SearchResult]; the full note is loaded lazily for the detail
 * card.
 *
 * @property pageIndex 0-based page index; render with [displayPage].
 * @property snippet flat (newline-free) excerpt shown under the title.
 * @property matchRanges highlighted ranges within [snippet] (search results only).
 */
data class NotebookRow(
    val annotationId: AnnotationId,
    val documentId: DocumentId?,
    val documentTitle: String,
    val pageIndex: Int,
    val type: AnnotationType,
    val noteType: NoteType?,
    val title: String?,
    val snippet: String,
    val matchRanges: List<IntRange>,
    val tags: List<Tag>,
    val createdAt: Long,
    val updatedAt: Long,
    val isStandalone: Boolean = documentId == null || type == AnnotationType.SYNTHESIS_NOTE,
)

/** A titled run of rows in the result list; [title] is null for flat grouping. */
data class NotebookSection(
    val title: String?,
    val rows: List<NotebookRow>,
)

/**
 * Pure sort/filter/group reducer for the research notebook. The repository
 * (`ResearchNotebookRepository.query`) applies the same filter server-side; this
 * reducer re-applies it in-memory (for search results and for testability) and
 * owns the deterministic ordering rules. No Android or Compose types.
 */
object NotebookReducer {

    /** Maximum snippet length shown in a result row. */
    const val SNIPPET_MAX_LENGTH: Int = 160

    /** Builds a row from a browsed annotation. */
    fun toRow(annotation: Annotation, documentTitle: String, tags: List<Tag>): NotebookRow {
        val anchor = annotation.anchors.firstOrNull()
        val body = annotation.content.orEmpty()
        val quote = anchor?.selectedText.orEmpty()
        val rawSnippet = if (body.isNotBlank()) body else quote
        return NotebookRow(
            annotationId = annotation.id,
            documentId = annotation.documentId,
            documentTitle = documentTitle,
            pageIndex = anchor?.startPageIndex ?: 0,
            type = annotation.type,
            noteType = (annotation.payload as? AnnotationPayload.ResearchNote)?.noteType,
            title = annotation.title,
            snippet = rawSnippet.replace('\n', ' ').take(SNIPPET_MAX_LENGTH),
            matchRanges = emptyList(),
            tags = tags,
            createdAt = annotation.createdAt,
            updatedAt = annotation.updatedAt,
        )
    }

    /** Builds a row from a search hit; tags are resolved by the caller. */
    fun toRow(
        result: SearchResult,
        tags: List<Tag>,
        standaloneTitleFallback: String = "Synthesis notes",
    ): NotebookRow = NotebookRow(
        annotationId = result.annotationId,
        documentId = result.documentId,
        documentTitle = result.documentTitle.ifBlank { standaloneTitleFallback },
        pageIndex = result.pageIndex,
        type = result.type,
        noteType = result.noteType,
        title = result.title,
        snippet = result.snippet,
        matchRanges = result.matchRanges,
        tags = tags,
        createdAt = result.updatedAt,
        updatedAt = result.updatedAt,
        isStandalone = result.documentId == null || result.type == AnnotationType.SYNTHESIS_NOTE,
    )

    /**
     * In-memory equivalent of [ResearchFilter] for one annotation. [tagIds] and
     * [collectionIds] are the annotation's resolved memberships. Multi-valued
     * `types`/`tagIds`/`noteTypes` match with OR semantics (any selected value).
     * The free-text `query` is NOT applied here — full-text matching belongs to
     * `ResearchSearchEngine`.
     */
    fun matchesFilter(
        annotation: Annotation,
        filter: ResearchFilter,
        tagIds: Set<TagId> = emptySet(),
        collectionIds: Set<CollectionId> = emptySet(),
    ): Boolean {
        // Local copies: cross-module properties cannot be smart-cast.
        val filterDocument = filter.documentId
        val filterTypes = filter.types
        val filterNoteTypes = filter.noteTypes
        val filterTagIds = filter.tagIds
        val filterCollection = filter.collectionId
        val after = filter.createdAfter
        val before = filter.createdBefore

        if (filterDocument != null && filterDocument != annotation.documentId) return false
        if (filterTypes != null && annotation.type !in filterTypes) return false
        if (filterNoteTypes != null) {
            val noteType = (annotation.payload as? AnnotationPayload.ResearchNote)?.noteType
            if (noteType == null || noteType !in filterNoteTypes) return false
        }
        if (filterTagIds != null && tagIds.intersect(filterTagIds).isEmpty()) return false
        if (filterCollection != null && filterCollection !in collectionIds) return false
        if (after != null && annotation.createdAt < after) return false
        if (before != null && annotation.createdAt > before) return false
        return true
    }

    /**
     * Sorts rows deterministically. Every order breaks ties by `updatedAt` and
     * finally by annotation id so equal keys never reorder between refreshes.
     *
     * - BY_DATE_DESC: newest update first.
     * - BY_DATE_ASC: oldest update first.
     * - BY_PAGE: document title, then page (0-based index), newest update first.
     * - BY_DOCUMENT: document title, then newest update first.
     */
    fun sortRows(rows: List<NotebookRow>, sort: ResearchSortOrder): List<NotebookRow> {
        val byId = compareBy<NotebookRow> { it.annotationId.value }
        val comparator: Comparator<NotebookRow> = when (sort) {
            ResearchSortOrder.BY_DATE_DESC ->
                compareByDescending<NotebookRow> { it.updatedAt }.thenByDescending { it.createdAt }.then(byId)
            ResearchSortOrder.BY_DATE_ASC ->
                compareBy<NotebookRow> { it.updatedAt }.thenBy { it.createdAt }.then(byId)
            ResearchSortOrder.BY_PAGE ->
                compareBy<NotebookRow> { it.documentTitle.lowercase() }
                    .thenBy { it.pageIndex }
                    .thenByDescending { it.updatedAt }
                    .then(byId)
            ResearchSortOrder.BY_DOCUMENT ->
                compareBy<NotebookRow> { it.documentTitle.lowercase() }
                    .thenByDescending { it.updatedAt }
                    .then(byId)
        }
        return rows.sortedWith(comparator)
    }

    /**
     * Groups rows for display. Rows are grouped by document title (sections sorted
     * case-insensitively by title) or kept flat in their existing order.
     */
    fun groupRows(rows: List<NotebookRow>, grouping: NotebookGrouping): List<NotebookSection> = when (grouping) {
        NotebookGrouping.FLAT -> listOf(NotebookSection(title = null, rows = rows))
        NotebookGrouping.BY_DOCUMENT -> rows
            .groupBy { it.documentTitle }
            .entries
            .sortedWith(compareBy({ it.key.lowercase() }, { it.key }))
            .map { (title, sectionRows) -> NotebookSection(title = title, rows = sectionRows) }
    }

    /**
     * Unanswered research questions: rows whose note type is [NoteType.QUESTION]
     * (a question note is "unanswered" for as long as it exists in the notebook),
     * sorted by creation date ASCENDING — oldest question first — with the
     * annotation id as deterministic tiebreak.
     */
    fun unansweredQuestions(rows: List<NotebookRow>): List<NotebookRow> =
        rows.filter { it.noteType == NoteType.QUESTION }
            .sortedWith(compareBy({ it.createdAt }, { it.annotationId.value }))
}