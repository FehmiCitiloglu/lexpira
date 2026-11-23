package com.lexpira.core.learning.interoperability

import androidx.room.Room
import com.lexpira.core.annotation.model.FigureExcerptId
import com.lexpira.core.annotation.repository.DefaultFigureExcerptRepository
import com.lexpira.core.common.AppResult
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.dictionary.morphology.DefaultWordNormalizer
import com.lexpira.core.learning.domain.CardType
import com.lexpira.core.learning.domain.ExportFormat
import com.lexpira.core.learning.domain.LearningDeck
import com.lexpira.core.learning.domain.LearningNote
import com.lexpira.core.learning.domain.LearningNoteKind
import com.lexpira.core.learning.domain.OcclusionRect
import com.lexpira.core.learning.domain.RoomCardTemplateRepository
import com.lexpira.core.learning.domain.RoomDeckRepository
import com.lexpira.core.learning.domain.RoomLearningNoteRepository
import com.lexpira.core.learning.domain.RoomLearningSettingsRepository
import com.lexpira.core.learning.domain.RoomStudyCardRepository
import com.lexpira.core.learning.interoperability.backup.DefaultDeckExportImportService
import com.lexpira.core.learning.interoperability.backup.LearningBackupService
import com.lexpira.core.learning.scheduler.FixedStudyDayClock
import com.lexpira.core.learning.scheduler.Fsrs6Scheduler
import com.lexpira.core.learning.templates.DefaultCardGenerationService
import kotlinx.coroutines.runBlocking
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
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ApkgCodecRoundTripTest {

    private lateinit var tempDir: File
    private lateinit var srcDb: LexpiraDatabase
    private lateinit var dstDb: LexpiraDatabase
    private lateinit var clock: FixedStudyDayClock
    private lateinit var scheduler: Fsrs6Scheduler

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("apkg-test").toFile()
        clock = FixedStudyDayClock(Instant.parse("2026-11-23T14:00:00Z"), ZoneId.of("UTC"))
        scheduler = Fsrs6Scheduler(randomUnitDouble = { 0.5 })
        srcDb = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), LexpiraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dstDb = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), LexpiraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        srcDb.close()
        dstDb.close()
        tempDir.deleteRecursively()
    }

    private fun buildService(db: LexpiraDatabase, excerptsDir: File): Pair<DefaultDeckExportImportService, DefaultFigureExcerptRepository> {
        val deckRepo = RoomDeckRepository(db, scheduler, clock)
        val templateRepo = RoomCardTemplateRepository(db, clock)
        val settingsRepo = RoomLearningSettingsRepository(db, clock)
        val gen = DefaultCardGenerationService()
        val backup = LearningBackupService(db, scheduler, deckRepo, templateRepo, settingsRepo, clock)
        val figRepo = DefaultFigureExcerptRepository(db.figureExcerptDao(), excerptsDir)
        val svc = DefaultDeckExportImportService(
            db = db,
            decks = deckRepo,
            templates = templateRepo,
            cardGenerator = gen,
            backupService = backup,
            clock = clock,
            figureExcerptRepository = figRepo,
            workDir = tempDir,
        )
        return svc to figRepo
    }

    @Test
    fun `APKG export and re-import round-trips all note kinds, unified tags, and Image Occlusion PNG media`() = runBlocking {
        val srcExcerpts = File(tempDir, "src-excerpts").apply { mkdirs() }
        val dstExcerpts = File(tempDir, "dst-excerpts").apply { mkdirs() }
        val (srcSvc, srcFigRepo) = buildService(srcDb, srcExcerpts)
        val (dstSvc, dstFigRepo) = buildService(dstDb, dstExcerpts)

        val srcDeckRepo = RoomDeckRepository(srcDb, scheduler, clock)
        val srcNoteRepo = RoomLearningNoteRepository(srcDb, DefaultWordNormalizer(), clock)
        val srcCardRepo = RoomStudyCardRepository(srcDb, clock)
        val srcTplRepo = RoomCardTemplateRepository(srcDb, clock)
        val (deck, preset) = srcDeckRepo.ensureDefaults()
        val templates = srcTplRepo.ensureDefaultTemplates()
        val gen = DefaultCardGenerationService()
        val now = clock.nowMillis()

        // Create a real minimal PNG excerpt file for Image Occlusion.
        val fakePng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3, 4)
        val excerpt = srcFigRepo.saveExcerpt(
            documentId = null,
            documentTitleSnapshot = "Neuroscience Atlas",
            pageIndex = 4,
            cropRect = null,
            pngBytes = fakePng,
            caption = "Cortical Layers",
            ocrText = null,
            createdAt = now,
        ).getOrNull()!!

        val notesToExport = listOf(
            LearningNote(
                id = "note-exp-concept",
                lemma = "What is gradient clipping?",
                normalizedLemma = "what is gradient clipping?",
                surfaceForm = "What is gradient clipping?",
                sourceLanguage = "en",
                targetLanguage = "en",
                contextualMeaning = "Bounding gradient norm to prevent exploding updates.",
                sourceSentence = "Gradient clipping stabilizes RNN training.",
                tags = listOf("deep-learning", "optimization"),
                createdAt = now,
                updatedAt = now,
                noteKind = LearningNoteKind.CONCEPT_QA,
                promptFront = "What is gradient clipping?",
                answerBack = "Bounding gradient norm to prevent exploding updates.",
            ),
            LearningNote(
                id = "note-exp-cloze",
                lemma = "Transformer Attention",
                normalizedLemma = "transformer attention",
                surfaceForm = "Transformer Attention",
                sourceLanguage = "en",
                targetLanguage = "en",
                contextualMeaning = "query · key",
                sourceSentence = "Attention computes compatibility between {{c1::query}} and {{c2::key::vector}}.",
                tags = listOf("transformers"),
                createdAt = now,
                updatedAt = now,
                noteKind = LearningNoteKind.PASSAGE_CLOZE,
                promptFront = "Attention computes compatibility between {{c1::query}} and {{c2::key::vector}}.",
                answerBack = "Scaled dot product",
            ),
            LearningNote(
                id = "note-exp-formula",
                lemma = "Bayes Theorem",
                normalizedLemma = "bayes theorem",
                surfaceForm = "Bayes Theorem",
                sourceLanguage = "en",
                targetLanguage = "en",
                contextualMeaning = "Posterior proportional to likelihood times prior",
                sourceSentence = "Bayesian inference rule",
                tags = listOf("probability"),
                createdAt = now,
                updatedAt = now,
                noteKind = LearningNoteKind.FORMULA,
                promptFront = "Write Bayes' theorem",
                answerBack = "Posterior proportional to likelihood times prior",
                formulaLatex = """P(A|B) = \frac{P(B|A)P(A)}{P(B)}""",
            ),
            LearningNote(
                id = "note-exp-io",
                lemma = "Cortical Layers",
                normalizedLemma = "cortical layers",
                surfaceForm = "Cortical Layers",
                sourceLanguage = "en",
                targetLanguage = "en",
                contextualMeaning = "Layer IV, Layer V",
                sourceSentence = "Neocortical laminar diagram",
                tags = listOf("neuroscience"),
                createdAt = now,
                updatedAt = now,
                noteKind = LearningNoteKind.IMAGE_OCCLUSION,
                promptFront = "Identify cortical layers",
                answerBack = "Layer IV and Layer V",
                imageExcerptId = excerpt.id.value,
                occlusionMasks = listOf(
                    OcclusionRect(id = "m1", x = 0.15f, y = 0.25f, width = 0.3f, height = 0.1f, label = "Layer IV"),
                    OcclusionRect(id = "m2", x = 0.15f, y = 0.55f, width = 0.3f, height = 0.1f, label = "Layer V"),
                ),
            ),
        )

        for (n in notesToExport) {
            srcNoteRepo.upsert(n)
            val cards = gen.generateCards(n, deck.id, templates, null, emptySet(), now).cards
            cards.forEach { srcCardRepo.createCardWithInitialState(it, preset.id) }
        }

        // Export to binary .apkg
        val exportedRes = srcSvc.export(ExportFormat.ANKI_APKG)
        assertTrue(exportedRes is AppResult.Ok)
        val exported = (exportedRes as AppResult.Ok).value
        assertEquals(4, exported.noteCount)
        assertTrue(exported.mediaCount >= 2) // PNG + SVG mask overlay
        val apkgBytes = exported.binaryContent
        assertNotNull(apkgBytes)
        assertTrue(apkgBytes!!.isNotEmpty())

        // Import into clean destination DB
        val importRes = dstSvc.importApkg(apkgBytes, LearningDeck.DEFAULT_DECK_ID)
        assertTrue("Expected Ok import, got $importRes", importRes is AppResult.Ok)
        val imported = (importRes as AppResult.Ok).value
        assertEquals(4, imported.importedNotes)
        assertEquals(0, imported.skippedDuplicates)
        assertTrue(imported.importedCards >= 6) // 1 concept + 2 cloze + 1 formula + 2 occlusion

        val dstNoteRepo = RoomLearningNoteRepository(dstDb, DefaultWordNormalizer(), clock)
        val dstNotes = dstNoteRepo.all()
        assertEquals(4, dstNotes.size)

        // Verify Image Occlusion restored PNG file & masks losslessly
        val ioNote = dstNotes.first { it.noteKind == LearningNoteKind.IMAGE_OCCLUSION }
        assertEquals(2, ioNote.occlusionMasks.size)
        assertNotNull(ioNote.imageExcerptId)
        val importedExcerpt = dstFigRepo.get(FigureExcerptId(ioNote.imageExcerptId!!))
        assertNotNull(importedExcerpt)
        val restoredFile = dstFigRepo.resolveImageFile(importedExcerpt!!)
        assertNotNull(restoredFile)
        assertTrue(restoredFile!!.readBytes().contentEquals(fakePng))

        // Verify Formula & Multi-Cloze & Unified tags restored
        val formulaNote = dstNotes.first { it.noteKind == LearningNoteKind.FORMULA }
        assertEquals("""P(A|B) = \frac{P(B|A)P(A)}{P(B)}""", formulaNote.formulaLatex)
        val clozeNote = dstNotes.first { it.noteKind == LearningNoteKind.PASSAGE_CLOZE }
        assertTrue(clozeNote.promptFront!!.contains("{{c1::query}}"))
        assertTrue("transformers" in clozeNote.tags)
        assertTrue(dstDb.tagDao().byNormalizedName("transformers") != null)

        // Re-importing the exact same .apkg skips all 4 duplicates cleanly
        val dupRes = dstSvc.importApkg(apkgBytes, LearningDeck.DEFAULT_DECK_ID).getOrNull()!!
        assertEquals(0, dupRes.importedNotes)
        assertEquals(4, dupRes.skippedDuplicates)
    }

    @Test
    fun `APKG importer rejects zip-slip path traversal entries`() = runBlocking {
        val dstExcerpts = File(tempDir, "zipslip-excerpts").apply { mkdirs() }
        val (dstSvc, _) = buildService(dstDb, dstExcerpts)

        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("../evil_escape.txt"))
            zos.write("malicious".toByteArray())
            zos.closeEntry()
        }

        val res = dstSvc.importApkg(baos.toByteArray(), LearningDeck.DEFAULT_DECK_ID)
        assertTrue("Zip-slip APKG must be rejected", res is AppResult.Err)
    }

    @Test
    fun `imports Anki 2_1_54 headered TSV with Cloze and unified tags`() = runBlocking {
        val dstExcerpts = File(tempDir, "tsv-excerpts").apply { mkdirs() }
        val (dstSvc, _) = buildService(dstDb, dstExcerpts)

        val ankiTsv = """
            #separator:tab
            #html:true
            #notetype:Cloze
            #deck:Neuroscience
            #tags column:3
            The {{c1::amygdala}} processes {{c2::emotional salience::function}}.<br>	Limbic system	neuroscience limbic
        """.trimIndent()

        val res = dstSvc.importDelimited(ankiTsv, '\t', LearningDeck.DEFAULT_DECK_ID)
        assertTrue("Expected Ok import, got $res", res is AppResult.Ok)
        val summary = (res as AppResult.Ok).value
        assertEquals(1, summary.importedNotes)
        assertEquals(2, summary.importedCards)

        val notes = RoomLearningNoteRepository(dstDb, DefaultWordNormalizer(), clock).all()
        assertEquals(LearningNoteKind.PASSAGE_CLOZE, notes.single().noteKind)
        assertTrue("neuroscience" in notes.single().tags)
        assertTrue("limbic" in notes.single().tags)
        val cards = dstDb.studyCardDao().all()
        assertEquals(2, cards.size)
        assertTrue(cards.all { it.cardType == CardType.MULTI_CLOZE_PASSAGE.name })
    }
}
