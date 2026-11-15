package com.lexpira.core.ai.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExplanationPromptBuilderTest {

    private val request = ContextualExplanationRequest(
        selectedWord = "  lemma  ",
        sourceSentence = " The lemma follows directly. ",
        sourceLanguage = "en",
        targetLanguage = "tr",
        domainHint = "mathematics",
        providerId = "evren",
        modelId = null,
    )

    @Test
    fun `prompt carries only the requested word and sentence`() {
        val prompt = ExplanationPromptBuilder.buildUserPrompt(request)
        assertTrue(prompt.contains("lemma"))
        assertTrue(prompt.contains("The lemma follows directly."))
        assertTrue(prompt.contains("tr"))
        assertTrue(prompt.contains("mathematics"))
    }

    @Test
    fun `system prompt demands uncertainty and forbids fabricated citations`() {
        val system = ExplanationPromptBuilder.SYSTEM_PROMPT
        assertTrue(system.contains("not certain", ignoreCase = true))
        assertTrue(system.contains("Never invent citations", ignoreCase = true))
    }

    @Test
    fun `no-sentence requests degrade gracefully`() {
        val prompt = ExplanationPromptBuilder.buildUserPrompt(request.copy(sourceSentence = null))
        assertFalse(prompt.contains("Sentence:"))
    }

    @Test
    fun `multi-sentence selections switch to passage explanation prompt`() {
        val passageRequest = request.copy(
            selectedWord = "Startups have a similar engine that I call the engine of growth. A consulting firm and a manufacturing plant operate the same way.",
            sourceSentence = null,
        )
        val system = ExplanationPromptBuilder.buildSystemPrompt(passageRequest)
        val user = ExplanationPromptBuilder.buildUserPrompt(passageRequest)
        assertTrue(system.contains("core thesis", ignoreCase = true))
        assertTrue(user.contains("Selected passage:"))
        assertFalse(user.contains("Word or phrase:"))
    }
}
