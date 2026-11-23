package com.lexpira.core.dictionary.repository

import androidx.room.withTransaction
import com.lexpira.core.annotation.anchor.AnchorResolver
import com.lexpira.core.annotation.model.*
import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.repository.AnnotationRepository
import com.lexpira.core.annotation.repository.impl.AnnotationMappers
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.LearningNoteEntity
import com.lexpira.core.database.entity.TextAnchorEntity
import com.lexpira.core.dictionary.domain.WordNormalizer
import com.lexpira.core.document.TextSelectionProvider
import javax.inject.Inject

data class VocabularySourceTarget(val page: Int, val quad: TextQuad?, val needsRepair: Boolean, val message: String)

/**
 * Resolves exact PDF page + highlight quad for saved vocabulary captures and FSRS-6 learning notes.
 *
 * Phase 6.2 guarantee: even if the legacy `vocabulary_captures` row was deleted (or the FSRS note
 * was created directly from a highlight/margin note/research annotation without a capture), this
 * resolver falls back cleanly to `learning_notes.documentAnchorId` and `learning_notes.sourceAnnotationId`.
 */
class VocabularySourceResolver @Inject constructor(
    private val db: LexpiraDatabase,
    private val annotations: AnnotationRepository,
    private val normalizer: WordNormalizer,
    private val time: TimeProvider,
) {
    suspend fun resolve(
        id: String,
        documentId: String,
        pages: Int,
        text: TextSelectionProvider,
    ): VocabularySourceTarget? {
        if (pages <= 0) return null
        val capture = db.vocabularyDao().byId(id)?.takeIf { it.documentId == documentId }
        val learningNote = if (capture == null) findLearningNote(id, documentId) else null
        if (capture == null && learningNote == null) return null

        val sourcePageIndex = capture?.pageIndex ?: learningNote!!.pageIndex
        val sourceRevision = capture?.documentRevision ?: learningNote!!.documentRevision
        val savedAnchor: TextAnchorEntity? = when {
            capture != null -> capture.documentAnchorId?.let { db.annotationDao().anchorById(it) }
                ?: db.learningNoteDao().bySourceCaptureId(capture.captureId)?.let { resolveAnchorForLearningNote(it) }
            learningNote != null -> resolveAnchorForLearningNote(learningNote)
            else -> null
        }

        if (savedAnchor == null) {
            return VocabularySourceTarget(
                page = sourcePageIndex.coerceIn(0, pages - 1),
                quad = null,
                needsRepair = true,
                message = "Only the source page is available. Select the original passage to attach a source anchor.",
            )
        }

        val anchor = AnnotationMappers().toDomain(savedAnchor)
        val centerPage = anchor.startPageIndex.coerceIn(0, pages - 1)
        val snapshots = ((centerPage - 1).coerceAtLeast(0)..(centerPage + 1).coerceAtMost(pages - 1)).map { page ->
            PageTextSnapshot(page, text.pageText(page).getOrNull().orEmpty(), emptyList())
        }
        val document = db.documentDao().getById(documentId)
        val resolution = AnchorResolver().resolve(
            anchor,
            snapshots,
            DocumentFingerprint(pages, document?.contentHash.orEmpty(), document?.documentRevision ?: 0),
        )
        val exact = resolution.status in setOf(AnchorStatus.RESOLVED_EXACT, AnchorStatus.RESOLVED_CONTEXTUAL)
        val sameRevision = (document?.documentRevision ?: 0) == sourceRevision ||
            (document?.documentRevision ?: 0) == anchor.documentRevision
        val geometry = if (resolution.status == AnchorStatus.RESOLVED_EXACT && sameRevision &&
            resolution.resolvedStartPageIndex == anchor.startPageIndex
        ) {
            anchor.pageGeometry.firstOrNull()?.quads?.firstOrNull()
        } else {
            null
        }
        return VocabularySourceTarget(
            page = (resolution.resolvedStartPageIndex ?: sourcePageIndex).coerceIn(0, pages - 1),
            quad = geometry,
            needsRepair = !exact || geometry == null,
            message = if (geometry != null) {
                "Saved source passage"
            } else {
                "The passage cannot be located precisely (${resolution.status}). Select the original text to re-anchor it."
            },
        )
    }

    suspend fun reanchor(id: String, selection: DocumentTextAnchor) = db.withTransaction {
        val capture = db.vocabularyDao().byId(id)
        val learningNote = if (capture == null) {
            db.learningNoteDao().byId(id) ?: db.learningNoteDao().bySourceCaptureId(id)
        } else {
            db.learningNoteDao().bySourceCaptureId(id)
        }
        require(capture != null || learningNote != null) { "Saved word or learning note was removed" }

        val expectedDocId = capture?.documentId ?: learningNote!!.documentId
        require(expectedDocId != null && selection.documentId.value == expectedDocId && selection.startPageIndex == selection.endPageIndex)

        if (capture != null) {
            require(
                normalizer.normalize(selection.selectedText, capture.sourceLanguage) ==
                    normalizer.normalize(capture.surfaceForm, capture.sourceLanguage),
            ) {
                "Select the original saved word, then retry."
            }
        }

        val existingAnchorId = capture?.documentAnchorId ?: learningNote?.documentAnchorId
        val old = existingAnchorId?.let { db.annotationDao().anchorById(it) }
        val anchor = selection.copy(id = AnchorId(old?.anchorId ?: "vocabulary-anchor-$id"))
        val label = capture?.lemma ?: learningNote?.lemma ?: selection.selectedText
        val body = capture?.contextualMeaning ?: learningNote?.contextualMeaning ?: ""
        val result = if (old != null) {
            annotations.replaceAnchors(AnnotationId(old.annotationId), listOf(anchor))
        } else {
            annotations.upsert(
                Annotation(
                    AnnotationId("vocabulary-reference-$id"),
                    anchor.documentId,
                    anchor.documentRevision,
                    AnnotationType.RESEARCH_REFERENCE,
                    listOf(anchor),
                    "local",
                    0xFF5C6BC0,
                    1f,
                    "Vocabulary: $label",
                    body,
                    AnnotationPayload.None(),
                    time.nowMillis(),
                    time.nowMillis(),
                    null,
                ),
            )
        }
        require(result is AppResult.Ok) { "Could not update source anchor" }
        if (capture != null) {
            db.vocabularyDao().updateSource(id, anchor.id.value, anchor.startPageIndex, anchor.documentRevision)
        }
        if (learningNote != null) {
            db.learningNoteDao().upsert(
                learningNote.copy(
                    documentAnchorId = anchor.id.value,
                    pageIndex = anchor.startPageIndex,
                    documentRevision = anchor.documentRevision,
                    updatedAt = time.nowMillis(),
                ),
            )
        }
    }

    private suspend fun findLearningNote(id: String, documentId: String): LearningNoteEntity? {
        val byNoteId = db.learningNoteDao().byId(id)?.takeIf { it.documentId == documentId }
        if (byNoteId != null) return byNoteId
        val byCapture = db.learningNoteDao().bySourceCaptureId(id)?.takeIf { it.documentId == documentId }
        if (byCapture != null) return byCapture
        return db.learningNoteDao().bySourceAnnotationId(id).firstOrNull { it.documentId == documentId }
    }

    private suspend fun resolveAnchorForLearningNote(note: LearningNoteEntity): TextAnchorEntity? {
        note.documentAnchorId?.let { anchorId ->
            db.annotationDao().anchorById(anchorId)?.let { return it }
        }
        note.sourceAnnotationId?.let { annotationId ->
            db.annotationDao().withAnchors(annotationId)?.anchors?.firstOrNull()?.let { return it }
        }
        return null
    }
}
