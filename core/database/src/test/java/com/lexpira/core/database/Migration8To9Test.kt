package com.lexpira.core.database

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import com.lexpira.core.database.entity.AnnotationEntity
import com.lexpira.core.database.entity.FigureExcerptEntity
import com.lexpira.core.database.entity.MatrixCellEntity
import com.lexpira.core.database.entity.MatrixColumnEntity
import com.lexpira.core.database.entity.SynthesisMatrixEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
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
class Migration8To9Test {

    @Test
    fun `v8 exported schema migrates cleanly to v9 preserving annotations, anchors, comments, tags, collections and supporting standalone synthesis notes`() =
        runBlocking {
            val context = RuntimeEnvironment.getApplication()
            val file = context.getDatabasePath("migration-8-9-test.db")
            file.delete()
            file.parentFile?.mkdirs()

            seedSchemaVersion(file, version = 8) { raw ->
                raw.execSQL(
                    "INSERT INTO documents VALUES ('doc-1','Paper One','content://p1','COPIED','p1.pdf',100,12,'application/pdf','h1',1,1000,2000,0,NULL)",
                )
                raw.execSQL(
                    "INSERT INTO annotations VALUES ('ann-1','doc-1',1,'PARAGRAPH_COMMENT','local',4278190080,1.0,'Note Title','Note body','{\"type\":\"com.lexpira.core.annotation.model.AnnotationPayload.ResearchNote\",\"noteType\":\"INSIGHT\",\"payloadVersion\":1}',1500,1600,NULL,1)",
                )
                raw.execSQL(
                    "INSERT INTO text_anchors VALUES ('anc-1','ann-1','doc-1',1,0,2,2,'Quoted text','hash123','pre','suf',0,11,'[]','EMBEDDED_PDF_TEXT',1,1,1500,1500)",
                )
                raw.execSQL(
                    "INSERT INTO comment_threads VALUES ('thr-1','ann-1','cmt-1',1550,1550)",
                )
                raw.execSQL(
                    "INSERT INTO comments VALUES ('cmt-1','thr-1',NULL,'Root comment','ACTIVE',1550,1550)",
                )
                raw.execSQL(
                    "INSERT INTO tags VALUES ('tag-1','Methods','methods',NULL,1400)",
                )
                raw.execSQL(
                    "INSERT INTO annotation_tags VALUES ('ann-1','tag-1')",
                )
                raw.execSQL(
                    "INSERT INTO collections VALUES ('col-1','Thesis Lit','Core papers',1400)",
                )
                raw.execSQL(
                    "INSERT INTO collection_items VALUES ('col-1','ann-1')",
                )
            }

            val db = Room.databaseBuilder(context, LexpiraDatabase::class.java, file.path)
                .addMigrations(*LexpiraMigrations.ALL)
                .allowMainThreadQueries()
                .build()
            try {
                // Verify foreign key integrity across the database after rebuild.
                db.openHelper.readableDatabase.query("PRAGMA foreign_key_check").use { cursor ->
                    assertEquals("Expected zero FK violations after v8 -> v9 migration", 0, cursor.count)
                }

                // Existing document-anchored annotation + all dependent rows survive losslessly.
                val migrated = db.annotationDao().withAnchors("ann-1")
                assertNotNull(migrated)
                assertEquals("doc-1", migrated?.annotation?.documentId)
                assertEquals("Note Title", migrated?.annotation?.title)
                assertEquals(1, migrated?.anchors?.size)
                assertEquals("Quoted text", migrated?.anchors?.first()?.selectedText)
                assertEquals(1, db.commentDao().threadsWithCommentsForAnnotation("ann-1").size)
                assertEquals(1, db.tagDao().tagsFor("ann-1").size)
                assertEquals(1, db.collectionDao().collectionsFor("ann-1").size)

                // Standalone synthesis note with documentId = null works cleanly.
                val synth = AnnotationEntity(
                    annotationId = "synth-1",
                    documentId = null,
                    documentRevision = 0,
                    type = "SYNTHESIS_NOTE",
                    authorLocalId = "local",
                    colorArgb = 0xFF1B2A4AL,
                    opacity = 1f,
                    title = "Cross-Paper Synthesis",
                    content = "Comparing [[Note Title]] across papers.",
                    payloadJson = """{"type":"com.lexpira.core.annotation.model.AnnotationPayload.ResearchNote","noteType":"SUMMARY","payloadVersion":1}""",
                    createdAt = 5000L,
                    updatedAt = 5100L,
                    deletedAt = null,
                    annotationVersion = 1,
                )
                db.annotationDao().upsertAnnotation(synth)
                val loadedSynth = db.annotationDao().byId("synth-1")
                assertNotNull(loadedSynth)
                assertNull(loadedSynth?.documentId)
                assertEquals("SYNTHESIS_NOTE", loadedSynth?.type)

                // Standalone notes do not break observeActiveCountsByDocument().
                val counts = db.annotationDao().observeActiveCountsByDocument().first()
                assertEquals(1, counts.size)
                assertEquals("doc-1", counts.first().documentId)
                assertEquals(1, counts.first().count)

                // Figure excerpt + SET_NULL on document delete.
                db.figureExcerptDao().upsert(
                    FigureExcerptEntity(
                        excerptId = "fig-1",
                        documentId = "doc-1",
                        documentTitleSnapshot = "Paper One",
                        pageIndex = 3,
                        cropRectJson = """{"left":10.0,"top":20.0,"right":300.0,"bottom":220.0}""",
                        imageFileName = "fig-1.png",
                        caption = "Figure 3: Architecture",
                        ocrText = "Encoder Decoder",
                        createdAt = 6000L,
                    ),
                )
                assertEquals(1, db.figureExcerptDao().forDocument("doc-1").size)

                // Synthesis matrix + columns + cells + CASCADE delete.
                db.synthesisMatrixDao().upsertMatrix(
                    SynthesisMatrixEntity("mat-1", "Transformer Survey", "Key comparisons", "col-1", 7000L, 7000L),
                )
                db.synthesisMatrixDao().upsertColumn(
                    MatrixColumnEntity("col-method", "mat-1", "Methodology", 0, "TEXT"),
                )
                db.synthesisMatrixDao().upsertCell(
                    MatrixCellEntity("cell-1", "mat-1", "doc-1", "col-method", "Self-attention", """["ann-1"]""", 7100L),
                )
                assertEquals("Self-attention", db.synthesisMatrixDao().cellFor("mat-1", "doc-1", "col-method")?.content)

                // Deleting doc-1 cascades its document-bound annotation, sets figure excerpt documentId to NULL,
                // and leaves standalone synthesis note untouched!
                db.documentDao().delete("doc-1")
                assertNull(db.annotationDao().byId("ann-1"))
                assertNotNull(db.annotationDao().byId("synth-1"))
                val survivingFig = db.figureExcerptDao().byId("fig-1")
                assertNotNull(survivingFig)
                assertNull(survivingFig?.documentId)
                assertEquals("Paper One", survivingFig?.documentTitleSnapshot)

                // Deleting matrix cascades columns and cells.
                db.synthesisMatrixDao().deleteMatrix("mat-1")
                assertTrue(db.synthesisMatrixDao().columnsForMatrix("mat-1").isEmpty())
                assertTrue(db.synthesisMatrixDao().cellsForMatrix("mat-1").isEmpty())
            } finally {
                db.close()
                file.delete()
            }
        }

