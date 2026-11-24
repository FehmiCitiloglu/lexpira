package com.lexpira.core.ai.provider.openai

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

@Serializable
data class OpenAiChatMessage(
    val role: String,
    val content: String,
)

@Serializable
data class OpenAiChatRequest(
    val model: String,
    val messages: List<OpenAiChatMessage>,
    @SerialName("max_tokens")
    val maxTokens: Int? = null,
    @SerialName("max_completion_tokens")
    val maxCompletionTokens: Int? = null,
    val temperature: Double? = null,
    val stream: Boolean? = null,
)

@Serializable
data class OpenAiChatResponse(
    val id: String? = null,
    val model: String? = null,
    val choices: List<OpenAiChoice> = emptyList(),
    val usage: OpenAiUsage? = null,
)

@Serializable
data class OpenAiChoice(
    val message: OpenAiResponseMessage? = null,
    @SerialName("finish_reason")
    val finishReason: String? = null,
)

@Serializable
data class OpenAiResponseMessage(
    val role: String? = null,
    val content: JsonElement? = null,
    @SerialName("reasoning_content")
    val reasoningContent: String? = null,
    val reasoning: String? = null,
)

@Serializable
data class OpenAiStreamChunk(
    val id: String? = null,
    val model: String? = null,
    val choices: List<OpenAiStreamChoice> = emptyList(),
    val usage: OpenAiUsage? = null,
)

@Serializable
data class OpenAiStreamChoice(
    val delta: OpenAiStreamDelta? = null,
    @SerialName("finish_reason")
    val finishReason: String? = null,
)

@Serializable
data class OpenAiStreamDelta(
    val role: String? = null,
    val content: String? = null,
)

@Serializable
data class OpenAiUsage(
    @SerialName("prompt_tokens")
    val promptTokens: Int? = null,
    @SerialName("completion_tokens")
    val completionTokens: Int? = null,
    @SerialName("total_tokens")
    val totalTokens: Int? = null,
)

@Serializable
data class OpenAiModelsListResponse(
    val data: List<OpenAiModelEntry> = emptyList(),
)

@Serializable
data class OpenAiModelEntry(
    val id: String,
    @SerialName("owned_by")
    val ownedBy: String? = null,
    val name: String? = null,
    @SerialName("display_name")
    val displayName: String? = null,
    @SerialName("context_length")
    val contextLength: Int? = null,
    @SerialName("max_output_tokens")
    val maxOutputTokens: Int? = null,
    @SerialName("supported_generation_methods")
    val supportedGenerationMethods: List<String> = emptyList(),
)

@Serializable
data class OpenAiErrorEnvelope(
    val error: OpenAiErrorDetail? = null,
    val message: String? = null,
)

@Serializable
data class OpenAiErrorDetail(
    val message: String? = null,
    val type: String? = null,
    val code: String? = null,
)

// ---- OpenAI Responses API (/v1/responses) -----------------------------------

@Serializable
data class OpenAiResponsesApiResponse(
    val id: String? = null,
    val model: String? = null,
    @SerialName("output_text")
    val outputText: String? = null,
    val output: List<OpenAiResponsesOutputItem> = emptyList(),
    val status: String? = null,
    val usage: OpenAiResponsesUsage? = null,
)

@Serializable
data class OpenAiResponsesOutputItem(
    val type: String? = null,
    val content: List<OpenAiResponsesContentBlock> = emptyList(),
)

@Serializable
data class OpenAiResponsesContentBlock(
    val type: String? = null,
    val text: String? = null,
)

@Serializable
data class OpenAiResponsesUsage(
    @SerialName("input_tokens")
    val inputTokens: Int? = null,
    @SerialName("output_tokens")
    val outputTokens: Int? = null,
    @SerialName("total_tokens")
    val totalTokens: Int? = null,
)

// ---- OpenAI Embeddings & Optional Rerank APIs -------------------------------

@Serializable
data class OpenAiEmbeddingRequest(
    val model: String,
    val input: List<String>,
    val dimensions: Int? = null,
)

@Serializable
data class OpenAiEmbeddingResponse(
    val model: String? = null,
    val data: List<OpenAiEmbeddingData> = emptyList(),
    val usage: OpenAiUsage? = null,
)

@Serializable
data class OpenAiEmbeddingData(
    val index: Int = 0,
    val embedding: List<Float> = emptyList(),
)

@Serializable
data class OpenAiRerankRequest(
    val model: String,
    val query: String,
    val documents: List<String>,
    @SerialName("top_n")
    val topN: Int? = null,
)

@Serializable
data class OpenAiRerankResponse(
    val model: String? = null,
    val results: List<OpenAiRerankItem> = emptyList(),
)

