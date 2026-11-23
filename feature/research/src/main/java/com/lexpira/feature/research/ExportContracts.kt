package com.lexpira.feature.research

import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.model.AnnotationId
import com.lexpira.core.annotation.model.AnnotationPayload
import com.lexpira.core.annotation.model.AnnotationRelation
import com.lexpira.core.annotation.model.AnnotationType
import com.lexpira.core.annotation.model.AnchorId
import com.lexpira.core.annotation.model.CategoryId
import com.lexpira.core.annotation.model.Collection
import com.lexpira.core.annotation.model.CollectionId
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
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.time.Instant
import javax.inject.Singleton

/*
 * ============================================================================
 * EXPORT CONTRACT STAND-IN — READ BEFORE MERGING
 * ============================================================================
 * The core export package `com.lexpira.core.annotation.export` (holding
 * ResearchExportBundle, MarkdownExporter, JsonBackupService, CitationFormatter)
 * did not exist when this module was authored; another agent writes it in
 * parallel. Per the task contract this file therefore defines a MINIMAL LOCAL
 * INTERFACE for the export API and a fully working pure-Kotlin fallback.
 *
 * When the real export API lands, only this file needs to change:
 *  1. Delete `ResearchExportBundle`, `ResearchBackup`, `FallbackResearchExportApi`
 *     and `MiniJson.kt`.
 *  2. Re-point the imports to `com.lexpira.core.annotation.export.*` and bind the
 *     adapter below in `ResearchExportModule`.
 *
 * Adapter to paste at that point (names fixed by the task contract):
 *
 * ```kotlin
 * object CoreResearchExportApi : ResearchExportApi {
 *     override fun exportMarkdown(bundle: ResearchExportBundle): String =
 *         MarkdownExporter.export(bundle)
 *     override fun toJson(bundle: ResearchExportBundle): String =
 *         JsonBackupService().toJson(bundle)
 *     override fun parseBackup(json: String): AppResult<ResearchBackup> =
 *         JsonBackupService().parse(json)
 *     override fun toBundle(backup: ResearchBackup): AppResult<ResearchExportBundle> =
 *         JsonBackupService().toBundle(backup)
 *     override fun formatCitation(ref: SourceReference, noteBody: String?): String =
 *         CitationFormatter.formatCitation(ref, noteBody)
 *     override fun formatShort(ref: SourceReference): String =
 *         CitationFormatter.formatShort(ref)
 * }
 * ```
 *
 * ASSUMED core signatures (exactly as fixed by the task contract):
 *  - object MarkdownExporter { fun export(bundle: ResearchExportBundle): String }
 *  - class JsonBackupService {
 *        fun toJson(bundle: ResearchExportBundle): String
 *        fun parse(json: String): AppResult<ResearchBackup>
 *        fun toBundle(backup: ResearchBackup): AppResult<ResearchExportBundle>
 *    }
 *  - object CitationFormatter {
 *        fun formatCitation(ref: SourceReference, noteBody: String?): String
 *        fun formatShort(ref: SourceReference): String
 *    }
 * ============================================================================
 */

/** Supported research export file formats. */
enum class ExportFormat(val fileExtension: String, val mimeType: String) {
    MARKDOWN("md", "text/markdown"),
    OBSIDIAN("md", "text/markdown"),
    BIBTEX("bib", "application/x-bibtex"),
    RIS("ris", "application/x-research-info-systems"),
    JSON("json", "application/json"),
}

/** Document identity + display title as carried by an export bundle. */
data class BundleDocument(
    val documentId: DocumentId,
    val title: String,
    val documentRevision: Int = 0,
)

/**
 * Everything the research workspace exports: all note-bearing annotations (with
 * their anchors), comment threads, tags, collections, categories and relations.
 * Lists are expected to be deterministically ordered (see [ResearchExportAssembler]).
 */
