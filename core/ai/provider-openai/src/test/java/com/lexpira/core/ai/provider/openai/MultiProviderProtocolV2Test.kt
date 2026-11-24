package com.lexpira.core.ai.provider.openai

import com.lexpira.core.ai.api.AIInferenceRequest
import com.lexpira.core.ai.api.AIRequestType
import com.lexpira.core.ai.api.AIStreamEvent
import com.lexpira.core.ai.api.AiImageAttachment
import com.lexpira.core.ai.api.EmbeddingRequest
import com.lexpira.core.ai.api.RerankDocument
import com.lexpira.core.ai.api.RerankRequest
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.common.preferences.AiAuthScheme
import com.lexpira.core.common.preferences.AiPreferences
import com.lexpira.core.common.preferences.AiProviderPresets
import com.lexpira.core.common.preferences.AiProviderProfile
import com.lexpira.core.common.preferences.AiProviderProtocol
import com.lexpira.core.common.preferences.EndpointDiagnostic
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.common.preferences.UserPreferences
import com.lexpira.core.security.CredentialStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Phase 8 multi-provider protocol compatibility, streaming, embeddings, vision,
 * credential isolation, redirect blocking, and endpoint diagnostics verification.
 */
class MultiProviderProtocolV2Test {

    private lateinit var server: MockWebServer

    private class FakeCredentials(initialKeys: Map<String, String> = emptyMap()) : CredentialStore {
        private val keys = initialKeys.toMutableMap()
        override suspend fun saveApiKey(providerId: String, apiKey: String): AppResult<Unit> {
            keys[providerId] = apiKey
            return AppResult.Ok(Unit)
        }
        override suspend fun readApiKey(providerId: String): AppResult<String> =
            keys[providerId]?.let { AppResult.Ok(it) } ?: AppResult.Err(AppError.NotFound("missing"))
        override suspend fun hasApiKey(providerId: String): Boolean = providerId in keys
        override suspend fun deleteApiKey(providerId: String): AppResult<Unit> {
            keys.remove(providerId)
            return AppResult.Ok(Unit)
        }
        override suspend fun deleteAll(): AppResult<Unit> {
            keys.clear()
            return AppResult.Ok(Unit)
        }
    }

    private class FakePrefs : UserPreferenceSource {
        override val preferences: Flow<UserPreferences> = MutableStateFlow(UserPreferences())
        override suspend fun updateAi(transform: (AiPreferences) -> AiPreferences) = Unit
    }

    private class FakeTime : TimeProvider {
        private var current = 5_000_000L
        override fun nowMillis(): Long {
            current += 15L
            return current
        }
    }

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun jsonResponse(code: Int, body: String, vararg headers: Pair<String, String>): MockResponse {
        val builder = MockResponse.Builder().code(code).body(body)
        headers.forEach { (k, v) -> builder.addHeader(k, v) }
        return builder.build()
    }

    private fun makeProvider(
        profile: AiProviderProfile,
        credentials: CredentialStore,
    ): OpenAiCompatibleProvider = OpenAiCompatibleProvider(
        profile = profile,
        credentials = credentials,
        preferencesStore = FakePrefs(),
        httpClient = OpenAiCompatibleHttpClient(),
        timeProvider = FakeTime(),
    )

    private fun req(
        providerId: String,
        modelId: String?,
        system: String = "",
        user: String = "Hi",
        type: AIRequestType = AIRequestType.DOCUMENT_QA,
        temperature: Double? = null,
        stream: Boolean = false,
        images: List<AiImageAttachment> = emptyList(),
    ) = AIInferenceRequest(
        requestType = type,
        providerId = providerId,
        modelId = modelId,
        systemPrompt = system,
        userContent = user,
        temperature = temperature,
        stream = stream,
        requestHash = "r-hash",
        contextHash = "c-hash",
        imageAttachments = images,
    )

