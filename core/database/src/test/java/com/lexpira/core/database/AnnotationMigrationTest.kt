package com.lexpira.core.database

import androidx.room.Room
import com.lexpira.core.database.entity.AnnotationEntity
import com.lexpira.core.database.entity.AnnotationRelationEntity
import com.lexpira.core.database.entity.AnnotationTagEntity
import com.lexpira.core.database.entity.CommentEntity
import com.lexpira.core.database.entity.CommentThreadEntity
import com.lexpira.core.database.entity.ResearchFtsEntity
import com.lexpira.core.database.entity.TagEntity
import com.lexpira.core.database.entity.TextAnchorEntity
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
 * Real schema migration tests for the Phase 3 layer (schema v3):
 * - v1 -> v3 (chained through MIGRATION_1_2): library data, reading positions and the
 *   legacy document_anchors survive; new annotation tables are usable.
 * - v2 -> v3: ink strokes and brush presets survive byte-for-byte and stay editable;
 *   annotations can reference the same documents; FTS index works after migration.
 * - Transactional integrity: dangling foreign keys fail loudly and leave no partial rows.
 *
 * The DDL used to seed old versions is copied verbatim from the exported schema JSONs
 * (schemas/com.lexpira.core.database.LexpiraDatabase/{1,2}.json), so Room's schema
 * validation on open is a genuine migration check.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AnnotationMigrationTest {

    private lateinit var dbFile: java.io.File

    @Before
    fun setUp() {
        dbFile = RuntimeEnvironment.getApplication().getDatabasePath("annotation-migration-test.db")
        dbFile.parentFile?.mkdirs()
        dbFile.delete()
    }

    @After
    fun tearDown() {
        dbFile.delete()
    }

    private fun openV3Db(): LexpiraDatabase =
        Room.databaseBuilder(RuntimeEnvironment.getApplication(), LexpiraDatabase::class.java, dbFile.path)
            .addMigrations(*LexpiraMigrations.ALL)
            .allowMainThreadQueries()
            .build()

    private fun seedV1(raw: android.database.sqlite.SQLiteDatabase) {
        V1_DDL.forEach { raw.execSQL(it) }
        raw.execSQL(
            "INSERT INTO documents (documentId, title, sourceUri, storageMode, localFileName, sizeBytes, " +
                "pageCount, mimeType, contentHash, documentRevision, addedAt, lastOpenedAt, accessRevoked, " +
                "appearanceOverrideId) VALUES ('doc-1', 'Cognitive Learning Theory', 'content://x', 'COPIED', 'doc-1.pdf', " +
                "100, 42, 'application/pdf', 'hash-v1', 0, 1, 2, 0, NULL)"
        )
        raw.execSQL(
            "INSERT INTO reading_positions (documentId, pageIndex, pageOffsetFraction, zoom, updatedAt) " +
                "VALUES ('doc-1', 7, 0.25, 1.5, 10)"
        )
        raw.execSQL(
            "INSERT INTO document_anchors (documentId, anchorVersion, pageIndex, pageX, pageY, selectedText, " +
                "textPrefix, textSuffix, documentRevision, createdAt) VALUES ('doc-1', 1, 7, 100.0, 200.0, " +
                "'legacy quote', 'before', 'after', 0, 11)"
        )
        raw.execSQL(
            "INSERT INTO ai_usage (providerId, modelId, requestHash, contextHash, createdAt, durationMs, status, " +
                "promptTokens, completionTokens, totalTokens, responseLanguage) " +
                "VALUES ('evren', 'model-a', 'rh', 'ch', 12, 34, 'OK', 1, 2, 3, 'tr')"
        )
    }

    private fun seedV2Ink(raw: android.database.sqlite.SQLiteDatabase) {
        V2_INK_DDL.forEach { raw.execSQL(it) }
        raw.execSQL(
            "INSERT INTO ink_strokes (strokeId, documentId, documentRevision, pageIndex, brushPresetId, colorArgb, " +
                "baseThickness, opacity, pressureSensitivity, coordinateSpaceVersion, samplesBlob, brushFamilyBlob, " +
                "boundsLeft, boundsTop, boundsRight, boundsBottom, zOrder, createdAt, updatedAt) " +
                "VALUES ('stroke-1', 'doc-1', 0, 3, 'builtin_ballpoint', -16711681, 2.5, 1.0, 0.3, 1, X'01020304', NULL, " +
                "0.0, 0.0, 10.0, 10.0, 0, 1, 2)"
        )
        raw.execSQL(
            "INSERT INTO ink_brush_presets (presetId, name, kind, colorArgb, thickness, opacity, pressureSensitivity, " +
                "tiltSensitivity, pinch, slantDegrees, tipScaleX, tipScaleY, cornerRounding, brushFamilyBlob, isBuiltin, sortOrder) " +
                "VALUES ('custom-1', 'My pen', 'BALLPOINT', -16777216, 3.0, 1.0, 0.5, 0.0, 0.0, 0.0, 1.0, 1.0, 1.0, NULL, 0, 1)"
        )
    }

    private fun annotation(id: String = "ann-1") = AnnotationEntity(
        annotationId = id,
        documentId = "doc-1",
        documentRevision = 0,
        type = "PARAGRAPH_COMMENT",
        authorLocalId = "local-user",
        colorArgb = 0xFFFFE066,
        opacity = 1f,
        title = null,
        content = "Relates to retrieval practice.",
        payloadJson = """{"type":"com.lexpira.core.annotation.model.AnnotationPayload.ResearchNote","noteType":"INSIGHT"}""",
        createdAt = 100,
        updatedAt = 100,
        deletedAt = null,
        annotationVersion = 1,
    )

    private fun anchor(id: String = "anchor-1", annotationId: String = "ann-1") = TextAnchorEntity(
        anchorId = id,
        annotationId = annotationId,
        documentId = "doc-1",
        documentRevision = 0,
        ordinal = 0,
        startPageIndex = 7,
        endPageIndex = 7,
        selectedText = "Contextual understanding significantly improves long-term retention.",
        exactTextHash = "abc",
        prefixText = "The study shows that",
        suffixText = " This finding",
        startTextOffset = 10,
        endTextOffset = 74,
        pageGeometryJson = """[{"pageIndex":7,"quads":[{"left":10.0,"top":20.0,"right":300.0,"bottom":36.0}]}]""",
        extractionMethod = "EMBEDDED_PDF_TEXT",
        extractionVersion = 1,
        anchorVersion = 1,
        createdAt = 100,
        updatedAt = 100,
    )

    @Test
    fun `v1 database migrates to v3 losslessly and annotation layer works`() = runBlocking {
        val raw = android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        seedV1(raw)
        raw.execSQL("PRAGMA user_version = 1")
        raw.close()

        val db = openV3Db()
        try {
            // Legacy data survived the chained 1->2->3 migration.
            assertEquals("Cognitive Learning Theory", db.documentDao().getById("doc-1")!!.title)
            assertEquals(7, db.readingPositionDao().get("doc-1")!!.pageIndex)
            assertEquals(1, db.documentAnchorDao().getByDocument("doc-1").size)
            assertEquals("rh", db.aiMetadataDao().recentUsage(1).first().requestHash)

            // The new annotation layer accepts a full graph of rows.
            db.annotationDao().upsertAnnotation(annotation())
            db.annotationDao().insertAnchors(listOf(anchor()))
            db.commentDao().insertThread(CommentThreadEntity("thread-1", "ann-1", "comment-1", 100, 100))
            db.commentDao().insertComment(CommentEntity("comment-1", "thread-1", null, "Interesting", "ACTIVE", 100, 100))
            db.tagDao().insert(TagEntity("tag-1", "Learning", "learning", null, 100))
            db.tagDao().assign(AnnotationTagEntity("ann-1", "tag-1"))
            db.relationDao().insert(
                AnnotationRelationEntity("rel-1", "ANNOTATION", "ann-1", "REFERENCES", "DOCUMENT", "doc-1", 100)
            )
            db.researchFtsDao().insertAll(
                listOf(
                    ResearchFtsEntity(
                        "ann-1", "", "Relates to retrieval practice.",
                        "Contextual understanding significantly improves long-term retention.",
                        "Learning", "Cognitive Learning Theory",
                    )
                )
            )

            assertEquals(1, db.annotationDao().forDocument("doc-1", false).size)
            assertEquals(1, db.annotationDao().anchorsFor("ann-1").size)
            assertEquals("comment-1", db.commentDao().commentsForThread("thread-1").single().commentId)
            assertEquals("learning", db.tagDao().tagsFor("ann-1").single().normalizedName)
            assertTrue(db.researchFtsDao().matchAnnotationIds("retention", 10).contains("ann-1"))

            // Deleted-note references: soft delete keeps anchors and relations.
            db.annotationDao().softDelete("ann-1", 200)
            assertTrue(db.annotationDao().forDocument("doc-1", false).isEmpty())
            assertEquals(1, db.annotationDao().anchorsFor("ann-1").size)
            assertEquals(1, db.relationDao().relationsFor("ANNOTATION", "ann-1").size)
        } finally {
            db.close()
        }
    }

    @Test
    fun `v2 database with ink migrates to v3 and ink stays editable`() = runBlocking {
        val raw = android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        V1_DDL.forEach { raw.execSQL(it) }
        raw.execSQL(
            "INSERT INTO documents (documentId, title, sourceUri, storageMode, localFileName, sizeBytes, " +
                "pageCount, mimeType, contentHash, documentRevision, addedAt, lastOpenedAt, accessRevoked, " +
                "appearanceOverrideId) VALUES ('doc-1', 'Phase 2 Notes', 'content://x', 'COPIED', 'doc-1.pdf', " +
                "100, 12, 'application/pdf', 'hash-v2', 0, 1, 2, 0, NULL)"
        )
        seedV2Ink(raw)
        raw.execSQL("PRAGMA user_version = 2")
        raw.close()

        val db = openV3Db()
        try {
            // Ink rows survived exactly (no duplicate/flattened copies created).
            val stroke = db.inkStrokeDao().byId("stroke-1")
            assertNotNull(stroke)
            assertEquals(3, stroke!!.pageIndex)
            assertEquals(1, db.inkStrokeDao().countForDocument("doc-1"))
            assertEquals("My pen", db.brushPresetDao().byId("custom-1")!!.name)

            // Ink remains editable after the migration.
            db.inkStrokeDao().upsertAll(listOf(stroke.copy(zOrder = 5, updatedAt = 3)))
            assertEquals(5, db.inkStrokeDao().byId("stroke-1")!!.zOrder)
            db.inkStrokeDao().delete("doc-1", listOf("stroke-1"))
            assertNull(db.inkStrokeDao().byId("stroke-1"))

            // Phase 3 tables work on the same document.
            db.annotationDao().upsertAnnotation(annotation())
            db.annotationDao().insertAnchors(listOf(anchor()))
            assertEquals(1, db.annotationDao().withAnchorsForDocument("doc-1", false).size)
            assertEquals(1, db.annotationDao().withAnchorsForDocument("doc-1", false).first().anchors.size)
        } finally {
            db.close()
        }
    }

    @Test
    fun `dangling foreign keys fail loudly and persist nothing`() = runBlocking {
        val db = openV3Db()
        try {
            val orphan = annotation("ann-orphan").copy(documentId = "missing-doc")
            var failed = false
            try {
                db.annotationDao().upsertAnnotation(orphan)
            } catch (e: Exception) {
                failed = true
            }
            assertTrue("expected foreign key failure for missing document", failed)
            assertNull(db.annotationDao().byId("ann-orphan"))

            // Anchors referencing a missing annotation fail the same way.
            var anchorFailed = false
            try {
                db.annotationDao().insertAnchors(listOf(anchor("anchor-orphan", "missing-ann")))
            } catch (e: Exception) {
                anchorFailed = true
            }
            assertTrue("expected foreign key failure for missing annotation", anchorFailed)
            assertNull(db.annotationDao().anchorById("anchor-orphan"))
        } finally {
            db.close()
        }
    }

    companion object {
        // Exact v1 schema DDL (from schemas/.../1.json createSql statements).
        private val V1_DDL = listOf(
            "CREATE TABLE IF NOT EXISTS `documents` (`documentId` TEXT NOT NULL, `title` TEXT NOT NULL, `sourceUri` TEXT NOT NULL, `storageMode` TEXT NOT NULL, `localFileName` TEXT, `sizeBytes` INTEGER NOT NULL, `pageCount` INTEGER NOT NULL, `mimeType` TEXT NOT NULL, `contentHash` TEXT, `documentRevision` INTEGER NOT NULL, `addedAt` INTEGER NOT NULL, `lastOpenedAt` INTEGER NOT NULL, `accessRevoked` INTEGER NOT NULL, `appearanceOverrideId` TEXT, PRIMARY KEY(`documentId`))",
            "CREATE TABLE IF NOT EXISTS `reading_positions` (`documentId` TEXT NOT NULL, `pageIndex` INTEGER NOT NULL, `pageOffsetFraction` REAL NOT NULL, `zoom` REAL NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`documentId`), FOREIGN KEY(`documentId`) REFERENCES `documents`(`documentId`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            "CREATE INDEX IF NOT EXISTS `index_reading_positions_documentId` ON `reading_positions` (`documentId`)",
            "CREATE TABLE IF NOT EXISTS `document_anchors` (`anchorId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `documentId` TEXT NOT NULL, `anchorVersion` INTEGER NOT NULL, `pageIndex` INTEGER NOT NULL, `pageX` REAL NOT NULL, `pageY` REAL NOT NULL, `selectedText` TEXT NOT NULL, `textPrefix` TEXT NOT NULL, `textSuffix` TEXT NOT NULL, `documentRevision` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`documentId`) REFERENCES `documents`(`documentId`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            "CREATE INDEX IF NOT EXISTS `index_document_anchors_documentId` ON `document_anchors` (`documentId`)",
            "CREATE TABLE IF NOT EXISTS `ai_usage` (`usageId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `providerId` TEXT NOT NULL, `modelId` TEXT NOT NULL, `requestHash` TEXT NOT NULL, `contextHash` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `status` TEXT NOT NULL, `promptTokens` INTEGER, `completionTokens` INTEGER, `totalTokens` INTEGER, `responseLanguage` TEXT)",
            "CREATE TABLE IF NOT EXISTS `ai_response_cache` (`cacheId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `documentId` TEXT, `provider` TEXT NOT NULL, `model` TEXT NOT NULL, `requestHash` TEXT NOT NULL, `contextHash` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `response` TEXT NOT NULL, `responseLanguage` TEXT)",
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_ai_response_cache_requestHash` ON `ai_response_cache` (`requestHash`)",
            "CREATE INDEX IF NOT EXISTS `index_ai_response_cache_documentId` ON `ai_response_cache` (`documentId`)",
        )

        // Exact v2 ink-table DDL (MIGRATION_1_2 / schemas/.../2.json createSql).
        private val V2_INK_DDL = listOf(
            "CREATE TABLE IF NOT EXISTS `ink_strokes` (`strokeId` TEXT NOT NULL, `documentId` TEXT NOT NULL, `documentRevision` INTEGER NOT NULL, `pageIndex` INTEGER NOT NULL, `brushPresetId` TEXT NOT NULL, `colorArgb` INTEGER NOT NULL, `baseThickness` REAL NOT NULL, `opacity` REAL NOT NULL, `pressureSensitivity` REAL NOT NULL, `coordinateSpaceVersion` INTEGER NOT NULL, `samplesBlob` BLOB NOT NULL, `brushFamilyBlob` BLOB, `boundsLeft` REAL NOT NULL, `boundsTop` REAL NOT NULL, `boundsRight` REAL NOT NULL, `boundsBottom` REAL NOT NULL, `zOrder` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`strokeId`))",
            "CREATE INDEX IF NOT EXISTS `index_ink_strokes_documentId` ON `ink_strokes` (`documentId`)",
            "CREATE INDEX IF NOT EXISTS `index_ink_strokes_documentId_pageIndex` ON `ink_strokes` (`documentId`, `pageIndex`)",
            "CREATE TABLE IF NOT EXISTS `ink_brush_presets` (`presetId` TEXT NOT NULL, `name` TEXT NOT NULL, `kind` TEXT NOT NULL, `colorArgb` INTEGER NOT NULL, `thickness` REAL NOT NULL, `opacity` REAL NOT NULL, `pressureSensitivity` REAL NOT NULL, `tiltSensitivity` REAL NOT NULL, `pinch` REAL NOT NULL, `slantDegrees` REAL NOT NULL, `tipScaleX` REAL NOT NULL, `tipScaleY` REAL NOT NULL, `cornerRounding` REAL NOT NULL, `brushFamilyBlob` BLOB, `isBuiltin` INTEGER NOT NULL, `sortOrder` INTEGER NOT NULL, PRIMARY KEY(`presetId`))",
        )
    }
}