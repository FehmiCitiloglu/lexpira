package com.lexpira.core.database.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Standalone FTS4 full-text index across extracted PDF page text (digital + OCR).
 * Kept in sync explicitly by the indexing worker & repository layer (no SQLite triggers).
 */
@Fts4
@Entity(tableName = "pdf_page_fts")
data class PdfPageFtsEntity(
    val documentId: String,
    val revisionId: String,
    val stablePageId: String,
    val pageIndex: String,
    val documentTitle: String,
    val pageText: String,
    val sourceType: String,
)

/**
 * Tracks per-document background indexing progress and revision freshness.
 */
@Entity(
    tableName = "pdf_index_status",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["documentId"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["status"]),
        Index(value = ["revisionId"]),
    ],
)
data class PdfIndexStatusEntity(
    @PrimaryKey val documentId: String,
    val revisionId: String,
    val indexedPages: Int,
    val totalPages: Int,
    val chunkCount: Int,
    /** PENDING | INDEXING | PAUSED | INDEXED | STALE | FAILED */
    val status: String,
    val lastError: String? = null,
    val updatedAt: Long,
)

/**
 * Persisted non-secret metadata for multi-instance AI provider connections.
 * API keys are NEVER stored here — they live strictly in Keystore-backed CredentialStore.
 */
@Entity(
    tableName = "ai_provider_connections",
    indices = [
        Index(value = ["definitionId"]),
        Index(value = ["enabled"]),
    ],
)
data class AiProviderConnectionEntity(
    @PrimaryKey val connectionId: String,
    val definitionId: String,
    val displayName: String,
    val baseUrl: String,
    val protocol: String,
    val authScheme: String,
    val isLocal: Boolean,
    val allowCleartextLan: Boolean,
    val enabled: Boolean,
    val requiresApiKey: Boolean,
    val defaultModelId: String? = null,
    val defaultEmbeddingModelId: String? = null,
    val defaultRerankModelId: String? = null,
    val defaultVisionModelId: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

/**
 * Per-task AI provider/model routing configuration.
 */
@Entity(
    tableName = "ai_task_routes",
    indices = [
        Index(value = ["connectionId"]),
    ],
)
data class AiTaskRouteEntity(
    @PrimaryKey val taskType: String,
    val connectionId: String,
    val modelId: String? = null,
    val fallbackPolicy: String,
    val enabled: Boolean,
    val updatedAt: Long,
)

/**
 * Layout-aware, revision-pinned research chunk produced from PDF pages, OCR output,
 * highlights, comments, margin notes, and user research notes.
 */
@Entity(
    tableName = "research_chunks",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["documentId"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["documentId"]),
        Index(value = ["documentId", "documentRevisionId"]),
        Index(value = ["documentId", "primaryPageIndex"]),
        Index(value = ["sourceType"]),
        Index(value = ["sourceEntityId"]),
        Index(value = ["contentHash"]),
    ],
)
data class ResearchChunkEntity(
    @PrimaryKey val chunkId: String,
    val documentId: String?,
    val documentRevisionId: String?,
    /** PDF_TEXT | OCR_TEXT | HIGHLIGHT | COMMENT | MARGIN_NOTE | RESEARCH_NOTE | QUOTATION */
    val sourceType: String,
    val sourceEntityId: String? = null,
    val stablePageIdsJson: String,
    val pageIndicesJson: String,
    val primaryPageIndex: Int,
    val sectionId: String? = null,
    val headingPathJson: String,
    val text: String,
    val textStartOffset: Int,
    val textEndOffset: Int,
    val sourceTextAnchorId: String? = null,
    val geometryQuadsJson: String,
    /** PDF_EMBEDDED | OCR_TEXT | USER_ANNOTATION | USER_NOTE */
    val extractionMethod: String,
    val contentHash: String,
    val chunkingVersion: Int,
    val language: String? = null,
    val tokenEstimate: Int,
    val createdAt: Long,
    val updatedAt: Long,
)

/**
 * Standalone FTS4 index mirroring [ResearchChunkEntity] for 100% offline sparse retrieval.
 */
@Fts4
@Entity(tableName = "research_chunks_fts")
data class ResearchChunksFtsEntity(
    val chunkId: String,
    val documentId: String,
    val sourceType: String,
    val headingText: String,
    val bodyText: String,
)

/**
 * Immutable profile isolating embeddings by provider connection, model, revision,
 * vector dimensionality, distance metric, and preprocessing version.
 * Vectors from different profiles are NEVER compared against each other.
 */
@Entity(
    tableName = "embedding_profiles",
    indices = [
        Index(value = ["providerConnectionId", "modelId"]),
        Index(value = ["active"]),
    ],
)
data class EmbeddingProfileEntity(
    @PrimaryKey val profileId: String,
    val providerConnectionId: String,
    val modelId: String,
    val modelRevision: String,
    val dimensions: Int,
    /** COSINE | DOT | L2 */
    val distanceMetric: String,
    /** L2 | NONE */
    val normalizationMethod: String,
    val taskEncoding: String,
    val preprocessingVersion: Int,
    val active: Boolean,
    val createdAt: Long,
)

/**
 * Persisted dense vector for a single [ResearchChunkEntity] under one [EmbeddingProfileEntity].
 * Stored as little-endian Float32 bytes so zero native libraries are required (16 KiB safe).
 */
