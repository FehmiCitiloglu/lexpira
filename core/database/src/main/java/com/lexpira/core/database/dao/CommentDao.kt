package com.lexpira.core.database.dao

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Update
import com.lexpira.core.database.entity.CommentEntity
import com.lexpira.core.database.entity.CommentThreadEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CommentDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertThread(thread: CommentThreadEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertComment(comment: CommentEntity)

    @Query("SELECT * FROM comment_threads ORDER BY createdAt ASC")
    suspend fun allThreads(): List<CommentThreadEntity>

    @Query("SELECT * FROM comments ORDER BY createdAt ASC, commentId ASC")
    suspend fun allComments(): List<CommentEntity>

    @Query("DELETE FROM comments WHERE commentId = :commentId")
    suspend fun deleteComment(commentId: String)

    @Query("DELETE FROM comment_threads WHERE threadId = :threadId")
    suspend fun deleteThread(threadId: String)

    @Query("DELETE FROM comment_threads")
    suspend fun deleteAllThreads()

    @Insert
    suspend fun insertThread(thread: CommentThreadEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertThreadIgnore(thread: CommentThreadEntity): Long

    @Insert
    suspend fun insertComment(comment: CommentEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCommentIgnore(comment: CommentEntity): Long

    @Update
    suspend fun updateComment(comment: CommentEntity)

    @Update
    suspend fun updateThread(thread: CommentThreadEntity)

    @Query("SELECT * FROM comment_threads WHERE threadId = :threadId")
    suspend fun threadById(threadId: String): CommentThreadEntity?

    @Query("SELECT * FROM comment_threads WHERE annotationId = :annotationId")
    suspend fun threadsForAnnotation(annotationId: String): List<CommentThreadEntity>

    @Query(
        """
        SELECT t.* FROM comment_threads t
        INNER JOIN annotations a ON a.annotationId = t.annotationId
        WHERE a.documentId = :documentId
        """
    )
    suspend fun threadsForDocument(documentId: String): List<CommentThreadEntity>

    @Query("SELECT * FROM comments WHERE threadId = :threadId ORDER BY createdAt, commentId")
    suspend fun commentsForThread(threadId: String): List<CommentEntity>

    @Query("SELECT * FROM comments WHERE commentId = :commentId")
    suspend fun commentById(commentId: String): CommentEntity?

    @Query("SELECT * FROM comments WHERE threadId = :threadId AND commentId = :commentId")
    suspend fun commentInThread(threadId: String, commentId: String): CommentEntity?

    @Query("UPDATE comments SET status = :status, updatedAt = :updatedAt WHERE commentId = :commentId")
    suspend fun setCommentStatus(commentId: String, status: String, updatedAt: Long)

    @Transaction
    @Query("SELECT * FROM comment_threads WHERE annotationId = :annotationId")
    suspend fun threadsWithCommentsForAnnotation(annotationId: String): List<CommentThreadWithComments>

    @Transaction
    @Query(
        """
        SELECT t.* FROM comment_threads t
        INNER JOIN annotations a ON a.annotationId = t.annotationId
        WHERE a.documentId = :documentId
        """
    )
    suspend fun threadsWithCommentsForDocument(documentId: String): List<CommentThreadWithComments>

    @Transaction
    @Query(
        """
        SELECT t.* FROM comment_threads t
        INNER JOIN annotations a ON a.annotationId = t.annotationId
        WHERE a.documentId = :documentId
        """
    )
    fun observeWithCommentsForDocument(documentId: String): Flow<List<CommentThreadWithComments>>
}

/** Room relation container: one thread with all its comments. */
data class CommentThreadWithComments(
    @Embedded val thread: CommentThreadEntity,
    @Relation(parentColumn = "threadId", entityColumn = "threadId")
    val comments: List<CommentEntity>,
)