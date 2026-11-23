package com.lexpira.core.database.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Bibliographic metadata, reading workflow status, pin state, and domain hint for a library PDF.
 * Cascaded when the parent document is deleted.
 */
@Entity(
    tableName = "document_metadata",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["documentId"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index("readingStatus"),
        Index("pinned"),
        Index("citekey"),
        Index("doi"),
        Index("arxivId"),
    ],
)
data class DocumentMetadataEntity(
    @PrimaryKey val documentId: String,
    val displayTitle: String? = null,
    /** JSON-encoded List<AuthorName>. */
    val authorsJson: String = "[]",
    val publicationYear: Int? = null,
    val venue: String? = null,
    val volume: String? = null,
    val issue: String? = null,
    val pages: String? = null,
    val doi: String? = null,
    val arxivId: String? = null,
    val isbn: String? = null,
    val citekey: String? = null,
    val abstractText: String? = null,
    /** TO_READ | READING | COMPLETED */
    val readingStatus: String = "TO_READ",
    val pinned: Boolean = false,
    val domainHint: String? = null,
    /** USER | PDF_INFO | CROSSREF | ARXIV | OPENALEX | BIBTEX */
    val metadataSource: String = "PDF_INFO",
    val updatedAt: Long = 0L,
)

/**
 * User-defined library shelf (e.g., course, research project, literature review topic).
 */
@Entity(tableName = "library_shelves")
data class LibraryShelfEntity(
    @PrimaryKey val shelfId: String,
    val name: String,
    val description: String? = null,
    val colorArgb: Int? = null,
    val sortOrder: Int = 0,
    val createdAt: Long = 0L,
)

/**
 * Many-to-many membership linking documents to library shelves.
 */
@Entity(
    tableName = "shelf_documents",
    primaryKeys = ["shelfId", "documentId"],
    foreignKeys = [
        ForeignKey(
            entity = LibraryShelfEntity::class,
            parentColumns = ["shelfId"],
            childColumns = ["shelfId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["documentId"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index("documentId"),
    ],
)
data class ShelfDocumentEntity(
    val shelfId: String,
    val documentId: String,
)
