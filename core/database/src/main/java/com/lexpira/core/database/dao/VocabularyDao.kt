package com.lexpira.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.lexpira.core.database.entity.VocabularyCaptureEntity
import com.lexpira.core.database.entity.WordLookupHistoryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface VocabularyDao {

    /** Never REPLACE: the same lemma may have many saved occurrences. */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(capture: VocabularyCaptureEntity)

    @Query("SELECT * FROM vocabulary_captures WHERE captureId = :id")
    suspend fun byId(id: String): VocabularyCaptureEntity?

    @Query("SELECT * FROM vocabulary_captures WHERE normalizedLemma = :normalizedLemma ORDER BY savedAt DESC")
    suspend fun forLemma(normalizedLemma: String): List<VocabularyCaptureEntity>

    @Query("SELECT * FROM vocabulary_captures WHERE documentId = :documentId ORDER BY savedAt DESC")
    suspend fun forDocument(documentId: String): List<VocabularyCaptureEntity>

    @Query("SELECT * FROM vocabulary_captures ORDER BY savedAt DESC")
    suspend fun all(): List<VocabularyCaptureEntity>

    @Query("SELECT * FROM vocabulary_captures ORDER BY savedAt DESC")
    fun observeAll(): Flow<List<VocabularyCaptureEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(captures: List<VocabularyCaptureEntity>)

    @Query("DELETE FROM vocabulary_captures")
    suspend fun deleteAll()

    @Query("DELETE FROM vocabulary_captures WHERE captureId = :id")
    suspend fun delete(id: String)

    @Query("SELECT COUNT(*) FROM vocabulary_captures")
    suspend fun count(): Int
    @Query("UPDATE vocabulary_captures SET documentAnchorId = :anchorId, pageIndex = :page, documentRevision = :revision WHERE captureId = :id")
    suspend fun updateSource(id: String, anchorId: String, page: Int, revision: Int)

    @Query("UPDATE vocabulary_captures SET pageIndex = :page, documentRevision = :revision WHERE captureId = :id")
    suspend fun updatePageAndRevision(id: String, page: Int, revision: Int)
}

@Dao
interface LookupHistoryDao {

    @Insert
    suspend fun insert(row: WordLookupHistoryEntity)

    @Query("SELECT * FROM word_lookup_history WHERE documentId = :documentId ORDER BY lookedUpAt DESC LIMIT :limit")
    suspend fun forDocument(documentId: String, limit: Int): List<WordLookupHistoryEntity>

    @Query("SELECT * FROM word_lookup_history ORDER BY lookedUpAt DESC LIMIT :limit")
    suspend fun recent(limit: Int): List<WordLookupHistoryEntity>

    @Query("DELETE FROM word_lookup_history WHERE lookedUpAt < :cutoff")
    suspend fun pruneOlderThan(cutoff: Long)
}
