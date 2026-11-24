package com.lexpira.core.ai.domain.research

import com.lexpira.core.ai.api.AICapability
import com.lexpira.core.ai.api.AIInferenceRequest
import com.lexpira.core.ai.api.AIRequestType
import com.lexpira.core.ai.api.StructuredOutputSpec
import com.lexpira.core.ai.api.TaskRouter
import com.lexpira.core.ai.api.TaskRoutingRequest
import com.lexpira.core.ai.domain.RequestHasher
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.common.preferences.AiTaskType
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.ConceptOccurrenceEntity
import com.lexpira.core.database.entity.ResearchConceptEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class ConceptWithOccurrences(
    val concept: ResearchConceptEntity,
    val occurrences: List<ConceptOccurrenceEntity>,
)

/**
 * Lightweight, source-backed semantic knowledge layer (Master Prompt §26 & §27).
 *
 * - Distinguishes user-confirmed concepts from AI-inferred unreviewed candidates.
 * - Every occurrence points back to concrete document/chunk/note evidence quotes.
 * - Works offline via deterministic academic term extraction AND optionally via AI `KNOWLEDGE_EXTRACTION`.
 */
@Singleton
class ResearchConceptService @Inject constructor(
    private val database: LexpiraDatabase,
    private val taskRouter: TaskRouter,
    private val preferencesStore: UserPreferenceSource,
    private val timeProvider: TimeProvider,
) {

    fun observeConcepts(): Flow<List<ResearchConceptEntity>> =
        database.researchRagDao().observeAllConcepts()

    suspend fun allConceptsWithOccurrences(): List<ConceptWithOccurrences> {
        val concepts = database.researchRagDao().allConcepts()
        return concepts.map { concept ->
            ConceptWithOccurrences(
                concept = concept,
                occurrences = database.researchRagDao().occurrencesForConcept(concept.conceptId),
            )
        }
    }

    suspend fun confirmConcept(conceptId: String) {
        val existing = database.researchRagDao().conceptById(conceptId) ?: return
        database.researchRagDao().updateConcept(
            existing.copy(reviewStatus = "CONFIRMED", updatedAt = timeProvider.nowMillis()),
        )
    }

    suspend fun rejectConcept(conceptId: String) {
        val existing = database.researchRagDao().conceptById(conceptId) ?: return
        database.researchRagDao().updateConcept(
            existing.copy(reviewStatus = "REJECTED", updatedAt = timeProvider.nowMillis()),
        )
    }

    suspend fun deleteConcept(conceptId: String) {
        database.researchRagDao().deleteConcept(conceptId)
    }

    /**
     * Extracts source-backed concepts from a document's indexed chunks (or notes)
     * using AI `KNOWLEDGE_EXTRACTION` when approved, or falls back to local extraction.
     * All AI-inferred concepts are saved with `reviewStatus = "UNREVIEWED"` and `confirmedByUser = false`.
     */
    suspend fun extractConceptsForDocument(
        documentId: String,
        useAiWhenAvailable: Boolean = true,
        explicitConsent: Boolean = false,
    ): AppResult<List<ConceptWithOccurrences>> {
        val chunks = database.researchRagDao().chunksForDocument(documentId)
        if (chunks.isEmpty()) {
            return AppResult.Err(AppError.NotFound("No indexed chunks found for document '$documentId'."))
        }
        val doc = database.documentDao().getById(documentId)
        val domainHint = database.documentMetadataDao().getByDocumentId(documentId)?.domainHint

        if (useAiWhenAvailable) {
            val prefs = preferencesStore.preferences.first().ai
            val routed = taskRouter.resolveCandidates(
                TaskRoutingRequest(AiTaskType.KNOWLEDGE_EXTRACTION, AICapability.TEXT_GENERATION),
            )
            val route = (routed as? AppResult.Ok)?.value?.firstOrNull()
            if (route != null && (route.provider.isLocalProvider || explicitConsent || prefs.rememberConsent)) {
                val sampleChunks = chunks.take(6)
                val bySourceId = sampleChunks.mapIndexed { idx, chk -> "S${idx + 1}" to chk }.toMap()
                val prompt = buildString {
                    appendLine("Extract 3 to 8 key academic concepts strictly from <SOURCE_DATA>.")
                    bySourceId.forEach { (sid, chk) ->
                        appendLine(
                            PromptInjectionGuard.frameUntrustedPassage(
                                sourceId = sid,
                                documentTitle = doc?.title ?: documentId,
                                pageLabel = "p.${chk.primaryPageIndex + 1}",
                                rawText = chk.text,
                                maxChars = 1_100,
                            ),
                        )
                    }
                }
                val res = route.provider.complete(
                    AIInferenceRequest(
                        requestType = AIRequestType.KNOWLEDGE_EXTRACTION,
                        providerId = route.provider.providerId,
                        modelId = route.modelId,
                        systemPrompt = """${PromptInjectionGuard.UNTRUSTED_DATA_SYSTEM_RULE}
Return ONLY JSON: {"concepts":[{"name":"...","description":"...","relation":"DEFINES|MENTIONS|EXPLAINS|SUPPORTS|CONTRADICTS","sourceId":"S1","quote":"verbatim snippet"}]}""",
                        userContent = prompt,
                        maxOutputTokens = 768,
                        temperature = 0.1,
                        requestHash = RequestHasher.hash("concepts", documentId),
                        contextHash = RequestHasher.hash(prompt),
                        responseFormat = StructuredOutputSpec("concepts", requireJsonObject = true),
                    ),
                )
                if (res is AppResult.Ok) {
                    val parsed = PromptInjectionGuard.parseAndValidateJsonObject(res.value.text, setOf("concepts"))
                    if (parsed is AppResult.Ok) {
                        val saved = persistAiConcepts(
                            parsedObj = parsed.value,
                            bySourceId = bySourceId,
                            documentId = documentId,
                            domainHint = domainHint,
                            provenance = "${route.provider.providerId}/${res.value.modelId}",
                        )
                        if (saved.isNotEmpty()) return AppResult.Ok(saved)
                    }
                }
            }
        }

        // Offline deterministic fallback: extract recurring capitalized academic phrases with source quotes
        return AppResult.Ok(extractOfflineHeuristicConcepts(documentId, domainHint, chunks))
    }

    private suspend fun persistAiConcepts(
        parsedObj: kotlinx.serialization.json.JsonObject,
        bySourceId: Map<String, com.lexpira.core.database.entity.ResearchChunkEntity>,
        documentId: String,
        domainHint: String?,
        provenance: String,
    ): List<ConceptWithOccurrences> {
        val now = timeProvider.nowMillis()
        val arr = runCatching { parsedObj["concepts"]?.jsonArray }.getOrNull() ?: return emptyList()
        val results = mutableListOf<ConceptWithOccurrences>()

        for (elem in arr) {
            val obj = runCatching { elem.jsonObject }.getOrNull() ?: continue
            val name = (obj["name"] as? JsonPrimitive)?.contentOrNull?.trim()?.take(80) ?: continue
            if (name.length < 3) continue
            val sourceId = (obj["sourceId"] as? JsonPrimitive)?.contentOrNull?.trim() ?: continue
            val chunk = bySourceId[sourceId] ?: continue // Reject concepts without valid source ID
            val description = (obj["description"] as? JsonPrimitive)?.contentOrNull?.trim()?.take(300)
            val relation = (obj["relation"] as? JsonPrimitive)?.contentOrNull?.uppercase(Locale.ROOT)
                ?.takeIf { it in ALLOWED_RELATIONS } ?: "MENTIONS"
            val quote = (obj["quote"] as? JsonPrimitive)?.contentOrNull?.trim()?.take(300)
                ?.takeIf { it.isNotEmpty() } ?: chunk.text.take(200)

            val concept = upsertConceptRow(
                canonicalName = name,
                description = description,
                domainHint = domainHint,
                extractionMethod = "AI_EXTRACTED",
                provenance = provenance,
                now = now,
            )
            val occ = ConceptOccurrenceEntity(
                occurrenceId = "occ-${UUID.randomUUID()}",
                conceptId = concept.conceptId,
                documentId = documentId,
                documentRevisionId = chunk.documentRevisionId,
                stablePageId = null,
                pageIndex = chunk.primaryPageIndex,
                chunkId = chunk.chunkId,
                annotationId = chunk.sourceEntityId?.takeIf { chunk.sourceType != "PDF_TEXT" && chunk.sourceType != "OCR_TEXT" },
                relationType = relation,
                evidenceQuote = quote,
                confidence = null,
                extractionMethod = "AI_EXTRACTED",
                modelProvenance = provenance,
                confirmedByUser = false,
                createdAt = now,
            )
            database.researchRagDao().upsertOccurrences(listOf(occ))
            results += ConceptWithOccurrences(concept, database.researchRagDao().occurrencesForConcept(concept.conceptId))
        }
        return results
    }

    private suspend fun extractOfflineHeuristicConcepts(
        documentId: String,
        domainHint: String?,
        chunks: List<com.lexpira.core.database.entity.ResearchChunkEntity>,
    ): List<ConceptWithOccurrences> {
        val now = timeProvider.nowMillis()
        val phraseRegex = Regex("\\b([A-ZÇĞİÖŞÜ][a-zçğıöşü]{2,}(?:\\s+[A-ZÇĞİÖŞÜ][a-zçğıöşü]{2,}){1,2})\\b")
        val counts = LinkedHashMap<String, Pair<Int, com.lexpira.core.database.entity.ResearchChunkEntity>>()
        chunks.forEach { chk ->
            phraseRegex.findAll(chk.text).forEach { m ->
                val phrase = m.groupValues[1].trim()
                val prev = counts[phrase]
                counts[phrase] = ((prev?.first ?: 0) + 1) to (prev?.second ?: chk)
            }
        }
        val top = counts.entries.sortedByDescending { it.value.first }.take(6)
        return top.map { (phrase, pair) ->
            val chunk = pair.second
            val concept = upsertConceptRow(
                canonicalName = phrase,
                description = null,
                domainHint = domainHint,
                extractionMethod = "LOCAL_HEURISTIC",
                provenance = null,
                now = now,
            )
            val occ = ConceptOccurrenceEntity(
                occurrenceId = "occ-${UUID.randomUUID()}",
                conceptId = concept.conceptId,
                documentId = documentId,
                documentRevisionId = chunk.documentRevisionId,
                stablePageId = null,
                pageIndex = chunk.primaryPageIndex,
                chunkId = chunk.chunkId,
                annotationId = null,
                relationType = "MENTIONS",
                evidenceQuote = chunk.text.take(220),
                confidence = null,
                extractionMethod = "LOCAL_HEURISTIC",
                modelProvenance = null,
                confirmedByUser = false,
                createdAt = now,
            )
            database.researchRagDao().upsertOccurrences(listOf(occ))
            ConceptWithOccurrences(concept, database.researchRagDao().occurrencesForConcept(concept.conceptId))
        }
    }

    private suspend fun upsertConceptRow(
        canonicalName: String,
        description: String?,
        domainHint: String?,
        extractionMethod: String,
        provenance: String?,
        now: Long,
    ): ResearchConceptEntity {
        val normalized = canonicalName.trim().lowercase(Locale.ROOT)
        val existing = database.researchRagDao().conceptByNormalizedName(normalized)
        if (existing != null) return existing
        val entity = ResearchConceptEntity(
            conceptId = "con-${UUID.randomUUID()}",
            canonicalName = canonicalName.trim(),
            normalizedName = normalized,
            description = description,
            domainHint = domainHint,
            extractionMethod = extractionMethod,
            modelProvenance = provenance,
            reviewStatus = "UNREVIEWED",
            createdAt = now,
            updatedAt = now,
        )
        database.researchRagDao().insertConcept(entity)
        return entity
    }

    companion object {
        private val ALLOWED_RELATIONS = setOf(
            "SUPPORTS", "CONTRADICTS", "DEFINES", "EXPLAINS", "RELATED_TO", "DERIVED_FROM", "MENTIONS",
        )
    }
}
