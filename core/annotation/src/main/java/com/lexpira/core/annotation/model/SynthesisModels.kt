package com.lexpira.core.annotation.model

import com.lexpira.core.document.DocumentId
import com.lexpira.core.document.PageRect

/**
 * Domain models for Research Workspace 2.0 (Phase 4):
 * - [FigureExcerpt]: cropped PDF figure/table/diagram saved locally under `filesDir/excerpts/`
 *   and embeddable into any note via `![caption](excerpt://<id>)`.
 * - [SynthesisMatrix], [MatrixColumn], [MatrixCell]: cross-paper literature synthesis matrix.
 */

@JvmInline
value class FigureExcerptId(val value: String)

data class FigureExcerpt(
    val id: FigureExcerptId,
    val documentId: DocumentId?,
    val documentTitleSnapshot: String,
    val pageIndex: Int,
    val cropRect: PageRect?,
    val imageFileName: String,
    val caption: String,
    val ocrText: String?,
    val createdAt: Long,
) {
    /** Produces safe Markdown embed syntax recognized by the rich academic Markdown renderer. */
    fun markdownEmbed(): String {
        val safeCaption = caption
            .replace("\n", " ")
            .replace("[", "(")
            .replace("]", ")")
            .trim()
            .ifBlank { "Figure (p. ${pageIndex + 1})" }
        return "![$safeCaption](excerpt://${id.value})"
    }
}

@JvmInline
value class MatrixId(val value: String)

@JvmInline
value class MatrixColumnId(val value: String)

@JvmInline
value class MatrixCellId(val value: String)

enum class MatrixColumnType {
    TEXT,
    RATING,
    TAGS,
}

data class SynthesisMatrix(
    val id: MatrixId,
    val title: String,
    val description: String?,
    val collectionId: CollectionId?,
    val createdAt: Long,
    val updatedAt: Long,
)

data class MatrixColumn(
    val id: MatrixColumnId,
    val matrixId: MatrixId,
    val title: String,
    val sortOrder: Int,
    val columnType: MatrixColumnType = MatrixColumnType.TEXT,
)

data class MatrixCell(
    val id: MatrixCellId,
    val matrixId: MatrixId,
    val documentId: DocumentId,
    val columnId: MatrixColumnId,
    val content: String,
    val linkedAnnotationIds: List<String> = emptyList(),
    val updatedAt: Long,
)

data class SynthesisMatrixDetail(
    val matrix: SynthesisMatrix,
    val columns: List<MatrixColumn>,
    val cells: List<MatrixCell>,
) {
    /** Distinct document IDs currently represented as rows in this matrix, in deterministic order. */
    val documentIds: List<DocumentId>
        get() = cells.map { it.documentId }.distinctBy { it.value }

    fun cellAt(documentId: DocumentId, columnId: MatrixColumnId): MatrixCell? =
        cells.firstOrNull { it.documentId == documentId && it.columnId == columnId }
}
