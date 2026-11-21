package com.lexpira.core.ai.domain

import kotlinx.coroutines.test.runTest
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HttpWebLexicalLookupClientTest {

    @Test
    fun `sanitizeQuery strips punctuation and rejects long phrases urls and emails`() {
        assertEquals("epistemic", HttpWebLexicalLookupClient.sanitizeQuery("  \"epistemic\"! "))
        assertEquals("quod erat demonstrandum", HttpWebLexicalLookupClient.sanitizeQuery("quod erat demonstrandum"))
        assertNull(HttpWebLexicalLookupClient.sanitizeQuery(""))
        assertNull(HttpWebLexicalLookupClient.sanitizeQuery("one two three four five six"))
        assertNull(HttpWebLexicalLookupClient.sanitizeQuery("a".repeat(81)))
        assertNull(HttpWebLexicalLookupClient.sanitizeQuery("https://example.com/secret"))
        assertNull(HttpWebLexicalLookupClient.sanitizeQuery("user@example.com"))
    }

    @Test
    fun `lookup rejects non-https remote base url without making network calls`() = runTest {
        val client = HttpWebLexicalLookupClient(OkHttpClient(), baseUrlOverride = "http://example.com")
        val results = client.lookup("epistemic", sourceLanguage = "en", targetLanguage = "tr")
        assertTrue(results.isEmpty())
    }

    @Test
    fun `lookup parses Wiktionary FreeDictionary and Wikipedia responses from localhost MockWebServer`() = runTest {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.target
                return when {
                    path.contains("/api/rest_v1/page/definition/") -> MockResponse.Builder()
                        .code(200)
                        .body(
                            """
                            {
                              "en": [
                                {
                                  "partOfSpeech": "Adjective",
                                  "language": "English",
                                  "definitions": [
                                    {"definition": "Relating to <b>knowledge</b> or its validation."}
                                  ]
                                }
                              ]
                            }
                            """.trimIndent(),
                        )
                        .build()
                    path.contains("/api/v2/entries/en/") -> MockResponse.Builder()
                        .code(200)
                        .body(
                            """
                            [
                              {
                                "word": "epistemic",
                                "sourceUrls": ["https://en.wiktionary.org/wiki/epistemic"],
                                "meanings": [
                                  {
                                    "partOfSpeech": "adjective",
                                    "definitions": [
                                      {"definition": "Of or pertaining to knowledge."}
                                    ]
                                  }
                                ]
                              }
                            ]
                            """.trimIndent(),
                        )
                        .build()
                    path.contains("/api/rest_v1/page/summary/") -> MockResponse.Builder()
                        .code(200)
                        .body(
                            """
                            {
                              "title": "Epistemology",
                              "extract": "Epistemology is the branch of philosophy concerned with knowledge.",
                              "content_urls": {
                                "desktop": {"page": "https://en.wikipedia.org/wiki/Epistemology"}
                              }
                            }
                            """.trimIndent(),
                        )
                        .build()
                    else -> MockResponse.Builder().code(404).build()
                }
            }
        }
        server.start()
        try {
            val base = server.url("").toString().trimEnd('/')
            val client = HttpWebLexicalLookupClient(OkHttpClient(), baseUrlOverride = base)
            val results = client.lookup("epistemic", sourceLanguage = "en", targetLanguage = "de")

            assertTrue("Expected at least 2 web lookup sources, got $results", results.size >= 2)
            assertTrue(results.any { it.provider.contains("Wiktionary", ignoreCase = true) && it.snippet.contains("knowledge") })
            assertTrue(results.any { it.provider.contains("Wikipedia", ignoreCase = true) && it.url.contains("wikipedia.org") })
            assertFalse(results.any { it.snippet.contains("<b>") })
        } finally {
            server.close()
        }
    }
}
