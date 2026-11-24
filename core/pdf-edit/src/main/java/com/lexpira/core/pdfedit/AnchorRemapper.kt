package com.lexpira.core.pdfedit

import androidx.room.withTransaction
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.AnchorHistoryEntity
import com.lexpira.core.database.entity.DocumentPageIdentityEntity
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Impact preview shown to the user before confirming destructive page deletions.
 */
data class PageDeletionImpact(
    val pageIndices: Set<Int>,
    val affectedTextAnnotationsCount: Int,
    val affectedInkStrokesCount: Int,
    val affectedBookmarksCount: Int,
    val affectedVocabularyCapturesCount: Int,
    val affectedLearningNotesCount: Int,
    val affectedIncrementalItemsCount: Int,
) {
    val totalAffectedItems: Int
        get() = affectedTextAnnotationsCount +
            affectedInkStrokesCount +
            affectedBookmarksCount +
            affectedVocabularyCapturesCount +
            affectedLearningNotesCount +
            affectedIncrementalItemsCount
}

/**
 * Computed deterministic remapping from an older revision's active page list to a new revision's
 * page list using [DocumentPageIdentity.stablePageId].
 */
data class PageRemapPlan(
    /** old 0-based pageIndex -> new 0-based pageIndex for every surviving page. */
    val oldToNewIndex: Map<Int, Int>,
    /** old 0-based pageIndices whose stablePageId was deleted. */
    val deletedOldIndices: Set<Int>,
    /** old 0-based pageIndex -> additional duplicated new 0-based pageIndices (provenance). */
    val duplicatedOldToNewIndices: Map<Int, List<Int>>,
    /** new 0-based pageIndex -> rotation delta in degrees applied in this transition. */
    val rotatedNewIndices: Map<Int, Int>,
)

data class AnchorRemapSummary(
    val remappedAnchors: Int,
    val orphanedAnchorsPreserved: Int,
    val remappedInkStrokes: Int,
    val orphanedInkStrokesFlagged: Int,
    val remappedBookmarks: Int,
    val deletedPageBookmarksRemoved: Int,
    val remappedVocabularyCaptures: Int,
    val orphanedVocabularyCapturesPreserved: Int,
    val remappedLearningNotes: Int,
    val orphanedLearningNotesPreserved: Int,
    val remappedIncrementalItems: Int,
)

/**
 * Preserves academic research notes, text highlights, comments, S Pen ink, bookmarks,
 * vocabulary captures, and FSRS-6 learning notes across PDF page mutations using
 * [DocumentPageIdentity.stablePageId].
 *
 * Non-negotiable data safety guarantees:
 * - Reordering/inserting pages updates page indices deterministically across all Lexpira tables.
 * - Deleting a page NEVER silently deletes research notes, comments, vocabulary captures,
 *   or FSRS-6 learning cards: source quotes are preserved verbatim, affected anchors are
 *   flagged with `-1` page index + audit entry in `anchor_history`, so
 *   [com.lexpira.core.annotation.anchor.AnchorResolver] surfaces them as `ORPHANED` for recovery.
 */