@Entity(
    tableName = "chunk_embeddings",
    foreignKeys = [
        ForeignKey(
            entity = EmbeddingProfileEntity::class,
            parentColumns = ["profileId"],
            childColumns = ["profileId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = ResearchChunkEntity::class,
            parentColumns = ["chunkId"],
            childColumns = ["chunkId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["profileId", "chunkId"], unique = true),
        Index(value = ["profileId", "documentId"]),
        Index(value = ["chunkId"]),
    ],
)
data class ChunkEmbeddingEntity(
    @PrimaryKey val embeddingId: String,
    val profileId: String,
    val chunkId: String,
    val documentId: String?,
    val dimensions: Int,
    val vectorBlob: ByteArray,
    val contentHash: String,
    val createdAt: Long,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ChunkEmbeddingEntity) return false
        return embeddingId == other.embeddingId &&
            profileId == other.profileId &&
            chunkId == other.chunkId &&
            documentId == other.documentId &&
            dimensions == other.dimensions &&
            vectorBlob.contentEquals(other.vectorBlob) &&
            contentHash == other.contentHash &&
            createdAt == other.createdAt
    }

    override fun hashCode(): Int {
        var result = embeddingId.hashCode()
        result = 31 * result + profileId.hashCode()
        result = 31 * result + chunkId.hashCode()
        result = 31 * result + (documentId?.hashCode() ?: 0)
        result = 31 * result + dimensions
        result = 31 * result + vectorBlob.contentHashCode()
        result = 31 * result + contentHash.hashCode()
        result = 31 * result + createdAt.hashCode()
        return result
    }
}

/**
 * Persisted dense vector for a user research note (`annotations.annotationId`) under one [EmbeddingProfileEntity].
 */
@Entity(
    tableName = "note_embeddings",
    foreignKeys = [
        ForeignKey(
            entity = EmbeddingProfileEntity::class,
            parentColumns = ["profileId"],
            childColumns = ["profileId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = AnnotationEntity::class,
            parentColumns = ["annotationId"],
            childColumns = ["annotationId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["profileId", "annotationId"], unique = true),
        Index(value = ["profileId", "documentId"]),
        Index(value = ["annotationId"]),
    ],
)
data class NoteEmbeddingEntity(
    @PrimaryKey val embeddingId: String,
    val profileId: String,
    val annotationId: String,
    val documentId: String?,
    val dimensions: Int,
    val vectorBlob: ByteArray,
    val contentHash: String,
    val createdAt: Long,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is NoteEmbeddingEntity) return false
        return embeddingId == other.embeddingId &&
            profileId == other.profileId &&
            annotationId == other.annotationId &&
            documentId == other.documentId &&
            dimensions == other.dimensions &&
            vectorBlob.contentEquals(other.vectorBlob) &&
            contentHash == other.contentHash &&
            createdAt == other.createdAt
    }

    override fun hashCode(): Int {
        var result = embeddingId.hashCode()
        result = 31 * result + profileId.hashCode()
        result = 31 * result + annotationId.hashCode()
        result = 31 * result + (documentId?.hashCode() ?: 0)
        result = 31 * result + dimensions
        result = 31 * result + vectorBlob.contentHashCode()
        result = 31 * result + contentHash.hashCode()
        result = 31 * result + createdAt.hashCode()
        return result
    }
}

/**
 * Source-backed semantic research concept (never treated as verified fact unless confirmed).
 */
@Entity(
    tableName = "research_concepts",
    indices = [
        Index(value = ["normalizedName"], unique = true),
        Index(value = ["reviewStatus"]),
    ],
)
data class ResearchConceptEntity(
    @PrimaryKey val conceptId: String,
    val canonicalName: String,
    val normalizedName: String,
    val description: String? = null,
    val domainHint: String? = null,
    val extractionMethod: String,
    val modelProvenance: String? = null,
    /** UNREVIEWED | CONFIRMED | REJECTED */
    val reviewStatus: String,
    val createdAt: Long,
    val updatedAt: Long,
)

/**
 * Evidence-backed occurrence linking a [ResearchConceptEntity] to a concrete document revision,
 * stable page, chunk, or research note.
 */
@Entity(
    tableName = "concept_occurrences",
    foreignKeys = [
        ForeignKey(
            entity = ResearchConceptEntity::class,
            parentColumns = ["conceptId"],
            childColumns = ["conceptId"],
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
        Index(value = ["conceptId"]),
        Index(value = ["documentId"]),
        Index(value = ["annotationId"]),
        Index(value = ["chunkId"]),
    ],
)
data class ConceptOccurrenceEntity(
    @PrimaryKey val occurrenceId: String,
    val conceptId: String,
    val documentId: String?,
    val documentRevisionId: String? = null,
    val stablePageId: String? = null,
    val pageIndex: Int,
    val chunkId: String? = null,
    val annotationId: String? = null,
    /** MENTIONS | DEFINES | SUPPORTS | CONTRADICTS | EXPLAINS | RELATED_TO | DERIVED_FROM */
    val relationType: String,
    val evidenceQuote: String,
    val confidence: Float? = null,
    val extractionMethod: String,
    val modelProvenance: String? = null,
    val confirmedByUser: Boolean,
    val createdAt: Long,
)

/**
 * Per-provider, per-task observability metrics (actual measured duration, TTFT, and
 * provider-reported token usage only — never fabricated).
 */
@Entity(
    tableName = "ai_usage_metrics",
    indices = [
        Index(value = ["providerConnectionId", "createdAt"]),
        Index(value = ["taskType", "createdAt"]),
        Index(value = ["createdAt"]),
    ],
)
data class AiUsageMetricsEntity(
    @PrimaryKey(autoGenerate = true) val metricId: Long = 0L,
    val providerConnectionId: String,
    val modelId: String,
    val taskType: String,
    val requestDurationMs: Long,
    val timeToFirstTokenMs: Long? = null,
    val inputTokens: Int? = null,
    val outputTokens: Int? = null,
    val estimatedCostUsd: Double? = null,
    val errorType: String? = null,
    val cancelled: Boolean = false,
    val fallbackUsed: Boolean = false,
    val createdAt: Long,
)
