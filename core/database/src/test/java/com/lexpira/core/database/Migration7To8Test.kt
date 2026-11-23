package com.lexpira.core.database

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import com.lexpira.core.database.entity.DocumentMetadataEntity
import com.lexpira.core.database.entity.LibraryShelfEntity
import com.lexpira.core.database.entity.ShelfDocumentEntity
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Migration7To8Test {

    @Test
    fun `v7 exported schema migrates cleanly to v8 with metadata backfill and shelves`() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val file = context.getDatabasePath("migration-7-8-test.db")
        file.delete()
        file.parentFile?.mkdirs()

        seedSchemaVersion(file, version = 7) { raw ->
            // Unread doc -> TO_READ
            raw.execSQL(
                "INSERT INTO documents VALUES ('doc-unread','Unread Paper','content://u','COPIED','u.pdf',100,10,'application/pdf','h1',1,1000,1000,0,NULL)",
            )
            // In-progress doc -> READING
            raw.execSQL(
                "INSERT INTO documents VALUES ('doc-reading','Active Paper','content://r','COPIED','r.pdf',200,20,'application/pdf','h2',1,1000,2000,0,NULL)",
            )
            raw.execSQL(
                "INSERT INTO reading_positions VALUES ('doc-reading', 5, 0.3, 1.0, 2100)",
            )
            // Finished doc -> COMPLETED
            raw.execSQL(
                "INSERT INTO documents VALUES ('doc-done','Finished Paper','content://d','COPIED','d.pdf',300,12,'application/pdf','h3',1,1000,3000,0,NULL)",
            )
            raw.execSQL(
                "INSERT INTO reading_positions VALUES ('doc-done', 11, 0.8, 1.0, 3100)",
            )
        }

        val db = Room.databaseBuilder(context, LexpiraDatabase::class.java, file.path)
            .addMigrations(*LexpiraMigrations.ALL)
            .allowMainThreadQueries()
            .build()
        try {
            val unreadMeta = db.documentMetadataDao().getByDocumentId("doc-unread")
            val readingMeta = db.documentMetadataDao().getByDocumentId("doc-reading")
            val doneMeta = db.documentMetadataDao().getByDocumentId("doc-done")
            assertNotNull(unreadMeta)
            assertNotNull(readingMeta)
            assertNotNull(doneMeta)
            assertEquals("TO_READ", unreadMeta?.readingStatus)
            assertEquals("READING", readingMeta?.readingStatus)
            assertEquals("COMPLETED", doneMeta?.readingStatus)
            assertFalse(unreadMeta!!.pinned)

            // Update rich bibliographic metadata
            db.documentMetadataDao().upsert(
                DocumentMetadataEntity(
                    documentId = "doc-reading",
                    displayTitle = "Attention Is All You Need",
                    authorsJson = """[{"family":"Vaswani","given":"Ashish"}]""",
                    publicationYear = 2017,
                    venue = "NeurIPS",
                    volume = "30",
                    issue = null,
                    pages = "5998-6008",
                    doi = "10.48550/arXiv.1706.03762",
                    arxivId = "1706.03762",
                    isbn = null,
                    citekey = "vaswani2017attention",
                    abstractText = "The dominant sequence transduction models...",
                    readingStatus = "READING",
                    pinned = true,
                    domainHint = "COMPUTER_SCIENCE",
                    metadataSource = "ARXIV",
                    updatedAt = 5000L,
                ),
            )
            val updated = db.documentMetadataDao().getByDocumentId("doc-reading")
            assertEquals("vaswani2017attention", updated?.citekey)
            assertTrue(updated?.pinned == true)
            assertEquals(2017, updated?.publicationYear)

            // Shelves & memberships
            db.libraryShelfDao().upsertShelf(
                LibraryShelfEntity(
                    shelfId = "shelf-nlp",
                    name = "NLP Seminar",
                    description = "Transformers & attention",
                    colorArgb = 0xFF1E88E5.toInt(),
                    sortOrder = 0,
                    createdAt = 6000L,
                ),
            )
            db.libraryShelfDao().addDocumentsToShelf(
                listOf(
                    ShelfDocumentEntity("shelf-nlp", "doc-reading"),
                    ShelfDocumentEntity("shelf-nlp", "doc-done"),
                ),
            )
            assertEquals(listOf("shelf-nlp"), db.libraryShelfDao().listShelfIdsForDocument("doc-reading"))

            // Deleting a document cascades its metadata & shelf membership, keeping shelf intact
            db.documentDao().delete("doc-reading")
            assertNull(db.documentMetadataDao().getByDocumentId("doc-reading"))
            assertEquals(emptyList<String>(), db.libraryShelfDao().listShelfIdsForDocument("doc-reading"))
            assertNotNull(db.libraryShelfDao().getShelf("shelf-nlp"))

            // Deleting a shelf cascades memberships, keeping remaining documents intact
            db.libraryShelfDao().deleteShelf("shelf-nlp")
            assertEquals(emptyList<String>(), db.libraryShelfDao().listShelfIdsForDocument("doc-done"))
            assertNotNull(db.documentDao().getById("doc-done"))
        } finally {
            db.close()
            file.delete()
        }
    }

    @Test
    fun `full v1 to v8 migration chain upgrades cleanly and preserves v1 data`() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val file = context.getDatabasePath("migration-1-8-chain.db")
        file.delete()
        file.parentFile?.mkdirs()

        seedSchemaVersion(file, version = 1) { raw ->
            raw.execSQL(
                "INSERT INTO documents VALUES ('doc-v1','Original V1 PDF','content://v1','COPIED','v1.pdf',512,8,'application/pdf','hash-v1',0,1000,1500,0,NULL)",
            )
            raw.execSQL(
                "INSERT INTO reading_positions VALUES ('doc-v1', 3, 0.2, 1.1, 1600)",
            )
            raw.execSQL(
                "INSERT INTO ai_response_cache (documentId, provider, model, requestHash, contextHash, createdAt, response, responseLanguage) " +
                    "VALUES ('doc-v1','evren','auto','req-v1','ctx-v1',1700,'v1-cached','en')",
            )
        }

        val db = Room.databaseBuilder(context, LexpiraDatabase::class.java, file.path)
            .addMigrations(*LexpiraMigrations.ALL)
            .allowMainThreadQueries()
            .build()
        try {
            val doc = db.documentDao().getById("doc-v1")
            assertNotNull(doc)
            assertEquals("Original V1 PDF", doc?.title)
            val pos = db.readingPositionDao().get("doc-v1")
            assertEquals(3, pos?.pageIndex)
            assertEquals("v1-cached", db.aiMetadataDao().cachedResponse("req-v1", "doc-v1")?.response)

            // Backfilled v8 metadata exists and accurately reflects READING status
            val meta = db.documentMetadataDao().getByDocumentId("doc-v1")
            assertNotNull(meta)
            assertEquals("READING", meta?.readingStatus)

            // Shelves work cleanly after full v1 -> v8 upgrade
            db.libraryShelfDao().upsertShelf(
                LibraryShelfEntity("shelf-1", "Thesis", null, null, 0, 7000L),
            )
            db.libraryShelfDao().addDocumentToShelf(ShelfDocumentEntity("shelf-1", "doc-v1"))
            assertEquals(listOf("shelf-1"), db.libraryShelfDao().listShelfIdsForDocument("doc-v1"))
        } finally {
            db.close()
            file.delete()
        }
    }

    private fun seedSchemaVersion(
        file: File,
        version: Int,
        seedBlock: (SQLiteDatabase) -> Unit,
    ) {
        val schema = JSONObject(
            File(
                System.getProperty("lexpira.schemas"),
                "com.lexpira.core.database.LexpiraDatabase/$version.json",
            ).readText(),
        ).getJSONObject("database")

        SQLiteDatabase.openOrCreateDatabase(file, null).use { raw ->
            val entities = schema.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i)
                val tableName = entity.getString("tableName")
                raw.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", tableName))
                val indices = entity.optJSONArray("indices") ?: continue
                for (j in 0 until indices.length()) {
                    raw.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", tableName))
                }
            }
            seedBlock(raw)
            raw.execSQL("PRAGMA user_version = $version")
        }
    }
}
