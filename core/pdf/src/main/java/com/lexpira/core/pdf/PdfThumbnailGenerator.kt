package com.lexpira.core.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.util.LruCache
import android.util.Size
import androidx.pdf.SandboxedPdfLoader
import com.lexpira.core.document.DocumentSource
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Collections
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Disk- and memory-cached background PDF page thumbnail generator.
 *
 * - Cover thumbnails live under `<cacheDir>/thumbnails/<docId>.webp` (360px wide).
 * - Per-page thumbnails live under `<cacheDir>/thumbnails/<docId>_<hashPrefix>/p<index>_w<width>.webp`.
 * - Bounded memory [LruCache] (~12 MiB) prevents OOM on 500+ page academic PDFs.
 * - Concurrency capped via [Semaphore] so thumbnail grid scrolling never starves live rendering.
 */
@Singleton
class PdfThumbnailGenerator @Inject constructor(
    @ApplicationContext private val appContext: Context,
) {
    private val cacheRoot = File(appContext.cacheDir, "thumbnails")
    private val renderSemaphore = Semaphore(permits = 2)
    private val coverOpenSemaphore = Semaphore(permits = 1)
    private val failedCoverKeys = Collections.synchronizedSet(HashSet<String>())
    private val coverLoader: SandboxedPdfLoader by lazy {
        SandboxedPdfLoader(appContext.applicationContext, Dispatchers.IO)
    }

    private val memoryCache = object : LruCache<String, Bitmap>(MAX_MEMORY_KB) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    /**
     * Loads or renders a thumbnail bitmap for [pageIndex] in [session].
     * Returns null if the session is closed or rendering fails.
     */
    suspend fun thumbnailFor(
        documentId: String,
        contentHash: String?,
        session: AndroidxPdfSession,
        pageIndex: Int,
        targetWidthPx: Int = DEFAULT_THUMB_WIDTH_PX,
    ): Bitmap? {
        if (session.isClosed || pageIndex !in 0 until session.pageCount) return null
        val key = cacheKey(documentId, contentHash, pageIndex, targetWidthPx)
        memoryCache.get(key)?.takeIf { !it.isRecycled }?.let { return it }

        return withContext(Dispatchers.IO) {
            val file = diskFile(documentId, contentHash, pageIndex, targetWidthPx)
            if (file.exists() && file.length() > 0L) {
                val decoded = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
                if (decoded != null) {
                    memoryCache.put(key, decoded)
                    return@withContext decoded
                }
            }

            renderSemaphore.withPermit {
                if (session.isClosed) return@withPermit null
                memoryCache.get(key)?.takeIf { !it.isRecycled }?.let { return@withPermit it }
                try {
                    val pageSize = session.pageSizePoints(pageIndex)
                    val aspect = if (pageSize.widthPoints > 0f) {
                        (pageSize.heightPoints / pageSize.widthPoints).coerceIn(0.4f, 2.5f)
                    } else {
                        1.414f
                    }
                    val width = targetWidthPx.coerceIn(96, 512)
                    val height = (width * aspect).toInt().coerceIn(96, 960)
                    val bitmap = session.engineDocument.getPageBitmapSource(pageIndex).use { source ->
                        source.getBitmap(Size(width, height), null)
                    }
                    persistToDisk(file, bitmap)
                    memoryCache.put(key, bitmap)
                    bitmap
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    /**
     * Loads or renders the page-0 cover thumbnail for library cards at [targetWidthPx] (default 360px),
     * persisted at `<cacheDir>/thumbnails/<docId>.webp`. Safe for encrypted/revoked PDFs (returns null).
     */
    suspend fun coverThumbnailFor(
        documentId: String,
        contentHash: String?,
        source: DocumentSource,
        targetWidthPx: Int = COVER_THUMB_WIDTH_PX,
    ): Bitmap? {
        val key = "cover:${cacheKey(documentId, contentHash, 0, targetWidthPx)}"
        if (key in failedCoverKeys) return null
        memoryCache.get(key)?.takeIf { !it.isRecycled }?.let { return it }

        return withContext(Dispatchers.IO) {
            val file = coverDiskFile(documentId, contentHash)
            if (file.exists() && file.length() > 0L) {
                val decoded = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
                if (decoded != null) {
                    memoryCache.put(key, decoded)
                    return@withContext decoded
                }
            }

            coverOpenSemaphore.withPermit {
                if (key in failedCoverKeys) return@withPermit null
                memoryCache.get(key)?.takeIf { !it.isRecycled }?.let { return@withPermit it }
                try {
                    val pdfDoc = coverLoader.openDocument(source.toUri(), null)
                    try {
                        if (pdfDoc.pageCount <= 0) return@withPermit null
                        val info = pdfDoc.getPageInfo(0)
                        val aspect = if (info.width > 0) {
                            (info.height.toFloat() / info.width.toFloat()).coerceIn(0.4f, 2.5f)
                        } else {
                            1.414f
                        }
                        val width = targetWidthPx.coerceIn(120, 512)
                        val height = (width * aspect).toInt().coerceIn(120, 960)
                        val bitmap = pdfDoc.getPageBitmapSource(0).use { src ->
                            src.getBitmap(Size(width, height), null)
                        }
                        persistToDisk(file, bitmap)
                        memoryCache.put(key, bitmap)
                        bitmap
                    } finally {
                        runCatching { pdfDoc.close() }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    failedCoverKeys.add(key)
                    null
                }
            }
        }
    }

    /** Removes both in-memory and on-disk thumbnails for a deleted or refreshed document. */
    fun evictForDocument(documentId: String) {
        val safeId = sanitizeId(documentId)
        val snapshot = memoryCache.snapshot().keys.filter { it.startsWith("$safeId:") || it.startsWith("cover:$safeId:") }
        snapshot.forEach { memoryCache.remove(it) }
        failedCoverKeys.removeAll { it.startsWith("cover:$safeId:") }
        runCatching { File(cacheRoot, "$safeId.webp").delete() }
        cacheRoot.listFiles()?.forEach { entry ->
            if (entry.isDirectory && entry.name.startsWith("${safeId}_")) {
                runCatching { entry.deleteRecursively() }
            } else if (entry.isFile && entry.name.startsWith("${safeId}_") && entry.name.endsWith(".webp")) {
                runCatching { entry.delete() }
            }
        }
    }

    /**
     * Evicts thumbnails belonging to superseded document revisions while retaining entries
     * matching [activeContentHash]. Prevents obsolete revisions from leaking memory or disk.
     */
    fun evictStaleRevisions(documentId: String, activeContentHash: String?) {
        val safeId = sanitizeId(documentId)
        val activeHash = hashPrefix(activeContentHash)
        val activePagePrefix = "$safeId:$activeHash:"
        val activeCoverPrefix = "cover:$safeId:$activeHash:"

        memoryCache.snapshot().keys
            .filter { k ->
                (k.startsWith("$safeId:") && !k.startsWith(activePagePrefix)) ||
                    (k.startsWith("cover:$safeId:") && !k.startsWith(activeCoverPrefix))
            }
            .forEach { memoryCache.remove(it) }

        failedCoverKeys.removeAll { k ->
            k.startsWith("cover:$safeId:") && !k.startsWith(activeCoverPrefix)
        }

        val activeDirName = "${safeId}_$activeHash"
        val activeCoverName = "${safeId}_$activeHash.webp"
        // Remove unversioned legacy cover if superseded by a versioned revision.
        runCatching { File(cacheRoot, "$safeId.webp").delete() }
        cacheRoot.listFiles()?.forEach { entry ->
            when {
                entry.isDirectory && entry.name.startsWith("${safeId}_") && entry.name != activeDirName ->
                    runCatching { entry.deleteRecursively() }
                entry.isFile && entry.name.startsWith("${safeId}_") && entry.name.endsWith(".webp") && entry.name != activeCoverName ->
                    runCatching { entry.delete() }
            }
        }
    }

    fun clearMemoryCache() {
        memoryCache.evictAll()
        failedCoverKeys.clear()
    }

    /** Enforces the bounded disk thumbnail budget ([maxDiskBytes]) by evicting oldest files first. */
    internal fun pruneDiskCacheIfNeeded(maxDiskBytes: Long = MAX_DISK_CACHE_BYTES) {
        if (!cacheRoot.exists()) return
        val files = cacheRoot.walkTopDown()
            .filter { it.isFile && !it.name.endsWith(".tmp") }
            .toList()
        var total = files.sumOf { it.length() }
        if (total <= maxDiskBytes) return
        val targetBytes = (maxDiskBytes * 3L) / 4L
        for (file in files.sortedBy { it.lastModified() }) {
            if (total <= targetBytes) break
            val len = file.length()
            if (runCatching { file.delete() }.getOrDefault(false)) {
                total -= len
            }
        }
        cacheRoot.listFiles()
            ?.filter { it.isDirectory && (it.listFiles()?.isEmpty() == true) }
            ?.forEach { runCatching { it.delete() } }
    }

    internal fun coverDiskFile(documentId: String, contentHash: String? = null): File =
        File(cacheRoot, "${sanitizeId(documentId)}_${hashPrefix(contentHash)}.webp")

    private fun cacheKey(documentId: String, contentHash: String?, pageIndex: Int, widthPx: Int): String =
        "${sanitizeId(documentId)}:${hashPrefix(contentHash)}:$pageIndex:$widthPx"

    internal fun diskFile(documentId: String, contentHash: String?, pageIndex: Int, widthPx: Int): File {
        val docDir = File(cacheRoot, "${sanitizeId(documentId)}_${hashPrefix(contentHash)}")
        return File(docDir, "p${pageIndex}_w${widthPx}.webp")
    }

    private fun persistToDisk(file: File, bitmap: Bitmap) {
        runCatching {
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, "${file.name}.tmp")
            val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                @Suppress("DEPRECATION")
                Bitmap.CompressFormat.WEBP
            }
            FileOutputStream(temp).use { fos ->
                bitmap.compress(format, 82, fos)
            }
            if (!temp.renameTo(file)) {
                temp.copyTo(file, overwrite = true)
                temp.delete()
            }
            if (diskWritesSincePrune.incrementAndGet() % DISK_PRUNE_INTERVAL == 0) {
                pruneDiskCacheIfNeeded()
            }
        }
    }

    private val diskWritesSincePrune = java.util.concurrent.atomic.AtomicInteger(0)

    private fun sanitizeId(id: String): String = id.replace(Regex("[^A-Za-z0-9_-]"), "_")

    private fun hashPrefix(hash: String?): String =
        hash?.take(12)?.replace(Regex("[^A-Za-z0-9]"), "")?.ifEmpty { "v0" } ?: "v0"

    companion object {
        const val DEFAULT_THUMB_WIDTH_PX = 240
        const val COVER_THUMB_WIDTH_PX = 360
        private const val MAX_MEMORY_KB = 12 * 1024
        internal const val MAX_DISK_CACHE_BYTES = 64L * 1024 * 1024
        private const val DISK_PRUNE_INTERVAL = 24
    }
}