data class ResearchExportBundle(
    val formatVersion: Int,
    val exportedAt: Long,
    val documents: List<BundleDocument>,
    val annotations: List<Annotation>,
    val commentThreads: List<CommentThread>,
    val tags: List<Tag>,
    val collections: List<Collection>,
    val relations: List<AnnotationRelation>,
    /** tag -> annotation assignments (backup fidelity; empty is allowed). */
    val tagAssignments: List<TagAssignment> = emptyList(),
    /** collection -> annotation memberships (backup fidelity; empty is allowed). */
    val collectionMemberships: List<CollectionMembership> = emptyList(),
    /** User-defined note categories (backup fidelity; empty is allowed). */
    val categories: List<NoteCategory> = emptyList(),
) {
    companion object {
        const val FORMAT_VERSION: Int = 1
    }
}

/** One tag-to-annotation assignment row (stable string ids). */
data class TagAssignment(val annotationId: String, val tagId: String)

/** One collection-membership row (stable string ids). */
data class CollectionMembership(val collectionId: String, val annotationId: String)

/**
 * JSON-round-trippable backup envelope. Same content as [ResearchExportBundle];
 * the split mirrors the core contract where `parse` produces a `ResearchBackup`
 * and `toBundle` validates/converts it.
 */
data class ResearchBackup(
    val formatVersion: Int,
    val exportedAt: Long,
    val documents: List<BundleDocument>,
    val annotations: List<Annotation>,
    val commentThreads: List<CommentThread>,
    val tags: List<Tag>,
    val collections: List<Collection>,
    val relations: List<AnnotationRelation>,
    val tagAssignments: List<TagAssignment> = emptyList(),
    val collectionMemberships: List<CollectionMembership> = emptyList(),
    val categories: List<NoteCategory> = emptyList(),
)

/** Outcome of a restore/import run, surfaced in the export dialog. */
data class RestoreReport(
    val importedCount: Int,
    val skippedCount: Int,
    val errors: List<String>,
)

/**
 * Minimal local export API (stand-in for `com.lexpira.core.annotation.export`).
 * Pure Kotlin — safe to unit test — and offline-only: it never touches the
 * network and never handles credentials.
 */
interface ResearchExportApi {

    /** Renders [bundle] as a portable Markdown document. */
    fun exportMarkdown(bundle: ResearchExportBundle): String

    /** Renders [bundle] as Markdown using the chosen academic citation style (including Obsidian YAML + wiki-links). */
    fun exportMarkdownWithStyle(
        bundle: ResearchExportBundle,
        bibliographyByDocId: Map<String, com.lexpira.core.document.bibliography.BibliographicMetadata>,
        citationStyleId: com.lexpira.core.annotation.export.CitationStyleId,
    ): String = exportMarkdown(bundle)

    /** Renders [bundle] as a JSON backup document. */
    fun toJson(bundle: ResearchExportBundle): String

    /** Parses a JSON backup; malformed input yields [AppResult.Err]. */
    fun parseBackup(json: String): AppResult<ResearchBackup>

    /** Validates and converts a [ResearchBackup] into an export bundle. */
    fun toBundle(backup: ResearchBackup): AppResult<ResearchExportBundle>

    /** Long-form citation for [ref], optionally including the note body. */
    fun formatCitation(ref: SourceReference, noteBody: String?): String

    /** Long-form citation for [ref] in a specific academic style. */
    fun formatCitation(
        ref: SourceReference,
        noteBody: String?,
        styleId: com.lexpira.core.annotation.export.CitationStyleId,
    ): String = com.lexpira.core.annotation.export.AcademicCitationStyles.byId(styleId).format(ref, noteBody)

    /** Short citation for [ref] (title + page). */
    fun formatShort(ref: SourceReference): String

    /** Short citation for [ref] in a specific academic style. */
    fun formatShort(
        ref: SourceReference,
        styleId: com.lexpira.core.annotation.export.CitationStyleId,
    ): String = com.lexpira.core.annotation.export.AcademicCitationStyles.byId(styleId).formatShort(ref)
}

/**
 * Self-contained fallback implementation of [ResearchExportApi] used until the
 * core export module lands. Deterministic output; JSON is written with [MiniJson]
 * and parsed back with explicit field mapping (no reflection, no serialization
 * plugin).
 */
object FallbackResearchExportApi : ResearchExportApi {

