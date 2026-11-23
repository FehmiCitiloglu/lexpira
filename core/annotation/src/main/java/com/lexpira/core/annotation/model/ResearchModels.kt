package com.lexpira.core.annotation.model

import com.lexpira.core.document.DocumentId
import com.lexpira.core.document.bibliography.BibliographicMetadata

/**
 * Research workspace models: note types, tags, collections, relationships, source
 * references and search results. Notes themselves are [Annotation]s with
 * [AnnotationType.isNoteBearing]; these types organize and relate them.
 */

@JvmInline
value class TagId(val value: String)

@JvmInline
value class CollectionId(val value: String)

@JvmInline
value class CategoryId(val value: String)

/** Suggested note categories; user-editable at runtime (no schema change needed). */
enum class NoteType {
    INSIGHT,
    QUESTION,
    DEFINITION,
    EVIDENCE,
    COUNTER_ARGUMENT,
    SUMMARY,
    TO_REVIEW,
    GENERAL,
}

data class Tag(
    val id: TagId,
    /** Display name as typed by the user. */
    val name: String,
    /** Normalized key used for duplicate prevention (see TagNormalizer policy). */
    val normalizedName: String,
    val colorArgb: Long?,
    val createdAt: Long,
)

data class Collection(
    val id: CollectionId,
    val name: String,
    val description: String?,
    val createdAt: Long,
    /** Notes reference collections via relations — never copies of note data. */
)

/** User-editable note category (renameable without migrations). */
data class NoteCategory(
    val id: CategoryId,
    val name: String,
    val colorArgb: Long?,
    val sortOrder: Int,
)

/** What kind of object a relationship endpoint refers to. */
enum class RefType { ANNOTATION, INK_STROKE, DOCUMENT, LEARNING_NOTE }

enum class RelationType {
    COMMENTS_ON,
    EXPLAINS,
    SUPPORTS,
    CONTRADICTS,
    RELATED_TO,
    DERIVED_FROM,
    REFERENCES,
    ;

    /** Semantic relations may naturally form cycles without corrupting the graph. */
    val allowsCycles: Boolean
        get() = this == RELATED_TO || this == REFERENCES || this == SUPPORTS || this == CONTRADICTS
}

data class AnnotationRelation(
    val id: String,
    val fromType: RefType,
    val fromId: String,
    val relation: RelationType,
    val toType: RefType,
    val toId: String,
    val createdAt: Long,
)

/**
 * Immutable source reference retained by every anchored note. Bibliographic fields
 * come from PDF metadata when available and carry their uncertainty; nothing is
 * fabricated. [citationText] is user-editable.
 */
data class SourceReference(
    val documentId: DocumentId,
    val documentTitle: String,
    val originalFileName: String?,
    val pageIndex: Int,
    val quote: String,
    val documentRevision: Int,
    val anchorId: AnchorId?,
    val sourceAuthor: String?,
    val sourceMetadataUncertain: Boolean,
    val bibliography: BibliographicMetadata? = null,
    val tags: List<String> = emptyList(),
)

/** One search result row for the research search engine. */
data class SearchResult(
    val annotationId: AnnotationId,
    /** Null for standalone cross-document synthesis notes. */
    val documentId: DocumentId?,
    val documentTitle: String,
    val pageIndex: Int,
    val type: AnnotationType,
    val noteType: NoteType?,
    /** Match context with [matchRanges] highlighted. */
    val snippet: String,
    /** Character ranges of matched terms within [snippet]. */
    val matchRanges: List<IntRange>,
    val updatedAt: Long,
    val title: String? = null,
)

/** Filters combinable in research search / notebook browsing. */
data class ResearchFilter(
    val query: String = "",
    val documentId: DocumentId? = null,
    val types: Set<AnnotationType>? = null,
    val tagIds: Set<TagId>? = null,
    val collectionId: CollectionId? = null,
    val noteTypes: Set<NoteType>? = null,
    val createdAfter: Long? = null,
    val createdBefore: Long? = null,
)

enum class ResearchSortOrder {
    BY_DATE_DESC,
    BY_DATE_ASC,
    BY_PAGE,
    BY_DOCUMENT,
}