package com.lexpira.core.database

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import com.lexpira.core.database.entity.AiCacheEntity
import com.lexpira.core.database.entity.DocumentBookmarkEntity
import com.lexpira.core.database.entity.DocumentTocCacheEntity
import com.lexpira.core.database.entity.ReadingSessionEntity
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Migration6To7Test {

    @Test
    fun `v6 exported schema migrates cleanly to v7 with composite ai cache key and nav tables`() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val file = context.getDatabasePath("migration-6-7-test.db")
        file.delete()
        file.parentFile?.mkdirs()

        seedSchemaVersion(file, version = 6) { raw ->
            raw.execSQL(
                "INSERT INTO documents VALUES ('doc-1','Paper One','content://paper1','COPIED','paper1.pdf',100,12,'application/pdf','hash-1',1,1000,1000,0,NULL)",
            )
            raw.execSQL(
                "INSERT INTO documents VALUES ('doc-2','Paper Two','content://paper2','COPIED','paper2.pdf',200,20,'application/pdf','hash-2',1,1000,1000,0,NULL)",
            )
            raw.execSQL(
                "INSERT INTO ai_response_cache (documentId, provider, model, requestHash, contextHash, createdAt, response, responseLanguage) " +
                    "VALUES ('doc-1','openai','gpt-4o-mini','same-hash','ctx-1',2000,'response-for-doc-1','en')",
            )
        }

        val db = Room.databaseBuilder(context, LexpiraDatabase::class.java, file.path)
            .addMigrations(*LexpiraMigrations.ALL)
            .allowMainThreadQueries()
            .build()
        try {
            // Existing v6 AI cache row survived
            val existing = db.aiMetadataDao().cachedResponse("same-hash", "doc-1")
            assertNotNull(existing)
            assertEquals("response-for-doc-1", existing?.response)

            // Same requestHash can now coexist for a second documentId under UNIQUE(requestHash, documentId)
            db.aiMetadataDao().cacheResponse(
                AiCacheEntity(
                    documentId = "doc-2",
                    provider = "openai",
                    model = "gpt-4o-mini",
                    requestHash = "same-hash",
                    contextHash = "ctx-2",
                    createdAt = 3000L,
                    response = "response-for-doc-2",
                    responseLanguage = "tr",
                ),
            )
            assertEquals("response-for-doc-1", db.aiMetadataDao().cachedResponse("same-hash", "doc-1")?.response)
            assertEquals("response-for-doc-2", db.aiMetadataDao().cachedResponse("same-hash", "doc-2")?.response)
            assertEquals(2, db.aiMetadataDao().cacheEntryCount())

            // Bookmarks, TOC cache, and reading sessions persist and cascade on document deletion
            db.documentBookmarkDao().upsert(
                DocumentBookmarkEntity(
                    bookmarkId = "bm-1",
                    documentId = "doc-1",
                    pageIndex = 3,
                    pageOffsetFraction = 0.25f,
                    label = "Key theorem",
                    colorArgb = 0xFFE53935.toInt(),
                    createdAt = 4000L,
                    updatedAt = 4000L,
                ),
            )
            db.documentTocCacheDao().upsert(
                DocumentTocCacheEntity(
                    documentId = "doc-1",
                    contentHash = "hash-1",
                    source = "PDF_OUTLINE",
                    entriesJson = """[{"id":"1","title":"Intro","pageIndex":0,"level":0,"children":[]}]""",
                    extractedAt = 4100L,
                ),
            )
            db.readingSessionDao().upsert(
                ReadingSessionEntity(
                    sessionId = "rs-1",
                    documentId = "doc-1",
                    startedAt = 4200L,
                    endedAt = 4800L,
                    durationMs = 600L,
                    pagesRead = 4,
                    startPage = 0,
                    endPage = 3,
                ),
            )

            assertEquals(1, db.documentBookmarkDao().listForDocument("doc-1").size)
            assertEquals("PDF_OUTLINE", db.documentTocCacheDao().get("doc-1")?.source)
            assertEquals(600L, db.readingSessionDao().totalDurationForDocument("doc-1"))

            // Deleting doc-1 cascades bookmarks, toc cache, and reading sessions
            db.documentDao().delete("doc-1")
            assertEquals(0, db.documentBookmarkDao().listForDocument("doc-1").size)
            assertNull(db.documentTocCacheDao().get("doc-1"))
            assertEquals(0, db.readingSessionDao().listForDocument("doc-1").size)
        } finally {
            db.close()
            file.delete()
        }
    }

    @Test
    fun `full v1 to v7 migration chain upgrades cleanly and preserves v1 data`() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val file = context.getDatabasePath("migration-1-7-chain.db")
        file.delete()
        file.parentFile?.mkdirs()

        seedSchemaVersion(file, version = 1) { raw ->
            raw.execSQL(
                "INSERT INTO documents VALUES ('doc-v1','Original V1 PDF','content://v1','COPIED','v1.pdf',512,8,'application/pdf','hash-v1',0,1000,1500,0,NULL)",
            )
            raw.execSQL(
                "INSERT INTO reading_positions VALUES ('doc-v1', 2, 0.4, 1.25, 1600)",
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
            assertEquals(2, pos?.pageIndex)
            assertEquals("v1-cached", db.aiMetadataDao().cachedResponse("req-v1", "doc-v1")?.response)

            // Verify new v7 tables work after v1 -> v7 full upgrade
            db.documentBookmarkDao().upsert(
                DocumentBookmarkEntity(
                    bookmarkId = "bm-v7",
                    documentId = "doc-v1",
                    pageIndex = 2,
                    pageOffsetFraction = 0.4f,
                    label = "Restored V1 bookmark",
                    colorArgb = 0xFF1E88E5.toInt(),
                    createdAt = 5000L,
                    updatedAt = 5000L,
                ),
            )
            assertEquals(1, db.documentBookmarkDao().listForDocument("doc-v1").size)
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
