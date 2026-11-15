package com.lexpira.core.ai.provider.openai

import com.lexpira.core.ai.api.AIInferenceRequest
import com.lexpira.core.ai.api.AIRequestType
import com.lexpira.core.ai.api.ProviderState
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.common.preferences.AiAuthScheme
import com.lexpira.core.common.preferences.AiPreferences
import com.lexpira.core.common.preferences.AiProviderPresets
import com.lexpira.core.common.preferences.AiProviderProfile
import com.lexpira.core.common.preferences.AiProviderProtocol
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.common.preferences.UserPreferences
import com.lexpira.core.security.CredentialStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OpenAiCompatibleProviderTest {

    private lateinit var server: MockWebServer

    private class FakeCredentials(initialKeys: Map<String, String> = emptyMap()) : CredentialStore {
        private val keys = initialKeys.toMutableMap()

        override suspend fun saveApiKey(providerId: String, apiKey: String): AppResult<Unit> {
            keys[providerId] = apiKey
            return AppResult.Ok(Unit)
        }

        override suspend fun readApiKey(providerId: String): AppResult<String> =
            keys[providerId]?.let { AppResult.Ok(it) } ?: AppResult.Err(AppError.NotFound("no key"))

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
        private var current = 1_000_000L
        override fun nowMillis(): Long {
            current += 10L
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
        headers.forEach { (name, value) -> builder.addHeader(name, value) }
        return builder.build()
    }

    private fun serverBaseUrl(): String = server.url("/v1").toString().trimEnd('/')

    private fun openAiProfile(
        id: String = "custom-openai",
        defaultModel: String? = "gpt-4o-mini",
        requiresApiKey: Boolean = true,
        authScheme: AiAuthScheme = AiAuthScheme.BEARER,
        protocol: AiProviderProtocol = AiProviderProtocol.OPENAI_COMPATIBLE,
    ) = AiProviderProfile(
        id = id,
        displayName = "Test Provider",
        baseUrl = serverBaseUrl(),
        protocol = protocol,
        authScheme = authScheme,
        defaultModelId = defaultModel,
        requiresApiKey = requiresApiKey,
    )

    private fun sampleRequest(providerId: String = "custom-openai", modelId: String? = null) = AIInferenceRequest(
        requestType = AIRequestType.CONTEXTUAL_EXPLANATION,
        providerId = providerId,
        modelId = modelId,
        systemPrompt = "Explain clearly.",
        userContent = "What does consulting firm mean?",
        maxOutputTokens = 512,
        requestHash = "req-1",
        contextHash = "ctx-1",
    )

    @Test
    fun `OpenAI chat completion sends Bearer auth, parses response, and strips think tags`() = runTest {
        server.enqueue(
            jsonResponse(
                200,
                """
                {
                  "id": "chatcmpl-1",
                  "model": "gpt-4o-mini",
                  "choices": [
                    {
                      "index": 0,
                      "message": {
                        "role": "assistant",
                        "content": "<think>internal chain of thought</think>\nA consulting firm advises businesses."
                      },
                      "finish_reason": "stop"
                    }
                  ],
                  "usage": { "prompt_tokens": 20, "completion_tokens": 10, "total_tokens": 30 }
                }
                """.trimIndent(),
            ),
        )

        val provider = OpenAiCompatibleProvider(
            profile = openAiProfile(),
            credentials = FakeCredentials(mapOf("custom-openai" to "sk-test-secret")),
            preferencesStore = FakePrefs(),
            httpClient = OpenAiCompatibleHttpClient(),
            timeProvider = FakeTime(),
        )

        val result = provider.complete(sampleRequest()) as AppResult.Ok
        assertEquals("A consulting firm advises businesses.", result.value.text)
        assertEquals("gpt-4o-mini", result.value.modelId)
        assertEquals(30, result.value.usage?.totalTokens)

        val recorded = server.takeRequest()
        assertEquals("/v1/chat/completions", recorded.target)
        assertEquals("Bearer sk-test-secret", recorded.headers["Authorization"])
        val sentBody = recorded.body?.utf8().orEmpty()
        assertTrue(sentBody.contains("\"max_tokens\":512"))
        assertTrue(sentBody.contains("\"model\":\"gpt-4o-mini\""))
    }

    @Test
    fun `OpenAI 400 demanding max_completion_tokens automatically retries cleanly`() = runTest {
        server.enqueue(
            jsonResponse(
                400,
                """{"error":{"message":"Unsupported parameter: 'max_tokens' is not supported with this model. Use 'max_completion_tokens' instead."}}""",
            ),
        )
        server.enqueue(
            jsonResponse(
                200,
                """
                {
                  "model": "o3-mini",
                  "choices": [{"message": {"content": "Reasoning reply OK"}, "finish_reason": "stop"}],
                  "usage": {"total_tokens": 42}
                }
                """.trimIndent(),
            ),
        )

        val provider = OpenAiCompatibleProvider(
            profile = openAiProfile(defaultModel = "o3-mini"),
            credentials = FakeCredentials(mapOf("custom-openai" to "sk-test")),
            preferencesStore = FakePrefs(),
            httpClient = OpenAiCompatibleHttpClient(),
            timeProvider = FakeTime(),
        )

        val result = provider.complete(sampleRequest(modelId = "o3-mini")) as AppResult.Ok
        assertEquals("Reasoning reply OK", result.value.text)
        assertEquals(2, server.requestCount)

        val firstReq = server.takeRequest()
        val retryReq = server.takeRequest()
        assertTrue(firstReq.body?.utf8().orEmpty().contains("\"max_tokens\":512"))
        val retryBody = retryReq.body?.utf8().orEmpty()
        assertTrue(retryBody.contains("\"max_completion_tokens\":512"))
        assertFalse(retryBody.contains("\"max_tokens\":"))
    }

    @Test
    fun `Anthropic Messages protocol uses x-api-key, anthropic-version header, and top-level system prompt`() = runTest {
        server.enqueue(
            jsonResponse(
                200,
                """
                {
                  "id": "msg_123",
                  "model": "claude-3-5-sonnet-latest",
                  "content": [{"type": "text", "text": "Claude explanation OK"}],
                  "stop_reason": "end_turn",
                  "usage": {"input_tokens": 18, "output_tokens": 12}
                }
                """.trimIndent(),
            ),
        )

        val provider = OpenAiCompatibleProvider(
            profile = openAiProfile(
                id = "anthropic",
                defaultModel = "claude-3-5-sonnet-latest",
                authScheme = AiAuthScheme.X_API_KEY,
                protocol = AiProviderProtocol.ANTHROPIC_MESSAGES,
            ),
            credentials = FakeCredentials(mapOf("anthropic" to "sk-ant-secret")),
            preferencesStore = FakePrefs(),
            httpClient = OpenAiCompatibleHttpClient(),
            timeProvider = FakeTime(),
        )

        val result = provider.complete(sampleRequest(providerId = "anthropic")) as AppResult.Ok
        assertEquals("Claude explanation OK", result.value.text)
        assertEquals(30, result.value.usage?.totalTokens)

        val recorded = server.takeRequest()
        assertEquals("/v1/messages", recorded.target)
        assertEquals("sk-ant-secret", recorded.headers["x-api-key"])
        assertEquals("2023-06-01", recorded.headers["anthropic-version"])
        assertNull(recorded.headers["Authorization"])
        val sentBody = recorded.body?.utf8().orEmpty()
        assertTrue(sentBody.contains("\"system\":\"Explain clearly.\""))
    }

    @Test
    fun `model discovery filters out non-chat utility models and prioritizes default model`() = runTest {
        server.enqueue(
            jsonResponse(
                200,
                """
                {
                  "data": [
                    {"id": "text-embedding-3-small"},
                    {"id": "whisper-1"},
                    {"id": "tts-1-hd"},
                    {"id": "dall-e-3"},
                    {"id": "omni-moderation-latest"},
                    {"id": "gpt-4.1"},
                    {"id": "gpt-4o-mini"}
                  ]
                }
                """.trimIndent(),
            ),
        )

        val provider = OpenAiCompatibleProvider(
            profile = openAiProfile(defaultModel = "gpt-4o-mini"),
            credentials = FakeCredentials(mapOf("custom-openai" to "sk-test")),
            preferencesStore = FakePrefs(),
            httpClient = OpenAiCompatibleHttpClient(),
            timeProvider = FakeTime(),
        )

        val refreshed = provider.modelDiscovery.refresh() as AppResult.Ok
        val ids = refreshed.value.models.map { it.id }
        assertEquals(listOf("gpt-4o-mini", "gpt-4.1"), ids)
    }

    @Test
    fun `when models endpoint returns 404 health falls back to configured defaultModelId`() = runTest {
        server.enqueue(jsonResponse(404, """{"error":{"message":"Not found"}}"""))

        val provider = OpenAiCompatibleProvider(
            profile = openAiProfile(
                id = "anthropic",
                defaultModel = "claude-3-5-sonnet-latest",
                authScheme = AiAuthScheme.X_API_KEY,
                protocol = AiProviderProtocol.ANTHROPIC_MESSAGES,
            ),
            credentials = FakeCredentials(mapOf("anthropic" to "sk-ant-secret")),
            preferencesStore = FakePrefs(),
            httpClient = OpenAiCompatibleHttpClient(),
            timeProvider = FakeTime(),
        )

        val health = provider.health()
        assertEquals(ProviderState.READY, health.state)
        assertEquals(listOf("claude-3-5-sonnet-latest"), provider.modelDiscovery.cached()?.models?.map { it.id })
    }

    @Test
    fun `HTTP status codes map to typed Authentication, QuotaExceeded, and RateLimited errors`() = runTest {
        server.enqueue(jsonResponse(401, """{"error":{"message":"Invalid API key provided"}}"""))
        server.enqueue(jsonResponse(429, """{"error":{"message":"You exceeded your current quota, insufficient_quota"}}"""))
        server.enqueue(jsonResponse(429, """{"error":{"message":"Rate limit reached"}}""", "Retry-After" to "7"))

        val provider = OpenAiCompatibleProvider(
            profile = openAiProfile(),
            credentials = FakeCredentials(mapOf("custom-openai" to "sk-test")),
            preferencesStore = FakePrefs(),
            httpClient = OpenAiCompatibleHttpClient(),
            timeProvider = FakeTime(),
        )

        val authErr = (provider.complete(sampleRequest()) as AppResult.Err).error
        assertTrue(authErr is AppError.Authentication)

        val quotaErr = (provider.complete(sampleRequest()) as AppResult.Err).error
        assertTrue(quotaErr is AppError.QuotaExceeded)

        val rateErr = (provider.complete(sampleRequest()) as AppResult.Err).error
        assertTrue(rateErr is AppError.RateLimited)
        assertEquals(7_000L, (rateErr as AppError.RateLimited).retryAfterMillis)
    }

    @Test
    fun `missing required key reports NOT_CONFIGURED and rejects completion without network call`() = runTest {
        val provider = OpenAiCompatibleProvider(
            profile = openAiProfile(requiresApiKey = true),
            credentials = FakeCredentials(),
            preferencesStore = FakePrefs(),
            httpClient = OpenAiCompatibleHttpClient(),
            timeProvider = FakeTime(),
        )

        assertEquals(ProviderState.NOT_CONFIGURED, provider.health().state)
        val result = provider.complete(sampleRequest()) as AppResult.Err
        assertTrue(result.error is AppError.Authentication)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `Ollama keyless local mode sends no Authorization header and succeeds`() = runTest {
        server.enqueue(
            jsonResponse(
                200,
                """{"model":"llama3.2","choices":[{"message":{"content":"Local response OK"}}]}""",
            ),
        )

        val provider = OpenAiCompatibleProvider(
            profile = openAiProfile(
                id = "ollama",
                defaultModel = "llama3.2",
                requiresApiKey = false,
                authScheme = AiAuthScheme.NONE,
            ),
            credentials = FakeCredentials(),
            preferencesStore = FakePrefs(),
            httpClient = OpenAiCompatibleHttpClient(),
            timeProvider = FakeTime(),
        )

        val res = provider.complete(sampleRequest(providerId = "ollama")) as AppResult.Ok
        assertEquals("Local response OK", res.value.text)
        val recorded = server.takeRequest()
        assertNull(recorded.headers["Authorization"])
    }

    @Test
    fun `non-loopback cleartext HTTP endpoint is rejected while HTTPS and localhost HTTP are accepted`() = runTest {
        assertNull(AiProviderPresets.validateEndpointUrl("http://api.openai.com/v1"))
        assertNull(AiProviderPresets.validateEndpointUrl("ftp://example.com/v1"))
        assertEquals("https://api.openai.com/v1", AiProviderPresets.validateEndpointUrl("https://api.openai.com/v1/"))
        assertEquals("http://127.0.0.1:11434/v1", AiProviderPresets.validateEndpointUrl("http://127.0.0.1:11434/v1"))
        assertEquals("http://localhost:1234/v1", AiProviderPresets.validateEndpointUrl("http://localhost:1234/v1/"))

        val insecureProfile = AiProviderProfile(
            id = "bad-http",
            displayName = "Insecure",
            baseUrl = "http://example.com/v1",
            requiresApiKey = false,
            authScheme = AiAuthScheme.NONE,
            defaultModelId = "gpt-4o-mini",
        )
        val provider = OpenAiCompatibleProvider(
            profile = insecureProfile,
            credentials = FakeCredentials(),
            preferencesStore = FakePrefs(),
            httpClient = OpenAiCompatibleHttpClient(),
            timeProvider = FakeTime(),
        )
        val res = provider.complete(sampleRequest(providerId = "bad-http")) as AppResult.Err
        assertTrue(res.error is AppError.FeatureUnavailable)
    }
}
