package com.lexpira.core.pdf

import android.graphics.Bitmap
import android.graphics.Rect
import android.net.Uri
import androidx.pdf.ExperimentalPdfApi
import androidx.room.Room
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.common.preferences.LibrarySort
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.DocumentEntity
import com.lexpira.core.document.DocumentEngine
import com.lexpira.core.document.DocumentEngineCapabilities
import com.lexpira.core.document.DocumentId
import com.lexpira.core.document.DocumentRepository
import com.lexpira.core.document.DocumentSession
import com.lexpira.core.document.DocumentSource
import com.lexpira.core.document.LibraryDocument
import com.lexpira.core.document.OpenDocumentRequest
import com.lexpira.core.document.PageRect
import com.lexpira.core.document.PageTextBlock
import com.lexpira.core.document.ReadingPosition
import com.lexpira.core.pdf.rag.ExtractedPdfPageInput
import com.lexpira.core.pdf.rag.LayoutAwareChunker
import com.lexpira.core.pdf.rag.PdfFullTextSearchService
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Verifies Phase 8 Section 8.2:
 * - ConsentGatedPdfOcrProvider never runs without consent and provides spatial OcrResult when granted
 * - LayoutAwareChunker two-column reading order, headingPath, tables/captions, revision anchoring
 * - PdfFullTextSearchService English & Turkish Unicode FTS4 search + document deletion purge
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PdfFullTextSearchAndOcrTest {

    private lateinit var db: LexpiraDatabase
    private lateinit var searchService: PdfFullTextSearchService

    private object StubDocumentRepository : DocumentRepository {
        override fun observeLibrary(sort: LibrarySort): Flow<List<LibraryDocument>> = emptyFlow()
        override fun search(query: String): Flow<List<LibraryDocument>> = emptyFlow()
        override fun observe(id: DocumentId): Flow<LibraryDocument?> = emptyFlow()
        override suspend fun get(id: DocumentId): AppResult<LibraryDocument> = AppResult.Err(AppError.NotFound("stub"))
        override suspend fun importFromUri(uri: Uri, copyToStorage: Boolean): AppResult<LibraryDocument> = AppResult.Err(AppError.Unknown("stub"))
        override suspend fun resolveSource(id: DocumentId): AppResult<DocumentSource> = AppResult.Err(AppError.NotFound("stub"))
        override suspend fun markOpened(id: DocumentId, timestampMillis: Long) = Unit
        override suspend fun saveReadingPosition(id: DocumentId, position: ReadingPosition) = Unit
        override suspend fun readingPosition(id: DocumentId): ReadingPosition? = null
        override suspend fun setAppearanceOverride(id: DocumentId, appearanceId: String?) = Unit
        override suspend fun delete(id: DocumentId): AppResult<Unit> = AppResult.Ok(Unit)
    }

    private object StubDocumentEngine : DocumentEngine {
        override val engineId: String = "stub"
        override val capabilities: DocumentEngineCapabilities = DocumentEngineCapabilities(
            textExtraction = true,
            textSearch = true,
            wordGeometry = true,
            passwordProtectedFiles = false,
            annotationEditing = false,
            ocr = false,
        )
        override suspend fun open(request: OpenDocumentRequest): AppResult<DocumentSession> =
            AppResult.Err(AppError.FeatureUnavailable("stub"))
    }

    private class FakeTime : TimeProvider {
        var now = 2_000_000L
        override fun nowMillis(): Long = now
    }

    @Before
    fun setUp() {
        val ctx = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(ctx, LexpiraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        searchService = PdfFullTextSearchService(
            context = ctx,
            database = db,
            documentRepository = StubDocumentRepository,
            documentEngine = StubDocumentEngine,
            timeProvider = FakeTime(),
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @OptIn(ExperimentalPdfApi::class)
    @Test
    fun `consent gated pdf ocr provider blocks without consent and returns spatial ocr result when granted`() = runTest {
        var consent = false
        var calls = 0
        val provider = ConsentGatedPdfOcrProvider(
            isConsentGranted = { consent },
            recognizeBitmap = {
                calls++
                listOf(
                    RecognizedOcrToken("Attention", Rect(10, 10, 90, 30)),
                    RecognizedOcrToken("mechanism", Rect(100, 10, 190, 30)),
                    RecognizedOcrToken("improves", Rect(10, 45, 95, 65)),
                    RecognizedOcrToken("translation", Rect(105, 45, 210, 65)),
                )
            },
        )
        val bmp = Bitmap.createBitmap(240, 100, Bitmap.Config.ARGB_8888)
        try {
            assertNull(provider.recognizeText(bmp))
            assertEquals(0, calls)

            consent = true
            val result = provider.recognizeText(bmp)
            assertNotNull(result)
            assertEquals(1, calls)
            assertEquals("Attention mechanism improves translation", result!!.getAllText().text)
            assertEquals("mechanism", result.getWordAt(130, 20)?.text)
            assertEquals("Attention mechanism", result.getText(15, 15, 150, 20).text)
            val bounds = result.getSearchBounds("TRANSLATION", ignoreCase = true)
            assertEquals(1, bounds.size)
            assertTrue(bounds.first().isNotEmpty())

            provider.close()
            assertNull(provider.recognizeText(bmp))
            assertEquals(1, calls)
        } finally {
            bmp.recycle()
        }
    }

    @Test
    fun `layout aware chunker preserves two-column reading order, headingPath, and stable page ids`() {
        val chunker = LayoutAwareChunker()
        val blocks = listOf(
            PageTextBlock("1. Introduction", listOf(PageRect(40f, 30f, 560f, 55f))),
            PageTextBlock("Right column top paragraph discussing transformer scaling.", listOf(PageRect(320f, 80f, 560f, 130f))),
            PageTextBlock("Left column first paragraph introducing attention.", listOf(PageRect(40f, 80f, 280f, 130f))),
            PageTextBlock("Right column second paragraph with Table 1 results.", listOf(PageRect(320f, 150f, 560f, 200f))),
            PageTextBlock("Left column second paragraph continuing methodology.", listOf(PageRect(40f, 150f, 280f, 200f))),
        )
        val ordered = chunker.sortBlocksInReadingOrder(blocks, pageWidthPoints = 600f)
        assertEquals("1. Introduction", ordered[0].text)
        assertTrue(ordered[1].text.startsWith("Left column first"))
        assertTrue(ordered[2].text.startsWith("Left column second"))
        assertTrue(ordered[3].text.startsWith("Right column top"))
        assertTrue(ordered[4].text.startsWith("Right column second"))

        val chunks = chunker.chunkDocumentPages(
            pages = listOf(
                ExtractedPdfPageInput(
                    documentId = "doc-1",
                    documentRevisionId = "rev-2",
                    stablePageId = "sp-0",
                    pageIndex = 0,
                    pageWidthPoints = 600f,
                    rawText = blocks.joinToString("\n") { it.text },
                    blocks = blocks,
                ),
            ),
            nowMillis = 12345L,
        )
        assertTrue(chunks.isNotEmpty())
        assertTrue(chunks.all { it.documentRevisionId == "rev-2" })
        assertTrue(chunks.all { it.stablePageIdsJson.contains("sp-0") })
        assertTrue(chunks.any { it.headingPathJson.contains("1. Introduction") })
        val fullChunkText = chunks.joinToString(" ") { it.text }
        assertTrue(
            "Left column must precede right column inside chunked text",
            fullChunkText.indexOf("Left column second") < fullChunkText.indexOf("Right column top"),
        )
    }

    @Test
    fun `offline fts4 searches english and turkish pdf pages and purges completely on document delete`() = runTest {
        db.documentDao().upsert(
            DocumentEntity(
                documentId = "doc-tr-en",
                title = "Akademik Yapay Zeka",
                sourceUri = "/tmp/doc.pdf",
                storageMode = "COPIED",
                localFileName = "doc.pdf",
                sizeBytes = 1024,
                pageCount = 2,
                mimeType = "application/pdf",
                contentHash = "hash-tr-en",
                addedAt = 100L,
                lastOpenedAt = 100L,
            ),
        )

        searchService.indexExtractedPages(
            documentId = "doc-tr-en",
            documentTitle = "Akademik Yapay Zeka",
            revisionId = "rev-1",
            pages = listOf(
                ExtractedPdfPageInput(
                    documentId = "doc-tr-en",
                    documentRevisionId = "rev-1",
                    stablePageId = "sp-0",
                    pageIndex = 0,
                    pageWidthPoints = 600f,
                    rawText = "1. Giriş\nMakine öğrenmesi yöntemleri çok dilli belgelerde doğal dil işleme performansını artırır.",
                ),
                ExtractedPdfPageInput(
                    documentId = "doc-tr-en",
                    documentRevisionId = "rev-1",
                    stablePageId = "sp-1",
                    pageIndex = 1,
                    pageWidthPoints = 600f,
                    rawText = "2. Results\nReciprocal rank fusion combines sparse BM25 scores with dense cosine retrieval.",
                ),
            ),
        )

        val trHits = searchService.searchPdfContent("öğrenmesi")
        assertEquals(1, trHits.size)
        assertEquals(0, trHits.first().pageIndex)
        assertTrue(trHits.first().matchRanges.isNotEmpty())

        val enHits = searchService.searchPdfContent("reciprocal fusion")
        assertEquals(1, enHits.size)
        assertEquals(1, enHits.first().pageIndex)

        searchService.purgeDocumentIndex("doc-tr-en")
        assertTrue(searchService.searchPdfContent("öğrenmesi").isEmpty())
        assertTrue(searchService.searchPdfContent("reciprocal").isEmpty())
        assertNull(db.pdfSearchIndexDao().statusForDocument("doc-tr-en"))
        assertTrue(db.researchRagDao().chunksForDocument("doc-tr-en").isEmpty())
        assertFalse(db.researchRagDao().chunksForDocument("doc-tr-en").any())
    }
}
