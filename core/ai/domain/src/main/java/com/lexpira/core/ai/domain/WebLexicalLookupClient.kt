package com.lexpira.core.ai.domain

import kotlinx.serialization.Serializable

/**
 * Concise verified snippet fetched over HTTPS from a public lexical or encyclopedic
 * source for a standalone query term (never whole PDFs or document identifiers).
 */
@Serializable
data class WebLookupSource(
    val provider: String,
    val title: String,
    val snippet: String,
    val url: String,
)

/**
 * Privacy-preserving internet lookup client used when AI translation encounters an
 * unfamiliar/technical term or when web-grounded translation is explicitly enabled.
 */
interface WebLexicalLookupClient {
    suspend fun lookup(
        query: String,
        sourceLanguage: String?,
        targetLanguage: String,
    ): List<WebLookupSource>
}

object NoOpWebLexicalLookupClient : WebLexicalLookupClient {
    override suspend fun lookup(
        query: String,
        sourceLanguage: String?,
        targetLanguage: String,
    ): List<WebLookupSource> = emptyList()
}
