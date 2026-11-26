package com.lexpira.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.lexpira.core.database.entity.BrushPresetEntity
import com.lexpira.core.database.entity.InkStrokeEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface InkStrokeDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(strokes: List<InkStrokeEntity>)

    @Query("SELECT * FROM ink_strokes WHERE documentId = :documentId ORDER BY zOrder ASC")
    fun observeForDocument(documentId: String): Flow<List<InkStrokeEntity>>

    @Query("SELECT * FROM ink_strokes WHERE documentId = :documentId ORDER BY zOrder ASC")
    suspend fun listForDocument(documentId: String): List<InkStrokeEntity>

    @Query("SELECT * FROM ink_strokes WHERE documentId = :documentId AND pageIndex = :pageIndex ORDER BY zOrder ASC")
    suspend fun forPage(documentId: String, pageIndex: Int): List<InkStrokeEntity>

    @Query("SELECT * FROM ink_strokes WHERE strokeId = :strokeId")
    suspend fun byId(strokeId: String): InkStrokeEntity?

    @Query("DELETE FROM ink_strokes WHERE documentId = :documentId AND strokeId IN (:strokeIds)")
    suspend fun delete(documentId: String, strokeIds: List<String>)

    @Query("SELECT * FROM ink_strokes ORDER BY createdAt ASC, zOrder ASC")
    suspend fun all(): List<InkStrokeEntity>

    @Query("DELETE FROM ink_strokes WHERE strokeId = :strokeId")
    suspend fun deleteById(strokeId: String)

    @Query("DELETE FROM ink_strokes")
    suspend fun deleteAll()

    @Query("DELETE FROM ink_strokes WHERE documentId = :documentId")
    suspend fun deleteForDocument(documentId: String)

    @Query("SELECT COUNT(*) FROM ink_strokes WHERE documentId = :documentId")
    suspend fun countForDocument(documentId: String): Int

    @Query("SELECT COALESCE(MAX(zOrder), 0) FROM ink_strokes WHERE documentId = :documentId")
    suspend fun maxZOrder(documentId: String): Int

    /** Crash-safe batch write: all-or-nothing. */
    @Transaction
    suspend fun saveBatch(strokes: List<InkStrokeEntity>) {
        upsertAll(strokes)
    }
}

@Dao
interface BrushPresetDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(preset: BrushPresetEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(presets: List<BrushPresetEntity>)

    @Query("SELECT * FROM ink_brush_presets ORDER BY sortOrder ASC")
    suspend fun all(): List<BrushPresetEntity>

    @Query("DELETE FROM ink_brush_presets")
    suspend fun deleteAll()

    @Query("SELECT * FROM ink_brush_presets ORDER BY sortOrder ASC")
    fun observeAll(): Flow<List<BrushPresetEntity>>

    @Query("SELECT * FROM ink_brush_presets WHERE presetId = :presetId")
    suspend fun byId(presetId: String): BrushPresetEntity?

    @Query("DELETE FROM ink_brush_presets WHERE presetId = :presetId")
    suspend fun delete(presetId: String)
}