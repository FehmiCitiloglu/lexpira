package com.lexpira.core.document.bibliography

import com.lexpira.core.common.TimeProvider
import com.lexpira.core.database.dao.AnnotationDao
import com.lexpira.core.database.dao.DocumentDao
import com.lexpira.core.database.dao.DocumentMetadataDao
import com.lexpira.core.database.dao.LibraryShelfDao
import com.lexpira.core.database.dao.ReadingSessionDao
import com.lexpira.core.database.entity.DocumentMetadataEntity
import com.lexpira.core.database.entity.LibraryShelfEntity
import com.lexpira.core.database.entity.ShelfDocumentEntity
import com.lexpira.core.document.DocumentId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultBibliographyRepository @Inject constructor(
    private val metadataDao: DocumentMetadataDao,
    private val shelfDao: LibraryShelfDao,
    private val documentDao: DocumentDao,
    private val readingSessionDao: ReadingSessionDao,
    private val annotationDao: AnnotationDao,
    private val timeProvider: TimeProvider,
) : BibliographyRepository {

    override fun observeAllMetadata(): Flow<Map<String, BibliographicMetadata>> =
        metadataDao.observeAll().map { list ->
            list.associate { it.documentId to it.toDomain() }
        }

    override fun observeMetadata(documentId: DocumentId): Flow<BibliographicMetadata?> =
        metadataDao.observeByDocumentId(documentId.value).map { it?.toDomain() }

    override suspend fun getMetadata(documentId: DocumentId): BibliographicMetadata? =
        metadataDao.getByDocumentId(documentId.value)?.toDomain()

    override suspend fun upsertMetadata(metadata: BibliographicMetadata) {
        val now = timeProvider.nowMillis()
        metadataDao.upsert(metadata.copy(updatedAt = now).toEntity())
    }

    override suspend fun setReadingStatus(documentId: DocumentId, status: ReadingStatus) {
        val now = timeProvider.nowMillis()
        val existing = metadataDao.getByDocumentId(documentId.value)
        if (existing != null) {
            metadataDao.updateReadingStatus(documentId.value, status.name, now)
        } else {
            metadataDao.upsert(
                DocumentMetadataEntity(
                    documentId = documentId.value,
                    readingStatus = status.name,
                    metadataSource = MetadataSource.USER.name,
                    updatedAt = now,
                ),
            )
        }
    }

    override suspend fun setReadingStatusBulk(documentIds: Collection<DocumentId>, status: ReadingStatus) {
        documentIds.forEach { setReadingStatus(it, status) }
    }

    override suspend fun setPinned(documentId: DocumentId, pinned: Boolean) {
        val now = timeProvider.nowMillis()
        val existing = metadataDao.getByDocumentId(documentId.value)
        if (existing != null) {
            metadataDao.updatePinned(documentId.value, pinned, now)
        } else {
            metadataDao.upsert(
                DocumentMetadataEntity(
                    documentId = documentId.value,
                    pinned = pinned,
                    metadataSource = MetadataSource.USER.name,
                    updatedAt = now,
                ),
            )
        }
    }

    override suspend fun renameDocument(documentId: DocumentId, newTitle: String) {
        val trimmed = newTitle.trim()
        if (trimmed.isEmpty()) return
        documentDao.rename(documentId.value, trimmed)
        val existing = metadataDao.getByDocumentId(documentId.value)
        if (existing != null) {
            metadataDao.upsert(
                existing.copy(
                    displayTitle = trimmed,
                    updatedAt = timeProvider.nowMillis(),
                ),
            )
        }
    }

    override fun observeShelves(): Flow<List<LibraryShelf>> =
        shelfDao.observeShelves().map { list ->
            list.map {
                LibraryShelf(
                    shelfId = it.shelfId,
                    name = it.name,
                    description = it.description,
                    colorArgb = it.colorArgb,
                    sortOrder = it.sortOrder,
                    createdAt = it.createdAt,
                )
            }
        }

    override fun observeShelfDocumentMemberships(): Flow<Map<String, Set<String>>> =
        shelfDao.observeAllMemberships().map { rows ->
            val map = LinkedHashMap<String, MutableSet<String>>()
            for (row in rows) {
                map.getOrPut(row.shelfId) { LinkedHashSet() }.add(row.documentId)
            }
            map
        }

    override suspend fun createShelf(
        name: String,
        description: String?,
        colorArgb: Int?,
    ): LibraryShelf {
        val trimmed = name.trim()
        val existing = shelfDao.listShelves()
        val nextSort = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1
        val now = timeProvider.nowMillis()
        val shelf = LibraryShelf(
            shelfId = "shelf-${UUID.randomUUID()}",
            name = trimmed,
            description = description?.trim()?.takeIf { it.isNotEmpty() },
            colorArgb = colorArgb,
            sortOrder = nextSort,
            createdAt = now,
        )
        shelfDao.upsertShelf(
            LibraryShelfEntity(
                shelfId = shelf.shelfId,
                name = shelf.name,
                description = shelf.description,
                colorArgb = shelf.colorArgb,
                sortOrder = shelf.sortOrder,
                createdAt = shelf.createdAt,
            ),
        )
        return shelf
    }

    override suspend fun updateShelf(shelf: LibraryShelf) {
        shelfDao.upsertShelf(
            LibraryShelfEntity(
                shelfId = shelf.shelfId,
                name = shelf.name.trim(),
                description = shelf.description?.trim()?.takeIf { it.isNotEmpty() },
                colorArgb = shelf.colorArgb,
                sortOrder = shelf.sortOrder,
                createdAt = shelf.createdAt,
            ),
        )
    }

    override suspend fun deleteShelf(shelfId: String) {
        shelfDao.deleteShelf(shelfId)
    }

    override suspend fun setDocumentShelves(documentId: DocumentId, shelfIds: Set<String>) {
        shelfDao.replaceDocumentShelves(documentId.value, shelfIds)
    }

    override suspend fun addDocumentsToShelf(documentIds: Collection<DocumentId>, shelfId: String) {
        if (documentIds.isEmpty()) return
        shelfDao.addDocumentsToShelf(
            documentIds.map { ShelfDocumentEntity(shelfId = shelfId, documentId = it.value) },
        )
    }

    override suspend fun removeDocumentFromShelf(documentId: DocumentId, shelfId: String) {
        shelfDao.removeDocumentFromShelf(shelfId, documentId.value)
    }

    override fun observeAllReadingSessions(): Flow<List<ReadingSessionRecord>> =
        readingSessionDao.observeAll().map { list ->
            list.map {
                ReadingSessionRecord(
                    sessionId = it.sessionId,
                    documentId = it.documentId,
                    startedAt = it.startedAt,
                    endedAt = it.endedAt,
                    durationMs = it.durationMs,
                    pagesRead = it.pagesRead,
                    startPage = it.startPage,
                    endPage = it.endPage,
                )
            }
        }

    override fun observeAnnotationCounts(): Flow<Map<String, Int>> =
        annotationDao.observeActiveCountsByDocument().map { rows ->
            rows.associate { it.documentId to it.count }
        }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun DocumentMetadataEntity.toDomain(): BibliographicMetadata = BibliographicMetadata(
            documentId = DocumentId(documentId),
            displayTitle = displayTitle,
            authors = runCatching { json.decodeFromString<List<AuthorName>>(authorsJson) }.getOrDefault(emptyList()),
            publicationYear = publicationYear,
            venue = venue,
            volume = volume,
            issue = issue,
            pages = pages,
            doi = doi,
            arxivId = arxivId,
            isbn = isbn,
            citekey = citekey,
            abstractText = abstractText,
            readingStatus = runCatching { ReadingStatus.valueOf(readingStatus) }.getOrDefault(ReadingStatus.TO_READ),
            pinned = pinned,
            domainHint = domainHint,
            metadataSource = runCatching { MetadataSource.valueOf(metadataSource) }.getOrDefault(MetadataSource.PDF_INFO),
            updatedAt = updatedAt,
        )

        fun BibliographicMetadata.toEntity(): DocumentMetadataEntity = DocumentMetadataEntity(
            documentId = documentId.value,
            displayTitle = displayTitle?.trim()?.takeIf { it.isNotEmpty() },
            authorsJson = json.encodeToString(authors),
            publicationYear = publicationYear,
            venue = venue?.trim()?.takeIf { it.isNotEmpty() },
            volume = volume?.trim()?.takeIf { it.isNotEmpty() },
            issue = issue?.trim()?.takeIf { it.isNotEmpty() },
            pages = pages?.trim()?.takeIf { it.isNotEmpty() },
            doi = doi?.trim()?.takeIf { it.isNotEmpty() },
            arxivId = arxivId?.trim()?.takeIf { it.isNotEmpty() },
            isbn = isbn?.trim()?.takeIf { it.isNotEmpty() },
            citekey = citekey?.trim()?.removePrefix("@")?.takeIf { it.isNotEmpty() },
            abstractText = abstractText?.trim()?.takeIf { it.isNotEmpty() },
            readingStatus = readingStatus.name,
            pinned = pinned,
            domainHint = domainHint?.trim()?.takeIf { it.isNotEmpty() },
            metadataSource = metadataSource.name,
            updatedAt = updatedAt,
        )
    }
}
