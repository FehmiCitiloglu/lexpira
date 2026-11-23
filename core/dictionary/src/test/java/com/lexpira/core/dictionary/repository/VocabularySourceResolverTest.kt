package com.lexpira.core.dictionary.repository

import androidx.room.Room
import com.lexpira.core.annotation.anchor.AnchorBuilder
import com.lexpira.core.annotation.anchor.SelectedPageSegment
import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.model.AnnotationId
import com.lexpira.core.annotation.model.AnnotationPayload
import com.lexpira.core.annotation.model.AnnotationType
import com.lexpira.core.annotation.model.ExtractionMethod
import com.lexpira.core.annotation.model.NoteType
import com.lexpira.core.annotation.model.TextQuad
import com.lexpira.core.annotation.repository.impl.DefaultAnnotationRepository
import com.lexpira.core.annotation.repository.impl.ResearchIndexer
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.DocumentEntity
import com.lexpira.core.database.entity.LearningNoteEntity
import com.lexpira.core.dictionary.domain.LexicalProvenance
import com.lexpira.core.dictionary.domain.Pronunciation
import com.lexpira.core.dictionary.domain.SenseId
import com.lexpira.core.dictionary.domain.VocabularyCapture
import com.lexpira.core.dictionary.extraction.FakeTextSelectionProvider
import com.lexpira.core.dictionary.morphology.DefaultWordNormalizer
import com.lexpira.core.document.DocumentId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VocabularySourceResolverTest {

    private lateinit var db: LexpiraDatabase
    private lateinit var vocabRepo: RoomVocabularyCaptureRepository
    private lateinit var annotationRepo: DefaultAnnotationRepository
    private lateinit var resolver: VocabularySourceResolver

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), LexpiraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val indexer = ResearchIndexer(db.researchFtsDao(), db.documentDao())
        vocabRepo = RoomVocabularyCaptureRepository(db, DefaultWordNormalizer(), indexer)
        annotationRepo = DefaultAnnotationRepository(db, db.annotationDao(), db.tagDao(), indexer)
        resolver = VocabularySourceResolver(
            db = db,
            annotations = annotationRepo,
            normalizer = DefaultWordNormalizer(),
            time = object : TimeProvider { override fun nowMillis(): Long = 500L },
        )
        db.documentDao().upsert(
            DocumentEntity("doc-1", "Paper", "content://p", "COPIED", "p.pdf", 10, 5, "application/pdf", "h1", 0, 1, 1),
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `resolves source quad via learning_notes documentAnchorId even after vocabulary_captures row is deleted`() = runBlocking {
        val anchor = AnchorBuilder({ "anchor-sel" }, { 100L }).build(
            DocumentId("doc-1"),
            0,
            listOf(
                SelectedPageSegment(
                    0,
                    "Mitosis produces identical daughter cells.",
                    0,
                    7,
                    listOf(TextQuad(12f, 34f, 68f, 46f)),
                    "",
                    " produces identical daughter cells.",
                ),
            ),
            ExtractionMethod.USER_SELECTED_REGION,
        )
        val capture = VocabularyCapture(
            id = "cap-mitosis",
            surfaceForm = "Mitosis",
            lemma = "mitosis",
            sourceLanguage = "en",
            targetLanguage = "tr",
            selectedSenseId = SenseId("bio-1"),
            contextualMeaning = "mitoz bölünme",
            sourceSentence = "Mitosis produces identical daughter cells.",
            translatedSentence = null,
            documentId = "doc-1",
            documentRevision = 0,
            pageIndex = 0,
            documentAnchorId = null,
            alternativeMeanings = emptyList(),
            selectedSynonyms = emptyList(),
            pronunciation = Pronunciation("maɪˈtoʊsɪs"),
            providerProvenance = listOf(LexicalProvenance.UserAuthored(100L)),
            savedAt = 100L,
        )
        val savedCapture = vocabRepo.saveWithAnchor(capture, anchor).getOrNull()!!

        // Persist corresponding LearningNote pointing at the saved anchor, then delete legacy capture row.
        db.learningNoteDao().upsert(
            LearningNoteEntity(
                noteId = "note-mitosis",
                sourceVocabularyCaptureId = savedCapture.id,
                lemma = "mitosis",
                normalizedLemma = "mitosis",
                surfaceForm = "Mitosis",
                sourceLanguage = "en",
                targetLanguage = "tr",
                partOfSpeech = null,
                lexicalSenseId = null,
                contextualMeaning = "mitoz bölünme",
                alternativeMeaningsJson = "[]",
                synonymsJson = "[]",
                sourceSentence = "Mitosis produces identical daughter cells.",
                translatedSentence = null,
                additionalExamplesJson = "[]",
                grammarNote = null,
                pronunciationIpa = null,
                pronunciationMetadataJson = "{}",
                documentId = "doc-1",
                documentTitleSnapshot = "Paper",
                documentRevision = 0,
                documentAnchorId = savedCapture.documentAnchorId,
                pageIndex = 0,
                academicDomain = null,
                tagsJson = "[]",
                providerProvenanceJson = "[]",
                userEditedFieldsJson = "[]",
                extractionMethod = "USER_SELECTION",
                createdAt = 100L,
                updatedAt = 100L,
                schemaVersion = 2,
                noteKind = "VOCABULARY",
            ),
        )
        vocabRepo.delete(savedCapture.id)

        // Resolve using the learning note id directly even though legacy capture row was deleted!
        val resolvedByNoteId = resolver.resolve(
            id = "note-mitosis",
            documentId = "doc-1",
            pages = 5,
            text = FakeTextSelectionProvider(mapOf(0 to "Mitosis produces identical daughter cells.")),
        )
        assertNotNull(resolvedByNoteId)
        assertFalse(resolvedByNoteId!!.needsRepair)
        assertEquals(34f, resolvedByNoteId.quad!!.top)
    }

    @Test
    fun `resolves source quad via learning_notes sourceAnnotationId for conceptual cards from research notes`() = runBlocking {
        val anchor = AnchorBuilder({ "anchor-concept" }, { 200L }).build(
            DocumentId("doc-1"),
            0,
            listOf(
                SelectedPageSegment(
                    2,
                    "Residual connections prevent degradation.",
                    0,
                    20,
                    listOf(TextQuad(15f, 88f, 140f, 102f)),
                    "",
                    " prevent degradation.",
                ),
            ),
            ExtractionMethod.USER_SELECTED_REGION,
        )
        val ann = Annotation(
            id = AnnotationId("ann-resnet"),
            documentId = DocumentId("doc-1"),
            documentRevision = 0,
            type = AnnotationType.RESEARCH_REFERENCE,
            anchors = listOf(anchor),
            authorLocalId = "local",
            colorArgb = 0xFFFFD54FL,
            opacity = 1f,
            title = "ResNet",
            content = "Skip connections ease gradient flow.",
            payload = AnnotationPayload.ResearchNote(noteType = NoteType.GENERAL),
            createdAt = 200L,
            updatedAt = 200L,
            deletedAt = null,
        )
        annotationRepo.upsert(ann)

        db.learningNoteDao().upsert(
            LearningNoteEntity(
                noteId = "note-resnet",
                sourceVocabularyCaptureId = null,
                lemma = "Residual connections",
                normalizedLemma = "residual connections",
                surfaceForm = "Residual connections",
                sourceLanguage = "en",
                targetLanguage = "en",
                partOfSpeech = null,
                lexicalSenseId = null,
                contextualMeaning = "Skip connections ease gradient flow.",
                alternativeMeaningsJson = "[]",
                synonymsJson = "[]",
                sourceSentence = "Residual connections prevent degradation.",
                translatedSentence = null,
                additionalExamplesJson = "[]",
                grammarNote = null,
                pronunciationIpa = null,
                pronunciationMetadataJson = "{}",
                documentId = "doc-1",
                documentTitleSnapshot = "Paper",
                documentRevision = 0,
                documentAnchorId = null,
                pageIndex = 2,
                academicDomain = null,
                tagsJson = "[]",
                providerProvenanceJson = "[]",
                userEditedFieldsJson = "[]",
                extractionMethod = "USER_SELECTION",
                createdAt = 200L,
                updatedAt = 200L,
                schemaVersion = 2,
                noteKind = "CONCEPT_QA",
                promptFront = "Why do residual connections help deep networks?",
                answerBack = "Skip connections ease gradient flow.",
                sourceAnnotationId = "ann-resnet",
            ),
        )

        val resolved = resolver.resolve(
            id = "note-resnet",
            documentId = "doc-1",
            pages = 5,
            text = FakeTextSelectionProvider(mapOf(2 to "Residual connections prevent degradation.")),
        )
        assertNotNull(resolved)
        assertEquals(2, resolved!!.page)
        assertFalse(resolved.needsRepair)
        assertEquals(88f, resolved.quad!!.top)
    }
}
