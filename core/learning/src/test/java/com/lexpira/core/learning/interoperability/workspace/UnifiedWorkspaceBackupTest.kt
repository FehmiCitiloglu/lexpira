package com.lexpira.core.learning.interoperability.workspace

import androidx.room.Room
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.preferences.AiAuthScheme
import com.lexpira.core.common.preferences.AiFallbackPolicy
import com.lexpira.core.common.preferences.AiPreferences
import com.lexpira.core.common.preferences.AiProviderProfile
import com.lexpira.core.common.preferences.AiProviderProtocol
import com.lexpira.core.common.preferences.AiTaskRoutePref
import com.lexpira.core.common.preferences.AiTaskType
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.common.preferences.UserPreferences
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.AiProviderConnectionEntity
import com.lexpira.core.database.entity.AiTaskRouteEntity
import com.lexpira.core.database.entity.AnnotationEntity
import com.lexpira.core.database.entity.AnnotationRelationEntity
import com.lexpira.core.database.entity.AnnotationTagEntity
import com.lexpira.core.database.entity.BrushPresetEntity
import com.lexpira.core.database.entity.CollectionEntity
import com.lexpira.core.database.entity.CollectionItemEntity
import com.lexpira.core.database.entity.CommentEntity
import com.lexpira.core.database.entity.CommentThreadEntity
import com.lexpira.core.database.entity.DocumentBookmarkEntity
import com.lexpira.core.database.entity.DocumentEntity
import com.lexpira.core.database.entity.DocumentMetadataEntity
import com.lexpira.core.database.entity.DocumentPageIdentityEntity
import com.lexpira.core.database.entity.DocumentRevisionEntity
import com.lexpira.core.database.entity.FigureExcerptEntity
import com.lexpira.core.database.entity.InkStrokeEntity
import com.lexpira.core.database.entity.LibraryShelfEntity
import com.lexpira.core.database.entity.MatrixCellEntity
import com.lexpira.core.database.entity.MatrixColumnEntity
import com.lexpira.core.database.entity.NoteCategoryEntity
import com.lexpira.core.database.entity.ReadingPositionEntity
import com.lexpira.core.database.entity.ResearchConceptEntity
import com.lexpira.core.database.entity.ShelfDocumentEntity
import com.lexpira.core.database.entity.SynthesisMatrixEntity
import com.lexpira.core.database.entity.TagEntity
import com.lexpira.core.database.entity.TextAnchorEntity
import com.lexpira.core.learning.domain.CardType
import com.lexpira.core.learning.domain.IncrementalReadingItem
import com.lexpira.core.learning.domain.IncrementalReadingStatus
import com.lexpira.core.learning.domain.LearningEntityMappers
import com.lexpira.core.learning.domain.LearningNote
import com.lexpira.core.learning.domain.ReviewEvent
import com.lexpira.core.learning.domain.RoomCardTemplateRepository
import com.lexpira.core.learning.domain.RoomDeckRepository
import com.lexpira.core.learning.domain.RoomLearningSettingsRepository
import com.lexpira.core.learning.domain.StudyCard
import com.lexpira.core.learning.interoperability.backup.LearningBackupService
import com.lexpira.core.learning.scheduler.Fsrs6Scheduler
import com.lexpira.core.learning.scheduler.LearningState
import com.lexpira.core.learning.scheduler.RecallGrade
import com.lexpira.core.learning.scheduler.SchedulerMemoryState
import com.lexpira.core.learning.scheduler.SchedulerVersion
import com.lexpira.core.learning.scheduler.StudyDayClock
import com.lexpira.core.learning.templates.BuiltInCardTemplates
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UnifiedWorkspaceBackupTest {

    private lateinit var sourceDb: LexpiraDatabase
    private lateinit var targetDb: LexpiraDatabase
    private lateinit var sourceFilesDir: File
    private lateinit var sourceCacheDir: File
    private lateinit var targetFilesDir: File
    private lateinit var targetCacheDir: File
    private lateinit var sourcePrefs: MutableFakePreferenceSource
    private lateinit var targetPrefs: MutableFakePreferenceSource
    private lateinit var sourceService: UnifiedWorkspaceBackupService
    private lateinit var targetService: UnifiedWorkspaceBackupService

    private val testClock = object : StudyDayClock {
        override fun nowInstant(): Instant = Instant.ofEpochMilli(1_760_000_000_000L)
        override fun zoneId(): ZoneId = ZoneId.of("UTC")
    }

    @Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        sourceDb = Room.inMemoryDatabaseBuilder(context, LexpiraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        targetDb = Room.inMemoryDatabaseBuilder(context, LexpiraDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        val root = File(context.cacheDir, "unified_backup_test_${System.nanoTime()}").apply { mkdirs() }
        sourceFilesDir = File(root, "src_files").apply { mkdirs() }
        sourceCacheDir = File(root, "src_cache").apply { mkdirs() }
        targetFilesDir = File(root, "dst_files").apply { mkdirs() }
        targetCacheDir = File(root, "dst_cache").apply { mkdirs() }

        sourcePrefs = MutableFakePreferenceSource()
        targetPrefs = MutableFakePreferenceSource()

        sourceService = buildService(sourceDb, sourcePrefs, sourceFilesDir, sourceCacheDir)
        targetService = buildService(targetDb, targetPrefs, targetFilesDir, targetCacheDir)
    }

    @After
    fun tearDown() {
        sourceDb.close()
        targetDb.close()
        sourceFilesDir.parentFile?.deleteRecursively()
    }

    private fun buildService(
        db: LexpiraDatabase,
        prefs: UserPreferenceSource,
        filesDir: File,
        cacheDir: File,
    ): UnifiedWorkspaceBackupService {
        val scheduler = Fsrs6Scheduler { 0.5 }
        val decks = RoomDeckRepository(db, scheduler, testClock)
        val templates = RoomCardTemplateRepository(db, testClock)
        val settingsRepo = RoomLearningSettingsRepository(db, testClock)
        val learningBackup = LearningBackupService(db, scheduler, decks, templates, settingsRepo, testClock)
        return UnifiedWorkspaceBackupService(
            db = db,
            learningBackupService = learningBackup,
            scheduler = scheduler,
            decks = decks,
            templates = templates,
            preferenceSource = prefs,
            clock = testClock,
            filesDir = filesDir,
            cacheDir = cacheDir,
            // Minimum allowed PBKDF2 iterations so unit tests run briskly while exercising real AES-256-GCM + PBKDF2
            kdfIterations = WorkspaceBackupCryptoAndSafety.MIN_KDF_ITERATIONS,
        )
    }

    @Test
    fun `encrypted and unencrypted tomevo-backup round-trip preserves all workspace domains and binary files`() = runBlocking {
        val pdfBytes = "%PDF-1.7 fake academic paper bytes".toByteArray()
        val excerptBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3, 4)
        seedCompleteWorkspace(sourceDb, sourceFilesDir, sourcePrefs, pdfBytes, excerptBytes)

        // 1. Encrypted archive round-trip (AES-256-GCM)
        val encryptedArchive = File(sourceCacheDir, "full-encrypted.tomevo-backup")
        val password = "CorrectHorseBatteryStaple!2026".toCharArray()
        val exportRes = sourceService.exportBackupToFile(
            targetFile = encryptedArchive,
            includePdfs = true,
            password = password,
        )
        assertTrue("Expected Ok export, got $exportRes", exportRes is AppResult.Ok)
        val exportSummary = (exportRes as AppResult.Ok).value
        assertTrue(exportSummary.encrypted)
        assertEquals(1, exportSummary.counts.documents)
        assertEquals(1, exportSummary.counts.bundledPdfFiles)
        assertEquals(1, exportSummary.counts.bundledExcerptFiles)

        // Header inspection detects encryption without password
        val header = (targetService.inspectArchiveHeader(encryptedArchive) as AppResult.Ok).value
        assertTrue(header.encrypted)
        assertTrue(header.includePdfs)

        // Wrong password fails with Authentication error before touching target DB
        val wrongPwdRes = targetService.restoreFromFile(
            encryptedArchive,
            policy = WorkspaceConflictPolicy.REPLACE_ALL,
            password = "WrongPassword123".toCharArray(),
        )
        assertTrue(wrongPwdRes is AppResult.Err)
        assertTrue((wrongPwdRes as AppResult.Err).error is AppError.Authentication)
        assertEquals(0, targetDb.documentDao().all().size)

        // Dry-run report succeeds with correct password
        val dryRun = (targetService.dryRunRestore(
            encryptedArchive,
            policy = WorkspaceConflictPolicy.MERGE_NEWEST,
            password = password,
        ) as AppResult.Ok).value
        assertTrue(dryRun.valid)
        assertTrue(dryRun.encrypted)
        assertEquals(1, dryRun.counts.documents)
        assertEquals(1, dryRun.counts.inkStrokes)
        assertEquals(1, dryRun.counts.synthesisMatrices)
        assertTrue(dryRun.providersRequiringApiKey.contains("Anthropic Lab"))

        // Restore into target workspace
        val restoreRes = targetService.restoreFromFile(
            encryptedArchive,
            policy = WorkspaceConflictPolicy.MERGE_NEWEST,
            password = password,
        )
        assertTrue("Expected Ok restore, got $restoreRes", restoreRes is AppResult.Ok)

        // Verify all tables, FTS, binary files, and preferences
        assertEquals("Transformer Scaling Laws", targetDb.documentDao().getById("doc-1")?.title)
        assertEquals("10.1234/scaling.2026", targetDb.documentMetadataDao().getByDocumentId("doc-1")?.doi)
        assertEquals(1, targetDb.libraryShelfDao().listShelves().size)
        assertEquals(1, targetDb.documentBookmarkDao().all().size)
        assertEquals(4, targetDb.readingPositionDao().get("doc-1")?.pageIndex)
        assertEquals(1, targetDb.pdfEditDao().allRevisions().size)
        assertEquals(2, targetDb.pdfEditDao().allPageIdentitiesForAllDocuments().size)
        assertEquals(1, targetDb.inkStrokeDao().all().size)
        assertArrayEquals(byteArrayOf(10, 20, 30, 40), targetDb.inkStrokeDao().byId("stroke-1")?.samplesBlob)
        assertEquals(1, targetDb.annotationDao().allAnnotations().size)
        assertEquals(1, targetDb.commentDao().allComments().size)
        assertEquals(1, targetDb.synthesisMatrixDao().allCells().size)
        assertEquals(1, targetDb.researchRagDao().allConcepts().size)
        assertEquals(1, targetDb.learningNoteDao().all().size)
        assertEquals(1, targetDb.studyCardDao().all().size)
        assertEquals(1, targetDb.reviewEventDao().allActive().size)
        assertEquals(1, targetDb.incrementalReadingDao().all().size)
        assertEquals(1, targetDb.researchFtsDao().matchAnnotationIds("power", 10).size)

        val restoredPdf = File(targetFilesDir, "documents/doc-1.pdf")
        val restoredExcerpt = File(targetFilesDir, "excerpts/fig-1.png")
        assertTrue(restoredPdf.isFile)
        assertArrayEquals(pdfBytes, restoredPdf.readBytes())
        assertTrue(restoredExcerpt.isFile)
        assertArrayEquals(excerptBytes, restoredExcerpt.readBytes())

        val restoredAi = targetPrefs.current.ai
        assertEquals("anthropic-lab", restoredAi.taskRoutes[AiTaskType.DOCUMENT_QA.name]?.providerId)
        assertEquals(AiFallbackPolicy.SAME_PROVIDER_ONLY, restoredAi.fallbackPolicy)
    }

    @Test
    fun `unencrypted backup strictly excludes API keys and URL credentials and blocks secret-tainted imports`() = runBlocking {
        val pdfBytes = "%PDF-1.4".toByteArray()
        val excerptBytes = byteArrayOf(1, 2, 3)
        seedCompleteWorkspace(sourceDb, sourceFilesDir, sourcePrefs, pdfBytes, excerptBytes)

        // Inject URL userInfo credentials into custom provider & DB connection to verify sanitization
        sourcePrefs.updateAi { ai ->
            ai.copy(
                rememberConsent = true,
                customProviders = listOf(
                    AiProviderProfile(
                        id = "leaked-url-provider",
                        displayName = "Private Gateway",
                        baseUrl = "https://admin:superSecretPass999@ai.university.edu/v1",
                        protocol = AiProviderProtocol.OPENAI_COMPATIBLE,
                        authScheme = AiAuthScheme.BEARER,
                        requiresApiKey = true,
                    ),
                ),
            )
        }
        sourceDb.aiV2MetricsDao().upsertConnection(
            AiProviderConnectionEntity(
                connectionId = "conn-secret",
                definitionId = "openai",
                displayName = "Lab Endpoint",
                baseUrl = "https://tokenUser:myTopSecretToken@llm.lab.org/v1",
                protocol = "OPENAI_COMPATIBLE",
                authScheme = "BEARER",
                isLocal = false,
                allowCleartextLan = false,
                enabled = true,
                requiresApiKey = true,
                createdAt = 1000L,
                updatedAt = 1000L,
            ),
        )

        val unencryptedArchive = File(sourceCacheDir, "plain.tomevo-backup")
        val exportRes = sourceService.exportBackupToFile(unencryptedArchive, includePdfs = false, password = null)
        assertTrue(exportRes is AppResult.Ok)

        // Inspect EVERY raw entry in the ZIP: zero credentials, zero silent rememberConsent
        var sawAiConfig = false
        ZipInputStream(unencryptedArchive.inputStream()).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                val text = String(zis.readBytes(), Charsets.UTF_8)
                assertFalse("URL password leaked in ${entry.name}!", text.contains("superSecretPass999"))
                assertFalse("URL token leaked in ${entry.name}!", text.contains("myTopSecretToken"))
                assertFalse("Forbidden apiKey field in ${entry.name}!", text.contains("\"apiKey\"", ignoreCase = true))
                if (entry.name == WorkspaceBackupFormat.ENTRY_AI_CONFIG) {
                    sawAiConfig = true
                    assertTrue(text.contains("https://ai.university.edu/v1"))
                    assertTrue(text.contains("\"rememberConsent\":false"))
                }
                zis.closeEntry()
            }
        }
        assertTrue(sawAiConfig)

        // Now craft a malicious archive containing an embedded sk-proj-... secret and verify rejection
        val taintedArchive = rewriteArchiveReplacingEntry(
            sourceArchive = unencryptedArchive,
            entryName = WorkspaceBackupFormat.ENTRY_AI_CONFIG,
            transform = { raw -> raw.replace("Private Gateway", "sk-proj-maliciousLeakedOpenAiKey123456789") },
            recomputeManifest = true,
        )
        val taintedRes = targetService.restoreFromFile(taintedArchive, WorkspaceConflictPolicy.MERGE_NEWEST)
        assertTrue(taintedRes is AppResult.Err)
        assertTrue((taintedRes as AppResult.Err).error is AppError.Security)
    }

    @Test
    fun `rejects path-traversal ZIP entries and SHA-256 manifest tampering before touching workspace`() = runBlocking {
        seedCompleteWorkspace(sourceDb, sourceFilesDir, sourcePrefs, "%PDF".toByteArray(), byteArrayOf(1))
        val cleanArchive = File(sourceCacheDir, "clean.tomevo-backup")
        assertTrue(sourceService.exportBackupToFile(cleanArchive, includePdfs = false) is AppResult.Ok)

        // 1. Path traversal entry `../../pwned.txt`
        val traversalZip = File(sourceCacheDir, "traversal.tomevo-backup")
        ZipOutputStream(FileOutputStream(traversalZip)).use { zos ->
            zos.putNextEntry(ZipEntry("../../pwned.txt"))
            zos.write("evil".toByteArray())
            zos.closeEntry()
        }
        val traversalRes = targetService.dryRunRestore(traversalZip)
        assertTrue(traversalRes is AppResult.Err)
        assertTrue((traversalRes as AppResult.Err).error is AppError.Security)

        // 2. Excerpt subfolder traversal `excerpts/../../escape.png`
        val excerptTraversalZip = File(sourceCacheDir, "excerpt-traversal.tomevo-backup")
        ZipOutputStream(FileOutputStream(excerptTraversalZip)).use { zos ->
            zos.putNextEntry(ZipEntry("excerpts/../../escape.png"))
            zos.write(byteArrayOf(1, 2, 3))
            zos.closeEntry()
        }
        val excerptRes = targetService.restoreFromFile(excerptTraversalZip)
        assertTrue(excerptRes is AppResult.Err)
        assertTrue((excerptRes as AppResult.Err).error is AppError.Security)

        // 3. Tampered payload without matching SHA-256 manifest digest
        val tamperedArchive = rewriteArchiveReplacingEntry(
            sourceArchive = cleanArchive,
            entryName = WorkspaceBackupFormat.ENTRY_RESEARCH,
            transform = { raw -> raw.replace("Power-law scaling", "TAMPERED QUOTE") },
            recomputeManifest = false,
        )
        val tamperedRes = targetService.restoreFromFile(tamperedArchive)
        assertTrue(tamperedRes is AppResult.Err)
        assertTrue((tamperedRes as AppResult.Err).error is AppError.Security)
        assertEquals(0, targetDb.annotationDao().allAnnotations().size)
    }

    @Test
    fun `large dataset round-trip and simulated mid-restore failure rolls back atomically with zero partial state`() = runBlocking {
        // Seed 250 annotations + 250 ink strokes + 200 FSRS notes/cards in sourceDb
        sourceDb.documentDao().upsert(
            DocumentEntity(
                documentId = "doc-large",
                title = "Handbook of Cognitive Science",
                sourceUri = "tomevo://local/doc-large",
                storageMode = "REFERENCED",
                localFileName = null,
                sizeBytes = 1024L,
                pageCount = 300,
                mimeType = "application/pdf",
                contentHash = "hash-large",
                addedAt = 1000L,
                lastOpenedAt = 5000L,
                accessRevoked = true,
            ),
        )
        val strokes = (1..250).map { i ->
            InkStrokeEntity(
                strokeId = "stk-$i",
                documentId = "doc-large",
                documentRevision = 0,
                pageIndex = i % 50,
                brushPresetId = "builtin_ballpoint",
                colorArgb = -16777216,
                baseThickness = 2f,
                opacity = 1f,
                pressureSensitivity = 0.5f,
                coordinateSpaceVersion = 1,
                samplesBlob = byteArrayOf(1, 2, (i % 127).toByte()),
                brushFamilyBlob = null,
                boundsLeft = 0f,
                boundsTop = 0f,
                boundsRight = 10f,
                boundsBottom = 10f,
                zOrder = i,
                createdAt = 1000L + i,
                updatedAt = 1000L + i,
            )
        }
        sourceDb.inkStrokeDao().upsertAll(strokes)
        for (i in 1..250) {
            sourceDb.annotationDao().upsertAnnotation(
                AnnotationEntity(
                    annotationId = "ann-bulk-$i",
                    documentId = null,
                    documentRevision = 0,
                    type = "SYNTHESIS_NOTE",
                    authorLocalId = "local",
                    colorArgb = 0xFFFFD54F,
                    opacity = 1f,
                    title = "Synthesis #$i",
                    content = "Large dataset body $i",
                    payloadJson = """{"type":"none"}""",
                    createdAt = 2000L + i,
                    updatedAt = 2000L + i,
                    deletedAt = null,
                    annotationVersion = 1,
                ),
            )
        }

        val largeArchive = File(sourceCacheDir, "large.tomevo-backup")
        assertTrue(sourceService.exportBackupToFile(largeArchive, includePdfs = false) is AppResult.Ok)

        // Seed targetDb with an existing precious note that MUST survive a mid-restore crash/disk error
        targetDb.annotationDao().upsertAnnotation(
            AnnotationEntity(
                annotationId = "precious-local-note",
                documentId = null,
                documentRevision = 0,
                type = "SYNTHESIS_NOTE",
                authorLocalId = "local",
                colorArgb = 0xFF81C784,
                opacity = 1f,
                title = "Precious Local Thesis Note",
                content = "Must never be lost if restore crashes mid-way",
                payloadJson = """{"type":"none"}""",
                createdAt = 9000L,
                updatedAt = 9000L,
                deletedAt = null,
                annotationVersion = 1,
            ),
        )

        // 1. Simulate low-storage failure during export stream
        val failingStream = object : OutputStream() {
            private var written = 0
            override fun write(b: Int) {
                written++
                if (written > 128) throw IOException("No space left on device")
            }
        }
        val lowSpaceExport = sourceService.exportBackupToStream(failingStream, includePdfs = false)
        assertTrue(lowSpaceExport is AppResult.Err)
        assertTrue((lowSpaceExport as AppResult.Err).error is AppError.Storage)

        // 2. Simulate process crash / IO failure mid-transaction during REPLACE_ALL restore!
        val crashedRestore = targetService.restoreFromFile(
            archiveFile = largeArchive,
            policy = WorkspaceConflictPolicy.REPLACE_ALL,
            failureInjector = { throw IOException("Simulated sudden storage failure mid-transaction") },
        )
        assertTrue(crashedRestore is AppResult.Err)

        // Precious local note MUST still exist untouched because Room rolled back the entire transaction!
        assertNotNull(targetDb.annotationDao().byId("precious-local-note"))
        assertEquals(1, targetDb.annotationDao().allAnnotations().size)
        assertEquals(0, targetDb.inkStrokeDao().all().size)

        // 3. Now run normal MERGE_NEWEST restore and verify all 250 + 1 notes & 250 strokes coexist!
        val okRestore = targetService.restoreFromFile(largeArchive, WorkspaceConflictPolicy.MERGE_NEWEST)
        assertTrue(okRestore is AppResult.Ok)
        assertEquals(251, targetDb.annotationDao().allAnnotations().size)
        assertEquals(250, targetDb.inkStrokeDao().all().size)
    }

    private suspend fun seedCompleteWorkspace(
        db: LexpiraDatabase,
        filesDir: File,
        prefs: MutableFakePreferenceSource,
        pdfBytes: ByteArray,
        excerptBytes: ByteArray,
    ) {
        val docsDir = File(filesDir, "documents").apply { mkdirs() }
        File(docsDir, "doc-1.pdf").writeBytes(pdfBytes)
        val excDir = File(filesDir, "excerpts").apply { mkdirs() }
        File(excDir, "fig-1.png").writeBytes(excerptBytes)

        db.documentDao().upsert(
            DocumentEntity(
                documentId = "doc-1",
                title = "Transformer Scaling Laws",
                sourceUri = "content://com.android.providers.downloads/private/999",
                storageMode = "COPIED",
                localFileName = "doc-1.pdf",
                sizeBytes = pdfBytes.size.toLong(),
                pageCount = 12,
                mimeType = "application/pdf",
                contentHash = WorkspaceBackupCryptoAndSafety.sha256Hex(pdfBytes),
                documentRevision = 1,
                addedAt = 1000L,
                lastOpenedAt = 5000L,
            ),
        )
        db.documentMetadataDao().upsert(
            DocumentMetadataEntity(
                documentId = "doc-1",
                displayTitle = "Transformer Scaling Laws",
                authorsJson = """[{"given":"Jared","family":"Kaplan"}]""",
                publicationYear = 2026,
                venue = "arXiv",
                doi = "10.1234/scaling.2026",
                citekey = "kaplan2026scaling",
                readingStatus = "READING",
                pinned = true,
                updatedAt = 4000L,
            ),
        )
        db.libraryShelfDao().upsertShelf(LibraryShelfEntity("shelf-1", "Deep Learning", "Core papers", null, 0, 1000L))
        db.libraryShelfDao().addDocumentToShelf(ShelfDocumentEntity("shelf-1", "doc-1"))
        db.documentBookmarkDao().upsert(DocumentBookmarkEntity("bm-1", "doc-1", 4, 0.3f, "Key Figure", -1, 2000L, 2000L))
        db.readingPositionDao().upsert(ReadingPositionEntity("doc-1", 4, 0.3f, 1.25f, 5000L))

        db.pdfEditDao().upsertRevision(
            DocumentRevisionEntity(
                revisionId = "rev-orig-doc-1",
                documentId = "doc-1",
                parentRevisionId = null,
                revisionNumber = 0,
                sourceFingerprint = "fp-1",
                outputFingerprint = "fp-1",
                operationSummary = "Original",
                pageIdentityMapJson = "{}",
                workingFileName = null,
                exportLocation = "content://private/export/uri",
                revisionState = "ORIGINAL",
                createdAt = 1000L,
            ),
        )
        db.pdfEditDao().upsertPageIdentities(
            listOf(
                DocumentPageIdentityEntity("rev-orig-doc-1:pg-0", "doc-1", "rev-orig-doc-1", "pg-0", 0, null, "doc-1", "", 0, false),
                DocumentPageIdentityEntity("rev-orig-doc-1:pg-1", "doc-1", "rev-orig-doc-1", "pg-1", 1, null, "doc-1", "", 0, false),
            ),
        )

        db.brushPresetDao().upsert(
            BrushPresetEntity("custom-pen", "Fountain Blue", "FOUNTAIN", -16776961, 2.5f, 1f, 0.7f, 0.3f, 0f, 0f, 1f, 1f, 0.5f, null, false, 1),
        )
        db.inkStrokeDao().upsertAll(
            listOf(
                InkStrokeEntity(
                    strokeId = "stroke-1",
                    documentId = "doc-1",
                    documentRevision = 1,
                    pageIndex = 0,
                    brushPresetId = "custom-pen",
                    colorArgb = -16776961,
                    baseThickness = 2.5f,
                    opacity = 1f,
                    pressureSensitivity = 0.7f,
                    coordinateSpaceVersion = 1,
                    samplesBlob = byteArrayOf(10, 20, 30, 40),
                    brushFamilyBlob = null,
                    boundsLeft = 10f,
                    boundsTop = 10f,
                    boundsRight = 80f,
                    boundsBottom = 40f,
                    zOrder = 1,
                    createdAt = 3000L,
                    updatedAt = 3000L,
                ),
            ),
        )

        db.categoryDao().upsert(NoteCategoryEntity("cat-1", "Empirical Claims", null, 0))
        db.tagDao().insertIgnore(TagEntity("tag-1", "scaling", "scaling", null, 1500L))
        db.collectionDao().insertIgnore(CollectionEntity("col-1", "Thesis Ch. 2", null, 1500L))
        db.annotationDao().upsertAnnotation(
            AnnotationEntity(
                annotationId = "ann-1",
                documentId = "doc-1",
                documentRevision = 1,
                type = "RESEARCH_REFERENCE",
                authorLocalId = "local",
                colorArgb = 0xFFFFF176,
                opacity = 0.5f,
                title = "Power-law scaling",
                content = "Loss scales smoothly as a power-law with compute.",
                payloadJson = """{"type":"none"}""",
                createdAt = 2500L,
                updatedAt = 2500L,
                deletedAt = null,
                annotationVersion = 1,
            ),
        )
        db.annotationDao().insertAnchors(
            listOf(
                TextAnchorEntity(
                    anchorId = "anc-1",
                    annotationId = "ann-1",
                    documentId = "doc-1",
                    documentRevision = 1,
                    ordinal = 0,
                    startPageIndex = 2,
                    endPageIndex = 2,
                    selectedText = "Power-law scaling with compute",
                    exactTextHash = "h1",
                    prefixText = "See ",
                    suffixText = " in Fig 1.",
                    startTextOffset = 10,
                    endTextOffset = 40,
                    pageGeometryJson = "[]",
                    extractionMethod = "EMBEDDED_PDF_TEXT",
                    extractionVersion = 1,
                    anchorVersion = 1,
                    createdAt = 2500L,
                    updatedAt = 2500L,
                ),
            ),
        )
        db.tagDao().assign(AnnotationTagEntity("ann-1", "tag-1"))
        db.collectionDao().addItem(CollectionItemEntity("col-1", "ann-1"))
        db.commentDao().insertThreadIgnore(CommentThreadEntity("thr-1", "ann-1", "cmt-1", 2600L, 2600L))
        db.commentDao().insertCommentIgnore(CommentEntity("cmt-1", "thr-1", null, "Verify on Chinchilla regime.", "OPEN", 2600L, 2600L))
        db.relationDao().upsert(AnnotationRelationEntity("rel-1", "ANNOTATION", "ann-1", "SUPPORTS", "DOCUMENT", "doc-1", 2700L))

        db.synthesisMatrixDao().upsertMatrix(SynthesisMatrixEntity("mtx-1", "Scaling Comparison", null, "col-1", 2800L, 2800L))
        db.synthesisMatrixDao().upsertColumn(MatrixColumnEntity("mcol-1", "mtx-1", "Key Finding", 0, "TEXT"))
        db.synthesisMatrixDao().upsertCell(MatrixCellEntity("mcell-1", "mtx-1", "doc-1", "mcol-1", "Compute-optimal frontier", """["ann-1"]""", 2900L))

        db.researchRagDao().insertConcept(
            ResearchConceptEntity("con-1", "Compute Optimality", "compute optimality", "Optimal N/D ratio", "ML", "USER", null, "CONFIRMED", 3000L, 3000L),
        )
        db.figureExcerptDao().upsert(
            FigureExcerptEntity("fig-1", "doc-1", "Transformer Scaling Laws", 2, "", "fig-1.png", "Figure 1: Compute vs Loss", null, 3100L),
        )

        // FSRS-6 Learning entities
        val scheduler = Fsrs6Scheduler { 0.5 }
        val decks = RoomDeckRepository(db, scheduler, testClock)
        val (defaultDeck, defaultPreset) = decks.ensureDefaults()
        RoomCardTemplateRepository(db, testClock).ensureDefaultTemplates()

        val note = LearningNote(
            id = "ln-1",
            lemma = "asymptotic",
            normalizedLemma = "asymptotic",
            surfaceForm = "asymptotic",
            sourceLanguage = "en",
            targetLanguage = "tr",
            contextualMeaning = "asimptotik (sınıra yaklaşan)",
            sourceSentence = "The asymptotic behavior holds across seven orders of magnitude.",
            documentId = "doc-1",
            documentTitleSnapshot = "Transformer Scaling Laws",
            pageIndex = 2,
            tags = listOf("scaling"),
            createdAt = 3200L,
            updatedAt = 3200L,
        )
        db.learningNoteDao().upsert(LearningEntityMappers.toEntity(note))
        val card = StudyCard(
            id = "card-1",
            learningNoteId = "ln-1",
            cardType = CardType.WORD_RECOGNITION,
            templateId = BuiltInCardTemplates.ID_WORD_RECOGNITION,
            deckId = defaultDeck.id,
            siblingGroupId = "ln-1",
            createdAt = 3200L,
            updatedAt = 3200L,
        )
        db.studyCardDao().upsert(LearningEntityMappers.toEntity(card))
        val state = SchedulerMemoryState(
            stability = 8.2956,
            difficulty = 5.1,
            learningState = LearningState.REVIEW,
            lastReviewAtMillis = 4000L,
            dueAtMillis = 86_404_000L,
            scheduledIntervalMs = 86_400_000L,
            reviewCount = 1,
            lapseCount = 0,
            schedulerVersion = SchedulerVersion.FSRS_6_1_0.id,
            schedulerPresetId = defaultPreset.id,
            updatedAtMillis = 4000L,
        )
        db.cardSchedulingStateDao().upsert(LearningEntityMappers.toEntity("card-1", state))
        val reviewEvent = ReviewEvent(
            id = "ev-1",
            cardId = "card-1",
            sessionId = "sess-1",
            grade = RecallGrade.EASY,
            reviewedAtMillis = 4000L,
            studyDay = "2026-11-25",
            timeZoneId = "UTC",
            previousDueAtMillis = 3200L,
            newDueAtMillis = 86_404_000L,
            schedulerVersion = SchedulerVersion.FSRS_6_1_0.id,
            parametersVersion = defaultPreset.configuration.parametersVersion,
            previousStateSnapshot = SchedulerMemoryState(dueAtMillis = 3200L, schedulerPresetId = defaultPreset.id),
            resultingStateSnapshot = state,
            responseDurationMs = 1800L,
        )
        db.reviewEventDao().upsertAll(listOf(LearningEntityMappers.toEntity(reviewEvent)))
        db.incrementalReadingDao().upsert(
            LearningEntityMappers.toEntity(
                IncrementalReadingItem(
                    id = "ir-1",
                    documentId = "doc-1",
                    documentTitleSnapshot = "Transformer Scaling Laws",
                    annotationId = "ann-1",
                    pageIndex = 2,
                    excerptText = "Derive optimal token-to-parameter ratio.",
                    priority = 80,
                    stability = 3.0,
                    difficulty = 5.0,
                    dueAtMillis = 9000L,
                    status = IncrementalReadingStatus.ACTIVE,
                    createdAtMillis = 3500L,
                ),
            ),
        )

        prefs.updateAi {
            it.copy(
                providerId = "anthropic-lab",
                fallbackPolicy = AiFallbackPolicy.SAME_PROVIDER_ONLY,
                customProviders = listOf(
                    AiProviderProfile(
                        id = "anthropic-lab",
                        displayName = "Anthropic Lab",
                        baseUrl = "https://api.anthropic.com/v1",
                        protocol = AiProviderProtocol.ANTHROPIC_MESSAGES,
                        authScheme = AiAuthScheme.X_API_KEY,
                        requiresApiKey = true,
                    ),
                ),
                taskRoutes = mapOf(
                    AiTaskType.DOCUMENT_QA.name to AiTaskRoutePref("anthropic-lab", "claude-sonnet-4-5", true),
                ),
            )
        }
        db.aiV2MetricsDao().upsertTaskRoute(
            AiTaskRouteEntity("DOCUMENT_QA", "anthropic-lab", "claude-sonnet-4-5", "SAME_PROVIDER_ONLY", true, 4500L),
        )
    }

    private fun rewriteArchiveReplacingEntry(
        sourceArchive: File,
        entryName: String,
        transform: (String) -> String,
        recomputeManifest: Boolean,
    ): File {
        val entries = LinkedHashMap<String, ByteArray>()
        ZipInputStream(sourceArchive.inputStream()).use { zis ->
            while (true) {
                val e = zis.nextEntry ?: break
                if (!e.isDirectory) {
                    entries[e.name] = zis.readBytes()
                }
                zis.closeEntry()
            }
        }
        val original = String(entries.getValue(entryName), Charsets.UTF_8)
        val modifiedBytes = transform(original).toByteArray(Charsets.UTF_8)
        entries[entryName] = modifiedBytes

        if (recomputeManifest) {
            val jsonCodec = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; encodeDefaults = true }
            val manifest = jsonCodec.decodeFromString(
                WorkspaceBackupManifest.serializer(),
                String(entries.getValue(WorkspaceBackupFormat.ENTRY_MANIFEST), Charsets.UTF_8),
            )
            val updatedDigests = manifest.entryDigests.toMutableMap()
            updatedDigests[entryName] = BackupEntryDigest(
                sha256 = WorkspaceBackupCryptoAndSafety.sha256Hex(modifiedBytes),
                sizeBytes = modifiedBytes.size.toLong(),
            )
            entries[WorkspaceBackupFormat.ENTRY_MANIFEST] = jsonCodec.encodeToString(
                WorkspaceBackupManifest.serializer(),
                manifest.copy(entryDigests = updatedDigests),
            ).toByteArray(Charsets.UTF_8)
        }

        val out = File(sourceCacheDir, "rewritten-${System.nanoTime()}.tomevo-backup")
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zos ->
            for ((name, bytes) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        out.writeBytes(bos.toByteArray())
        return out
    }

    private class MutableFakePreferenceSource : UserPreferenceSource {
        private val flow = MutableStateFlow(UserPreferences())
        val current: UserPreferences get() = flow.value
        override val preferences: Flow<UserPreferences> = flow

        override suspend fun updateAi(transform: (AiPreferences) -> AiPreferences) {
            flow.value = flow.value.copy(ai = transform(flow.value.ai))
        }
    }
}
