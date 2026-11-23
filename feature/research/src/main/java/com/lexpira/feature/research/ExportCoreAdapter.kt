package com.lexpira.feature.research

import com.lexpira.core.annotation.export.BackupAnchor
import com.lexpira.core.annotation.export.BackupAnnotation
import com.lexpira.core.annotation.export.BackupCategory
import com.lexpira.core.annotation.export.BackupCollection
import com.lexpira.core.annotation.export.BackupCollectionItem
import com.lexpira.core.annotation.export.BackupComment
import com.lexpira.core.annotation.export.BackupDocument
import com.lexpira.core.annotation.export.BackupQuad
import com.lexpira.core.annotation.export.BackupRelation
import com.lexpira.core.annotation.export.BackupTag
import com.lexpira.core.annotation.export.BackupTagAssignment
import com.lexpira.core.annotation.export.BackupThread
import com.lexpira.core.annotation.export.CitationFormatter
import com.lexpira.core.annotation.export.JsonBackupService
import com.lexpira.core.annotation.export.MarkdownExporter
import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.model.AnnotationId
import com.lexpira.core.annotation.model.AnnotationPayload
import com.lexpira.core.annotation.model.AnnotationRelation
import com.lexpira.core.annotation.model.AnnotationType
import com.lexpira.core.annotation.model.AnchorId
import com.lexpira.core.annotation.model.CategoryId
import com.lexpira.core.annotation.model.Comment
import com.lexpira.core.annotation.model.CommentId
import com.lexpira.core.annotation.model.CommentStatus
import com.lexpira.core.annotation.model.CommentThread
import com.lexpira.core.annotation.model.DocumentTextAnchor
import com.lexpira.core.annotation.model.ExtractionMethod
import com.lexpira.core.annotation.model.HighlightSemantic
import com.lexpira.core.annotation.model.NoteCategory
import com.lexpira.core.annotation.model.NoteType
import com.lexpira.core.annotation.model.PageGeometry
import com.lexpira.core.annotation.model.RefType
import com.lexpira.core.annotation.model.RelationType
import com.lexpira.core.annotation.model.SourceReference
import com.lexpira.core.annotation.model.Tag
import com.lexpira.core.annotation.model.TagId
import com.lexpira.core.annotation.model.TextQuad
import com.lexpira.core.annotation.model.ThreadId
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.document.DocumentId

/**
 * Binds the research UI to the REAL core export services
 * (`com.lexpira.core.annotation.export`) so the app has exactly ONE on-disk backup
 * format — the versioned, integrity-validated `ResearchBackup` — instead of a
 * parallel UI-local format. The local [ResearchExportApi] interface stays as the
 * UI's seam (and the pure fallback remains as the reference/test implementation);
 * this adapter maps the UI's domain-typed bundle onto the core flat DTOs and back.
 */
object CoreResearchExportApi : ResearchExportApi {

    private val service = JsonBackupService()

    override fun exportMarkdown(bundle: ResearchExportBundle): String =
        MarkdownExporter.export(bundle.toCore())

    override fun exportMarkdownWithStyle(
        bundle: ResearchExportBundle,
        bibliographyByDocId: Map<String, com.lexpira.core.document.bibliography.BibliographicMetadata>,
        citationStyleId: com.lexpira.core.annotation.export.CitationStyleId,
    ): String = MarkdownExporter.exportWithStyle(bundle.toCore(), bibliographyByDocId, citationStyleId)

    override fun toJson(bundle: ResearchExportBundle): String =
        service.toJson(bundle.toCore(), exportedAt = bundle.exportedAt)

    override fun parseBackup(json: String): AppResult<ResearchBackup> =
        when (val parsed = service.parse(json)) {
            is AppResult.Err -> parsed
            is AppResult.Ok -> {
                when (val converted = service.toBundle(parsed.value)) {
                    is AppResult.Err -> converted
                    is AppResult.Ok -> AppResult.Ok(converted.value.toLocal(parsed.value.exportedAt))
                }
            }
        }

    override fun toBundle(backup: ResearchBackup): AppResult<ResearchExportBundle> =
        AppResult.Ok(backup.toBundleLocal()) // already validated during parseBackup

    override fun formatCitation(ref: SourceReference, noteBody: String?): String =
        CitationFormatter.formatCitation(ref, noteBody)

    override fun formatShort(ref: SourceReference): String =
        CitationFormatter.formatShort(ref)
}

// ---- domain bundle -> core DTOs -------------------------------------------

