package com.lexpira.core.ai.domain

import androidx.room.Room
import com.lexpira.core.ai.api.AICapability
import com.lexpira.core.ai.api.AIInferenceRequest
import com.lexpira.core.ai.api.AIInferenceResponse
import com.lexpira.core.ai.api.AIModel
import com.lexpira.core.ai.api.AIModelDiscovery
import com.lexpira.core.ai.api.AIProvider
import com.lexpira.core.ai.api.AIProviderHealth
import com.lexpira.core.ai.api.AIProviderRegistry
import com.lexpira.core.ai.api.AIStreamEvent
import com.lexpira.core.ai.api.AiImageAttachment
import com.lexpira.core.ai.api.CapabilityClaim
import com.lexpira.core.ai.api.CapabilityEvidence
import com.lexpira.core.ai.api.ModelRefreshResult
import com.lexpira.core.ai.api.ProviderState
import com.lexpira.core.ai.api.RerankRequest
import com.lexpira.core.ai.api.RerankResponse
import com.lexpira.core.ai.api.RerankingProvider
import com.lexpira.core.ai.api.TaskRoutingRequest
import com.lexpira.core.ai.api.TermsStatus
import com.lexpira.core.ai.api.VisionProvider
import com.lexpira.core.ai.domain.research.SocraticReadingMode
import com.lexpira.core.ai.domain.research.SocraticReadingService
import com.lexpira.core.ai.domain.research.SocraticStreamEvent
import com.lexpira.core.ai.domain.research.VisionAcademicService
import com.lexpira.core.ai.domain.research.VisionAcademicTask
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.preferences.AiFallbackPolicy
import com.lexpira.core.common.preferences.AiPreferences
import com.lexpira.core.common.preferences.AiTaskRoutePref
import com.lexpira.core.common.preferences.AiTaskType
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.DocumentEntity
import com.lexpira.core.database.entity.DocumentMetadataEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Verifies Phase 8:
 * - TaskBasedAiRouter fallback policies, LOCAL_ONLY isolation, CONFIRMED_BY_TEST priority, and strict no-vision-downgrade
 * - VisionAcademicService consent gate, <=1 MiB cap, verified vision requirement, and LaTeX extraction
 * - SocraticReadingService document_metadata.domainHint injection, streaming, consent gate, and prompt fencing
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TaskRoutingAndVisionSocraticTest {

    private lateinit var db: LexpiraDatabase

    @Before
    fun setUp() {
        val ctx = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(ctx, LexpiraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private class StubProvider(
        override val providerId: String,
        override val displayName: String = providerId,
        override val isLocalProvider: Boolean = false,
        private val models: List<AIModel>,
        private val supportsVision: Boolean = false,
        private val onComplete: (AIInferenceRequest) -> AppResult<AIInferenceResponse> = { req ->
            AppResult.Ok(
                AIInferenceResponse(
                    text = "ok",
                    providerId = providerId,
                    modelId = req.modelId ?: models.first().id,
                    usage = null,
                    finishReason = "stop",
                    latencyMillis = 12L,
                ),
            )
        },
        private val streamChunks: List<String> = listOf("Chunk 1 ", "Chunk 2"),
    ) : AIProvider, VisionProvider {
        var lastRequest: AIInferenceRequest? = null

        override suspend fun capabilities(): List<CapabilityClaim> = models.flatMap { it.capabilities }
        override val modelDiscovery: AIModelDiscovery = object : AIModelDiscovery {
            override fun cached(): ModelRefreshResult = ModelRefreshResult(models, refreshedAtMillis = 1L)
            override suspend fun refresh(): AppResult<ModelRefreshResult> = AppResult.Ok(ModelRefreshResult(models, refreshedAtMillis = 1L))
        }
        override suspend fun health(): AIProviderHealth = AIProviderHealth(providerId, ProviderState.READY, 1L, "ready")
        override suspend fun termsStatus(): AppResult<TermsStatus> = AppResult.Ok(TermsStatus(false, true))
        override suspend fun termsText(): AppResult<String> = AppResult.Ok("")
        override suspend fun acceptTerms(): AppResult<TermsStatus> = AppResult.Ok(TermsStatus(false, true))
        override suspend fun complete(request: AIInferenceRequest): AppResult<AIInferenceResponse> {
            lastRequest = request
            return onComplete(request)
        }
        override fun supportsVisionModel(modelId: String?): Boolean = supportsVision
        override suspend fun analyzeVision(request: AIInferenceRequest): AppResult<AIInferenceResponse> {
            lastRequest = request
            if (!supportsVision) return AppResult.Err(AppError.FeatureUnavailable("no vision"))
            return onComplete(request)
        }
        override fun streamComplete(request: AIInferenceRequest): Flow<AIStreamEvent> = flow {
            lastRequest = request
            val acc = StringBuilder()
            streamChunks.forEach { chunk ->
                acc.append(chunk)
                emit(AIStreamEvent.TokenDelta(chunk))
            }
            emit(
                AIStreamEvent.Completed(
                    AIInferenceResponse(
                        text = acc.toString(),
                        providerId = providerId,
                        modelId = request.modelId ?: models.first().id,
                        usage = null,
                        finishReason = "stop",
                        latencyMillis = 20L,
                        timeToFirstTokenMillis = 5L,
                    ),
                ),
            )
        }
    }

    private fun registryFor(vararg providers: AIProvider): AIProviderRegistry = object : AIProviderRegistry {
        private val map = providers.associateBy { it.providerId }
        override fun providers(): List<AIProvider> = providers.toList()
        override fun provider(id: String): AIProvider? = map[id]
        override suspend fun active(): AIProvider = providers.first()
    }

    private fun textModel(id: String, providerId: String, evidence: CapabilityEvidence = CapabilityEvidence.CONFIRMED_BY_API) =
        AIModel(id, providerId, capabilities = listOf(CapabilityClaim(AICapability.TEXT_GENERATION, evidence)))

    private fun visionModel(id: String, providerId: String) =
        AIModel(
            id,
            providerId,
            capabilities = listOf(
                CapabilityClaim(AICapability.TEXT_GENERATION, CapabilityEvidence.CONFIRMED_BY_TEST),
                CapabilityClaim(AICapability.VISION, CapabilityEvidence.CONFIRMED_BY_TEST),
            ),
        )

    @Test
    fun `router enforces LOCAL_ONLY, APPROVED_PROVIDERS_ONLY, DISABLED fallback, and never downgrades VISION`() = runTest {
        val cloudText = StubProvider("cloud-a", isLocalProvider = false, models = listOf(textModel("gpt-text", "cloud-a")))
        val cloudVision = StubProvider("cloud-v", isLocalProvider = false, models = listOf(visionModel("gpt-vision", "cloud-v")), supportsVision = true)
        val localOllama = StubProvider("ollama", isLocalProvider = true, models = listOf(textModel("llama3", "ollama")))
        val registry = registryFor(cloudText, cloudVision, localOllama)

        // 1. LOCAL_ONLY excludes cloud providers completely
        val localPrefs = FakePreferences(
            AiPreferences(
                providerId = "ollama",
                fallbackPolicy = AiFallbackPolicy.LOCAL_ONLY,
                cloudProcessingEnabled = true,
            ),
        )
        val localRes = TaskBasedAiRouter(registry, localPrefs)
            .resolveCandidates(TaskRoutingRequest(AiTaskType.DOCUMENT_QA, AICapability.TEXT_GENERATION))
        assertTrue(localRes is AppResult.Ok)
        assertTrue((localRes as AppResult.Ok).value.all { it.provider.isLocalProvider })

        // 2. DISABLED fallback yields only primary provider
        val disabledFallbackPrefs = FakePreferences(
            AiPreferences(
                providerId = "cloud-a",
                fallbackPolicy = AiFallbackPolicy.DISABLED,
                approvedFallbackProviderIds = setOf("cloud-v", "ollama"),
                cloudProcessingEnabled = true,
            ),
        )
        val dfRes = TaskBasedAiRouter(registry, disabledFallbackPrefs)
            .resolveCandidates(TaskRoutingRequest(AiTaskType.DOCUMENT_QA, AICapability.TEXT_GENERATION))
        assertTrue(dfRes is AppResult.Ok && dfRes.value.size == 1 && dfRes.value.first().provider.providerId == "cloud-a")

        // 3. APPROVED_PROVIDERS_ONLY never includes unapproved providers
        val approvedPrefs = FakePreferences(
            AiPreferences(
                providerId = "cloud-a",
                fallbackPolicy = AiFallbackPolicy.APPROVED_PROVIDERS_ONLY,
                approvedFallbackProviderIds = setOf("ollama"),
                cloudProcessingEnabled = true,
            ),
        )
        val appRes = TaskBasedAiRouter(registry, approvedPrefs)
            .resolveCandidates(TaskRoutingRequest(AiTaskType.DOCUMENT_QA, AICapability.TEXT_GENERATION))
        assertTrue(appRes is AppResult.Ok)
        val ids = (appRes as AppResult.Ok).value.map { it.provider.providerId }
        assertEquals(listOf("cloud-a", "ollama"), ids)

        // 4. VISION request NEVER downgrades to text-only cloudText!
        val visionOnlyTextPrefs = FakePreferences(
            AiPreferences(
                providerId = "cloud-a",
                fallbackPolicy = AiFallbackPolicy.DISABLED,
                cloudProcessingEnabled = true,
            ),
        )
        val visFail = TaskBasedAiRouter(registry, visionOnlyTextPrefs)
            .resolveCandidates(TaskRoutingRequest(AiTaskType.VISION_ANALYSIS, AICapability.VISION))
        assertTrue("Vision must fail honestly instead of downgrading to text-only", visFail is AppResult.Err && visFail.error is AppError.FeatureUnavailable)

        // 5. Explicit per-task route to cloudVision succeeds for VISION
        val visionRoutedPrefs = FakePreferences(
            AiPreferences(
                providerId = "cloud-a",
                taskRoutes = mapOf(AiTaskType.VISION_ANALYSIS.name to AiTaskRoutePref("cloud-v", "gpt-vision")),
                cloudProcessingEnabled = true,
            ),
        )
        val visOk = TaskBasedAiRouter(registry, visionRoutedPrefs)
            .resolveCandidates(TaskRoutingRequest(AiTaskType.VISION_ANALYSIS, AICapability.VISION))
        assertTrue(visOk is AppResult.Ok && visOk.value.first().provider.providerId == "cloud-v")
    }

    @Test
    fun `vision academic service enforces consent, 1 MiB cap, and extracts latex block`() = runTest {
        val eqBlock = "$" + "$" + "\\nabla \\cdot E = \\frac{\\rho}{\\varepsilon_0}" + "$" + "$"
        val visionProvider = StubProvider(
            providerId = "vision-prov",
            models = listOf(visionModel("v1", "vision-prov")),
            supportsVision = true,
            onComplete = {
                AppResult.Ok(
                    AIInferenceResponse(
                        text = "Equation:\n$eqBlock\nWhere E is electric field.",
                        providerId = "vision-prov",
                        modelId = "v1",
                        usage = null,
                        finishReason = "stop",
                        latencyMillis = 33L,
                    ),
                )
            },
        )
        val registry = registryFor(visionProvider)
        val prefs = FakePreferences(AiPreferences(providerId = "vision-prov", cloudProcessingEnabled = true))
        val router = TaskBasedAiRouter(registry, prefs)
        val service = VisionAcademicService(router, db, prefs, FakeTime())

        val validImg = AiImageAttachment("image/png", ByteArray(512) { 1 })

        // 1. No explicit consent -> blocked
        val noConsent = service.analyzeCrop(VisionAcademicTask.EQUATION_TO_LATEX, validImg, explicitConsent = false)
        assertTrue(noConsent is AppResult.Err && noConsent.error is AppError.FeatureUnavailable)

        // 2. Oversized image (> 1 MiB) -> rejected before hitting provider
        val hugeImg = AiImageAttachment("image/png", ByteArray(AiImageAttachment.MAX_BYTES + 10))
        val tooBig = service.analyzeCrop(VisionAcademicTask.EQUATION_TO_LATEX, hugeImg, explicitConsent = true)
        assertTrue(tooBig is AppResult.Err)

        // 3. Valid consent + <= 1 MiB -> extracts LaTeX cleanly
        val ok = service.analyzeCrop(VisionAcademicTask.EQUATION_TO_LATEX, validImg, explicitConsent = true)
        assertTrue(ok is AppResult.Ok)
        val result = (ok as AppResult.Ok).value
        assertEquals("\\nabla \\cdot E = \\frac{\\rho}{\\varepsilon_0}", result.latexFormula)
    }

    @Test
    fun `socratic reading service injects domainHint, streams deltas, and requires consent for remote`() = runTest {
        db.documentDao().upsert(
            DocumentEntity(
                documentId = "doc-bio",
                title = "CRISPR Review",
                sourceUri = "/tmp/bio.pdf",
                storageMode = "COPIED",
                localFileName = "bio.pdf",
                sizeBytes = 100,
                pageCount = 5,
                mimeType = "application/pdf",
                contentHash = "bio-hash",
                addedAt = 1L,
                lastOpenedAt = 1L,
            ),
        )
        db.documentMetadataDao().upsert(
            DocumentMetadataEntity(
                documentId = "doc-bio",
                domainHint = "Molecular Biology",
                updatedAt = 2L,
            ),
        )

        val remoteProvider = StubProvider(
            providerId = "remote-llm",
            isLocalProvider = false,
            models = listOf(textModel("llm-1", "remote-llm")),
            streamChunks = listOf("Q1: What controls ", "off-target cleavage?"),
        )
        val registry = registryFor(remoteProvider)
        val prefs = FakePreferences(AiPreferences(providerId = "remote-llm", rememberConsent = false, cloudProcessingEnabled = true))
        val service = SocraticReadingService(TaskBasedAiRouter(registry, prefs), db, prefs, FakeTime())

        // Without consent -> Failed
        val blocked = service.streamAnalysis(
            documentId = "doc-bio",
            documentTitle = "CRISPR Review",
            pageIndex = 2,
            passageText = "Cas9 induces double-strand breaks guided by sgRNA.",
            mode = SocraticReadingMode.SOCRATIC_QUESTIONS,
            explicitConsent = false,
        ).toList()
        assertTrue(blocked.single() is SocraticStreamEvent.Failed)

        // With consent -> injects domainHint & streams deltas + completed
        val events = service.streamAnalysis(
            documentId = "doc-bio",
            documentTitle = "CRISPR Review",
            pageIndex = 2,
            passageText = "Cas9 induces double-strand breaks guided by sgRNA.",
            mode = SocraticReadingMode.SOCRATIC_QUESTIONS,
            explicitConsent = true,
        ).toList()
        val completed = events.filterIsInstance<SocraticStreamEvent.Completed>().single()
        assertEquals("Molecular Biology", completed.domainHint)
        assertEquals("Q1: What controls off-target cleavage?", completed.text)
        assertNotNull(remoteProvider.lastRequest)
        assertTrue(remoteProvider.lastRequest!!.systemPrompt.orEmpty().contains("Molecular Biology"))
        assertTrue(remoteProvider.lastRequest!!.userContent.contains("<SOURCE_DATA"))
    }

    @Test
    fun `router never routes chat model to rerank or fires unsolicited remote rerank`() = runTest {
        val remoteRerankModels = listOf(
            textModel("glm-5.3", "evren"),
            AIModel(
                id = "qwen3-reranker-8b",
                providerId = "evren",
                capabilities = listOf(CapabilityClaim(AICapability.RERANKING, CapabilityEvidence.CONFIRMED_BY_API)),
            ),
        )
        val remoteEvren = object : AIProvider, RerankingProvider {
            override val providerId: String = "evren"
            override val displayName: String = "EVREN"
            override val isLocalProvider: Boolean = false
            override suspend fun capabilities(): List<CapabilityClaim> = remoteRerankModels.flatMap { it.capabilities }
            override val modelDiscovery: AIModelDiscovery = object : AIModelDiscovery {
                override fun cached(): ModelRefreshResult = ModelRefreshResult(remoteRerankModels, refreshedAtMillis = 1L)
                override suspend fun refresh(): AppResult<ModelRefreshResult> = AppResult.Ok(cached())
            }
            override suspend fun health(): AIProviderHealth = AIProviderHealth(providerId, ProviderState.READY, 1L, "ready")
            override suspend fun termsStatus(): AppResult<TermsStatus> = AppResult.Ok(TermsStatus(false, true))
            override suspend fun termsText(): AppResult<String> = AppResult.Ok("")
            override suspend fun acceptTerms(): AppResult<TermsStatus> = AppResult.Ok(TermsStatus(false, true))
            override suspend fun complete(request: AIInferenceRequest): AppResult<AIInferenceResponse> =
                AppResult.Err(AppError.FeatureUnavailable("unused"))
            override suspend fun rerank(request: RerankRequest): AppResult<RerankResponse> =
                AppResult.Ok(RerankResponse(providerId, request.modelId, emptyList(), 1L))
        }
        val registry = registryFor(remoteEvren)

        // 1. Default chat config without explicit RERANKING route must NOT fire unsolicited remote reranking or send glm-5.3
        val unconfiguredPrefs = FakePreferences(
            AiPreferences(
                providerId = "evren",
                modelId = "glm-5.3",
                cloudProcessingEnabled = true,
            ),
        )
        val unconfiguredRes = TaskBasedAiRouter(registry, unconfiguredPrefs)
            .resolveCandidates(TaskRoutingRequest(AiTaskType.RERANKING, AICapability.RERANKING))
        assertTrue("Remote rerank must not auto-trigger without explicit configuration", unconfiguredRes is AppResult.Err)

        // 2. Explicit RERANKING route resolves the dedicated reranker model (never the chat model)
        val explicitPrefs = FakePreferences(
            AiPreferences(
                providerId = "evren",
                modelId = "glm-5.3",
                taskRoutes = mapOf(AiTaskType.RERANKING.name to AiTaskRoutePref("evren", null)),
                cloudProcessingEnabled = true,
            ),
        )
        val explicitRes = TaskBasedAiRouter(registry, explicitPrefs)
            .resolveCandidates(TaskRoutingRequest(AiTaskType.RERANKING, AICapability.RERANKING))
        assertTrue(explicitRes is AppResult.Ok)
        assertEquals("qwen3-reranker-8b", (explicitRes as AppResult.Ok).value.first().modelId)
    }
}
