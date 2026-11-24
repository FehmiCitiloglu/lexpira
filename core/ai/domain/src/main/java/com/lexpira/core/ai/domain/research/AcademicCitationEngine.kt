package com.lexpira.core.ai.domain.research

import com.lexpira.core.ai.api.AICapability
import com.lexpira.core.ai.api.AIInferenceRequest
import com.lexpira.core.ai.api.AIRequestType
import com.lexpira.core.ai.api.AIStreamEvent
import com.lexpira.core.ai.api.TaskRouter
import com.lexpira.core.ai.api.TaskRoutingRequest
import com.lexpira.core.ai.domain.RequestHasher
import com.lexpira.core.ai.domain.rag.HybridRetrievalEngine
import com.lexpira.core.ai.domain.rag.HybridRetrievalReport
import com.lexpira.core.ai.domain.rag.RetrievalScope
import com.lexpira.core.ai.domain.rag.RetrievedEvidence
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.common.preferences.AiTaskType
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.AiUsageMetricsEntity
import com.lexpira.core.document.PageRect
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

enum class AnswerGroundingMode {
    SOURCE_GROUNDED,
    GENERAL_EXPLANATION,
    MIXED_WITH_EXPLICIT_LABELS,
}

enum class ClaimEvidenceStatus {
    SUPPORTED,
    PARTIALLY_SUPPORTED,
    INSUFFICIENT_EVIDENCE,
    UNVERIFIED,
}

data class SourceCitation(
    val citationId: String,
    val documentId: String?,
    val documentTitle: String,
    val documentRevisionId: String?,
    val stablePageId: String?,
    val pageIndex: Int,
    val chunkId: String,
    val documentAnchorId: String?,
    val quotedText: String,
    val quoteHash: String,
    val textStartOffset: Int,
    val textEndOffset: Int,
    val geometry: List<PageRect>,
    val retrievalScore: Double,
    val verificationStatus: ClaimEvidenceStatus,
)

data class VerifiedClaim(
    val sentence: String,
    val citedIds: List<String>,
    val status: ClaimEvidenceStatus,
)

data class ConversationTurn(
    val role: String, // "user" | "assistant"
    val content: String,
)

data class GroundedAnswer(
    val answerText: String,
    val mode: AnswerGroundingMode,
    val citations: List<SourceCitation>,
    val strippedFabricatedIds: List<String>,
    val claims: List<VerifiedClaim>,
    val overallStatus: ClaimEvidenceStatus,
    val providerId: String,
    val modelId: String,
    val latencyMillis: Long,
    val timeToFirstTokenMillis: Long? = null,
    val usedDenseRetrieval: Boolean = false,
    val usedReranker: Boolean = false,
    val insufficientEvidenceNotice: String? = null,
)

sealed interface GroundedStreamEvent {
    data class Retrieved(val report: HybridRetrievalReport, val assignedCitations: List<SourceCitation>) : GroundedStreamEvent
    data class Delta(val text: String) : GroundedStreamEvent
    data class Completed(val answer: GroundedAnswer) : GroundedStreamEvent
    data class Failed(val error: AppError) : GroundedStreamEvent
}

/**
 * Result of resolving a tapped [SourceCitation] against live Phase 7 revisions & stable page identities.
 * Never silently navigates to a wrong passage when a page was deleted or moved.
 */
sealed interface CitationNavigationResolution {
    data class Exact(
        val documentId: String,
        val livePageIndex: Int,
        val geometry: List<PageRect>,
        val preservedQuote: String,
    ) : CitationNavigationResolution

    data class RevisionChanged(
        val documentId: String,
        val livePageIndex: Int,
        val geometry: List<PageRect>,
        val preservedQuote: String,
        val warning: String,
    ) : CitationNavigationResolution

    data class PageDeletedOrUnavailable(
        val documentId: String?,
        val preservedQuote: String,
        val warning: String,
    ) : CitationNavigationResolution
}

@Serializable
private data class WirePageRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)

