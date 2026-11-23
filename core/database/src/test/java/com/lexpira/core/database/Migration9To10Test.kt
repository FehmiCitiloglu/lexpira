package com.lexpira.core.database

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import com.lexpira.core.database.entity.IncrementalReadingItemEntity
import com.lexpira.core.database.entity.LearningNoteEntity
import com.lexpira.core.database.entity.LearningNoteTagEntity
import com.lexpira.core.database.entity.TagEntity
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
class Migration9To10Test {

    @Test
    fun `v9 exported schema migrates cleanly to v10 preserving tagsJson into unified tags and learning_note_tags`() =
        runBlocking {
            val context = RuntimeEnvironment.getApplication()
            val file = context.getDatabasePath("migration-9-10-test.db")
            file.delete()
            file.parentFile?.mkdirs()

            seedSchemaVersion(file, version = 9) { raw ->
                raw.execSQL(
                    "INSERT INTO documents VALUES ('doc-1','ML Survey','content://ml','COPIED','ml.pdf',2048,24,'application/pdf','h-ml',1,1000,2000,0,NULL)",
                )
                // Existing research tag to verify case-insensitive deduplication with learning_notes.tagsJson
                raw.execSQL(
                    "INSERT INTO tags VALUES ('tag-existing-ml','Machine Learning','machine learning',4280391411,1500)",
                )
                raw.execSQL(
                    """
                    INSERT INTO learning_notes (
                        noteId, sourceVocabularyCaptureId, lemma, normalizedLemma, surfaceForm,
                        sourceLanguage, targetLanguage, partOfSpeech, lexicalSenseId, contextualMeaning,
                        alternativeMeaningsJson, synonymsJson, sourceSentence, translatedSentence,
                        additionalExamplesJson, grammarNote, pronunciationIpa, pronunciationMetadataJson,
                        documentId, documentTitleSnapshot, documentRevision, documentAnchorId, pageIndex,
                        academicDomain, tagsJson, providerProvenanceJson, userEditedFieldsJson,
                        extractionMethod, createdAt, updatedAt, schemaVersion
                    ) VALUES (
                        'note-v9','cap-1','gradient','gradient','gradients',
                        'en','tr','NOUN','sense-g','eğim / gradyan',
                        '[]','["slope"]','Gradients vanish in deep networks.','Derin ağlarda gradyanlar kaybolur.',
                        '[]',NULL,NULL,'{}',
                        'doc-1','ML Survey',1,NULL,4,
                        'COMPUTER_SCIENCE','["Machine Learning","  Optimization  ","Deep   Nets"]','[]','[]',
                        'EMBEDDED_PDF_TEXT',3000,3500,1
                    )
                    """.trimIndent(),
                )
            }

            val db = Room.databaseBuilder(context, LexpiraDatabase::class.java, file.path)
                .addMigrations(*LexpiraMigrations.ALL)
                .allowMainThreadQueries()
                .build()
            try {
                // Zero FK violations after migration
                db.openHelper.readableDatabase.query("PRAGMA foreign_key_check").use { cursor ->
                    assertEquals("Expected zero FK violations after v9 -> v10 migration", 0, cursor.count)
                }

                // Existing learning note survived with default v10 fields
                val migratedNote = db.learningNoteDao().byId("note-v9")
                assertNotNull(migratedNote)
                assertEquals("VOCABULARY", migratedNote?.noteKind)
                assertNull(migratedNote?.promptFront)
                assertNull(migratedNote?.answerBack)
                assertNull(migratedNote?.formulaLatex)
                assertNull(migratedNote?.imageExcerptId)
                assertEquals("[]", migratedNote?.occlusionMasksJson)
                assertNull(migratedNote?.sourceAnnotationId)

                // Existing tagsJson entries migrated losslessly into `tags` + `learning_note_tags`,
                // reusing existing tag 'tag-existing-ml' without duplicating it.
                val migratedTags = db.learningNoteTagDao().tagsForNote("note-v9")
                assertEquals(3, migratedTags.size)
                assertEquals(
                    setOf("machine learning", "optimization", "deep nets"),
                    migratedTags.map { it.normalizedName }.toSet(),
                )
                assertTrue(migratedTags.any { it.tagId == "tag-existing-ml" })
                assertEquals(3, db.tagDao().all().size)

                // Non-lexical v10 learning note (IMAGE_OCCLUSION) + unified tag FK CASCADE behavior
                val occlusionNote = LearningNoteEntity(
                    noteId = "note-occ-1",
                    sourceVocabularyCaptureId = null,
                    lemma = "Transformer Architecture",
                    normalizedLemma = "transformer architecture",
                    surfaceForm = "Transformer Architecture",
                    sourceLanguage = "en",
                    targetLanguage = "en",
                    partOfSpeech = null,
                    lexicalSenseId = null,
                    contextualMeaning = "Identify masked encoder/decoder blocks",
                    alternativeMeaningsJson = "[]",
                    synonymsJson = "[]",
                    sourceSentence = "Figure 1: The Transformer model architecture.",
                    translatedSentence = null,
                    additionalExamplesJson = "[]",
                    grammarNote = null,
                    pronunciationIpa = null,
                    pronunciationMetadataJson = "{}",
                    documentId = "doc-1",
                    documentTitleSnapshot = "ML Survey",
                    documentRevision = 1,
                    documentAnchorId = null,
                    pageIndex = 2,
                    academicDomain = "COMPUTER_SCIENCE",
                    tagsJson = "[\"architecture\"]",
                    providerProvenanceJson = "[]",
                    userEditedFieldsJson = "[]",
                    extractionMethod = "MANUAL",
                    createdAt = 5000L,
                    updatedAt = 5000L,
                    schemaVersion = 2,
                    noteKind = "IMAGE_OCCLUSION",
                    promptFront = "Name the masked block",
                    answerBack = "Multi-Head Attention",
                    formulaLatex = null,
                    imageExcerptId = "fig-1",
                    occlusionMasksJson = """[{"id":"m1","x":0.1,"y":0.2,"width":0.3,"height":0.15,"label":"Multi-Head Attention","groupId":"g1"}]""",
                    sourceAnnotationId = "ann-fig-1",
                )
                db.learningNoteDao().upsert(occlusionNote)
                val loadedOcc = db.learningNoteDao().byId("note-occ-1")
                assertNotNull(loadedOcc)
                assertEquals("IMAGE_OCCLUSION", loadedOcc?.noteKind)
                assertEquals("fig-1", loadedOcc?.imageExcerptId)
                assertEquals("ann-fig-1", loadedOcc?.sourceAnnotationId)

                // Deleting a tag removes only learning_note_tags row, NOT learning_notes row!
                db.tagDao().insert(TagEntity("tag-temp", "Temp", "temp", null, 5100L))
                db.learningNoteTagDao().assign(LearningNoteTagEntity("note-occ-1", "tag-temp"))
                assertEquals(1, db.learningNoteTagDao().tagsForNote("note-occ-1").size)
                db.tagDao().delete("tag-temp")
                assertEquals(0, db.learningNoteTagDao().tagsForNote("note-occ-1").size)
                assertNotNull(db.learningNoteDao().byId("note-occ-1"))

                // Incremental reading table operates cleanly
                db.incrementalReadingDao().upsert(
                    IncrementalReadingItemEntity(
                        itemId = "ir-1",
                        documentId = "doc-1",
                        documentTitleSnapshot = "ML Survey",
                        annotationId = "ann-q-1",
                        pageIndex = 5,
                        excerptText = "Self-attention has O(n^2) complexity in sequence length.",
                        priority = 85,
                        stability = 1.5,
                        difficulty = 5.0,
                        dueAt = 6000L,
                        lastReviewedAt = null,
                        status = "ACTIVE",
                        createdAt = 5500L,
                    ),
                )
                assertEquals(1, db.incrementalReadingDao().countDue(6500L))
                assertEquals("ir-1", db.incrementalReadingDao().byAnnotationId("ann-q-1")?.itemId)
            } finally {
                db.close()
                file.delete()
            }
        }

