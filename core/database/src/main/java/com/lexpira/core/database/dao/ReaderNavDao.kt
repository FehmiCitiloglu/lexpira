package com.lexpira.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.lexpira.core.database.entity.DocumentBookmarkEntity
import com.lexpira.core.database.entity.DocumentTocCacheEntity
import com.lexpira.core.database.entity.ReadingSessionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DocumentBookmarkDao {

    @Query("SELECT * FROM document_bookmarks WHERE documentId = :documentId ORDER BY pageIndex ASC, pageOffsetFraction ASC, createdAt ASC")
    fun observeForDocument(documentId: String): Flow<List<DocumentBookmarkEntity>>

    @Query("SELECT * FROM document_bookmarks WHERE documentId = :documentId ORDER BY pageIndex ASC, pageOffsetFraction ASC, createdAt ASC")
    suspend fun listForDocument(documentId: String): List<DocumentBookmarkEntity>

    @Query("SELECT * FROM document_bookmarks WHERE bookmarkId = :bookmarkId LIMIT 1")
    suspend fun byId(bookmarkId: String): DocumentBookmarkEntity?

    @Query("SELECT * FROM document_bookmarks WHERE documentId = :documentId AND pageIndex = :pageIndex ORDER BY createdAt ASC")
    suspend fun forDocumentPage(documentId: String, pageIndex: Int): List<DocumentBookmarkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(bookmark: DocumentBookmarkEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(bookmarks: List<DocumentBookmarkEntity>)

    @Query("SELECT * FROM document_bookmarks ORDER BY createdAt ASC")
    suspend fun all(): List<DocumentBookmarkEntity>

    @Query("DELETE FROM document_bookmarks")
    suspend fun deleteAll()

    @Query("DELETE FROM document_bookmarks WHERE bookmarkId = :bookmarkId")
    suspend fun delete(bookmarkId: String)

    @Query("DELETE FROM document_bookmarks WHERE documentId = :documentId")
    suspend fun deleteForDocument(documentId: String)
}

@Dao
interface DocumentTocCacheDao {

    @Query("SELECT * FROM document_toc_cache WHERE documentId = :documentId LIMIT 1")
    suspend fun get(documentId: String): DocumentTocCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(cache: DocumentTocCacheEntity)

    @Query("DELETE FROM document_toc_cache WHERE documentId = :documentId")
    suspend fun delete(documentId: String)
}

@Dao
interface ReadingSessionDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(session: ReadingSessionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(sessions: List<ReadingSessionEntity>)

    @Query("SELECT * FROM reading_sessions ORDER BY startedAt ASC")
    suspend fun all(): List<ReadingSessionEntity>

    @Query("DELETE FROM reading_sessions")
    suspend fun deleteAll()

    @Query("SELECT * FROM reading_sessions WHERE documentId = :documentId ORDER BY startedAt DESC")
    fun observeForDocument(documentId: String): Flow<List<ReadingSessionEntity>>

    @Query("SELECT * FROM reading_sessions WHERE documentId = :documentId ORDER BY startedAt DESC")
    suspend fun listForDocument(documentId: String): List<ReadingSessionEntity>

    @Query("SELECT * FROM reading_sessions ORDER BY startedAt DESC")
    fun observeAll(): Flow<List<ReadingSessionEntity>>

    @Query("SELECT * FROM reading_sessions ORDER BY startedAt DESC LIMIT :limit")
    suspend fun recent(limit: Int): List<ReadingSessionEntity>

    @Query("SELECT COALESCE(SUM(durationMs), 0) FROM reading_sessions WHERE documentId = :documentId")
    suspend fun totalDurationForDocument(documentId: String): Long

    @Query("DELETE FROM reading_sessions WHERE documentId = :documentId")
    suspend fun deleteForDocument(documentId: String)
}