@Serializable
data class OpenAiRerankItem(
    val index: Int,
    @SerialName("relevance_score")
    val relevanceScore: Float,
)

// ---- Anthropic Messages API (/v1/messages) ----------------------------------

@Serializable
data class AnthropicMessagesRequest(
    val model: String,
    @SerialName("max_tokens")
    val maxTokens: Int,
    val system: String? = null,
    val temperature: Double? = null,
    val stream: Boolean? = null,
    val messages: List<AnthropicInputMessage>,
)

@Serializable
data class AnthropicInputMessage(
    val role: String,
    val content: String,
)

@Serializable
data class AnthropicMessagesResponse(
    val id: String? = null,
    val model: String? = null,
    val content: List<AnthropicContentBlock> = emptyList(),
    @SerialName("stop_reason")
    val stopReason: String? = null,
    val usage: AnthropicUsage? = null,
)

@Serializable
data class AnthropicContentBlock(
    val type: String? = null,
    val text: String? = null,
)

@Serializable
data class AnthropicUsage(
    @SerialName("input_tokens")
    val inputTokens: Int? = null,
    @SerialName("output_tokens")
    val outputTokens: Int? = null,
)

@Serializable
data class AnthropicErrorEnvelope(
    val error: AnthropicErrorDetail? = null,
)

@Serializable
data class AnthropicErrorDetail(
    val type: String? = null,
    val message: String? = null,
)

// ---- Google Gemini Native API (/v1beta) -------------------------------------

@Serializable
data class GeminiModelsListResponse(
    val models: List<GeminiModelItem> = emptyList(),
)

@Serializable
data class GeminiModelItem(
    val name: String,
    val displayName: String? = null,
    val inputTokenLimit: Int? = null,
    val outputTokenLimit: Int? = null,
    val supportedGenerationMethods: List<String> = emptyList(),
)

@Serializable
data class GeminiGenerateContentResponse(
    val candidates: List<GeminiCandidate> = emptyList(),
    val usageMetadata: GeminiUsageMetadata? = null,
    val modelVersion: String? = null,
)

@Serializable
data class GeminiCandidate(
    val content: GeminiContent? = null,
    val finishReason: String? = null,
)

@Serializable
data class GeminiContent(
    val role: String? = null,
    val parts: List<GeminiPart> = emptyList(),
)

@Serializable
data class GeminiPart(
    val text: String? = null,
)

@Serializable
data class GeminiUsageMetadata(
    val promptTokenCount: Int? = null,
    val candidatesTokenCount: Int? = null,
    val totalTokenCount: Int? = null,
)

@Serializable
data class GeminiEmbedContentResponse(
    val embedding: GeminiEmbeddingValues? = null,
)

@Serializable
data class GeminiBatchEmbedContentsResponse(
    val embeddings: List<GeminiEmbeddingValues> = emptyList(),
)

@Serializable
data class GeminiEmbeddingValues(
    val values: List<Float> = emptyList(),
)

// ---- Ollama Native API (/api/*) ---------------------------------------------

@Serializable
data class OllamaTagsResponse(
    val models: List<OllamaTagModel> = emptyList(),
)

@Serializable
data class OllamaTagModel(
    val name: String,
    val model: String? = null,
)

@Serializable
data class OllamaChatResponse(
    val model: String? = null,
    val message: OllamaChatMessage? = null,
    val done: Boolean = false,
    @SerialName("done_reason")
    val doneReason: String? = null,
    @SerialName("prompt_eval_count")
    val promptEvalCount: Int? = null,
    @SerialName("eval_count")
    val evalCount: Int? = null,
)

@Serializable
data class OllamaChatMessage(
    val role: String? = null,
    val content: String? = null,
)

@Serializable
data class OllamaEmbedResponse(
    val model: String? = null,
    val embeddings: List<List<Float>> = emptyList(),
    val embedding: List<Float>? = null,
)

internal fun extractOpenAiTextContent(element: JsonElement?): String {
    return when (element) {
        null -> ""
        is JsonPrimitive -> element.contentOrNull.orEmpty()
        is JsonArray -> element.mapNotNull { item ->
            when (item) {
                is JsonPrimitive -> item.contentOrNull
                else -> runCatching {
                    val obj = item.jsonObject
                    val type = (obj["type"] as? JsonPrimitive)?.contentOrNull
                    if (type == null || type == "text" || type == "output_text") {
                        (obj["text"] as? JsonPrimitive)?.contentOrNull
                    } else {
                        null
                    }
                }.getOrNull()
            }
        }.joinToString(separator = "\n")
        else -> ""
    }
}
