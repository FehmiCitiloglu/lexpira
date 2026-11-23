package com.lexpira.feature.research

import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.model.AnnotationRelation
import com.lexpira.core.annotation.model.Collection
import com.lexpira.core.annotation.model.CommentThread
import com.lexpira.core.annotation.model.NoteCategory
import com.lexpira.core.annotation.model.Tag

/**
 * Assembles a [ResearchExportBundle] from repository data.
 *
 * The assembler is PURE and DETERMINISTIC: given the same data (in any input
 * order) it always produces an equal bundle. Each list is sorted by its stable id
 * (annotations by document id then annotation id), so export diffs stay minimal
 * and the determinism unit tests hold.
 */
object ResearchExportAssembler {

    /**
     * Builds the export bundle from already-fetched repository rows.
     *
     * @param annotations note-bearing (and optionally text-mark) annotations including their anchors.
     * @param commentThreads threads belonging to [annotations].
     * @param tags all tags (membership is carried by the repository side).
     * @param collections all collections.
     * @param relations relations among exported objects.
     * @param documents identity + display title of every referenced document.
     * @param exportedAt export timestamp (milliseconds since epoch).
     */
    fun assemble(
        annotations: List<Annotation>,
        commentThreads: List<CommentThread>,
        tags: List<Tag>,
        collections: List<Collection>,
        relations: List<AnnotationRelation>,
        documents: List<BundleDocument>,
        exportedAt: Long,
        tagAssignments: List<TagAssignment> = emptyList(),
        collectionMemberships: List<CollectionMembership> = emptyList(),
        categories: List<NoteCategory> = emptyList(),
    ): ResearchExportBundle = ResearchExportBundle(
        formatVersion = ResearchExportBundle.FORMAT_VERSION,
        exportedAt = exportedAt,
        documents = documents.sortedWith(compareBy({ it.documentId.value }, { it.title })),
        annotations = annotations.sortedWith(compareBy({ it.documentId?.value ?: "" }, { it.id.value })),
        commentThreads = commentThreads.sortedBy { it.id.value },
        tags = tags.sortedBy { it.id.value },
        collections = collections.sortedBy { it.id.value },
        relations = relations.distinctBy { it.id }.sortedBy { it.id },
        tagAssignments = tagAssignments.distinct().sortedWith(compareBy({ it.annotationId }, { it.tagId })),
        collectionMemberships = collectionMemberships.distinct().sortedWith(compareBy({ it.collectionId }, { it.annotationId })),
        categories = categories.sortedWith(compareBy({ it.sortOrder }, { it.id.value })),
    )

    /** Converts a bundle to its backup envelope (identical payload, own type). */
    fun toBackup(bundle: ResearchExportBundle): ResearchBackup = ResearchBackup(
        formatVersion = bundle.formatVersion,
        exportedAt = bundle.exportedAt,
        documents = bundle.documents,
        annotations = bundle.annotations,
        commentThreads = bundle.commentThreads,
        tags = bundle.tags,
        collections = bundle.collections,
        relations = bundle.relations,
        tagAssignments = bundle.tagAssignments,
        collectionMemberships = bundle.collectionMemberships,
        categories = bundle.categories,
    )
}