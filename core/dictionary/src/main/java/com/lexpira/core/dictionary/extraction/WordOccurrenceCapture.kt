package com.lexpira.core.dictionary.extraction

import com.lexpira.core.annotation.anchor.AnchorBuilder
import com.lexpira.core.annotation.anchor.SelectedPageSegment
import com.lexpira.core.annotation.model.ExtractionMethod
import com.lexpira.core.annotation.model.TextQuad
import com.lexpira.core.common.AppResult
import com.lexpira.core.dictionary.domain.OccurrenceExtractionMethod
import com.lexpira.core.dictionary.domain.WordNormalizer
import com.lexpira.core.dictionary.domain.WordOccurrence
import com.lexpira.core.document.DocumentId
import com.lexpira.core.document.TextSelectionProvider
import com.lexpira.core.document.ViewportTransform

/**
 * Captures a [WordOccurrence]: word targeting + context extraction + optional Phase 3
 * anchor capture, assembled into the frozen dictionary domain model. The surface form
 * is preserved verbatim; the lemma comes from [WordNormalizer] and is NEVER guessed —
 * when morphology is ambiguous or unmatched, the surface form is kept and the
 * alternatives stay out of the occurrence (they belong to
 * [com.lexpira.core.dictionary.domain.WordLookupResult.lemmaAlternatives]).
 */

/** Everything capture needs to know about the document and how the word was found. */
data class OccurrenceCaptureRequest(
    val documentId: DocumentId,
    val documentRevision: Int,
    val language: String,
    val extractionMethod: OccurrenceExtractionMethod,
    /**
     * Build a [com.lexpira.core.annotation.model.DocumentTextAnchor] for the word and
     * record its id on the occurrence. Requires an [AnchorBuilder]; silently skipped
     * (with `documentAnchorId = null`) when no builder is wired or the offsets cannot
     * anchor exactly.
     */
    val captureAnchor: Boolean = true,
)

/**
 * Assembles [WordOccurrence]s. Stateless apart from its injected collaborators; the
 * page text is fetched exactly once per capture and shared by the context extraction
 * and the anchor segment.
 */
class WordOccurrenceCapture(
    private val text: TextSelectionProvider,
    private val wordNormalizer: WordNormalizer,
    private val anchorBuilder: AnchorBuilder? = null,
    private val contextExtractor: ContextExtractor = ContextExtractor(text),
) {

    /** Full pipeline convenience: viewport coordinates → targeted word → occurrence. */
    suspend fun captureViewport(
        wordTargeter: WordTargeter,
        transform: ViewportTransform,
        pageIndex: Int,
        viewportX: Float,
        viewportY: Float,
        request: OccurrenceCaptureRequest,
    ): AppResult<WordOccurrence?> {
        val targeted = wordTargeter.targetAt(transform, pageIndex, viewportX, viewportY)
        val word = when (targeted) {
            is AppResult.Err -> return targeted
            is AppResult.Ok -> targeted.value ?: return AppResult.ok(null)
        }
        return when (val occurrence = capture(word, request)) {
            is AppResult.Err -> occurrence
            is AppResult.Ok -> AppResult.ok(occurrence.value)
        }
    }

    /** Captures the occurrence for an already-targeted word. */
    suspend fun capture(
        word: TargetedWord,
        request: OccurrenceCaptureRequest,
    ): AppResult<WordOccurrence> {
        val pageResult = text.pageText(word.pageIndex)
        val pageText = when (pageResult) {
            is AppResult.Ok -> pageResult.value
            is AppResult.Err -> return pageResult
        }
        val context = contextExtractor.extractFrom(pageText, word)
        return AppResult.ok(
            WordOccurrence(
                documentId = request.documentId.value,
                documentRevision = request.documentRevision,
                pageIndex = word.pageIndex,
                surfaceForm = word.surfaceForm,
                lemma = lemmaFor(word.surfaceForm, request.language),
                language = request.language,
                sourceSentence = context.sourceSentence,
                paragraphContext = context.paragraphContext,
                documentAnchorId = buildAnchorId(word, context, pageText, request),
                extractionMethod = request.extractionMethod,
            ),
        )
    }

    /**
     * Primary lemma candidate only. When morphology is ambiguous (no primary) the
     * surface form is kept — the occurrence never silently picks one of several
     * plausible lemmas.
     */
    private fun lemmaFor(surfaceForm: String, language: String): String {
        val candidates = wordNormalizer.lemmatize(surfaceForm, language)
        return candidates.primary ?: surfaceForm
    }

    /** Anchor id for the word, or null when capture is off or cannot anchor exactly. */
    private fun buildAnchorId(
        word: TargetedWord,
        context: OccurrenceContext,
        pageText: String,
        request: OccurrenceCaptureRequest,
    ): String? {
        if (!request.captureAnchor) return null
        val builder = anchorBuilder ?: return null
        if (word.charStart < 0 || word.charEnd <= word.charStart) return null
        if (word.charEnd > pageText.length) return null
        val anchor = builder.build(
            documentId = request.documentId,
            documentRevision = request.documentRevision,
            segments = listOf(
                SelectedPageSegment(
                    pageIndex = word.pageIndex,
                    pageText = pageText,
                    startOffset = word.charStart,
                    endOffset = word.charEnd,
                    quads = listOf(
                        TextQuad(
                            left = word.bounds.left,
                            top = word.bounds.top,
                            right = word.bounds.right,
                            bottom = word.bounds.bottom,
                        ),
                    ),
                    prefixText = context.prefixText,
                    suffixText = context.suffixText,
                ),
            ),
            extractionMethod = AnchorExtractionMapping.from(request.extractionMethod),
        )
        return anchor.id.value
    }
}

/** Mapping between the dictionary and annotation extraction vocabularies. */
object AnchorExtractionMapping {
    fun from(method: OccurrenceExtractionMethod): ExtractionMethod = when (method) {
        OccurrenceExtractionMethod.EMBEDDED_PDF_TEXT -> ExtractionMethod.EMBEDDED_PDF_TEXT
        OccurrenceExtractionMethod.OCR_TEXT -> ExtractionMethod.OCR_TEXT
        OccurrenceExtractionMethod.USER_SELECTION -> ExtractionMethod.USER_SELECTED_REGION
    }
}