    @Test
    fun `simultaneous providers maintain strict credential isolation`() = runTest {
        val serverA = server
        val serverB = MockWebServer().also { it.start() }
        try {
            serverA.enqueue(
                jsonResponse(200, """{"model":"gpt-4o","choices":[{"message":{"content":"From A"}}]}"""),
            )
            serverB.enqueue(
                jsonResponse(200, """{"model":"claude-3-5-sonnet","content":[{"type":"text","text":"From B"}]}"""),
            )
            val creds = FakeCredentials(mapOf("prov-a" to "secret-key-A", "prov-b" to "secret-key-B"))
            val provA = makeProvider(
                AiProviderProfile(
                    id = "prov-a",
                    displayName = "Provider A",
                    baseUrl = serverA.url("/v1").toString().trimEnd('/'),
                    protocol = AiProviderProtocol.OPENAI_COMPATIBLE,
                    authScheme = AiAuthScheme.BEARER,
                    requiresApiKey = true,
                    defaultModelId = "gpt-4o",
                ),
                creds,
            )
            val provB = makeProvider(
                AiProviderProfile(
                    id = "prov-b",
                    displayName = "Provider B",
                    baseUrl = serverB.url("/v1").toString().trimEnd('/'),
                    protocol = AiProviderProtocol.ANTHROPIC_MESSAGES,
                    authScheme = AiAuthScheme.X_API_KEY,
                    requiresApiKey = true,
                    defaultModelId = "claude-3-5-sonnet",
                ),
                creds,
            )

            val resA = provA.complete(req("prov-a", "gpt-4o", "", "Hello A"))
            val resB = provB.complete(req("prov-b", "claude-3-5-sonnet", "", "Hello B"))

            assertTrue(resA is AppResult.Ok && resA.value.text == "From A")
            assertTrue(resB is AppResult.Ok && resB.value.text == "From B")

            val reqA = serverA.takeRequest()
            val reqB = serverB.takeRequest()
            assertEquals("Bearer secret-key-A", reqA.headers["Authorization"])
            assertNull(reqA.headers["x-api-key"])
            assertEquals("secret-key-B", reqB.headers["x-api-key"])
            assertNull(reqB.headers["Authorization"])
            val bodyA = reqA.body!!.utf8()
            val bodyB = reqB.body!!.utf8()
            assertFalse("Blank system role must not be sent", bodyA.contains("\"role\":\"system\""))
            assertFalse("Blank system field must not be sent to Anthropic", bodyB.contains("\"system\""))
        } finally {
            serverB.close()
        }
    }