    override fun exportMarkdown(bundle: ResearchExportBundle): String = buildString {
        appendLine("# Tomevo Research Export")
        appendLine()
        appendLine("Exported: ${Instant.ofEpochMilli(bundle.exportedAt)}")
        appendLine("Format version: ${bundle.formatVersion}")
        appendLine()
        appendLine("## Documents")
        if (bundle.documents.isEmpty()) appendLine("- (none)")
        for (document in bundle.documents) {
            appendLine("- ${document.title} [${document.documentId.value}]")
        }
        appendLine()
        appendLine("## Notes")
        if (bundle.annotations.isEmpty()) appendLine("(none)")
        for (annotation in bundle.annotations) {
            val title = annotation.title ?: "(untitled)"
            appendLine()
            appendLine("### $title")
            val anchor = annotation.anchors.firstOrNull()
            val document = annotation.documentId?.let { id ->
                bundle.documents.firstOrNull { it.documentId == id }
            }
            if (anchor != null) {
                appendLine("- Source: ${document?.title ?: annotation.documentId?.value ?: "Synthesis"}, ${displayPage(anchor.startPageIndex)}")
                for (quoteLine in anchor.selectedText.lineSequence()) {
                    appendLine("> $quoteLine")
                }
            }
            appendLine("- Type: ${annotation.type}")
            val noteType = (annotation.payload as? AnnotationPayload.ResearchNote)?.noteType
            if (noteType != null) appendLine("- Note type: $noteType")
            appendLine("- Created: ${Instant.ofEpochMilli(annotation.createdAt)}")
            annotation.content?.takeIf { it.isNotBlank() }?.let { body ->
                appendLine()
                appendLine(body)
            }
        }
        appendLine()
        appendLine("## Tags")
        if (bundle.tags.isEmpty()) appendLine("- (none)")
        for (tag in bundle.tags) appendLine("- ${tag.name}")
        appendLine()
        appendLine("## Collections")
        if (bundle.collections.isEmpty()) appendLine("- (none)")
        for (collection in bundle.collections) {
            val description = collection.description?.takeIf { it.isNotBlank() }
            appendLine("- ${collection.name}${description?.let { " — $it" } ?: ""}")
        }
        appendLine()
        appendLine("## Relations")
        if (bundle.relations.isEmpty()) appendLine("- (none)")
        for (relation in bundle.relations) {
            appendLine("- [${relation.fromType}:${relation.fromId}] ${relation.relation} [${relation.toType}:${relation.toId}]")
        }
    }

    override fun toJson(bundle: ResearchExportBundle): String = MiniJson.write(bundleToJson(bundle))

    override fun parseBackup(json: String): AppResult<ResearchBackup> = try {
        val root = MiniJson.parse(json) as? Map<*, *>
            ?: return AppResult.err(AppError.InvalidResponse("Backup root must be a JSON object"))
        val errors = mutableListOf<String>()
        val backup = parseBackupObject(root, errors)
        if (errors.isEmpty()) {
            AppResult.ok(backup)
        } else {
            AppResult.err(AppError.InvalidResponse(errors.joinToString("; ")))
        }
    } catch (e: IllegalArgumentException) {
        AppResult.err(AppError.InvalidResponse(e.message ?: "Malformed backup JSON"))
    }

    override fun toBundle(backup: ResearchBackup): AppResult<ResearchExportBundle> {
        val errors = mutableListOf<String>()
        val duplicateAnnotationIds = backup.annotations.groupBy { it.id.value }.filterValues { it.size > 1 }.keys
        if (duplicateAnnotationIds.isNotEmpty()) {
            errors.add("Duplicate annotation ids: ${duplicateAnnotationIds.sorted().joinToString(", ")}")
        }
        val annotationIds = backup.annotations.map { it.id.value }.toSet()
        for (thread in backup.commentThreads) {
            if (thread.annotationId.value !in annotationIds) {
                errors.add("Comment thread ${thread.id.value} references missing annotation ${thread.annotationId.value}")
            }
        }
        if (errors.isNotEmpty()) {
            return AppResult.err(AppError.InvalidResponse(errors.joinToString("; ")))
        }
        return AppResult.ok(
            ResearchExportBundle(
                formatVersion = backup.formatVersion,
                exportedAt = backup.exportedAt,
                documents = backup.documents,
                annotations = backup.annotations,
                commentThreads = backup.commentThreads,
                tags = backup.tags,
                collections = backup.collections,
                relations = backup.relations,
                tagAssignments = backup.tagAssignments,
                collectionMemberships = backup.collectionMemberships,
                categories = backup.categories,
            )
        )
    }

