package com.lexpira.core.database.dao

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Update
import com.lexpira.core.database.entity.DocumentAnchorEntity
import com.lexpira.core.database.entity.DocumentEntity
import com.lexpira.core.database.entity.ReadingPositionEntity
import kotlinx.coroutines.flow.Flow

data class DocumentWithPosition(
    @Embedded val document: DocumentEntity,
    @Relation(parentColumn = "documentId", entityColumn = "documentId")
    val position: ReadingPositionEntity?,
)

@Dao
interface DocumentDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(document: DocumentEntity)

    @Update
    suspend fun update(document: DocumentEntity)

    @Query("SELECT * FROM documents WHERE documentId = :documentId")
    suspend fun getById(documentId: String): DocumentEntity?

    @Query("SELECT * FROM documents WHERE documentId = :documentId")
    fun observeById(documentId: String): Flow<DocumentEntity?>

    @Query("SELECT * FROM documents ORDER BY lastOpenedAt DESC")
    fun observeAllByRecent(): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents ORDER BY title COLLATE NOCASE ASC")
    fun observeAllByTitleAsc(): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents ORDER BY title COLLATE NOCASE DESC")
    fun observeAllByTitleDesc(): Flow<List<DocumentEntity>>

    @Query("UPDATE documents SET lastOpenedAt = :timestamp WHERE documentId = :documentId")
    suspend fun touchOpened(documentId: String, timestamp: Long)

    @Query("UPDATE documents SET title = :title WHERE documentId = :documentId")
    suspend fun rename(documentId: String, title: String)

    @Query("UPDATE documents SET appearanceOverrideId = :appearanceId WHERE documentId = :documentId")
    suspend fun setAppearanceOverride(documentId: String, appearanceId: String?)

    @Query("UPDATE documents SET accessRevoked = :revoked WHERE documentId = :documentId")
    suspend fun setAccessRevoked(documentId: String, revoked: Boolean)

    @Query("SELECT * FROM documents ORDER BY addedAt ASC")
    suspend fun all(): List<DocumentEntity>

    @Query("DELETE FROM documents")
    suspend fun deleteAll()

    @Query("DELETE FROM documents WHERE documentId = :documentId")
    suspend fun delete(documentId: String)

    @Query("SELECT * FROM documents WHERE title LIKE '%' || :query || '%' COLLATE NOCASE")
    fun searchByTitle(query: String): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents WHERE contentHash = :contentHash LIMIT 1")
    suspend fun getByContentHash(contentHash: String): DocumentEntity?

    @Query("SELECT * FROM documents WHERE sourceUri = :sourceUri LIMIT 1")
    suspend fun getBySourceUri(sourceUri: String): DocumentEntity?

    @Transaction
    @Query("SELECT * FROM documents ORDER BY lastOpenedAt DESC")
    fun observeAllWithPositionByRecent(): Flow<List<DocumentWithPosition>>

    @Transaction
    @Query("SELECT * FROM documents ORDER BY title COLLATE NOCASE ASC")
    fun observeAllWithPositionByTitleAsc(): Flow<List<DocumentWithPosition>>

    @Transaction
    @Query("SELECT * FROM documents ORDER BY title COLLATE NOCASE DESC")
    fun observeAllWithPositionByTitleDesc(): Flow<List<DocumentWithPosition>>

    @Transaction
    @Query(
        """
        SELECT d.* FROM documents d
        LEFT JOIN reading_positions p ON d.documentId = p.documentId
        ORDER BY
            CASE WHEN d.pageCount > 0 THEN (COALESCE(p.pageIndex, 0) + COALESCE(p.pageOffsetFraction, 0.0)) * 1.0 / d.pageCount ELSE 0.0 END DESC,
            d.lastOpenedAt DESC
        """
    )
    fun observeAllWithPositionByProgressDesc(): Flow<List<DocumentWithPosition>>

    @Transaction
    @Query(
        """
        SELECT d.* FROM documents d
        LEFT JOIN reading_positions p ON d.documentId = p.documentId
        WHERE d.title LIKE '%' || :query || '%' COLLATE NOCASE
        ORDER BY d.lastOpenedAt DESC
        """
    )
    fun searchWithPositionByRecent(query: String): Flow<List<DocumentWithPosition>>

    @Transaction
    @Query(
        """
        SELECT d.* FROM documents d
        LEFT JOIN reading_positions p ON d.documentId = p.documentId
        WHERE d.title LIKE '%' || :query || '%' COLLATE NOCASE
        ORDER BY d.title COLLATE NOCASE ASC
        """
    )
    fun searchWithPositionByTitleAsc(query: String): Flow<List<DocumentWithPosition>>

    @Transaction
    @Query(
        """
        SELECT d.* FROM documents d
        LEFT JOIN reading_positions p ON d.documentId = p.documentId
        WHERE d.title LIKE '%' || :query || '%' COLLATE NOCASE
        ORDER BY d.title COLLATE NOCASE DESC
        """
    )
    fun searchWithPositionByTitleDesc(query: String): Flow<List<DocumentWithPosition>>

    @Transaction
    @Query(
        """
        SELECT d.* FROM documents d
        LEFT JOIN reading_positions p ON d.documentId = p.documentId
        WHERE d.title LIKE '%' || :query || '%' COLLATE NOCASE
        ORDER BY
            CASE WHEN d.pageCount > 0 THEN (COALESCE(p.pageIndex, 0) + COALESCE(p.pageOffsetFraction, 0.0)) * 1.0 / d.pageCount ELSE 0.0 END DESC,
            d.lastOpenedAt DESC
        """
    )
    fun searchWithPositionByProgressDesc(query: String): Flow<List<DocumentWithPosition>>
}

@Dao
interface ReadingPositionDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(position: ReadingPositionEntity)

    @Query("SELECT * FROM reading_positions WHERE documentId = :documentId")
    suspend fun get(documentId: String): ReadingPositionEntity?

    @Query("SELECT * FROM reading_positions WHERE documentId = :documentId")
    fun observe(documentId: String): Flow<ReadingPositionEntity?>

    @Query("SELECT * FROM reading_positions")
    suspend fun all(): List<ReadingPositionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(positions: List<ReadingPositionEntity>)

    @Query("DELETE FROM reading_positions")
    suspend fun deleteAll()

    @Query("DELETE FROM reading_positions WHERE documentId = :documentId")
    suspend fun delete(documentId: String)
}

@Dao
interface DocumentAnchorDao {

    @Insert
    suspend fun insert(anchor: DocumentAnchorEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(anchors: List<DocumentAnchorEntity>)

    @Query("SELECT * FROM document_anchors ORDER BY anchorId ASC")
    suspend fun all(): List<DocumentAnchorEntity>

    @Query("DELETE FROM document_anchors")
    suspend fun deleteAll()

    @Query("SELECT * FROM document_anchors WHERE documentId = :documentId ORDER BY pageIndex, pageY")
    suspend fun getByDocument(documentId: String): List<DocumentAnchorEntity>

    @Query("SELECT * FROM document_anchors WHERE documentId = :documentId ORDER BY pageIndex, pageY")
    fun observeByDocument(documentId: String): Flow<List<DocumentAnchorEntity>>

    @Query("DELETE FROM document_anchors WHERE anchorId = :anchorId")
    suspend fun delete(anchorId: Long)
}