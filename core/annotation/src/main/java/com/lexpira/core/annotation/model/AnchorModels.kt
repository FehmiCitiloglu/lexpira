package com.lexpira.core.annotation.model

import com.lexpira.core.document.DocumentId

/**
 * Semantic text anchoring (Phase 3 core). An anchor survives document reloads and
 * minor document revisions because it combines MULTIPLE independent signals:
 * revision fingerprint, character range, exact quote + hash, prefix/suffix context,
 * normalized fingerprint, and per-page quadrilateral geometry. Screen coordinates are
 * never part of an anchor.
 */

@JvmInline
@kotlinx.serialization.Serializable
value class AnchorId(val value: String)

/** How the anchor's text/geometry was extracted from the document. */
@kotlinx.serialization.Serializable
enum class ExtractionMethod {
    EMBEDDED_PDF_TEXT,
    OCR_TEXT,
    USER_SELECTED_REGION,
}

/** Text rectangle in PDF page points (origin top-left), one visual line region. */
@kotlinx.serialization.Serializable
data class TextQuad(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerY: Float get() = (top + bottom) / 2f
}

/** All quads belonging to one page of an anchor (a selection may span pages). */
@kotlinx.serialization.Serializable
data class PageGeometry(
    val pageIndex: Int,
    val quads: List<TextQuad>,
)

/**
 * One page-specific anchor under a semantic annotation. An ordered list of these
 * forms a cross-page selection; each entry carries its own geometry and offsets into
 * that page's extracted text.
 */
@kotlinx.serialization.Serializable
data class DocumentTextAnchor(
    val id: AnchorId,
    val documentId: DocumentId,
    val documentRevision: Int,
    val startPageIndex: Int,
    val endPageIndex: Int,
    val selectedText: String,
    val exactTextHash: String,
    val prefixText: String,
    val suffixText: String,
    val startTextOffset: Int,
    val endTextOffset: Int,
    val pageGeometry: List<PageGeometry>,
    val extractionMethod: ExtractionMethod,
    val extractionVersion: Int,
    val anchorVersion: Int = CURRENT_ANCHOR_VERSION,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
) {
    companion object {
        const val CURRENT_ANCHOR_VERSION = 1
        /** Context window captured on each side of the quote for disambiguation. */
        const val CONTEXT_CHARS = 64
    }
}

/** Deterministic resolution outcome. Nothing is silently reattached. */
enum class AnchorStatus {
    /** Stored range/geometry revalidated and the quote found exactly once. */
    RESOLVED_EXACT,

    /** Quote found (possibly repeatedly) and disambiguated with prefix/suffix/geometry. */
    RESOLVED_CONTEXTUAL,

    /** Text evidence missing; only stored geometry could be applied. */
    GEOMETRY_ONLY,

    /** Multiple equally-plausible matches; NOT auto-attached. */
    AMBIGUOUS,

    /** No usable match in the document anymore. */
    ORPHANED,
}

/**
 * Result of resolving one anchor against the live document. [resolvedGeometry] is the
 * fresh geometry the renderer should use (ordered per page), or null when unresolved.
 */
data class AnchorResolution(
    val anchorId: AnchorId,
    val status: AnchorStatus,
    val resolvedStartPageIndex: Int?,
    val resolvedEndPageIndex: Int?,
    val resolvedGeometry: List<PageGeometry>?,
    /** 0..1 evidence strength; informational, never the sole decision input. */
    val confidence: Float,
    /** Short machine-ish explanation for the repair UI (e.g. "quote occurs 3x"). */
    val evidenceNote: String?,
)

/**
 * A page's extracted text plus per-word/line geometry, supplied by the document
 * engine layer to the anchor machinery. [text] is the page text the offsets of
 * [DocumentTextAnchor.startTextOffset] refer to; [items] give geometry for runs of
 * that text (ordered, non-overlapping character ranges when char ranges are known).
 */
data class PageTextSnapshot(
    val pageIndex: Int,
    val text: String,
    val items: List<PageTextItem>,
)

data class PageTextItem(
    val text: String,
    /** Character range of [text] within the page text; -1 when unknown. */
    val charStart: Int,
    val charEnd: Int,
    val quads: List<TextQuad>,
)

/** Compact document fingerprint used to detect revisions. */
data class DocumentFingerprint(
    val pageCount: Int,
    val contentHash: String,
    val revision: Int,
)