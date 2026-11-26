package com.lexpira.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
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
import kotlinx.coroutines.flow.Flow

/**
 * Cross-PDF full-text search index & per-document indexing status DAO.
 */
@Dao
interface PdfSearchIndexDao {

    @Insert
    suspend fun insertPdfPages(pages: List<PdfPageFtsEntity>)

    @Query("DELETE FROM pdf_page_fts WHERE documentId = :documentId")
    suspend fun deletePdfPagesForDocument(documentId: String)

    @Query("DELETE FROM pdf_page_fts")
    suspend fun clearAllPdfPages()

    @Query(
        """
        SELECT documentId, revisionId, stablePageId, pageIndex, documentTitle, pageText, sourceType
        FROM pdf_page_fts
        WHERE pdf_page_fts MATCH :ftsQuery
        LIMIT :limit
        """,
    )
    suspend fun searchPdfPages(ftsQuery: String, limit: Int = 50): List<PdfPageFtsEntity>

    @Query(
        """
        SELECT documentId, revisionId, stablePageId, pageIndex, documentTitle, pageText, sourceType
        FROM pdf_page_fts
        WHERE documentId = :documentId AND pdf_page_fts MATCH :ftsQuery
        LIMIT :limit
        """,
    )
    suspend fun searchPdfPagesInDocument(documentId: String, ftsQuery: String, limit: Int = 50): List<PdfPageFtsEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertIndexStatus(status: PdfIndexStatusEntity)

    @Query("SELECT * FROM pdf_index_status WHERE documentId = :documentId")
    suspend fun statusForDocument(documentId: String): PdfIndexStatusEntity?

    @Query("SELECT * FROM pdf_index_status ORDER BY updatedAt DESC")
    fun observeAllIndexStatuses(): Flow<List<PdfIndexStatusEntity>>

    @Query("SELECT * FROM pdf_index_status ORDER BY updatedAt DESC")
    suspend fun allIndexStatuses(): List<PdfIndexStatusEntity>

    @Query("UPDATE pdf_index_status SET status = :status, updatedAt = :updatedAt WHERE documentId = :documentId")
    suspend fun updateStatus(documentId: String, status: String, updatedAt: Long)

    @Query("DELETE FROM pdf_index_status WHERE documentId = :documentId")
    suspend fun deleteStatus(documentId: String)
}

/**
 * Hybrid RAG storage: layout-aware research chunks, FTS4 sparse index,
 * profile-isolated chunk & note embeddings, and source-backed concepts.
 */
@Dao
interface ResearchRagDao {

    // ---- Research Chunks & FTS ----

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChunks(chunks: List<ResearchChunkEntity>)

    @Query("SELECT * FROM research_chunks WHERE chunkId IN (:chunkIds)")
    suspend fun chunksByIds(chunkIds: List<String>): List<ResearchChunkEntity>

    @Query("SELECT * FROM research_chunks WHERE chunkId = :chunkId")
    suspend fun chunkById(chunkId: String): ResearchChunkEntity?

    @Query("SELECT * FROM research_chunks WHERE documentId = :documentId ORDER BY primaryPageIndex ASC, textStartOffset ASC")
    suspend fun chunksForDocument(documentId: String): List<ResearchChunkEntity>

    @Query(
        """
        SELECT * FROM research_chunks
        WHERE documentId = :documentId
          AND primaryPageIndex BETWEEN :startPage AND :endPage
        ORDER BY primaryPageIndex ASC, textStartOffset ASC
        """,
    )
    suspend fun chunksForDocumentInPageRange(
        documentId: String,
        startPage: Int,
        endPage: Int,
    ): List<ResearchChunkEntity>

    @Query("SELECT * FROM research_chunks WHERE documentId IN (:documentIds) ORDER BY documentId ASC, primaryPageIndex ASC, textStartOffset ASC")
    suspend fun chunksForDocuments(documentIds: List<String>): List<ResearchChunkEntity>

    @Query("SELECT * FROM research_chunks WHERE sourceType IN (:sourceTypes) ORDER BY updatedAt DESC LIMIT :limit")
    suspend fun chunksBySourceTypes(sourceTypes: List<String>, limit: Int = 500): List<ResearchChunkEntity>

    @Query("SELECT COUNT(*) FROM research_chunks WHERE documentId = :documentId")
    suspend fun chunkCountForDocument(documentId: String): Int

    @Query("SELECT COUNT(*) FROM research_chunks")
    suspend fun totalChunkCount(): Int

    @Query("DELETE FROM research_chunks WHERE documentId = :documentId")
    suspend fun deleteChunksForDocument(documentId: String)

    @Query("DELETE FROM research_chunks WHERE documentId = :documentId AND sourceType IN (:sourceTypes)")
    suspend fun deleteChunksForDocumentBySourceTypes(documentId: String, sourceTypes: List<String>)

