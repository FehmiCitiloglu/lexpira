package com.lexpira.core.document

/**
 * Domain models for the document layer. Coordinates in this module are always
 * PDF page coordinates (points, origin at the page's top-left), never screen pixels.
 */

@JvmInline
@kotlinx.serialization.Serializable
value class DocumentId(val value: String)

enum class StorageMode {
    /** Bytes copied into app-private storage at import. */
    COPIED,

    /** Original file referenced in place via a persisted SAF permission. */
    REFERENCED,
}

data class LibraryDocument(
    val id: DocumentId,
    val title: String,
    val pageCount: Int,
    val sizeBytes: Long,
    val addedAt: Long,
    val lastOpenedAt: Long,
    /** 0..1 across the whole document, derived from the reading position. */
    val progress: Float,
    val appearanceOverrideId: String?,
    val accessRevoked: Boolean,
)

data class ReadingPosition(
    val pageIndex: Int,
    val pageOffsetFraction: Float,
    val zoom: Float,
    val updatedAt: Long,
)

/**
 * Forward-compatible annotation anchor (schema version [CURRENT_ANCHOR_VERSION]).
 * The pair (pageX, pageY) is stable PDF space; the surrounding text enables
 * re-binding if the document revision changes slightly.
 */
data class DocumentAnchor(
    val anchorId: Long = 0,
    val documentId: DocumentId,
    val anchorVersion: Int = CURRENT_ANCHOR_VERSION,
    val pageIndex: Int,
    val pageX: Float,
    val pageY: Float,
    val selectedText: String,
    val textPrefix: String,
    val textSuffix: String,
    val documentRevision: Int,
    val createdAt: Long,
) {
    companion object {
        const val CURRENT_ANCHOR_VERSION = 1
    }
}

/** Result of opening a document for reading. */
sealed interface DocumentSource {
    /** Bytes were copied into app storage; opened via the given absolute file path. */
    data class LocalCopy(val absolutePath: String) : DocumentSource

    /** Original document referenced in place. */
    data class ReferencedUri(val uri: String) : DocumentSource
}

/** PDF-level metadata reported by the engine during import. */
data class DocumentTechnicalMetadata(
    val pageCount: Int,
    val title: String?,
    val isPasswordProtected: Boolean,
)