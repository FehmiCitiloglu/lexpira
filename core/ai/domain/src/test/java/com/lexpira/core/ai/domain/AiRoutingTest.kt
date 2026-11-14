package com.lexpira.core.ai.domain

import com.lexpira.core.ai.api.AICapability
import com.lexpira.core.ai.api.AIModel
import com.lexpira.core.ai.api.CapabilityClaim
import com.lexpira.core.ai.api.CapabilityEvidence
import com.lexpira.core.ai.api.NoAi
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.preferences.AiPreferences
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiRoutingTest {

    private val confirmedModel = AIModel(
        id = "confirmed",
        providerId = "fake",
        capabilities = listOf(
            CapabilityClaim(AICapability.CONTEXT_EXPLANATION, CapabilityEvidence.CONFIRMED_BY_API),
        ),
    )
    private val inferredModel = AIModel(
        id = "inferred",
        providerId = "fake",
        capabilities = listOf(
            CapabilityClaim(AICapability.CONTEXT_EXPLANATION, CapabilityEvidence.INFERRED_FROM_NAME),
        ),
    )

    private fun routerWith(models: List<AIModel>): DefaultAiRequestRouter {
        val provider = FakeProvider(models = models)
        val registry = DefaultAIProviderRegistry(
            setOf(provider),
            FakePreferences(AiPreferences(providerId = provider.providerId)),
        )
        return DefaultAiRequestRouter(registry)
    }

    @Test
    fun `auto mode prefers confirmed capability evidence`() = runTest {
        val router = routerWith(listOf(inferredModel, confirmedModel))
        val resolved = router.resolve(AICapability.CONTEXT_EXPLANATION, preferredModelId = null)
        assertEquals("confirmed", (resolved as AppResult.Ok).value.id)
    }

    @Test
    fun `unknown model identifiers are honored instead of rejected`() = runTest {
        val router = routerWith(listOf(confirmedModel))
        val resolved = router.resolve(AICapability.CONTEXT_EXPLANATION, preferredModelId = "never-seen-model")
        val model = (resolved as AppResult.Ok).value
        assertEquals("never-seen-model", model.id)
    }

    @Test
    fun `no models available is a typed error`() = runTest {
        val router = routerWith(emptyList())
        val resolved = router.resolve(AICapability.CONTEXT_EXPLANATION, preferredModelId = null)
        assertTrue(resolved is AppResult.Err)
    }

    @Test
    fun `disabled mode routes nowhere`() = runTest {
        val registry = DefaultAIProviderRegistry(
            emptySet(),
            FakePreferences(AiPreferences(providerId = NoAi.PROVIDER_ID)),
        )
        val router = DefaultAiRequestRouter(registry)
        assertTrue(router.resolve(AICapability.TEXT_GENERATION, null) is AppResult.Err)
    }

    @Test
    fun `registry lists no-ai plus bound providers`() {
        val provider = FakeProvider()
        val registry = DefaultAIProviderRegistry(
            setOf(provider),
            FakePreferences(AiPreferences(providerId = "fake")),
        )
        assertEquals(2, registry.providers().size)
        assertEquals(NoAi.PROVIDER_ID, registry.providers().first().providerId)
    }

    @Test
    fun `translation falls back to auto or confirmed chat instead of non-chat ocr model`() = runTest {
        val ocrModel = AIModel(
            id = "dots-ocr",
            providerId = "fake",
            capabilities = listOf(CapabilityClaim(AICapability.OCR, CapabilityEvidence.CONFIRMED_BY_API)),
        )
        val chatModel = AIModel(
            id = "qwen3-vl-30b",
            providerId = "fake",
            capabilities = listOf(
                CapabilityClaim(AICapability.TEXT_GENERATION, CapabilityEvidence.CONFIRMED_BY_API),
                CapabilityClaim(AICapability.CONTEXT_EXPLANATION, CapabilityEvidence.CONFIRMED_BY_API),
            ),
        )
        val autoModel = AIModel(id = "auto", providerId = "fake")
        assertEquals("auto", (routerWith(listOf(ocrModel, chatModel, autoModel)).resolve(AICapability.TEXT_TRANSLATION, null) as AppResult.Ok).value.id)
        assertEquals("qwen3-vl-30b", (routerWith(listOf(ocrModel, chatModel)).resolve(AICapability.TEXT_TRANSLATION, null) as AppResult.Ok).value.id)
    }
}