    @Query("DELETE FROM research_chunks WHERE sourceEntityId = :sourceEntityId")
    suspend fun deleteChunksForSourceEntity(sourceEntityId: String)

    @Insert
    suspend fun insertChunkFts(entries: List<ResearchChunksFtsEntity>)

    @Query("DELETE FROM research_chunks_fts WHERE documentId = :documentId")
    suspend fun deleteChunkFtsForDocument(documentId: String)

    @Query("DELETE FROM research_chunks_fts WHERE chunkId = :chunkId")
    suspend fun deleteChunkFtsById(chunkId: String)

    @Query("DELETE FROM research_chunks_fts")
    suspend fun clearAllChunkFts()

    @Query(
        """
        SELECT chunkId, documentId, sourceType, headingText, bodyText
        FROM research_chunks_fts
        WHERE research_chunks_fts MATCH :ftsQuery
        LIMIT :limit
        """,
    )
    suspend fun searchChunksFts(ftsQuery: String, limit: Int = 80): List<ResearchChunksFtsEntity>

    @Query(
        """
        SELECT chunkId, documentId, sourceType, headingText, bodyText
        FROM research_chunks_fts
        WHERE documentId IN (:documentIds) AND research_chunks_fts MATCH :ftsQuery
        LIMIT :limit
        """,
    )
    suspend fun searchChunksFtsInDocuments(
        documentIds: List<String>,
        ftsQuery: String,
        limit: Int = 80,
    ): List<ResearchChunksFtsEntity>

    // ---- Embedding Profiles & Vectors ----

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertEmbeddingProfile(profile: EmbeddingProfileEntity)

    @Update
    suspend fun updateEmbeddingProfile(profile: EmbeddingProfileEntity)

    @Query("SELECT * FROM embedding_profiles WHERE profileId = :profileId")
    suspend fun embeddingProfile(profileId: String): EmbeddingProfileEntity?

    @Query("SELECT * FROM embedding_profiles WHERE active = 1 LIMIT 1")
    suspend fun activeEmbeddingProfile(): EmbeddingProfileEntity?

    @Query("SELECT * FROM embedding_profiles ORDER BY createdAt DESC")
    suspend fun allEmbeddingProfiles(): List<EmbeddingProfileEntity>

    @Query("UPDATE embedding_profiles SET active = 0")
    suspend fun deactivateAllEmbeddingProfiles()

    @Query("UPDATE embedding_profiles SET active = 1 WHERE profileId = :profileId")
    suspend fun activateEmbeddingProfile(profileId: String)

