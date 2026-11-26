package com.lexpira.core.pdf

import android.util.LruCache
import com.lexpira.core.document.PageRect
import com.lexpira.core.document.PageTextBlock
import com.lexpira.core.document.WordHit
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/**
 * Revision-scoped, bounded in-memory caches separating distinct PDF access layers:
 * 1. Page text (`pageTextCache`, bounded by character weight ~2 MiB across 32 pages max)
 * 2. Page text geometry blocks (`pageTextBlocksCache`, bounded to 16 pages)
 * 3. Hover word hit-test geometry (`hoverWordCache`, 2 pt quantized grid, max 256 entries)
 * 4. Annotation overlay layout snapshots (`annotationOverlayCache`, max 32 pages)
 *
 * Every entry is namespaced by `(documentId, revisionKey)` and actively invalidated whenever
 * [onRevisionChanged] or [evictDocument] runs so obsolete document revisions are never retained.
 */
@Singleton
class RevisionScopedPdfCaches @Inject constructor() {

    data class CacheStats(
        val textHits: Long,
        val textMisses: Long,
        val blocksHits: Long,
        val blocksMisses: Long,
        val hoverHits: Long,
        val hoverMisses: Long,
        val overlayHits: Long,
        val overlayMisses: Long,
        val trackedDocuments: Int,
        val textEntries: Int,
        val blockEntries: Int,
        val hoverEntries: Int,
        val overlayEntries: Int,
    )

    private data class CachedHoverResult(val hit: WordHit?)

    private val activeRevisionByDoc = ConcurrentHashMap<String, String>()

    private val pageTextCache = object : LruCache<String, String>(MAX_TEXT_CACHE_CHARS) {
        override fun sizeOf(key: String, value: String): Int = value.length.coerceAtLeast(1)
    }

    private val pageTextBlocksCache = object : LruCache<String, List<PageTextBlock>>(MAX_BLOCK_PAGES) {
        override fun sizeOf(key: String, value: List<PageTextBlock>): Int = 1
    }

    private val hoverWordCache = object : LruCache<String, CachedHoverResult>(MAX_HOVER_ENTRIES) {
        override fun sizeOf(key: String, value: CachedHoverResult): Int = 1
    }

    private val annotationOverlayCache = object : LruCache<String, List<PageRect>>(MAX_OVERLAY_PAGES) {
        override fun sizeOf(key: String, value: List<PageRect>): Int = 1
    }

    @Volatile private var textHits = 0L
    @Volatile private var textMisses = 0L
    @Volatile private var blocksHits = 0L
    @Volatile private var blocksMisses = 0L
    @Volatile private var hoverHits = 0L
    @Volatile private var hoverMisses = 0L
    @Volatile private var overlayHits = 0L
    @Volatile private var overlayMisses = 0L

    /**
     * Records the active revision key (revision ID or content hash) for [documentId].
     * If a different revision was previously cached for [documentId], all obsolete entries
     * across every cache layer are evicted immediately.
     */
    fun onRevisionChanged(documentId: String, revisionKey: String) {
        val normalized = normalizeRevision(revisionKey)
        val previous = activeRevisionByDoc.put(documentId, normalized)
        if (previous != null && previous != normalized) {
            evictMatchingPrefix("$documentId:$previous:")
        }
    }

    /** Removes every cached layer entry for [documentId] across all revisions. */
    fun evictDocument(documentId: String) {
        activeRevisionByDoc.remove(documentId)
        evictMatchingPrefix("$documentId:")
    }

    /** Clears all memory caches (e.g., on low-memory trim). */
    fun clearAll() {
        activeRevisionByDoc.clear()
        pageTextCache.evictAll()
        pageTextBlocksCache.evictAll()
        hoverWordCache.evictAll()
        annotationOverlayCache.evictAll()
    }

    fun getPageText(documentId: String, revisionKey: String, pageIndex: Int): String? {
        val key = pageKey(documentId, revisionKey, pageIndex)
        val value = pageTextCache.get(key)
        if (value != null) textHits++ else textMisses++
        return value
    }

    fun putPageText(documentId: String, revisionKey: String, pageIndex: Int, text: String) {
        if (text.length > MAX_SINGLE_PAGE_TEXT_CHARS) return
        ensureCurrentRevision(documentId, revisionKey)
        pageTextCache.put(pageKey(documentId, revisionKey, pageIndex), text)
    }

    fun getPageTextBlocks(documentId: String, revisionKey: String, pageIndex: Int): List<PageTextBlock>? {
        val key = pageKey(documentId, revisionKey, pageIndex)
        val value = pageTextBlocksCache.get(key)
        if (value != null) blocksHits++ else blocksMisses++
        return value
    }

