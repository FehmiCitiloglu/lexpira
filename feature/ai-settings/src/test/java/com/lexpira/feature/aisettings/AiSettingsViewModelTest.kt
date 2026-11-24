package com.lexpira.feature.aisettings

import com.lexpira.core.ai.api.AIInferenceRequest
import com.lexpira.core.ai.api.AIInferenceResponse
import com.lexpira.core.ai.api.AIModel
import com.lexpira.core.ai.api.AIModelDiscovery
import com.lexpira.core.ai.api.AIProvider
import com.lexpira.core.ai.api.AIProviderHealth
import com.lexpira.core.ai.api.CapabilityClaim
import com.lexpira.core.ai.api.CustomAiProviderFactory
import com.lexpira.core.ai.api.ModelRefreshResult
import com.lexpira.core.ai.api.ProviderState
import com.lexpira.core.ai.api.TermsStatus
import com.lexpira.core.ai.domain.AiResponseCache
import com.lexpira.core.ai.domain.AiUsageRecorder
import com.lexpira.core.ai.domain.DefaultAIProviderRegistry
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.common.preferences.AiAuthScheme
import com.lexpira.core.common.preferences.AiPreferences
import com.lexpira.core.common.preferences.AiProviderPresets
import com.lexpira.core.common.preferences.AiProviderProfile
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.common.preferences.UserPreferences
import com.lexpira.core.database.dao.AiMetadataDao
import com.lexpira.core.database.entity.AiCacheEntity
import com.lexpira.core.database.entity.AiUsageEntity
import com.lexpira.core.security.CredentialStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Optional

@OptIn(ExperimentalCoroutinesApi::class)
class AiSettingsViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    private class FakeCredentials : CredentialStore {
        val keys = mutableMapOf<String, String>()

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

    private class FakePreferencesSource(
        initial: AiPreferences = AiPreferences(providerId = "evren"),
    ) : UserPreferenceSource {
        private val flow = MutableStateFlow(UserPreferences(ai = initial))
        override val preferences: Flow<UserPreferences> = flow

        val currentAi: AiPreferences get() = flow.value.ai

        override suspend fun updateAi(transform: (AiPreferences) -> AiPreferences) {
            flow.value = flow.value.copy(ai = transform(flow.value.ai))
        }
    }

    private class FakeDao : AiMetadataDao {
        override suspend fun recordUsage(usage: AiUsageEntity) = Unit
        override fun observeRequestCount(): Flow<Int> = MutableStateFlow(0)
        override suspend fun requestCount(): Int = 0
        override suspend fun totalTokens(): Int = 0
        override suspend fun recentUsage(limit: Int): List<AiUsageEntity> = emptyList()
        override suspend fun cachedResponse(requestHash: String, documentId: String?): AiCacheEntity? = null
        override suspend fun cacheResponse(response: AiCacheEntity) = Unit
        override suspend fun clearCacheForDocument(documentId: String) = Unit
        override suspend fun clearCache() = Unit
        override suspend fun clearUsage() = Unit
        override suspend fun cacheEntryCount(): Int = 0
    }

    private class FakeProvider(
        override val providerId: String,
        override val displayName: String,
    ) : AIProvider {
        override val modelDiscovery: AIModelDiscovery = object : AIModelDiscovery {
            private var snapshot: ModelRefreshResult? = null
            override fun cached(): ModelRefreshResult? = snapshot
            override suspend fun refresh(): AppResult<ModelRefreshResult> {
                val res = ModelRefreshResult(listOf(AIModel(id = "default-model", providerId = providerId)), 1L)
                snapshot = res
                return AppResult.Ok(res)
            }
        }

        override suspend fun capabilities(): List<CapabilityClaim> = emptyList()
        override suspend fun health(): AIProviderHealth = AIProviderHealth(providerId, ProviderState.READY, 1L)
        override suspend fun termsStatus(): AppResult<TermsStatus> =
            AppResult.Ok(TermsStatus(requiresAcceptance = false, accepted = true, version = "1"))
        override suspend fun termsText(): AppResult<String> = AppResult.Ok("Terms")
        override suspend fun acceptTerms(): AppResult<TermsStatus> =
            AppResult.Ok(TermsStatus(requiresAcceptance = false, accepted = true, version = "1"))
        override suspend fun complete(request: AIInferenceRequest): AppResult<AIInferenceResponse> =
            AppResult.Ok(
                AIInferenceResponse(
                    text = "OK",
                    providerId = providerId,
                    modelId = request.modelId ?: "default-model",
                    usage = null,
                    finishReason = "stop",
                    latencyMillis = 10L,
                ),
            )
    }

