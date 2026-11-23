package com.lexpira.core.annotation.repository.impl

import com.lexpira.core.annotation.model.AnchorId
import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.model.AnnotationId
import com.lexpira.core.annotation.model.AnnotationPayload
import com.lexpira.core.annotation.model.AnnotationType
import com.lexpira.core.annotation.model.DocumentTextAnchor
import com.lexpira.core.annotation.model.ExtractionMethod
import com.lexpira.core.annotation.model.PageGeometry
import com.lexpira.core.annotation.model.TextQuad
import com.lexpira.core.database.entity.AnnotationEntity
import com.lexpira.core.database.entity.TextAnchorEntity
import com.lexpira.core.document.DocumentId
import kotlinx.serialization.json.Json

/**
 * Entity <-> domain mapping for the annotation layer. Payload JSON is decoded
 * tolerantly: unknown/older payloads degrade to [AnnotationPayload.None] instead of
 * crashing (documented forward/backward compatibility rule).
 */
class AnnotationMappers(
    private val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        classDiscriminator = "type"
    },
) {

    fun toDomain(row: com.lexpira.core.database.dao.AnnotationWithAnchors): Annotation {
        val entity = row.annotation
        val anchors = row.anchors
        return Annotation(
            id = AnnotationId(entity.annotationId),
            documentId = entity.documentId?.let(::DocumentId),
            documentRevision = entity.documentRevision,
            type = runCatching { AnnotationType.valueOf(entity.type) }.getOrDefault(AnnotationType.RESEARCH_REFERENCE),
            anchors = anchors.sortedBy { it.ordinal }.map { toDomain(it) },
            authorLocalId = entity.authorLocalId,
            colorArgb = entity.colorArgb,
            opacity = entity.opacity,
            title = entity.title,
            content = entity.content,
            payload = decodePayload(entity.payloadJson),
            createdAt = entity.createdAt,
            updatedAt = entity.updatedAt,
            deletedAt = entity.deletedAt,
            annotationVersion = entity.annotationVersion,
        )
    }

    fun toEntity(annotation: Annotation): AnnotationEntity = AnnotationEntity(
        annotationId = annotation.id.value,
        documentId = annotation.documentId?.value,
        documentRevision = annotation.documentRevision,
        type = annotation.type.name,
        authorLocalId = annotation.authorLocalId,
        colorArgb = annotation.colorArgb,
        opacity = annotation.opacity,
        title = annotation.title,
        content = annotation.content,
        payloadJson = encodePayload(annotation.payload),
        createdAt = annotation.createdAt,
        updatedAt = annotation.updatedAt,
        deletedAt = annotation.deletedAt,
        annotationVersion = annotation.annotationVersion,
    )

    fun toEntity(anchor: DocumentTextAnchor, annotationId: String, ordinal: Int): TextAnchorEntity =
        TextAnchorEntity(
            anchorId = anchor.id.value,
            annotationId = annotationId,
            documentId = anchor.documentId.value,
            documentRevision = anchor.documentRevision,
            ordinal = ordinal,
            startPageIndex = anchor.startPageIndex,
            endPageIndex = anchor.endPageIndex,
            selectedText = anchor.selectedText,
            exactTextHash = anchor.exactTextHash,
            prefixText = anchor.prefixText,
            suffixText = anchor.suffixText,
            startTextOffset = anchor.startTextOffset,
            endTextOffset = anchor.endTextOffset,
            pageGeometryJson = json.encodeToString(anchor.pageGeometry),
            extractionMethod = anchor.extractionMethod.name,
            extractionVersion = anchor.extractionVersion,
            anchorVersion = anchor.anchorVersion,
            createdAt = anchor.createdAt,
            updatedAt = anchor.updatedAt,
        )

    fun toDomain(entity: TextAnchorEntity): DocumentTextAnchor = DocumentTextAnchor(
        id = AnchorId(entity.anchorId),
        documentId = DocumentId(entity.documentId),
        documentRevision = entity.documentRevision,
        startPageIndex = entity.startPageIndex,
        endPageIndex = entity.endPageIndex,
        selectedText = entity.selectedText,
        exactTextHash = entity.exactTextHash,
        prefixText = entity.prefixText,
        suffixText = entity.suffixText,
        startTextOffset = entity.startTextOffset,
        endTextOffset = entity.endTextOffset,
        pageGeometry = decodeGeometry(entity.pageGeometryJson),
        extractionMethod = runCatching { ExtractionMethod.valueOf(entity.extractionMethod) }
            .getOrDefault(ExtractionMethod.EMBEDDED_PDF_TEXT),
        extractionVersion = entity.extractionVersion,
        anchorVersion = entity.anchorVersion,
        createdAt = entity.createdAt,
        updatedAt = entity.updatedAt,
    )

    private fun decodePayload(payloadJson: String): AnnotationPayload =
        runCatching { json.decodeFromString<AnnotationPayload>(payloadJson) }
            .getOrDefault(AnnotationPayload.None())

    private fun encodePayload(payload: AnnotationPayload): String =
        json.encodeToString(AnnotationPayload.serializer(), payload)

    private fun decodeGeometry(pageGeometryJson: String): List<PageGeometry> =
        runCatching { json.decodeFromString<List<PageGeometry>>(pageGeometryJson) }
            .getOrDefault(emptyList())
}