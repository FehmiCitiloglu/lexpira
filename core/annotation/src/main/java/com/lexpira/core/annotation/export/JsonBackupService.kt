package com.lexpira.core.annotation.export

import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import kotlinx.serialization.json.Json

/**
 * Versioned JSON backup/restore. Safety rules (tested):
 *
 * - Oversized input is rejected BEFORE parsing (default cap 32 MiB;
 *   [maxBytes] is injectable for tests).
 * - Unknown JSON keys are tolerated (forward compatibility); FUTURE major versions
 *   are rejected explicitly so a downgraded app never misreads new data.
 * - The payload never carries file paths, URIs or credentials (enforced by the DTO
 *   shape + a test asserting no credential-shaped fields serialize).
 * - [toBundle] validates referential integrity before anything is restored: comment
 *   parents must exist and form no cycle, tag/collection assignments must reference
 *   known rows, relations may dangle (flagged and counted, never silently dropped).
 */
class JsonBackupService(
    private val maxBytes: Int = MAX_BACKUP_BYTES,
) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    fun toJson(bundle: ResearchExportBundle, exportedAt: Long = 0L): String =
        json.encodeToString(ResearchBackup.serializer(), ResearchBackup(exportedAt = exportedAt, data = bundle))

    fun parse(input: String): AppResult<ResearchBackup> {
        val size = input.toByteArray(Charsets.UTF_8).size
        if (size > maxBytes) {
            return AppResult.Err(AppError.Storage("Backup exceeds the size limit ($size bytes > $maxBytes)"))
        }
        val backup = try {
            json.decodeFromString(ResearchBackup.serializer(), input)
        } catch (e: Exception) {
            return AppResult.Err(AppError.Storage("Backup is not valid Lexpira JSON", e))
        }
        if (backup.version > ResearchBackup.CURRENT_BACKUP_VERSION) {
            return AppResult.Err(
                AppError.FeatureUnavailable(
                    "Backup format version ${backup.version} is newer than this app supports (${ResearchBackup.CURRENT_BACKUP_VERSION})"
                )
            )
        }
        return AppResult.Ok(backup)
    }

    /** Full referential-integrity report for UI display before restore. */
    fun validate(backup: ResearchBackup): RestoreReport {
        val data = backup.data
        val errors = ArrayList<String>()

        val annotationIds = data.annotations.map { it.annotationId }.toSet()
        val tagIds = data.tags.map { it.tagId }.toSet()
        val collectionIds = data.collections.map { it.collectionId }.toSet()
        val commentIds = data.comments.map { it.commentId }.toSet()

        // Anchors must belong to known annotations.
        data.anchors.forEach { anchor ->
            if (anchor.annotationId !in annotationIds) {
                errors += "Anchor ${anchor.anchorId} references unknown annotation ${anchor.annotationId}"
            }
        }
        // Comment threads: known annotation + known root comment.
        data.threads.forEach { thread ->
            if (thread.annotationId !in annotationIds) {
                errors += "Thread ${thread.threadId} references unknown annotation ${thread.annotationId}"
            }
            if (thread.rootCommentId !in commentIds) {
                errors += "Thread ${thread.threadId} references unknown root comment ${thread.rootCommentId}"
            }
        }
        // Comments: same-thread parents that exist and form no cycle.
        val commentsById = data.comments.associateBy { it.commentId }
        data.comments.forEach { comment ->
            val parentId = comment.parentCommentId
            if (parentId != null) {
                val parent = commentsById[parentId]
                if (parent == null) {
                    errors += "Comment ${comment.commentId} references unknown parent $parentId"
                } else if (parent.threadId != comment.threadId) {
                    errors += "Comment ${comment.commentId} has a parent in a different thread"
                } else {
                    // Cycle walk over ancestor ids (bounded).
                    val seen = mutableSetOf(comment.commentId)
                    var currentId: String? = parentId
                    var depth = 0
                    while (depth < 64 && currentId != null) {
                        if (!seen.add(currentId)) {
                            errors += "Comment cycle detected at ${comment.commentId}"
                            break
                        }
                        currentId = commentsById[currentId]?.parentCommentId
                        depth++
                    }
                }
            }
        }
        data.tagAssignments.forEach { assignment ->
            if (assignment.annotationId !in annotationIds) {
                errors += "Tag assignment references unknown annotation ${assignment.annotationId}"
            }
            if (assignment.tagId !in tagIds) {
                errors += "Tag assignment references unknown tag ${assignment.tagId}"
            }
        }
        data.collectionItems.forEach { item ->
            if (item.collectionId !in collectionIds) {
                errors += "Collection item references unknown collection ${item.collectionId}"
            }
            if (item.annotationId !in annotationIds) {
                errors += "Collection item references unknown annotation ${item.annotationId}"
            }
        }
        var dangling = 0
        data.relations.forEach { relation ->
            val fromMissing = relation.fromType == "ANNOTATION" && relation.fromId !in annotationIds
            val toMissing = relation.toType == "ANNOTATION" && relation.toId !in annotationIds
            if (fromMissing || toMissing) dangling++
        }

        return RestoreReport(valid = errors.isEmpty(), errors = errors, danglingRelations = dangling)
    }

    fun toBundle(backup: ResearchBackup): AppResult<ResearchExportBundle> {
        val report = validate(backup)
        return if (report.valid) {
            AppResult.Ok(backup.data)
        } else {
            AppResult.Err(AppError.InvalidResponse(report.errors.joinToString("; ")))
        }
    }

    companion object {
        const val MAX_BACKUP_BYTES = 32 * 1024 * 1024
    }
}