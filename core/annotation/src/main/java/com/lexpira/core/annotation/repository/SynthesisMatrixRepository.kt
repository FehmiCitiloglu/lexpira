package com.lexpira.core.annotation.repository

import androidx.room.withTransaction
import com.lexpira.core.annotation.model.CollectionId
import com.lexpira.core.annotation.model.MatrixCell
import com.lexpira.core.annotation.model.MatrixCellId
import com.lexpira.core.annotation.model.MatrixColumn
import com.lexpira.core.annotation.model.MatrixColumnId
import com.lexpira.core.annotation.model.MatrixColumnType
import com.lexpira.core.annotation.model.MatrixId
import com.lexpira.core.annotation.model.SynthesisMatrix
import com.lexpira.core.annotation.model.SynthesisMatrixDetail
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.dao.SynthesisMatrixDao
import com.lexpira.core.database.entity.MatrixCellEntity
import com.lexpira.core.database.entity.MatrixColumnEntity
import com.lexpira.core.database.entity.SynthesisMatrixEntity
import com.lexpira.core.document.DocumentId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.util.UUID

/**
 * Persistence contract for Literature Synthesis Matrices (papers × customizable academic columns).
 */
interface SynthesisMatrixRepository {
    suspend fun createMatrix(
        title: String,
        description: String? = null,
        collectionId: CollectionId? = null,
        initialColumns: List<Pair<String, MatrixColumnType>> = emptyList(),
        createdAt: Long,
    ): AppResult<SynthesisMatrixDetail>

    suspend fun renameMatrix(matrixId: MatrixId, title: String, description: String?, updatedAt: Long): AppResult<Unit>

    suspend fun deleteMatrix(matrixId: MatrixId): AppResult<Unit>

    suspend fun allMatrices(): List<SynthesisMatrix>

    fun observeMatrices(): Flow<List<SynthesisMatrix>>

    suspend fun detail(matrixId: MatrixId): SynthesisMatrixDetail?

    fun observeDetail(matrixId: MatrixId): Flow<SynthesisMatrixDetail?>

    suspend fun addColumn(
        matrixId: MatrixId,
        title: String,
        columnType: MatrixColumnType = MatrixColumnType.TEXT,
        updatedAt: Long,
    ): AppResult<MatrixColumn>

    suspend fun updateColumn(
        columnId: MatrixColumnId,
        title: String,
        columnType: MatrixColumnType,
    ): AppResult<Unit>

    suspend fun reorderColumns(matrixId: MatrixId, orderedColumnIds: List<MatrixColumnId>, updatedAt: Long): AppResult<Unit>

    suspend fun deleteColumn(columnId: MatrixColumnId): AppResult<Unit>

    suspend fun upsertCell(
        matrixId: MatrixId,
        documentId: DocumentId,
        columnId: MatrixColumnId,
        content: String,
        linkedAnnotationIds: List<String> = emptyList(),
        updatedAt: Long,
    ): AppResult<MatrixCell>

    /**
     * Appends a highlight or quote snippet (plus optional [annotationId] link) into the target cell,
     * creating the cell if it does not yet exist.
     */
    suspend fun appendHighlightToCell(
        matrixId: MatrixId,
        documentId: DocumentId,
        columnId: MatrixColumnId,
        snippet: String,
        annotationId: String?,
        updatedAt: Long,
    ): AppResult<MatrixCell>

    /** Ensures [documentId] appears as a row in [matrixId] by seeding an empty first-column cell if needed. */
    suspend fun ensureDocumentRow(matrixId: MatrixId, documentId: DocumentId, updatedAt: Long): AppResult<Unit>

    suspend fun removeDocumentRow(matrixId: MatrixId, documentId: DocumentId, updatedAt: Long): AppResult<Unit>
}

