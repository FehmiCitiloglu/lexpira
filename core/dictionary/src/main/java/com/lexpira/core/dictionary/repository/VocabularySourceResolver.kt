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
import com.lexpira.core.dictionary.domain.WordNormalizer
import com.lexpira.core.document.TextSelectionProvider
import javax.inject.Inject

data class VocabularySourceTarget(val page: Int, val quad: TextQuad?, val needsRepair: Boolean, val message: String)

class VocabularySourceResolver @Inject constructor(private val db: LexpiraDatabase,
    private val annotations: AnnotationRepository, private val normalizer: WordNormalizer, private val time: TimeProvider) {
    suspend fun resolve(id: String, documentId: String, pages: Int, text: TextSelectionProvider): VocabularySourceTarget? {
        val capture = db.vocabularyDao().byId(id)?.takeIf { it.documentId == documentId } ?: return null
        val saved = capture.documentAnchorId?.let { db.annotationDao().anchorById(it) }
        if (saved == null) return VocabularySourceTarget(capture.pageIndex.coerceIn(0, pages - 1), null, true,
            "Only the source page is available. Select the original word to attach a source anchor.")
        val anchor = AnnotationMappers().toDomain(saved)
        val snapshots = ((capture.pageIndex - 1).coerceAtLeast(0)..(capture.pageIndex + 1).coerceAtMost(pages - 1)).map { page ->
            PageTextSnapshot(page, text.pageText(page).getOrNull().orEmpty(), emptyList())
        }
        val document = db.documentDao().getById(documentId)
        val resolution = AnchorResolver().resolve(anchor, snapshots, DocumentFingerprint(pages, document?.contentHash.orEmpty(), document?.documentRevision ?: 0))
        val exact = resolution.status in setOf(AnchorStatus.RESOLVED_EXACT, AnchorStatus.RESOLVED_CONTEXTUAL)
        val sameRevision = (document?.documentRevision ?: 0) == capture.documentRevision
        val geometry = if (resolution.status == AnchorStatus.RESOLVED_EXACT && sameRevision &&
            resolution.resolvedStartPageIndex == anchor.startPageIndex) anchor.pageGeometry.firstOrNull()?.quads?.firstOrNull() else null
        return VocabularySourceTarget(resolution.resolvedStartPageIndex ?: capture.pageIndex.coerceIn(0, pages - 1), geometry,
            !exact || geometry == null, if (geometry != null) "Saved vocabulary passage" else
                "The passage cannot be located precisely (${resolution.status}). Select the original word to re-anchor it.")
    }
    suspend fun reanchor(id: String, selection: DocumentTextAnchor) = db.withTransaction {
        val capture = db.vocabularyDao().byId(id) ?: error("Saved word was removed")
        require(selection.documentId.value == capture.documentId && selection.startPageIndex == selection.endPageIndex)
        require(normalizer.normalize(selection.selectedText, capture.sourceLanguage) == normalizer.normalize(capture.surfaceForm, capture.sourceLanguage)) {
            "Select the original saved word, then retry."
        }
        val old = capture.documentAnchorId?.let { db.annotationDao().anchorById(it) }
        val anchor = selection.copy(id = AnchorId(old?.anchorId ?: "vocabulary-anchor-$id"))
        val result = if (old != null) annotations.replaceAnchors(AnnotationId(old.annotationId), listOf(anchor)) else annotations.upsert(Annotation(
            AnnotationId("vocabulary-reference-$id"), anchor.documentId, anchor.documentRevision, AnnotationType.RESEARCH_REFERENCE,
            listOf(anchor), "local", 0xFF5C6BC0, 1f, "Vocabulary: ${capture.lemma}", capture.contextualMeaning,
            AnnotationPayload.None(), time.nowMillis(), time.nowMillis(), null))
        require(result is AppResult.Ok) { "Could not update source anchor" }
        db.vocabularyDao().updateSource(id, anchor.id.value, anchor.startPageIndex, anchor.documentRevision)
    }
}
