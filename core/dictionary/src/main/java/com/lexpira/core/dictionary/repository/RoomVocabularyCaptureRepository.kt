package com.lexpira.core.dictionary.repository

import androidx.room.withTransaction
import com.lexpira.core.annotation.model.*
import com.lexpira.core.annotation.repository.impl.AnnotationMappers
import com.lexpira.core.annotation.repository.impl.ResearchIndexer
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.VocabularyCaptureEntity
import com.lexpira.core.dictionary.domain.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/** Each capture is an immutable occurrence. Its optional source anchor is committed
 * in the same transaction, owned by a research reference rather than a dangling id. */
@Singleton
class RoomVocabularyCaptureRepository @Inject constructor(
    private val db: LexpiraDatabase,
    private val normalizer: WordNormalizer,
    private val indexer: ResearchIndexer,
) : VocabularyCaptureRepository {
    private val dao get() = db.vocabularyDao()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val mappers = AnnotationMappers()

    override suspend fun save(capture: VocabularyCapture): AppResult<VocabularyCapture> =
        saveWithAnchor(capture, null)

    suspend fun saveWithAnchor(
        capture: VocabularyCapture,
        anchor: DocumentTextAnchor?,
    ): AppResult<VocabularyCapture> = storageResult {
        require(capture.id.isNotBlank() && capture.lemma.isNotBlank() && capture.surfaceForm.isNotBlank())
        require(capture.documentId.isNotBlank() && capture.pageIndex >= 0)
        require(capture.contextualMeaning.isNotBlank())
        require(capture.schemaVersion == VocabularyCapture.CURRENT_SCHEMA_VERSION)
        require(anchor == null || (anchor.documentId.value == capture.documentId &&
            anchor.documentRevision == capture.documentRevision && anchor.startPageIndex == capture.pageIndex))
        val ownedAnchor = anchor?.copy(id = AnchorId("vocabulary-anchor-${capture.id}"))
        val saved = capture.copy(documentAnchorId = ownedAnchor?.id?.value ?: capture.documentAnchorId)
        db.withTransaction {
            if (ownedAnchor != null) {
                val reference = Annotation(
                    id = AnnotationId(referenceId(capture.id)), documentId = ownedAnchor.documentId,
                    documentRevision = capture.documentRevision, type = AnnotationType.RESEARCH_REFERENCE,
                    anchors = listOf(ownedAnchor), authorLocalId = "local", colorArgb = 0xFF5C6BC0,
                    opacity = 1f, title = "Vocabulary: ${capture.lemma}", content = capture.contextualMeaning,
                    payload = AnnotationPayload.None(), createdAt = capture.savedAt,
                    updatedAt = capture.savedAt, deletedAt = null,
                )
                // Insert the capture FIRST: a duplicate id must never modify its original anchor.
                dao.insert(toEntity(saved))
                db.annotationDao().upsertAnnotation(mappers.toEntity(reference))
                db.annotationDao().insertAnchors(listOf(mappers.toEntity(ownedAnchor, reference.id.value, 0)))
                indexer.indexAnnotation(reference)
            } else {
                saved.documentAnchorId?.let { id ->
                    val existing = db.annotationDao().anchorById(id)
                    require(existing?.documentId == capture.documentId) { "Source anchor is unavailable" }
                }
                dao.insert(toEntity(saved))
            }
        }
        saved
    }

    // The public query has no language argument; normalize with each row's language
    // so Turkish I/İ never receives English casing rules.
    override suspend fun forLemma(lemma: String) = all().filter {
        normalizer.normalize(it.lemma, it.sourceLanguage) == normalizer.normalize(lemma, it.sourceLanguage)
    }
    override suspend fun forDocument(documentId: String) = dao.forDocument(documentId).map(::toDomain)
    override suspend fun all() = dao.all().map(::toDomain)
    override fun observeAll() = dao.observeAll().map { rows -> rows.map(::toDomain) }
    override suspend fun delete(id: String): AppResult<Unit> = storageResult {
        // Keep the source reference in the notebook, where it can be managed independently.
        dao.delete(id)
    }

    private fun toEntity(c: VocabularyCapture) = VocabularyCaptureEntity(
        c.id, c.surfaceForm, c.lemma, normalizer.normalize(c.lemma, c.sourceLanguage),
        c.sourceLanguage, c.targetLanguage, c.selectedSenseId?.value, c.contextualMeaning,
        c.sourceSentence, c.translatedSentence, c.documentId, c.documentRevision, c.pageIndex,
        c.documentAnchorId, json.encodeToString(c.alternativeMeanings),
        json.encodeToString(c.selectedSynonyms), c.pronunciation?.ipa,
        json.encodeToString(c.providerProvenance), c.savedAt, c.schemaVersion,
    )
    private fun toDomain(e: VocabularyCaptureEntity) = VocabularyCapture(
        e.captureId, e.surfaceForm, e.lemma, e.sourceLanguage, e.targetLanguage,
        e.selectedSenseId?.let(::SenseId), e.contextualMeaning, e.sourceSentence,
        e.translatedSentence, e.documentId, e.documentRevision, e.pageIndex, e.documentAnchorId,
        json.decodeFromString(e.alternativeMeaningsJson), json.decodeFromString(e.selectedSynonymsJson),
        e.pronunciationIpa?.let { Pronunciation(it) }, json.decodeFromString(e.provenanceJson),
        e.savedAt, e.schemaVersion,
    )
    private suspend fun <T> storageResult(block: suspend () -> T): AppResult<T> = try {
        AppResult.ok(block())
    } catch (e: CancellationException) { throw e
    } catch (e: Exception) {
        AppResult.err(AppError.Storage("Could not save vocabulary data", e))
    }
    private fun referenceId(id: String) = "vocabulary-reference-$id"
}
