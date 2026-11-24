package com.lexpira.core.database

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import com.lexpira.core.database.entity.AiProviderConnectionEntity
import com.lexpira.core.database.entity.AiTaskRouteEntity
import com.lexpira.core.database.entity.AiUsageMetricsEntity
import com.lexpira.core.database.entity.ChunkEmbeddingEntity
import com.lexpira.core.database.entity.ConceptOccurrenceEntity
import com.lexpira.core.database.entity.EmbeddingProfileEntity
import com.lexpira.core.database.entity.NoteEmbeddingEntity
import com.lexpira.core.database.entity.PdfIndexStatusEntity
import com.lexpira.core.database.entity.PdfPageFtsEntity
import com.lexpira.core.database.entity.ResearchChunkEntity
import com.lexpira.core.database.entity.ResearchChunksFtsEntity
import com.lexpira.core.database.entity.ResearchConceptEntity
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
class Migration11To12Test {

    @Test
    fun `v11 exported schema migrates cleanly to v12 and exercises all 12 Phase 8 tables`() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val file = context.getDatabasePath("migration-11-12-test.db")
        file.delete()
        file.parentFile?.mkdirs()

        seedSchemaVersion(file, version = 11) { raw ->
            raw.execSQL(
                "INSERT INTO documents VALUES ('doc-rag','Attention Is All You Need','content://attn','COPIED','attn.pdf',4096,12,'application/pdf','sha256-attn',1,1000,2000,0,NULL)",
            )
            raw.execSQL(
                "INSERT INTO annotations VALUES ('ann-rag','doc-rag',1,'RESEARCH_NOTE','local',4294959449,0.5,'Self-Attention','Key mechanism','{\"type\":\"none\"}',1200,1200,NULL,1)",
            )
        }

