package com.lexpira.core.database

import androidx.room.Room
import com.lexpira.core.database.entity.BrushPresetEntity
import com.lexpira.core.database.entity.InkStrokeEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Ink persistence (Room v2) + the real 1 -> 2 migration: a database created at v1 with
 * library data must upgrade losslessly and accept annotation rows afterwards.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class InkPersistenceAndMigrationTest {

    private lateinit var dbFile: java.io.File

    @Before
    fun setUp() {
        dbFile = RuntimeEnvironment.getApplication().getDatabasePath("migration-test.db")
        dbFile.parentFile?.mkdirs()
        dbFile.delete()
    }

    @After
    fun tearDown() {
        dbFile.delete()
    }

    private fun openV2Db(): LexpiraDatabase =
        Room.databaseBuilder(RuntimeEnvironment.getApplication(), LexpiraDatabase::class.java, dbFile.path)
            .addMigrations(*LexpiraMigrations.ALL)
            .allowMainThreadQueries()
            .build()

    private fun stroke(id: String, page: Int = 0, z: Int = 0) = InkStrokeEntity(
        strokeId = id,
        documentId = "doc-1",
        documentRevision = 0,
        pageIndex = page,
        brushPresetId = "builtin_ballpoint",
        colorArgb = 0xFF112233.toInt(),
        baseThickness = 2.5f,
        opacity = 1f,
        pressureSensitivity = 0.3f,
        coordinateSpaceVersion = 1,
        samplesBlob = byteArrayOf(1, 2, 3, 4),
        brushFamilyBlob = null,
        boundsLeft = 0f,
        boundsTop = 0f,
        boundsRight = 10f,
        boundsBottom = 10f,
        zOrder = z,
        createdAt = 1L,
        updatedAt = 2L,
    )

    @Test
    fun `v1 database with library data migrates to v2 losslessly`() = runBlocking {
        // Build a real v1 schema by hand (DDL must match schema 1.json) and seed it.
        val raw = android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        raw.execSQL(V1_DDL_0)
        raw.execSQL(V1_DDL_1)
        raw.execSQL(V1_DDL_2)
        raw.execSQL(V1_DDL_3)
        raw.execSQL(V1_DDL_4)
        raw.execSQL(V1_DDL_5)
        raw.execSQL(V1_DDL_6)
        raw.execSQL(V1_DDL_7)
        raw.execSQL(V1_DDL_8)
        raw.execSQL(
            "INSERT INTO documents (documentId, title, sourceUri, storageMode, localFileName, sizeBytes, " +
                "pageCount, mimeType, contentHash, documentRevision, addedAt, lastOpenedAt, accessRevoked, " +
                "appearanceOverrideId) VALUES ('doc-1', 'Phase 1 Paper', 'content://x', 'COPIED', 'doc-1.pdf', " +
                "100, 12, 'application/pdf', 'hash', 0, 1, 2, 0, NULL)"
        )
        raw.execSQL("PRAGMA user_version = 1")
        raw.close()

        // Open at v2: Room must run MIGRATION_1_2 and validate the full v2 schema.
        val db = openV2Db()
        try {
            val doc = db.documentDao().getById("doc-1")
            assertEquals("Phase 1 Paper", doc!!.title)

            // Ink tables exist and accept rows after the migration.
            db.inkStrokeDao().upsertAll(listOf(stroke("s1"), stroke("s2", page = 1, z = 1)))
            assertEquals(2, db.inkStrokeDao().countForDocument("doc-1"))
            assertEquals(1, db.inkStrokeDao().forPage("doc-1", 1).size)

            // Brush presets persist.
            db.brushPresetDao().upsert(
                BrushPresetEntity(
                    presetId = "custom-1", name = "My pen", kind = "BALLPOINT",
                    colorArgb = 0xFF000000.toInt(), thickness = 3f, opacity = 1f,
                    pressureSensitivity = 0.5f, tiltSensitivity = 0f, pinch = 0f,
                    slantDegrees = 0f, tipScaleX = 1f, tipScaleY = 1f, cornerRounding = 1f,
                    brushFamilyBlob = null, isBuiltin = false, sortOrder = 1,
                )
            )
            assertEquals("My pen", db.brushPresetDao().byId("custom-1")!!.name)
        } finally {
            db.close()
        }
    }

    @Test
    fun `stroke rows round-trip and delete by id`() = runBlocking {
        val db = openV2Db()
        try {
            db.inkStrokeDao().upsertAll(listOf(stroke("a"), stroke("b", z = 1)))
            db.inkStrokeDao().delete("doc-1", listOf("a"))
            assertNull(db.inkStrokeDao().byId("a"))
            assertTrue(db.inkStrokeDao().byId("b") != null)
            assertEquals(1, db.inkStrokeDao().maxZOrder("doc-1"))
        } finally {
            db.close()
        }
    }

    companion object {
        // Exact v1 schema DDL (copied from schemas/com.lexpira.core.database.LexpiraDatabase/1.json
        // createSql statements), so Room's v2 schema validation is a real migration check.

        private val V1_DDL_0 =
            "CREATE TABLE IF NOT EXISTS `documents` (`documentId` TEXT NOT NULL, `title` TEXT NOT NULL, `sourceUri` TEXT NOT NULL, `storageMode` TEXT NOT NULL, `localFileName` TEXT, `sizeBytes` INTEGER NOT NULL, `pageCount` INTEGER NOT NULL, `mimeType` TEXT NOT NULL, `contentHash` TEXT, `documentRevision` INTEGER NOT NULL, `addedAt` INTEGER NOT NULL, `lastOpenedAt` INTEGER NOT NULL, `accessRevoked` INTEGER NOT NULL, `appearanceOverrideId` TEXT, PRIMARY KEY(`documentId`))"
        private val V1_DDL_1 =
            "CREATE TABLE IF NOT EXISTS `reading_positions` (`documentId` TEXT NOT NULL, `pageIndex` INTEGER NOT NULL, `pageOffsetFraction` REAL NOT NULL, `zoom` REAL NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`documentId`), FOREIGN KEY(`documentId`) REFERENCES `documents`(`documentId`) ON UPDATE NO ACTION ON DELETE CASCADE )"
        private val V1_DDL_2 =
            "CREATE INDEX IF NOT EXISTS `index_reading_positions_documentId` ON `reading_positions` (`documentId`)"
        private val V1_DDL_3 =
            "CREATE TABLE IF NOT EXISTS `document_anchors` (`anchorId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `documentId` TEXT NOT NULL, `anchorVersion` INTEGER NOT NULL, `pageIndex` INTEGER NOT NULL, `pageX` REAL NOT NULL, `pageY` REAL NOT NULL, `selectedText` TEXT NOT NULL, `textPrefix` TEXT NOT NULL, `textSuffix` TEXT NOT NULL, `documentRevision` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`documentId`) REFERENCES `documents`(`documentId`) ON UPDATE NO ACTION ON DELETE CASCADE )"
        private val V1_DDL_4 =
            "CREATE INDEX IF NOT EXISTS `index_document_anchors_documentId` ON `document_anchors` (`documentId`)"
        private val V1_DDL_5 =
            "CREATE TABLE IF NOT EXISTS `ai_usage` (`usageId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `providerId` TEXT NOT NULL, `modelId` TEXT NOT NULL, `requestHash` TEXT NOT NULL, `contextHash` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `status` TEXT NOT NULL, `promptTokens` INTEGER, `completionTokens` INTEGER, `totalTokens` INTEGER, `responseLanguage` TEXT)"
        private val V1_DDL_6 =
            "CREATE TABLE IF NOT EXISTS `ai_response_cache` (`cacheId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `documentId` TEXT, `provider` TEXT NOT NULL, `model` TEXT NOT NULL, `requestHash` TEXT NOT NULL, `contextHash` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `response` TEXT NOT NULL, `responseLanguage` TEXT)"
        private val V1_DDL_7 =
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_ai_response_cache_requestHash` ON `ai_response_cache` (`requestHash`)"
        private val V1_DDL_8 =
            "CREATE INDEX IF NOT EXISTS `index_ai_response_cache_documentId` ON `ai_response_cache` (`documentId`)"
    }
}