package com.lexpira.core.annotation.anchor

import com.lexpira.core.annotation.model.AnchorId
import com.lexpira.core.annotation.model.DocumentTextAnchor
import com.lexpira.core.annotation.model.ExtractionMethod
import com.lexpira.core.annotation.model.PageGeometry
import com.lexpira.core.annotation.model.TextQuad
import com.lexpira.core.document.DocumentId

/**
 * One page segment of a user selection, exactly as captured at input time.
 * [startOffset]/[endOffset] index into [pageText] (THAT page's extracted text);
 * [quads] are PDF page points for the selected regions on that page (may be empty
 * when the engine reported no geometry).
 */
data class SelectedPageSegment(
    val pageIndex: Int,
    val pageText: String,
    val startOffset: Int,
    val endOffset: Int,
    val quads: List<TextQuad>,
    val prefixText: String,
    val suffixText: String,
)

/**
 * Builds [DocumentTextAnchor]s from engine selections. Pure and deterministic:
 * offsets, hashes, context windows and per-page geometry are assembled exactly as
 * documented in docs/architecture/document-anchors.md. Programmer errors (out-of-
 * range offsets, empty selection) throw [IllegalArgumentException] — they are never
 * silently repaired, because a silently wrong anchor means a silently wrong note.
 */
class AnchorBuilder(
    private val idFactory: () -> String,
    private val timeProvider: () -> Long,
) {

    fun build(
        documentId: DocumentId,
        documentRevision: Int,
        segments: List<SelectedPageSegment>,
        extractionMethod: ExtractionMethod,
    ): DocumentTextAnchor {
        require(segments.isNotEmpty()) { "An anchor needs at least one page segment" }
        val ordered = segments.sortedBy { it.pageIndex }
        ordered.forEach { segment ->
            require(segment.startOffset >= 0) { "startOffset must be >= 0" }
            require(segment.endOffset <= segment.pageText.length) { "endOffset out of range" }
            require(segment.endOffset >= segment.startOffset) { "endOffset before startOffset" }
            require(segment.endOffset > segment.startOffset) { "Empty selection segment" }
        }

        val selectedText = ordered.joinToString("\n") { segment ->
            segment.pageText.substring(segment.startOffset, segment.endOffset)
        }
        val first = ordered.first()
        val last = ordered.last()
        val now = timeProvider()

        return DocumentTextAnchor(
            id = AnchorId(idFactory()),
            documentId = documentId,
            documentRevision = documentRevision,
            startPageIndex = first.pageIndex,
            endPageIndex = last.pageIndex,
            selectedText = selectedText,
            exactTextHash = TextFingerprint.exactHash(selectedText),
            prefixText = first.prefixText.takeLast(DocumentTextAnchor.CONTEXT_CHARS),
            suffixText = last.suffixText.take(DocumentTextAnchor.CONTEXT_CHARS),
            startTextOffset = first.startOffset,
            endTextOffset = last.endOffset,
            pageGeometry = ordered.map { PageGeometry(it.pageIndex, it.quads) },
            extractionMethod = extractionMethod,
            extractionVersion = CURRENT_EXTRACTION_VERSION,
            anchorVersion = DocumentTextAnchor.CURRENT_ANCHOR_VERSION,
            createdAt = now,
            updatedAt = now,
        )
    }

    companion object {
        const val CURRENT_EXTRACTION_VERSION = 1
    }
}