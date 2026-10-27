package com.lexpira.core.document

import android.net.Uri
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.preferences.LibrarySort
import kotlinx.coroutines.flow.Flow

/**
 * Library persistence and document import. Source PDF bytes are never modified:
 * import either copies them byte-for-byte into app storage or references the original.
 */
interface DocumentRepository {

    fun observeLibrary(sort: LibrarySort): Flow<List<LibraryDocument>>

    fun search(query: String): Flow<List<LibraryDocument>>

    fun observe(id: DocumentId): Flow<LibraryDocument?>

    suspend fun get(id: DocumentId): AppResult<LibraryDocument>

    /**
     * Imports a PDF from a SAF/Sharesheet [uri].
     *
     * @param copyToStorage true = copy bytes into app-private storage (recommended),
     * false = reference the original in place with a persisted read permission.
     */
    suspend fun importFromUri(uri: Uri, copyToStorage: Boolean): AppResult<LibraryDocument>

    /** Resolves how to reopen the document; detects revoked permissions. */
    suspend fun resolveSource(id: DocumentId): AppResult<DocumentSource>

    suspend fun markOpened(id: DocumentId, timestampMillis: Long)

    suspend fun saveReadingPosition(id: DocumentId, position: ReadingPosition)

    suspend fun readingPosition(id: DocumentId): ReadingPosition?

    suspend fun setAppearanceOverride(id: DocumentId, appearanceId: String?)

    suspend fun delete(id: DocumentId): AppResult<Unit>
}