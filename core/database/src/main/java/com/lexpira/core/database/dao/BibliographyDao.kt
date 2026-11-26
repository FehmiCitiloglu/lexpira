package com.lexpira.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.lexpira.core.database.entity.DocumentMetadataEntity
import com.lexpira.core.database.entity.LibraryShelfEntity
import com.lexpira.core.database.entity.ShelfDocumentEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DocumentMetadataDao {

    @Query("SELECT * FROM document_metadata")
    fun observeAll(): Flow<List<DocumentMetadataEntity>>

    @Query("SELECT * FROM document_metadata WHERE documentId = :documentId LIMIT 1")
    fun observeByDocumentId(documentId: String): Flow<DocumentMetadataEntity?>

    @Query("SELECT * FROM document_metadata WHERE documentId = :documentId LIMIT 1")
    suspend fun getByDocumentId(documentId: String): DocumentMetadataEntity?

    @Query("SELECT * FROM document_metadata")
    suspend fun getAll(): List<DocumentMetadataEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(metadata: DocumentMetadataEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<DocumentMetadataEntity>)

    @Query("UPDATE document_metadata SET readingStatus = :status, updatedAt = :updatedAt WHERE documentId = :documentId")
    suspend fun updateReadingStatus(documentId: String, status: String, updatedAt: Long)

    @Query("UPDATE document_metadata SET pinned = :pinned, updatedAt = :updatedAt WHERE documentId = :documentId")
    suspend fun updatePinned(documentId: String, pinned: Boolean, updatedAt: Long)

    @Query("UPDATE document_metadata SET domainHint = :domainHint, updatedAt = :updatedAt WHERE documentId = :documentId")
    suspend fun updateDomainHint(documentId: String, domainHint: String?, updatedAt: Long)

    @Query("DELETE FROM document_metadata WHERE documentId = :documentId")
    suspend fun delete(documentId: String)

    @Query("DELETE FROM document_metadata")
    suspend fun deleteAll()
}

@Dao
interface LibraryShelfDao {

    @Query("SELECT * FROM library_shelves ORDER BY sortOrder ASC, createdAt ASC")
    fun observeShelves(): Flow<List<LibraryShelfEntity>>

    @Query("SELECT * FROM library_shelves ORDER BY sortOrder ASC, createdAt ASC")
    suspend fun listShelves(): List<LibraryShelfEntity>

    @Query("SELECT * FROM library_shelves WHERE shelfId = :shelfId LIMIT 1")
    suspend fun getShelf(shelfId: String): LibraryShelfEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertShelf(shelf: LibraryShelfEntity)

    @Query("DELETE FROM library_shelves WHERE shelfId = :shelfId")
    suspend fun deleteShelf(shelfId: String)

    @Query("SELECT * FROM shelf_documents")
    fun observeAllMemberships(): Flow<List<ShelfDocumentEntity>>

    @Query("SELECT * FROM shelf_documents")
    suspend fun listAllMemberships(): List<ShelfDocumentEntity>

    @Query("DELETE FROM library_shelves")
    suspend fun deleteAllShelves()

    @Query("DELETE FROM shelf_documents")
    suspend fun deleteAllMemberships()

    @Query("SELECT documentId FROM shelf_documents WHERE shelfId = :shelfId")
    fun observeDocumentIdsInShelf(shelfId: String): Flow<List<String>>

    @Query("SELECT shelfId FROM shelf_documents WHERE documentId = :documentId")
    suspend fun listShelfIdsForDocument(documentId: String): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addDocumentToShelf(membership: ShelfDocumentEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addDocumentsToShelf(memberships: List<ShelfDocumentEntity>)

    @Query("DELETE FROM shelf_documents WHERE shelfId = :shelfId AND documentId = :documentId")
    suspend fun removeDocumentFromShelf(shelfId: String, documentId: String)

    @Query("DELETE FROM shelf_documents WHERE documentId = :documentId")
    suspend fun clearDocumentShelves(documentId: String)

    @Transaction
    suspend fun replaceDocumentShelves(documentId: String, shelfIds: Set<String>) {
        clearDocumentShelves(documentId)
        if (shelfIds.isNotEmpty()) {
            addDocumentsToShelf(shelfIds.map { ShelfDocumentEntity(shelfId = it, documentId = documentId) })
        }
    }
}