/**
 * Source-grounded Academic Citation & Verification Engine (Master Prompt §13, §21, §22).
 *
 * Guarantees:
 * - Application assigns trusted `[S1]..[Sn]` IDs solely to actually retrieved chunks.
 * - Any citation token invented by the LLM outside `[S1]..[Sn]` is stripped and logged.
 * - Each answer sentence is checked against its cited source chunk(s) to classify
 *   `SUPPORTED | PARTIALLY_SUPPORTED | INSUFFICIENT_EVIDENCE | UNVERIFIED`.
 * - Defaults to `SOURCE_GROUNDED`; if zero evidence exists, refuses to fabricate facts.
 * - Resolves tapped citations through `document_revisions` + `document_page_identities` (`stablePageId`).
 */
@Singleton
class AcademicCitationEngine @Inject constructor(
    private val retrievalEngine: HybridRetrievalEngine,
    private val taskRouter: TaskRouter,
    private val database: LexpiraDatabase,
    private val preferencesStore: UserPreferenceSource,
    private val timeProvider: TimeProvider,
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun askStream(
        question: String,
        scope: RetrievalScope = RetrievalScope(),
        mode: AnswerGroundingMode = AnswerGroundingMode.SOURCE_GROUNDED,
        history: List<ConversationTurn> = emptyList(),
        selectedContextSnippet: String? = null,
        selectedDocumentId: String? = null,
        selectedPageIndex: Int? = null,
        topK: Int = 8,
        explicitConsent: Boolean = false,
        responseLanguage: String? = null,
    ): Flow<GroundedStreamEvent> = flow {
        val cleanQuestion = question.trim()
        if (cleanQuestion.isEmpty()) {
            emit(GroundedStreamEvent.Failed(AppError.InvalidResponse("Question is empty.")))
            return@flow
        }

        val prefs = preferencesStore.preferences.first().ai
        val routed = taskRouter.resolveCandidates(
            TaskRoutingRequest(
                taskType = AiTaskType.DOCUMENT_QA,
                requiredCapability = AICapability.TEXT_GENERATION,
            ),
        )
        val candidates = when (routed) {
            is AppResult.Err -> {
                emit(GroundedStreamEvent.Failed(routed.error))
                return@flow
            }
            is AppResult.Ok -> routed.value
        }

        val primaryCandidate = candidates.first()
        if (!primaryCandidate.provider.isLocalProvider && !explicitConsent && !prefs.rememberConsent) {
            emit(
                GroundedStreamEvent.Failed(
                    AppError.FeatureUnavailable("Confirm the scope & data preview before sending document passages to a remote AI provider."),
                ),
            )
            return@flow
        }

        // 1. Hybrid retrieval (unless user explicitly chose pure GENERAL_EXPLANATION)
        val retrievalReport = if (mode == AnswerGroundingMode.GENERAL_EXPLANATION && selectedContextSnippet.isNullOrBlank()) {
            HybridRetrievalReport(cleanQuestion, emptyList(), false, false, null, null, null, 0L)
        } else {
            retrievalEngine.retrieve(cleanQuestion, scope, topK = topK)
        }

        val allowedSources = buildTrustedSources(
            evidence = retrievalReport.evidence,
            selectedSnippet = selectedContextSnippet,
            selectedDocumentId = selectedDocumentId,
            selectedPageIndex = selectedPageIndex,
        )
        emit(GroundedStreamEvent.Retrieved(retrievalReport, allowedSources))

        // 2. Strict grounding check: if SOURCE_GROUNDED has zero evidence, refuse to hallucinate.
        if (mode == AnswerGroundingMode.SOURCE_GROUNDED && allowedSources.isEmpty()) {
            val notice = "Insufficient evidence: no matching passages were found in the selected scope. " +
                "Index the PDF, widen your scope, or switch to General Explanation mode."
            emit(
                GroundedStreamEvent.Completed(
                    GroundedAnswer(
                        answerText = notice,
                        mode = mode,
                        citations = emptyList(),
                        strippedFabricatedIds = emptyList(),
                        claims = listOf(VerifiedClaim(notice, emptyList(), ClaimEvidenceStatus.INSUFFICIENT_EVIDENCE)),
                        overallStatus = ClaimEvidenceStatus.INSUFFICIENT_EVIDENCE,
                        providerId = primaryCandidate.provider.providerId,
                        modelId = primaryCandidate.modelId ?: "none",
                        latencyMillis = retrievalReport.latencyMs,
                        usedDenseRetrieval = retrievalReport.usedDense,
                        usedReranker = retrievalReport.usedReranker,
                        insufficientEvidenceNotice = notice,
                    ),
                ),
            )
            return@flow
        }

        // 3. Build bounded prompt with trusted source IDs and token-budgeted conversation history
        val systemPrompt = buildSystemPrompt(mode, responseLanguage ?: prefs.responseLanguage)
        val userPrompt = buildGroundedUserPrompt(
            question = cleanQuestion,
            sources = allowedSources,
            history = boundHistoryByTokenBudget(history, MAX_HISTORY_TOKENS),
        )
        val reqHash = RequestHasher.hash("ask-pdf", mode.name, cleanQuestion, allowedSources.joinToString(",") { it.chunkId })
        val ctxHash = RequestHasher.hash(userPrompt)

        var lastError: AppError? = null
        for ((attemptIdx, candidate) in candidates.withIndex()) {
            val provider = candidate.provider
            if (!provider.isLocalProvider && !explicitConsent && !prefs.rememberConsent) {
                lastError = AppError.FeatureUnavailable("Remote provider '${provider.displayName}' requires explicit consent.")
                continue
            }
            val started = timeProvider.nowMillis()
            val req = AIInferenceRequest(
                requestType = AIRequestType.DOCUMENT_QA,
                providerId = provider.providerId,
                modelId = candidate.modelId,
                systemPrompt = systemPrompt,
                userContent = userPrompt,
                targetLanguage = responseLanguage ?: prefs.responseLanguage,
                maxOutputTokens = prefs.maxOutputTokens.coerceIn(256, 4096),
                temperature = 0.2,
                stream = true,
                requestHash = reqHash,
                contextHash = ctxHash,
            )

            var streamFailedError: AppError? = null
            var completedResp: com.lexpira.core.ai.api.AIInferenceResponse? = null

            provider.streamComplete(req).collect { ev ->
                when (ev) {
                    is AIStreamEvent.TokenDelta -> emit(GroundedStreamEvent.Delta(ev.text))
                    is AIStreamEvent.Completed -> completedResp = ev.response
                    is AIStreamEvent.Failed -> streamFailedError = ev.error
                }
            }

            val finalResp = completedResp
            if (finalResp != null) {
                val verified = verifyAndBuildGroundedAnswer(
                    rawAnswer = finalResp.text,
                    mode = mode,
                    allowedSources = allowedSources,
                    providerId = provider.providerId,
                    modelId = finalResp.modelId,
                    latencyMillis = finalResp.latencyMillis,
                    ttftMillis = finalResp.timeToFirstTokenMillis,
                    usedDense = retrievalReport.usedDense,
                    usedReranker = retrievalReport.usedReranker,
                )
                database.aiV2MetricsDao().recordMetric(
                    AiUsageMetricsEntity(
                        providerConnectionId = provider.providerId,
                        modelId = finalResp.modelId,
                        taskType = AiTaskType.DOCUMENT_QA.name,
                        requestDurationMs = finalResp.latencyMillis,
                        timeToFirstTokenMs = finalResp.timeToFirstTokenMillis,
                        inputTokens = finalResp.usage?.promptTokens,
                        outputTokens = finalResp.usage?.completionTokens,
                        fallbackUsed = attemptIdx > 0 || candidate.isFallback,
                        createdAt = timeProvider.nowMillis(),
                    ),
                )
                emit(GroundedStreamEvent.Completed(verified))
                return@flow
            } else {
                val err = streamFailedError ?: AppError.Unknown("Stream ended without completion.")
                lastError = err
                database.aiV2MetricsDao().recordMetric(
                    AiUsageMetricsEntity(
                        providerConnectionId = provider.providerId,
                        modelId = candidate.modelId ?: "auto",
                        taskType = AiTaskType.DOCUMENT_QA.name,
                        requestDurationMs = (timeProvider.nowMillis() - started).coerceAtLeast(0L),
                        errorType = err::class.simpleName,
                        cancelled = err is AppError.Cancelled,
                        fallbackUsed = attemptIdx > 0 || candidate.isFallback,
                        createdAt = timeProvider.nowMillis(),
                    ),
                )
                if (err is AppError.Cancelled || err is AppError.Authentication) break
            }
        }

        emit(GroundedStreamEvent.Failed(lastError ?: AppError.Unknown("Unable to answer question.")))
    }

    /**
     * Resolves a tapped [SourceCitation] via Phase 7 `document_revisions` + `document_page_identities`.
     * Handles reordered, duplicated, and deleted pages honestly without silently jumping to the wrong passage.
     */
    suspend fun resolveCitationNavigation(citation: SourceCitation): CitationNavigationResolution {
        val docId = citation.documentId
            ?: return CitationNavigationResolution.PageDeletedOrUnavailable(
                documentId = null,
                preservedQuote = citation.quotedText,
                warning = "This citation comes from a standalone research note without a linked PDF page.",
            )

        val doc = database.documentDao().getById(docId)
            ?: return CitationNavigationResolution.PageDeletedOrUnavailable(
                documentId = docId,
                preservedQuote = citation.quotedText,
                warning = "The cited PDF document is no longer in your library. The original quoted excerpt is preserved below.",
            )

        val latestRev = database.pdfEditDao().latestCommittedRevision(docId)
        if (latestRev == null) {
            return if (citation.pageIndex in 0 until doc.pageCount.coerceAtLeast(1)) {
                CitationNavigationResolution.Exact(docId, citation.pageIndex, citation.geometry, citation.quotedText)
            } else {
                CitationNavigationResolution.PageDeletedOrUnavailable(
                    documentId = docId,
                    preservedQuote = citation.quotedText,
                    warning = "Cited page ${citation.pageIndex + 1} is out of bounds for '${doc.title}'.",
                )
            }
        }

        val stableId = citation.stablePageId
        val activeIdentities = database.pdfEditDao().activePageIdentities(docId, latestRev.revisionId)
        val matchedIdentity = if (!stableId.isNullOrBlank()) {
            activeIdentities.firstOrNull { it.stablePageId == stableId }
        } else {
            activeIdentities.firstOrNull { it.currentPageIndex == citation.pageIndex }
        }

        if (!stableId.isNullOrBlank() && matchedIdentity == null) {
            return CitationNavigationResolution.PageDeletedOrUnavailable(
                documentId = docId,
                preservedQuote = citation.quotedText,
                warning = "The cited page was deleted in revision #${latestRev.revisionNumber} of '${doc.title}'. Preserved quote shown below.",
            )
        }

        val livePageIndex = matchedIdentity?.currentPageIndex ?: citation.pageIndex
        if (livePageIndex !in 0 until doc.pageCount.coerceAtLeast(livePageIndex + 1)) {
            return CitationNavigationResolution.PageDeletedOrUnavailable(
                documentId = docId,
                preservedQuote = citation.quotedText,
                warning = "The cited page could not be resolved in the latest revision of '${doc.title}'.",
            )
        }

        val revisionChanged = citation.documentRevisionId != null && citation.documentRevisionId != latestRev.revisionId
        return if (revisionChanged || livePageIndex != citation.pageIndex) {
            val detail = if (livePageIndex != citation.pageIndex) {
                "Page moved from ${citation.pageIndex + 1} to ${livePageIndex + 1} in revision #${latestRev.revisionNumber}. Navigated via stable page ID."
            } else {
                "Document was edited since this citation was indexed (revision #${latestRev.revisionNumber}). Verify passage below."
            }
            CitationNavigationResolution.RevisionChanged(
                documentId = docId,
                livePageIndex = livePageIndex,
                geometry = citation.geometry,
                preservedQuote = citation.quotedText,
                warning = detail,
            )
        } else {
            CitationNavigationResolution.Exact(
                documentId = docId,
                livePageIndex = livePageIndex,
                geometry = citation.geometry,
                preservedQuote = citation.quotedText,
            )
        }
    }

    private suspend fun buildTrustedSources(
        evidence: List<RetrievedEvidence>,
        selectedSnippet: String?,
        selectedDocumentId: String?,
        selectedPageIndex: Int?,
    ): List<SourceCitation> {
        val sources = mutableListOf<SourceCitation>()
        var nextIdx = 1

        if (!selectedSnippet.isNullOrBlank()) {
            val docTitle = selectedDocumentId?.let { database.documentDao().getById(it)?.title } ?: "Selected Passage"
            val revId = selectedDocumentId?.let { database.pdfEditDao().latestCommittedRevision(it)?.revisionId }
            val page = (selectedPageIndex ?: 0).coerceAtLeast(0)
            val stableId = if (selectedDocumentId != null && revId != null) {
                database.pdfEditDao().activePageIdentities(selectedDocumentId, revId)
                    .firstOrNull { it.currentPageIndex == page }?.stablePageId
            } else {
                null
            }
            val cleanQuote = selectedSnippet.trim().take(2_200)
            sources += SourceCitation(
                citationId = "S$nextIdx",
                documentId = selectedDocumentId,
                documentTitle = docTitle,
                documentRevisionId = revId,
                stablePageId = stableId,
                pageIndex = page,
                chunkId = "selected-$page-${RequestHasher.hash(cleanQuote).take(8)}",
                documentAnchorId = null,
                quotedText = cleanQuote,
                quoteHash = RequestHasher.hash(cleanQuote),
                textStartOffset = 0,
                textEndOffset = cleanQuote.length,
                geometry = emptyList(),
                retrievalScore = 1.0,
                verificationStatus = ClaimEvidenceStatus.SUPPORTED,
            )
            nextIdx++
        }

        evidence.forEach { item ->
            val chunk = item.chunk
            val stableId = runCatching {
                json.decodeFromString<List<String>>(chunk.stablePageIdsJson).firstOrNull()
            }.getOrNull()
            val geometry = runCatching {
                json.decodeFromString<List<WirePageRect>>(chunk.geometryQuadsJson)
                    .map { PageRect(it.left, it.top, it.right, it.bottom) }
            }.getOrDefault(emptyList())
            sources += SourceCitation(
                citationId = "S$nextIdx",
                documentId = chunk.documentId,
                documentTitle = item.documentTitle,
                documentRevisionId = chunk.documentRevisionId,
                stablePageId = stableId,
                pageIndex = chunk.primaryPageIndex,
                chunkId = chunk.chunkId,
                documentAnchorId = chunk.sourceTextAnchorId,
                quotedText = chunk.text,
                quoteHash = chunk.contentHash,
                textStartOffset = chunk.textStartOffset,
                textEndOffset = chunk.textEndOffset,
                geometry = geometry,
                retrievalScore = item.finalScore,
                verificationStatus = ClaimEvidenceStatus.UNVERIFIED,
            )
            nextIdx++
        }
        return sources
    }

    private fun buildSystemPrompt(mode: AnswerGroundingMode, responseLanguage: String?): String = buildString {
        appendLine("You are an academic research assistant inside Tomevo (Lexpira).")
        appendLine(PromptInjectionGuard.UNTRUSTED_DATA_SYSTEM_RULE)
        when (mode) {
            AnswerGroundingMode.SOURCE_GROUNDED -> {
                appendLine("MODE: SOURCE_GROUNDED.")
                appendLine("Answer strictly from the provided <SOURCE_DATA> blocks.")
                appendLine("Cite supporting claims inline using ONLY the exact provided source IDs like [S1], [S2].")
                appendLine("If the provided sources do not contain enough evidence to answer, explicitly state: 'Insufficient evidence in the provided sources.'")
                appendLine("NEVER fabricate citations, page numbers, statistics, or external knowledge as document facts.")
            }
            AnswerGroundingMode.MIXED_WITH_EXPLICIT_LABELS -> {
                appendLine("MODE: MIXED_WITH_EXPLICIT_LABELS.")
                appendLine("Clearly separate 'Document Evidence:' (cited with [S1]..[Sn]) from 'General Background:' (explicitly labeled as general model knowledge, not from the PDF).")
            }
            AnswerGroundingMode.GENERAL_EXPLANATION -> {
                appendLine("MODE: GENERAL_EXPLANATION.")
                appendLine("Provide a clear academic explanation. Do not claim statements come from the user's PDF unless explicitly citing a provided [S#] source.")
            }
        }
        if (!responseLanguage.isNullOrBlank()) {
            appendLine("Respond in language: $responseLanguage.")
        }
    }

    private fun buildGroundedUserPrompt(
        question: String,
        sources: List<SourceCitation>,
        history: List<ConversationTurn>,
    ): String = buildString {
        if (sources.isNotEmpty()) {
            appendLine("Allowed Source IDs: ${sources.joinToString(", ") { "[${it.citationId}]" }}")
            sources.forEach { src ->
                appendLine(
                    PromptInjectionGuard.frameUntrustedPassage(
                        sourceId = src.citationId,
                        documentTitle = src.documentTitle,
                        pageLabel = "p.${src.pageIndex + 1}",
                        rawText = src.quotedText,
                        maxChars = 1_600,
                    ),
                )
            }
            appendLine()
        }
        if (history.isNotEmpty()) {
            appendLine("Recent conversation (budgeted):")
            history.forEach { turn ->
                appendLine("${turn.role.uppercase(Locale.ROOT)}: ${turn.content.take(500)}")
            }
            appendLine()
        }
        appendLine("Question: $question")
    }

    companion object {
        private const val MAX_HISTORY_TOKENS = 800
        private val CITATION_TAG_REGEX = Regex("\\[(S\\d+)]")
        private val SENTENCE_SPLIT_REGEX = Regex("(?<=[.!?])\\s+")
        private val WORD_REGEX = Regex("[^\\p{L}\\p{N}]+")
        private val INSUFFICIENT_HINTS = listOf(
            "insufficient evidence", "not enough evidence", "does not mention", "not stated in",
            "yeterli kanıt yok", "belgede yer almıyor", "kaynaklarda bulunmuyor",
        )

        fun boundHistoryByTokenBudget(
            history: List<ConversationTurn>,
            maxTokens: Int = MAX_HISTORY_TOKENS,
        ): List<ConversationTurn> {
            if (history.isEmpty()) return emptyList()
            val kept = ArrayDeque<ConversationTurn>()
            var tokens = 0
            for (turn in history.asReversed()) {
                val est = (turn.content.length / 4).coerceAtLeast(1)
                if (tokens + est > maxTokens) break
                kept.addFirst(turn)
                tokens += est
            }
            return kept.toList()
        }

        /**
         * Pure deterministic post-generation citation & claim verifier (directly unit-testable!).
         * Strips fabricated `[S#]` IDs outside [allowedSources] and classifies claim support.
         */
        fun verifyAndBuildGroundedAnswer(
            rawAnswer: String,
            mode: AnswerGroundingMode,
            allowedSources: List<SourceCitation>,
            providerId: String,
            modelId: String,
            latencyMillis: Long,
            ttftMillis: Long? = null,
            usedDense: Boolean = false,
            usedReranker: Boolean = false,
        ): GroundedAnswer {
            val sanitized = PromptInjectionGuard.sanitizeModelMarkdown(rawAnswer)
            val allowedById = allowedSources.associateBy { it.citationId }
            val strippedIds = mutableListOf<String>()
            val referencedIds = LinkedHashSet<String>()

            val cleanedText = CITATION_TAG_REGEX.replace(sanitized) { match ->
                val id = match.groupValues[1]
                if (id in allowedById) {
                    referencedIds += id
                    match.value
                } else {
                    strippedIds += id
                    ""
                }
            }.replace(Regex(" {2,}"), " ").trim()

            val sentences = cleanedText
                .split(SENTENCE_SPLIT_REGEX)
                .map { it.trim() }
                .filter { it.length >= 12 }

            val isInsufficientResponse = INSUFFICIENT_HINTS.any { cleanedText.contains(it, ignoreCase = true) }

            val verifiedClaims = sentences.map { sentence ->
                val idsInSentence = CITATION_TAG_REGEX.findAll(sentence)
                    .map { it.groupValues[1] }
                    .filter { it in allowedById }
                    .distinct()
                    .toList()
                val status = when {
                    isInsufficientResponse && idsInSentence.isEmpty() -> ClaimEvidenceStatus.INSUFFICIENT_EVIDENCE
                    idsInSentence.isEmpty() -> if (mode == AnswerGroundingMode.GENERAL_EXPLANATION) {
                        ClaimEvidenceStatus.UNVERIFIED
                    } else {
                        ClaimEvidenceStatus.INSUFFICIENT_EVIDENCE
                    }
                    else -> {
                        val claimTerms = extractContentWords(sentence)
                        val evidenceTerms = idsInSentence
                            .mapNotNull { allowedById[it]?.quotedText }
                            .flatMap { extractContentWords(it) }
                            .toSet()
                        if (claimTerms.isEmpty()) {
                            ClaimEvidenceStatus.PARTIALLY_SUPPORTED
                        } else {
                            val overlap = claimTerms.count { term ->
                                term in evidenceTerms || evidenceTerms.any { it.startsWith(term) || term.startsWith(it) }
                            }.toDouble() / claimTerms.size.toDouble()
                            when {
                                overlap >= 0.30 -> ClaimEvidenceStatus.SUPPORTED
                                overlap >= 0.12 -> ClaimEvidenceStatus.PARTIALLY_SUPPORTED
                                else -> ClaimEvidenceStatus.UNVERIFIED
                            }
                        }
                    }
                }
                VerifiedClaim(sentence = sentence, citedIds = idsInSentence, status = status)
            }

            val bestStatusBySource = HashMap<String, ClaimEvidenceStatus>()
            verifiedClaims.forEach { claim ->
                claim.citedIds.forEach { id ->
                    val prev = bestStatusBySource[id]
                    if (prev == null || claim.status.ordinal < prev.ordinal) {
                        bestStatusBySource[id] = claim.status
                    }
                }
            }

            val finalCitations = referencedIds.mapNotNull { id ->
                allowedById[id]?.copy(
                    verificationStatus = bestStatusBySource[id] ?: ClaimEvidenceStatus.PARTIALLY_SUPPORTED,
                )
            }

            val overallStatus = when {
                isInsufficientResponse || (mode == AnswerGroundingMode.SOURCE_GROUNDED && finalCitations.isEmpty()) ->
                    ClaimEvidenceStatus.INSUFFICIENT_EVIDENCE
                verifiedClaims.isEmpty() -> ClaimEvidenceStatus.UNVERIFIED
                verifiedClaims.all { it.status == ClaimEvidenceStatus.SUPPORTED } -> ClaimEvidenceStatus.SUPPORTED
                verifiedClaims.any { it.status == ClaimEvidenceStatus.SUPPORTED || it.status == ClaimEvidenceStatus.PARTIALLY_SUPPORTED } ->
                    ClaimEvidenceStatus.PARTIALLY_SUPPORTED
                else -> ClaimEvidenceStatus.UNVERIFIED
            }

            val notice = when {
                mode == AnswerGroundingMode.SOURCE_GROUNDED && finalCitations.isEmpty() ->
                    "No retrieved source passages were verified for this response."
                strippedIds.isNotEmpty() ->
                    "Removed ${strippedIds.size} unverified citation reference(s): ${strippedIds.distinct().joinToString(", ")}."
                else -> null
            }

            return GroundedAnswer(
                answerText = cleanedText,
                mode = mode,
                citations = finalCitations,
                strippedFabricatedIds = strippedIds.distinct(),
                claims = verifiedClaims,
                overallStatus = overallStatus,
                providerId = providerId,
                modelId = modelId,
                latencyMillis = latencyMillis,
                timeToFirstTokenMillis = ttftMillis,
                usedDenseRetrieval = usedDense,
                usedReranker = usedReranker,
                insufficientEvidenceNotice = notice,
            )
        }

        private fun extractContentWords(text: String): Set<String> =
            text.lowercase(Locale.ROOT)
                .replace(CITATION_TAG_REGEX, " ")
                .split(WORD_REGEX)
                .filter { it.length >= 4 && it !in COMMON_STOP_WORDS }
                .toSet()

        private val COMMON_STOP_WORDS = setOf(
            "this", "that", "with", "from", "have", "were", "their", "which", "about", "there", "these",
            "those", "being", "where", "when", "what", "into", "more", "than", "also", "such", "does",
            "için", "olan", "olarak", "daha", "gibi", "ancak", "fakat", "bunun", "şekilde",
        )
    }
}
