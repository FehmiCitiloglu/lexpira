package com.lexpira.core.ai.domain.research

import com.lexpira.core.ai.api.AICapability
import com.lexpira.core.ai.api.AIInferenceRequest
import com.lexpira.core.ai.api.AIRequestType
import com.lexpira.core.ai.api.AiImageAttachment
import com.lexpira.core.ai.api.TaskRouter
import com.lexpira.core.ai.api.TaskRoutingRequest
import com.lexpira.core.ai.api.VisionProvider
import com.lexpira.core.ai.domain.RequestHasher
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.common.preferences.AiTaskType
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.AiUsageMetricsEntity
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

enum class VisionAcademicTask {
    EQUATION_TO_LATEX,
    TABLE_TO_MARKDOWN_CSV,
    FIGURE_EXPLANATION,
}

data class VisionAcademicResult(
    val task: VisionAcademicTask,
    val content: String,
    val latexFormula: String?,
    val providerId: String,
    val modelId: String,
    val latencyMillis: Long,
    val imageByteCount: Int,
)

/**
 * BYOK Visual Document Intelligence Service (Master Prompt §29 & Implementation Plan §8.4).
 *
 * Security & honesty guarantees:
 * - Strictly requires `explicitConsent == true` (caller must show `VisionConsentDialog` with
 *   a visible preview of the exact cropped image before invoking).
 * - Strictly caps image attachments at 1 MiB (`AiImageAttachment.MAX_BYTES`).
 * - Routes ONLY to verified vision-capable models (`AICapability.VISION`).
 * - NEVER silently downgrades to a text-only model and pretends visual analysis occurred.
 */