class DefaultSynthesisMatrixRepository(
    private val db: LexpiraDatabase,
    private val dao: SynthesisMatrixDao,
    private val json: Json = Json { ignoreUnknownKeys = true; encodeDefaults = true },
) : SynthesisMatrixRepository {

    private val stringListSerializer = ListSerializer(String.serializer())

    override suspend fun createMatrix(
        title: String,
        description: String?,
        collectionId: CollectionId?,
        initialColumns: List<Pair<String, MatrixColumnType>>,
        createdAt: Long,
    ): AppResult<SynthesisMatrixDetail> {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) {
            return AppResult.Err(AppError.InvalidResponse("Matrix title cannot be empty"))
        }
        val matrixId = "mat-${UUID.randomUUID()}"
        val matrixEntity = SynthesisMatrixEntity(
            matrixId = matrixId,
            title = cleanTitle,
            description = description?.trim()?.takeIf { it.isNotEmpty() },
            collectionId = collectionId?.value,
            createdAt = createdAt,
            updatedAt = createdAt,
        )
        val columnEntities = initialColumns
            .filter { it.first.isNotBlank() }
            .mapIndexed { idx, (colTitle, colType) ->
                MatrixColumnEntity(
                    columnId = "mcol-${UUID.randomUUID()}",
                    matrixId = matrixId,
                    title = colTitle.trim(),
                    sortOrder = idx,
                    columnType = colType.name,
                )
            }
        return try {
            db.withTransaction {
                dao.upsertMatrix(matrixEntity)
                if (columnEntities.isNotEmpty()) {
                    dao.upsertColumns(columnEntities)
                }
            }
            AppResult.Ok(
                SynthesisMatrixDetail(
                    matrix = toDomain(matrixEntity),
                    columns = columnEntities.map(::toDomain),
                    cells = emptyList(),
                ),
            )
        } catch (e: Exception) {
            AppResult.Err(AppError.Storage("Could not create synthesis matrix", e))
        }
    }

    override suspend fun renameMatrix(
        matrixId: MatrixId,
        title: String,
        description: String?,
        updatedAt: Long,
    ): AppResult<Unit> {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) {
            return AppResult.Err(AppError.InvalidResponse("Matrix title cannot be empty"))
        }
        return try {
            dao.updateMatrixMeta(
                matrixId = matrixId.value,
                title = cleanTitle,
                description = description?.trim()?.takeIf { it.isNotEmpty() },
                updatedAt = updatedAt,
            )
            AppResult.Ok(Unit)
        } catch (e: Exception) {
            AppResult.Err(AppError.Storage("Could not update matrix", e))
        }
    }

    override suspend fun deleteMatrix(matrixId: MatrixId): AppResult<Unit> = try {
        dao.deleteMatrix(matrixId.value)
        AppResult.Ok(Unit)
    } catch (e: Exception) {
        AppResult.Err(AppError.Storage("Could not delete matrix", e))
    }

    override suspend fun allMatrices(): List<SynthesisMatrix> =
        dao.allMatrices().map(::toDomain)

    override fun observeMatrices(): Flow<List<SynthesisMatrix>> =
        dao.observeAllMatrices().map { list -> list.map(::toDomain) }

    override suspend fun detail(matrixId: MatrixId): SynthesisMatrixDetail? {
        val matrix = dao.matrixById(matrixId.value) ?: return null
        val columns = dao.columnsForMatrix(matrixId.value).map(::toDomain)
        val cells = dao.cellsForMatrix(matrixId.value).map(::toDomain)
        return SynthesisMatrixDetail(toDomain(matrix), columns, cells)
    }

    override fun observeDetail(matrixId: MatrixId): Flow<SynthesisMatrixDetail?> =
        combine(
            dao.observeAllMatrices().map { list -> list.firstOrNull { it.matrixId == matrixId.value } },
            dao.observeColumnsForMatrix(matrixId.value),
            dao.observeCellsForMatrix(matrixId.value),
        ) { matrix, columns, cells ->
            matrix?.let {
                SynthesisMatrixDetail(
                    matrix = toDomain(it),
                    columns = columns.map(::toDomain),
                    cells = cells.map(::toDomain),
                )
            }
        }

    override suspend fun addColumn(
        matrixId: MatrixId,
        title: String,
        columnType: MatrixColumnType,
        updatedAt: Long,
    ): AppResult<MatrixColumn> {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) {
            return AppResult.Err(AppError.InvalidResponse("Column title cannot be empty"))
        }
        return try {
            val existing = dao.columnsForMatrix(matrixId.value)
            val nextOrder = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1
            val entity = MatrixColumnEntity(
                columnId = "mcol-${UUID.randomUUID()}",
                matrixId = matrixId.value,
                title = cleanTitle,
                sortOrder = nextOrder,
                columnType = columnType.name,
            )
            db.withTransaction {
                dao.upsertColumn(entity)
                dao.touchMatrix(matrixId.value, updatedAt)
            }
            AppResult.Ok(toDomain(entity))
        } catch (e: Exception) {
            AppResult.Err(AppError.Storage("Could not add column", e))
        }
    }

    override suspend fun updateColumn(
        columnId: MatrixColumnId,
        title: String,
        columnType: MatrixColumnType,
    ): AppResult<Unit> {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) {
            return AppResult.Err(AppError.InvalidResponse("Column title cannot be empty"))
        }
        return try {
            dao.updateColumn(columnId.value, cleanTitle, columnType.name)
            AppResult.Ok(Unit)
        } catch (e: Exception) {
            AppResult.Err(AppError.Storage("Could not update column", e))
        }
    }

    override suspend fun reorderColumns(
        matrixId: MatrixId,
        orderedColumnIds: List<MatrixColumnId>,
        updatedAt: Long,
    ): AppResult<Unit> = try {
        db.withTransaction {
            orderedColumnIds.forEachIndexed { idx, colId ->
                dao.updateColumnSortOrder(colId.value, idx)
            }
            dao.touchMatrix(matrixId.value, updatedAt)
        }
        AppResult.Ok(Unit)
    } catch (e: Exception) {
        AppResult.Err(AppError.Storage("Could not reorder columns", e))
    }

    override suspend fun deleteColumn(columnId: MatrixColumnId): AppResult<Unit> = try {
        dao.deleteColumn(columnId.value)
        AppResult.Ok(Unit)
    } catch (e: Exception) {
        AppResult.Err(AppError.Storage("Could not delete column", e))
    }

    override suspend fun upsertCell(
        matrixId: MatrixId,
        documentId: DocumentId,
        columnId: MatrixColumnId,
        content: String,
        linkedAnnotationIds: List<String>,
        updatedAt: Long,
    ): AppResult<MatrixCell> = try {
        val existing = dao.cellFor(matrixId.value, documentId.value, columnId.value)
        val cellId = existing?.cellId ?: "mcell-${UUID.randomUUID()}"
        val dedupedLinks = linkedAnnotationIds.filter { it.isNotBlank() }.distinct()
        val entity = MatrixCellEntity(
            cellId = cellId,
            matrixId = matrixId.value,
            documentId = documentId.value,
            columnId = columnId.value,
            content = content,
            linkedAnnotationIdsJson = json.encodeToString(stringListSerializer, dedupedLinks),
            updatedAt = updatedAt,
        )
        db.withTransaction {
            dao.upsertCell(entity)
            dao.touchMatrix(matrixId.value, updatedAt)
        }
        AppResult.Ok(toDomain(entity))
    } catch (e: Exception) {
        AppResult.Err(AppError.Storage("Could not save matrix cell", e))
    }

    override suspend fun appendHighlightToCell(
        matrixId: MatrixId,
        documentId: DocumentId,
        columnId: MatrixColumnId,
        snippet: String,
        annotationId: String?,
        updatedAt: Long,
    ): AppResult<MatrixCell> {
        val cleanSnippet = snippet.trim()
        if (cleanSnippet.isEmpty()) {
            return AppResult.Err(AppError.InvalidResponse("Snippet is empty"))
        }
        val existing = dao.cellFor(matrixId.value, documentId.value, columnId.value)
        val existingContent = existing?.content?.trim().orEmpty()
        val nextContent = if (existingContent.isEmpty()) {
            cleanSnippet
        } else {
            "$existingContent\n\n$cleanSnippet"
        }
        val existingLinks = existing?.let { decodeLinks(it.linkedAnnotationIdsJson) }.orEmpty()
        val nextLinks = buildList {
            addAll(existingLinks)
            if (!annotationId.isNullOrBlank()) add(annotationId)
        }.distinct()
        return upsertCell(
            matrixId = matrixId,
            documentId = documentId,
            columnId = columnId,
            content = nextContent,
            linkedAnnotationIds = nextLinks,
            updatedAt = updatedAt,
        )
    }

    override suspend fun ensureDocumentRow(
        matrixId: MatrixId,
        documentId: DocumentId,
        updatedAt: Long,
    ): AppResult<Unit> {
        val columns = dao.columnsForMatrix(matrixId.value)
        val firstCol = columns.firstOrNull()
            ?: return AppResult.Err(AppError.InvalidResponse("Add at least one column first"))
        val existingForDoc = dao.cellsForMatrix(matrixId.value).any { it.documentId == documentId.value }
        if (existingForDoc) return AppResult.Ok(Unit)
        return when (
            val res = upsertCell(
                matrixId = matrixId,
                documentId = documentId,
                columnId = MatrixColumnId(firstCol.columnId),
                content = "",
                linkedAnnotationIds = emptyList(),
                updatedAt = updatedAt,
            )
        ) {
            is AppResult.Ok -> AppResult.Ok(Unit)
            is AppResult.Err -> res
        }
    }

    override suspend fun removeDocumentRow(
        matrixId: MatrixId,
        documentId: DocumentId,
        updatedAt: Long,
    ): AppResult<Unit> = try {
        db.withTransaction {
            dao.deleteCellsForDocument(matrixId.value, documentId.value)
            dao.touchMatrix(matrixId.value, updatedAt)
        }
        AppResult.Ok(Unit)
    } catch (e: Exception) {
        AppResult.Err(AppError.Storage("Could not remove paper from matrix", e))
    }

    private fun decodeLinks(raw: String): List<String> =
        runCatching { json.decodeFromString(stringListSerializer, raw) }.getOrDefault(emptyList())

    private fun toDomain(entity: SynthesisMatrixEntity): SynthesisMatrix = SynthesisMatrix(
        id = MatrixId(entity.matrixId),
        title = entity.title,
        description = entity.description,
        collectionId = entity.collectionId?.let(::CollectionId),
        createdAt = entity.createdAt,
        updatedAt = entity.updatedAt,
    )

    private fun toDomain(entity: MatrixColumnEntity): MatrixColumn = MatrixColumn(
        id = MatrixColumnId(entity.columnId),
        matrixId = MatrixId(entity.matrixId),
        title = entity.title,
        sortOrder = entity.sortOrder,
        columnType = runCatching { MatrixColumnType.valueOf(entity.columnType) }
            .getOrDefault(MatrixColumnType.TEXT),
    )

    private fun toDomain(entity: MatrixCellEntity): MatrixCell = MatrixCell(
        id = MatrixCellId(entity.cellId),
        matrixId = MatrixId(entity.matrixId),
        documentId = DocumentId(entity.documentId),
        columnId = MatrixColumnId(entity.columnId),
        content = entity.content,
        linkedAnnotationIds = decodeLinks(entity.linkedAnnotationIdsJson),
        updatedAt = entity.updatedAt,
    )
}
