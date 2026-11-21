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

@Serializable
data class AnthropicMessagesRequest(
    val model: String,
    @SerialName("max_tokens")
    val maxTokens: Int,
    val system: String? = null,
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