    override fun formatCitation(ref: SourceReference, noteBody: String?): String {
        val head = buildString {
            append(ref.documentTitle)
            val author = ref.sourceAuthor
            if (author != null) {
                append(" — ")
                append(author)
                if (ref.sourceMetadataUncertain) append(" (author unverified)")
            }
            append(", ")
            append(displayPage(ref.pageIndex))
        }
        val quote = ref.quote.trim()
        val quotePart = if (quote.isEmpty()) "" else ": \u201C${clip(quote, CITATION_QUOTE_MAX)}\u201D"
        val notePart = noteBody?.trim()?.takeIf { it.isNotEmpty() }?.let { " — ${clip(it, CITATION_NOTE_MAX)}" } ?: ""
        return head + quotePart + notePart
    }

    override fun formatShort(ref: SourceReference): String =
        "${ref.documentTitle}, ${displayPage(ref.pageIndex)}"

    private const val CITATION_QUOTE_MAX: Int = 160
    private const val CITATION_NOTE_MAX: Int = 240

    private fun clip(text: String, max: Int): String =
        if (text.length <= max) text else text.substring(0, max).trimEnd() + "…"

    // ---- JSON mapping (bundle -> generic JSON tree) --------------------------

    private fun bundleToJson(bundle: ResearchExportBundle): Map<String, Any?> = linkedMapOf(
        "formatVersion" to bundle.formatVersion.toLong(),
        "exportedAt" to bundle.exportedAt,
        "documents" to bundle.documents.map { documentToJson(it) },
        "annotations" to bundle.annotations.map { annotationToJson(it) },
        "commentThreads" to bundle.commentThreads.map { threadToJson(it) },
        "tags" to bundle.tags.map { tagToJson(it) },
        "collections" to bundle.collections.map { collectionToJson(it) },
        "relations" to bundle.relations.map { relationToJson(it) },
        "tagAssignments" to bundle.tagAssignments.map { linkedMapOf("annotationId" to it.annotationId, "tagId" to it.tagId) },
        "collectionMemberships" to bundle.collectionMemberships.map { linkedMapOf("collectionId" to it.collectionId, "annotationId" to it.annotationId) },
        "categories" to bundle.categories.map { categoryToJson(it) },
    )

    private fun categoryToJson(category: NoteCategory): Map<String, Any?> = linkedMapOf(
        "id" to category.id.value,
        "name" to category.name,
        "colorArgb" to category.colorArgb,
        "sortOrder" to category.sortOrder.toLong(),
    )

    private fun documentToJson(document: BundleDocument): Map<String, Any?> = linkedMapOf(
        "documentId" to document.documentId.value,
        "title" to document.title,
        "documentRevision" to document.documentRevision.toLong(),
    )

    private fun annotationToJson(annotation: Annotation): Map<String, Any?> = linkedMapOf(
        "id" to annotation.id.value,
        "documentId" to annotation.documentId?.value,
        "documentRevision" to annotation.documentRevision.toLong(),
        "type" to annotation.type.name,
        "authorLocalId" to annotation.authorLocalId,
        "colorArgb" to annotation.colorArgb,
        "opacity" to annotation.opacity.toDouble(),
        "title" to annotation.title,
        "content" to annotation.content,
        "payload" to payloadToJson(annotation.payload),
        "anchors" to annotation.anchors.map { anchorToJson(it) },
        "createdAt" to annotation.createdAt,
        "updatedAt" to annotation.updatedAt,
        "deletedAt" to annotation.deletedAt,
        "annotationVersion" to annotation.annotationVersion.toLong(),
    )

