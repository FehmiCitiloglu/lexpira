package com.lexpira.core.ai.domain.research

import com.lexpira.core.ai.api.AICapability
import com.lexpira.core.ai.api.AIInferenceRequest
import com.lexpira.core.ai.api.AIRequestType
import com.lexpira.core.ai.api.StructuredOutputSpec
import com.lexpira.core.ai.api.TaskRouter
import com.lexpira.core.ai.api.TaskRoutingRequest
import com.lexpira.core.ai.domain.RequestHasher
import com.lexpira.core.ai.domain.rag.HybridRetrievalEngine
import com.lexpira.core.ai.domain.rag.RetrievalScope
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.common.preferences.AiTaskType
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.AiUsageMetricsEntity
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import javax.inject.Inject
import javax.inject.Singleton

enum class ComparisonDimension(val key: String, val labelEn: String, val labelTr: String) {
    RESEARCH_QUESTION("ResearchQuestion", "Research Question", "Araştırma Sorusu"),
    HYPOTHESIS("Hypothesis", "Hypothesis", "Hipotez"),
    METHODOLOGY("Methodology", "Methodology", "Metodoloji"),
    DATASET("Dataset", "Dataset", "Veri Seti"),
    SAMPLE_SIZE("SampleSize", "Sample Size", "Örneklem Boyutu"),
    FINDINGS("Findings", "Findings", "Temel Bulgular"),
    LIMITATIONS("Limitations", "Limitations", "Sınırlılıklar"),
    FUTURE_WORK("FutureWork", "Future Work", "Gelecek Çalışmalar"),
}

data class ComparisonCell(
    val documentId: String,
    val dimension: ComparisonDimension,
    val value: String,
    val established: Boolean,
    val citationIds: List<String>,
)

data class DocumentComparisonReport(
    val documentIds: List<String>,
    val documentTitles: Map<String, String>,
    val cells: Map<Pair<String, ComparisonDimension>, ComparisonCell>,
    val citations: List<SourceCitation>,
    val synthesisNotes: String,
    val providerId: String,
    val modelId: String,
    val latencyMillis: Long,
)

enum class SummaryOutputStyle {
    CONCISE,
    DETAILED,
    ACADEMIC,
    BEGINNER_FRIENDLY,
    TURKISH,
    ENGLISH,
}

data class HierarchicalSummaryResult(
    val documentId: String,
    val documentTitle: String,
    val style: SummaryOutputStyle,
    val sectionSummaries: List<SectionSummaryItem>,
    val finalSynthesis: String,
    val citations: List<SourceCitation>,
    val providerId: String,
    val modelId: String,
    val latencyMillis: Long,
)

data class SectionSummaryItem(
    val sectionTitle: String,
    val summary: String,
    val citationIds: List<String>,
)

/**
 * Multi-document structured comparison & hierarchy-aware long-document summarization engine
 * (Master Prompt §24, §25, §28).
 *
 * - Never fabricates absent fields (reports `Not established in retrieved passages`).
 * - Never blindly concatenates hundreds of pages; uses retrieval and section-aware batching.
 * - Preserves qualifiers, limitations, and validated source citations throughout.
 */
