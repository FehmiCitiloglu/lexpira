package com.lexpira.core.document.bibliography

import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RemoteMetadataResolverTest {

    private lateinit var server: MockWebServer
    private lateinit var resolver: RemoteMetadataResolver

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val base = server.url("/").toString().trimEnd('/')
        resolver = RemoteMetadataResolver(
            crossrefBaseUrl = base,
            arxivBaseUrl = base,
            openAlexBaseUrl = base,
            forTesting = true,
        )
    }

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun `refuses network call when explicitConsent is false`() = runBlocking {
        val result = resolver.resolve(
            query = MetadataLookupQuery.Doi("10.1038/nature12373"),
            explicitConsent = false,
        )
        assertTrue(result is AppResult.Err)
        assertTrue((result as AppResult.Err).error is AppError.FeatureUnavailable)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `resolves DOI via Crossref using body-less GET containing only the DOI`() = runBlocking {
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .addHeader("Content-Type", "application/json")
                .body(
                    """
                    {
                      "status": "ok",
                      "message": {
                        "DOI": "10.1145/3292500.3330701",
                        "title": ["Optuna: A Next-generation Hyperparameter Optimization Framework"],
                        "author": [
                          {"given": "Takuya", "family": "Akiba"},
                          {"given": "Shotaro", "family": "Sano"}
                        ],
                        "container-title": ["Proceedings of KDD"],
                        "published-print": {"date-parts": [[2019, 7, 25]]},
                        "volume": "25",
                        "issue": "1",
                        "page": "2623-2631",
                        "abstract": "<jats:p>We present Optuna.</jats:p>"
                      }
                    }
                    """.trimIndent(),
                )
                .build(),
        )

        val res = resolver.resolve(
            query = MetadataLookupQuery.Doi("10.1145/3292500.3330701"),
            explicitConsent = true,
        )
        assertTrue(res is AppResult.Ok)
        val candidate = (res as AppResult.Ok).value
        assertEquals("Optuna: A Next-generation Hyperparameter Optimization Framework", candidate.title)
        assertEquals(2, candidate.authors.size)
        assertEquals(AuthorName("Akiba", "Takuya"), candidate.authors[0])
        assertEquals(2019, candidate.publicationYear)
        assertEquals("Proceedings of KDD", candidate.venue)
        assertEquals("2623-2631", candidate.pages)
        assertEquals("We present Optuna.", candidate.abstractText)
        assertEquals(MetadataSource.CROSSREF, candidate.source)

        // Strict privacy assertion: GET only, zero body, only DOI in path
        val recorded = server.takeRequest()
        assertEquals("GET", recorded.method)
        assertEquals(0L, recorded.bodySize)
        assertTrue(recorded.target.contains("10.1145"))
        assertTrue(recorded.target.contains("3292500.3330701"))
    }

    @Test
    fun `falls back to OpenAlex when Crossref returns 404 and reconstructs inverted abstract`() = runBlocking {
        server.enqueue(MockResponse.Builder().code(404).body("not found").build())
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .addHeader("Content-Type", "application/json")
                .body(
                    """
                    {
                      "title": "Language Models are Few-Shot Learners",
                      "publication_year": 2020,
                      "doi": "https://doi.org/10.48550/arXiv.2005.14165",
                      "authorships": [
                        {"author": {"display_name": "Tom B. Brown"}},
                        {"author": {"display_name": "Benjamin Mann"}}
                      ],
                      "primary_location": {"source": {"display_name": "NeurIPS"}},
                      "biblio": {"volume": "33", "first_page": "1877", "last_page": "1901"},
                      "abstract_inverted_index": {
                        "Scaling": [0],
                        "up": [1],
                        "language": [2],
                        "models": [3],
                        "improves": [4],
                        "performance.": [5]
                      }
                    }
                    """.trimIndent(),
                )
                .build(),
        )

        val res = resolver.resolve(
            query = MetadataLookupQuery.Doi("10.48550/arXiv.2005.14165"),
            explicitConsent = true,
        )
        assertTrue(res is AppResult.Ok)
        val candidate = (res as AppResult.Ok).value
        assertEquals(MetadataSource.OPENALEX, candidate.source)
        assertEquals("Language Models are Few-Shot Learners", candidate.title)
        assertEquals(2020, candidate.publicationYear)
        assertEquals("1877-1901", candidate.pages)
        assertEquals("Scaling up language models improves performance.", candidate.abstractText)

        // Both requests were body-less GETs carrying only the DOI
        assertEquals(2, server.requestCount)
        val req1 = server.takeRequest()
        val req2 = server.takeRequest()
        assertEquals("GET", req1.method)
        assertEquals(0L, req1.bodySize)
        assertEquals("GET", req2.method)
        assertEquals(0L, req2.bodySize)
    }

    @Test
    fun `resolves arXiv Atom XML feed with body-less GET containing only arXiv ID`() = runBlocking {
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .addHeader("Content-Type", "application/atom+xml")
                .body(
                    """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <feed xmlns="http://www.w3.org/2005/Atom" xmlns:arxiv="http://arxiv.org/schemas/atom">
                      <entry>
                        <id>http://arxiv.org/abs/1706.03762v7</id>
                        <published>2017-06-12T17:57:34Z</published>
                        <title>Attention Is All
                          You Need</title>
                        <summary>The dominant sequence transduction models are based on complex recurrent or convolutional neural networks.</summary>
                        <author><name>Ashish Vaswani</name></author>
                        <author><name>Noam Shazeer</name></author>
                        <arxiv:doi>10.48550/arXiv.1706.03762</arxiv:doi>
                        <arxiv:journal_ref>NeurIPS 2017</arxiv:journal_ref>
                      </entry>
                    </feed>
                    """.trimIndent(),
                )
                .build(),
        )

        val res = resolver.resolve(
            query = MetadataLookupQuery.Arxiv("1706.03762"),
            explicitConsent = true,
        )
        assertTrue(res is AppResult.Ok)
        val candidate = (res as AppResult.Ok).value
        assertEquals(MetadataSource.ARXIV, candidate.source)
        assertEquals("Attention Is All You Need", candidate.title)
        assertEquals(2017, candidate.publicationYear)
        assertEquals("1706.03762v7", candidate.arxivId)
        assertEquals("10.48550/arXiv.1706.03762", candidate.doi)
        assertEquals("NeurIPS 2017", candidate.venue)
        assertEquals(2, candidate.authors.size)

        val recorded = server.takeRequest()
        assertEquals("GET", recorded.method)
        assertEquals(0L, recorded.bodySize)
        assertEquals("/api/query?id_list=1706.03762", recorded.target)
    }
}