    private fun anchorToJson(anchor: DocumentTextAnchor): Map<String, Any?> = linkedMapOf(
        "id" to anchor.id.value,
        "documentId" to anchor.documentId.value,
        "documentRevision" to anchor.documentRevision.toLong(),
        "startPageIndex" to anchor.startPageIndex.toLong(),
        "endPageIndex" to anchor.endPageIndex.toLong(),
        "selectedText" to anchor.selectedText,
        "exactTextHash" to anchor.exactTextHash,
        "prefixText" to anchor.prefixText,
        "suffixText" to anchor.suffixText,
        "startTextOffset" to anchor.startTextOffset.toLong(),
        "endTextOffset" to anchor.endTextOffset.toLong(),
        "pageGeometry" to anchor.pageGeometry.map { geometry ->
            linkedMapOf(
                "pageIndex" to geometry.pageIndex.toLong(),
                "quads" to geometry.quads.map { quad ->
                    linkedMapOf(
                        "left" to quad.left.toDouble(),
                        "top" to quad.top.toDouble(),
                        "right" to quad.right.toDouble(),
                        "bottom" to quad.bottom.toDouble(),
                    )
                },
            )
        },
        "extractionMethod" to anchor.extractionMethod.name,
        "extractionVersion" to anchor.extractionVersion.toLong(),
        "anchorVersion" to anchor.anchorVersion.toLong(),
        "createdAt" to anchor.createdAt,
        "updatedAt" to anchor.updatedAt,
    )

    private fun payloadToJson(payload: AnnotationPayload): Map<String, Any?> = when (payload) {
        is AnnotationPayload.ResearchNote -> linkedMapOf(
            "kind" to "RESEARCH_NOTE",
            "payloadVersion" to payload.payloadVersion.toLong(),
            "noteType" to payload.noteType.name,
            "categoryId" to payload.categoryId,
            "isAiGenerated" to payload.isAiGenerated,
            "aiProvenance" to payload.aiProvenance,
        )
        is AnnotationPayload.TextMark -> linkedMapOf(
            "kind" to "TEXT_MARK",
            "payloadVersion" to payload.payloadVersion.toLong(),
            "semantic" to payload.semantic.name,
            "colorArgbOverride" to payload.colorArgbOverride,
        )
        is AnnotationPayload.MarginNote -> linkedMapOf(
            "kind" to "MARGIN_NOTE",
            "payloadVersion" to payload.payloadVersion.toLong(),
            "collapsible" to payload.collapsible,
            "collapsedByDefault" to payload.collapsedByDefault,
        )
        is AnnotationPayload.None -> linkedMapOf(
            "kind" to "NONE",
            "payloadVersion" to payload.payloadVersion.toLong(),
        )
    }

    private fun threadToJson(thread: CommentThread): Map<String, Any?> = linkedMapOf(
        "id" to thread.id.value,
        "annotationId" to thread.annotationId.value,
        "rootCommentId" to thread.rootCommentId.value,
        "comments" to thread.comments.map { comment ->
            linkedMapOf(
                "id" to comment.id.value,
                "threadId" to comment.threadId.value,
                "parentCommentId" to comment.parentCommentId?.value,
                "body" to comment.body,
                "status" to comment.status.name,
                "createdAt" to comment.createdAt,
                "updatedAt" to comment.updatedAt,
            )
        },
        "createdAt" to thread.createdAt,
        "updatedAt" to thread.updatedAt,
    )

    private fun tagToJson(tag: Tag): Map<String, Any?> = linkedMapOf(
        "id" to tag.id.value,
        "name" to tag.name,
        "normalizedName" to tag.normalizedName,
        "colorArgb" to tag.colorArgb,
        "createdAt" to tag.createdAt,
    )

    private fun collectionToJson(collection: Collection): Map<String, Any?> = linkedMapOf(
        "id" to collection.id.value,
        "name" to collection.name,
        "description" to collection.description,
        "createdAt" to collection.createdAt,
    )

    private fun relationToJson(relation: AnnotationRelation): Map<String, Any?> = linkedMapOf(
        "id" to relation.id,
        "fromType" to relation.fromType.name,
        "fromId" to relation.fromId,
        "relation" to relation.relation.name,
        "toType" to relation.toType.name,
        "toId" to relation.toId,
        "createdAt" to relation.createdAt,
    )

