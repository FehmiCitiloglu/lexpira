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
}
