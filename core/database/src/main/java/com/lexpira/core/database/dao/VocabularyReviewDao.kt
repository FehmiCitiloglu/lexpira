package com.lexpira.core.database.dao

import androidx.room.*
import com.lexpira.core.database.entity.VocabularyReviewEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface VocabularyReviewDao {
    @Query("SELECT * FROM vocabulary_reviews") fun observeAll(): Flow<List<VocabularyReviewEntity>>
    @Query("SELECT * FROM vocabulary_reviews") suspend fun all(): List<VocabularyReviewEntity>
    @Query("SELECT * FROM vocabulary_reviews WHERE captureId = :id") suspend fun get(id: String): VocabularyReviewEntity?
    @Upsert suspend fun upsert(state: VocabularyReviewEntity)
    @Upsert suspend fun upsertAll(states: List<VocabularyReviewEntity>)
    @Query("DELETE FROM vocabulary_reviews") suspend fun deleteAll()
}