    // ---- JSON mapping (generic JSON tree -> backup) --------------------------

    private fun parseBackupObject(root: Map<*, *>, errors: MutableList<String>): ResearchBackup {
        fun list(key: String): List<Map<*, *>> =
            (root[key] as? List<*>)?.mapNotNull { it as? Map<*, *> } ?: emptyList()

        return ResearchBackup(
            formatVersion = (root.long("formatVersion", errors) ?: 1L).toInt(),
            exportedAt = root.long("exportedAt", errors) ?: 0L,
            documents = list("documents").mapNotNull { documentFromJson(it, errors) },
            annotations = list("annotations").mapNotNull { annotationFromJson(it, errors) },
            commentThreads = list("commentThreads").mapNotNull { threadFromJson(it, errors) },
            tags = list("tags").mapNotNull { tagFromJson(it, errors) },
            collections = list("collections").mapNotNull { collectionFromJson(it, errors) },
            relations = list("relations").mapNotNull { relationFromJson(it, errors) },
            tagAssignments = list("tagAssignments").mapNotNull { map ->
                val aId = map.string("annotationId", errors) ?: return@mapNotNull null
                val tId = map.string("tagId", errors) ?: return@mapNotNull null
                TagAssignment(aId, tId)
            },
            collectionMemberships = list("collectionMemberships").mapNotNull { map ->
                val cId = map.string("collectionId", errors) ?: return@mapNotNull null
                val aId = map.string("annotationId", errors) ?: return@mapNotNull null
                CollectionMembership(cId, aId)
            },
            categories = list("categories").mapNotNull { categoryFromJson(it, errors) },
        )
    }

    private fun categoryFromJson(map: Map<*, *>, errors: MutableList<String>): NoteCategory? {
        val id = map.string("id", errors) ?: return null
        return NoteCategory(
            id = CategoryId(id),
            name = map.string("name", errors) ?: id,
            colorArgb = map.longOrNull("colorArgb"),
            sortOrder = (map.long("sortOrder", errors) ?: 0L).toInt(),
        )
    }

    private fun documentFromJson(map: Map<*, *>, errors: MutableList<String>): BundleDocument? {
        val id = map.string("documentId", errors) ?: return null
        return BundleDocument(
            documentId = DocumentId(id),
            title = map.string("title", errors) ?: id,
            documentRevision = (map.long("documentRevision", errors) ?: 0L).toInt(),
        )
    }

    private fun annotationFromJson(map: Map<*, *>, errors: MutableList<String>): Annotation? {
        val id = map.string("id", errors) ?: return null
        val documentId = map.stringOrNull("documentId")
        val type = map.enum<AnnotationType>("type", errors) ?: return null
        val anchors = (map["anchors"] as? List<*>)
            ?.mapNotNull { it as? Map<*, *> }
            ?.mapNotNull { anchorFromJson(it, errors) }
            ?: emptyList()
        return Annotation(
            id = AnnotationId(id),
            documentId = documentId?.let(::DocumentId),
            documentRevision = (map.long("documentRevision", errors) ?: 0L).toInt(),
            type = type,
            anchors = anchors,
            authorLocalId = map.string("authorLocalId", errors) ?: "local",
            colorArgb = map.long("colorArgb", errors) ?: 0L,
            opacity = map.double("opacity", errors)?.toFloat() ?: 1f,
            title = map.stringOrNull("title"),
            content = map.stringOrNull("content"),
            payload = payloadFromJson(map["payload"] as? Map<*, *>, errors),
            createdAt = map.long("createdAt", errors) ?: 0L,
            updatedAt = map.long("updatedAt", errors) ?: 0L,
            deletedAt = map.longOrNull("deletedAt"),
            annotationVersion = (map.long("annotationVersion", errors) ?: 1L).toInt(),
        )
    }

