package com.lexpira.core.ai.provider.evren

import com.lexpira.core.ai.api.AICapability
import com.lexpira.core.ai.api.AIInferenceRequest
import com.lexpira.core.ai.api.AIRequestType
import com.lexpira.core.ai.api.CapabilityEvidence
import com.lexpira.core.ai.api.ProviderState
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.preferences.AiPreferences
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class EvrenProviderTest {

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

    private fun provider(key: String?): EvrenProvider {
        val http = EvrenHttpClient(baseUrl = server.url("/v1").toString())
        val credentials = FakeCredentials(key)
        return EvrenProvider(
            credentialStore = credentials,
            preferencesStore = FakePrefs(),
            http = http,
            modelDiscovery = EvrenModelDiscovery(http) {
                credentials.readApiKey("evren")
            },
        )
    }

    private fun chatResponse(
        content: String = "Kisa aciklama.",
        model: String = "zai/glm-5.3-fp8",
    ) = MockResponse.Builder().code(200).body(
        """
        {
          "id": "chatcmpl-1",
          "object": "chat.completion",
          "model": "$model",
          "choices": [{"index": 0, "message": {"role": "assistant", "content": "$content"}, "finish_reason": "stop"}],
          "usage": {"prompt_tokens": 12, "completion_tokens": 9, "total_tokens": 21}
        }
        """.trimIndent()
    ).build()

    private fun request(modelId: String? = null) = AIInferenceRequest(
        requestType = AIRequestType.CONTEXTUAL_EXPLANATION,
        providerId = "evren",
        modelId = modelId,
        systemPrompt = "system",
        userContent = "Word: lemma",
        targetLanguage = "tr",
        maxOutputTokens = 256,
        requestHash = "h",
        contextHash = "c",
    )

    @Test
    fun `chat completion is built and parsed with usage and resolved model`() = runTest {
        server.enqueue(chatResponse())
        val provider = provider("evren_llm_test_key")
        val result = provider.complete(request(modelId = "glm-5.3"))
        val response = (result as AppResult.Ok).value

        assertEquals("Kisa aciklama.", response.text)
        assertEquals("zai/glm-5.3-fp8", response.modelId)
        assertEquals(21, response.usage?.totalTokens)
        assertEquals("stop", response.finishReason)

        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        val body = recorded.body?.utf8().orEmpty()
        assertTrue(body.contains("model") && body.contains("glm-5.3"))
        assertTrue(body.contains("Word: lemma"))
    }

    @Test
    fun `model auto is sent when no explicit model is selected`() = runTest {
        server.enqueue(chatResponse())
        provider("key").complete(request(modelId = null))
        val body = server.takeRequest().body?.utf8().orEmpty()
        assertTrue(body.contains("model") && body.contains("auto"))
    }

    @Test
    fun `missing credentials fail without any network call`() = runTest {
        val provider = provider(key = null)
        val result = provider.complete(request())
        assertTrue((result as AppResult.Err).error is AppError.Authentication)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `removed key makes the provider report not configured`() = runTest {
        server.enqueue(
            MockResponse.Builder().code(200)
                .body("{\"object\":\"list\",\"data\":[]}")
                .build()
        )
        val credentials = FakeCredentials("key")
        val http = EvrenHttpClient(baseUrl = server.url("/v1").toString())
        val provider = EvrenProvider(credentials, FakePrefs(), http, EvrenModelDiscovery(http) { credentials.readApiKey("evren") })
        assertEquals(ProviderState.READY, provider.health().state)

        credentials.deleteApiKey("evren")
        val health = provider.health()
        assertEquals(ProviderState.NOT_CONFIGURED, health.state)
    }

    @Test
    fun `terms status maps accepted and version`() = runTest {
        server.enqueue(
            MockResponse.Builder().code(200)
                .body("""{"current_version": 3, "is_material": true, "doc_path": "docs/legal/x.md", "accepted": false}""")
                .build()
        )
        val terms = (provider("key").termsStatus() as AppResult.Ok).value
        assertFalse(terms.accepted)
        assertTrue(terms.requiresAcceptance)
        assertEquals("3", terms.version)
    }

    @Test
    fun `accept terms posts the current version and returns acceptance`() = runTest {
        server.enqueue(
            MockResponse.Builder().code(200)
                .body("""{"current_version": 2, "is_material": true, "accepted": false}""")
                .build()
        )
        server.enqueue(
            MockResponse.Builder().code(200)
                .body("""{"accepted_version": 2, "accepted_at": "2026-09-15T16:21:24Z"}""")
                .build()
        )
        val result = provider("key").acceptTerms()
        val status = (result as AppResult.Ok).value
        assertTrue(status.accepted)
        assertEquals("2", status.version)

        server.takeRequest()
        val acceptBody = server.takeRequest().body?.utf8().orEmpty()
        assertTrue(acceptBody.contains("version") && acceptBody.contains("2"))
    }

    @Test
    fun `model discovery maps modalities and task to confirmed capability claims`() = runTest {
        server.enqueue(
            MockResponse.Builder().code(200).body(
                """
                {"object":"list","data":[
                  {"id":"auto","object":"model","task":"chat","modalities":["text"]},
                  {"id":"gemma-4-31b","object":"model","task":"chat","modalities":["text","image"]},
                  {"id":"weird-unknown-thing","object":"model"}
                ]}
                """.trimIndent()
            ).build()
        )
        val provider = provider("key")
        val result = provider.modelDiscovery.refresh()
        val models = (result as AppResult.Ok).value.models

        val gemma = models.first { it.id == "gemma-4-31b" }
        assertEquals(
            CapabilityEvidence.CONFIRMED_BY_API,
            gemma.evidenceFor(AICapability.VISION),
        )
        assertEquals("Auto (EVREN routing)", models.first { it.id == "auto" }.displayName)
        // Unknown identifiers are representable and reported as unknown.
        assertTrue((result.value.unknownModelIds).contains("weird-unknown-thing"))
    }

    @Test
    fun `malformed responses are invalid-response errors not crashes`() = runTest {
        server.enqueue(MockResponse.Builder().code(200).body("not-json{").build())
        val result = provider("key").complete(request())
        assertTrue((result as AppResult.Err).error is AppError.InvalidResponse)
    }

    @Test
    fun `completion with empty choices is rejected`() = runTest {
        server.enqueue(
            MockResponse.Builder().code(200)
                .body("""{"id":"x","object":"chat.completion","model":"m","choices":[]}""")
                .build()
        )
        val result = provider("key").complete(request())
        assertTrue((result as AppResult.Err).error is AppError.InvalidResponse)
    }

    @Test
    fun `endpoint mismatch is a typed invalid response`() = runTest {
        server.enqueue(
            MockResponse.Builder().code(400)
                .body("""{"error":{"message":"yanlis endpoint","code":"endpoint_mismatch"}}""")
                .build()
        )
        val result = provider("key").complete(request())
        assertTrue((result as AppResult.Err).error is AppError.InvalidResponse)
    }

    @Test
    fun `health reports unauthenticated on 401`() = runTest {
        server.enqueue(
            MockResponse.Builder().code(401)
                .body("""{"error":{"message":"API anahtarı gecersiz","code":"unauthorized"}}""")
                .build()
        )
        val health = provider("bad-key").health()
        assertEquals(ProviderState.UNAUTHENTICATED, health.state)
    }

    @Test
    fun `health reports terms state on 403 terms_not_accepted`() = runTest {
        server.enqueue(
            MockResponse.Builder().code(403)
                .body("""{"error":{"message":"terms","code":"terms_not_accepted"}}""")
                .build()
        )
        val health = provider("key").health()
        assertEquals(ProviderState.NEEDS_TERMS_ACCEPTANCE, health.state)
    }

    @Test
    fun `chat request sends thinking false and omits null temperature`() = runTest {
        server.enqueue(chatResponse())
        provider("key").complete(request(modelId = "gemma-4-31b"))
        val body = server.takeRequest().body?.utf8().orEmpty()
        assertTrue(body.contains("\"thinking\":false"))
        assertFalse(body.contains("\"temperature\":null"))
    }

    @Test
    fun `retired mimo model automatically routes to auto`() = runTest {
        server.enqueue(chatResponse(model = "qwen3-vl-30b"))
        val result = provider("key").complete(request(modelId = "mimo-v2.6-pro"))
        assertTrue(result is AppResult.Ok)
        val body = server.takeRequest().body?.utf8().orEmpty()
        assertTrue(body.contains("\"model\":\"auto\""))
    }

    @Test
    fun `explicit model 404 or reasoning length failure falls back once to auto`() = runTest {
        server.enqueue(
            MockResponse.Builder().code(404)
                .body("""{"error":{"message":"model yok","code":"model_not_found"}}""")
                .build()
        )
        server.enqueue(chatResponse(content = "Yedek aciklama.", model = "qwen3-vl-30b"))
        val result = provider("key").complete(request(modelId = "glm-5.3"))
        val ok = (result as AppResult.Ok).value
        assertEquals("Yedek aciklama.", ok.text)
        assertEquals(2, server.requestCount)
        server.takeRequest()
        assertTrue(server.takeRequest().body?.utf8().orEmpty().contains("\"model\":\"auto\""))
    }

    @Test
    fun `vision_chat claims chat and vision while ocr and guard never claim text generation`() = runTest {
        server.enqueue(
            MockResponse.Builder().code(200).body(
                """
                {"object":"list","data":[
                  {"id":"dots-ocr","object":"model","task":"ocr","modalities":["text","image"]},
                  {"id":"qwen3-guard-4b","object":"model","task":"guard","modalities":["text"]},
                  {"id":"qwen3-vl-30b","object":"model","task":"vision_chat","modalities":["text","image"]}
                ]}
                """.trimIndent()
            ).build()
        )
        val models = (provider("key").modelDiscovery.refresh() as AppResult.Ok).value.models
        val ocr = models.first { it.id == "dots-ocr" }
        val guard = models.first { it.id == "qwen3-guard-4b" }
        val vl = models.first { it.id == "qwen3-vl-30b" }

        assertFalse(ocr.supports(AICapability.TEXT_GENERATION))
        assertFalse(ocr.supports(AICapability.VISION))
        assertEquals(CapabilityEvidence.CONFIRMED_BY_API, ocr.evidenceFor(AICapability.OCR))
        assertFalse(guard.supports(AICapability.TEXT_GENERATION))
        assertEquals(CapabilityEvidence.CONFIRMED_BY_API, vl.evidenceFor(AICapability.CONTEXT_EXPLANATION))
        assertEquals(CapabilityEvidence.CONFIRMED_BY_API, vl.evidenceFor(AICapability.VISION))
    }

    @Test
    fun `think block before completion is stripped and reasoning budget exhaustion reports clear error`() = runTest {
        server.enqueue(chatResponse(content = "<think>ic analiz</think>\nNet aciklama."))
        val ok = (provider("key").complete(request()) as AppResult.Ok).value
        assertEquals("Net aciklama.", ok.text)

        server.enqueue(
            MockResponse.Builder().code(200).body(
                """{"id":"c2","model":"glm-5.3","choices":[{"index":0,"message":{"role":"assistant","content":"","reasoning":"long..."},"finish_reason":"length"}]}"""
            ).build()
        )
        val err = (provider("key").complete(request()) as AppResult.Err).error as AppError.InvalidResponse
        assertTrue(err.message.contains("finish_reason=length"))
    }
}