    private fun buildVm(
        prefs: FakePreferencesSource = FakePreferencesSource(),
        credentials: FakeCredentials = FakeCredentials(),
    ): Triple<AiSettingsViewModel, FakePreferencesSource, FakeCredentials> {
        val evren = FakeProvider("evren", "EVREN")
        val factory = object : CustomAiProviderFactory {
            override fun create(profile: AiProviderProfile): AIProvider =
                FakeProvider(profile.id, profile.displayName)
        }
        val registry = DefaultAIProviderRegistry(
            boundProviders = setOf(evren),
            preferencesStore = prefs,
            customProviderFactory = Optional.of(factory),
        )
        val dao = FakeDao()
        val time = object : TimeProvider {
            override fun nowMillis(): Long = 1_000L
        }
        val vm = AiSettingsViewModel(
            registry = registry,
            credentialStore = credentials,
            preferencesStore = prefs,
            cache = AiResponseCache(dao, time),
            usageRecorder = AiUsageRecorder(dao, time),
        )
        return Triple(vm, prefs, credentials)
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `adding OpenAI preset stores key in Keystore, creates profile, and selects gpt-4o-mini`() = runTest(testDispatcher) {
        val (vm, prefs, creds) = buildVm()
        advanceUntilIdle()

        val openaiPreset = AiProviderPresets.findTemplate("openai")!!
        vm.openPresetEditor(openaiPreset)
        vm.updateEditorDraft { it.copy(apiKeyInput = "sk-proj-secret123") }
        vm.submitProviderEditor()
        advanceUntilIdle()

        val state = vm.uiState.value
        assertNull(state.editorState)
        assertEquals("openai", state.providerId)
        assertEquals("gpt-4o-mini", state.selectedModelId)
        assertTrue(state.hasApiKey)
        assertFalse(state.isBuiltInEvren)

        // Secret key lives strictly in CredentialStore, not on AiProviderProfile
        assertEquals("sk-proj-secret123", creds.keys["openai"])
        assertEquals(1, prefs.currentAi.customProviders.size)
        assertEquals("https://api.openai.com/v1", prefs.currentAi.customProviders.single().baseUrl)
    }

    @Test
    fun `switching between providers preserves per-provider selected models without cross-leaking`() = runTest(testDispatcher) {
        val (vm, prefs, _) = buildVm()
        advanceUntilIdle()

        // Configure EVREN model
        vm.selectModel("qwen3-vl-30b")
        advanceUntilIdle()
        assertEquals("qwen3-vl-30b", vm.uiState.value.selectedModelId)

        // Add OpenAI with custom model
        vm.openPresetEditor(AiProviderPresets.findTemplate("openai")!!)
        vm.updateEditorDraft { it.copy(apiKeyInput = "sk-proj-abc") }
        vm.submitProviderEditor()
        advanceUntilIdle()
        vm.setManualModelInput("gpt-4o")
        vm.applyManualModelId()
        advanceUntilIdle()
        assertEquals("gpt-4o", vm.uiState.value.selectedModelId)

        // Switch back to EVREN -> must restore qwen3-vl-30b, NOT gpt-4o
        vm.setProvider("evren")
        advanceUntilIdle()
        assertEquals("evren", vm.uiState.value.providerId)
        assertEquals("qwen3-vl-30b", vm.uiState.value.selectedModelId)
        assertEquals("gpt-4o", prefs.currentAi.providerModels["openai"])

        // Switch back to OpenAI -> restores gpt-4o
        vm.setProvider("openai")
        advanceUntilIdle()
        assertEquals("gpt-4o", vm.uiState.value.selectedModelId)
    }

    @Test
    fun `API key prefix detection suggests matching preset and fills editor on apply`() = runTest(testDispatcher) {
        val (vm, _, _) = buildVm()
        advanceUntilIdle()

        vm.setApiKeyInput("sk-ant-api03-abcdef")
        assertEquals("anthropic", vm.uiState.value.suggestedPresetForKey?.id)

        vm.openCustomProviderEditor()
        vm.updateEditorDraft { it.copy(apiKeyInput = "sk-or-v1-123456") }
        assertEquals("openrouter", vm.uiState.value.editorState?.keyMatchedPreset?.id)

        vm.applyDetectedPresetInEditor()
        val editor = vm.uiState.value.editorState!!
        assertEquals("OpenRouter", editor.displayName)
        assertEquals("https://openrouter.ai/api/v1", editor.baseUrl)
    }

    @Test
    fun `cleartext non-loopback HTTP endpoint fails validation while localhost Ollama succeeds without key`() = runTest(testDispatcher) {
        val (vm, prefs, creds) = buildVm()
        advanceUntilIdle()

        vm.openCustomProviderEditor()
        vm.updateEditorDraft {
            it.copy(
                displayName = "Remote HTTP",
                baseUrl = "http://api.example.com/v1",
            )
        }
        vm.submitProviderEditor()
        advanceUntilIdle()

        assertNotNull(vm.uiState.value.editorState)
        assertNotNull(vm.uiState.value.editorState?.validationError)
        assertTrue(prefs.currentAi.customProviders.isEmpty())

        // Ollama preset on 127.0.0.1 succeeds without API key
        vm.openPresetEditor(AiProviderPresets.findTemplate("ollama")!!)
        vm.submitProviderEditor()
        advanceUntilIdle()

        assertNull(vm.uiState.value.editorState)
        val saved = prefs.currentAi.customProviders.single()
        assertEquals("ollama", saved.id)
        assertEquals(AiAuthScheme.NONE, saved.authScheme)
        assertFalse(saved.requiresApiKey)
        assertFalse(creds.hasApiKey("ollama"))
    }

    @Test
    fun `deleting active custom provider removes Keystore key and falls back to EVREN`() = runTest(testDispatcher) {
        val (vm, prefs, creds) = buildVm()
        advanceUntilIdle()

        vm.openPresetEditor(AiProviderPresets.findTemplate("groq")!!)
        vm.updateEditorDraft { it.copy(apiKeyInput = "gsk_123456") }
        vm.submitProviderEditor()
        advanceUntilIdle()

        assertEquals("groq", prefs.currentAi.providerId)
        assertTrue(creds.hasApiKey("groq"))

        vm.deleteCustomProvider("groq")
        advanceUntilIdle()

        assertEquals("evren", prefs.currentAi.providerId)
        assertTrue(prefs.currentAi.customProviders.isEmpty())
        assertFalse(creds.hasApiKey("groq"))
    }

    @Test
    fun `preset activation keeps cloud and privacy flags intact by default and only enables cloud when explicitly checked`() = runTest(testDispatcher) {
        val (vmDefault, prefsDefault, _) = buildVm(
            FakePreferencesSource(
                AiPreferences(
                    providerId = "evren",
                    cloudProcessingEnabled = false,
                    sendSelectedTextOnly = true,
                    rememberConsent = false,
                ),
            ),
        )
        advanceUntilIdle()

        vmDefault.openPresetEditor(AiProviderPresets.findTemplate("openai")!!)
        vmDefault.updateEditorDraft { it.copy(apiKeyInput = "sk-test-openai-key") }
        vmDefault.submitProviderEditor()
        advanceUntilIdle()

        // Default editor state does not silently enable cloud or weaken privacy flags.
        assertEquals("openai", prefsDefault.currentAi.providerId)
        assertFalse(prefsDefault.currentAi.cloudProcessingEnabled)
        assertTrue(prefsDefault.currentAi.sendSelectedTextOnly)
        assertFalse(prefsDefault.currentAi.rememberConsent)

        // When explicitly opted into cloud activation in the editor, only cloudProcessingEnabled flips;
        // sendSelectedTextOnly and rememberConsent remain untouched.
        val (vmOptIn, prefsOptIn, _) = buildVm(
            FakePreferencesSource(
                AiPreferences(
                    providerId = "evren",
                    cloudProcessingEnabled = false,
                    sendSelectedTextOnly = true,
                    rememberConsent = false,
                ),
            ),
        )
        advanceUntilIdle()
        vmOptIn.openPresetEditor(AiProviderPresets.findTemplate("openai")!!)
        vmOptIn.updateEditorDraft {
            it.copy(
                apiKeyInput = "sk-test-openai-key",
                enableCloudAndHoverTranslation = true,
            )
        }
        vmOptIn.submitProviderEditor()
        advanceUntilIdle()

        assertEquals("openai", prefsOptIn.currentAi.providerId)
        assertTrue(prefsOptIn.currentAi.cloudProcessingEnabled)
        assertTrue(prefsOptIn.currentAi.sendSelectedTextOnly)
        assertFalse(prefsOptIn.currentAi.rememberConsent)
    }

    @Test
    fun `saving API key on active provider does not silently mutate cloud or privacy preferences`() = runTest(testDispatcher) {
        val (vm, prefs, creds) = buildVm(
            FakePreferencesSource(
                AiPreferences(
                    providerId = "evren",
                    cloudProcessingEnabled = false,
                    sendSelectedTextOnly = true,
                    rememberConsent = false,
                ),
            ),
        )
        advanceUntilIdle()

        vm.setApiKeyInput("evren-secret-key")
        vm.saveApiKey()
        advanceUntilIdle()

        assertEquals("evren-secret-key", creds.keys["evren"])
        assertFalse(prefs.currentAi.cloudProcessingEnabled)
        assertTrue(prefs.currentAi.sendSelectedTextOnly)
        assertFalse(prefs.currentAi.rememberConsent)
    }

    @Test
    fun `testChatCompletion persists CONFIRMED_BY_TEST and task routes plus fallback policies persist cleanly`() = runTest(testDispatcher) {
        val (vm, prefs, creds) = buildVm()
        creds.keys["evren"] = "evren-key"
        advanceUntilIdle()

        vm.testChatCompletion()
        advanceUntilIdle()

        assertTrue(
            "Successful live test must persist verified capability evidence",
            prefs.currentAi.confirmedCapabilities.keys.any { it.contains("evren") },
        )

        vm.setFallbackPolicy(com.lexpira.core.common.preferences.AiFallbackPolicy.APPROVED_PROVIDERS_ONLY)
        vm.setTaskRoute(
            com.lexpira.core.common.preferences.AiTaskType.DOCUMENT_QA,
            providerId = "evren",
            modelId = "default-model",
        )
        advanceUntilIdle()

        assertEquals(
            com.lexpira.core.common.preferences.AiFallbackPolicy.APPROVED_PROVIDERS_ONLY,
            prefs.currentAi.fallbackPolicy,
        )
        assertEquals(
            "default-model",
            prefs.currentAi.routeFor(com.lexpira.core.common.preferences.AiTaskType.DOCUMENT_QA)?.modelId,
        )
    }
}
