package com.lexpira.core.database.dao

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Update
import com.lexpira.core.database.entity.AnchorHistoryEntity
import com.lexpira.core.database.entity.AnnotationEntity
import com.lexpira.core.database.entity.TextAnchorEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AnnotationDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAnnotation(entity: AnnotationEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAnnotationIgnore(entity: AnnotationEntity): Long

    @Update
    suspend fun updateAnnotation(entity: AnnotationEntity)

    @Query("SELECT * FROM annotations WHERE annotationId = :id")
    suspend fun byId(id: String): AnnotationEntity?

    @Query("SELECT * FROM annotations WHERE annotationId = :id")
    fun observeById(id: String): Flow<AnnotationEntity?>

    @Query("SELECT * FROM annotations WHERE documentId = :documentId AND (:includeDeleted = 1 OR deletedAt IS NULL) ORDER BY createdAt")
    suspend fun forDocument(documentId: String, includeDeleted: Boolean): List<AnnotationEntity>

    @Query("SELECT * FROM annotations WHERE documentId = :documentId AND (:includeDeleted = 1 OR deletedAt IS NULL) ORDER BY createdAt")
    fun observeDocument(documentId: String, includeDeleted: Boolean): Flow<List<AnnotationEntity>>

    /**
     * Annotations whose anchor range covers the page (an anchor may span pages).
     * DISTINCT guards the join against multi-anchor annotations.
     */
    @Query(
        """
        SELECT DISTINCT a.* FROM annotations a
        INNER JOIN text_anchors t ON t.annotationId = a.annotationId
        WHERE a.documentId = :documentId
          AND (:includeDeleted = 1 OR a.deletedAt IS NULL)
          AND t.startPageIndex <= :pageIndex AND t.endPageIndex >= :pageIndex
        ORDER BY a.createdAt
        """
    )
    suspend fun forDocumentPage(documentId: String, pageIndex: Int, includeDeleted: Boolean): List<AnnotationEntity>

    @Query("SELECT * FROM text_anchors WHERE annotationId = :annotationId ORDER BY ordinal")
    suspend fun anchorsFor(annotationId: String): List<TextAnchorEntity>

    @Query("SELECT * FROM text_anchors WHERE documentId = :documentId")
    suspend fun anchorsForDocument(documentId: String): List<TextAnchorEntity>

    @Query("SELECT * FROM text_anchors WHERE anchorId = :anchorId")
    suspend fun anchorById(anchorId: String): TextAnchorEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAnchors(anchors: List<TextAnchorEntity>)

    @Query("DELETE FROM text_anchors WHERE annotationId = :annotationId AND anchorId NOT IN (:keepIds)")
    suspend fun deleteAnchorsExcept(annotationId: String, keepIds: List<String>)

    @Query("DELETE FROM text_anchors WHERE annotationId = :annotationId")
    suspend fun deleteAnchors(annotationId: String)

    @Query("UPDATE annotations SET deletedAt = :deletedAt, updatedAt = :deletedAt WHERE annotationId = :id")
    suspend fun softDelete(id: String, deletedAt: Long)

    @Query("SELECT COUNT(*) FROM annotations WHERE documentId = :documentId AND deletedAt IS NULL")
    suspend fun countActiveForDocument(documentId: String): Int

    @Query("SELECT documentId, COUNT(*) AS count FROM annotations WHERE deletedAt IS NULL AND documentId IS NOT NULL GROUP BY documentId")
    fun observeActiveCountsByDocument(): Flow<List<DocumentAnnotationCount>>

    @Transaction
    @Query("SELECT * FROM annotations WHERE documentId IS NULL AND (:includeDeleted = 1 OR deletedAt IS NULL) ORDER BY updatedAt DESC")
    suspend fun withAnchorsStandalone(includeDeleted: Boolean): List<AnnotationWithAnchors>

    /** Full annotation + ordered anchors (single transaction). */
    @Transaction
    @Query("SELECT * FROM annotations WHERE annotationId = :id")
    suspend fun withAnchors(id: String): AnnotationWithAnchors?

    @Transaction
    @Query("SELECT * FROM annotations WHERE documentId = :documentId AND (:includeDeleted = 1 OR deletedAt IS NULL) ORDER BY createdAt")
    suspend fun withAnchorsForDocument(documentId: String, includeDeleted: Boolean): List<AnnotationWithAnchors>

    /** Cross-document scan for the research notebook (all documents). */
    @Transaction
    @Query("SELECT * FROM annotations WHERE (:includeDeleted = 1 OR deletedAt IS NULL) ORDER BY createdAt")
    suspend fun withAnchorsAll(includeDeleted: Boolean): List<AnnotationWithAnchors>

    @Transaction
    @Query("SELECT * FROM annotations WHERE documentId = :documentId AND (:includeDeleted = 1 OR deletedAt IS NULL) ORDER BY createdAt")
    fun observeWithAnchorsForDocument(documentId: String, includeDeleted: Boolean): Flow<List<AnnotationWithAnchors>>

    @Transaction
    @Query(
        """
        SELECT DISTINCT a.* FROM annotations a
        INNER JOIN text_anchors t ON t.annotationId = a.annotationId
        WHERE a.documentId = :documentId
          AND (:includeDeleted = 1 OR a.deletedAt IS NULL)
          AND t.startPageIndex <= :pageIndex AND t.endPageIndex >= :pageIndex
        ORDER BY a.createdAt
        """
    )
    suspend fun withAnchorsForDocumentPage(documentId: String, pageIndex: Int, includeDeleted: Boolean): List<AnnotationWithAnchors>

    @Query("SELECT * FROM annotations ORDER BY createdAt ASC")
    suspend fun allAnnotations(): List<AnnotationEntity>

    @Query("SELECT * FROM text_anchors ORDER BY createdAt ASC, ordinal ASC")
    suspend fun allAnchors(): List<TextAnchorEntity>

    @Query("SELECT * FROM anchor_history ORDER BY id ASC")
    suspend fun allAnchorHistory(): List<AnchorHistoryEntity>

    @Query("DELETE FROM annotations WHERE annotationId = :annotationId")
    suspend fun hardDeleteAnnotation(annotationId: String)

    @Query("DELETE FROM annotations")
    suspend fun deleteAllAnnotations()

    @Query("DELETE FROM anchor_history")
    suspend fun deleteAllAnchorHistory()

    @Insert
    suspend fun insertHistory(entry: AnchorHistoryEntity)

    @Query("SELECT * FROM anchor_history WHERE anchorId = :anchorId ORDER BY recordedAt, id")
    suspend fun historyFor(anchorId: String): List<AnchorHistoryEntity>
}

data class DocumentAnnotationCount(
    val documentId: String,
    val count: Int,
)

/** Room relation container: one annotation with its ordered anchors. */
data class AnnotationWithAnchors(
    @Embedded val annotation: AnnotationEntity,
    @Relation(parentColumn = "annotationId", entityColumn = "annotationId")
    val anchors: List<TextAnchorEntity>,
)