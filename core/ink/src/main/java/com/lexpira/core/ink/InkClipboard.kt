package com.lexpira.core.ink

import javax.inject.Inject
import javax.inject.Singleton

/**
 * In-memory clipboard for vector [InkStroke] lasso selections supporting Cut, Copy,
 * and cross-page (or cross-document) Paste in `PdfPageSpace`.
 *
 * Stored strokes keep their exact relative geometry and brush properties; pasting generates
 * fresh IDs, target page/document binding, and monotonic z-orders.
 */
@Singleton
class InkClipboard @Inject constructor() {

    data class Payload(
        val strokes: List<InkStroke>,
        val sourceDocumentId: String,
        val sourcePageIndex: Int,
        val selectionBounds: InkPageRect,
    ) {
        val count: Int get() = strokes.size
    }

    @Volatile
    private var payload: Payload? = null

    val hasContent: Boolean get() = payload != null

    val count: Int get() = payload?.count ?: 0

    fun currentPayload(): Payload? = payload

    /** Copies [strokes] into the clipboard. No-op if [strokes] is empty. */
    fun copy(strokes: List<InkStroke>): Boolean {
        if (strokes.isEmpty()) return false
        val unionBounds = strokes.map { it.bounds }.reduce { acc, r -> acc.union(r) }
        val first = strokes.first()
        payload = Payload(
            strokes = strokes.toList(),
            sourceDocumentId = first.documentId,
            sourcePageIndex = first.pageIndex,
            selectionBounds = unionBounds,
        )
        return true
    }

    /**
     * Copies [strokes] into the clipboard and returns an undoable [InkCommand.DeleteSelection]
     * command for removing the originals.
     */
    fun cut(strokes: List<InkStroke>): InkCommand.DeleteSelection? {
        if (!copy(strokes)) return null
        return InkCommand.DeleteSelection(strokes.toList())
    }

    /**
     * Produces newly instantiated strokes for [targetPageIndex] (in [targetDocumentId]),
     * ready to commit via [InkCommand.DuplicateSelection].
     *
     * - When [targetCenter] is provided, centers the pasted group on [targetCenter].
     * - Otherwise, pasting onto the same document+page nudges by [samePageOffsetPt] so the
     *   pasted copy is visibly separated; pasting onto a different page preserves the exact
     *   page-space coordinates.
     */
    fun paste(
        targetDocumentId: String,
        targetDocumentRevision: Int,
        targetPageIndex: Int,
        updatedAt: Long,
        nextZOrder: () -> Int,
        newId: () -> String,
        targetCenter: InkPagePoint? = null,
        samePageOffsetPt: Float = DEFAULT_SAME_PAGE_OFFSET_PT,
    ): List<InkStroke> {
        val current = payload ?: return emptyList()
        val srcCx = (current.selectionBounds.left + current.selectionBounds.right) * 0.5f
        val srcCy = (current.selectionBounds.top + current.selectionBounds.bottom) * 0.5f

        val (dx, dy) = when {
            targetCenter != null -> (targetCenter.x - srcCx) to (targetCenter.y - srcCy)
            current.sourceDocumentId == targetDocumentId && current.sourcePageIndex == targetPageIndex ->
                samePageOffsetPt to samePageOffsetPt
            else -> 0f to 0f
        }

        return current.strokes.map { src ->
            val shifted = if (dx != 0f || dy != 0f) {
                src.translated(dx, dy, updatedAt)
            } else {
                src.copy(updatedAt = updatedAt, inputBatchBlob = null)
            }
            shifted.copy(
                id = newId(),
                documentId = targetDocumentId,
                documentRevision = targetDocumentRevision,
                pageIndex = targetPageIndex,
                zOrder = nextZOrder(),
                createdAt = updatedAt,
                updatedAt = updatedAt,
                inputBatchBlob = null,
            )
        }
    }

    fun clear() {
        payload = null
    }

    companion object {
        const val DEFAULT_SAME_PAGE_OFFSET_PT: Float = 16f
    }
}
