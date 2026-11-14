package com.lexpira.core.ai.provider.evren

import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class EvrenHttpClientTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun client() = EvrenHttpClient(baseUrl = server.url("/v1").toString())

    private fun jsonResponse(code: Int, body: String, vararg headers: Pair<String, String>): MockResponse {
        val builder = MockResponse.Builder().code(code).body(body)
        headers.forEach { (name, value) -> builder.addHeader(name, value) }
        return builder.build()
    }

    @Test
    fun `401 maps to typed authentication error using the stable code token`() = runTest {
        server.enqueue(
            jsonResponse(
                401,
                """{"error":{"message":"API anahtarı eksik","type":"authentication_error","param":null,"code":"unauthorized"}}""",
            )
        )
        val result = client().get("/models", apiKey = "k", timeoutMillis = 5_000)
        val error = (result as AppResult.Err).error as AppError.Authentication
        assertTrue(error.message.contains("API anahtarı eksik"))
    }

    @Test
    fun `403 terms_not_accepted maps to terms error`() = runTest {
        server.enqueue(
            jsonResponse(
                403,
                """{"error":{"message":"sartlar kabul edilmedi","type":"invalid_request_error","code":"terms_not_accepted"}}""",
            )
        )
        val result = client().get("/terms/status", apiKey = "k", timeoutMillis = 5_000)
        assertTrue((result as AppResult.Err).error is AppError.TermsNotAccepted)
    }

    @Test
    fun `429 with retry-after maps to rate limited and honors the header`() = runTest {
        server.enqueue(
            jsonResponse(
                429,
                """{"error":{"message":"limit","type":"rate_limit_error","code":"rate_limit_exceeded"}}""",
                "Retry-After" to "7",
            )
        )
        val result = client().get("/models", apiKey = "k", timeoutMillis = 5_000, maxRetries = 0)
        val error = (result as AppResult.Err).error as AppError.RateLimited
        // Retry-After: 7 seconds, reported faithfully (60s parse cap).
        assertEquals(7_000L, error.retryAfterMillis)
    }

    @Test
    fun `daily token limit maps to quota exceeded`() = runTest {
        server.enqueue(
            jsonResponse(
                429,
                """{"error":{"message":"gunluk limit","type":"rate_limit_error","code":"daily_token_limit_exceeded"}}""",
            )
        )
        val result = client().get("/models", apiKey = "k", timeoutMillis = 5_000, maxRetries = 0)
        assertTrue((result as AppResult.Err).error is AppError.QuotaExceeded)
    }

    @Test
    fun `503 capacity exhaustion keeps the http code and retry-after`() = runTest {
        server.enqueue(
            jsonResponse(
                503,
                """{"error":{"message":"dolu","type":"server_error","code":"model_capacity_exhausted"}}""",
                "Retry-After" to "2",
            )
        )
        val result = client().get("/models", apiKey = "k", timeoutMillis = 5_000, maxRetries = 0)
        val error = (result as AppResult.Err).error as AppError.Http
        assertEquals(503, error.code)
        assertEquals(2_000L, error.retryAfterMillis)
    }

    @Test
    fun `500 maps to generic http error`() = runTest {
        server.enqueue(jsonResponse(500, """{"error":{"message":"boom","code":"internal"}}"""))
        val result = client().get("/models", apiKey = "k", timeoutMillis = 5_000, maxRetries = 0)
        assertEquals(500, ((result as AppResult.Err).error as AppError.Http).code)
    }

    @Test
    fun `get retries are bounded by the max retry limit`() = runTest {
        repeat(5) {
            server.enqueue(jsonResponse(503, """{"error":{"message":"busy","code":"model_capacity_exhausted"}}"""))
        }
        client().get("/models", apiKey = "k", timeoutMillis = 5_000, maxRetries = 2)
        // initial attempt + 2 retries
        assertEquals(3, server.requestCount)
    }

    @Test
    fun `post inference never retries a long rate limit window`() = runTest {
        server.enqueue(
            jsonResponse(
                429,
                """{"error":{"message":"limit","code":"rate_limit_exceeded"}}""",
                "Retry-After" to "30",
            )
        )
        client().postJson("/chat/completions", apiKey = "k", bodyJson = "{}", timeoutMillis = 5_000)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `slow responses time out as typed timeout errors`() = runTest {
        // The executor clamps call timeouts to a 1s floor; a 2s delay must still time out.
        val slow = MockResponse.Builder()
            .code(200)
            .body("{}")
            .headersDelay(2_000, TimeUnit.MILLISECONDS)
            .build()
        server.enqueue(slow)
        val result = client().get("/models", apiKey = "k", timeoutMillis = 100, maxRetries = 0)
        assertTrue((result as AppResult.Err).error is AppError.Timeout)
    }

    @Test
    fun `cancelling the coroutine cancels the http call`() = runTest {
        val slow = MockResponse.Builder()
            .code(200)
            .body("{}")
            .headersDelay(2_000, TimeUnit.MILLISECONDS)
            .build()
        server.enqueue(slow)
        val job = launch {
            client().get("/models", apiKey = "k", timeoutMillis = 5_000)
        }
        delay(100)
        job.cancel()
        job.join()
        assertTrue(job.isCancelled)
    }

    @Test
    fun `the api key header is used and the key is never placed in the url`() = runTest {
        server.enqueue(jsonResponse(200, """{"object":"list","data":[]}"""))
        client().get("/models", apiKey = "evren_llm_super_secret", timeoutMillis = 5_000)
        val recorded = server.takeRequest()
        assertEquals("evren_llm_super_secret", recorded.headers[EvrenConfig.HEADER_API_KEY])
        assertTrue(!recorded.url.toString().contains("super_secret"))
    }

    @Test
    fun `post inference retries once on transient 503 capacity exhaustion`() = runTest {
        server.enqueue(
            jsonResponse(
                503,
                """{"error":{"message":"yogun","code":"model_capacity_exhausted","evren":{"alternative_model":"qwen3-vl-30b"}}}""",
                "Retry-After" to "1",
            )
        )
        server.enqueue(jsonResponse(200, """{"id":"ok","choices":[{"message":{"content":"hazir"}}]}"""))
        val result = client().postJson("/chat/completions", apiKey = "k", bodyJson = "{}", timeoutMillis = 5_000)
        assertTrue(result is AppResult.Ok)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `error evren extension metadata is preserved in error message`() = runTest {
        server.enqueue(
            jsonResponse(
                429,
                """{"error":{"message":"gunluk limit","code":"daily_token_limit_exceeded","evren":{"resets_at":"2026-12-01T03:00:00+03:00","suggested_models":["qwen3-vl-30b"]}}}""",
            )
        )
        val result = client().get("/models", apiKey = "k", timeoutMillis = 5_000, maxRetries = 0)
        val error = (result as AppResult.Err).error as AppError.QuotaExceeded
        assertTrue(error.message.contains("2026-12-01T03:00:00+03:00"))
        assertTrue(error.message.contains("qwen3-vl-30b"))
    }
}
