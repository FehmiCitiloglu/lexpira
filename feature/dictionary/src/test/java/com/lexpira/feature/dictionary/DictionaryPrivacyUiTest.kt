package com.lexpira.feature.dictionary

import android.graphics.Bitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import com.lexpira.core.ai.api.AICapability
import com.lexpira.core.ai.api.AIInferenceRequest
import com.lexpira.core.ai.api.AIInferenceResponse
import com.lexpira.core.ai.api.AIModel
import com.lexpira.core.ai.api.AIModelDiscovery
import com.lexpira.core.ai.api.AIProvider
import com.lexpira.core.ai.api.AIProviderHealth
import com.lexpira.core.ai.api.CapabilityClaim
import com.lexpira.core.ai.api.CapabilityEvidence
import com.lexpira.core.ai.api.ModelRefreshResult
import com.lexpira.core.ai.api.ProviderState
import com.lexpira.core.ai.api.TermsStatus
import com.lexpira.core.ai.domain.AiResponseCache
import com.lexpira.core.ai.domain.AiUsageRecorder
import com.lexpira.core.ai.domain.ContextualTranslationService
import com.lexpira.core.ai.domain.DefaultAIProviderRegistry
import com.lexpira.core.ai.domain.DefaultAiRequestRouter
import com.lexpira.core.annotation.repository.impl.ResearchIndexer
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.common.preferences.AiPreferences
import com.lexpira.core.common.preferences.AppLanguage
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.common.preferences.UserPreferences
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.dao.AiMetadataDao
import com.lexpira.core.database.entity.AiCacheEntity
import com.lexpira.core.database.entity.AiUsageEntity
import com.lexpira.core.designsystem.LexpiraTheme
import com.lexpira.core.dictionary.domain.DictionaryLookup
import com.lexpira.core.dictionary.domain.DictionaryPack
import com.lexpira.core.dictionary.domain.DictionaryRepository
import com.lexpira.core.dictionary.domain.LexicalEntry
import com.lexpira.core.dictionary.domain.LexicalSense
import com.lexpira.core.dictionary.language.LanguagePreferences
import com.lexpira.core.dictionary.language.LanguageTools
import com.lexpira.core.dictionary.language.OcrPage
import com.lexpira.core.dictionary.morphology.DefaultWordNormalizer
import com.lexpira.core.dictionary.repository.RoomVocabularyCaptureRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1280dp-h800dp")
class DictionaryPrivacyUiTest {

    @get:Rule
    val compose = createComposeRule()

    private lateinit var db: LexpiraDatabase
    private lateinit var dictionaryVm: DictionaryViewModel
    private lateinit var langPrefs: LanguagePreferences

    private class FakePreferences(initial: AiPreferences) : UserPreferenceSource {
        val state = MutableStateFlow(UserPreferences(ai = initial))
        override val preferences: Flow<UserPreferences> = state
        override suspend fun updateAi(transform: (AiPreferences) -> AiPreferences) {
            state.value = state.value.copy(ai = transform(state.value.ai))
        }
    }

    private class FakeDao : AiMetadataDao {
        override suspend fun recordUsage(usage: AiUsageEntity) = Unit
        override fun observeRequestCount(): Flow<Int> = flowOf(0)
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

    private class FakeProvider : AIProvider {
        override val providerId: String = "openai"
        override val displayName: String = "OpenAI"
        private val model = AIModel(
            id = "gpt-test",
            providerId = providerId,
            capabilities = listOf(
                CapabilityClaim(AICapability.TEXT_GENERATION, CapabilityEvidence.CONFIRMED_BY_API),
                CapabilityClaim(AICapability.TEXT_TRANSLATION, CapabilityEvidence.CONFIRMED_BY_API),
            ),
        )
        override val modelDiscovery: AIModelDiscovery = object : AIModelDiscovery {
            override suspend fun refresh() = AppResult.ok(ModelRefreshResult(listOf(model), 0L))
            override fun cached() = ModelRefreshResult(listOf(model), 0L)
        }
        override suspend fun capabilities() = model.capabilities
        override suspend fun health() = AIProviderHealth(providerId, ProviderState.READY, 0L)
        override suspend fun termsStatus() = AppResult.ok(TermsStatus(requiresAcceptance = false, accepted = true))
        override suspend fun termsText() = AppResult.ok("terms")
        override suspend fun acceptTerms() = AppResult.ok(TermsStatus(requiresAcceptance = false, accepted = true))
        override suspend fun complete(request: AIInferenceRequest): AppResult<AIInferenceResponse> =
            AppResult.ok(
                AIInferenceResponse(
                    text = """{"wordMeaning":"banka","sentenceTranslation":"Banka kapandı.","certainty":"LIKELY"}""",
                    providerId = providerId,
                    modelId = model.id,
                    usage = null,
                    finishReason = "stop",
                    latencyMillis = 5L,
                )
            )
    }