internal fun ResearchExportBundle.toCore(): com.lexpira.core.annotation.export.ResearchExportBundle {
    val anchors = ArrayList<BackupAnchor>()
    val flatAnnotations = ArrayList<BackupAnnotation>()
    for (annotation in annotations) {
        flatAnnotations += annotation.toBackup()
        annotation.anchors.sortedBy { it.id.value }.forEachIndexed { index, anchor ->
            anchors += anchor.toBackup(annotation.id.value, index)
        }
    }
    val flatComments = ArrayList<BackupComment>()
    for (thread in commentThreads) {
        thread.comments.sortedWith(compareBy({ it.createdAt }, { it.id.value })).forEach { comment ->
            flatComments += BackupComment(
                commentId = comment.id.value,
                threadId = comment.threadId.value,
                parentCommentId = comment.parentCommentId?.value,
                body = comment.body,
                status = comment.status.name,
                createdAt = comment.createdAt,
                updatedAt = comment.updatedAt,
            )
        }
    }
    return com.lexpira.core.annotation.export.ResearchExportBundle(
        documents = documents.map {
            BackupDocument(it.documentId.value, it.title, null, it.documentRevision)
        },
        annotations = flatAnnotations,
        anchors = anchors,
        threads = commentThreads.map {
            BackupThread(it.id.value, it.annotationId.value, it.rootCommentId.value, it.createdAt, it.updatedAt)
        },
        comments = flatComments,
        tags = tags.map {
            BackupTag(it.id.value, it.name, it.normalizedName, it.colorArgb, it.createdAt)
        },
        tagAssignments = tagAssignments.map { BackupTagAssignment(it.annotationId, it.tagId) },
        collections = collections.map {
            BackupCollection(it.id.value, it.name, it.description, it.createdAt)
        },
        collectionItems = collectionMemberships.map { BackupCollectionItem(it.collectionId, it.annotationId) },
        relations = relations.map {
            BackupRelation(it.id, it.fromType.name, it.fromId, it.relation.name, it.toType.name, it.toId, it.createdAt)
        },
        categories = categories.map {
            BackupCategory(it.id.value, it.name, it.colorArgb, it.sortOrder)
        },
    )
}

private fun Annotation.toBackup(): BackupAnnotation {
    val payload = payload
    return BackupAnnotation(
        annotationId = id.value,
        documentId = documentId?.value,
        documentRevision = documentRevision,
        type = type.name,
        authorLocalId = authorLocalId,
        colorArgb = colorArgb,
        opacity = opacity,
        title = title,
        content = content,
        payloadType = when (payload) {
            is AnnotationPayload.ResearchNote -> "RESEARCH_NOTE"
            is AnnotationPayload.TextMark -> "TEXT_MARK"
            is AnnotationPayload.MarginNote -> "MARGIN_NOTE"
            is AnnotationPayload.None -> "NONE"
        },
        noteType = (payload as? AnnotationPayload.ResearchNote)?.noteType?.name,
        categoryId = (payload as? AnnotationPayload.ResearchNote)?.categoryId,
        isAiGenerated = (payload as? AnnotationPayload.ResearchNote)?.isAiGenerated ?: false,
        aiProvenance = (payload as? AnnotationPayload.ResearchNote)?.aiProvenance,
        payloadSemantic = (payload as? AnnotationPayload.TextMark)?.semantic?.name,
        payloadColorArgbOverride = (payload as? AnnotationPayload.TextMark)?.colorArgbOverride,
        createdAt = createdAt,
        updatedAt = updatedAt,
        deletedAt = deletedAt,
        annotationVersion = annotationVersion,
    )
}