    @Test
    fun `openai responses api, embeddings, rerank, and sse streaming work`() = runTest {
        val creds = FakeCredentials(mapOf("openai-resp" to "sk-test"))
        val profile = AiProviderProfile(
            id = "openai-resp",
            displayName = "OpenAI Responses",
            baseUrl = server.url("/v1").toString().trimEnd('/'),
            protocol = AiProviderProtocol.OPENAI_RESPONSES,
            authScheme = AiAuthScheme.BEARER,
            requiresApiKey = true,
            defaultModelId = "gpt-4.1",
            defaultEmbeddingModelId = "text-embedding-3-small",
            defaultRerankModelId = "bge-reranker-v2-m3",
        )
        val provider = makeProvider(profile, creds)

        // 1. Responses API complete
        server.enqueue(
            jsonResponse(
                200,
                """{"id":"resp_1","model":"gpt-4.1","output":[{"type":"message","content":[{"type":"output_text","text":"Grounded answer [S1]."}]}],"usage":{"input_tokens":12,"output_tokens":6,"total_tokens":18}}""",
            ),
        )
        val resp = provider.complete(req("openai-resp", "gpt-4.1", "Cite [S1]", "Explain?", temperature = 0.2))
        assertTrue(resp is AppResult.Ok)
        assertEquals("Grounded answer [S1].", (resp as AppResult.Ok).value.text)
        val req1 = server.takeRequest()
        assertEquals("/v1/responses", req1.url.encodedPath)
        assertTrue(req1.body!!.utf8().contains("\"temperature\":0.2"))

        // 2. Embeddings
        server.enqueue(
            jsonResponse(
                200,
                """{"model":"text-embedding-3-small","data":[{"index":0,"embedding":[0.6,0.8]},{"index":1,"embedding":[1.0,0.0]}]}""",
            ),
        )
        val embRes = provider.embed(EmbeddingRequest("openai-resp", "text-embedding-3-small", listOf("alpha", "beta")))
        assertTrue(embRes is AppResult.Ok)
        val emb = (embRes as AppResult.Ok).value
        assertEquals(2, emb.dimensions)
        assertEquals(2, emb.vectors.size)
        assertEquals("/v1/embeddings", server.takeRequest().url.encodedPath)

        // 3. OpenAI Responses honestly rejects /rerank, whereas OpenAI-compatible gateway supports /rerank
        val responsesRerank = provider.rerank(
            RerankRequest(
                providerId = "openai-resp",
                modelId = "bge-reranker-v2-m3",
                query = "attention",
                documents = listOf(RerankDocument("d0", "doc0"), RerankDocument("d1", "doc1")),
            ),
        )
        assertTrue(responsesRerank is AppResult.Err && responsesRerank.error is AppError.FeatureUnavailable)

        val compatGateway = makeProvider(
            profile.copy(id = "compat-gw", protocol = AiProviderProtocol.OPENAI_COMPATIBLE),
            FakeCredentials(mapOf("compat-gw" to "sk-test")),
        )
        server.enqueue(
            jsonResponse(
                200,
                """{"model":"bge-reranker-v2-m3","results":[{"index":1,"relevance_score":0.95},{"index":0,"relevance_score":0.12}]}""",
            ),
        )
        val rrRes = compatGateway.rerank(
            RerankRequest(
                providerId = "compat-gw",
                modelId = "bge-reranker-v2-m3",
                query = "attention",
                documents = listOf(RerankDocument("d0", "doc0"), RerankDocument("d1", "doc1")),
            ),
        )
        assertTrue(rrRes is AppResult.Ok)
        assertEquals(1, (rrRes as AppResult.Ok).value.results.first().originalIndex)
        assertEquals("/v1/rerank", server.takeRequest().url.encodedPath)

        // 4. SSE streaming
        val sseBody = """
            data: {"type":"response.output_text.delta","delta":"Hello "}

            data: {"type":"response.output_text.delta","delta":"world!"}

            data: [DONE]
        """.trimIndent() + "\n\n"
        server.enqueue(jsonResponse(200, sseBody, "Content-Type" to "text/event-stream"))
        val events = provider.streamComplete(req("openai-resp", "gpt-4.1", "", "Greet", stream = true)).toList()
        val deltas = events.filterIsInstance<AIStreamEvent.TokenDelta>().joinToString("") { it.text }
        val completed = events.filterIsInstance<AIStreamEvent.Completed>().singleOrNull()
        assertEquals("Hello world!", deltas)
        assertNotNull(completed)
        assertEquals("Hello world!", completed!!.response.text)
    }

