package com.lexpira.core.learning.templates

import com.lexpira.core.learning.domain.CardType
import com.lexpira.core.learning.domain.LearningDeck
import com.lexpira.core.learning.domain.LearningNote
import com.lexpira.core.learning.domain.LearningNoteKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiClozePassageTest {

    private val generator = DefaultCardGenerationService()
    private val renderer = DefaultCardTemplateRenderer()
    private val templates = BuiltInCardTemplates.defaults(nowMillis = 1_000L)

    @Test
    fun `multi-cloze passage generates distinct sibling cards per index and honors hints`() {
        val passage =
            "The {{c1::hippocampus}} consolidates {{c2::episodic memory::memory type}}, and lesions in the {{c1::hippocampus}} impair recall."
        val note = LearningNote(
            id = "note-mc-1",
            lemma = "Memory Consolidation",
            normalizedLemma = "memory consolidation",
            surfaceForm = "Memory Consolidation",
            sourceLanguage = "en",
            targetLanguage = "en",
            contextualMeaning = "hippocampus · episodic memory",
            sourceSentence = passage,
            createdAt = 1_000L,
            updatedAt = 1_000L,
            noteKind = LearningNoteKind.PASSAGE_CLOZE,
            promptFront = passage,
            answerBack = "Systems consolidation model",
        )

        val indices = ClozeEngine.distinctMultiClozeIndices(passage)
        assertEquals(listOf(1, 2), indices)

        val report = generator.generateCards(
            note = note,
            deckId = LearningDeck.DEFAULT_DECK_ID,
            enabledTemplates = templates,
            requestedTypes = null,
            existingCardTypes = emptySet(),
            nowMillis = 1_000L,
        )

        assertEquals(2, report.cards.size)
        assertTrue(report.cards.all { it.cardType == CardType.MULTI_CLOZE_PASSAGE })

        val cardC1 = report.cards.first { it.frontConfig.clozeIndex == 1 }
        val cardC2 = report.cards.first { it.frontConfig.clozeIndex == 2 }

        val rendered1 = renderer.render(cardC1, note)
        assertFalse(rendered1.front.primaryText.contains("hippocampus"))
        assertTrue(rendered1.front.primaryText.contains("[...]"))
        assertTrue(rendered1.front.primaryText.contains("episodic memory"))
        assertTrue(rendered1.back.primaryText.contains("hippocampus"))

        val rendered2 = renderer.render(cardC2, note)
        assertTrue(rendered2.front.primaryText.contains("hippocampus"))
        assertFalse(rendered2.front.primaryText.contains("episodic memory"))
        assertTrue(rendered2.front.primaryText.contains("[memory type]"))
        assertTrue(rendered2.back.primaryText.contains("episodic memory"))
    }

    @Test
    fun `concept QA card generates single conceptual recall task without lexical clutter`() {
        val note = LearningNote(
            id = "note-qa-1",
            lemma = "Why does FSRS-6 add w[20]?",
            normalizedLemma = "why does fsrs-6 add w[20]?",
            surfaceForm = "Why does FSRS-6 add w[20]?",
            sourceLanguage = "en",
            targetLanguage = "en",
            contextualMeaning = "Trainable power-law forgetting curve decay exponent per learner.",
            sourceSentence = "FSRS-6 introduces a trainable decay parameter w[20].",
            createdAt = 1_000L,
            updatedAt = 1_000L,
            noteKind = LearningNoteKind.CONCEPT_QA,
            promptFront = "Why does FSRS-6 add w[20]?",
            answerBack = "Trainable power-law forgetting curve decay exponent per learner.",
        )

        val report = generator.generateCards(
            note = note,
            deckId = LearningDeck.DEFAULT_DECK_ID,
            enabledTemplates = templates,
            requestedTypes = null,
            existingCardTypes = emptySet(),
            nowMillis = 1_000L,
        )
        assertEquals(1, report.cards.size)
        assertEquals(CardType.CONCEPT_QA, report.cards.single().cardType)

        val rendered = renderer.render(report.cards.single(), note)
        assertEquals("Why does FSRS-6 add w[20]?", rendered.front.primaryText)
        assertEquals("Trainable power-law forgetting curve decay exponent per learner.", rendered.back.primaryText)
    }

    @Test
    fun `formula recall card preserves LaTeX and formats Unicode symbols offline`() {
        val latex = """\sum_{i=1}^{n} \frac{\alpha_i}{\sqrt{x}} \leq \infty"""
        val pretty = MathFormulaFormatter.format(latex)
        assertTrue(pretty.contains("∑"))
        assertTrue(pretty.contains("α"))
        assertTrue(pretty.contains("√"))
        assertTrue(pretty.contains("≤"))
        assertTrue(pretty.contains("∞"))

        val note = LearningNote(
            id = "note-form-1",
            lemma = "Cauchy-Schwarz Bound",
            normalizedLemma = "cauchy-schwarz bound",
            surfaceForm = "Cauchy-Schwarz Bound",
            sourceLanguage = "en",
            targetLanguage = "en",
            contextualMeaning = "Bounded inner product",
            sourceSentence = "Inequality in Hilbert spaces",
            createdAt = 1_000L,
            updatedAt = 1_000L,
            noteKind = LearningNoteKind.FORMULA,
            promptFront = "State the weighted sum bound",
            answerBack = "Bounded inner product",
            formulaLatex = latex,
        )

        val report = generator.generateCards(
            note = note,
            deckId = LearningDeck.DEFAULT_DECK_ID,
            enabledTemplates = templates,
            requestedTypes = null,
            existingCardTypes = emptySet(),
            nowMillis = 1_000L,
        )
        assertEquals(1, report.cards.size)
        assertEquals(CardType.FORMULA_RECALL, report.cards.single().cardType)

        val rendered = renderer.render(report.cards.single(), note)
        assertEquals("State the weighted sum bound", rendered.front.primaryText)
        assertEquals(latex, rendered.back.formulaLatex)
    }
}