    private class ToggleableLanguageTools : LanguageTools {
        var installedModels: Set<String> = setOf("en")
        override suspend fun detect(text: String): String = "en"
        override suspend fun translate(text: String, source: String, target: String): String = "banka"
        override suspend fun models(): Set<String> = installedModels
        override suspend fun download(language: String, wifiOnly: Boolean) { installedModels = installedModels + language }
        override suspend fun remove(language: String) { installedModels = installedModels - language }
        override suspend fun recognize(bitmap: Bitmap, widthPoints: Float, heightPoints: Float, key: String): OcrPage =
            OcrPage("", emptyList())
        override suspend fun cachedOcr(key: String): OcrPage? = null
        override suspend fun clearCache() = Unit
    }

    @Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, LexpiraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        langPrefs = LanguagePreferences(context).apply { mlKitEnabled = false }
        val vocabRepo = RoomVocabularyCaptureRepository(
            db,
            DefaultWordNormalizer(),
            ResearchIndexer(db.researchFtsDao(), db.documentDao()),
        )
        val dictRepo = object : DictionaryRepository {
            override suspend fun installedPacks(): List<DictionaryPack> = emptyList()
            override suspend fun lookup(surfaceForm: String, language: String): AppResult<DictionaryLookup> =
                AppResult.ok(DictionaryLookup(surfaceForm, surfaceForm.lowercase(), listOf(surfaceForm.lowercase()), emptyList(), packMissing = false))
            override suspend fun search(query: String, language: String, limit: Int): AppResult<List<LexicalEntry>> =
                AppResult.ok(emptyList())
            override suspend fun sensesFor(normalizedLemma: String, language: String): List<LexicalSense> = emptyList()
        }
        dictionaryVm = DictionaryViewModel(
            dictionary = dictRepo,
            vocabulary = vocabRepo,
            time = object : TimeProvider { override fun nowMillis(): Long = 1_000L },
            languageTools = ToggleableLanguageTools(),
            languagePreferences = langPrefs,
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun buildTranslationVm(
        prefs: FakePreferences,
        tools: LanguageTools = ToggleableLanguageTools(),
    ): TranslationViewModel {
        val time = object : TimeProvider { override fun nowMillis(): Long = 1_000L }
        val provider = FakeProvider()
        val registry = DefaultAIProviderRegistry(setOf(provider), prefs)
        val router = DefaultAiRequestRouter(registry)
        val dao = FakeDao()
        val service = ContextualTranslationService(
            registry = registry,
            router = router,
            cache = AiResponseCache(dao, time),
            usage = AiUsageRecorder(dao, time),
            preferences = prefs,
            time = time,
        )
        return TranslationViewModel(tools, service, prefs, langPrefs)
    }

    @Test
    fun `consent preview checkbox defaults to unchecked and preserves rememberConsent=false on confirm`() {
        val prefs = FakePreferences(
            AiPreferences(
                providerId = "openai",
                cloudProcessingEnabled = true,
                showDataPreview = true,
                rememberConsent = false,
            )
        )
        val vm = buildTranslationVm(prefs)
        val req = DictionaryRequest("doc-1", 0, "bank", "The bank closed.")

        compose.setContent {
            LexpiraTheme(appLanguage = AppLanguage.ENGLISH) {
                DictionaryLanguageActions(
                    state = DictionaryUiState(request = req, language = "en"),
                    dictionary = dictionaryVm,
                    viewModel = vm,
                )
            }
        }

        compose.onNodeWithText("Translate with AI…").performClick()
        compose.onNodeWithText("Send this text to your AI provider?").assertIsDisplayed()
        compose.onNode(isToggleable()).assertIsOff()

        compose.onNodeWithText("Send and translate").performClick()
        compose.waitForIdle()
        assertFalse(prefs.state.value.ai.rememberConsent)
    }

    @Test
    fun `inline ML Kit activation shows standard Google ML Kit diagnostics disclosure before enabling`() {
        val prefs = FakePreferences(
            AiPreferences(
                providerId = AiPreferences.PROVIDER_DISABLED,
                cloudProcessingEnabled = false,
                translationTargetLanguage = "tr",
            )
        )
        langPrefs.mlKitEnabled = false
        val vm = buildTranslationVm(prefs)
        val req = DictionaryRequest("doc-1", 0, "bank", "The bank closed.")

        compose.setContent {
            LexpiraTheme(appLanguage = AppLanguage.ENGLISH) {
                DictionaryLanguageActions(
                    state = DictionaryUiState(request = req, language = "en"),
                    dictionary = dictionaryVm,
                    viewModel = vm,
                )
            }
        }

        compose.onNodeWithText("Translate with Google · offline").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Enable ML Kit & download Türkçe (Turkish) model").assertIsDisplayed().performClick()

        assertFalse(langPrefs.mlKitEnabled)
        compose.onNodeWithText("Enable Google language tools?").assertIsDisplayed()
        compose.onNodeWithText("Google ML Kit privacy details").assertIsDisplayed()

        compose.onNodeWithText("Keep disabled").performClick()
        assertFalse(langPrefs.mlKitEnabled)

        compose.onNodeWithText("Enable ML Kit & download Türkçe (Turkish) model").performClick()
        compose.onNodeWithText("I agree · enable").performClick()
        compose.waitForIdle()
        assertTrue(langPrefs.mlKitEnabled)
    }
}
