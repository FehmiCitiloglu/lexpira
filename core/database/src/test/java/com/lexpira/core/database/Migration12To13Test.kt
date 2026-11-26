package com.lexpira.core.database

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.database.entity.SyncPeerStateEntity
import com.lexpira.core.database.sync.HlcTimestamp
import com.lexpira.core.database.sync.HybridLogicalClock
import com.lexpira.core.database.sync.SyncChangelogRecorder
import com.lexpira.core.database.sync.SyncEntityTypes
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
class Migration12To13Test {

    @Test
    fun `v12 exported schema migrates cleanly to v13 and exercises sync_changelog and sync_peer_state`() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val file = context.getDatabasePath("migration-12-13-test.db")
        file.delete()
        file.parentFile?.mkdirs()

        seedSchemaVersion(file, version = 12) { raw ->
            raw.execSQL(
                "INSERT INTO documents VALUES ('doc-v12','Distributed Systems','content://ds','COPIED','ds.pdf',8192,24,'application/pdf','sha256-ds',1,1000,2500,0,NULL)",
            )
            raw.execSQL(
                "INSERT INTO annotations VALUES ('ann-v12','doc-v12',1,'RESEARCH_NOTE','local',4294959449,0.6,'Hybrid Clocks','HLC preserves causality','{\"type\":\"none\"}',1500,1500,NULL,1)",
            )
            raw.execSQL(
                "INSERT INTO ai_provider_connections VALUES ('conn-1','openai','OpenAI','https://api.openai.com/v1','OPENAI_COMPATIBLE','BEARER',0,0,1,1,'gpt-4o-mini',NULL,NULL,NULL,1000,1000)",
            )
        }

        val db = Room.databaseBuilder(context, LexpiraDatabase::class.java, file.path)
            .addMigrations(*LexpiraMigrations.ALL)
            .allowMainThreadQueries()
            .build()
        try {
            db.openHelper.readableDatabase.query("PRAGMA foreign_key_check").use { cursor ->
                assertEquals("Expected zero FK violations after v12 -> v13 migration", 0, cursor.count)
            }

            // Existing v12 data preserved
            assertEquals("Distributed Systems", db.documentDao().getById("doc-v12")?.title)
            assertNotNull(db.annotationDao().withAnchors("ann-v12"))
            assertEquals(1, db.aiV2MetricsDao().allConnections().size)

            // Exercise SyncChangelogRecorder + HLC monotonicity + SyncDao
            var fakeNow = 1_700_000_000_000L
            val recorder = SyncChangelogRecorder(
                syncDao = db.syncDao(),
                timeProvider = object : TimeProvider {
                    override fun nowMillis(): Long = fakeNow
                },
                fixedDeviceId = "tab-s10-ultra",
            )
            val c1 = recorder.recordUpsert(SyncEntityTypes.ANNOTATION, "ann-v12", """{"title":"Hybrid Clocks"}""")
            val c2 = recorder.recordUpsert(SyncEntityTypes.INK_STROKE, "stroke-1", """{"strokeId":"stroke-1"}""")
            fakeNow += 50L
            val c3 = recorder.recordDelete(SyncEntityTypes.INK_STROKE, "stroke-1")

            assertTrue(c1.hlcTimestamp < c2.hlcTimestamp)
            assertTrue(c2.hlcTimestamp < c3.hlcTimestamp)
            assertTrue(HlcTimestamp.parse(c1.hlcTimestamp) < HlcTimestamp.parse(c2.hlcTimestamp))

            assertEquals(3, db.syncDao().unsyncedCount())
            assertEquals("DELETE", db.syncDao().latestForEntity(SyncEntityTypes.INK_STROKE, "stroke-1")?.operation)

            db.syncDao().markSynced(listOf(c1.changeId, c2.changeId))
            assertEquals(1, db.syncDao().unsyncedCount())

            // Exercise sync_peer_state
            db.syncDao().upsertPeer(
                SyncPeerStateEntity(
                    peerId = "webdav-primary",
                    backendType = "WEBDAV_HTTPS",
                    endpointUri = "https://cloud.university.edu/dav/TomevoSync",
                    lastSyncedAt = fakeNow,
                    lastMergedClock = c3.hlcTimestamp,
                    status = "OK",
                    lastError = null,
                    remoteCursorsJson = """{"laptop-b":{"lastLineCount":14,"lastHlc":"${c3.hlcTimestamp}"}}""",
                ),
            )
            val storedPeer = db.syncDao().peerById("webdav-primary")
            assertNotNull(storedPeer)
            assertEquals("OK", storedPeer?.status)
            assertEquals(c3.hlcTimestamp, storedPeer?.lastMergedClock)
        } finally {
            db.close()
            file.delete()
        }
    }

    @Test
    fun `full v1 to v13 migration chain upgrades cleanly with zero data loss`() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val file = context.getDatabasePath("migration-1-13-chain.db")
        file.delete()
        file.parentFile?.mkdirs()

        seedSchemaVersion(file, version = 1) { raw ->
            raw.execSQL(
                "INSERT INTO documents VALUES ('doc-v1','Original V1 Paper','content://v1','COPIED','v1.pdf',1024,5,'application/pdf','hash-v1',0,1000,1500,0,NULL)",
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
            assertEquals("Original V1 Paper", db.documentDao().getById("doc-v1")?.title)
            assertEquals(3, db.readingPositionDao().get("doc-v1")?.pageIndex)
            assertNotNull(db.pdfEditDao().originalRevision("doc-v1"))
            assertEquals("READING", db.documentMetadataDao().getByDocumentId("doc-v1")?.readingStatus)
            assertEquals(0, db.syncDao().unsyncedCount())
            assertTrue(db.syncDao().allPeers().isEmpty())

            db.openHelper.readableDatabase.query("PRAGMA foreign_key_check").use { cursor ->
                assertEquals(0, cursor.count)
            }
        } finally {
            db.close()
            file.delete()
        }
    }

    @Test
    fun `HybridLogicalClock clamps excessive future clock drift while preserving strict monotonicity`() {
        val clock = HybridLogicalClock(
            nodeId = "device-a",
            physicalClockMillis = { 1_000_000L },
        )
        val t1 = clock.tick(1_000_000L)
        val t2 = clock.tick(1_000_000L)
        assertTrue(t2 > t1)
        assertEquals(0, t1.logical)
        assertEquals(1, t2.logical)

        // Remote clock 10 years in the future should be bounded to maxFutureDriftMs (7 days default)
        val absurdRemote = HlcTimestamp(wallMillis = 999_000_000_000_000L, logical = 5, nodeId = "rogue-peer")
        val afterReceive = clock.receive(absurdRemote, nowMillis = 1_000_000L)
        assertTrue(afterReceive.wallMillis <= 1_000_000L + HlcTimestamp.DEFAULT_MAX_FUTURE_DRIFT_MS)
        val t3 = clock.tick(1_000_000L)
        assertTrue(t3 > afterReceive)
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
