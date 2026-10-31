package com.lexpira.core.annotation.anchor

import com.lexpira.core.annotation.model.DocumentTextAnchor

/**
 * User-driven re-anchoring: builds a replacement anchor for an orphaned/ambiguous
 * anchor from the user's NEW selection. Pure — the caller persists both anchors
 * transactionally (see AnnotationRepository.replaceAnchors) and records history.
 */
class ReanchorService(
    private val idFactory: () -> String,
    private val timeProvider: () -> Long,
    private val builder: AnchorBuilder = AnchorBuilder(idFactory, timeProvider),
) {

    data class ReanchorPlan(
        val previous: DocumentTextAnchor,
        val replacement: DocumentTextAnchor,
    )

    fun plan(
        anchor: DocumentTextAnchor,
        userSelection: List<SelectedPageSegment>,
        now: Long,
    ): ReanchorPlan {
        require(userSelection.isNotEmpty()) { "Re-anchoring requires a user selection" }
        val replacement = builder.build(
            documentId = anchor.documentId,
            documentRevision = anchor.documentRevision,
            segments = userSelection,
            extractionMethod = com.lexpira.core.annotation.model.ExtractionMethod.USER_SELECTED_REGION,
        )
        return ReanchorPlan(previous = anchor, replacement = replacement)
    }
}