    fun putPageTextBlocks(
        documentId: String,
        revisionKey: String,
        pageIndex: Int,
        blocks: List<PageTextBlock>,
    ) {
        ensureCurrentRevision(documentId, revisionKey)
        pageTextBlocksCache.put(pageKey(documentId, revisionKey, pageIndex), blocks)
    }

    /**
     * Looks up a previously resolved hover word result on a 2 pt quantized grid.
     * Returns `Pair(foundInCache, wordHit)` so negative misses are cached too without repeated IPC.
     */
    fun getHoverWord(
        documentId: String,
        revisionKey: String,
        pageIndex: Int,
        pageX: Float,
        pageY: Float,
    ): Pair<Boolean, WordHit?> {
        val key = hoverKey(documentId, revisionKey, pageIndex, pageX, pageY)
        val entry = hoverWordCache.get(key)
        return if (entry != null) {
            hoverHits++
            true to entry.hit
        } else {
            hoverMisses++
            false to null
        }
    }

    fun putHoverWord(
        documentId: String,
        revisionKey: String,
        pageIndex: Int,
        pageX: Float,
        pageY: Float,
        hit: WordHit?,
    ) {
        ensureCurrentRevision(documentId, revisionKey)
        hoverWordCache.put(hoverKey(documentId, revisionKey, pageIndex, pageX, pageY), CachedHoverResult(hit))
    }

    fun getAnnotationOverlay(
        documentId: String,
        revisionKey: String,
        pageIndex: Int,
        signature: Int,
    ): List<PageRect>? {
        val key = "${pageKey(documentId, revisionKey, pageIndex)}:$signature"
        val value = annotationOverlayCache.get(key)
        if (value != null) overlayHits++ else overlayMisses++
        return value
    }

    fun putAnnotationOverlay(
        documentId: String,
        revisionKey: String,
        pageIndex: Int,
        signature: Int,
        rects: List<PageRect>,
    ) {
        ensureCurrentRevision(documentId, revisionKey)
        annotationOverlayCache.put("${pageKey(documentId, revisionKey, pageIndex)}:$signature", rects)
    }

    fun stats(): CacheStats = CacheStats(
        textHits = textHits,
        textMisses = textMisses,
        blocksHits = blocksHits,
        blocksMisses = blocksMisses,
        hoverHits = hoverHits,
        hoverMisses = hoverMisses,
        overlayHits = overlayHits,
        overlayMisses = overlayMisses,
        trackedDocuments = activeRevisionByDoc.size,
        textEntries = pageTextCache.snapshot().size,
        blockEntries = pageTextBlocksCache.snapshot().size,
        hoverEntries = hoverWordCache.snapshot().size,
        overlayEntries = annotationOverlayCache.snapshot().size,
    )

    private fun ensureCurrentRevision(documentId: String, revisionKey: String) {
        val normalized = normalizeRevision(revisionKey)
        val existing = activeRevisionByDoc.putIfAbsent(documentId, normalized)
        if (existing != null && existing != normalized) {
            onRevisionChanged(documentId, normalized)
        }
    }

    private fun evictMatchingPrefix(prefix: String) {
        pageTextCache.snapshot().keys.filter { it.startsWith(prefix) }.forEach { pageTextCache.remove(it) }
        pageTextBlocksCache.snapshot().keys.filter { it.startsWith(prefix) }.forEach { pageTextBlocksCache.remove(it) }
        hoverWordCache.snapshot().keys.filter { it.startsWith(prefix) }.forEach { hoverWordCache.remove(it) }
        annotationOverlayCache.snapshot().keys.filter { it.startsWith(prefix) }.forEach { annotationOverlayCache.remove(it) }
    }

    private fun normalizeRevision(revisionKey: String): String =
        revisionKey.ifBlank { "v0" }

    private fun pageKey(documentId: String, revisionKey: String, pageIndex: Int): String =
        "$documentId:${normalizeRevision(revisionKey)}:$pageIndex"

    private fun hoverKey(
        documentId: String,
        revisionKey: String,
        pageIndex: Int,
        pageX: Float,
        pageY: Float,
    ): String {
        val qx = (pageX / HOVER_GRID_QUANTUM_PT).roundToInt()
        val qy = (pageY / HOVER_GRID_QUANTUM_PT).roundToInt()
        return "$documentId:${normalizeRevision(revisionKey)}:$pageIndex:$qx:$qy"
    }

    companion object {
        /** ~1 MiB of UTF-16 chars (~512K chars) across cached pages; never holds a 1,000-page book in RAM. */
        private const val MAX_TEXT_CACHE_CHARS = 512 * 1024
        private const val MAX_SINGLE_PAGE_TEXT_CHARS = 128 * 1024
        private const val MAX_BLOCK_PAGES = 16
        private const val MAX_HOVER_ENTRIES = 256
        private const val MAX_OVERLAY_PAGES = 32
        private const val HOVER_GRID_QUANTUM_PT = 2.0f
    }
}