private fun DocumentTextAnchor.toBackup(annotationId: String, ordinal: Int): BackupAnchor {
    val quads = ArrayList<BackupQuad>()
    pageGeometry.forEach { page ->
        page.quads.forEach { quad ->
            quads += BackupQuad(page.pageIndex, quad.left, quad.top, quad.right, quad.bottom)
        }
    }
    return BackupAnchor(
        anchorId = id.value,
        annotationId = annotationId,
        ordinal = ordinal,
        documentId = documentId.value,
        documentRevision = documentRevision,
        startPageIndex = startPageIndex,
        endPageIndex = endPageIndex,
        selectedText = selectedText,
        exactTextHash = exactTextHash,
        prefixText = prefixText,
        suffixText = suffixText,
        startTextOffset = startTextOffset,
        endTextOffset = endTextOffset,
        quads = quads,
        extractionMethod = extractionMethod.name,
        extractionVersion = extractionVersion,
        anchorVersion = anchorVersion,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
}

// ---- core DTOs -> domain bundle -------------------------------------------

private fun com.lexpira.core.annotation.export.ResearchExportBundle.toLocal(exportedAt: Long): ResearchBackup {
    val anchorsByAnnotation = anchors.groupBy { it.annotationId }
    val localAnnotations = annotations.map { flat ->
        val payload: AnnotationPayload = when (flat.payloadType) {
            "RESEARCH_NOTE" -> AnnotationPayload.ResearchNote(
                noteType = runCatching { NoteType.valueOf(flat.noteType ?: "GENERAL") }.getOrDefault(NoteType.GENERAL),
                categoryId = flat.categoryId,
                isAiGenerated = flat.isAiGenerated,
                aiProvenance = flat.aiProvenance,
            )
            "TEXT_MARK" -> AnnotationPayload.TextMark(
                semantic = runCatching { HighlightSemantic.valueOf(flat.payloadSemantic ?: "CUSTOM") }
                    .getOrDefault(HighlightSemantic.CUSTOM),
                colorArgbOverride = flat.payloadColorArgbOverride,
            )
            "MARGIN_NOTE" -> AnnotationPayload.MarginNote()
            else -> AnnotationPayload.None()
        }
        Annotation(
            id = AnnotationId(flat.annotationId),
            documentId = flat.documentId?.let(::DocumentId),
            documentRevision = flat.documentRevision,
            type = runCatching { AnnotationType.valueOf(flat.type) }.getOrDefault(AnnotationType.RESEARCH_REFERENCE),
            anchors = anchorsByAnnotation[flat.annotationId].orEmpty()
                .sortedBy { it.ordinal }
                .map { it.toDomain() },
            authorLocalId = flat.authorLocalId,
            colorArgb = flat.colorArgb,
            opacity = flat.opacity,
            title = flat.title,
            content = flat.content,
            payload = payload,
            createdAt = flat.createdAt,
            updatedAt = flat.updatedAt,
            deletedAt = flat.deletedAt,
            annotationVersion = flat.annotationVersion,
        )
    }
    val localThreads = threads.map { thread ->
        CommentThread(
            id = ThreadId(thread.threadId),
            annotationId = AnnotationId(thread.annotationId),
            rootCommentId = CommentId(thread.rootCommentId),
            comments = comments.filter { it.threadId == thread.threadId }
                .sortedWith(compareBy({ it.createdAt }, { it.commentId }))
                .map {
                    Comment(
                        id = CommentId(it.commentId),
                        threadId = ThreadId(it.threadId),
                        parentCommentId = it.parentCommentId?.let { pid -> CommentId(pid) },
                        body = it.body,
                        status = runCatching { CommentStatus.valueOf(it.status) }.getOrDefault(CommentStatus.ACTIVE),
                        createdAt = it.createdAt,
                        updatedAt = it.updatedAt,
                    )
                },
            createdAt = thread.createdAt,
            updatedAt = thread.updatedAt,
        )
    }
    return ResearchBackup(
        formatVersion = ResearchExportBundle.FORMAT_VERSION,
        exportedAt = exportedAt,
        documents = documents.map { BundleDocument(DocumentId(it.documentId), it.title, it.revision) },
        annotations = localAnnotations,
        commentThreads = localThreads,
        tags = tags.map { Tag(TagId(it.tagId), it.name, it.normalizedName, it.colorArgb, it.createdAt) },
        collections = collections.map {
            com.lexpira.core.annotation.model.Collection(
                com.lexpira.core.annotation.model.CollectionId(it.collectionId), it.name, it.description, it.createdAt,
            )
        },
        tagAssignments = tagAssignments.map { TagAssignment(it.annotationId, it.tagId) },
        collectionMemberships = collectionItems.map { CollectionMembership(it.collectionId, it.annotationId) },
        relations = relations.map {
            AnnotationRelation(
                id = it.relationId,
                fromType = runCatching { RefType.valueOf(it.fromType) }.getOrDefault(RefType.ANNOTATION),
                fromId = it.fromId,
                relation = runCatching { RelationType.valueOf(it.relation) }.getOrDefault(RelationType.RELATED_TO),
                toType = runCatching { RefType.valueOf(it.toType) }.getOrDefault(RefType.ANNOTATION),
                toId = it.toId,
                createdAt = it.createdAt,
            )
        },
        categories = categories.map { NoteCategory(CategoryId(it.categoryId), it.name, it.colorArgb, it.sortOrder) },
    )
}

/** Local envelope -> local bundle (identical content; already validated). */
private fun ResearchBackup.toBundleLocal(): ResearchExportBundle = ResearchExportBundle(
    formatVersion = formatVersion,
    exportedAt = exportedAt,
    documents = documents,
    annotations = annotations,
    commentThreads = commentThreads,
    tags = tags,
    collections = collections,
    relations = relations,
    tagAssignments = tagAssignments,
    collectionMemberships = collectionMemberships,
    categories = categories,
)

private fun BackupAnchor.toDomain(): DocumentTextAnchor = DocumentTextAnchor(
    id = AnchorId(anchorId),
    documentId = DocumentId(documentId),
    documentRevision = documentRevision,
    startPageIndex = startPageIndex,
    endPageIndex = endPageIndex,
    selectedText = selectedText,
    exactTextHash = exactTextHash,
    prefixText = prefixText,
    suffixText = suffixText,
    startTextOffset = startTextOffset,
    endTextOffset = endTextOffset,
    pageGeometry = quads.groupBy { it.pageIndex }.toList().sortedBy { it.first }.map { (page, pageQuads) ->
        PageGeometry(page, pageQuads.map { TextQuad(it.left, it.top, it.right, it.bottom) })
    },
    extractionMethod = runCatching { ExtractionMethod.valueOf(extractionMethod) }
        .getOrDefault(ExtractionMethod.EMBEDDED_PDF_TEXT),
    extractionVersion = extractionVersion,
    anchorVersion = anchorVersion,
    createdAt = createdAt,
    updatedAt = updatedAt,
)
