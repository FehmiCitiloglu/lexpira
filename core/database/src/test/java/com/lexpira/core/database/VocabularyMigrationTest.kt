package com.lexpira.core.database

import androidx.room.Room
import com.lexpira.core.database.entity.VocabularyCaptureEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Phase 4 schema v4 migration: a v2 database (Phase 2 era, with ink + library data)
 * must upgrade losslessly through 2→3→4, and the new vocabulary tables must enforce
 * the no-overwrite rule (many captures per lemma).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VocabularyMigrationTest {

    private lateinit var dbFile: java.io.File

    @Before
    fun setUp() {
        dbFile = RuntimeEnvironment.getApplication().getDatabasePath("vocab-migration-test.db")
        dbFile.parentFile?.mkdirs()
        dbFile.delete()
    }

    @After
    fun tearDown() {
        dbFile.delete()
    }

    private fun openV4Db(): LexpiraDatabase =
        Room.databaseBuilder(RuntimeEnvironment.getApplication(), LexpiraDatabase::class.java, dbFile.path)
            .addMigrations(*LexpiraMigrations.ALL)
            .allowMainThreadQueries()
            .build()

    private fun capture(id: String, lemma: String = "bank", sentence: String = "The bank approved the loan.") =
        VocabularyCaptureEntity(
            captureId = id,
            surfaceForm = "bank",
            lemma = lemma,
            normalizedLemma = lemma.lowercase(),
            sourceLanguage = "en",
            targetLanguage = "tr",
            selectedSenseId = "sense-1",
            contextualMeaning = "finans kurumu",
            sourceSentence = sentence,
            translatedSentence = null,
            documentId = "doc-1",
            documentRevision = 0,
            pageIndex = 3,
            documentAnchorId = "anchor-1",
            alternativeMeaningsJson = """["riverside"]""",
            selectedSynonymsJson = """["lender"]""",
            pronunciationIpa = "/bæŋk/",
            provenanceJson = """{"type":"dataset"}""",
            savedAt = 100L,
            schemaVersion = 1,
        )

    @Test
    fun `v2 database migrates to v4 and vocabulary capture works`() = runBlocking {
        val raw = android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        // Full v2 schema (DDL copied from schemas/.../1.json + MIGRATION_1_2).
        listOf(
            "CREATE TABLE IF NOT EXISTS `documents` (`documentId` TEXT NOT NULL, `title` TEXT NOT NULL, `sourceUri` TEXT NOT NULL, `storageMode` TEXT NOT NULL, `localFileName` TEXT, `sizeBytes` INTEGER NOT NULL, `pageCount` INTEGER NOT NULL, `mimeType` TEXT NOT NULL, `contentHash` TEXT, `documentRevision` INTEGER NOT NULL, `addedAt` INTEGER NOT NULL, `lastOpenedAt` INTEGER NOT NULL, `accessRevoked` INTEGER NOT NULL, `appearanceOverrideId` TEXT, PRIMARY KEY(`documentId`))",
            "CREATE TABLE IF NOT EXISTS `reading_positions` (`documentId` TEXT NOT NULL, `pageIndex` INTEGER NOT NULL, `pageOffsetFraction` REAL NOT NULL, `zoom` REAL NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`documentId`), FOREIGN KEY(`documentId`) REFERENCES `documents`(`documentId`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            "CREATE INDEX IF NOT EXISTS `index_reading_positions_documentId` ON `reading_positions` (`documentId`)",
            "CREATE TABLE IF NOT EXISTS `document_anchors` (`anchorId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `documentId` TEXT NOT NULL, `anchorVersion` INTEGER NOT NULL, `pageIndex` INTEGER NOT NULL, `pageX` REAL NOT NULL, `pageY` REAL NOT NULL, `selectedText` TEXT NOT NULL, `textPrefix` TEXT NOT NULL, `textSuffix` TEXT NOT NULL, `documentRevision` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`documentId`) REFERENCES `documents`(`documentId`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            "CREATE INDEX IF NOT EXISTS `index_document_anchors_documentId` ON `document_anchors` (`documentId`)",
            "CREATE TABLE IF NOT EXISTS `ai_usage` (`usageId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `providerId` TEXT NOT NULL, `modelId` TEXT NOT NULL, `requestHash` TEXT NOT NULL, `contextHash` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `status` TEXT NOT NULL, `promptTokens` INTEGER, `completionTokens` INTEGER, `totalTokens` INTEGER, `responseLanguage` TEXT)",
            "CREATE TABLE IF NOT EXISTS `ai_response_cache` (`cacheId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `documentId` TEXT, `provider` TEXT NOT NULL, `model` TEXT NOT NULL, `requestHash` TEXT NOT NULL, `contextHash` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `response` TEXT NOT NULL, `responseLanguage` TEXT)",
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_ai_response_cache_requestHash` ON `ai_response_cache` (`requestHash`)",
            "CREATE INDEX IF NOT EXISTS `index_ai_response_cache_documentId` ON `ai_response_cache` (`documentId`)",
            "CREATE TABLE IF NOT EXISTS `ink_strokes` (`strokeId` TEXT NOT NULL, `documentId` TEXT NOT NULL, `documentRevision` INTEGER NOT NULL, `pageIndex` INTEGER NOT NULL, `brushPresetId` TEXT NOT NULL, `colorArgb` INTEGER NOT NULL, `baseThickness` REAL NOT NULL, `opacity` REAL NOT NULL, `pressureSensitivity` REAL NOT NULL, `coordinateSpaceVersion` INTEGER NOT NULL, `samplesBlob` BLOB NOT NULL, `brushFamilyBlob` BLOB, `boundsLeft` REAL NOT NULL, `boundsTop` REAL NOT NULL, `boundsRight` REAL NOT NULL, `boundsBottom` REAL NOT NULL, `zOrder` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`strokeId`))",
            "CREATE INDEX IF NOT EXISTS `index_ink_strokes_documentId` ON `ink_strokes` (`documentId`)",
            "CREATE INDEX IF NOT EXISTS `index_ink_strokes_documentId_pageIndex` ON `ink_strokes` (`documentId`, `pageIndex`)",
            "CREATE TABLE IF NOT EXISTS `ink_brush_presets` (`presetId` TEXT NOT NULL, `name` TEXT NOT NULL, `kind` TEXT NOT NULL, `colorArgb` INTEGER NOT NULL, `thickness` REAL NOT NULL, `opacity` REAL NOT NULL, `pressureSensitivity` REAL NOT NULL, `tiltSensitivity` REAL NOT NULL, `pinch` REAL NOT NULL, `slantDegrees` REAL NOT NULL, `tipScaleX` REAL NOT NULL, `tipScaleY` REAL NOT NULL, `cornerRounding` REAL NOT NULL, `brushFamilyBlob` BLOB, `isBuiltin` INTEGER NOT NULL, `sortOrder` INTEGER NOT NULL, PRIMARY KEY(`presetId`))",
        ).forEach { raw.execSQL(it) }
        raw.execSQL(
            "INSERT INTO documents (documentId, title, sourceUri, storageMode, localFileName, sizeBytes, pageCount, mimeType, contentHash, documentRevision, addedAt, lastOpenedAt, accessRevoked, appearanceOverrideId) VALUES ('doc-1', 'Phase 2 Doc', 'content://x', 'COPIED', 'doc-1.pdf', 10, 5, 'application/pdf', 'h', 0, 1, 2, 0, NULL)"
        )
        raw.execSQL(
            "INSERT INTO ink_strokes VALUES ('stroke-1', 'doc-1', 0, 1, 'builtin_ballpoint', -1, 2.5, 1.0, 0.3, 1, X'01', NULL, 0.0, 0.0, 1.0, 1.0, 0, 1, 2)"
        )
        raw.execSQL("PRAGMA user_version = 2")
        raw.close()

        val db = openV4Db()
        try {
            // Legacy data intact through 2→3→4.
            assertEquals("Phase 2 Doc", db.documentDao().getById("doc-1")!!.title)
            assertEquals(1, db.inkStrokeDao().countForDocument("doc-1"))

            // Vocabulary tables usable; Phase 3 tables still present.
            db.vocabularyDao().insert(capture("cap-1"))
            db.vocabularyDao().insert(capture("cap-2", sentence = "The river bank was flooded."))
            assertEquals(2, db.vocabularyDao().forLemma("bank").size)
            assertEquals("finans kurumu", db.vocabularyDao().byId("cap-1")!!.contextualMeaning)

            db.lookupHistoryDao().insert(
                com.lexpira.core.database.entity.WordLookupHistoryEntity(
                    surfaceForm = "bank", normalizedLemma = "bank", language = "en",
                    documentId = "doc-1", pageIndex = 3, sourceSentence = "The bank approved the loan.",
                    lookedUpAt = 5,
                )
            )
            assertEquals(1, db.lookupHistoryDao().forDocument("doc-1", 10).size)
            // Phase 3 annotation tables still present (empty in this v2 seed).
            assertTrue(db.annotationDao().forDocument("doc-1", false).isEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun `same lemma never overwrites previous captures`() = runBlocking {
        val db = openV4Db()
        try {
            db.vocabularyDao().insert(capture("cap-a"))
            var rejected = false
            try {
                db.vocabularyDao().insert(capture("cap-a"))
            } catch (e: Exception) {
                rejected = true
            }
            assertTrue("duplicate id must be rejected, not silently replaced", rejected)
            // Different capture ids for the same lemma coexist.
            db.vocabularyDao().insert(capture("cap-b"))
            assertEquals(2, db.vocabularyDao().count())
        } finally {
            db.close()
        }
    }
}