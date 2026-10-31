package com.lexpira.core.dictionary.extraction

import com.lexpira.core.annotation.anchor.AnchorBuilder
import com.lexpira.core.annotation.model.ExtractionMethod
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.dictionary.domain.LemmaStrategy
import com.lexpira.core.dictionary.domain.OccurrenceExtractionMethod
import com.lexpira.core.document.DocumentId
import com.lexpira.core.document.PageRect
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WordOccurrenceCaptureTest {

    private val pageText = "The quantum state evolves unitarily. Measurement collapses it."

    private fun targeted(word: String, sentence: String? = "The quantum state evolves."): TargetedWord {
        val start = pageText.indexOf(word)
        require(start >= 0) { "fixture word not in text" }
        return TargetedWord(
            pageIndex = 0,
            surfaceForm = word,
            charStart = start,
            charEnd = start + word.length,
            bounds = PageRect(10f, 20f, 30f, 40f),
            sentence = sentence,
        )
    }

    private fun request(
        captureAnchor: Boolean = true,
        method: OccurrenceExtractionMethod = OccurrenceExtractionMethod.EMBEDDED_PDF_TEXT,
    ) = OccurrenceCaptureRequest(
        documentId = DocumentId("doc-7"),
        documentRevision = 3,
        language = "en",
        extractionMethod = method,
        captureAnchor = captureAnchor,
    )

    private fun captureWith(
        normalizer: FakeWordNormalizer = FakeWordNormalizer(primary = "lemma-form", strategy = LemmaStrategy.FORM_TABLE),
        anchorIds: MutableList<String> = mutableListOf(),
    ) = WordOccurrenceCapture(
        text = FakeTextSelectionProvider(texts = mapOf(0 to pageText)),
        wordNormalizer = normalizer,
        anchorBuilder = AnchorBuilder(
            idFactory = { "anchor-${anchorIds.size + 1}".also { id -> anchorIds.add(id) } },
            timeProvider = { 42L },
        ),
    )

    @Test
    fun `occurrence carries verbatim surface form and mapped fields`() = runTest {
        val capture = captureWith()

        val occurrence = capture.capture(targeted("quantum"), request()).getOrNull()

        assertNotNull(occurrence)
        assertEquals("doc-7", occurrence!!.documentId)
        assertEquals(3, occurrence.documentRevision)
        assertEquals(0, occurrence.pageIndex)
        assertEquals("quantum", occurrence.surfaceForm)
        assertEquals("en", occurrence.language)
        assertEquals("The quantum state evolves.", occurrence.sourceSentence)
        assertEquals(OccurrenceExtractionMethod.EMBEDDED_PDF_TEXT, occurrence.extractionMethod)
        assertNotNull(occurrence.paragraphContext)
    }

    @Test
    fun `primary lemma candidate becomes the lemma`() = runTest {
        val capture = captureWith(FakeWordNormalizer(primary = "quantize", strategy = LemmaStrategy.FORM_TABLE))

        val occurrence = capture.capture(targeted("quantum"), request()).getOrNull()

        assertEquals("quantize", occurrence!!.lemma)
    }

    @Test
    fun `ambiguous morphology keeps the surface form`() = runTest {
        val capture = captureWith(
            FakeWordNormalizer(primary = null, alternatives = listOf("good", "well"), strategy = LemmaStrategy.MORPHOLOGY_RULES),
        )

        val occurrence = capture.capture(targeted("quantum"), request()).getOrNull()

        assertEquals("quantum", occurrence!!.lemma)
    }

    @Test
    fun `unmatched morphology keeps the surface form`() = runTest {
        val capture = captureWith(FakeWordNormalizer(primary = null, strategy = LemmaStrategy.NONE))

        val occurrence = capture.capture(targeted("quantum"), request()).getOrNull()

        assertEquals("quantum", occurrence!!.lemma)
    }

    @Test
    fun `anchor capture records the anchor id`() = runTest {
        val anchorIds = mutableListOf<String>()
        val capture = captureWith(anchorIds = anchorIds)

        val occurrence = capture.capture(targeted("quantum"), request(captureAnchor = true)).getOrNull()

        assertEquals("anchor-1", occurrence!!.documentAnchorId)
        assertEquals(listOf("anchor-1"), anchorIds)
    }

    @Test
    fun `anchor capture can be switched off`() = runTest {
        val anchorIds = mutableListOf<String>()
        val capture = captureWith(anchorIds = anchorIds)

        val occurrence = capture.capture(targeted("quantum"), request(captureAnchor = false)).getOrNull()

        assertNull(occurrence!!.documentAnchorId)
        assertTrue(anchorIds.isEmpty())
    }

    @Test
    fun `offsets outside the page text skip the anchor instead of crashing`() = runTest {
        val capture = captureWith()
        val word = TargetedWord(
            pageIndex = 0,
            surfaceForm = "quantum",
            charStart = 0,
            charEnd = 999,
            bounds = PageRect(10f, 20f, 30f, 40f),
            sentence = null,
        )

        val occurrence = capture.capture(word, request(captureAnchor = true)).getOrNull()

        assertNotNull(occurrence)
        assertNull(occurrence!!.documentAnchorId)
    }

    @Test
    fun `captureViewport returns null when nothing is targeted`() = runTest {
        val provider = FakeTextSelectionProvider(wordHit = AppResult.ok(null))
        val capture = WordOccurrenceCapture(provider, FakeWordNormalizer())

        val result = capture.captureViewport(
            wordTargeter = WordTargeter(FakeGeometryMapper(), provider),
            transform = testTransform(),
            pageIndex = 0,
            viewportX = 1f,
            viewportY = 1f,
            request = request(),
        )

        assertTrue(result.isOk)
        assertNull(result.getOrNull())
    }

    @Test
    fun `captureViewport propagates targeting failures`() = runTest {
        val provider = FakeTextSelectionProvider(
            wordHit = AppResult.err(AppError.DocumentCorrupted("broken page")),
        )
        val capture = WordOccurrenceCapture(provider, FakeWordNormalizer())

        val result = capture.captureViewport(
            wordTargeter = WordTargeter(FakeGeometryMapper(), provider),
            transform = testTransform(),
            pageIndex = 0,
            viewportX = 1f,
            viewportY = 1f,
            request = request(),
        )

        assertTrue(result is AppResult.Err)
    }

    @Test
    fun `page text failure propagates as error`() = runTest {
        val provider = FakeTextSelectionProvider(textError = AppError.Storage("no page"))
        val capture = WordOccurrenceCapture(provider, FakeWordNormalizer())

        val result = capture.capture(targeted("quantum"), request())

        assertTrue(result is AppResult.Err)
    }

    @Test
    fun `extraction method maps onto the anchor vocabulary`() {
        assertEquals(
            ExtractionMethod.EMBEDDED_PDF_TEXT,
            AnchorExtractionMapping.from(OccurrenceExtractionMethod.EMBEDDED_PDF_TEXT),
        )
        assertEquals(
            ExtractionMethod.OCR_TEXT,
            AnchorExtractionMapping.from(OccurrenceExtractionMethod.OCR_TEXT),
        )
        assertEquals(
            ExtractionMethod.USER_SELECTED_REGION,
            AnchorExtractionMapping.from(OccurrenceExtractionMethod.USER_SELECTION),
        )
    }
}