    private fun anchorFromJson(map: Map<*, *>, errors: MutableList<String>): DocumentTextAnchor? {
        val id = map.string("id", errors) ?: return null
        val documentId = map.string("documentId", errors) ?: return null
        return DocumentTextAnchor(
            id = AnchorId(id),
            documentId = DocumentId(documentId),
            documentRevision = (map.long("documentRevision", errors) ?: 0L).toInt(),
            startPageIndex = (map.long("startPageIndex", errors) ?: 0L).toInt(),
            endPageIndex = (map.long("endPageIndex", errors) ?: 0L).toInt(),
            selectedText = map.string("selectedText", errors) ?: "",
            exactTextHash = map.string("exactTextHash", errors) ?: "",
            prefixText = map.string("prefixText", errors) ?: "",
            suffixText = map.string("suffixText", errors) ?: "",
            startTextOffset = (map.long("startTextOffset", errors) ?: 0L).toInt(),
            endTextOffset = (map.long("endTextOffset", errors) ?: 0L).toInt(),
            pageGeometry = (map["pageGeometry"] as? List<*>)
                ?.mapNotNull { it as? Map<*, *> }
                ?.map { geometry ->
                    PageGeometry(
                        pageIndex = (geometry.long("pageIndex", errors) ?: 0L).toInt(),
                        quads = (geometry["quads"] as? List<*>)
                            ?.mapNotNull { it as? Map<*, *> }
                            ?.map { quad ->
                                TextQuad(
                                    left = (quad.double("left", errors) ?: 0.0).toFloat(),
                                    top = (quad.double("top", errors) ?: 0.0).toFloat(),
                                    right = (quad.double("right", errors) ?: 0.0).toFloat(),
                                    bottom = (quad.double("bottom", errors) ?: 0.0).toFloat(),
                                )
                            }
                            ?: emptyList(),
                    )
                }
                ?: emptyList(),
            extractionMethod = map.enum<ExtractionMethod>("extractionMethod", errors)
                ?: ExtractionMethod.USER_SELECTED_REGION,
            extractionVersion = (map.long("extractionVersion", errors) ?: 1L).toInt(),
            anchorVersion = (map.long("anchorVersion", errors) ?: 1L).toInt(),
            createdAt = map.long("createdAt", errors) ?: 0L,
            updatedAt = map.long("updatedAt", errors) ?: 0L,
        )
    }

    private fun payloadFromJson(map: Map<*, *>?, errors: MutableList<String>): AnnotationPayload {
        if (map == null) return AnnotationPayload.None()
        val version = (map.long("payloadVersion", errors) ?: 1L).toInt()
        return when (map["kind"] as? String) {
            "RESEARCH_NOTE" -> AnnotationPayload.ResearchNote(
                noteType = map.enum<NoteType>("noteType", errors) ?: NoteType.GENERAL,
                categoryId = map.stringOrNull("categoryId"),
                isAiGenerated = map["isAiGenerated"] == true,
                aiProvenance = map.stringOrNull("aiProvenance"),
                payloadVersion = version,
            )
            "TEXT_MARK" -> AnnotationPayload.TextMark(
                semantic = map.enum<HighlightSemantic>("semantic", errors) ?: HighlightSemantic.IMPORTANT,
                colorArgbOverride = map.longOrNull("colorArgbOverride"),
                payloadVersion = version,
            )
            "MARGIN_NOTE" -> AnnotationPayload.MarginNote(
                collapsible = map["collapsible"] != false,
                collapsedByDefault = map["collapsedByDefault"] == true,
                payloadVersion = version,
            )
            else -> AnnotationPayload.None(payloadVersion = version)
        }
    }