@Singleton
class AnchorRemapper @Inject constructor(
    private val database: LexpiraDatabase,
    private val timeProvider: TimeProvider,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun computeRemapPlan(
        oldIdentities: List<DocumentPageIdentity>,
        newIdentities: List<DocumentPageIdentity>,
    ): PageRemapPlan {
        val oldActive = oldIdentities.filter { !it.deleted && it.currentPageIndex >= 0 }
        val newActiveByStableId = newIdentities
            .filter { !it.deleted && it.currentPageIndex >= 0 }
            .associateBy { it.stablePageId }

        val oldToNew = LinkedHashMap<Int, Int>()
        val deletedOld = LinkedHashSet<Int>()
        val rotatedNew = LinkedHashMap<Int, Int>()

        for (old in oldActive) {
            val match = newActiveByStableId[old.stablePageId]
            if (match != null) {
                oldToNew[old.currentPageIndex] = match.currentPageIndex
                val delta = ((match.rotationDegrees - old.rotationDegrees) % 360 + 360) % 360
                if (delta != 0) {
                    rotatedNew[match.currentPageIndex] = delta
                }
            } else {
                deletedOld += old.currentPageIndex
            }
        }

        val oldIndexByStableId = oldActive.associate { it.stablePageId to it.currentPageIndex }
        val duplicated = LinkedHashMap<Int, MutableList<Int>>()
        for (newPage in newIdentities) {
            if (!newPage.deleted && newPage.currentPageIndex >= 0 &&
                newPage.sourcePageId != null &&
                newPage.sourcePageId != newPage.stablePageId
            ) {
                val srcOldIdx = oldIndexByStableId[newPage.sourcePageId]
                if (srcOldIdx != null) {
                    duplicated.getOrPut(srcOldIdx) { mutableListOf() }.add(newPage.currentPageIndex)
                }
            }
        }

        return PageRemapPlan(
            oldToNewIndex = oldToNew,
            deletedOldIndices = deletedOld,
            duplicatedOldToNewIndices = duplicated,
            rotatedNewIndices = rotatedNew,
        )
    }

    suspend fun analyzeDeletionImpact(
        documentId: String,
        pageIndices: Set<Int>,
    ): PageDeletionImpact {
        if (pageIndices.isEmpty()) {
            return PageDeletionImpact(emptySet(), 0, 0, 0, 0, 0, 0)
        }
        val annotations = database.annotationDao().withAnchorsForDocument(documentId, includeDeleted = false)
        val affectedAnns = annotations.count { entry ->
            entry.anchors.any { a ->
                a.startPageIndex >= 0 && (a.startPageIndex..a.endPageIndex).any { it in pageIndices }
            }
        }
        val inkCount = pageIndices.sumOf { p ->
            database.inkStrokeDao().forPage(documentId, p).size
        }
        val bookmarks = database.documentBookmarkDao().listForDocument(documentId)
            .count { it.pageIndex in pageIndices }
        val vocabCount = database.vocabularyDao().forDocument(documentId)
            .count { it.pageIndex in pageIndices }
        val learningCount = database.learningNoteDao().all()
            .count { it.documentId == documentId && it.pageIndex in pageIndices }
        val incrementalCount = database.incrementalReadingDao().all()
            .count { it.documentId == documentId && it.pageIndex in pageIndices }

        return PageDeletionImpact(
            pageIndices = pageIndices,
            affectedTextAnnotationsCount = affectedAnns,
            affectedInkStrokesCount = inkCount,
            affectedBookmarksCount = bookmarks,
            affectedVocabularyCapturesCount = vocabCount,
            affectedLearningNotesCount = learningCount,
            affectedIncrementalItemsCount = incrementalCount,
        )
    }

    suspend fun remapDocumentData(
        documentId: String,
        newDocumentRevision: Int,
        newPageCount: Int,
        plan: PageRemapPlan,
    ): AnchorRemapSummary = database.withTransaction {
        val now = timeProvider.nowMillis()
        var remappedAnchors = 0
        var orphanedAnchors = 0
        var remappedInk = 0
        var orphanedInk = 0
        var remappedBookmarks = 0
        var removedBookmarks = 0
        var remappedVocab = 0
        var orphanedVocab = 0
        var remappedLearning = 0
        var orphanedLearning = 0
        var remappedIncremental = 0

        // 1. Text anchors & annotations (NEVER delete annotations or quotes when a page is deleted!)
        val allWithAnchors = database.annotationDao().withAnchorsForDocument(documentId, includeDeleted = false)
        for (entry in allWithAnchors) {
            var annotationAffected = false
            for (anchor in entry.anchors) {
                if (anchor.startPageIndex < 0) continue // already orphaned from a prior deletion
                val mappedStart = plan.oldToNewIndex[anchor.startPageIndex]
                val mappedEnd = plan.oldToNewIndex[anchor.endPageIndex]
                if (mappedStart != null && mappedEnd != null) {
                    val newStart = minOf(mappedStart, mappedEnd)
                    val newEnd = maxOf(mappedStart, mappedEnd)
                    val updatedGeoJson = remapPageGeometryJson(anchor.pageGeometryJson, plan.oldToNewIndex)
                    if (newStart != anchor.startPageIndex || newEnd != anchor.endPageIndex ||
                        updatedGeoJson != anchor.pageGeometryJson || anchor.documentRevision != newDocumentRevision
                    ) {
                        database.annotationDao().insertAnchors(
                            listOf(
                                anchor.copy(
                                    documentRevision = newDocumentRevision,
                                    startPageIndex = newStart,
                                    endPageIndex = newEnd,
                                    pageGeometryJson = updatedGeoJson,
                                    updatedAt = now,
                                ),
                            ),
                        )
                        remappedAnchors++
                        annotationAffected = true
                    }
                } else {
                    // Page deleted: preserve selectedText verbatim and flag anchor as orphaned (-1 pageIndex)
                    // while writing an audit entry to anchor_history for user-guided recovery/reattachment.
                    database.annotationDao().insertHistory(
                        AnchorHistoryEntity(
                            anchorId = anchor.anchorId,
                            previousAnchorJson = """{"pageIndex":${anchor.startPageIndex},"selectedText":${JsonPrimitive(anchor.selectedText)},"status":"ACTIVE"}""",
                            replacementAnchorJson = """{"pageIndex":-1,"status":"ORPHANED_PAGE_DELETED","revision":$newDocumentRevision}""",
                            recordedAt = now,
                        ),
                    )
                    database.annotationDao().insertAnchors(
                        listOf(
                            anchor.copy(
                                startPageIndex = -1,
                                endPageIndex = -1,
                                pageGeometryJson = "[]",
                                updatedAt = now,
                            ),
                        ),
                    )
                    orphanedAnchors++
                    annotationAffected = true
                }
            }
            if (annotationAffected) {
                database.annotationDao().updateAnnotation(
                    entry.annotation.copy(
                        documentRevision = newDocumentRevision,
                        updatedAt = now,
                    ),
                )
            }
        }

        // 2. Handwritten ink strokes (move surviving strokes; flag deleted-page strokes with pageIndex = -1)
        val allStrokes = database.inkStrokeDao().listForDocument(documentId)
        val updatedStrokes = ArrayList<com.lexpira.core.database.entity.InkStrokeEntity>()
        for (stroke in allStrokes) {
            if (stroke.pageIndex < 0) continue
            val mapped = plan.oldToNewIndex[stroke.pageIndex]
            if (mapped != null) {
                if (mapped != stroke.pageIndex || stroke.documentRevision != newDocumentRevision) {
                    updatedStrokes += stroke.copy(
                        pageIndex = mapped,
                        documentRevision = newDocumentRevision,
                        updatedAt = now,
                    )
                    remappedInk++
                }
            } else {
                updatedStrokes += stroke.copy(
                    pageIndex = -1,
                    documentRevision = newDocumentRevision,
                    updatedAt = now,
                )
                orphanedInk++
            }
        }
        if (updatedStrokes.isNotEmpty()) {
            database.inkStrokeDao().upsertAll(updatedStrokes)
        }

        // 3. Document bookmarks
        val bookmarks = database.documentBookmarkDao().listForDocument(documentId)
        for (bm in bookmarks) {
            val mapped = plan.oldToNewIndex[bm.pageIndex]
            if (mapped != null) {
                if (mapped != bm.pageIndex) {
                    database.documentBookmarkDao().upsert(
                        bm.copy(pageIndex = mapped, updatedAt = now),
                    )
                    remappedBookmarks++
                }
            } else {
                database.documentBookmarkDao().delete(bm.bookmarkId)
                removedBookmarks++
            }
        }

        // 4. Vocabulary captures (NEVER deleted on page removal — preserved with orphaned indicator)
        val captures = database.vocabularyDao().forDocument(documentId)
        for (cap in captures) {
            if (cap.pageIndex < 0) continue
            val mapped = plan.oldToNewIndex[cap.pageIndex]
            if (mapped != null) {
                if (mapped != cap.pageIndex || cap.documentRevision != newDocumentRevision) {
                    database.vocabularyDao().updatePageAndRevision(
                        id = cap.captureId,
                        page = mapped,
                        revision = newDocumentRevision,
                    )
                    remappedVocab++
                }
            } else {
                database.vocabularyDao().updatePageAndRevision(
                    id = cap.captureId,
                    page = -1,
                    revision = newDocumentRevision,
                )
                orphanedVocab++
            }
        }

        // 5. FSRS-6 Learning notes (NEVER deleted — review history & quotes stay 100% intact)
        val notes = database.learningNoteDao().all().filter { it.documentId == documentId }
        for (note in notes) {
            if (note.pageIndex < 0) continue
            val mapped = plan.oldToNewIndex[note.pageIndex]
            if (mapped != null) {
                if (mapped != note.pageIndex || note.documentRevision != newDocumentRevision) {
                    database.learningNoteDao().upsert(
                        note.copy(
                            pageIndex = mapped,
                            documentRevision = newDocumentRevision,
                            updatedAt = now,
                        ),
                    )
                    remappedLearning++
                }
            } else {
                database.learningNoteDao().upsert(
                    note.copy(
                        pageIndex = -1,
                        documentRevision = newDocumentRevision,
                        updatedAt = now,
                    ),
                )
                orphanedLearning++
            }
        }

        // 6. Incremental reading items (preserved; page index updated or flagged -1)
        val irItems = database.incrementalReadingDao().all().filter { it.documentId == documentId }
        for (item in irItems) {
            if (item.pageIndex < 0) continue
            val mapped = plan.oldToNewIndex[item.pageIndex]
            if (mapped != null && mapped != item.pageIndex) {
                database.incrementalReadingDao().upsert(item.copy(pageIndex = mapped))
                remappedIncremental++
            } else if (mapped == null) {
                database.incrementalReadingDao().upsert(item.copy(pageIndex = -1))
            }
        }

        // 7. Imported third-party PDF annotation provenance rows
        val imported = database.pdfEditDao().importedAnnotationsForDocument(documentId)
        for (imp in imported) {
            if (imp.pageIndex < 0) continue
            val mapped = plan.oldToNewIndex[imp.pageIndex]
            if (mapped != null && mapped != imp.pageIndex) {
                database.pdfEditDao().updateImportedAnnotationPage(imp.importId, mapped)
            } else if (mapped == null) {
                database.pdfEditDao().updateImportedAnnotationPage(imp.importId, -1)
            }
        }

        // 8. Clamp reading position safely to valid page range
        val pos = database.readingPositionDao().get(documentId)
        if (pos != null && newPageCount > 0) {
            val mapped = plan.oldToNewIndex[pos.pageIndex] ?: pos.pageIndex.coerceIn(0, newPageCount - 1)
            if (mapped != pos.pageIndex) {
                database.readingPositionDao().upsert(pos.copy(pageIndex = mapped, updatedAt = now))
            }
        }

        AnchorRemapSummary(
            remappedAnchors = remappedAnchors,
            orphanedAnchorsPreserved = orphanedAnchors,
            remappedInkStrokes = remappedInk,
            orphanedInkStrokesFlagged = orphanedInk,
            remappedBookmarks = remappedBookmarks,
            deletedPageBookmarksRemoved = removedBookmarks,
            remappedVocabularyCaptures = remappedVocab,
            orphanedVocabularyCapturesPreserved = orphanedVocab,
            remappedLearningNotes = remappedLearning,
            orphanedLearningNotesPreserved = orphanedLearning,
            remappedIncrementalItems = remappedIncremental,
        )
    }

    internal fun remapPageGeometryJson(rawJson: String, oldToNew: Map<Int, Int>): String {
        if (rawJson.isBlank() || rawJson == "[]") return rawJson
        return runCatching {
            val arr = json.parseToJsonElement(rawJson).jsonArray
            val mapped = arr.mapNotNull { elem ->
                val obj = elem.jsonObject
                val oldPage = obj["pageIndex"]?.jsonPrimitive?.int ?: return@mapNotNull elem
                val newPage = oldToNew[oldPage] ?: return@mapNotNull null
                val updatedMap = obj.toMutableMap()
                updatedMap["pageIndex"] = JsonPrimitive(newPage)
                JsonObject(updatedMap)
            }
            JsonArray(mapped).toString()
        }.getOrDefault(rawJson)
    }

    companion object {
        fun entityToDomain(e: DocumentPageIdentityEntity): DocumentPageIdentity =
            DocumentPageIdentity(
                documentId = e.documentId,
                revisionId = e.revisionId,
                stablePageId = e.stablePageId,
                currentPageIndex = e.currentPageIndex,
                sourcePageId = e.sourcePageId,
                sourceDocumentId = e.sourceDocumentId,
                pageFingerprint = e.pageFingerprint,
                rotationDegrees = e.rotationDegrees,
                deleted = e.deleted,
            )

        fun domainToEntity(d: DocumentPageIdentity): DocumentPageIdentityEntity =
            DocumentPageIdentityEntity(
                identityId = "${d.revisionId}:${d.stablePageId}",
                documentId = d.documentId,
                revisionId = d.revisionId,
                stablePageId = d.stablePageId,
                currentPageIndex = d.currentPageIndex,
                sourcePageId = d.sourcePageId,
                sourceDocumentId = d.sourceDocumentId,
                pageFingerprint = d.pageFingerprint,
                rotationDegrees = d.rotationDegrees,
                deleted = d.deleted,
            )
    }
}