@Singleton
class VisionAcademicService @Inject constructor(
    private val taskRouter: TaskRouter,
    private val database: LexpiraDatabase,
    private val preferencesStore: UserPreferenceSource,
    private val timeProvider: TimeProvider,
) {

    suspend fun analyzeCrop(
        task: VisionAcademicTask,
        image: AiImageAttachment,
        userHint: String? = null,
        responseLanguage: String? = null,
        explicitConsent: Boolean,
    ): AppResult<VisionAcademicResult> {
        if (!explicitConsent) {
            return AppResult.Err(
                AppError.FeatureUnavailable("Explicit visual preview confirmation is required before sending an image crop to AI."),
            )
        }
        image.validate()?.let { return AppResult.Err(it) }

        val prefs = preferencesStore.preferences.first().ai
        val routed = taskRouter.resolveCandidates(
            TaskRoutingRequest(
                taskType = AiTaskType.VISION_ANALYSIS,
                requiredCapability = AICapability.VISION,
            ),
        )
        val candidate = when (routed) {
            is AppResult.Err -> return routed
            is AppResult.Ok -> routed.value.firstOrNull()
                ?: return AppResult.Err(AppError.FeatureUnavailable("No verified vision-capable model is configured."))
        }
        val visionProvider = candidate.provider as? VisionProvider
            ?: return AppResult.Err(
                AppError.FeatureUnavailable("${candidate.provider.displayName} does not implement vision analysis."),
            )

        val targetLang = responseLanguage ?: prefs.responseLanguage
        val (systemPrompt, userPrompt) = buildPrompts(task, userHint, targetLang)
        val started = timeProvider.nowMillis()
        val reqHash = RequestHasher.hash("vision", task.name, image.bytes.size.toString(), userHint.orEmpty())

        val result = visionProvider.analyzeVision(
            AIInferenceRequest(
                requestType = AIRequestType.VISION_ANALYSIS,
                providerId = candidate.provider.providerId,
                modelId = candidate.modelId,
                systemPrompt = systemPrompt,
                userContent = userPrompt,
                targetLanguage = targetLang,
                maxOutputTokens = prefs.maxOutputTokens.coerceIn(256, 4096),
                temperature = 0.1,
                requestHash = reqHash,
                contextHash = reqHash,
                imageAttachments = listOf(image),
            ),
        )

        return when (result) {
            is AppResult.Err -> {
                recordMetric(candidate.provider.providerId, candidate.modelId ?: "auto", started, null, null, result.error)
                result
            }
            is AppResult.Ok -> {
                val resp = result.value
                recordMetric(
                    candidate.provider.providerId,
                    resp.modelId,
                    started,
                    resp.usage?.promptTokens,
                    resp.usage?.completionTokens,
                    null,
                )
                val sanitized = PromptInjectionGuard.sanitizeModelMarkdown(resp.text)
                val latex = if (task == VisionAcademicTask.EQUATION_TO_LATEX) extractLatexBlock(sanitized) else null
                AppResult.Ok(
                    VisionAcademicResult(
                        task = task,
                        content = sanitized,
                        latexFormula = latex,
                        providerId = candidate.provider.providerId,
                        modelId = resp.modelId,
                        latencyMillis = (timeProvider.nowMillis() - started).coerceAtLeast(0L),
                        imageByteCount = image.bytes.size,
                    ),
                )
            }
        }
    }

    private fun buildPrompts(
        task: VisionAcademicTask,
        userHint: String?,
        responseLanguage: String?,
    ): Pair<String, String> {
        val langNote = responseLanguage?.takeIf { it.isNotBlank() }?.let { " Respond in $it." }.orEmpty()
        val hintNote = userHint?.trim()?.takeIf { it.isNotEmpty() }?.let { "\nAdditional user note: $it" }.orEmpty()
        val security = PromptInjectionGuard.UNTRUSTED_DATA_SYSTEM_RULE
        return when (task) {
            VisionAcademicTask.EQUATION_TO_LATEX -> {
                "You transcribe academic mathematical equations from images into clean LaTeX. Do not invent symbols that are unreadable; mark unreadable parts with [?].$langNote\n$security" to
                    "Transcribe the equation(s) in this cropped figure into LaTeX wrapped in $$ ... $$, followed by a brief variable legend.$hintNote"
            }
            VisionAcademicTask.TABLE_TO_MARKDOWN_CSV -> {
                "You transcribe academic tables from images accurately. Distinguish visual reading from interpretation and preserve exact numbers/units. Mark unreadable cells as [?].$langNote\n$security" to
                    "Extract this table as a clean GitHub-Flavored Markdown table AND a fenced ```csv block.$hintNote"
            }
            VisionAcademicTask.FIGURE_EXPLANATION -> {
                "You explain academic charts, diagrams, and technical figures faithfully based solely on visible axes, labels, and trends. Clearly note any illegible details.$langNote\n$security" to
                    "Explain this academic figure: identify axes/components, key relationships, and any caveats visible in the crop.$hintNote"
            }
        }
    }

    private fun extractLatexBlock(markdown: String): String {
        val displayMatch = Regex("\\$\\$([\\s\\S]+?)\\$\\$").find(markdown)
        if (displayMatch != null) return displayMatch.groupValues[1].trim()
        val fenced = Regex("```(?:latex|tex)?\\s*([\\s\\S]+?)```", RegexOption.IGNORE_CASE).find(markdown)
        if (fenced != null) return fenced.groupValues[1].trim()
        return markdown.trim()
    }

    private suspend fun recordMetric(
        providerId: String,
        modelId: String,
        startedAt: Long,
        inputTokens: Int?,
        outputTokens: Int?,
        error: AppError?,
    ) {
        val now = timeProvider.nowMillis()
        database.aiV2MetricsDao().recordMetric(
            AiUsageMetricsEntity(
                providerConnectionId = providerId,
                modelId = modelId,
                taskType = AiTaskType.VISION_ANALYSIS.name,
                requestDurationMs = (now - startedAt).coerceAtLeast(0L),
                inputTokens = inputTokens,
                outputTokens = outputTokens,
                errorType = error?.let { it::class.simpleName },
                cancelled = error is AppError.Cancelled,
                createdAt = now,
            ),
        )
    }
}
