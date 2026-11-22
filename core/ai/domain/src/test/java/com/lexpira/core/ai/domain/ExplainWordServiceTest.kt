package com.lexpira.core.ai.domain

import com.lexpira.core.ai.api.AICapability
import com.lexpira.core.ai.api.AIModel
import com.lexpira.core.ai.api.CapabilityClaim
import com.lexpira.core.ai.api.CapabilityEvidence
import com.lexpira.core.ai.api.ModelRefreshResult
import com.lexpira.core.ai.api.NoAi
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.preferences.AiPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExplainWordServiceTest {

    private val request = ContextualExplanationRequest(
        selectedWord = "quantum",
        sourceSentence = "The quantum state collapsed.",
        sourceLanguage = "en",
        targetLanguage = "tr",
        domainHint = "physics",
        providerId = "fake",
        modelId = null,
    )

    private fun service(
        prefs: FakePreferences,
        provider: FakeProvider,
        dao: FakeAiMetadataDao = FakeAiMetadataDao(),
    ): Triple<ExplainWordService, FakeProvider, FakeAiMetadataDao> {
        val registry = DefaultAIProviderRegistry(setOf(provider), prefs)
        val router = DefaultAiRequestRouter(registry)
        val cache = AiResponseCache(dao, FakeTime())
        val usage = AiUsageRecorder(dao, FakeTime())
        return Triple(ExplainWordService(registry, router, cache, usage, prefs, FakeTime()), provider, dao)
    }

    private fun enabledPrefs(rememberConsent: Boolean = false) = FakePreferences(
        AiPreferences(
            providerId = "fake",
            cloudProcessingEnabled = true,
            sendSelectedTextOnly = false,
            rememberConsent = rememberConsent,
        )
    )

    @Test
    fun `no-ai mode never calls a provider`() = runTest {
        val provider = FakeProvider()
        val (service, _, _) = service(
            FakePreferences(AiPreferences(providerId = NoAi.PROVIDER_ID)),
            provider,
        )
        val result = service.explain(request, documentId = "doc", explicitConsent = true)
        assertTrue(result is AppResult.Err)
        assertTrue(provider.requests.isEmpty())
    }

    @Test
    fun `cloud processing disabled blocks remote calls`() = runTest {
        val provider = FakeProvider()
        val (service, _, _) = service(
            FakePreferences(AiPreferences(providerId = "fake", cloudProcessingEnabled = false)),
            provider,
        )
        val result = service.explain(request, documentId = "doc", explicitConsent = true)
        assertTrue((result as AppResult.Err).error is AppError.FeatureUnavailable)
        assertTrue(provider.requests.isEmpty())
    }

    @Test
    fun `explicit consent is required unless remembered`() = runTest {
        val provider = FakeProvider()
        val (service, _, _) = service(enabledPrefs(rememberConsent = false), provider)
        val result = service.explain(request, documentId = "doc", explicitConsent = false)
        assertTrue(result is AppResult.Err)
        assertTrue(provider.requests.isEmpty())

        val (rememberingService, rememberingProvider, _) = service(enabledPrefs(rememberConsent = true), provider)
        val ok = rememberingService.explain(request, documentId = "doc", explicitConsent = false)
        assertTrue(ok is AppResult.Ok)
        assertEquals(1, rememberingProvider.requests.size)
    }

    @Test
    fun `context minimization sends only the word and one sentence`() = runTest {
        val provider = FakeProvider()
        val (service, _, _) = service(enabledPrefs(), provider)
        service.explain(request, documentId = "doc", explicitConsent = true)

        val sent = provider.requests.single().userContent
        assertTrue(sent.contains("quantum"))
        assertTrue(sent.contains("The quantum state collapsed."))
        assertFalse(sent.contains("anything else"))
        // The document id must never be part of the transmitted prompt.
        assertFalse(sent.contains("doc"))
    }

    @Test
    fun `send-selected-text-only drops the sentence context`() = runTest {
        val provider = FakeProvider()
        val prefs = FakePreferences(
            AiPreferences(providerId = "fake", cloudProcessingEnabled = true, sendSelectedTextOnly = true)
        )
        val (service, _, _) = service(prefs, provider)
        val r = request.copy(sourceSentence = "This sentence must not be sent.")
        service.explain(r, documentId = "doc", explicitConsent = true)

        val sent = provider.requests.single().userContent
        assertTrue(sent.contains("quantum"))
        assertFalse(sent.contains("must not be sent"))
    }

    @Test
    fun `second identical request is served from cache without a new call`() = runTest {
        val provider = FakeProvider()
        val (service, _, dao) = service(enabledPrefs(rememberConsent = true), provider)

        val first = service.explain(request, documentId = "doc", explicitConsent = true)
        assertTrue(first is AppResult.Ok)
        assertFalse((first as AppResult.Ok).value.fromCache)

        val second = service.explain(request, documentId = "doc", explicitConsent = true)
        assertTrue(second is AppResult.Ok)
        assertTrue((second as AppResult.Ok).value.fromCache)
        assertEquals(1, provider.requests.size)
        assertEquals(1, dao.cache.size)
    }

    @Test
    fun `empty model output is an error and recorded`() = runTest {
        val provider = FakeProvider(result = {
            AppResult.Ok(
                com.lexpira.core.ai.api.AIInferenceResponse(
                    text = "   ",
                    providerId = "fake",
                    modelId = "fake-chat",
                    usage = null,
                    finishReason = "stop",
                    latencyMillis = 1L,
                )
            )
        })
        val (service, _, dao) = service(enabledPrefs(), provider)
        val result = service.explain(request, documentId = "doc", explicitConsent = true)
        assertTrue((result as AppResult.Err).error is AppError.InvalidResponse)
        assertTrue(dao.usage.single().status.startsWith("ERROR"))
    }

    @Test
    fun `provider failures propagate as typed errors and are recorded`() = runTest {
        val provider = FakeProvider(result = { AppResult.Err(AppError.TermsNotAccepted()) })
        val (service, _, dao) = service(enabledPrefs(), provider)
        val result = service.explain(request, documentId = "doc", explicitConsent = true)
        assertTrue((result as AppResult.Err).error is AppError.TermsNotAccepted)
        assertEquals("ERROR_TERMSNOTACCEPTED", dao.usage.single().status)
    }

    @Test
    fun `usage metadata records token counts without prompt text`() = runTest {
        val provider = FakeProvider()
        val (service, _, dao) = service(enabledPrefs(rememberConsent = true), provider)
        service.explain(request, documentId = "doc", explicitConsent = true)
        val usage = dao.usage.single()
        assertEquals(15, usage.totalTokens)
        assertFalse(dao.usage.toString().contains("quantum"))
    }

    @Test
    fun `explain and summarize honor per-provider model override via effectiveModelIdFor`() = runTest {
        val provider = FakeProvider(
            providerId = "fake",
            models = listOf(
                AIModel(
                    id = "fake-default",
                    providerId = "fake",
                    capabilities = listOf(
                        CapabilityClaim(AICapability.TEXT_GENERATION, CapabilityEvidence.CONFIRMED_BY_API),
                        CapabilityClaim(AICapability.CONTEXT_EXPLANATION, CapabilityEvidence.CONFIRMED_BY_API),
                    ),
                ),
                AIModel(
                    id = "fake-override-model",
                    providerId = "fake",
                    capabilities = listOf(
                        CapabilityClaim(AICapability.TEXT_GENERATION, CapabilityEvidence.CONFIRMED_BY_API),
                        CapabilityClaim(AICapability.CONTEXT_EXPLANATION, CapabilityEvidence.CONFIRMED_BY_API),
                    ),
                ),
            ),
        )
        val prefs = FakePreferences(
            AiPreferences(
                providerId = "fake",
                modelId = null,
                providerModels = mapOf("fake" to "fake-override-model"),
                cloudProcessingEnabled = true,
                rememberConsent = true,
            )
        )
        val (service, _, _) = service(prefs, provider)

        val explainRes = service.explain(request.copy(modelId = null), documentId = "doc", explicitConsent = true)
        assertTrue(explainRes is AppResult.Ok)
        assertEquals("fake-override-model", provider.requests.last().modelId)

        val summaryRes = service.summarize(
            TextSummaryRequest(
                selectedText = "Quantum entanglement exhibits non-local correlations across spatially separated systems.",
                targetLanguage = "tr",
                providerId = "fake",
                modelId = null,
            ),
            documentId = "doc",
            explicitConsent = true,
        )
        assertTrue(summaryRes is AppResult.Ok)
        assertEquals("fake-override-model", provider.requests.last().modelId)
    }
}
