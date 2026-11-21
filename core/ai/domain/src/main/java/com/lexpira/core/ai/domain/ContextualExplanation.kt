package com.lexpira.core.ai.domain

import com.lexpira.core.ai.api.AIUsageRecord

/**
 * Domain request for the Phase 1 reader feature: "Explain selected word using EVREN".
 * Only the selected word and limited context leave the device — never the whole PDF.
 */
data class ContextualExplanationRequest(
    val selectedWord: String,
    val sourceSentence: String?,
    val sourceLanguage: String?,
    val targetLanguage: String?,
    val domainHint: String?,
    val providerId: String,
    val modelId: String?,
)

data class ContextualExplanation(
    val word: String,
    val explanationText: String,
    val modelId: String,
    val fromCache: Boolean,
    val usage: AIUsageRecord?,
    val responseLanguage: String?,
    val providerId: String = "",
    val providerName: String = "",
)

data class TextSummaryRequest(
    val selectedText: String,
    val targetLanguage: String?,
    val providerId: String,
    val modelId: String?,
)

data class TextSummaryResult(
    val summaryText: String,
    val modelId: String,
    val fromCache: Boolean,
    val usage: AIUsageRecord?,
    val responseLanguage: String?,
    val providerId: String = "",
    val providerName: String = "",
)

object SummaryPromptBuilder {

    val SYSTEM_PROMPT: String = """
You are a concise academic reading assistant. Summarize the provided excerpt clearly and accurately.

Rules:
1. Capture the main thesis, core mechanism, and key findings in the excerpt.
2. Never invent citations, statistics, or claims absent from the excerpt.
3. Keep the summary short (3-5 crisp sentences or bullet lines).
4. Respond only with plain summary text, without HTML or markdown code blocks.
""".trimIndent()

    fun buildUserPrompt(request: TextSummaryRequest): String {
        val explicitTarget = com.lexpira.core.common.i18n.SupportedLanguages.normalizeTag(request.targetLanguage)
        val targetSpec = if (explicitTarget != null) {
            "${com.lexpira.core.common.i18n.SupportedLanguages.promptLanguageSpec(explicitTarget)} (REQUIRED — write the summary in this language)"
        } else {
            "the same language as the excerpt"
        }
        return buildString {
            append("Answer language: ").appendLine(targetSpec)
            appendLine("Excerpt:")
            appendLine(request.selectedText.trim())
        }
    }
}

/**
 * Builds the prompt for a contextual explanation. The model is instructed to:
 * - explain the meaning of the word in the given sentence first,
 * - mention other plausible meanings when useful,
 * - state uncertainty explicitly,
 * - never fabricate citations.
 *
 * Plain textual output is requested on purpose: structured output is treated as
 * unverified for most models, and the response is rendered as plain text only.
 */
object ExplanationPromptBuilder {

    val SYSTEM_PROMPT: String = """
You are a careful language and reading assistant inside an academic PDF reader.
Explain the requested word or phrase to a reader who is studying a text.

Rules:
1. First explain what the word means in the sentence it appears in.
2. If the word has other plausible meanings (general language, other academic fields),
   briefly list them and say why they do or do not fit here.
3. When you are not certain, say so explicitly instead of guessing.
4. Never invent citations, references, page numbers, or sources.
5. Keep the explanation short and concrete (a few sentences).
6. Respond only with the explanation text, without headers, JSON, or markdown code blocks.
""".trimIndent()

    val PASSAGE_SYSTEM_PROMPT: String = """
You are a careful reading and research assistant inside an academic PDF reader.
Explain the selected passage clearly to a reader who is studying this text.

Rules:
1. Explain the core thesis, logic, and contextual meaning of the selected passage.
2. Briefly unpack any specialized terms, metaphors, or key concepts used in the passage.
3. When you are not certain, say so explicitly instead of guessing.
4. Never invent citations, references, page numbers, or sources.
5. Keep the explanation clear, structured in concise plain paragraphs.
6. Respond only with the explanation text, without markdown code fences or raw JSON.
""".trimIndent()

    fun isPassageSelection(selectedText: String): Boolean {
        val trimmed = selectedText.trim()
        if (trimmed.length > 65) return true
        if (trimmed.split(Regex("\\s+")).count { it.isNotEmpty() } > 6) return true
        return Regex("[.!?…]\\s+").containsMatchIn(trimmed)
    }

    fun buildSystemPrompt(request: ContextualExplanationRequest): String =
        if (isPassageSelection(request.selectedWord)) PASSAGE_SYSTEM_PROMPT else SYSTEM_PROMPT

    fun buildUserPrompt(request: ContextualExplanationRequest): String {
        val trimmedSelection = request.selectedWord.trim()
        val explicitTarget = com.lexpira.core.common.i18n.SupportedLanguages.normalizeTag(request.targetLanguage)
        val targetSpec = if (explicitTarget != null) {
            "${com.lexpira.core.common.i18n.SupportedLanguages.promptLanguageSpec(explicitTarget)} (REQUIRED — write the entire explanation in this language)"
        } else {
            request.sourceLanguage
                ?.let { com.lexpira.core.common.i18n.SupportedLanguages.promptLanguageSpec(it) }
                ?: "the same language as the source text"
        }
        val isPassage = isPassageSelection(trimmedSelection)
        return buildString {
            if (isPassage) {
                appendLine("Selected passage:")
                appendLine(trimmedSelection)
            } else {
                append("Word or phrase: ").appendLine(trimmedSelection)
            }
            if (!request.sourceSentence.isNullOrBlank()) {
                val sentence = request.sourceSentence.trim()
                if (!isPassage || sentence != trimmedSelection) {
                    val label = if (isPassage) "Surrounding context:" else "Sentence:"
                    append(label).append(' ').appendLine(sentence)
                }
            }
            if (!request.sourceLanguage.isNullOrBlank()) {
                append("Source language: ").appendLine(request.sourceLanguage)
            }
            append("Answer language: ").appendLine(targetSpec)
            if (!request.domainHint.isNullOrBlank()) {
                append("Domain hint: ").appendLine(request.domainHint.trim())
            }
        }
    }
}