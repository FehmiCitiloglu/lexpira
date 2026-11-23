package com.lexpira.core.annotation.model

import com.lexpira.core.document.DocumentId
import kotlinx.serialization.Serializable

/**
 * Unified annotation model (Phase 3). One stable domain vocabulary for every
 * annotation the product stores; type-specific payloads are versioned and typed,
 * never one unvalidated JSON blob.
 *
 * `INK` is a READ-ONLY projection of Phase 2 `ink_strokes` rows (source of truth for
 * editable ink lives in core:ink). The other types are persisted in the `annotations`
 * table. Future types (SHAPE, IMAGE, VOCABULARY_REFERENCE, AI_EXPLANATION) are
 * deliberately NOT implemented in Phase 3.
 */
@JvmInline
value class AnnotationId(val value: String)

enum class AnnotationType {
    INK,
    TEXT_HIGHLIGHT,
    TEXT_UNDERLINE,
    TEXT_STRIKETHROUGH,
    TEXT_COMMENT,
    PARAGRAPH_COMMENT,
    MARGIN_NOTE,
    RESEARCH_REFERENCE,
    SYNTHESIS_NOTE,
    ;

    /** Types that surface in the research notebook as research material. */
    val isNoteBearing: Boolean
        get() = this == TEXT_COMMENT || this == PARAGRAPH_COMMENT ||
            this == MARGIN_NOTE || this == RESEARCH_REFERENCE ||
            this == SYNTHESIS_NOTE

    /** Types rendered as text-mark overlays derived from anchor geometry. */
    val isTextMark: Boolean
        get() = this == TEXT_HIGHLIGHT || this == TEXT_UNDERLINE || this == TEXT_STRIKETHROUGH
}

/** Semantic highlight purposes. Users may rename/recolor the meanings at runtime. */
enum class HighlightSemantic(val defaultArgb: Long, val defaultLabel: String) {
    IMPORTANT(0xFFFFE066, "Important"),
    DEFINITION(0xFF66B2FF, "Definition"),
    EVIDENCE(0xFF7ED98C, "Evidence"),
    QUESTION(0xFFFF8FB3, "Question"),
    REVIEW(0xFFFFA45C, "Review"),
    CUSTOM(0xFFCCCCCC, "Custom"),
}

/**
 * Versioned type-specific payload. Kept small and validated on read; unknown fields
 * are ignored so older app versions can read newer rows and vice versa.
 */
@Serializable
sealed interface AnnotationPayload {
    val payloadVersion: Int

    @Serializable
    data class TextMark(
        val semantic: HighlightSemantic = HighlightSemantic.IMPORTANT,
        /** User-chosen color; null = follow semantic default. */
        val colorArgbOverride: Long? = null,
        override val payloadVersion: Int = 1,
    ) : AnnotationPayload

    @Serializable
    data class MarginNote(
        val collapsible: Boolean = true,
        val collapsedByDefault: Boolean = false,
        override val payloadVersion: Int = 1,
    ) : AnnotationPayload

    @Serializable
    data class ResearchNote(
        val noteType: NoteType = NoteType.GENERAL,
        /** Stable category id from the user-editable category table. */
        val categoryId: String? = null,
        val isAiGenerated: Boolean = false,
        val aiProvenance: String? = null,
        override val payloadVersion: Int = 1,
    ) : AnnotationPayload

    @Serializable
    data class None(override val payloadVersion: Int = 1) : AnnotationPayload
}

/**
 * One annotation. [anchors] is the ordered sequence of page-specific anchors for the
 * selection (a multi-page selection is several anchors under ONE semantic annotation).
 * The quote captured in the anchors is immutable unless the user deliberately
 * re-anchors; editing [content] never touches anchoring.
 */
data class Annotation(
    val id: AnnotationId,
    /** Nullable for standalone cross-document synthesis notes ([AnnotationType.SYNTHESIS_NOTE]). */
    val documentId: DocumentId?,
    val documentRevision: Int,
    val type: AnnotationType,
    val anchors: List<DocumentTextAnchor>,
    val authorLocalId: String,
    val colorArgb: Long,
    val opacity: Float,
    val title: String?,
    val content: String?,
    val payload: AnnotationPayload,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long?,
    val annotationVersion: Int = CURRENT_ANNOTATION_VERSION,
) {
    val isDeleted: Boolean get() = deletedAt != null
    val isStandaloneSynthesis: Boolean get() = documentId == null || type == AnnotationType.SYNTHESIS_NOTE

    companion object {
        const val CURRENT_ANNOTATION_VERSION = 1
    }
}