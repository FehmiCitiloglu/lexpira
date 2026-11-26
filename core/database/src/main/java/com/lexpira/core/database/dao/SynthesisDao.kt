package com.lexpira.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.lexpira.core.database.entity.FigureExcerptEntity
import com.lexpira.core.database.entity.MatrixCellEntity
import com.lexpira.core.database.entity.MatrixColumnEntity
import com.lexpira.core.database.entity.SynthesisMatrixEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface FigureExcerptDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: FigureExcerptEntity)

    @Query("SELECT * FROM figure_excerpts WHERE excerptId = :excerptId")
    suspend fun byId(excerptId: String): FigureExcerptEntity?

    @Query("SELECT * FROM figure_excerpts WHERE documentId = :documentId ORDER BY pageIndex, createdAt DESC")
    suspend fun forDocument(documentId: String): List<FigureExcerptEntity>

    @Query("SELECT * FROM figure_excerpts ORDER BY createdAt DESC")
    suspend fun all(): List<FigureExcerptEntity>

    @Query("SELECT * FROM figure_excerpts ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<FigureExcerptEntity>>

    @Query("UPDATE figure_excerpts SET caption = :caption WHERE excerptId = :excerptId")
    suspend fun updateCaption(excerptId: String, caption: String)

    @Query("DELETE FROM figure_excerpts WHERE excerptId = :excerptId")
    suspend fun delete(excerptId: String)

    @Query("DELETE FROM figure_excerpts")
    suspend fun deleteAll()
}

@Dao
interface SynthesisMatrixDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMatrix(matrix: SynthesisMatrixEntity)

    @Query("UPDATE synthesis_matrices SET title = :title, description = :description, updatedAt = :updatedAt WHERE matrixId = :matrixId")
    suspend fun updateMatrixMeta(matrixId: String, title: String, description: String?, updatedAt: Long)

    @Query("UPDATE synthesis_matrices SET updatedAt = :updatedAt WHERE matrixId = :matrixId")
    suspend fun touchMatrix(matrixId: String, updatedAt: Long)

    @Query("DELETE FROM synthesis_matrices WHERE matrixId = :matrixId")
    suspend fun deleteMatrix(matrixId: String)

    @Query("SELECT * FROM synthesis_matrices WHERE matrixId = :matrixId")
    suspend fun matrixById(matrixId: String): SynthesisMatrixEntity?

    @Query("SELECT * FROM synthesis_matrices ORDER BY updatedAt DESC, title ASC")
    suspend fun allMatrices(): List<SynthesisMatrixEntity>

    @Query("SELECT * FROM synthesis_matrices ORDER BY updatedAt DESC, title ASC")
    fun observeAllMatrices(): Flow<List<SynthesisMatrixEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertColumn(column: MatrixColumnEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertColumns(columns: List<MatrixColumnEntity>)

    @Query("UPDATE matrix_columns SET title = :title, columnType = :columnType WHERE columnId = :columnId")
    suspend fun updateColumn(columnId: String, title: String, columnType: String)

    @Query("UPDATE matrix_columns SET sortOrder = :sortOrder WHERE columnId = :columnId")
    suspend fun updateColumnSortOrder(columnId: String, sortOrder: Int)

    @Query("DELETE FROM matrix_columns WHERE columnId = :columnId")
    suspend fun deleteColumn(columnId: String)

    @Query("SELECT * FROM matrix_columns WHERE matrixId = :matrixId ORDER BY sortOrder ASC, title ASC")
    suspend fun columnsForMatrix(matrixId: String): List<MatrixColumnEntity>

    @Query("SELECT * FROM matrix_columns WHERE matrixId = :matrixId ORDER BY sortOrder ASC, title ASC")
    fun observeColumnsForMatrix(matrixId: String): Flow<List<MatrixColumnEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCell(cell: MatrixCellEntity)

    @Query("SELECT * FROM matrix_cells WHERE matrixId = :matrixId AND documentId = :documentId AND columnId = :columnId")
    suspend fun cellFor(matrixId: String, documentId: String, columnId: String): MatrixCellEntity?

    @Query("SELECT * FROM matrix_cells WHERE matrixId = :matrixId ORDER BY updatedAt DESC")
    suspend fun cellsForMatrix(matrixId: String): List<MatrixCellEntity>

    @Query("SELECT * FROM matrix_cells WHERE matrixId = :matrixId ORDER BY updatedAt DESC")
    fun observeCellsForMatrix(matrixId: String): Flow<List<MatrixCellEntity>>

    @Query("DELETE FROM matrix_cells WHERE cellId = :cellId")
    suspend fun deleteCell(cellId: String)

    @Query("SELECT * FROM matrix_columns ORDER BY matrixId ASC, sortOrder ASC")
    suspend fun allColumns(): List<MatrixColumnEntity>

    @Query("SELECT * FROM matrix_columns WHERE columnId = :columnId LIMIT 1")
    suspend fun columnById(columnId: String): MatrixColumnEntity?

    @Query("SELECT * FROM matrix_cells ORDER BY updatedAt ASC")
    suspend fun allCells(): List<MatrixCellEntity>

    @Query("SELECT * FROM matrix_cells WHERE cellId = :cellId LIMIT 1")
    suspend fun cellById(cellId: String): MatrixCellEntity?

    @Query("DELETE FROM synthesis_matrices")
    suspend fun deleteAllMatrices()

    @Query("DELETE FROM matrix_cells WHERE matrixId = :matrixId AND documentId = :documentId")
    suspend fun deleteCellsForDocument(matrixId: String, documentId: String)
}