    @Test
    fun `full v1 to v10 migration chain upgrades cleanly preserving v1 data alongside v10 tables`() =
        runBlocking {
            val context = RuntimeEnvironment.getApplication()
            val file = context.getDatabasePath("migration-1-10-chain.db")
            file.delete()
            file.parentFile?.mkdirs()

            seedSchemaVersion(file, version = 1) { raw ->
                raw.execSQL(
                    "INSERT INTO documents VALUES ('doc-v1','Original V1 PDF','content://v1','COPIED','v1.pdf',512,8,'application/pdf','hash-v1',0,1000,1500,0,NULL)",
                )
                raw.execSQL(
                    "INSERT INTO reading_positions VALUES ('doc-v1', 3, 0.25, 1.2, 1600)",
                )
            }

            val db = Room.databaseBuilder(context, LexpiraDatabase::class.java, file.path)
                .addMigrations(*LexpiraMigrations.ALL)
                .allowMainThreadQueries()
                .build()
            try {
                assertEquals("Original V1 PDF", db.documentDao().getById("doc-v1")?.title)
                assertEquals(3, db.readingPositionDao().get("doc-v1")?.pageIndex)

                db.incrementalReadingDao().upsert(
                    IncrementalReadingItemEntity(
                        itemId = "ir-v10",
                        documentId = "doc-v1",
                        documentTitleSnapshot = "Original V1 PDF",
                        annotationId = null,
                        pageIndex = 3,
                        excerptText = "Key passage from V1 PDF",
                        priority = 70,
                        stability = 1.0,
                        difficulty = 5.0,
                        dueAt = 2000L,
                        lastReviewedAt = null,
                        status = "ACTIVE",
                        createdAt = 2000L,
                    ),
                )
                assertEquals(1, db.incrementalReadingDao().all().size)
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
                    raw.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", tableName))
                }
            }
            seedBlock(raw)
            raw.execSQL("PRAGMA user_version = $version")
        }
    }
}
