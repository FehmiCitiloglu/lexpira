package com.lexpira.core.document

import android.content.Context
import android.database.CursorIndexOutOfBoundsException
import android.net.Uri
import android.provider.OpenableColumns
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.common.preferences.LibrarySort
import com.lexpira.core.database.dao.DocumentDao
import com.lexpira.core.database.dao.DocumentWithPosition
import com.lexpira.core.database.dao.ReadingPositionDao
import com.lexpira.core.database.entity.DocumentEntity
import com.lexpira.core.database.entity.ReadingPositionEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultDocumentRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val documentDao: DocumentDao,
    private val readingPositionDao: ReadingPositionDao,
    private val metadataReader: DocumentMetadataReader,
    private val timeProvider: TimeProvider,
) : DocumentRepository {

    override fun observeLibrary(sort: LibrarySort): Flow<List<LibraryDocument>> {
        val source = when (sort) {
            LibrarySort.RECENTLY_OPENED -> documentDao.observeAllWithPositionByRecent()
            LibrarySort.TITLE_ASC -> documentDao.observeAllWithPositionByTitleAsc()
            LibrarySort.TITLE_DESC -> documentDao.observeAllWithPositionByTitleDesc()
            LibrarySort.PROGRESS_DESC -> documentDao.observeAllWithPositionByRecent()
        }
        return source.map { rows -> rows.map { it.toDomain() } }
    }

    override fun search(query: String): Flow<List<LibraryDocument>> =
        documentDao.searchByTitle(query.trim()).map { rows ->
            rows.map { entity -> entity.toDomain(position = null) }
        }

    override fun observe(id: DocumentId): Flow<LibraryDocument?> =
        documentDao.observeById(id.value).map { it?.toDomain(position = null) }

    override suspend fun get(id: DocumentId): AppResult<LibraryDocument> {
        val entity = documentDao.getById(id.value)
            ?: return AppResult.Err(AppError.NotFound("Document not found"))
        return AppResult.Ok(entity.toDomain(position = null))
    }

    override suspend fun importFromUri(uri: Uri, copyToStorage: Boolean): AppResult<LibraryDocument> {
        return try {
            val now = timeProvider.nowMillis()
            val documentId = UUID.randomUUID().toString()
            val displayName = queryDisplayName(uri)
            val declaredSize = querySize(uri)

            if (copyToStorage) {
                val copy = copyIntoStorage(documentId, uri)
                val metadata = readMetadata(DocumentSource.LocalCopy(copy.file.absolutePath), copy.file)
                if (metadata is AppResult.Err && metadata.error !is AppError.DocumentProtected) {
                    copy.file.delete()
                    return metadata
                }
                val meta = (metadata as? AppResult.Ok)?.value
                val entity = DocumentEntity(
                    documentId = documentId,
                    title = meta?.title?.takeIf { it.isNotBlank() } ?: displayName,
                    sourceUri = uri.toString(),
                    storageMode = StorageMode.COPIED.name,
                    localFileName = copy.fileName,
                    sizeBytes = copy.size,
                    pageCount = meta?.pageCount ?: 0,
                    mimeType = "application/pdf",
                    contentHash = copy.sha256,
                    addedAt = now,
                    lastOpenedAt = now,
                )
                documentDao.upsert(entity)
                AppResult.Ok(entity.toDomain(null))
            } else {
                // Reference in place: keep a persistable read permission.
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }
                val metadata = readMetadata(DocumentSource.ReferencedUri(uri.toString()), localFile = null)
                if (metadata is AppResult.Err && metadata.error !is AppError.DocumentProtected) {
                    return metadata
                }
                val meta = (metadata as? AppResult.Ok)?.value
                val entity = DocumentEntity(
                    documentId = documentId,
                    title = meta?.title?.takeIf { it.isNotBlank() } ?: displayName,
                    sourceUri = uri.toString(),
                    storageMode = StorageMode.REFERENCED.name,
                    localFileName = null,
                    sizeBytes = declaredSize,
                    pageCount = meta?.pageCount ?: 0,
                    mimeType = "application/pdf",
                    contentHash = null,
                    addedAt = now,
                    lastOpenedAt = now,
                )
                documentDao.upsert(entity)
                AppResult.Ok(entity.toDomain(null))
            }
        } catch (e: SecurityException) {
            AppResult.Err(AppError.PermissionRevoked("Cannot read the selected document: ${e.message}"))
        } catch (e: IOException) {
            AppResult.Err(AppError.Storage("Import failed: ${e.message}", e))
        } catch (e: Exception) {
            AppResult.Err(AppError.Unknown("Import failed: ${e.message}", e))
        }
    }

    override suspend fun resolveSource(id: DocumentId): AppResult<DocumentSource> {
        val entity = documentDao.getById(id.value)
            ?: return AppResult.Err(AppError.NotFound("Document not found"))

        return when (entity.storageMode) {
            StorageMode.COPIED.name -> {
                val file = entity.localFileName?.let { File(storageDir(), it) }
                if (file != null && file.exists()) {
                    AppResult.Ok(DocumentSource.LocalCopy(file.absolutePath))
                } else {
                    AppResult.Err(AppError.NotFound("Local copy is missing"))
                }
            }
            else -> {
                val uri = Uri.parse(entity.sourceUri)
                val readable = runCatching {
                    context.contentResolver.openInputStream(uri)?.close()
                }
                if (readable.isSuccess) {
                    AppResult.Ok(DocumentSource.ReferencedUri(entity.sourceUri))
                } else {
                    documentDao.setAccessRevoked(id.value, true)
                    AppResult.Err(AppError.PermissionRevoked())
                }
            }
        }
    }

    override suspend fun markOpened(id: DocumentId, timestampMillis: Long) {
        documentDao.touchOpened(id.value, timestampMillis)
    }

    override suspend fun saveReadingPosition(id: DocumentId, position: ReadingPosition) {
        readingPositionDao.upsert(
            ReadingPositionEntity(
                documentId = id.value,
                pageIndex = position.pageIndex.coerceAtLeast(0),
                pageOffsetFraction = position.pageOffsetFraction.coerceIn(0f, 1f),
                zoom = position.zoom.coerceAtLeast(0.1f),
                updatedAt = position.updatedAt,
            )
        )
    }

    override suspend fun readingPosition(id: DocumentId): ReadingPosition? =
        readingPositionDao.get(id.value)?.let {
            ReadingPosition(it.pageIndex, it.pageOffsetFraction, it.zoom, it.updatedAt)
        }

    override suspend fun setAppearanceOverride(id: DocumentId, appearanceId: String?) {
        documentDao.setAppearanceOverride(id.value, appearanceId)
    }

    override suspend fun delete(id: DocumentId): AppResult<Unit> {
        val entity = documentDao.getById(id.value) ?: return AppResult.Ok(Unit)
        entity.localFileName?.let { File(storageDir(), it).delete() }
        documentDao.delete(id.value) // cascades to positions and anchors
        return AppResult.Ok(Unit)
    }

    private fun storageDir(): File = File(context.filesDir, "documents").apply { mkdirs() }

    private data class CopyResult(val fileName: String, val size: Long, val sha256: String, val file: File)

    private fun copyIntoStorage(documentId: String, uri: Uri): CopyResult {
        val target = File(storageDir(), "$documentId.pdf")
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        context.contentResolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { output ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    digest.update(buffer, 0, read)
                    total += read
                }
            }
        } ?: throw IOException("Cannot open $uri")
        return CopyResult(target.name, total, digest.digest().joinToString("") { "%02x".format(it) }, target)
    }

    private suspend fun readMetadata(source: DocumentSource, localFile: java.io.File?): AppResult<DocumentTechnicalMetadata> =
        metadataReader.read(source, localFile)

    private fun queryDisplayName(uri: Uri): String {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) cursor.getString(index) else null
                } else null
            } ?: uri.lastPathSegment ?: "Untitled"
        } catch (e: CursorIndexOutOfBoundsException) {
            uri.lastPathSegment ?: "Untitled"
        } catch (e: SecurityException) {
            uri.lastPathSegment ?: "Untitled"
        }
    }

    private fun querySize(uri: Uri): Long {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (index >= 0) cursor.getLong(index) else 0L
                } else 0L
            } ?: 0L
        } catch (e: Exception) {
            0L
        }
    }

    private fun DocumentEntity.toDomain(position: ReadingPositionEntity?): LibraryDocument {
        val pos = position
        val progress = if (pageCount > 0 && pos != null) {
            ((pos.pageIndex + pos.pageOffsetFraction) / pageCount).coerceIn(0f, 1f)
        } else {
            0f
        }
        return LibraryDocument(
            id = DocumentId(documentId),
            title = title,
            pageCount = pageCount,
            sizeBytes = sizeBytes,
            addedAt = addedAt,
            lastOpenedAt = lastOpenedAt,
            progress = progress,
            appearanceOverrideId = appearanceOverrideId,
            accessRevoked = accessRevoked,
        )
    }

    private fun DocumentWithPosition.toDomain(): LibraryDocument =
        document.toDomain(position)
}