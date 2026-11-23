package com.lexpira.core.annotation.export

import kotlinx.serialization.Serializable

/**
 * Portable snapshot DTO set for research export/backup. Deliberately FLAT, plain
 * values only: no file paths, no URIs, no credentials — a backup can never leak
 * storage locations or keys (covered by tests). Quads are plain floats tagged with
 * their page index so a snapshot is self-describing.
 *
 * [ResearchExportBundle] is the in-memory snapshot the exporters consume;
 * [ResearchBackup] is its versioned serialized envelope.
 */

@Serializable
data class ResearchBackup(
    val version: Int = CURRENT_BACKUP_VERSION,
    val exportedAt: Long = 0L,
    val data: ResearchExportBundle = ResearchExportBundle(),
) {
    companion object {
        const val CURRENT_BACKUP_VERSION = 1
    }
}

@Serializable
data class ResearchExportBundle(
    val documents: List<BackupDocument> = emptyList(),
    val annotations: List<BackupAnnotation> = emptyList(),
    val anchors: List<BackupAnchor> = emptyList(),
    val threads: List<BackupThread> = emptyList(),
    val comments: List<BackupComment> = emptyList(),
    val tags: List<BackupTag> = emptyList(),
    val tagAssignments: List<BackupTagAssignment> = emptyList(),
    val collections: List<BackupCollection> = emptyList(),
    val collectionItems: List<BackupCollectionItem> = emptyList(),
    val relations: List<BackupRelation> = emptyList(),
    val categories: List<BackupCategory> = emptyList(),
)

@Serializable
data class BackupDocument(
    val documentId: String,
    val title: String,
    val originalFileName: String? = null,
    val revision: Int = 0,
)

@Serializable
data class BackupAnnotation(
    val annotationId: String,
    /** Null for standalone synthesis notes. */
    val documentId: String? = null,
    val documentRevision: Int = 0,
    val type: String,
    val authorLocalId: String = "local-user",
    val colorArgb: Long = 0L,
    val opacity: Float = 1f,
    val title: String? = null,
    val content: String? = null,
    /** Flattened payload fields (typed payload lives in the app database). */
    val payloadType: String = "NONE",
    val noteType: String? = null,
    val categoryId: String? = null,
    val isAiGenerated: Boolean = false,
    val aiProvenance: String? = null,
    /** TextMark payload specifics (semantic + user color override). */
    val payloadSemantic: String? = null,
    val payloadColorArgbOverride: Long? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val deletedAt: Long? = null,
    val annotationVersion: Int = 1,
)

@Serializable
data class BackupAnchor(
    val anchorId: String,
    val annotationId: String,
    val ordinal: Int = 0,
    val documentId: String,
    val documentRevision: Int = 0,
    val startPageIndex: Int,
    val endPageIndex: Int,
    val selectedText: String,
    val exactTextHash: String = "",
    val prefixText: String = "",
    val suffixText: String = "",
    val startTextOffset: Int = 0,
    val endTextOffset: Int = 0,
    val quads: List<BackupQuad> = emptyList(),
    val extractionMethod: String = "EMBEDDED_PDF_TEXT",
    val extractionVersion: Int = 1,
    val anchorVersion: Int = 1,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
)

@Serializable
data class BackupQuad(
    val pageIndex: Int,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)

@Serializable
data class BackupThread(
    val threadId: String,
    val annotationId: String,
    val rootCommentId: String,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
)

@Serializable
data class BackupComment(
    val commentId: String,
    val threadId: String,
    val parentCommentId: String? = null,
    val body: String,
    val status: String = "ACTIVE",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
)

@Serializable
data class BackupTag(
    val tagId: String,
    val name: String,
    val normalizedName: String,
    val colorArgb: Long? = null,
    val createdAt: Long = 0L,
)

@Serializable
data class BackupTagAssignment(
    val annotationId: String,
    val tagId: String,
)

@Serializable
data class BackupCollection(
    val collectionId: String,
    val name: String,
    val description: String? = null,
    val createdAt: Long = 0L,
)

@Serializable
data class BackupCollectionItem(
    val collectionId: String,
    val annotationId: String,
)

@Serializable
data class BackupRelation(
    val relationId: String,
    val fromType: String,
    val fromId: String,
    val relation: String,
    val toType: String,
    val toId: String,
    val createdAt: Long = 0L,
)

@Serializable
data class BackupCategory(
    val categoryId: String,
    val name: String,
    val colorArgb: Long? = null,
    val sortOrder: Int = 0,
)

/** Result of validating a backup's referential integrity before restoring it. */
data class RestoreReport(
    val valid: Boolean,
    val errors: List<String>,
    val danglingRelations: Int,
)