    @Test
    fun `full v1 to v9 migration chain upgrades cleanly and preserves v1 data alongside v9 synthesis entities`() =
        runBlocking {
            val context = RuntimeEnvironment.getApplication()
            val file = context.getDatabasePath("migration-1-9-chain.db")
            file.delete()
            file.parentFile?.mkdirs()

            seedSchemaVersion(file, version = 1) { raw ->
                raw.execSQL(
                    "INSERT INTO documents VALUES ('doc-v1','Original V1 PDF','content://v1','COPIED','v1.pdf',512,8,'application/pdf','hash-v1',0,1000,1500,0,NULL)",
                )
                raw.execSQL(
                    "INSERT INTO reading_positions VALUES ('doc-v1', 3, 0.2, 1.1, 1600)",
                )
            }

            val db = Room.databaseBuilder(context, LexpiraDatabase::class.java, file.path)
                .addMigrations(*LexpiraMigrations.ALL)
                .allowMainThreadQueries()
                .build()
            try {
                assertEquals("Original V1 PDF", db.documentDao().getById("doc-v1")?.title)
                assertEquals(3, db.readingPositionDao().get("doc-v1")?.pageIndex)

                db.annotationDao().upsertAnnotation(
                    AnnotationEntity(
                        annotationId = "synth-v9",
                        documentId = null,
                        documentRevision = 0,
                        type = "SYNTHESIS_NOTE",
                        authorLocalId = "local",
                        colorArgb = 0xFF1B2A4AL,
                        opacity = 1f,
                        title = "Standalone Synthesis",
                        content = "Synthesizing findings",
                        payloadJson = "{}",
                        createdAt = 9000L,
                        updatedAt = 9000L,
                        deletedAt = null,
                        annotationVersion = 1,
                    ),
                )
                assertEquals(1, db.annotationDao().withAnchorsStandalone(includeDeleted = false).size)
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