@Singleton
class DocumentComparisonEngine @Inject constructor(
    private val retrievalEngine: HybridRetrievalEngine,
    private val taskRouter: TaskRouter,
    private val database: LexpiraDatabase,
    private val preferencesStore: UserPreferenceSource,
    private val timeProvider: TimeProvider,
) {

    suspend fun compareDocuments(
        documentIds: List<String>,
        dimensions: List<ComparisonDimension> = ComparisonDimension.entries,
        explicitConsent: Boolean = false,
    ): AppResult<DocumentComparisonReport> {
        val uniqueDocs = documentIds.distinct()
        if (uniqueDocs.size < 2) {
            return AppResult.Err(AppError.InvalidResponse("Select at least two documents to compare."))
        }
        val prefs = preferencesStore.preferences.first().ai
        val route = when (
            val r = taskRouter.resolveCandidates(
                TaskRoutingRequest(AiTaskType.RESEARCH_COMPARISON, AICapability.TEXT_GENERATION),
            )
        ) {
            is AppResult.Ok -> r.value.first()
            is AppResult.Err -> return r
        }
        if (!route.provider.isLocalProvider && !explicitConsent && !prefs.rememberConsent) {
            return AppResult.Err(AppError.FeatureUnavailable("Explicit consent is required before sending excerpts for comparison."))
        }

        val started = timeProvider.nowMillis()
        val titles = HashMap<String, String>()
        val allCitations = mutableListOf<SourceCitation>()
        val cells = LinkedHashMap<Pair<String, ComparisonDimension>, ComparisonCell>()
        var nextSourceIdx = 1

        val queryForDimensions = dimensions.joinToString(" ") { it.labelEn }
        val perDocPromptBlocks = StringBuilder()

        for (docId in uniqueDocs) {
            val title = database.documentDao().getById(docId)?.title ?: docId
            titles[docId] = title
            val retrieved = retrievalEngine.retrieve(
                query = "$queryForDimensions methods dataset sample size findings limitations",
                scope = RetrievalScope(documentIds = setOf(docId), includeNotes = true, includePdfText = true),
                topK = 5,
            )
            perDocPromptBlocks.appendLine("=== DOCUMENT id=\"$docId\" title=\"$title\" ===")
            if (retrieved.evidence.isEmpty()) {
                perDocPromptBlocks.appendLine("(No indexed passages available for this document.)")
            } else {
                retrieved.evidence.forEach { ev ->
                    val cid = "S${nextSourceIdx++}"
                    allCitations += SourceCitation(
                        citationId = cid,
                        documentId = docId,
                        documentTitle = title,
                        documentRevisionId = ev.chunk.documentRevisionId,
                        stablePageId = null,
                        pageIndex = ev.chunk.primaryPageIndex,
                        chunkId = ev.chunk.chunkId,
                        documentAnchorId = ev.chunk.sourceTextAnchorId,
                        quotedText = ev.chunk.text,
                        quoteHash = ev.chunk.contentHash,
                        textStartOffset = ev.chunk.textStartOffset,
                        textEndOffset = ev.chunk.textEndOffset,
                        geometry = emptyList(),
                        retrievalScore = ev.finalScore,
                        verificationStatus = ClaimEvidenceStatus.PARTIALLY_SUPPORTED,
                    )
                    perDocPromptBlocks.appendLine(
                        PromptInjectionGuard.frameUntrustedPassage(
                            sourceId = cid,
                            documentTitle = title,
                            pageLabel = "p.${ev.chunk.primaryPageIndex + 1}",
                            rawText = ev.chunk.text,
                            maxChars = 1_200,
                        ),
                    )
                }
            }
        }

        val allowedIds = allCitations.map { it.citationId }.toSet()
        val systemPrompt = buildString {
            appendLine("You compare academic documents strictly from provided <SOURCE_DATA> blocks.")
            appendLine(PromptInjectionGuard.UNTRUSTED_DATA_SYSTEM_RULE)
            appendLine("Return ONLY valid JSON with shape:")
            appendLine("""{"documents":{"<docId>":{"<DimensionKey>":{"value":"...","established":true|false,"citations":["S1"]}}},"synthesis":"..."}""")
            appendLine("CRITICAL: If a document's passages do NOT explicitly state a dimension (e.g. SampleSize or Methodology), set \"established\": false and \"value\": \"Not established in retrieved passages\" with \"citations\": []. NEVER invent data.")
        }
        val userPrompt = buildString {
            appendLine("Dimensions: ${dimensions.joinToString(", ") { it.key }}")
            appendLine(perDocPromptBlocks.toString())
        }

        val reqHash = RequestHasher.hash("compare", uniqueDocs.joinToString(","), dimensions.joinToString(","))
        val res = route.provider.complete(
            AIInferenceRequest(
                requestType = AIRequestType.DOCUMENT_COMPARISON,
                providerId = route.provider.providerId,
                modelId = route.modelId,
                systemPrompt = systemPrompt,
                userContent = userPrompt,
                maxOutputTokens = prefs.maxOutputTokens.coerceIn(512, 4096),
                temperature = 0.1,
                requestHash = reqHash,
                contextHash = RequestHasher.hash(userPrompt),
                responseFormat = StructuredOutputSpec("document_comparison", requireJsonObject = true),
            ),
        )
        return when (res) {
            is AppResult.Err -> {
                recordMetric(route.provider.providerId, route.modelId ?: "auto", AiTaskType.RESEARCH_COMPARISON, started, null, null, res.error)
                res
            }
            is AppResult.Ok -> {
                val resp = res.value
                recordMetric(route.provider.providerId, resp.modelId, AiTaskType.RESEARCH_COMPARISON, started, resp.usage?.promptTokens, resp.usage?.completionTokens, null)
                val parsedObj = when (val p = PromptInjectionGuard.parseAndValidateJsonObject(resp.text, setOf("documents"))) {
                    is AppResult.Ok -> p.value
                    is AppResult.Err -> return p
                }
                val docsNode = runCatching { parsedObj["documents"]?.jsonObject }.getOrNull()
                for (docId in uniqueDocs) {
                    val docFields = runCatching { docsNode?.get(docId)?.jsonObject }.getOrNull()
                    for (dim in dimensions) {
                        val fieldObj = runCatching { docFields?.get(dim.key)?.jsonObject }.getOrNull()
                        val rawVal = (fieldObj?.get("value") as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                        val rawEstablished = (fieldObj?.get("established") as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull() ?: false
                        val rawCites = runCatching {
                            fieldObj?.get("citations")?.jsonArray
                                ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                                ?.filter { it in allowedIds }
                                ?.distinct()
                        }.getOrNull().orEmpty()

                        val verifiedEstablished = rawEstablished && rawCites.isNotEmpty() && rawVal.isNotBlank()
                        val finalValue = if (verifiedEstablished) {
                            PromptInjectionGuard.sanitizeModelMarkdown(rawVal, maxChars = 600)
                        } else {
                            NOT_ESTABLISHED_LABEL
                        }
                        cells[docId to dim] = ComparisonCell(
                            documentId = docId,
                            dimension = dim,
                            value = finalValue,
                            established = verifiedEstablished,
                            citationIds = if (verifiedEstablished) rawCites else emptyList(),
                        )
                    }
                }
                val synthesis = PromptInjectionGuard.sanitizeModelMarkdown(
                    (parsedObj["synthesis"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
                    maxChars = 4_000,
                )
                AppResult.Ok(
                    DocumentComparisonReport(
                        documentIds = uniqueDocs,
                        documentTitles = titles,
                        cells = cells,
                        citations = allCitations,
                        synthesisNotes = synthesis,
                        providerId = route.provider.providerId,
                        modelId = resp.modelId,
                        latencyMillis = (timeProvider.nowMillis() - started).coerceAtLeast(0L),
                    ),
                )
            }
        }
    }

    /**
     * Hierarchy-aware long-document summarization (Master Prompt §28):
     * Groups indexed chunks by section/heading, summarizes bounded section batches first,
     * then synthesizes a final source-grounded summary preserving limitations and uncertainty.
     */
    suspend fun summarizeDocumentHierarchically(
        documentId: String,
        style: SummaryOutputStyle = SummaryOutputStyle.ACADEMIC,
        explicitConsent: Boolean = false,
    ): AppResult<HierarchicalSummaryResult> {
        val doc = database.documentDao().getById(documentId)
            ?: return AppResult.Err(AppError.NotFound("Document not found: $documentId"))
        val chunks = database.researchRagDao().chunksForDocument(documentId)
            .filter { it.sourceType == "PDF_TEXT" || it.sourceType == "OCR_TEXT" }
        if (chunks.isEmpty()) {
            return AppResult.Err(AppError.FeatureUnavailable("Index this PDF locally before generating a hierarchical document summary."))
        }
        val prefs = preferencesStore.preferences.first().ai
        val route = when (
            val r = taskRouter.resolveCandidates(
                TaskRoutingRequest(AiTaskType.DOCUMENT_SUMMARIZATION, AICapability.TEXT_GENERATION),
            )
        ) {
            is AppResult.Ok -> r.value.first()
            is AppResult.Err -> return r
        }
        if (!route.provider.isLocalProvider && !explicitConsent && !prefs.rememberConsent) {
            return AppResult.Err(AppError.FeatureUnavailable("Explicit consent is required before sending document sections to a remote provider."))
        }

        val started = timeProvider.nowMillis()
        val sections = chunks.groupBy { it.sectionId ?: "page-group-${it.primaryPageIndex / 3}" }
            .entries
            .take(MAX_SECTIONS_TO_SUMMARIZE)

        val citations = mutableListOf<SourceCitation>()
        val sectionSummaries = mutableListOf<SectionSummaryItem>()
        var nextId = 1
        var resolvedModelId = route.modelId ?: "auto"

        val styleRule = when (style) {
            SummaryOutputStyle.CONCISE -> "Write concise bullet points."
            SummaryOutputStyle.DETAILED -> "Write a detailed structured summary preserving nuances."
            SummaryOutputStyle.ACADEMIC -> "Use formal academic prose preserving qualifiers, methodology, and limitations."
            SummaryOutputStyle.BEGINNER_FRIENDLY -> "Explain clearly for a student without fabricating missing facts."
            SummaryOutputStyle.TURKISH -> "Write the summary in clear academic Turkish while preserving limitations."
            SummaryOutputStyle.ENGLISH -> "Write the summary in clear academic English while preserving limitations."
        }

        for ((sectionKey, secChunks) in sections) {
            val boundedChunks = secChunks.take(3)
            val sectionSourceIds = mutableListOf<String>()
            val sectionPrompt = StringBuilder()
            boundedChunks.forEach { chk ->
                val cid = "S${nextId++}"
                sectionSourceIds += cid
                citations += SourceCitation(
                    citationId = cid,
                    documentId = documentId,
                    documentTitle = doc.title,
                    documentRevisionId = chk.documentRevisionId,
                    stablePageId = null,
                    pageIndex = chk.primaryPageIndex,
                    chunkId = chk.chunkId,
                    documentAnchorId = chk.sourceTextAnchorId,
                    quotedText = chk.text,
                    quoteHash = chk.contentHash,
                    textStartOffset = chk.textStartOffset,
                    textEndOffset = chk.textEndOffset,
                    geometry = emptyList(),
                    retrievalScore = 1.0,
                    verificationStatus = ClaimEvidenceStatus.PARTIALLY_SUPPORTED,
                )
                sectionPrompt.appendLine(
                    PromptInjectionGuard.frameUntrustedPassage(cid, doc.title, "p.${chk.primaryPageIndex + 1}", chk.text, maxChars = 1_500),
                )
            }

            val secResp = route.provider.complete(
                AIInferenceRequest(
                    requestType = AIRequestType.SUMMARIZATION,
                    providerId = route.provider.providerId,
                    modelId = route.modelId,
                    systemPrompt = "Summarize this academic section strictly from <SOURCE_DATA>. Preserve qualifiers and limitations. Cite ${sectionSourceIds.joinToString(", ") { "[$it]" }}. $styleRule\n${PromptInjectionGuard.UNTRUSTED_DATA_SYSTEM_RULE}",
                    userContent = sectionPrompt.toString(),
                    maxOutputTokens = 320,
                    temperature = 0.2,
                    requestHash = RequestHasher.hash("sec-sum", documentId, sectionKey, style.name),
                    contextHash = RequestHasher.hash(sectionPrompt.toString()),
                ),
            )
            when (secResp) {
                is AppResult.Err -> return secResp
                is AppResult.Ok -> {
                    resolvedModelId = secResp.value.modelId
                    val verified = AcademicCitationEngine.verifyAndBuildGroundedAnswer(
                        rawAnswer = secResp.value.text,
                        mode = AnswerGroundingMode.SOURCE_GROUNDED,
                        allowedSources = citations,
                        providerId = route.provider.providerId,
                        modelId = resolvedModelId,
                        latencyMillis = secResp.value.latencyMillis,
                    )
                    val headingLabel = boundedChunks.firstOrNull()?.headingPathJson
                        ?.removePrefix("[")?.removeSuffix("]")?.replace("\"", "")
                        ?.takeIf { it.isNotBlank() }
                        ?: "Pages ${boundedChunks.first().primaryPageIndex + 1}–${boundedChunks.last().primaryPageIndex + 1}"
                    sectionSummaries += SectionSummaryItem(
                        sectionTitle = headingLabel,
                        summary = verified.answerText,
                        citationIds = verified.citations.map { it.citationId },
                    )
                }
            }
        }

        // Synthesis pass over bounded section summaries
        val synthInput = sectionSummaries.joinToString("\n\n") { "### ${it.sectionTitle}\n${it.summary}" }
        val synthResp = route.provider.complete(
            AIInferenceRequest(
                requestType = AIRequestType.SUMMARIZATION,
                providerId = route.provider.providerId,
                modelId = route.modelId,
                systemPrompt = "Synthesize these section summaries into a cohesive document summary while preserving all [S#] citations, qualifiers, and limitations. Never invent new citation IDs. $styleRule",
                userContent = synthInput,
                maxOutputTokens = prefs.maxOutputTokens.coerceIn(384, 2048),
                temperature = 0.2,
                requestHash = RequestHasher.hash("doc-synth", documentId, style.name),
                contextHash = RequestHasher.hash(synthInput),
            ),
        )
        return when (synthResp) {
            is AppResult.Err -> synthResp
            is AppResult.Ok -> {
                val verifiedSynth = AcademicCitationEngine.verifyAndBuildGroundedAnswer(
                    rawAnswer = synthResp.value.text,
                    mode = AnswerGroundingMode.SOURCE_GROUNDED,
                    allowedSources = citations,
                    providerId = route.provider.providerId,
                    modelId = synthResp.value.modelId,
                    latencyMillis = (timeProvider.nowMillis() - started).coerceAtLeast(0L),
                )
                recordMetric(
                    route.provider.providerId,
                    synthResp.value.modelId,
                    AiTaskType.DOCUMENT_SUMMARIZATION,
                    started,
                    synthResp.value.usage?.promptTokens,
                    synthResp.value.usage?.completionTokens,
                    null,
                )
                AppResult.Ok(
                    HierarchicalSummaryResult(
                        documentId = documentId,
                        documentTitle = doc.title,
                        style = style,
                        sectionSummaries = sectionSummaries,
                        finalSynthesis = verifiedSynth.answerText,
                        citations = verifiedSynth.citations,
                        providerId = route.provider.providerId,
                        modelId = synthResp.value.modelId,
                        latencyMillis = (timeProvider.nowMillis() - started).coerceAtLeast(0L),
                    ),
                )
            }
        }
    }

    private suspend fun recordMetric(
        providerId: String,
        modelId: String,
        task: AiTaskType,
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
                taskType = task.name,
                requestDurationMs = (now - startedAt).coerceAtLeast(0L),
                inputTokens = inputTokens,
                outputTokens = outputTokens,
                errorType = error?.let { it::class.simpleName },
                cancelled = error is AppError.Cancelled,
                createdAt = now,
            ),
        )
    }

    companion object {
        const val NOT_ESTABLISHED_LABEL = "Not established in retrieved passages"
        private const val MAX_SECTIONS_TO_SUMMARIZE = 6
    }
}
