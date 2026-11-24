package com.lexpira.core.database

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import com.lexpira.core.database.entity.DocumentPageIdentityEntity
import com.lexpira.core.database.entity.DocumentRevisionEntity
import com.lexpira.core.database.entity.ImportedPdfAnnotationEntity
import com.lexpira.core.database.entity.OcrPageCacheEntity
import com.lexpira.core.database.entity.PdfEditSessionEntity
import com.lexpira.core.database.entity.PdfPendingOperationEntity
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Migration10To11Test {

    @Test
    fun `v10 exported schema migrates cleanly to v11 backfilling ORIGINAL revision and stable page identities`() =
        runBlocking {
            val context = RuntimeEnvironment.getApplication()
            val file = context.getDatabasePath("migration-10-11-test.db")
            file.delete()
            file.parentFile?.mkdirs()

            seedSchemaVersion(file, version = 10) { raw ->
                raw.execSQL(
                    "INSERT INTO documents VALUES ('doc-ml','Deep Learning','content://dl','COPIED','dl.pdf',4096,5,'application/pdf','sha256-dl',2,1000,2000,0,NULL)",
                )
                raw.execSQL(
                    "INSERT INTO annotations VALUES ('ann-1','doc-ml',2,'TEXT_HIGHLIGHT','local',4294959449,0.5,'Title','Body','{\"type\":\"none\"}',1200,1200,NULL,1)",
                )
            }

            val db = Room.databaseBuilder(context, LexpiraDatabase::class.java, file.path)
                .addMigrations(*LexpiraMigrations.ALL)
                .allowMainThreadQueries()
                .build()
            try {
                db.openHelper.readableDatabase.query("PRAGMA foreign_key_check").use { cursor ->
                    assertEquals("Expected zero FK violations after v10 -> v11 migration", 0, cursor.count)
                }

                // Backfilled ORIGINAL revision and 5 stable page identities
                val origRev = db.pdfEditDao().originalRevision("doc-ml")
                assertNotNull(origRev)
                assertEquals("rev-orig-doc-ml", origRev!!.revisionId)
                assertEquals(2, origRev.revisionNumber)
                assertEquals("sha256-dl", origRev.sourceFingerprint)
                assertEquals("ORIGINAL", origRev.revisionState)

                val pageIdentities = db.pdfEditDao().activePageIdentities("doc-ml", origRev.revisionId)
                assertEquals(5, pageIdentities.size)
                assertEquals((0..4).toList(), pageIdentities.map { it.currentPageIndex })
                assertEquals("pg-doc-ml-0", pageIdentities.first().stablePageId)

                // Existing annotations survived untouched
                assertNotNull(db.annotationDao().withAnchors("ann-1"))

                // Exercise all 6 new Phase 7 tables
                val workingRev = DocumentRevisionEntity(
                    revisionId = "rev-work-1",
                    documentId = "doc-ml",
                    parentRevisionId = origRev.revisionId,
                    revisionNumber = 3,
                    sourceFingerprint = "sha256-dl",
                    outputFingerprint = null,
                    operationSummary = "Rotate page 1 + add FreeText",
                    pageIdentityMapJson = "{}",
                    workingFileName = "revisions/doc-ml/work-1.pdf",
                    exportLocation = null,
                    revisionState = "WORKING",
                    createdAt = 3000L,
                )
                db.pdfEditDao().upsertRevision(workingRev)
                db.pdfEditDao().upsertPageIdentities(
                    listOf(
                        DocumentPageIdentityEntity(
                            identityId = "rev-work-1:pg-doc-ml-0",
                            documentId = "doc-ml",
                            revisionId = "rev-work-1",
                            stablePageId = "pg-doc-ml-0",
                            currentPageIndex = 0,
                            sourcePageId = "pg-doc-ml-0",
                            sourceDocumentId = "doc-ml",
                            pageFingerprint = "fp0",
                            rotationDegrees = 90,
                            deleted = false,
                        ),
                    ),
                )

                val session = PdfEditSessionEntity(
                    sessionId = "sess-1",
                    documentId = "doc-ml",
                    sourceRevisionId = origRev.revisionId,
                    workingRevisionId = workingRev.revisionId,
                    workingFileName = "revisions/doc-ml/work-1.pdf",
                    dirty = true,
                    state = "ACTIVE",
                    createdAt = 3000L,
                    updatedAt = 3100L,
                )
                db.pdfEditDao().upsertSession(session)
                db.pdfEditDao().upsertPendingOperation(
                    PdfPendingOperationEntity(
                        operationId = "op-1",
                        sessionId = "sess-1",
                        sequenceNumber = 0,
                        operationType = "RotatePage",
                        targetRevisionId = workingRev.revisionId,
                        targetStablePageId = "pg-doc-ml-0",
                        payloadJson = """{"deltaDegrees":90}""",
                        undoPayloadJson = """{"deltaDegrees":-90}""",
                        status = "APPLIED",
                        errorMessage = null,
                        createdAt = 3050L,
                    ),
                )

                val imported = ImportedPdfAnnotationEntity(
                    importId = "imp-1",
                    documentId = "doc-ml",
                    revisionId = origRev.revisionId,
                    pdfAnnotationName = "acrobat-ann-42",
                    pdfFingerprint = "fp-acrobat-42",
                    pdfSubtype = "Highlight",
                    pageIndex = 1,
                    stablePageId = "pg-doc-ml-1",
                    lexpiraAnnotationId = "ann-1",
                    lexpiraInkStrokeId = null,
                    portability = "FULLY_PORTABLE",
                    preservedRaw = false,
                    importedAt = 3200L,
                )
                val firstInsert = db.pdfEditDao().insertImportedAnnotation(imported)
                val dupInsert = db.pdfEditDao().insertImportedAnnotation(imported.copy(importId = "imp-dup"))
                assertTrue(firstInsert > 0L)
                assertEquals(-1L, dupInsert) // Unique (documentId, pdfFingerprint) prevents duplicate imports

                db.pdfEditDao().upsertOcrPage(
                    OcrPageCacheEntity(
                        cacheKey = "doc-ml:rev-orig-doc-ml:0:en",
                        documentId = "doc-ml",
                        revisionId = origRev.revisionId,
                        stablePageId = "pg-doc-ml-0",
                        pageIndex = 0,
                        languageTag = "en",
                        extractedText = "Abstract text from scan",
                        wordsJson = "[]",
                        averageConfidence = 0.94f,
                        readingOrderMode = "TWO_COLUMN",
                        userCorrected = false,
                        updatedAt = 3300L,
                    ),
                )

                assertEquals(1, db.pdfEditDao().recoverableSessions("doc-ml").size)
                assertEquals(1, db.pdfEditDao().operationsForSession("sess-1").size)
                assertEquals(1, db.pdfEditDao().importedAnnotationsForDocument("doc-ml").size)
                assertEquals("Abstract text from scan", db.pdfEditDao().ocrPage("doc-ml", origRev.revisionId, 0)?.extractedText)
            } finally {
                db.close()
                file.delete()
            }
        }

    @Test
    fun `full v1 to v11 migration chain upgrades cleanly preserving v1 data and backfilling v11 revisions`() =
        runBlocking {
            val context = RuntimeEnvironment.getApplication()
            val file = context.getDatabasePath("migration-1-11-chain.db")
            file.delete()
            file.parentFile?.mkdirs()

            seedSchemaVersion(file, version = 1) { raw ->
                raw.execSQL(
                    "INSERT INTO documents VALUES ('doc-v1','Original V1 PDF','content://v1','COPIED','v1.pdf',512,3,'application/pdf','hash-v1',0,1000,1500,0,NULL)",
                )
                raw.execSQL(
                    "INSERT INTO reading_positions VALUES ('doc-v1', 2, 0.4, 1.1, 1600)",
                )
            }

            val db = Room.databaseBuilder(context, LexpiraDatabase::class.java, file.path)
                .addMigrations(*LexpiraMigrations.ALL)
                .allowMainThreadQueries()
                .build()
            try {
                assertEquals("Original V1 PDF", db.documentDao().getById("doc-v1")?.title)
                assertEquals(2, db.readingPositionDao().get("doc-v1")?.pageIndex)

                val origRev = db.pdfEditDao().originalRevision("doc-v1")
                assertNotNull(origRev)
                assertEquals(3, db.pdfEditDao().activePageIdentities("doc-v1", origRev!!.revisionId).size)

                db.openHelper.readableDatabase.query("PRAGMA foreign_key_check").use { cursor ->
                    assertEquals(0, cursor.count)
                }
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
                    val idx = indices.getJSONObject(j)
                    raw.execSQL(idx.getString("createSql").replace("\${TABLE_NAME}", tableName))
                }
            }
            val views = schema.optJSONArray("views")
            if (views != null) {
                for (i in 0 until views.length()) {
                    raw.execSQL(views.getJSONObject(i).getString("createSql"))
                }
            }
            raw.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            raw.execSQL(
                "INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '${schema.getString("identityHash")}')",
            )
            seedBlock(raw)
            raw.version = version
        }
    }
}
