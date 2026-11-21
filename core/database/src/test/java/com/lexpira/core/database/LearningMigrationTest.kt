package com.lexpira.core.database

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import com.lexpira.core.database.entity.CardSchedulingStateEntity
import com.lexpira.core.database.entity.LearningDeckEntity
import com.lexpira.core.database.entity.LearningNoteEntity
import com.lexpira.core.database.entity.ReviewEventEntity
import com.lexpira.core.database.entity.StudyCardEntity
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
class LearningMigrationTest {

    @Test
    fun `real exported v5 schema migrates cleanly to v6 preserving Phase 1-4 data and enforcing learning FKs`() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val file = context.getDatabasePath("learning-migration-5-6.db")
        file.delete()
        file.parentFile?.mkdirs()

        val schema = JSONObject(
            File(
                System.getProperty("lexpira.schemas"),
                "com.lexpira.core.database.LexpiraDatabase/5.json",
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
            // Seed Phase 1 document, Phase 4 vocabulary capture, and v5 vocabulary review.
            raw.execSQL(
                "INSERT INTO documents VALUES ('doc-1','Paper','content://paper','COPIED','paper.pdf',100,10,'application/pdf','hash-1',1,1000,1000,0,NULL)",
            )
            raw.execSQL(
                "INSERT INTO vocabulary_captures VALUES ('cap-1','retention','retention','retention','en','tr','sense-1','akılda tutma','Repeated exposure improves retention.','Tekrarlı maruz kalma akılda tutmayı geliştirir.','doc-1',1,2,NULL,'[\"koruma\"]','[\"memory\"]','/rɪˈtɛnʃən/','[]',2000,1)",
            )
            raw.execSQL(
                "INSERT INTO vocabulary_reviews VALUES ('cap-1', 5000, 1, 1, 2.5, 0, 2500)",
            )
            raw.execSQL("PRAGMA user_version = 5")
        }

        val db = Room.databaseBuilder(context, LexpiraDatabase::class.java, file.path)
            .addMigrations(*LexpiraMigrations.ALL)
            .allowMainThreadQueries()
            .build()
        try {
            // Phase 1-4 data survived intact
            assertNotNull(db.documentDao().getById("doc-1"))
            assertEquals(1, db.vocabularyDao().count())
            assertEquals(5000L, db.vocabularyReviewDao().get("cap-1")?.dueAt)

            // Phase 5 tables operate cleanly with FKs
            val deck = LearningDeckEntity(
                deckId = "deck-default",
                title = "Academic English",
                description = "Default deck",
                schedulerPresetId = "preset-fsrs6",
                documentId = "doc-1",
                academicDomain = "GENERAL_ACADEMIC",
                archived = false,
                isDefault = true,
                createdAt = 3000L,
                updatedAt = 3000L,
            )
            db.learningDeckDao().upsert(deck)

            val note = LearningNoteEntity(
                noteId = "note-1",
                sourceVocabularyCaptureId = "cap-1",
                lemma = "retention",
                normalizedLemma = "retention",
                surfaceForm = "retention",
                sourceLanguage = "en",
                targetLanguage = "tr",
                partOfSpeech = "NOUN",
                lexicalSenseId = "sense-1",
                contextualMeaning = "akılda tutma",
                alternativeMeaningsJson = "[\"koruma\"]",
                synonymsJson = "[\"memory\"]",
                sourceSentence = "Repeated exposure improves retention.",
                translatedSentence = "Tekrarlı maruz kalma akılda tutmayı geliştirir.",
                additionalExamplesJson = "[]",
                grammarNote = null,
                pronunciationIpa = "/rɪˈtɛnʃən/",
                pronunciationMetadataJson = "{}",
                documentId = "doc-1",
                documentTitleSnapshot = "Paper",
                documentRevision = 1,
                documentAnchorId = null,
                pageIndex = 2,
                academicDomain = "GENERAL_ACADEMIC",
                tagsJson = "[\"academic\"]",
                providerProvenanceJson = "[]",
                userEditedFieldsJson = "[]",
                extractionMethod = "EMBEDDED_PDF_TEXT",
                createdAt = 3000L,
                updatedAt = 3000L,
                schemaVersion = 1,
            )
            db.learningNoteDao().upsert(note)

            val card = StudyCardEntity(
                cardId = "card-1",
                learningNoteId = "note-1",
                cardType = "WORD_RECOGNITION",
                templateId = "tpl-recognition",
                deckId = "deck-default",
                siblingGroupId = "note-1",
                frontConfigJson = "{}",
                backConfigJson = "{}",
                active = true,
                suspended = false,
                buriedUntilStudyDay = null,
                createdAt = 3000L,
                updatedAt = 3000L,
            )
            db.studyCardDao().upsert(card)

            val sched = CardSchedulingStateEntity(
                cardId = "card-1",
                schedulerVersion = "FSRS-6.1.0",
                schedulerPresetId = "preset-fsrs6",
                stability = 2.3065,
                difficulty = 6.4133,
                learningStep = null,
                lastReviewAt = 3100L,
                dueAt = 3100L + 2 * 86_400_000L,
                scheduledIntervalMs = 2 * 86_400_000L,
                reviewCount = 1,
                lapseCount = 0,
                learningState = "REVIEW",
                schedulerSpecificStateJson = "{}",
                updatedAt = 3100L,
            )
            db.cardSchedulingStateDao().upsert(sched)

            val event = ReviewEventEntity(
                eventId = "evt-1",
                cardId = "card-1",
                sessionId = "sess-1",
                grade = "GOOD",
                reviewedAt = 3100L,
                studyDay = "2026-11-20",
                timeZoneId = "UTC",
                previousDueAt = 3000L,
                newDueAt = sched.dueAt,
                schedulerVersion = "FSRS-6.1.0",
                parametersVersion = "fsrs-6.1.0-default",
                previousStateSnapshotJson = "{}",
                resultingStateSnapshotJson = "{}",
                responseDurationMs = 1800L,
                undone = false,
                eventVersion = 1,
            )
            db.reviewEventDao().insert(event)

            // Deleting the source PDF or vocabulary capture MUST NOT delete the learning note!
            db.documentDao().delete("doc-1")
            db.vocabularyDao().delete("cap-1")
            assertNotNull(db.learningNoteDao().byId("note-1"))
            assertNotNull(db.studyCardDao().byId("card-1"))
            assertNotNull(db.cardSchedulingStateDao().byCardId("card-1"))
            assertEquals(1, db.reviewEventDao().forCardActive("card-1").size)

            // Deleting the learning note cascades to cards, scheduling states, and review events.
            db.learningNoteDao().delete("note-1")
            assertNull(db.studyCardDao().byId("card-1"))
            assertNull(db.cardSchedulingStateDao().byCardId("card-1"))
            assertEquals(0, db.reviewEventDao().forCardActive("card-1").size)
        } finally {
            db.close()
            file.delete()
        }
    }
}
