package com.lexpira.core.database

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import com.lexpira.core.database.entity.VocabularyReviewEntity
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReviewMigrationTest {
    @Test fun `real exported v4 schema migrates to v5 without losing vocabulary and review FK cascades`() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val file = context.getDatabasePath("review-migration.db")
        file.delete(); file.parentFile?.mkdirs()
        val schema = JSONObject(java.io.File(System.getProperty("lexpira.schemas"),
            "com.lexpira.core.database.LexpiraDatabase/4.json").readText()).getJSONObject("database")
        SQLiteDatabase.openOrCreateDatabase(file, null).use { raw ->
            val entities = schema.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i)
                raw.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", entity.getString("tableName")))
                val indices = entity.optJSONArray("indices") ?: continue
                for (j in 0 until indices.length()) raw.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", entity.getString("tableName")))
            }
            raw.execSQL("INSERT INTO vocabulary_captures VALUES ('word','bank','bank','bank','en','tr',NULL,'banka','The bank closed.',NULL,'doc',0,0,NULL,'[]','[]',NULL,'[]',100,1)")
            raw.execSQL("PRAGMA user_version = 4")
        }
        val db = Room.databaseBuilder(context, LexpiraDatabase::class.java, file.path)
            .addMigrations(*LexpiraMigrations.ALL).allowMainThreadQueries().build()
        try {
            assertEquals(1, db.vocabularyDao().count())
            db.vocabularyReviewDao().upsert(VocabularyReviewEntity("word", 12345, 6, 2))
            assertEquals(12345L, db.vocabularyReviewDao().get("word")!!.dueAt)
            db.vocabularyDao().delete("word")
            assertNull(db.vocabularyReviewDao().get("word"))
        } finally { db.close(); file.delete() }
    }
}
