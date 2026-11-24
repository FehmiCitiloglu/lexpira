package com.lexpira.core.ai.domain.research

import com.lexpira.core.ai.api.AICapability
import com.lexpira.core.ai.api.AIInferenceRequest
import com.lexpira.core.ai.api.AIRequestType
import com.lexpira.core.ai.api.AIStreamEvent
import com.lexpira.core.ai.api.TaskRouter
import com.lexpira.core.ai.api.TaskRoutingRequest
import com.lexpira.core.ai.domain.RequestHasher
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.common.preferences.AiTaskType
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.AiUsageMetricsEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import javax.inject.Inject
import javax.inject.Singleton

enum class SocraticReadingMode {
    SOCRATIC_QUESTIONS,
    METHODOLOGICAL_LIMITATIONS,
    LEVEL_UNDERGRADUATE,
    LEVEL_GRADUATE,
    LEVEL_INTERDISCIPLINARY,
}

sealed interface SocraticStreamEvent {
    data class Delta(val text: String) : SocraticStreamEvent
    data class Completed(
        val text: String,
        val mode: SocraticReadingMode,
        val domainHint: String?,
        val providerId: String,
        val modelId: String,
        val latencyMillis: Long,
        val timeToFirstTokenMillis: Long?,
    ) : SocraticStreamEvent
    data class Failed(val error: AppError) : SocraticStreamEvent
}

/**
 * Socratic Academic Reading Assistant (Implementation Plan §8.4).
 *
 * - Reads `document_metadata.domainHint` for the active document so questions, methodological
 *   critiques, and level adaptations respect the paper's academic discipline.
 * - Streams progressively via `AIProvider.streamComplete(...)` (SSE / NDJSON).
 * - Treats selected passage text strictly as untrusted data via [PromptInjectionGuard].
 */
