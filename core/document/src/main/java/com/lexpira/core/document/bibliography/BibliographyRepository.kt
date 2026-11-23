package com.lexpira.core.document.bibliography

import com.lexpira.core.document.DocumentId
import kotlinx.coroutines.flow.Flow

interface BibliographyRepository {
    fun observeAllMetadata(): Flow<Map<String, BibliographicMetadata>>
    fun observeMetadata(documentId: DocumentId): Flow<BibliographicMetadata?>
    suspend fun getMetadata(documentId: DocumentId): BibliographicMetadata?
    suspend fun upsertMetadata(metadata: BibliographicMetadata)
    suspend fun setReadingStatus(documentId: DocumentId, status: ReadingStatus)
    suspend fun setReadingStatusBulk(documentIds: Collection<DocumentId>, status: ReadingStatus)
    suspend fun setPinned(documentId: DocumentId, pinned: Boolean)
    suspend fun renameDocument(documentId: DocumentId, newTitle: String)

    fun observeShelves(): Flow<List<LibraryShelf>>
    fun observeShelfDocumentMemberships(): Flow<Map<String, Set<String>>>
    suspend fun createShelf(name: String, description: String? = null, colorArgb: Int? = null): LibraryShelf
    suspend fun updateShelf(shelf: LibraryShelf)
    suspend fun deleteShelf(shelfId: String)
    suspend fun setDocumentShelves(documentId: DocumentId, shelfIds: Set<String>)
    suspend fun addDocumentsToShelf(documentIds: Collection<DocumentId>, shelfId: String)
    suspend fun removeDocumentFromShelf(documentId: DocumentId, shelfId: String)

    fun observeAllReadingSessions(): Flow<List<ReadingSessionRecord>>
    fun observeAnnotationCounts(): Flow<Map<String, Int>>
}