    @Test
    fun `google gemini native uses x-goog-api-key header, never url query, supports vision and batchEmbedContents`() = runTest {
        val creds = FakeCredentials(mapOf("gemini" to "AIzaSecretHeaderKey"))
        val profile = AiProviderProfile(
            id = "gemini",
            displayName = "Google Gemini",
            baseUrl = server.url("/v1beta").toString().trimEnd('/'),
            protocol = AiProviderProtocol.GOOGLE_GEMINI_NATIVE,
            authScheme = AiAuthScheme.X_GOOG_API_KEY,
            requiresApiKey = true,
            defaultModelId = "gemini-2.5-flash",
            defaultEmbeddingModelId = "text-embedding-004",
        )
        val provider = makeProvider(profile, creds)

        // 1. Vision + generateContent
        val formulaText = "$" + "$" + "E = mc^2" + "$" + "$"
        server.enqueue(
            jsonResponse(
                200,
                """{"candidates":[{"content":{"parts":[{"text":"$formulaText"}]}}],"usageMetadata":{"promptTokenCount":50,"candidatesTokenCount":12,"totalTokenCount":62}}""",
            ),
        )
        val visRes = provider.analyzeVision(
            req(
                providerId = "gemini",
                modelId = "gemini-2.5-flash",
                system = "Transcribe equation",
                user = "Read this equation",
                type = AIRequestType.VISION_ANALYSIS,
                images = listOf(AiImageAttachment("image/png", byteArrayOf(1, 2, 3, 4))),
            ),
        )
        assertTrue(visRes is AppResult.Ok)
        assertEquals(formulaText, (visRes as AppResult.Ok).value.text)
        val req1 = server.takeRequest()
        assertEquals("AIzaSecretHeaderKey", req1.headers["x-goog-api-key"])
        assertFalse("API key must NEVER appear in Gemini URL query", req1.url.toString().contains("AIzaSecretHeaderKey"))
        assertTrue(req1.body!!.utf8().contains("\"inlineData\""))

        // 2. Gemini SSE streaming
        val sse = "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"Part 1 \"}]}}]}\n\n" +
            "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"Part 2\"}]}}]}\n\n"
        server.enqueue(jsonResponse(200, sse, "Content-Type" to "text/event-stream"))
        val events = provider.streamComplete(req("gemini", "gemini-2.5-flash", "", "Test stream", stream = true)).toList()
        val done = events.filterIsInstance<AIStreamEvent.Completed>().single()
        assertEquals("Part 1 Part 2", done.response.text)
        val streamReq = server.takeRequest()
        assertEquals("AIzaSecretHeaderKey", streamReq.headers["x-goog-api-key"])
        assertTrue(streamReq.url.toString().contains("streamGenerateContent?alt=sse"))

        // 3. Gemini batchEmbedContents
        server.enqueue(
            jsonResponse(200, """{"embeddings":[{"values":[0.1,0.2,0.3]}]}"""),
        )
        val emb = provider.embed(EmbeddingRequest("gemini", "text-embedding-004", listOf("academic paper")))
        assertTrue(emb is AppResult.Ok)
        assertEquals(3, (emb as AppResult.Ok).value.dimensions)
        val embReq = server.takeRequest()
        assertEquals("AIzaSecretHeaderKey", embReq.headers["x-goog-api-key"])
        assertTrue(embReq.url.encodedPath.endsWith(":batchEmbedContents"))
    }

    @Test
    fun `anthropic honestly rejects embeddings and supports sse streaming`() = runTest {
        val creds = FakeCredentials(mapOf("claude" to "sk-ant-test"))
        val profile = AiProviderProfile(
            id = "claude",
            displayName = "Anthropic",
            baseUrl = server.url("/v1").toString().trimEnd('/'),
            protocol = AiProviderProtocol.ANTHROPIC_MESSAGES,
            authScheme = AiAuthScheme.X_API_KEY,
            requiresApiKey = true,
            defaultModelId = "claude-3-5-sonnet",
        )
        val provider = makeProvider(profile, creds)

        val embRes = provider.embed(EmbeddingRequest("claude", "none", listOf("hello")))
        assertTrue("Anthropic must honestly reject embeddings", embRes is AppResult.Err && embRes.error is AppError.FeatureUnavailable)

        val anthropicSse = """
            event: content_block_delta
            data: {"type":"content_block_delta","delta":{"type":"text_delta","text":"Anthropic "}}

            event: content_block_delta
            data: {"type":"content_block_delta","delta":{"type":"text_delta","text":"stream"}}

            event: message_stop
            data: {"type":"message_stop"}
        """.trimIndent() + "\n\n"
        server.enqueue(jsonResponse(200, anthropicSse, "Content-Type" to "text/event-stream"))
        val events = provider.streamComplete(req("claude", "claude-3-5-sonnet", "", "Hi", stream = true)).toList()
        val done = events.filterIsInstance<AIStreamEvent.Completed>().single()
        assertEquals("Anthropic stream", done.response.text)
    }

