package com.lexpira.core.pdf.rag

import com.lexpira.core.database.entity.ResearchChunkEntity
import com.lexpira.core.document.PageRect
import com.lexpira.core.document.PageTextBlock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.ceil

/**
 * Input representing one extracted PDF page for layout-aware semantic chunking.
 */
data class ExtractedPdfPageInput(
    val documentId: String,
    val documentRevisionId: String,
    val stablePageId: String,
    val pageIndex: Int,
    val pageWidthPoints: Float,
    val rawText: String,
    val blocks: List<PageTextBlock> = emptyList(),
    val extractionMethod: String = METHOD_PDF_EMBEDDED,
    val language: String? = null,
) {
    companion object {
        const val METHOD_PDF_EMBEDDED = "PDF_EMBEDDED"
        const val METHOD_OCR_TEXT = "OCR_TEXT"
    }
}

/**
 * Input representing a user annotation or research note to ingest into the RAG store.
 * Private FSRS learning history (`learning_notes`, `review_events`) is explicitly excluded
 * from default ingestion unless the user opts in.
 */
data class ResearchNoteChunkInput(
    val annotationId: String,
    val documentId: String?,
    val documentRevisionId: String?,
    val sourceType: String, // HIGHLIGHT | COMMENT | MARGIN_NOTE | RESEARCH_NOTE | QUOTATION
    val title: String?,
    val body: String,
    val quote: String?,
    val pageIndex: Int,
    val stablePageId: String?,
    val sourceTextAnchorId: String?,
    val geometryQuads: List<PageRect> = emptyList(),
    val language: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class SerializedPageRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)

/**
 * Layout-aware academic PDF & research note chunker.
 *
 * Handles:
 * - Two-column academic paper reading order (detects vertical center gutter on `PageTextBlock`s).
 * - Section heading hierarchy (`headingPath`: e.g. `["1. Introduction", "1.2 Research Gap"]`).
 * - Tables (`Table N`), figure captions (`Fig. N` / `Figure N`), footnotes, equations, and references.
 * - Context-aware paragraph/sentence boundaries (`targetChars = 1100`, `maxChars = 1500`) with
 *   controlled intra-section overlap (`~120` chars) and zero duplication of huge passages.
 * - Deterministic content-hashed chunk IDs pinned to `documentRevisionId` and `stablePageIds`.
 */
