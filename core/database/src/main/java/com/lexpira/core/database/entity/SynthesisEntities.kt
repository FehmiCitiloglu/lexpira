package com.lexpira.core.database.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Phase 4 (schema v9) figure / diagram / table excerpt cropped from a PDF page and stored
 * as a local PNG under `filesDir/excerpts/`. Embedded inside notes with
 * `![caption](excerpt://<excerptId>)`.
 *
 * Deleting the source document sets [documentId] to null (`SET_NULL`) so the excerpt image
 * and [documentTitleSnapshot] remain readable inside synthesis notes.
 */
@Entity(
    tableName = "figure_excerpts",
    indices = [Index("documentId"), Index("createdAt")],
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["documentId"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
)
data class FigureExcerptEntity(
    @PrimaryKey val excerptId: String,
    val documentId: String?,
    val documentTitleSnapshot: String,
    val pageIndex: Int,
    /** JSON-encoded PageRect in PDF points (empty string or "{}" if full/unspecified). */
    val cropRectJson: String,
    /** Safe single-segment filename relative to `filesDir/excerpts/` (e.g. `<id>.png`). */
    val imageFileName: String,
    val caption: String,
    val ocrText: String?,
    val createdAt: Long,
)

/**
 * Cross-document literature synthesis matrix (rows = papers, columns = customizable
 * academic dimensions such as Research Question, Methodology, Dataset, Key Findings).
 */
@Entity(
    tableName = "synthesis_matrices",
    indices = [Index("collectionId"), Index("updatedAt")],
)
data class SynthesisMatrixEntity(
    @PrimaryKey val matrixId: String,
    val title: String,
    val description: String?,
    val collectionId: String?,
    val createdAt: Long,
    val updatedAt: Long,
)

/** One column definition inside a [SynthesisMatrixEntity]. */
@Entity(
    tableName = "matrix_columns",
    indices = [Index("matrixId"), Index("matrixId", "sortOrder")],
    foreignKeys = [
        ForeignKey(
            entity = SynthesisMatrixEntity::class,
            parentColumns = ["matrixId"],
            childColumns = ["matrixId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class MatrixColumnEntity(
    @PrimaryKey val columnId: String,
    val matrixId: String,
    val title: String,
    val sortOrder: Int,
    /** One of `TEXT`, `RATING`, `TAGS`. */
    val columnType: String,
)

/**
 * One cell in a [SynthesisMatrixEntity] at the intersection of ([documentId], [columnId]).
 * [linkedAnnotationIdsJson] is a JSON array of annotation IDs referenced by this cell.
 */
@Entity(
    tableName = "matrix_cells",
    indices = [
        Index("matrixId"),
        Index("columnId"),
        Index("documentId"),
        Index(value = ["matrixId", "documentId", "columnId"], unique = true),
    ],
    foreignKeys = [
        ForeignKey(
            entity = SynthesisMatrixEntity::class,
            parentColumns = ["matrixId"],
            childColumns = ["matrixId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = MatrixColumnEntity::class,
            parentColumns = ["columnId"],
            childColumns = ["columnId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class MatrixCellEntity(
    @PrimaryKey val cellId: String,
    val matrixId: String,
    val documentId: String,
    val columnId: String,
    val content: String,
    val linkedAnnotationIdsJson: String,
    val updatedAt: Long,
)
