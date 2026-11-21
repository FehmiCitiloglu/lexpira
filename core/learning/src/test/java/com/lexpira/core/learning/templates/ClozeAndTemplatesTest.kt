package com.lexpira.core.learning.templates

import com.lexpira.core.dictionary.domain.PartOfSpeech
import com.lexpira.core.learning.domain.CardType
import com.lexpira.core.learning.domain.LearningNote
import com.lexpira.core.learning.domain.NoteExtractionSource
import com.lexpira.core.learning.domain.PronunciationMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClozeAndTemplatesTest {

    @Test
    fun `cloze never removes substring inside another word like run in runtime`() {
        val res = ClozeEngine.generate(
            sourceSentence = "The runtime overhead increased when we run the benchmark.",
            surfaceForm = "run",
            lemma = "run",
            language = "en",
        )
        assertTrue("Expected Resolved, got $res", res is ClozeResolution.Resolved)
        val resolved = res as ClozeResolution.Resolved
        assertEquals("The runtime overhead increased when we [...] the benchmark.", resolved.promptSentence)
        assertEquals("run", resolved.answerText)
        assertEquals("The runtime overhead increased when we {{c1::run}} the benchmark.", resolved.ankiClozeSentence)
    }

    @Test
    fun `cloze handles multiword expressions, inflected forms, punctuation, and Turkish Unicode`() {
        val multi = ClozeEngine.generate(
            sourceSentence = "Investors cannot bank on short-term forecasts.",
            surfaceForm = "bank on",
            lemma = "bank on",
            language = "en",
        ) as ClozeResolution.Resolved
        assertEquals("Investors cannot [...] short-term forecasts.", multi.promptSentence)

        val inflected = ClozeEngine.generate(
            sourceSentence = "Students retained key concepts after spaced practice.",
            surfaceForm = "retain",
            lemma = "retain",
            language = "en",
        ) as ClozeResolution.Resolved
        assertEquals("Students [...] key concepts after spaced practice.", inflected.promptSentence)
        assertEquals("retained", inflected.answerText)
        assertTrue("retained" in inflected.alternativeAcceptedAnswers)
        assertTrue("retain" in inflected.alternativeAcceptedAnswers)

        val turkish = ClozeEngine.generate(
            sourceSentence = "İstanbul'da düzenlenen bilimsel sempozyumda önemli veriler paylaşıldı.",
            surfaceForm = "İstanbul",
            lemma = "istanbul",
            language = "tr",
        ) as ClozeResolution.Resolved
        assertEquals("[...]'da düzenlenen bilimsel sempozyumda önemli veriler paylaşıldı.", turkish.promptSentence)
        assertEquals("İstanbul", turkish.answerText)
    }

    @Test
    fun `cloze flags multiple occurrences as ambiguous and preserves OCR uncertainty`() {
        val amb = ClozeEngine.generate(
            sourceSentence = "The bank near the river bank closed early.",
            surfaceForm = "bank",
            lemma = "bank",
            language = "en",
        )
        assertTrue(amb is ClozeResolution.Ambiguous)
        val ambiguous = amb as ClozeResolution.Ambiguous
        assertEquals(2, ambiguous.candidateSpans.size)

        // Manual span selection resolves ambiguity cleanly and preserves OCR uncertainty flag
        val chosen = ambiguous.candidateSpans[1]
        val manual = ClozeEngine.generate(
            sourceSentence = "The bank near the river bank closed early.",
            surfaceForm = "bank",
            lemma = "bank",
            language = "en",
            extractionMethod = NoteExtractionSource.OCR_TEXT,
            explicitStartOffset = chosen.startIndex,
            explicitEndOffset = chosen.endIndex,
        ) as ClozeResolution.Resolved
        assertEquals("The bank near the river [...] closed early.", manual.promptSentence)
        assertTrue(manual.ocrUncertain)
    }

    @Test
    fun `card generation skips nonsensical reverse, synonym without data, and ambiguous cloze while rendering all 6 types`() {
        val generator = DefaultCardGenerationService()
        val renderer = DefaultCardTemplateRenderer()
        val templates = BuiltInCardTemplates.defaults(1000L)

        val richNote = LearningNote(
            id = "n1",
            lemma = "retention",
            normalizedLemma = "retention",
            surfaceForm = "retention",
            sourceLanguage = "en",
            targetLanguage = "tr",
            partOfSpeech = PartOfSpeech.NOUN,
            contextualMeaning = "akılda tutma",
            alternativeMeanings = listOf("tutma", "saklama"),
            synonyms = listOf("recall", "preservation"),
            sourceSentence = "Repeated exposure improves retention.",
            translatedSentence = "Tekrarlı maruz kalma akılda tutmayı geliştirir.",
            pronunciationMetadata = PronunciationMetadata(ipa = "/rɪˈtɛnʃən/"),
            createdAt = 1000L,
            updatedAt = 1000L,
        )

        val report = generator.generateCards(richNote, "deck-1", templates, nowMillis = 1000L)
        assertEquals(6, report.cards.size)
        assertTrue(report.skippedReasons.isEmpty())

        // Render every generated card type cleanly
        for (card in report.cards) {
            val rendered = renderer.render(card, richNote)
            assertTrue(rendered.front.primaryText.isNotBlank())
            assertTrue(rendered.back.primaryText.isNotBlank())
            if (card.cardType == CardType.CONTEXTUAL_CLOZE) {
                assertTrue(rendered.front.primaryText.contains("[...]"))
            }
            if (card.cardType == CardType.LISTENING_RECOGNITION) {
                assertTrue(rendered.front.requiresAudioFront)
            }
        }

        // Sparse note with ambiguous cloze, no synonyms, and identical meaning skips unsafe cards
        val sparseNote = LearningNote(
            id = "n2",
            lemma = "bank",
            normalizedLemma = "bank",
            surfaceForm = "bank",
            sourceLanguage = "en",
            targetLanguage = "en",
            contextualMeaning = "bank",
            sourceSentence = "The bank near the river bank opened.",
            createdAt = 1000L,
            updatedAt = 1000L,
        )
        val sparseReport = generator.generateCards(sparseNote, "deck-1", templates, nowMillis = 1000L)
        val types = sparseReport.cards.map { it.cardType }.toSet()
        assertTrue(CardType.WORD_RECOGNITION in types)
        assertFalse(CardType.REVERSE_TRANSLATION in types)
        assertFalse(CardType.CONTEXTUAL_CLOZE in types)
        assertFalse(CardType.SYNONYM_RECOGNITION in types)
        assertNotNull(sparseReport.ambiguousCloze)
    }
}