class LayoutAwareChunker(
    private val targetChunkChars: Int = DEFAULT_TARGET_CHARS,
    private val maxChunkChars: Int = DEFAULT_MAX_CHARS,
    private val overlapChars: Int = DEFAULT_OVERLAP_CHARS,
) {
    private val json = Json { encodeDefaults = false }

    /**
     * Sorts spatial text blocks into true academic reading order:
     * detects two-column pages by checking whether blocks cleanly partition into left and right
     * columns separated around the horizontal midline (`0.42..0.58 * pageWidth`), keeping
     * full-width header/title/footer blocks in natural top-to-bottom order.
     */
    fun sortBlocksInReadingOrder(blocks: List<PageTextBlock>, pageWidthPoints: Float): List<PageTextBlock> {
        if (blocks.size <= 1 || pageWidthPoints <= 0f) return blocks
        val midX = pageWidthPoints * 0.5f
        val wideThreshold = pageWidthPoints * 0.58f

        fun boundingRect(block: PageTextBlock): PageRect {
            if (block.bounds.isEmpty()) return PageRect(0f, 0f, 0f, 0f)
            return PageRect(
                left = block.bounds.minOf { it.left },
                top = block.bounds.minOf { it.top },
                right = block.bounds.maxOf { it.right },
                bottom = block.bounds.maxOf { it.bottom },
            )
        }

        val withBounds = blocks.map { it to boundingRect(it) }
        val leftCol = mutableListOf<Pair<PageTextBlock, PageRect>>()
        val rightCol = mutableListOf<Pair<PageTextBlock, PageRect>>()
        val fullWidth = mutableListOf<Pair<PageTextBlock, PageRect>>()

        withBounds.forEach { entry ->
            val rect = entry.second
            val width = (rect.right - rect.left).coerceAtLeast(0f)
            val centerX = (rect.left + rect.right) * 0.5f
            when {
                width >= wideThreshold -> fullWidth += entry
                rect.right <= midX + pageWidthPoints * 0.05f -> leftCol += entry
                rect.left >= midX - pageWidthPoints * 0.05f -> rightCol += entry
                centerX < midX -> leftCol += entry
                else -> rightCol += entry
            }
        }

        // Only treat as two-column when BOTH columns contain meaningful body content.
        val isTwoColumn = leftCol.size >= 2 && rightCol.size >= 2
        if (!isTwoColumn) {
            return withBounds
                .sortedWith(compareBy<Pair<PageTextBlock, PageRect>> { it.second.top }.thenBy { it.second.left })
                .map { it.first }
        }

        val sortedFull = fullWidth.sortedBy { it.second.top }
        val sortedLeft = leftCol.sortedBy { it.second.top }
        val sortedRight = rightCol.sortedBy { it.second.top }
        val columnStartY = minOf(sortedLeft.first().second.top, sortedRight.first().second.top)

        val headers = sortedFull.filter { it.second.bottom <= columnStartY + 12f }.map { it.first }
        val footers = sortedFull.filter { it.second.bottom > columnStartY + 12f }.map { it.first }
        return headers + sortedLeft.map { it.first } + sortedRight.map { it.first } + footers
    }

    fun chunkDocumentPages(
        pages: List<ExtractedPdfPageInput>,
        nowMillis: Long = System.currentTimeMillis(),
    ): List<ResearchChunkEntity> {
        if (pages.isEmpty()) return emptyList()
        val result = mutableListOf<ResearchChunkEntity>()
        val headingStack = ArrayDeque<Pair<Int, String>>() // (level 1..3, headingText)
        var currentSectionId = "sec-0"
        var sectionCounter = 0

        pages.sortedBy { it.pageIndex }.forEach { page ->
            val orderedBlocks = sortBlocksInReadingOrder(page.blocks, page.pageWidthPoints)
            val units = extractParagraphUnits(page, orderedBlocks)
            if (units.isEmpty()) return@forEach

            var pageOffsetCursor = 0
            val bufferText = StringBuilder()
            val bufferQuads = mutableListOf<PageRect>()
            var bufferStartOffset = 0
            var chunkIndexOnPage = 0
            var lastTrailingSentence = ""

            fun flushBuffer(forcedSection: Boolean) {
                val text = bufferText.toString().trim()
                if (text.length < MIN_CHUNK_CHARS && !forcedSection && units.size > 1) return
                if (text.isEmpty()) return
                val headingPath = headingStack.map { it.second }
                val quads = bufferQuads.map { SerializedPageRect(it.left, it.top, it.right, it.bottom) }
                val hash = sha256Hex("${page.documentId}|${page.documentRevisionId}|${page.stablePageId}|$text")
                val chunkId = "chk-${page.documentId}-${page.pageIndex}-$chunkIndexOnPage-${hash.take(10)}"
                val sourceType = if (page.extractionMethod == ExtractedPdfPageInput.METHOD_OCR_TEXT) {
                    "OCR_TEXT"
                } else {
                    "PDF_TEXT"
                }
                result += ResearchChunkEntity(
                    chunkId = chunkId,
                    documentId = page.documentId,
                    documentRevisionId = page.documentRevisionId,
                    sourceType = sourceType,
                    sourceEntityId = "page:${page.pageIndex}",
                    stablePageIdsJson = json.encodeToString(listOf(page.stablePageId)),
                    pageIndicesJson = json.encodeToString(listOf(page.pageIndex)),
                    primaryPageIndex = page.pageIndex,
                    sectionId = currentSectionId,
                    headingPathJson = json.encodeToString(headingPath),
                    text = text,
                    textStartOffset = bufferStartOffset,
                    textEndOffset = bufferStartOffset + text.length,
                    sourceTextAnchorId = null,
                    geometryQuadsJson = json.encodeToString(quads),
                    extractionMethod = page.extractionMethod,
                    contentHash = hash,
                    chunkingVersion = CHUNKING_VERSION,
                    language = page.language,
                    tokenEstimate = estimateTokens(text),
                    createdAt = nowMillis,
                    updatedAt = nowMillis,
                )
                chunkIndexOnPage++
                lastTrailingSentence = if (forcedSection) "" else extractTailOverlap(text, overlapChars)
                bufferText.clear()
                bufferQuads.clear()
            }

            units.forEach { unit ->
                val text = unit.text.trim()
                if (text.isEmpty()) return@forEach

                val headingLevel = detectHeadingLevel(text)
                if (headingLevel != null) {
                    flushBuffer(forcedSection = true)
                    while (headingStack.isNotEmpty() && headingStack.last().first >= headingLevel) {
                        headingStack.removeLast()
                    }
                    headingStack.addLast(headingLevel to text.take(140))
                    sectionCounter++
                    currentSectionId = "sec-$sectionCounter"
                    bufferStartOffset = pageOffsetCursor
                    bufferText.append(text).append("\n\n")
                    unit.bounds.forEach { bufferQuads += it }
                    pageOffsetCursor += text.length + 2
                    return@forEach
                }

                // Keep tables / figure captions / footnotes intact as dedicated chunks when large enough.
                val isStandaloneAcademicBlock = isTableOrFigureCaption(text) || isFootnoteBlock(text)
                if (isStandaloneAcademicBlock && bufferText.length >= MIN_CHUNK_CHARS) {
                    flushBuffer(forcedSection = false)
                }

                // Split oversized single paragraphs along sentence boundaries.
                val pieces = if (text.length > maxChunkChars) splitBySentences(text, maxChunkChars) else listOf(text)
                pieces.forEach { piece ->
                    if (bufferText.isNotEmpty() && bufferText.length + piece.length + 2 > targetChunkChars) {
                        flushBuffer(forcedSection = false)
                        if (lastTrailingSentence.isNotEmpty() && !isStandaloneAcademicBlock) {
                            bufferText.append(lastTrailingSentence).append(" ")
                        }
                        bufferStartOffset = pageOffsetCursor
                    }
                    if (bufferText.isEmpty()) {
                        bufferStartOffset = pageOffsetCursor
                    }
                    if (bufferText.isNotEmpty() && !bufferText.endsWith("\n") && !bufferText.endsWith(" ")) {
                        bufferText.append("\n\n")
                    }
                    bufferText.append(piece)
                    unit.bounds.forEach { bufferQuads += it }
                    pageOffsetCursor += piece.length + 2
                }
            }
            flushBuffer(forcedSection = true)
        }
        return result
    }

    fun chunkResearchNote(input: ResearchNoteChunkInput): ResearchChunkEntity? {
        val combined = buildString {
            input.title?.trim()?.takeIf { it.isNotEmpty() }?.let { append(it).append("\n") }
            input.quote?.trim()?.takeIf { it.isNotEmpty() }?.let { append("\"").append(it).append("\"\n") }
            val body = input.body.trim()
            if (body.isNotEmpty()) append(body)
        }.trim()
        if (combined.isEmpty()) return null

        val hash = sha256Hex("${input.annotationId}|${input.sourceType}|$combined")
        val stableIds = input.stablePageId?.let { listOf(it) }.orEmpty()
        val pageIndices = if (input.pageIndex >= 0) listOf(input.pageIndex) else emptyList()
        val quads = input.geometryQuads.map { SerializedPageRect(it.left, it.top, it.right, it.bottom) }
        val headingPath = input.title?.trim()?.takeIf { it.isNotEmpty() }?.let { listOf(it) }.orEmpty()

        return ResearchChunkEntity(
            chunkId = "chk-note-${input.annotationId}",
            documentId = input.documentId,
            documentRevisionId = input.documentRevisionId,
            sourceType = input.sourceType,
            sourceEntityId = input.annotationId,
            stablePageIdsJson = json.encodeToString(stableIds),
            pageIndicesJson = json.encodeToString(pageIndices),
            primaryPageIndex = input.pageIndex.coerceAtLeast(0),
            sectionId = null,
            headingPathJson = json.encodeToString(headingPath),
            text = combined,
            textStartOffset = 0,
            textEndOffset = combined.length,
            sourceTextAnchorId = input.sourceTextAnchorId,
            geometryQuadsJson = json.encodeToString(quads),
            extractionMethod = if (input.sourceType == "RESEARCH_NOTE") "USER_NOTE" else "USER_ANNOTATION",
            contentHash = hash,
            chunkingVersion = CHUNKING_VERSION,
            language = input.language,
            tokenEstimate = estimateTokens(combined),
            createdAt = input.createdAt,
            updatedAt = input.updatedAt,
        )
    }

    private fun extractParagraphUnits(
        page: ExtractedPdfPageInput,
        orderedBlocks: List<PageTextBlock>,
    ): List<ParagraphUnit> {
        if (orderedBlocks.isNotEmpty()) {
            val units = mutableListOf<ParagraphUnit>()
            orderedBlocks.forEach { block ->
                val clean = block.text.trim()
                if (clean.isNotEmpty()) {
                    val splitParas = clean.split(BLANK_LINE_REGEX).map { it.trim() }.filter { it.isNotEmpty() }
                    splitParas.forEach { para ->
                        units += ParagraphUnit(text = para, bounds = block.bounds)
                    }
                }
            }
            if (units.isNotEmpty()) return units
        }
        val cleanRaw = page.rawText.trim()
        if (cleanRaw.isEmpty()) return emptyList()
        return cleanRaw.split(BLANK_LINE_REGEX)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { ParagraphUnit(text = it, bounds = emptyList()) }
    }

    internal fun detectHeadingLevel(line: String): Int? {
        val trimmed = line.trim()
        if (trimmed.isEmpty() || trimmed.length > 110 || '\n' in trimmed) return null
        if (trimmed.endsWith(".") && !NUMBERED_HEADING_REGEX.matches(trimmed)) return null
        val lower = trimmed.lowercase()
        if (lower in CANONICAL_SECTION_HEADINGS) return 1
        val numberedMatch = NUMBERED_HEADING_REGEX.matchEntire(trimmed)
        if (numberedMatch != null) {
            val numToken = numberedMatch.groupValues[1].trimEnd('.')
            val depth = numToken.count { it == '.' } + 1
            return depth.coerceIn(1, 3)
        }
        if (trimmed.length in 4..60 && trimmed.any(Char::isLetter) && trimmed == trimmed.uppercase() && !trimmed.any(Char::isDigit)) {
            return 1
        }
        return null
    }

    private fun isTableOrFigureCaption(text: String): Boolean =
        CAPTION_REGEX.containsMatchIn(text.trimStart())

    private fun isFootnoteBlock(text: String): Boolean =
        FOOTNOTE_REGEX.containsMatchIn(text.trimStart())

    private fun splitBySentences(text: String, maxChars: Int): List<String> {
        val sentences = text.split(SENTENCE_BOUNDARY_REGEX).map { it.trim() }.filter { it.isNotEmpty() }
        if (sentences.size <= 1) {
            return text.chunked(maxChars)
        }
        val chunks = mutableListOf<String>()
        val sb = StringBuilder()
        sentences.forEach { sentence ->
            if (sb.isNotEmpty() && sb.length + sentence.length + 1 > maxChars) {
                chunks += sb.toString().trim()
                sb.clear()
            }
            if (sentence.length > maxChars) {
                if (sb.isNotEmpty()) {
                    chunks += sb.toString().trim()
                    sb.clear()
                }
                chunks += sentence.chunked(maxChars)
            } else {
                if (sb.isNotEmpty()) sb.append(' ')
                sb.append(sentence)
            }
        }
        if (sb.isNotEmpty()) chunks += sb.toString().trim()
        return chunks
    }

    private fun extractTailOverlap(text: String, maxOverlap: Int): String {
        if (text.length <= maxOverlap) return ""
        val sentences = text.split(SENTENCE_BOUNDARY_REGEX).map { it.trim() }.filter { it.isNotEmpty() }
        val last = sentences.lastOrNull().orEmpty()
        return if (last.length in 20..maxOverlap) last else text.takeLast(maxOverlap).substringAfter(' ', "")
    }

    private data class ParagraphUnit(
        val text: String,
        val bounds: List<PageRect>,
    )

    companion object {
        const val CHUNKING_VERSION = 1
        const val DEFAULT_TARGET_CHARS = 1100
        const val DEFAULT_MAX_CHARS = 1500
        const val DEFAULT_OVERLAP_CHARS = 120
        private const val MIN_CHUNK_CHARS = 80

        private val BLANK_LINE_REGEX = Regex("\\n\\s*\\n+")
        private val SENTENCE_BOUNDARY_REGEX = Regex("(?<=[.!?])\\s+")
        private val NUMBERED_HEADING_REGEX = Regex("^(\\d+(?:\\.\\d+){0,2}\\.?)\\s+[A-ZÇĞİÖŞÜ][\\p{L}\\p{N}\\s,:;\\-()&/]{2,95}$")
        private val CAPTION_REGEX = Regex("^(?:Fig(?:ure)?\\.?|Table|Tablo|Şekil|Equation|Eq\\.?)\\s*\\d+[:.\\s]", RegexOption.IGNORE_CASE)
        private val FOOTNOTE_REGEX = Regex("^(?:\\d+\\s+Note:|\\*\\s+|†\\s+|‡\\s+)", RegexOption.IGNORE_CASE)
        private val CANONICAL_SECTION_HEADINGS = setOf(
            "abstract", "özet", "introduction", "giriş", "background", "related work",
            "methods", "methodology", "yöntem", "experiments", "results", "bulgular",
            "discussion", "tartışma", "limitations", "sınırlılıklar", "conclusion",
            "conclusions", "sonuç", "references", "kaynakça", "acknowledgments",
            "acknowledgements", "appendix",
        )

        fun estimateTokens(text: String): Int =
            ceil(text.length / 4.0).toInt().coerceAtLeast(1)

        fun sha256Hex(input: String): String =
            MessageDigest.getInstance("SHA-256")
                .digest(input.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
    }
}