    private fun threadFromJson(map: Map<*, *>, errors: MutableList<String>): CommentThread? {
        val id = map.string("id", errors) ?: return null
        val annotationId = map.string("annotationId", errors) ?: return null
        val comments = (map["comments"] as? List<*>)
            ?.mapNotNull { it as? Map<*, *> }
            ?.map { commentMap ->
                Comment(
                    id = CommentId(commentMap.string("id", errors) ?: return@map null),
                    threadId = ThreadId(commentMap.string("threadId", errors) ?: id),
                    parentCommentId = commentMap.stringOrNull("parentCommentId")?.let { CommentId(it) },
                    body = commentMap.string("body", errors) ?: "",
                    status = commentMap.enum<CommentStatus>("status", errors) ?: CommentStatus.ACTIVE,
                    createdAt = commentMap.long("createdAt", errors) ?: 0L,
                    updatedAt = commentMap.long("updatedAt", errors) ?: 0L,
                )
            }
            ?.filterNotNull()
            ?: emptyList()
        return CommentThread(
            id = ThreadId(id),
            annotationId = AnnotationId(annotationId),
            rootCommentId = CommentId(map.string("rootCommentId", errors) ?: comments.firstOrNull()?.id?.value ?: id),
            comments = comments,
            createdAt = map.long("createdAt", errors) ?: 0L,
            updatedAt = map.long("updatedAt", errors) ?: 0L,
        )
    }

    private fun tagFromJson(map: Map<*, *>, errors: MutableList<String>): Tag? {
        val id = map.string("id", errors) ?: return null
        return Tag(
            id = TagId(id),
            name = map.string("name", errors) ?: id,
            normalizedName = map.string("normalizedName", errors) ?: id,
            colorArgb = map.longOrNull("colorArgb"),
            createdAt = map.long("createdAt", errors) ?: 0L,
        )
    }

    private fun collectionFromJson(map: Map<*, *>, errors: MutableList<String>): Collection? {
        val id = map.string("id", errors) ?: return null
        return Collection(
            id = CollectionId(id),
            name = map.string("name", errors) ?: id,
            description = map.stringOrNull("description"),
            createdAt = map.long("createdAt", errors) ?: 0L,
        )
    }

    private fun relationFromJson(map: Map<*, *>, errors: MutableList<String>): AnnotationRelation? {
        val id = map.string("id", errors) ?: return null
        return AnnotationRelation(
            id = id,
            fromType = map.enum<RefType>("fromType", errors) ?: RefType.ANNOTATION,
            fromId = map.string("fromId", errors) ?: return null,
            relation = map.enum<RelationType>("relation", errors) ?: RelationType.RELATED_TO,
            toType = map.enum<RefType>("toType", errors) ?: RefType.ANNOTATION,
            toId = map.string("toId", errors) ?: return null,
            createdAt = map.long("createdAt", errors) ?: 0L,
        )
    }

    // ---- tolerant typed accessors -------------------------------------------

    private fun Map<*, *>.stringOrNull(key: String): String? = this[key] as? String

    private fun Map<*, *>.string(key: String, errors: MutableList<String>): String? {
        val value = this[key]
        if (value is String) return value
        errors.add("Field '$key' must be a string")
        return null
    }

    private fun Map<*, *>.longOrNull(key: String): Long? = when (val value = this[key]) {
        null -> null
        is Long -> value
        is Double -> value.toLong()
        is Int -> value.toLong()
        else -> null
    }

    private fun Map<*, *>.long(key: String, errors: MutableList<String>): Long? {
        val value = longOrNull(key)
        if (value == null && this[key] != null) errors.add("Field '$key' must be a number")
        return value
    }

    private fun Map<*, *>.double(key: String, errors: MutableList<String>): Double? {
        return when (val value = this[key]) {
            null -> null
            is Double -> value
            is Long -> value.toDouble()
            is Int -> value.toDouble()
            else -> {
                errors.add("Field '$key' must be a number")
                null
            }
        }
    }

    private inline fun <reified T : Enum<T>> Map<*, *>.enum(key: String, errors: MutableList<String>): T? {
        val value = this[key] as? String ?: run {
            errors.add("Field '$key' must be a string enum name")
            return null
        }
        return enumValues<T>().firstOrNull { it.name == value }
            ?: run {
                errors.add("Field '$key' has unknown value '$value'")
                null
            }
    }
}

/**
 * Hilt binding for the export seam. Bound to [CoreResearchExportApi], which maps
 * onto the core `com.lexpira.core.annotation.export` services so the app has ONE
 * on-disk backup format (the fallback remains as the reference/test impl).
 */
@Module
@InstallIn(SingletonComponent::class)
object ResearchExportModule {

    @Provides
    @Singleton
    fun provideResearchExportApi(): ResearchExportApi = CoreResearchExportApi
}