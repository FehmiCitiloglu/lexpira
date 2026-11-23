package com.lexpira.core.annotation.repository

import com.lexpira.core.annotation.model.FigureExcerpt
import com.lexpira.core.annotation.model.FigureExcerptId
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.database.dao.FigureExcerptDao
import com.lexpira.core.database.entity.FigureExcerptEntity
import com.lexpira.core.document.DocumentId
import com.lexpira.core.document.PageRect
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * Persistence contract for cropped PDF figures, tables, and equations stored locally under
 * `filesDir/excerpts/` and referenced inside notes via `![caption](excerpt://<id>)`.
 */
interface FigureExcerptRepository {
    suspend fun saveExcerpt(
        documentId: DocumentId?,
        documentTitleSnapshot: String,
        pageIndex: Int,
        cropRect: PageRect?,
        pngBytes: ByteArray,
        caption: String,
        ocrText: String? = null,
        createdAt: Long,
    ): AppResult<FigureExcerpt>

    suspend fun get(id: FigureExcerptId): FigureExcerpt?

    suspend fun forDocument(documentId: DocumentId): List<FigureExcerpt>

    suspend fun all(): List<FigureExcerpt>

    fun observeAll(): Flow<List<FigureExcerpt>>

    suspend fun updateCaption(id: FigureExcerptId, caption: String): AppResult<Unit>

    suspend fun delete(id: FigureExcerptId): AppResult<Unit>

    /** Resolves the verified local PNG file inside `filesDir/excerpts/`, or null if missing/invalid. */
    fun resolveImageFile(excerpt: FigureExcerpt): File?
}

@Serializable
private data class CropRectDto(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)

class DefaultFigureExcerptRepository(
    private val dao: FigureExcerptDao,
    private val excerptsDir: File,
    private val json: Json = Json { ignoreUnknownKeys = true; encodeDefaults = true },
) : FigureExcerptRepository {

    override suspend fun saveExcerpt(
        documentId: DocumentId?,
        documentTitleSnapshot: String,
        pageIndex: Int,
        cropRect: PageRect?,
        pngBytes: ByteArray,
        caption: String,
        ocrText: String?,
        createdAt: Long,
    ): AppResult<FigureExcerpt> {
        if (pngBytes.isEmpty()) {
            return AppResult.Err(AppError.InvalidResponse("Figure excerpt image is empty"))
        }
        val id = "fig-${UUID.randomUUID()}"
        val fileName = "$id.png"
        val cleanCaption = caption.trim().ifBlank {
            "${documentTitleSnapshot.trim().ifBlank { "Figure" }} (p. ${pageIndex + 1})"
        }
        return try {
            if (!excerptsDir.exists()) excerptsDir.mkdirs()
            val target = safeFileFor(fileName)
                ?: return AppResult.Err(AppError.Security("Invalid excerpt filename"))
            target.writeBytes(pngBytes)
            val entity = FigureExcerptEntity(
                excerptId = id,
                documentId = documentId?.value,
                documentTitleSnapshot = documentTitleSnapshot.trim().ifBlank { "Document" },
                pageIndex = pageIndex.coerceAtLeast(0),
                cropRectJson = encodeCropRect(cropRect),
                imageFileName = fileName,
                caption = cleanCaption,
                ocrText = ocrText?.trim()?.takeIf { it.isNotEmpty() },
                createdAt = createdAt,
            )
            dao.upsert(entity)
            AppResult.Ok(toDomain(entity))
        } catch (e: Exception) {
            AppResult.Err(AppError.Storage("Could not save figure excerpt", e))
        }
    }

    override suspend fun get(id: FigureExcerptId): FigureExcerpt? =
        dao.byId(id.value)?.let(::toDomain)

    override suspend fun forDocument(documentId: DocumentId): List<FigureExcerpt> =
        dao.forDocument(documentId.value).map(::toDomain)

    override suspend fun all(): List<FigureExcerpt> =
        dao.all().map(::toDomain)

    override fun observeAll(): Flow<List<FigureExcerpt>> =
        dao.observeAll().map { list -> list.map(::toDomain) }

    override suspend fun updateCaption(id: FigureExcerptId, caption: String): AppResult<Unit> {
        val trimmed = caption.trim()
        if (trimmed.isEmpty()) {
            return AppResult.Err(AppError.InvalidResponse("Caption cannot be empty"))
        }
        return try {
            dao.updateCaption(id.value, trimmed)
            AppResult.Ok(Unit)
        } catch (e: Exception) {
            AppResult.Err(AppError.Storage("Could not update excerpt caption", e))
        }
    }

    override suspend fun delete(id: FigureExcerptId): AppResult<Unit> = try {
        val existing = dao.byId(id.value)
        dao.delete(id.value)
        if (existing != null) {
            safeFileFor(existing.imageFileName)?.delete()
        }
        AppResult.Ok(Unit)
    } catch (e: Exception) {
        AppResult.Err(AppError.Storage("Could not delete figure excerpt", e))
    }

    override fun resolveImageFile(excerpt: FigureExcerpt): File? {
        val file = safeFileFor(excerpt.imageFileName) ?: return null
        return file.takeIf { it.isFile }
    }

    /** Path-traversal guard ensuring [fileName] is strictly a single file inside [excerptsDir]. */
    private fun safeFileFor(fileName: String): File? {
        if (fileName.isBlank() || fileName.contains('/') || fileName.contains('\\') || fileName.contains("..")) {
            return null
        }
        val base = excerptsDir.canonicalFile
        val candidate = File(base, fileName).canonicalFile
        if (candidate.parentFile != base) return null
        return candidate
    }

    private fun encodeCropRect(rect: PageRect?): String =
        if (rect == null) "" else json.encodeToString(
            CropRectDto.serializer(),
            CropRectDto(rect.left, rect.top, rect.right, rect.bottom),
        )

    private fun decodeCropRect(raw: String): PageRect? {
        if (raw.isBlank()) return null
        return runCatching {
            val dto = json.decodeFromString(CropRectDto.serializer(), raw)
            PageRect(dto.left, dto.top, dto.right, dto.bottom)
        }.getOrNull()
    }

    private fun toDomain(entity: FigureExcerptEntity): FigureExcerpt = FigureExcerpt(
        id = FigureExcerptId(entity.excerptId),
        documentId = entity.documentId?.let(::DocumentId),
        documentTitleSnapshot = entity.documentTitleSnapshot,
        pageIndex = entity.pageIndex,
        cropRect = decodeCropRect(entity.cropRectJson),
        imageFileName = entity.imageFileName,
        caption = entity.caption,
        ocrText = entity.ocrText,
        createdAt = entity.createdAt,
    )

    companion object {
        const val EXCERPTS_DIR_NAME: String = "excerpts"
    }
}
