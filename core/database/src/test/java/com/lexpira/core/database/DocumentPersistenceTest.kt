package com.lexpira.core.database

import androidx.room.Room
import com.lexpira.core.database.entity.AiCacheEntity
import com.lexpira.core.database.entity.AiUsageEntity
import com.lexpira.core.database.entity.DocumentAnchorEntity
import com.lexpira.core.database.entity.DocumentEntity
import com.lexpira.core.database.entity.ReadingPositionEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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
 * Real Room persistence tests (in-memory database on Robolectric): document rows,
 * reading positions, anchors, cascade behavior and AI cache/usage metadata.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DocumentPersistenceTest {

    private lateinit var db: LexpiraDatabase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(),
            LexpiraDatabase::class.java,
        ).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun document(id: String = "doc-1") = DocumentEntity(
        documentId = id,
        title = "Attention Is All You Need",
        sourceUri = "content://documents/1",
        storageMode = "COPIED",
        localFileName = "$id.pdf",
        sizeBytes = 123_456L,
        pageCount = 15,
        mimeType = "application/pdf",
        contentHash = "abc123",
        addedAt = 1_000L,
        lastOpenedAt = 2_000L,
    )

    @Test
    fun `document round-trips with all metadata`() = runBlocking {
        db.documentDao().upsert(document())
        val loaded = db.documentDao().getById("doc-1")
        assertNotNull(loaded)
        assertEquals("Attention Is All You Need", loaded!!.title)
        assertEquals(15, loaded.pageCount)
        assertEquals("abc123", loaded.contentHash)
    }

    @Test
    fun `reading position upserts and replaces`() = runBlocking {
        db.documentDao().upsert(document())
        db.readingPositionDao().upsert(
            ReadingPositionEntity("doc-1", pageIndex = 3, pageOffsetFraction = 0.5f, zoom = 1.2f, updatedAt = 10L)
        )
        db.readingPositionDao().upsert(
            ReadingPositionEntity("doc-1", pageIndex = 4, pageOffsetFraction = 0.25f, zoom = 1.5f, updatedAt = 20L)
        )
        val position = db.readingPositionDao().get("doc-1")
        assertEquals(4, position!!.pageIndex)
        assertEquals(1.5f, position.zoom, 0.001f)
    }

    @Test
    fun `deleting a document cascades to positions and anchors`() = runBlocking {
        db.documentDao().upsert(document())
        db.readingPositionDao().upsert(
            ReadingPositionEntity("doc-1", 1, 0f, 1f, 5L)
        )
        db.documentAnchorDao().insert(
            DocumentAnchorEntity(
                documentId = "doc-1",
                anchorVersion = 1,
                pageIndex = 1,
                pageX = 10f,
                pageY = 20f,
                selectedText = "lemma",
                textPrefix = "the",
                textSuffix = "follows",
                documentRevision = 0,
                createdAt = 5L,
            )
        )
        db.documentDao().delete("doc-1")

        assertNull(db.documentDao().getById("doc-1"))
        assertNull(db.readingPositionDao().get("doc-1"))
        assertTrue(db.documentAnchorDao().getByDocument("doc-1").isEmpty())
    }

    @Test
    fun `anchors persist in page order`() = runBlocking {
        db.documentDao().upsert(document())
        val dao = db.documentAnchorDao()
        dao.insert(anchor(page = 2, y = 40f))
        dao.insert(anchor(page = 1, y = 30f))
        dao.insert(anchor(page = 1, y = 10f))

        val anchors = dao.getByDocument("doc-1")
        assertEquals(listOf(1, 1, 2), anchors.map { it.pageIndex })
        assertEquals(10f, anchors.first().pageY, 0.001f)
    }

    @Test
    fun `ai cache is keyed by request hash and scoped per document`() = runBlocking {
        val dao = db.aiMetadataDao()
        dao.cacheResponse(
            AiCacheEntity(
                documentId = "doc-1",
                provider = "evren",
                model = "glm-5.3",
                requestHash = "h1",
                contextHash = "c1",
                createdAt = 1L,
                response = "explanation",
                responseLanguage = "tr",
            )
        )
        assertNotNull(dao.cachedResponse("h1", "doc-1"))
        assertNull(dao.cachedResponse("h1", "other-doc"))

        dao.clearCacheForDocument("doc-1")
        assertNull(dao.cachedResponse("h1", "doc-1"))
    }

    @Test
    fun `usage records count requests and tokens`() = runBlocking {
        val dao = db.aiMetadataDao()
        dao.recordUsage(
            AiUsageEntity(
                providerId = "evren", modelId = "m", requestHash = "h", contextHash = "c",
                createdAt = 1L, durationMs = 5L, status = "OK",
                promptTokens = 10, completionTokens = 5, totalTokens = 15,
            )
        )
        dao.recordUsage(
            AiUsageEntity(
                providerId = "evren", modelId = "m", requestHash = "h2", contextHash = "c2",
                createdAt = 2L, durationMs = 5L, status = "OK", totalTokens = 20,
            )
        )
        assertEquals(2, dao.requestCount())
        assertEquals(35, dao.totalTokens())
    }

    @Test
    fun `library listing orders by recency with positions attached`() = runBlocking {
        db.documentDao().upsert(document("old").copy(lastOpenedAt = 100L))
        db.documentDao().upsert(document("new").copy(lastOpenedAt = 900L))
        db.readingPositionDao().upsert(
            ReadingPositionEntity("new", pageIndex = 2, pageOffsetFraction = 0f, zoom = 1f, updatedAt = 1L)
        )

        val rows = db.documentDao().observeAllWithPositionByRecent().first()
        assertEquals(listOf("new", "old"), rows.map { it.document.documentId })
        assertEquals(2, rows.first().position?.pageIndex)
    }

    private fun anchor(page: Int, y: Float) = DocumentAnchorEntity(
        documentId = "doc-1",
        anchorVersion = 1,
        pageIndex = page,
        pageX = 5f,
        pageY = y,
        selectedText = "w",
        textPrefix = "",
        textSuffix = "",
        documentRevision = 0,
        createdAt = 1L,
    )
}