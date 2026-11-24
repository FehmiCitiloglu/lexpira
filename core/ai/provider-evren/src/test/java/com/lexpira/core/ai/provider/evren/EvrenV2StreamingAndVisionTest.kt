package com.lexpira.core.ai.provider.evren

import com.lexpira.core.ai.api.AIInferenceRequest
import com.lexpira.core.ai.api.AIRequestType
import com.lexpira.core.ai.api.AIStreamEvent
import com.lexpira.core.ai.api.AiImageAttachment
import com.lexpira.core.ai.api.EmbeddingRequest
import com.lexpira.core.ai.api.RerankDocument
import com.lexpira.core.ai.api.RerankRequest
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.preferences.AiPreferences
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Verifies Phase 8 upgrades to EvrenProvider & EvrenHttpClient:
 * - Case-insensitive HTTP/2 Retry-After header parsing
 * - Cross-host redirect blocking
 * - modelId propagation in AIUsageRecord
 * - SSE streaming, Vision imageAttachments, /embeddings, and /rerank
 */
class EvrenV2StreamingAndVisionTest {

    private lateinit var server: MockWebServer

    private class FakeCredentials(private var key: String?) : CredentialStore {
        override suspend fun saveApiKey(providerId: String, apiKey: String): AppResult<Unit> {
            key = apiKey
            return AppResult.Ok(Unit)
        }
        override suspend fun readApiKey(providerId: String): AppResult<String> =
            key?.let { AppResult.Ok(it) } ?: AppResult.Err(AppError.NotFound("no key"))
        override suspend fun hasApiKey(providerId: String): Boolean = key != null
        override suspend fun deleteApiKey(providerId: String): AppResult<Unit> {
            key = null
            return AppResult.Ok(Unit)
        }
        override suspend fun deleteAll(): AppResult<Unit> {
            key = null
            return AppResult.Ok(Unit)
        }
    }

    private class FakePrefs : UserPreferenceSource {
        override val preferences: Flow<UserPreferences> = MutableStateFlow(UserPreferences())
        override suspend fun updateAi(transform: (AiPreferences) -> AiPreferences) = Unit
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

    private fun makeProvider(key: String = "evren-key"): EvrenProvider {
        val http = EvrenHttpClient(baseUrl = server.url("/v1").toString())
        val creds = FakeCredentials(key)
        return EvrenProvider(
            credentialStore = creds,
            preferencesStore = FakePrefs(),
            http = http,
            modelDiscovery = EvrenModelDiscovery(http) { creds.readApiKey("evren") },
        )
    }

    private fun req(
        type: AIRequestType = AIRequestType.DOCUMENT_QA,
        modelId: String = "zai/glm-5.3-fp8",
        system: String = "",
        user: String = "Hi",
        stream: Boolean = false,
        images: List<AiImageAttachment> = emptyList(),
    ) = AIInferenceRequest(
        requestType = type,
        providerId = "evren",
        modelId = modelId,
        systemPrompt = system,
        userContent = user,
        stream = stream,
        requestHash = "req-hash",
        contextHash = "ctx-hash",
        imageAttachments = images,
    )