        val db = Room.databaseBuilder(context, LexpiraDatabase::class.java, file.path)
            .addMigrations(*LexpiraMigrations.ALL)
            .allowMainThreadQueries()
            .build()
        try {
            db.openHelper.readableDatabase.query("PRAGMA foreign_key_check").use { cursor ->
                assertEquals("Expected zero FK violations after v11 -> v12 migration", 0, cursor.count)
            }

            // Existing v11 rows preserved
            assertEquals("Attention Is All You Need", db.documentDao().getById("doc-rag")?.title)
            assertNotNull(db.annotationDao().withAnchors("ann-rag"))

            // 1. pdf_page_fts & 2. pdf_index_status
            db.pdfSearchIndexDao().insertPdfPages(
                listOf(
                    PdfPageFtsEntity(
                        documentId = "doc-rag",
                        revisionId = "rev-orig-doc-rag",
                        stablePageId = "pg-doc-rag-0",
                        pageIndex = "0",
                        documentTitle = "Attention Is All You Need",
                        pageText = "Multi-head attention allows the model to jointly attend to information.",
                        sourceType = "PDF_EMBEDDED",
                    ),
                ),
            )
            db.pdfSearchIndexDao().upsertIndexStatus(
                PdfIndexStatusEntity(
                    documentId = "doc-rag",
                    revisionId = "rev-orig-doc-rag",
                    indexedPages = 12,
                    totalPages = 12,
                    chunkCount = 24,
                    status = "INDEXED",
                    lastError = null,
                    updatedAt = 5000L,
                ),
            )
            assertEquals(1, db.pdfSearchIndexDao().searchPdfPages("attention").size)
            assertEquals("INDEXED", db.pdfSearchIndexDao().statusForDocument("doc-rag")?.status)

            // 3. ai_provider_connections & 4. ai_task_routes & 12. ai_usage_metrics
            db.aiV2MetricsDao().upsertConnection(
                AiProviderConnectionEntity(
                    connectionId = "openai-work",
                    definitionId = "openai",
                    displayName = "OpenAI Work",
                    baseUrl = "https://api.openai.com/v1",
                    protocol = "OPENAI_COMPATIBLE",
                    authScheme = "BEARER",
                    isLocal = false,
                    allowCleartextLan = false,
                    enabled = true,
                    requiresApiKey = true,
                    defaultModelId = "gpt-4o-mini",
                    defaultEmbeddingModelId = "text-embedding-3-small",
                    createdAt = 5000L,
                    updatedAt = 5000L,
                ),
            )
            db.aiV2MetricsDao().upsertTaskRoute(
                AiTaskRouteEntity(
                    taskType = "DOCUMENT_QA",
                    connectionId = "openai-work",
                    modelId = "gpt-4o-mini",
                    fallbackPolicy = "DISABLED",
                    enabled = true,
                    updatedAt = 5000L,
                ),
            )
            db.aiV2MetricsDao().recordMetric(
                AiUsageMetricsEntity(
                    providerConnectionId = "openai-work",
                    modelId = "gpt-4o-mini",
                    taskType = "DOCUMENT_QA",
                    requestDurationMs = 420L,
                    timeToFirstTokenMs = 110L,
                    inputTokens = 512,
                    outputTokens = 128,
                    estimatedCostUsd = null,
                    errorType = null,
                    cancelled = false,
                    fallbackUsed = false,
                    createdAt = 5100L,
                ),
            )
            assertEquals(1, db.aiV2MetricsDao().allConnections().size)
            assertEquals(1, db.aiV2MetricsDao().allTaskRoutes().size)
            assertEquals(640, db.aiV2MetricsDao().totalTokensSince(0L))

            // 5. research_chunks & 6. research_chunks_fts
            db.researchRagDao().upsertChunks(
                listOf(
                    ResearchChunkEntity(
                        chunkId = "chk-1",
                        documentId = "doc-rag",
                        documentRevisionId = "rev-orig-doc-rag",
                        sourceType = "PDF_TEXT",
                        sourceEntityId = "page:0",
                        stablePageIdsJson = """["pg-doc-rag-0"]""",
                        pageIndicesJson = "[0]",
                        primaryPageIndex = 0,
                        sectionId = "sec-3-2",
                        headingPathJson = """["3 Model Architecture","3.2 Attention"]""",
                        text = "Scaled dot-product attention computes weights over values.",
                        textStartOffset = 0,
                        textEndOffset = 58,
                        sourceTextAnchorId = null,
                        geometryQuadsJson = "[]",
                        extractionMethod = "PDF_EMBEDDED",
                        contentHash = "hash-chk-1",
                        chunkingVersion = 1,
                        language = "en",
                        tokenEstimate = 12,
                        createdAt = 5000L,
                        updatedAt = 5000L,
                    ),
                ),
            )
            db.researchRagDao().insertChunkFts(
                listOf(
                    ResearchChunksFtsEntity(
                        chunkId = "chk-1",
                        documentId = "doc-rag",
                        sourceType = "PDF_TEXT",
                        headingText = "3 Model Architecture 3.2 Attention",
                        bodyText = "Scaled dot-product attention computes weights over values.",
                    ),
                ),
            )
            assertEquals(1, db.researchRagDao().searchChunksFts("attention").size)

            // 7. embedding_profiles, 8. chunk_embeddings, 9. note_embeddings
            db.researchRagDao().insertEmbeddingProfile(
                EmbeddingProfileEntity(
                    profileId = "prof-1",
                    providerConnectionId = "openai-work",
                    modelId = "text-embedding-3-small",
                    modelRevision = "v1",
                    dimensions = 4,
                    distanceMetric = "COSINE",
                    normalizationMethod = "L2",
                    taskEncoding = "default",
                    preprocessingVersion = 1,
                    active = true,
                    createdAt = 5000L,
                ),
            )
            db.researchRagDao().upsertChunkEmbeddings(
                listOf(
                    ChunkEmbeddingEntity(
                        embeddingId = "prof-1:chk-1",
                        profileId = "prof-1",
                        chunkId = "chk-1",
                        documentId = "doc-rag",
                        dimensions = 4,
                        vectorBlob = ByteArray(16),
                        contentHash = "hash-chk-1",
                        createdAt = 5000L,
                    ),
                ),
            )
            db.researchRagDao().upsertNoteEmbeddings(
                listOf(
                    NoteEmbeddingEntity(
                        embeddingId = "prof-1:ann-rag",
                        profileId = "prof-1",
                        annotationId = "ann-rag",
                        documentId = "doc-rag",
                        dimensions = 4,
                        vectorBlob = ByteArray(16),
                        contentHash = "hash-ann-1",
                        createdAt = 5000L,
                    ),
                ),
            )
            assertEquals(1, db.researchRagDao().chunkEmbeddingCount("prof-1"))
            assertEquals(1, db.researchRagDao().noteEmbeddingsForProfile("prof-1").size)

            // 10. research_concepts & 11. concept_occurrences
            db.researchRagDao().insertConcept(
                ResearchConceptEntity(
                    conceptId = "con-1",
                    canonicalName = "Scaled Dot-Product Attention",
                    normalizedName = "scaled dot-product attention",
                    description = "Attention weighting using scaled inner products.",
                    domainHint = "NLP",
                    extractionMethod = "AI_EXTRACTED",
                    modelProvenance = "openai-work/gpt-4o-mini",
                    reviewStatus = "UNREVIEWED",
                    createdAt = 5000L,
                    updatedAt = 5000L,
                ),
            )
            db.researchRagDao().upsertOccurrences(
                listOf(
                    ConceptOccurrenceEntity(
                        occurrenceId = "occ-1",
                        conceptId = "con-1",
                        documentId = "doc-rag",
                        documentRevisionId = "rev-orig-doc-rag",
                        stablePageId = "pg-doc-rag-0",
                        pageIndex = 0,
                        chunkId = "chk-1",
                        annotationId = "ann-rag",
                        relationType = "DEFINES",
                        evidenceQuote = "Scaled dot-product attention computes weights over values.",
                        confidence = 0.92f,
                        extractionMethod = "AI_EXTRACTED",
                        modelProvenance = "openai-work/gpt-4o-mini",
                        confirmedByUser = false,
                        createdAt = 5000L,
                    ),
                ),
            )
            assertEquals(1, db.researchRagDao().allConcepts().size)
            assertEquals(1, db.researchRagDao().occurrencesForConcept("con-1").size)

            db.openHelper.readableDatabase.query("PRAGMA foreign_key_check").use { cursor ->
                assertEquals(0, cursor.count)
            }
        } finally {
            db.close()
            file.delete()
        }
    }

    @Test
    fun `full v1 to v12 migration chain upgrades cleanly with zero data loss`() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val file = context.getDatabasePath("migration-1-12-chain.db")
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
            assertNotNull(db.pdfEditDao().originalRevision("doc-v1"))
            assertTrue(db.researchRagDao().allEmbeddingProfiles().isEmpty())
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
