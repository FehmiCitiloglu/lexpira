package com.lexpira.core.document

import android.net.Uri
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.preferences.LibrarySort
import kotlinx.coroutines.flow.Flow

/**
 * Summary of document-linked records that will be deleted when a document is removed.
 * FSRS flashcards and learning history are intentionally preserved.
 */
data class DocumentDeletionImpact(
    val annotationCount: Int = 0,
    val inkStrokeCount: Int = 0,
)

/** Outcome of importing a PDF, indicating whether an identical document already existed. */
data class DocumentImportOutcome(
    val document: LibraryDocument,
    val wasDuplicate: Boolean = false,
)

/**
 * Library persistence and document import. Source PDF bytes are never modified:
 * import either copies them byte-for-byte into app storage or references the original.
 */
interface DocumentRepository {

    fun observeLibrary(sort: LibrarySort): Flow<List<LibraryDocument>>

    fun search(query: String): Flow<List<LibraryDocument>>

    fun search(query: String, sort: LibrarySort): Flow<List<LibraryDocument>> = search(query)

    fun observe(id: DocumentId): Flow<LibraryDocument?>

    suspend fun get(id: DocumentId): AppResult<LibraryDocument>

    /**
     * Imports a PDF from a SAF/Sharesheet [uri].
     *
     * @param copyToStorage true = copy bytes into app-private storage (recommended),
     * false = reference the original in place with a persisted read permission.
     */
    suspend fun importFromUri(uri: Uri, copyToStorage: Boolean): AppResult<LibraryDocument>

    suspend fun importFromUriWithStatus(uri: Uri, copyToStorage: Boolean): AppResult<DocumentImportOutcome> =
        when (val result = importFromUri(uri, copyToStorage)) {
            is AppResult.Ok -> AppResult.Ok(DocumentImportOutcome(result.value, wasDuplicate = false))
            is AppResult.Err -> result
        }

    /** Resolves how to reopen the document; detects revoked permissions. */
    suspend fun resolveSource(id: DocumentId): AppResult<DocumentSource>

    suspend fun markOpened(id: DocumentId, timestampMillis: Long)

    suspend fun saveReadingPosition(id: DocumentId, position: ReadingPosition)

    suspend fun readingPosition(id: DocumentId): ReadingPosition?

    suspend fun setAppearanceOverride(id: DocumentId, appearanceId: String?)

    suspend fun deletionImpact(id: DocumentId): DocumentDeletionImpact = DocumentDeletionImpact()

    suspend fun delete(id: DocumentId): AppResult<Unit>
}