    @Test
    fun `lowercase http2 retry-after header is parsed accurately on 429`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(429)
                .addHeader("retry-after", "9")
                .body("""{"error":{"message":"Slow down"}}""")
                .build(),
        )
        val res = makeProvider().complete(req(type = AIRequestType.DOCUMENT_QA, modelId = "glm-5", system = "sys", user = "user"))
        assertTrue(res is AppResult.Err)
        val err = (res as AppResult.Err).error as AppError.RateLimited
        assertEquals(9_000L, err.retryAfterMillis)
    }

    @Test
    fun `cross-host redirect is never followed with evren credentials`() = runTest {
        val evil = MockWebServer().also { it.start() }
        try {
            server.enqueue(
                MockResponse.Builder()
                    .code(302)
                    .addHeader("Location", evil.url("/hijack").toString())
                    .build(),
            )
            val res = makeProvider().complete(req(modelId = "glm-5"))
            assertTrue(res is AppResult.Err)
            assertEquals(0, evil.requestCount)
        } finally {
            evil.close()
        }
    }

    @Test
    fun `usage record includes modelId and sse streaming emits token deltas`() = runTest {
        server.enqueue(
            MockResponse.Builder().code(200).body(
                """{"model":"zai/glm-5.3-fp8","choices":[{"message":{"content":"Answer"}}],"usage":{"prompt_tokens":10,"completion_tokens":4,"total_tokens":14}}""",
            ).build(),
        )
        val provider = makeProvider()
        val comp = provider.complete(req(user = "Q"))
        assertTrue(comp is AppResult.Ok)
        assertEquals("zai/glm-5.3-fp8", (comp as AppResult.Ok).value.usage?.modelId)

        val sse = "data: {\"model\":\"zai/glm-5.3-fp8\",\"choices\":[{\"delta\":{\"content\":\"Alpha \"}}]}\n\n" +
            "data: {\"model\":\"zai/glm-5.3-fp8\",\"choices\":[{\"delta\":{\"content\":\"Beta\"}}]}\n\n" +
            "data: [DONE]\n\n"
        server.enqueue(MockResponse.Builder().code(200).addHeader("Content-Type", "text/event-stream").body(sse).build())
        val events = provider.streamComplete(req(user = "Stream?", stream = true)).toList()
        assertEquals("Alpha Beta", events.filterIsInstance<AIStreamEvent.Completed>().single().response.text)
    }

    @Test
    fun `evren supports vision attachments, embeddings, and rerank`() = runTest {
        val provider = makeProvider()

        server.enqueue(
            MockResponse.Builder().code(200).body(
                """{"model":"vision-model","choices":[{"message":{"content":"Chart rises linearly."}}]}""",
            ).build(),
        )
        val vis = provider.analyzeVision(
            req(
                type = AIRequestType.VISION_ANALYSIS,
                modelId = "vision-model",
                system = "Explain chart",
                user = "What does this show?",
                images = listOf(AiImageAttachment("image/png", byteArrayOf(5, 6, 7))),
            ),
        )
        assertTrue(vis is AppResult.Ok)
        assertTrue(server.takeRequest().body!!.utf8().contains("image_url"))

        server.enqueue(
            MockResponse.Builder().code(200).body(
                """{"model":"evren-embed","data":[{"index":0,"embedding":[0.5,0.5]}]}""",
            ).build(),
        )
        val emb = provider.embed(EmbeddingRequest("evren", "evren-embed", listOf("quantum")))
        assertTrue(emb is AppResult.Ok && emb.value.dimensions == 2)

        server.enqueue(
            MockResponse.Builder().code(200).body(
                """{"model":"evren-rerank","results":[{"index":0,"relevance_score":0.88}]}""",
            ).build(),
        )
        val rr = provider.rerank(RerankRequest("evren", "evren-rerank", "query", listOf(RerankDocument("d0", "doc0"))))
        assertTrue(rr is AppResult.Ok && rr.value.results.first().score > 0.8f)
    }

    @Test
    fun `sse stream ignores keep-alive heartbeats and falls back to non-stream when content is empty`() = runTest {
        val provider = makeProvider()

        // First call: SSE returns keep-alive heartbeat + reasoning-only delta + [DONE] (no content)
        val emptySse = ": keep-alive\n\n" +
            "data: {\"model\":\"auto\",\"choices\":[{\"delta\":{\"reasoning_content\":\"thinking...\"}}]}\n\n" +
            "data: [DONE]\n\n"
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .addHeader("Content-Type", "text/event-stream")
                .body(emptySse)
                .build(),
        )
        // Fallback non-stream POST /chat/completions succeeds cleanly
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""{"model":"zai/glm-5.3-fp8","choices":[{"message":{"content":"Chapter 11 introduces network programming [S1]."}}]}""")
                .build(),
        )

        val events = provider.streamComplete(req(modelId = "auto", user = "summarize chapter 11", stream = true)).toList()
        val completed = events.filterIsInstance<AIStreamEvent.Completed>().single()
        assertEquals("Chapter 11 introduces network programming [S1].", completed.response.text)
        assertEquals("zai/glm-5.3-fp8", completed.response.modelId)
    }
}