    @Test
    fun `ollama native supports tags discovery, ndjson streaming, and api embed`() = runTest {
        val creds = FakeCredentials()
        val profile = AiProviderProfile(
            id = "ollama-local",
            displayName = "Ollama Native",
            baseUrl = server.url("/").toString().trimEnd('/'),
            protocol = AiProviderProtocol.OLLAMA_NATIVE,
            authScheme = AiAuthScheme.NONE,
            requiresApiKey = false,
            defaultModelId = "llama3.2",
            defaultEmbeddingModelId = "nomic-embed-text",
        )
        val provider = makeProvider(profile, creds)
        assertTrue(provider.isLocalProvider)

        // 1. /api/tags discovery
        server.enqueue(
            jsonResponse(200, """{"models":[{"name":"llama3.2:latest"},{"name":"nomic-embed-text:latest"}]}"""),
        )
        val disc = provider.modelDiscovery.refresh()
        assertTrue(disc is AppResult.Ok)
        assertTrue((disc as AppResult.Ok).value.descriptors.any { it.modelId == "nomic-embed-text:latest" })
        assertEquals("/api/tags", server.takeRequest().url.encodedPath)

        // 2. /api/chat NDJSON streaming
        val ndjson = """
            {"model":"llama3.2","message":{"role":"assistant","content":"Local "},"done":false}
            {"model":"llama3.2","message":{"role":"assistant","content":"answer"},"done":true}
        """.trimIndent() + "\n"
        server.enqueue(jsonResponse(200, ndjson, "Content-Type" to "application/x-ndjson"))
        val events = provider.streamComplete(req("ollama-local", "llama3.2", "", "Test", stream = true)).toList()
        assertEquals("Local answer", events.filterIsInstance<AIStreamEvent.Completed>().single().response.text)
        assertEquals("/api/chat", server.takeRequest().url.encodedPath)

        // 3. /api/embed
        server.enqueue(
            jsonResponse(200, """{"model":"nomic-embed-text","embeddings":[[0.25,0.75,0.5]]}"""),
        )
        val emb = provider.embed(EmbeddingRequest("ollama-local", "nomic-embed-text", listOf("local passage")))
        assertTrue(emb is AppResult.Ok)
        assertEquals(3, (emb as AppResult.Ok).value.dimensions)
        assertEquals("/api/embed", server.takeRequest().url.encodedPath)
    }

    @Test
    fun `cross-host 302 redirect is blocked without leaking authorization header`() = runTest {
        val evilServer = MockWebServer().also { it.start() }
        try {
            server.enqueue(jsonResponse(302, "", "Location" to evilServer.url("/steal").toString()))
            val creds = FakeCredentials(mapOf("p1" to "top-secret-token"))
            val provider = makeProvider(
                AiProviderProfile(
                    id = "p1",
                    displayName = "Test",
                    baseUrl = server.url("/v1").toString().trimEnd('/'),
                    protocol = AiProviderProtocol.OPENAI_COMPATIBLE,
                    authScheme = AiAuthScheme.BEARER,
                    requiresApiKey = true,
                    defaultModelId = "gpt-4o",
                ),
                creds,
            )
            val result = provider.complete(req("p1", "gpt-4o", "", "Hi"))
            assertTrue("Redirect must fail instead of following cross-host", result is AppResult.Err)
            assertEquals("Evil redirect target must receive 0 requests", 0, evilServer.requestCount)
        } finally {
            evilServer.close()
        }
    }

    @Test
    fun `endpoint diagnostics warn android tablet users on localhost and require opt-in for lan http`() {
        assertEquals(
            EndpointDiagnostic.LOOPBACK_WARNING_ON_ANDROID,
            AiProviderPresets.diagnoseEndpoint("http://localhost:11434", allowPrivateLanHttp = false),
        )
        assertEquals(
            EndpointDiagnostic.PRIVATE_LAN_HTTP_REQUIRES_OPT_IN,
            AiProviderPresets.diagnoseEndpoint("http://192.168.1.42:11434", allowPrivateLanHttp = false),
        )
        assertEquals(
            EndpointDiagnostic.PRIVATE_LAN_HTTP_ALLOWED,
            AiProviderPresets.diagnoseEndpoint("http://192.168.1.42:11434", allowPrivateLanHttp = true),
        )
        assertEquals(
            EndpointDiagnostic.INSECURE_PUBLIC_HTTP_REJECTED,
            AiProviderPresets.diagnoseEndpoint("http://api.example.com/v1", allowPrivateLanHttp = true),
        )
    }
}
