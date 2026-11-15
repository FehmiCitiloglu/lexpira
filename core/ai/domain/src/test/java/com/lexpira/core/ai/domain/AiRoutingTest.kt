package com.lexpira.core.ai.domain

import com.lexpira.core.ai.api.AICapability
import com.lexpira.core.ai.api.AIModel
import com.lexpira.core.ai.api.AIProvider
import com.lexpira.core.ai.api.CapabilityClaim
import com.lexpira.core.ai.api.CapabilityEvidence
import com.lexpira.core.ai.api.CustomAiProviderFactory
import com.lexpira.core.ai.api.NoAi
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.preferences.AiPreferences
import com.lexpira.core.common.preferences.AiProviderProfile
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Optional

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

    @Test
    fun `registry builds, caches, and activates dynamic custom providers from preferences`() = runTest {
        val openaiProfile = AiProviderProfile(
            id = "openai",
            displayName = "OpenAI",
            baseUrl = "https://api.openai.com/v1",
            defaultModelId = "gpt-4o-mini",
        )
        val groqProfile = AiProviderProfile(
            id = "groq",
            displayName = "Groq",
            baseUrl = "https://api.groq.com/openai/v1",
            defaultModelId = "llama-3.3-70b-versatile",
        )
        val prefs = FakePreferences(
            AiPreferences(
                providerId = "openai",
                customProviders = listOf(openaiProfile),
            ),
        )
        var buildCount = 0
        val factory = object : CustomAiProviderFactory {
            override fun create(profile: AiProviderProfile): AIProvider {
                buildCount++
                return FakeProvider(providerId = profile.id)
            }
        }
        val registry = DefaultAIProviderRegistry(
            boundProviders = setOf(FakeProvider(providerId = "evren")),
            preferencesStore = prefs,
            customProviderFactory = Optional.of(factory),
        )

        val firstResolved = registry.active()
        assertEquals("openai", firstResolved.providerId)
        assertSame(firstResolved, registry.provider("openai"))
        assertEquals(1, buildCount)

        // Adding another profile preserves cached instance for unchanged openaiProfile
        registry.syncProfiles(listOf(openaiProfile, groqProfile))
        assertEquals(listOf("disabled", "evren", "openai", "groq"), registry.providers().map { it.providerId })
        assertSame(firstResolved, registry.provider("openai"))

        // Removing profile evicts it from registry
        registry.syncProfiles(listOf(groqProfile))
        assertNull(registry.provider("openai"))
    }
}