@Singleton
class SocraticReadingService @Inject constructor(
    private val taskRouter: TaskRouter,
    private val database: LexpiraDatabase,
    private val preferencesStore: UserPreferenceSource,
    private val timeProvider: TimeProvider,
) {

    fun streamAnalysis(
        documentId: String?,
        documentTitle: String,
        pageIndex: Int,
        passageText: String,
        mode: SocraticReadingMode,
        explicitConsent: Boolean = false,
        responseLanguage: String? = null,
    ): Flow<SocraticStreamEvent> = flow {
        val trimmed = passageText.trim()
        if (trimmed.isEmpty()) {
            emit(SocraticStreamEvent.Failed(AppError.InvalidResponse("Select a passage to analyze.")))
            return@flow
        }

        val prefs = preferencesStore.preferences.first().ai
        val routed = taskRouter.resolveCandidates(
            TaskRoutingRequest(AiTaskType.ACADEMIC_EXPLANATION, AICapability.TEXT_GENERATION),
        )
        val candidate = when (routed) {
            is AppResult.Err -> {
                emit(SocraticStreamEvent.Failed(routed.error))
                return@flow
            }
            is AppResult.Ok -> routed.value.first()
        }

        if (!candidate.provider.isLocalProvider && !explicitConsent && !prefs.rememberConsent) {
            emit(
                SocraticStreamEvent.Failed(
                    AppError.FeatureUnavailable("Confirm the passage preview before sending text to ${candidate.provider.displayName}."),
                ),
            )
            return@flow
        }

        val domainHint = documentId?.let {
            database.documentMetadataDao().getByDocumentId(it)?.domainHint?.trim()?.takeIf { h -> h.isNotEmpty() }
        }
        val targetLang = responseLanguage ?: prefs.responseLanguage
        val systemPrompt = buildSystemPrompt(mode, domainHint, targetLang)
        val userPrompt = PromptInjectionGuard.frameUntrustedPassage(
            sourceId = "S1",
            documentTitle = documentTitle,
            pageLabel = "p.${pageIndex + 1}",
            rawText = trimmed,
            maxChars = prefs.contextLengthChars.coerceIn(600, 4_000),
        )
        val reqHash = RequestHasher.hash("socratic", mode.name, domainHint.orEmpty(), trimmed)
        val started = timeProvider.nowMillis()

        candidate.provider.streamComplete(
            AIInferenceRequest(
                requestType = AIRequestType.SOCRATIC_READING,
                providerId = candidate.provider.providerId,
                modelId = candidate.modelId,
                systemPrompt = systemPrompt,
                userContent = userPrompt,
                targetLanguage = targetLang,
                maxOutputTokens = prefs.maxOutputTokens.coerceIn(256, 2048),
                temperature = 0.3,
                stream = true,
                requestHash = reqHash,
                contextHash = reqHash,
            ),
        ).collect { event ->
            when (event) {
                is AIStreamEvent.TokenDelta -> emit(SocraticStreamEvent.Delta(event.text))
                is AIStreamEvent.Completed -> {
                    val sanitized = PromptInjectionGuard.sanitizeModelMarkdown(event.response.text)
                    database.aiV2MetricsDao().recordMetric(
                        AiUsageMetricsEntity(
                            providerConnectionId = candidate.provider.providerId,
                            modelId = event.response.modelId,
                            taskType = AiTaskType.ACADEMIC_EXPLANATION.name,
                            requestDurationMs = event.response.latencyMillis,
                            timeToFirstTokenMs = event.response.timeToFirstTokenMillis,
                            inputTokens = event.response.usage?.promptTokens,
                            outputTokens = event.response.usage?.completionTokens,
                            createdAt = timeProvider.nowMillis(),
                        ),
                    )
                    emit(
                        SocraticStreamEvent.Completed(
                            text = sanitized,
                            mode = mode,
                            domainHint = domainHint,
                            providerId = candidate.provider.providerId,
                            modelId = event.response.modelId,
                            latencyMillis = event.response.latencyMillis,
                            timeToFirstTokenMillis = event.response.timeToFirstTokenMillis,
                        ),
                    )
                }
                is AIStreamEvent.Failed -> {
                    database.aiV2MetricsDao().recordMetric(
                        AiUsageMetricsEntity(
                            providerConnectionId = candidate.provider.providerId,
                            modelId = candidate.modelId ?: "auto",
                            taskType = AiTaskType.ACADEMIC_EXPLANATION.name,
                            requestDurationMs = (timeProvider.nowMillis() - started).coerceAtLeast(0L),
                            errorType = event.error::class.simpleName,
                            cancelled = event.error is AppError.Cancelled,
                            createdAt = timeProvider.nowMillis(),
                        ),
                    )
                    emit(SocraticStreamEvent.Failed(event.error))
                }
            }
        }
    }

    internal fun buildSystemPrompt(
        mode: SocraticReadingMode,
        domainHint: String?,
        responseLanguage: String?,
    ): String = buildString {
        appendLine("You are an academic reading mentor inside Tomevo (Lexpira).")
        appendLine(PromptInjectionGuard.UNTRUSTED_DATA_SYSTEM_RULE)
        if (!domainHint.isNullOrBlank()) {
            appendLine("Academic discipline context: $domainHint.")
        }
        when (mode) {
            SocraticReadingMode.SOCRATIC_QUESTIONS -> {
                appendLine("Generate 3 to 4 Socratic comprehension questions that probe assumptions, causal logic, and evidence in the passage without giving away answers prematurely. Include a brief 'What to check in the text' hint for each.")
            }
            SocraticReadingMode.METHODOLOGICAL_LIMITATIONS -> {
                appendLine("Identify potential methodological limitations, unstated assumptions, threats to validity, or missing controls strictly grounded in what the passage actually states (do not fabricate study details).")
            }
            SocraticReadingMode.LEVEL_UNDERGRADUATE -> {
                appendLine("Explain the passage clearly at an undergraduate level, defining technical jargon accurately without oversimplifying caveats.")
            }
            SocraticReadingMode.LEVEL_GRADUATE -> {
                appendLine("Provide a rigorous graduate-level technical breakdown highlighting formal structure, mechanisms, and open questions.")
            }
            SocraticReadingMode.LEVEL_INTERDISCIPLINARY -> {
                appendLine("Explain the passage for a researcher from an adjacent discipline, clarifying field-specific terminology and framing why the claim matters.")
            }
        }
        if (!responseLanguage.isNullOrBlank()) {
            appendLine("Respond in language: $responseLanguage.")
        }
    }
}