    @Query("DELETE FROM embedding_profiles WHERE profileId = :profileId")
    suspend fun deleteEmbeddingProfile(profileId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChunkEmbeddings(embeddings: List<ChunkEmbeddingEntity>)

    @Query("SELECT * FROM chunk_embeddings WHERE profileId = :profileId")
    suspend fun chunkEmbeddingsForProfile(profileId: String): List<ChunkEmbeddingEntity>

    @Query("SELECT * FROM chunk_embeddings WHERE profileId = :profileId AND documentId IN (:documentIds)")
    suspend fun chunkEmbeddingsForProfileAndDocuments(
        profileId: String,
        documentIds: List<String>,
    ): List<ChunkEmbeddingEntity>

    @Query("SELECT chunkId FROM chunk_embeddings WHERE profileId = :profileId AND documentId = :documentId")
    suspend fun embeddedChunkIds(profileId: String, documentId: String): List<String>

    @Query("SELECT COUNT(*) FROM chunk_embeddings WHERE profileId = :profileId")
    suspend fun chunkEmbeddingCount(profileId: String): Int

    @Query("DELETE FROM chunk_embeddings WHERE profileId = :profileId AND documentId = :documentId")
    suspend fun deleteChunkEmbeddingsForDocument(profileId: String, documentId: String)

    @Query("DELETE FROM chunk_embeddings WHERE profileId = :profileId")
    suspend fun deleteChunkEmbeddingsForProfile(profileId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNoteEmbeddings(embeddings: List<NoteEmbeddingEntity>)

    @Query("SELECT * FROM note_embeddings WHERE profileId = :profileId")
    suspend fun noteEmbeddingsForProfile(profileId: String): List<NoteEmbeddingEntity>

    @Query("DELETE FROM note_embeddings WHERE annotationId = :annotationId")
    suspend fun deleteNoteEmbeddingsForAnnotation(annotationId: String)

    // ---- Semantic Research Concepts & Occurrences ----

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertConcept(concept: ResearchConceptEntity)

    @Update
    suspend fun updateConcept(concept: ResearchConceptEntity)

    @Query("SELECT * FROM research_concepts WHERE normalizedName = :normalizedName LIMIT 1")
    suspend fun conceptByNormalizedName(normalizedName: String): ResearchConceptEntity?

    @Query("SELECT * FROM research_concepts WHERE conceptId = :conceptId")
    suspend fun conceptById(conceptId: String): ResearchConceptEntity?

    @Query("SELECT * FROM research_concepts ORDER BY updatedAt DESC")
    fun observeAllConcepts(): Flow<List<ResearchConceptEntity>>

    @Query("SELECT * FROM research_concepts ORDER BY updatedAt DESC")
    suspend fun allConcepts(): List<ResearchConceptEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConcept(concept: ResearchConceptEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConcepts(concepts: List<ResearchConceptEntity>)

    @Query("SELECT * FROM concept_occurrences ORDER BY createdAt ASC")
    suspend fun allOccurrences(): List<ConceptOccurrenceEntity>

    @Query("DELETE FROM research_concepts")
    suspend fun deleteAllConcepts()

    @Query("DELETE FROM research_concepts WHERE conceptId = :conceptId")
    suspend fun deleteConcept(conceptId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOccurrences(occurrences: List<ConceptOccurrenceEntity>)

    @Query("SELECT * FROM concept_occurrences WHERE conceptId = :conceptId ORDER BY createdAt DESC")
    suspend fun occurrencesForConcept(conceptId: String): List<ConceptOccurrenceEntity>

    @Query("SELECT * FROM concept_occurrences WHERE documentId = :documentId ORDER BY pageIndex ASC")
    suspend fun occurrencesForDocument(documentId: String): List<ConceptOccurrenceEntity>

    @Query("SELECT * FROM concept_occurrences WHERE annotationId = :annotationId")
    suspend fun occurrencesForAnnotation(annotationId: String): List<ConceptOccurrenceEntity>

    @Query("DELETE FROM concept_occurrences WHERE occurrenceId = :occurrenceId")
    suspend fun deleteOccurrence(occurrenceId: String)

    @Query("SELECT annotationId FROM annotation_tags WHERE tagId IN (:tagIds)")
    suspend fun annotationIdsWithTags(tagIds: List<String>): List<String>

    @Query("SELECT annotationId FROM collection_items WHERE collectionId = :collectionId")
    suspend fun annotationIdsInCollection(collectionId: String): List<String>
}

/**
 * Multi-provider AI connections, per-task routes, and per-task usage/TTFT observability DAO.
 */
@Dao
interface AiV2MetricsDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConnection(connection: AiProviderConnectionEntity)

    @Query("SELECT * FROM ai_provider_connections ORDER BY displayName ASC")
    fun observeConnections(): Flow<List<AiProviderConnectionEntity>>

    @Query("SELECT * FROM ai_provider_connections ORDER BY displayName ASC")
    suspend fun allConnections(): List<AiProviderConnectionEntity>

    @Query("DELETE FROM ai_provider_connections WHERE connectionId = :connectionId")
    suspend fun deleteConnection(connectionId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTaskRoute(route: AiTaskRouteEntity)

    @Query("SELECT * FROM ai_task_routes")
    suspend fun allTaskRoutes(): List<AiTaskRouteEntity>

    @Query("DELETE FROM ai_task_routes WHERE taskType = :taskType")
    suspend fun deleteTaskRoute(taskType: String)

    @Insert
    suspend fun recordMetric(metric: AiUsageMetricsEntity)

    @Query("SELECT * FROM ai_usage_metrics ORDER BY createdAt DESC LIMIT :limit")
    suspend fun recentMetrics(limit: Int = 100): List<AiUsageMetricsEntity>

    @Query("SELECT * FROM ai_usage_metrics WHERE providerConnectionId = :providerConnectionId ORDER BY createdAt DESC LIMIT :limit")
    suspend fun metricsForProvider(providerConnectionId: String, limit: Int = 50): List<AiUsageMetricsEntity>

    @Query("SELECT COALESCE(SUM(COALESCE(inputTokens, 0) + COALESCE(outputTokens, 0)), 0) FROM ai_usage_metrics WHERE createdAt >= :sinceMillis")
    suspend fun totalTokensSince(sinceMillis: Long): Int

    @Query("SELECT AVG(requestDurationMs) FROM ai_usage_metrics WHERE providerConnectionId = :providerConnectionId AND errorType IS NULL AND cancelled = 0")
    suspend fun averageLatencyForProvider(providerConnectionId: String): Double?

    @Query("SELECT * FROM ai_provider_connections WHERE connectionId = :connectionId LIMIT 1")
    suspend fun connectionById(connectionId: String): AiProviderConnectionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConnections(connections: List<AiProviderConnectionEntity>)

    @Query("DELETE FROM ai_provider_connections")
    suspend fun deleteAllConnections()

    @Query("SELECT * FROM ai_task_routes WHERE taskType = :taskType LIMIT 1")
    suspend fun taskRouteByType(taskType: String): AiTaskRouteEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTaskRoutes(routes: List<AiTaskRouteEntity>)

    @Query("DELETE FROM ai_task_routes")
    suspend fun deleteAllTaskRoutes()

    @Query("DELETE FROM ai_usage_metrics")
    suspend fun clearAllMetrics()
}
