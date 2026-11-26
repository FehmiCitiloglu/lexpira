package com.lexpira.core.learning.interoperability.workspace

import android.content.Context
import androidx.room.withTransaction
import com.lexpira.core.annotation.repository.TagNormalizer
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.preferences.AiProviderPresets
import com.lexpira.core.common.preferences.UserPreferenceSource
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
import com.lexpira.core.database.entity.ConceptOccurrenceEntity
import com.lexpira.core.database.entity.DocumentBookmarkEntity
import com.lexpira.core.database.entity.DocumentEntity
import com.lexpira.core.database.entity.DocumentMetadataEntity
import com.lexpira.core.database.entity.DocumentPageIdentityEntity
import com.lexpira.core.database.entity.DocumentRevisionEntity
import com.lexpira.core.database.entity.FigureExcerptEntity
import com.lexpira.core.database.entity.ImportedPdfAnnotationEntity
import com.lexpira.core.database.entity.InkStrokeEntity
import com.lexpira.core.database.entity.LearningNoteTagEntity
import com.lexpira.core.database.entity.LibraryShelfEntity
import com.lexpira.core.database.entity.MatrixCellEntity
import com.lexpira.core.database.entity.MatrixColumnEntity
import com.lexpira.core.database.entity.NoteCategoryEntity
import com.lexpira.core.database.entity.PracticeAttemptEntity
import com.lexpira.core.database.entity.ReadingPositionEntity
import com.lexpira.core.database.entity.ReadingSessionEntity
import com.lexpira.core.database.entity.ResearchConceptEntity
import com.lexpira.core.database.entity.ResearchFtsEntity
import com.lexpira.core.database.entity.ShelfDocumentEntity
import com.lexpira.core.database.entity.SynthesisMatrixEntity
import com.lexpira.core.database.entity.TagEntity
import com.lexpira.core.database.entity.TextAnchorEntity
import com.lexpira.core.database.entity.VocabularyCaptureEntity
import com.lexpira.core.database.entity.VocabularyReviewEntity
import com.lexpira.core.learning.domain.CardTemplateRepository
import com.lexpira.core.learning.domain.DeckRepository
import com.lexpira.core.learning.domain.LearningEntityMappers
import com.lexpira.core.learning.interoperability.backup.LearningBackupService
import com.lexpira.core.learning.scheduler.HistoricalReviewRecord
import com.lexpira.core.learning.scheduler.LearningState
import com.lexpira.core.learning.scheduler.RecallGrade
import com.lexpira.core.learning.scheduler.SchedulerMemoryState
import com.lexpira.core.learning.scheduler.SpacedRepetitionScheduler
import com.lexpira.core.learning.scheduler.StudyDayClock
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.util.Base64
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Unified versioned `.tomevo-backup` archive service (Phase 9).
 *
 * Security & durability guarantees:
 * 1. **Zero Secrets:** Never injects or accesses `CredentialStore`. Scans outgoing & incoming
 *    JSON sections with [WorkspaceBackupCryptoAndSafety.assertContainsNoSecrets] and strips
 *    URL credentials.
 * 2. **Optional AES-256-GCM Encryption:** Password-derived key via PBKDF2-HMAC-SHA256 with
 *    authenticated header AAD and outer SHA-256 verification.
 * 3. **SHA-256 Manifest Verification & Anti-Path-Traversal:** Every ZIP entry path is validated
 *    against strict containment rules before reading bytes, and every entry's SHA-256 & byte
 *    size must match `manifest.json` 1-to-1 before any restore begins.
 * 4. **Crash & Low-Storage Staging:** Exports build and verify a staging archive before touching
 *    the destination; restores stage binary files first and execute all Room mutations inside a
 *    single atomic transaction.
 */
@Singleton
class UnifiedWorkspaceBackupService private constructor(
    private val db: LexpiraDatabase,
    private val learningBackupService: LearningBackupService,
    private val scheduler: SpacedRepetitionScheduler,
    private val decks: DeckRepository,
    private val templates: CardTemplateRepository,
    private val preferenceSource: UserPreferenceSource,
    private val clock: StudyDayClock,
    private val filesDirProvider: () -> File,
    private val cacheDirProvider: () -> File,
    private val kdfIterations: Int,
    private val maxArchiveUncompressedBytes: Long,
) {

    @Inject
    constructor(
        db: LexpiraDatabase,
        learningBackupService: LearningBackupService,
        scheduler: SpacedRepetitionScheduler,
        decks: DeckRepository,
        templates: CardTemplateRepository,
        preferenceSource: UserPreferenceSource,
        clock: StudyDayClock,
        @ApplicationContext context: Context,
    ) : this(
        db = db,
        learningBackupService = learningBackupService,
        scheduler = scheduler,
        decks = decks,
        templates = templates,
        preferenceSource = preferenceSource,
        clock = clock,
        filesDirProvider = { context.filesDir },
        cacheDirProvider = { context.cacheDir },
        kdfIterations = WorkspaceBackupCryptoAndSafety.DEFAULT_KDF_ITERATIONS,
        maxArchiveUncompressedBytes = DEFAULT_MAX_UNCOMPRESSED_BYTES,
    )

    constructor(
        db: LexpiraDatabase,
        learningBackupService: LearningBackupService,
        scheduler: SpacedRepetitionScheduler,
        decks: DeckRepository,
        templates: CardTemplateRepository,
        preferenceSource: UserPreferenceSource,
        clock: StudyDayClock,
        filesDir: File,
        cacheDir: File,
        kdfIterations: Int = WorkspaceBackupCryptoAndSafety.DEFAULT_KDF_ITERATIONS,
        maxArchiveUncompressedBytes: Long = DEFAULT_MAX_UNCOMPRESSED_BYTES,
    ) : this(
        db = db,
        learningBackupService = learningBackupService,
        scheduler = scheduler,
        decks = decks,
        templates = templates,
        preferenceSource = preferenceSource,
        clock = clock,
        filesDirProvider = { filesDir },
        cacheDirProvider = { cacheDir },
        kdfIterations = kdfIterations,
        maxArchiveUncompressedBytes = maxArchiveUncompressedBytes,
    )

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
    }

    private val prettyJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    private fun documentsDir(): File = File(filesDirProvider(), "documents").apply { mkdirs() }
    private fun revisionsDir(): File = File(filesDirProvider(), "pdf_revisions").apply { mkdirs() }
    private fun excerptsDir(): File = File(filesDirProvider(), "excerpts").apply { mkdirs() }
    private fun stagingRootDir(): File = File(cacheDirProvider(), "tomevo_backup_staging").apply { mkdirs() }

    // ---- Export ----------------------------------------------------------------

    suspend fun exportBackupToFile(
        targetFile: File,
        includePdfs: Boolean = false,
        password: CharArray? = null,
    ): AppResult<WorkspaceExportSummary> = withContext(Dispatchers.IO) {
        val stagingFile = File(stagingRootDir(), "export-${UUID.randomUUID()}.tmp")
        try {
            val buildResult = buildStagedArchive(stagingFile, includePdfs, password)
            if (buildResult is AppResult.Err) return@withContext buildResult
            val summary = (buildResult as AppResult.Ok).value

            targetFile.parentFile?.mkdirs()
            stagingFile.inputStream().use { input ->
                FileOutputStream(targetFile).use { fos ->
                    input.copyTo(fos)
                    fos.flush()
                    runCatching { fos.fd.sync() }
                }
            }
            AppResult.Ok(summary.copy(archiveSizeBytes = targetFile.length()))
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            AppResult.Err(AppError.Storage("Could not write backup archive: ${e.message}", e))
        } catch (e: Exception) {
            AppResult.Err(AppError.Storage("Failed to export workspace backup: ${e.message}", e))
        } finally {
            stagingFile.delete()
        }
    }

    suspend fun exportBackupToStream(
        outputStream: OutputStream,
        includePdfs: Boolean = false,
        password: CharArray? = null,
    ): AppResult<WorkspaceExportSummary> = withContext(Dispatchers.IO) {
        val stagingFile = File(stagingRootDir(), "export-stream-${UUID.randomUUID()}.tmp")
        try {
            val buildResult = buildStagedArchive(stagingFile, includePdfs, password)
            if (buildResult is AppResult.Err) return@withContext buildResult
            val summary = (buildResult as AppResult.Ok).value
            stagingFile.inputStream().use { input ->
                input.copyTo(outputStream)
                outputStream.flush()
            }
            AppResult.Ok(summary)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            AppResult.Err(AppError.Storage("Could not write backup stream: ${e.message}", e))
        } catch (e: Exception) {
            AppResult.Err(AppError.Storage("Failed to export workspace backup: ${e.message}", e))
        } finally {
            stagingFile.delete()
        }
    }

    private suspend fun buildStagedArchive(
        stagingOutFile: File,
        includePdfs: Boolean,
        password: CharArray?,
    ): AppResult<WorkspaceExportSummary> {
        val now = clock.nowMillis()
        val innerStagingFile = File(stagingRootDir(), "inner-${UUID.randomUUID()}.zip")
        try {
            val docsDir = documentsDir()
            val revsDir = revisionsDir()
            val excDir = excerptsDir()

            // 1. Collect Library section + optional PDF binaries
            val pdfFilesToBundle = LinkedHashMap<String, File>()
            val dbDocuments = db.documentDao().all()
            val docRecords = dbDocuments.map { doc ->
                val localFile = doc.localFileName?.let {
                    WorkspaceBackupCryptoAndSafety.resolveContainedFile(docsDir, it)
                }?.takeIf { it.isFile }
                val archiveEntry = if (includePdfs && localFile != null) {
                    val safeName = "${WorkspaceBackupFormat.DIR_PDFS}${localFile.name}"
                    pdfFilesToBundle[safeName] = localFile
                    safeName
                } else {
                    null
                }
                DocumentBackupRecord(
                    documentId = doc.documentId,
                    title = doc.title,
                    storageMode = doc.storageMode,
                    localFileName = doc.localFileName?.takeIf { WorkspaceBackupCryptoAndSafety.isSafeLeafFileName(it) },
                    sizeBytes = doc.sizeBytes,
                    pageCount = doc.pageCount,
                    mimeType = doc.mimeType,
                    contentHash = doc.contentHash,
                    documentRevision = doc.documentRevision,
                    addedAt = doc.addedAt,
                    lastOpenedAt = doc.lastOpenedAt,
                    appearanceOverrideId = doc.appearanceOverrideId,
                    bundledArchiveEntry = archiveEntry,
                )
            }

            val dbRevisions = db.pdfEditDao().allRevisions()
            val revRecords = dbRevisions.map { rev ->
                val workingFile = rev.workingFileName?.let {
                    WorkspaceBackupCryptoAndSafety.resolveContainedFile(revsDir, it)
                }?.takeIf { it.isFile }
                val archiveEntry = if (includePdfs && workingFile != null) {
                    val safeName = "${WorkspaceBackupFormat.DIR_PDF_REVISIONS}${workingFile.name}"
                    pdfFilesToBundle[safeName] = workingFile
                    safeName
                } else {
                    null
                }
                DocumentRevisionBackupRecord(
                    revisionId = rev.revisionId,
                    documentId = rev.documentId,
                    parentRevisionId = rev.parentRevisionId,
                    revisionNumber = rev.revisionNumber,
                    sourceFingerprint = rev.sourceFingerprint,
                    outputFingerprint = rev.outputFingerprint,
                    operationSummary = rev.operationSummary,
                    pageIdentityMapJson = rev.pageIdentityMapJson,
                    workingFileName = rev.workingFileName?.takeIf { WorkspaceBackupCryptoAndSafety.isSafeLeafFileName(it) },
                    revisionState = rev.revisionState,
                    createdAt = rev.createdAt,
                    bundledWorkingArchiveEntry = archiveEntry,
                )
            }

            val librarySection = LibraryBackupSection(
                documents = docRecords,
                metadata = db.documentMetadataDao().getAll().map { m ->
                    DocumentMetadataBackupRecord(
                        documentId = m.documentId,
                        displayTitle = m.displayTitle,
                        authorsJson = m.authorsJson,
                        publicationYear = m.publicationYear,
                        venue = m.venue,
                        volume = m.volume,
                        issue = m.issue,
                        pages = m.pages,
                        doi = m.doi,
                        arxivId = m.arxivId,
                        isbn = m.isbn,
                        citekey = m.citekey,
                        abstractText = m.abstractText,
                        readingStatus = m.readingStatus,
                        pinned = m.pinned,
                        domainHint = m.domainHint,
                        metadataSource = m.metadataSource,
                        updatedAt = m.updatedAt,
                    )
                },
                shelves = db.libraryShelfDao().listShelves().map { s ->
                    ShelfBackupRecord(s.shelfId, s.name, s.description, s.colorArgb, s.sortOrder, s.createdAt)
                },
                shelfMemberships = db.libraryShelfDao().listAllMemberships().map { sm ->
                    ShelfMembershipBackupRecord(sm.shelfId, sm.documentId)
                },
                bookmarks = db.documentBookmarkDao().all().map { b ->
                    BookmarkBackupRecord(
                        bookmarkId = b.bookmarkId,
                        documentId = b.documentId,
                        pageIndex = b.pageIndex,
                        pageOffsetFraction = b.pageOffsetFraction,
                        label = b.label,
                        colorArgb = b.colorArgb,
                        createdAt = b.createdAt,
                        updatedAt = b.updatedAt,
                    )
                },
                readingPositions = db.readingPositionDao().all().map { p ->
                    ReadingPositionBackupRecord(p.documentId, p.pageIndex, p.pageOffsetFraction, p.zoom, p.updatedAt)
                },
                readingSessions = db.readingSessionDao().all().map { rs ->
                    ReadingSessionBackupRecord(
                        sessionId = rs.sessionId,
                        documentId = rs.documentId,
                        startedAt = rs.startedAt,
                        endedAt = rs.endedAt,
                        durationMs = rs.durationMs,
                        pagesRead = rs.pagesRead,
                        startPage = rs.startPage,
                        endPage = rs.endPage,
                    )
                },
                revisions = revRecords,
                pageIdentities = db.pdfEditDao().allPageIdentitiesForAllDocuments().map { pi ->
                    PageIdentityBackupRecord(
                        identityId = pi.identityId,
                        documentId = pi.documentId,
                        revisionId = pi.revisionId,
                        stablePageId = pi.stablePageId,
                        currentPageIndex = pi.currentPageIndex,
                        sourcePageId = pi.sourcePageId,
                        sourceDocumentId = pi.sourceDocumentId,
                        pageFingerprint = pi.pageFingerprint,
                        rotationDegrees = pi.rotationDegrees,
                        deleted = pi.deleted,
                    )
                },
                importedPdfAnnotations = db.pdfEditDao().allImportedAnnotations().map { imp ->
                    ImportedPdfAnnotationBackupRecord(
                        importId = imp.importId,
                        documentId = imp.documentId,
                        revisionId = imp.revisionId,
                        pdfAnnotationName = imp.pdfAnnotationName,
                        pdfFingerprint = imp.pdfFingerprint,
                        pdfSubtype = imp.pdfSubtype,
                        pageIndex = imp.pageIndex,
                        stablePageId = imp.stablePageId,
                        lexpiraAnnotationId = imp.lexpiraAnnotationId,
                        lexpiraInkStrokeId = imp.lexpiraInkStrokeId,
                        portability = imp.portability,
                        preservedRaw = imp.preservedRaw,
                        importedAt = imp.importedAt,
                    )
                },
            )

            // 2. Collect Ink section
            val encoder = Base64.getEncoder()
            val inkSection = InkBackupSection(
                strokes = db.inkStrokeDao().all().map { s ->
                    InkStrokeBackupRecord(
                        strokeId = s.strokeId,
                        documentId = s.documentId,
                        documentRevision = s.documentRevision,
                        pageIndex = s.pageIndex,
                        brushPresetId = s.brushPresetId,
                        colorArgb = s.colorArgb,
                        baseThickness = s.baseThickness,
                        opacity = s.opacity,
                        pressureSensitivity = s.pressureSensitivity,
                        coordinateSpaceVersion = s.coordinateSpaceVersion,
                        samplesBase64 = encoder.encodeToString(s.samplesBlob),
                        brushFamilyBase64 = s.brushFamilyBlob?.let(encoder::encodeToString),
                        boundsLeft = s.boundsLeft,
                        boundsTop = s.boundsTop,
                        boundsRight = s.boundsRight,
                        boundsBottom = s.boundsBottom,
                        zOrder = s.zOrder,
                        createdAt = s.createdAt,
                        updatedAt = s.updatedAt,
                    )
                },
                brushPresets = db.brushPresetDao().all().map { bp ->
                    BrushPresetBackupRecord(
                        presetId = bp.presetId,
                        name = bp.name,
                        kind = bp.kind,
                        colorArgb = bp.colorArgb,
                        thickness = bp.thickness,
                        opacity = bp.opacity,
                        pressureSensitivity = bp.pressureSensitivity,
                        tiltSensitivity = bp.tiltSensitivity,
                        pinch = bp.pinch,
                        slantDegrees = bp.slantDegrees,
                        tipScaleX = bp.tipScaleX,
                        tipScaleY = bp.tipScaleY,
                        cornerRounding = bp.cornerRounding,
                        brushFamilyBase64 = bp.brushFamilyBlob?.let(encoder::encodeToString),
                        isBuiltin = bp.isBuiltin,
                        sortOrder = bp.sortOrder,
                    )
                },
            )

            // 3. Collect Research section + figure excerpt PNG files
            val excerptFilesToBundle = LinkedHashMap<String, File>()
            val excerptRecords = db.figureExcerptDao().all().map { ex ->
                val imgFile = WorkspaceBackupCryptoAndSafety.resolveContainedFile(excDir, ex.imageFileName)
                    ?.takeIf { it.isFile }
                val archiveEntry = if (imgFile != null) {
                    val safeName = "${WorkspaceBackupFormat.DIR_EXCERPTS}${imgFile.name}"
                    excerptFilesToBundle[safeName] = imgFile
                    safeName
                } else {
                    null
                }
                FigureExcerptBackupRecord(
                    excerptId = ex.excerptId,
                    documentId = ex.documentId,
                    documentTitleSnapshot = ex.documentTitleSnapshot,
                    pageIndex = ex.pageIndex,
                    cropRectJson = ex.cropRectJson,
                    imageFileName = ex.imageFileName,
                    caption = ex.caption,
                    ocrText = ex.ocrText,
                    createdAt = ex.createdAt,
                    bundledArchiveEntry = archiveEntry,
                )
            }

            val researchSection = ResearchWorkspaceBackupSection(
                annotations = db.annotationDao().allAnnotations().map { a ->
                    AnnotationBackupRecord(
                        annotationId = a.annotationId,
                        documentId = a.documentId,
                        documentRevision = a.documentRevision,
                        type = a.type,
                        authorLocalId = a.authorLocalId,
                        colorArgb = a.colorArgb,
                        opacity = a.opacity,
                        title = a.title,
                        content = a.content,
                        payloadJson = a.payloadJson,
                        createdAt = a.createdAt,
                        updatedAt = a.updatedAt,
                        deletedAt = a.deletedAt,
                        annotationVersion = a.annotationVersion,
                    )
                },
                textAnchors = db.annotationDao().allAnchors().map { ta ->
                    TextAnchorBackupRecord(
                        anchorId = ta.anchorId,
                        annotationId = ta.annotationId,
                        documentId = ta.documentId,
                        documentRevision = ta.documentRevision,
                        ordinal = ta.ordinal,
                        startPageIndex = ta.startPageIndex,
                        endPageIndex = ta.endPageIndex,
                        selectedText = ta.selectedText,
                        exactTextHash = ta.exactTextHash,
                        prefixText = ta.prefixText,
                        suffixText = ta.suffixText,
                        startTextOffset = ta.startTextOffset,
                        endTextOffset = ta.endTextOffset,
                        pageGeometryJson = ta.pageGeometryJson,
                        extractionMethod = ta.extractionMethod,
                        extractionVersion = ta.extractionVersion,
                        anchorVersion = ta.anchorVersion,
                        createdAt = ta.createdAt,
                        updatedAt = ta.updatedAt,
                    )
                },
                commentThreads = db.commentDao().allThreads().map { t ->
                    CommentThreadBackupRecord(t.threadId, t.annotationId, t.rootCommentId, t.createdAt, t.updatedAt)
                },
                comments = db.commentDao().allComments().map { c ->
                    CommentBackupRecord(c.commentId, c.threadId, c.parentCommentId, c.body, c.status, c.createdAt, c.updatedAt)
                },
                tags = db.tagDao().all().map { t ->
                    TagBackupRecord(t.tagId, t.name, t.normalizedName, t.colorArgb, t.createdAt)
                },
                annotationTags = db.tagDao().allAssignments().map { at ->
                    AnnotationTagBackupRecord(at.annotationId, at.tagId)
                },
                collections = db.collectionDao().all().map { c ->
                    CollectionBackupRecord(c.collectionId, c.name, c.description, c.createdAt)
                },
                collectionItems = db.collectionDao().allMemberships().map { ci ->
                    CollectionItemBackupRecord(ci.collectionId, ci.annotationId)
                },
                relations = db.relationDao().all().map { r ->
                    RelationBackupRecord(r.relationId, r.fromType, r.fromId, r.relation, r.toType, r.toId, r.createdAt)
                },
                categories = db.categoryDao().all().map { cat ->
                    CategoryBackupRecord(cat.categoryId, cat.name, cat.colorArgb, cat.sortOrder)
                },
                synthesisMatrices = db.synthesisMatrixDao().allMatrices().map { sm ->
                    SynthesisMatrixBackupRecord(sm.matrixId, sm.title, sm.description, sm.collectionId, sm.createdAt, sm.updatedAt)
                },
                matrixColumns = db.synthesisMatrixDao().allColumns().map { mc ->
                    MatrixColumnBackupRecord(mc.columnId, mc.matrixId, mc.title, mc.sortOrder, mc.columnType)
                },
                matrixCells = db.synthesisMatrixDao().allCells().map { cell ->
                    MatrixCellBackupRecord(
                        cellId = cell.cellId,
                        matrixId = cell.matrixId,
                        documentId = cell.documentId,
                        columnId = cell.columnId,
                        content = cell.content,
                        linkedAnnotationIdsJson = cell.linkedAnnotationIdsJson,
                        updatedAt = cell.updatedAt,
                    )
                },
                concepts = db.researchRagDao().allConcepts().map { con ->
                    ResearchConceptBackupRecord(
                        conceptId = con.conceptId,
                        canonicalName = con.canonicalName,
                        normalizedName = con.normalizedName,
                        description = con.description,
                        domainHint = con.domainHint,
                        extractionMethod = con.extractionMethod,
                        modelProvenance = con.modelProvenance,
                        reviewStatus = con.reviewStatus,
                        createdAt = con.createdAt,
                        updatedAt = con.updatedAt,
                    )
                },
                conceptOccurrences = db.researchRagDao().allOccurrences().map { occ ->
                    ConceptOccurrenceBackupRecord(
                        occurrenceId = occ.occurrenceId,
                        conceptId = occ.conceptId,
                        documentId = occ.documentId,
                        documentRevisionId = occ.documentRevisionId,
                        stablePageId = occ.stablePageId,
                        pageIndex = occ.pageIndex,
                        chunkId = occ.chunkId,
                        annotationId = occ.annotationId,
                        relationType = occ.relationType,
                        evidenceQuote = occ.evidenceQuote,
                        confidence = occ.confidence,
                        extractionMethod = occ.extractionMethod,
                        modelProvenance = occ.modelProvenance,
                        confirmedByUser = occ.confirmedByUser,
                        createdAt = occ.createdAt,
                    )
                },
                figureExcerpts = excerptRecords,
            )

            // 4. Collect Learning & FSRS section
            val learningEnvelope = learningBackupService.buildBackupEnvelope(deckId = null)
            // Also include undone review events so audit/undo state survives full workspace backup
            val allEventsDomain = db.reviewEventDao().allIncludingUndone().map(LearningEntityMappers::toDomain)
            val learningSection = LearningWorkspaceBackupSection(
                learningData = learningEnvelope.data.copy(reviewEvents = allEventsDomain),
                noteTagMappings = db.learningNoteTagDao().allMappings().map { lnt ->
                    LearningNoteTagBackupRecord(lnt.noteId, lnt.tagId)
                },
                vocabularyCaptures = db.vocabularyDao().all().map { vc ->
                    VocabularyCaptureBackupRecord(
                        captureId = vc.captureId,
                        surfaceForm = vc.surfaceForm,
                        lemma = vc.lemma,
                        normalizedLemma = vc.normalizedLemma,
                        sourceLanguage = vc.sourceLanguage,
                        targetLanguage = vc.targetLanguage,
                        selectedSenseId = vc.selectedSenseId,
                        contextualMeaning = vc.contextualMeaning,
                        sourceSentence = vc.sourceSentence,
                        translatedSentence = vc.translatedSentence,
                        documentId = vc.documentId,
                        documentRevision = vc.documentRevision,
                        pageIndex = vc.pageIndex,
                        documentAnchorId = vc.documentAnchorId,
                        alternativeMeaningsJson = vc.alternativeMeaningsJson,
                        selectedSynonymsJson = vc.selectedSynonymsJson,
                        pronunciationIpa = vc.pronunciationIpa,
                        provenanceJson = vc.provenanceJson,
                        savedAt = vc.savedAt,
                        schemaVersion = vc.schemaVersion,
                    )
                },
                vocabularyReviews = db.vocabularyReviewDao().all().map { vr ->
                    VocabularyReviewBackupRecord(
                        captureId = vr.captureId,
                        dueAt = vr.dueAt,
                        intervalDays = vr.intervalDays,
                        repetitions = vr.repetitions,
                        ease = vr.ease,
                        lapses = vr.lapses,
                        lastReviewedAt = vr.lastReviewedAt,
                    )
                },
                practiceAttempts = db.practiceAttemptDao().all().map { pa ->
                    PracticeAttemptBackupRecord(
                        attemptId = pa.attemptId,
                        cardId = pa.cardId,
                        learningNoteId = pa.learningNoteId,
                        mode = pa.mode,
                        userResponse = pa.userResponse,
                        expectedAnswer = pa.expectedAnswer,
                        evaluatorMatch = pa.evaluatorMatch,
                        userAcceptedCorrect = pa.userAcceptedCorrect,
                        durationMs = pa.durationMs,
                        attemptedAt = pa.attemptedAt,
                    )
                },
            )

            // 5. Collect strictly non-secret AI routing & general preferences
            val prefs = preferenceSource.preferences.first()
            val aiSection = NonSecretAiBackupSection(
                activeProviderId = prefs.ai.providerId,
                activeModelId = prefs.ai.modelId,
                cloudProcessingEnabled = prefs.ai.cloudProcessingEnabled,
                sendSelectedTextOnly = prefs.ai.sendSelectedTextOnly,
                showDataPreview = prefs.ai.showDataPreview,
                // Never carry silent consent across backup restores.
                rememberConsent = false,
                requestTimeoutMs = prefs.ai.requestTimeoutMs,
                maxOutputTokens = prefs.ai.maxOutputTokens,
                responseLanguage = prefs.ai.responseLanguage,
                translationTargetLanguage = prefs.ai.translationTargetLanguage,
                webSearchForTranslation = prefs.ai.webSearchForTranslation,
                contextLengthChars = prefs.ai.contextLengthChars,
                customProviders = prefs.ai.customProviders.map(WorkspaceBackupCryptoAndSafety::sanitizeProviderProfile),
                providerModels = prefs.ai.providerModels,
                fallbackPolicy = prefs.ai.fallbackPolicy,
                approvedFallbackProviderIds = prefs.ai.approvedFallbackProviderIds.sorted(),
                taskRoutes = prefs.ai.taskRoutes,
                allowRemoteBulkEmbedding = prefs.ai.allowRemoteBulkEmbedding,
                dailyTokenBudget = prefs.ai.dailyTokenBudget,
                dbConnections = db.aiV2MetricsDao().allConnections().map { conn ->
                    AiConnectionBackupRecord(
                        connectionId = conn.connectionId,
                        definitionId = conn.definitionId,
                        displayName = conn.displayName,
                        baseUrl = WorkspaceBackupCryptoAndSafety.sanitizeUrlNoCredentials(conn.baseUrl),
                        protocol = conn.protocol,
                        authScheme = conn.authScheme,
                        isLocal = conn.isLocal,
                        allowCleartextLan = conn.allowCleartextLan,
                        enabled = conn.enabled,
                        requiresApiKey = conn.requiresApiKey,
                        defaultModelId = conn.defaultModelId,
                        defaultEmbeddingModelId = conn.defaultEmbeddingModelId,
                        defaultRerankModelId = conn.defaultRerankModelId,
                        defaultVisionModelId = conn.defaultVisionModelId,
                        createdAt = conn.createdAt,
                        updatedAt = conn.updatedAt,
                    )
                },
                dbTaskRoutes = db.aiV2MetricsDao().allTaskRoutes().map { r ->
                    AiDbTaskRouteBackupRecord(r.taskType, r.connectionId, r.modelId, r.fallbackPolicy, r.enabled, r.updatedAt)
                },
                generalPreferences = NonSecretGeneralPrefsBackupRecord(
                    appLanguage = prefs.appLanguage,
                    appThemeMode = prefs.appThemeMode,
                    globalAppearanceId = prefs.globalAppearanceId,
                    autoNightAppearanceId = prefs.autoNightAppearanceId,
                    readerLayoutMode = prefs.readerLayoutMode,
                    lockHorizontalPan = prefs.lockHorizontalPan,
                    sPenButtonAction = prefs.sPenButtonAction,
                    hoverButtonScrollMode = prefs.hoverButtonScrollMode,
                    hoverButtonScrollStepFraction = prefs.hoverButtonScrollStepFraction,
                    hoverButtonScrollSpeed = prefs.hoverButtonScrollSpeed,
                    holdToSnapEnabled = prefs.holdToSnapEnabled,
                    straightHighlighterEnabled = prefs.straightHighlighterEnabled,
                    eraserPartialMode = prefs.eraserPartialMode,
                    eraserHighlighterOnly = prefs.eraserHighlighterOnly,
                    eraserDiameterDp = prefs.eraserDiameterDp,
                    documentExtendedMargins = prefs.documentExtendedMargins,
                    directFsrsCardOnWordSave = prefs.directFsrsCardOnWordSave,
                    ocrScript = prefs.ocrScript,
                ),
            )

            // Encode JSON payloads and enforce zero-secret guard on outgoing sections.
            val jsonEntries = linkedMapOf(
                WorkspaceBackupFormat.ENTRY_LIBRARY to json.encodeToString(LibraryBackupSection.serializer(), librarySection),
                WorkspaceBackupFormat.ENTRY_INK to json.encodeToString(InkBackupSection.serializer(), inkSection),
                WorkspaceBackupFormat.ENTRY_RESEARCH to json.encodeToString(ResearchWorkspaceBackupSection.serializer(), researchSection),
                WorkspaceBackupFormat.ENTRY_LEARNING to json.encodeToString(LearningWorkspaceBackupSection.serializer(), learningSection),
                WorkspaceBackupFormat.ENTRY_AI_CONFIG to json.encodeToString(NonSecretAiBackupSection.serializer(), aiSection),
            )

            val secretCheck = WorkspaceBackupCryptoAndSafety.assertContainsNoSecrets(
                jsonEntries.getValue(WorkspaceBackupFormat.ENTRY_AI_CONFIG),
                WorkspaceBackupFormat.ENTRY_AI_CONFIG,
            )
            if (secretCheck is AppResult.Err) return secretCheck

            val digests = LinkedHashMap<String, BackupEntryDigest>()
            val encodedJsonBytes = LinkedHashMap<String, ByteArray>()
            for ((entryName, content) in jsonEntries) {
                val bytes = content.toByteArray(Charsets.UTF_8)
                encodedJsonBytes[entryName] = bytes
                digests[entryName] = BackupEntryDigest(
                    sha256 = WorkspaceBackupCryptoAndSafety.sha256Hex(bytes),
                    sizeBytes = bytes.size.toLong(),
                )
            }
            for ((entryName, file) in excerptFilesToBundle) {
                digests[entryName] = BackupEntryDigest(
                    sha256 = WorkspaceBackupCryptoAndSafety.sha256Hex(file),
                    sizeBytes = file.length(),
                )
            }
            for ((entryName, file) in pdfFilesToBundle) {
                digests[entryName] = BackupEntryDigest(
                    sha256 = WorkspaceBackupCryptoAndSafety.sha256Hex(file),
                    sizeBytes = file.length(),
                )
            }

            val counts = WorkspaceSectionCounts(
                documents = librarySection.documents.size,
                revisions = librarySection.revisions.size,
                shelves = librarySection.shelves.size,
                bookmarks = librarySection.bookmarks.size,
                inkStrokes = inkSection.strokes.size,
                brushPresets = inkSection.brushPresets.size,
                annotations = researchSection.annotations.size,
                comments = researchSection.comments.size,
                tags = researchSection.tags.size,
                collections = researchSection.collections.size,
                relations = researchSection.relations.size,
                categories = researchSection.categories.size,
                synthesisMatrices = researchSection.synthesisMatrices.size,
                researchConcepts = researchSection.concepts.size,
                figureExcerpts = researchSection.figureExcerpts.size,
                vocabularyCaptures = learningSection.vocabularyCaptures.size,
                learningDecks = learningSection.learningData.decks.size,
                learningNotes = learningSection.learningData.notes.size,
                studyCards = learningSection.learningData.cards.size,
                reviewEvents = learningSection.learningData.reviewEvents.size,
                incrementalReadingItems = learningSection.learningData.incrementalReadingItems.size,
                aiConnections = aiSection.customProviders.size + aiSection.dbConnections.size,
                aiTaskRoutes = aiSection.taskRoutes.size + aiSection.dbTaskRoutes.size,
                bundledExcerptFiles = excerptFilesToBundle.size,
                bundledPdfFiles = pdfFilesToBundle.size,
            )

            val innerManifest = WorkspaceBackupManifest(
                format = WorkspaceBackupFormat.FORMAT_IDENTIFIER,
                formatVersion = WorkspaceBackupFormat.CURRENT_FORMAT_VERSION,
                createdAtMillis = now,
                encrypted = false,
                includePdfs = includePdfs,
                entryDigests = digests,
                sectionCounts = counts,
            )
            val innerManifestBytes = prettyJson.encodeToString(WorkspaceBackupManifest.serializer(), innerManifest)
                .toByteArray(Charsets.UTF_8)

            val useEncryption = password != null && password.isNotEmpty()
            val targetZipForInner = if (useEncryption) innerStagingFile else stagingOutFile

            FileOutputStream(targetZipForInner).use { fos ->
                ZipOutputStream(fos).use { zos ->
                    writeZipBytes(zos, WorkspaceBackupFormat.ENTRY_MANIFEST, innerManifestBytes)
                    for ((entryName, bytes) in encodedJsonBytes) {
                        writeZipBytes(zos, entryName, bytes)
                    }
                    for ((entryName, file) in excerptFilesToBundle) {
                        writeZipFile(zos, entryName, file)
                    }
                    for ((entryName, file) in pdfFilesToBundle) {
                        writeZipFile(zos, entryName, file)
                    }
                    zos.finish()
                }
                fos.flush()
                runCatching { fos.fd.sync() }
            }

            val finalManifestBytes: ByteArray
            if (password != null && password.isNotEmpty()) {
                val innerBytes = innerStagingFile.readBytes()
                val encryptedRes = WorkspaceBackupCryptoAndSafety.encryptInnerArchive(
                    innerZipBytes = innerBytes,
                    password = password,
                    createdAtMillis = now,
                    formatVersion = WorkspaceBackupFormat.CURRENT_FORMAT_VERSION,
                    kdfIterations = kdfIterations,
                )
                if (encryptedRes is AppResult.Err) return encryptedRes
                val enc = (encryptedRes as AppResult.Ok).value

                val outerManifest = WorkspaceBackupManifest(
                    format = WorkspaceBackupFormat.FORMAT_IDENTIFIER,
                    formatVersion = WorkspaceBackupFormat.CURRENT_FORMAT_VERSION,
                    createdAtMillis = now,
                    encrypted = true,
                    includePdfs = includePdfs,
                    kdfAlgorithm = WorkspaceBackupCryptoAndSafety.KDF_ALGORITHM,
                    kdfIterations = enc.kdfIterations,
                    saltBase64 = enc.saltBase64,
                    ivBase64 = enc.ivBase64,
                    cipherAlgorithm = WorkspaceBackupCryptoAndSafety.CIPHER_ALGORITHM,
                    tagBits = WorkspaceBackupCryptoAndSafety.GCM_TAG_BITS,
                    ciphertextSha256 = enc.ciphertextSha256,
                    ciphertextSizeBytes = enc.ciphertext.size.toLong(),
                )
                finalManifestBytes = prettyJson.encodeToString(WorkspaceBackupManifest.serializer(), outerManifest)
                    .toByteArray(Charsets.UTF_8)

                FileOutputStream(stagingOutFile).use { fos ->
                    ZipOutputStream(fos).use { zos ->
                        writeZipBytes(zos, WorkspaceBackupFormat.ENTRY_MANIFEST, finalManifestBytes)
                        writeZipBytes(zos, WorkspaceBackupFormat.ENTRY_ENCRYPTED_PAYLOAD, enc.ciphertext)
                        zos.finish()
                    }
                    fos.flush()
                    runCatching { fos.fd.sync() }
                }
            } else {
                finalManifestBytes = innerManifestBytes
            }

            // Self-verify staged header before returning success.
            val verifyHeader = stagingOutFile.inputStream().use(::inspectArchiveHeader)
            if (verifyHeader is AppResult.Err) return verifyHeader

            return AppResult.Ok(
                WorkspaceExportSummary(
                    archiveSizeBytes = stagingOutFile.length(),
                    encrypted = useEncryption,
                    includePdfs = includePdfs,
                    counts = counts,
                    manifestSha256 = WorkspaceBackupCryptoAndSafety.sha256Hex(finalManifestBytes),
                ),
            )
        } finally {
            innerStagingFile.delete()
        }
    }

    private fun writeZipBytes(zos: ZipOutputStream, entryName: String, bytes: ByteArray) {
        val entry = ZipEntry(entryName)
        zos.putNextEntry(entry)
        zos.write(bytes)
        zos.closeEntry()
    }

    private fun writeZipFile(zos: ZipOutputStream, entryName: String, file: File) {
        val entry = ZipEntry(entryName)
        zos.putNextEntry(entry)
        file.inputStream().use { it.copyTo(zos) }
        zos.closeEntry()
    }

    // ---- Header Inspection, Unpacking & Dry-Run --------------------------------

    fun inspectArchiveHeader(archiveFile: File): AppResult<ArchiveHeaderInfo> {
        if (!archiveFile.isFile) {
            return AppResult.Err(AppError.NotFound("Backup archive file not found."))
        }
        return archiveFile.inputStream().use(::inspectArchiveHeader)
    }

    fun inspectArchiveHeader(inputStream: InputStream): AppResult<ArchiveHeaderInfo> {
        return try {
            var manifestBytes: ByteArray? = null
            ZipInputStream(inputStream).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (entry.isDirectory) {
                        zis.closeEntry()
                        continue
                    }
                    val pathCheck = WorkspaceBackupCryptoAndSafety.validateZipEntryPath(entry.name)
                    if (pathCheck is AppResult.Err) return pathCheck
                    if (entry.name == WorkspaceBackupFormat.ENTRY_MANIFEST) {
                        val readRes = WorkspaceBackupCryptoAndSafety.readBoundedBytes(
                            zis,
                            MAX_MANIFEST_BYTES,
                            entry.name,
                        )
                        if (readRes is AppResult.Err) return readRes
                        manifestBytes = (readRes as AppResult.Ok).value
                        break
                    }
                    zis.closeEntry()
                }
            }
            val rawManifest = manifestBytes
                ?: return AppResult.Err(AppError.InvalidResponse("Archive is missing manifest.json."))
            val manifest = parseAndValidateManifest(rawManifest)
                .let { if (it is AppResult.Err) return it else (it as AppResult.Ok).value }
            AppResult.Ok(
                ArchiveHeaderInfo(
                    encrypted = manifest.encrypted,
                    formatVersion = manifest.formatVersion,
                    createdAtMillis = manifest.createdAtMillis,
                    includePdfs = manifest.includePdfs,
                ),
            )
        } catch (e: Exception) {
            AppResult.Err(AppError.InvalidResponse("File is not a valid Tomevo backup archive."))
        }
    }

    suspend fun dryRunRestore(
        archiveFile: File,
        policy: WorkspaceConflictPolicy = WorkspaceConflictPolicy.MERGE_NEWEST,
        password: CharArray? = null,
    ): AppResult<WorkspaceDryRunReport> = withContext(Dispatchers.IO) {
        if (!archiveFile.isFile) {
            return@withContext AppResult.Err(AppError.NotFound("Backup archive file does not exist."))
        }
        archiveFile.inputStream().use { dryRunRestore(it, policy, password) }
    }

    suspend fun dryRunRestore(
        inputStream: InputStream,
        policy: WorkspaceConflictPolicy = WorkspaceConflictPolicy.MERGE_NEWEST,
        password: CharArray? = null,
    ): AppResult<WorkspaceDryRunReport> = withContext(Dispatchers.IO) {
        val unpackedRes = unpackAndVerifyArchive(inputStream, password, wasEncryptedOuter = false)
        if (unpackedRes is AppResult.Err) return@withContext unpackedRes
        val unpacked = (unpackedRes as AppResult.Ok).value
        try {
            buildDryRunReport(unpacked, policy)
        } finally {
            unpacked.binaryTempDir.deleteRecursively()
        }
    }

    // ---- Transactional Restore -------------------------------------------------

    suspend fun restoreFromFile(
        archiveFile: File,
        policy: WorkspaceConflictPolicy = WorkspaceConflictPolicy.MERGE_NEWEST,
        password: CharArray? = null,
        failureInjector: (() -> Unit)? = null,
    ): AppResult<WorkspaceRestoreSummary> = withContext(Dispatchers.IO) {
        if (!archiveFile.isFile) {
            return@withContext AppResult.Err(AppError.NotFound("Backup archive file does not exist."))
        }
        archiveFile.inputStream().use { restoreFromStream(it, policy, password, failureInjector) }
    }

    suspend fun restoreFromStream(
        inputStream: InputStream,
        policy: WorkspaceConflictPolicy = WorkspaceConflictPolicy.MERGE_NEWEST,
        password: CharArray? = null,
        failureInjector: (() -> Unit)? = null,
    ): AppResult<WorkspaceRestoreSummary> = withContext(Dispatchers.IO) {
        val unpackedRes = unpackAndVerifyArchive(inputStream, password, wasEncryptedOuter = false)
        if (unpackedRes is AppResult.Err) return@withContext unpackedRes
        val unpacked = (unpackedRes as AppResult.Ok).value

        val restoreStagingDir = File(filesDirProvider(), ".restore_staging_${UUID.randomUUID()}")
        try {
            val dryRunRes = buildDryRunReport(unpacked, policy)
            if (dryRunRes is AppResult.Err) return@withContext dryRunRes
            val dryRun = (dryRunRes as AppResult.Ok).value
            if (!dryRun.valid) {
                return@withContext AppResult.Err(
                    AppError.InvalidResponse(dryRun.errors.joinToString("; ")),
                )
            }

            // Stage binary files inside filesDir BEFORE starting the database transaction so
            // low-storage / IO failures abort cleanly with zero DB changes.
            val stagedDocsDir = File(restoreStagingDir, "documents").apply { mkdirs() }
            val stagedRevsDir = File(restoreStagingDir, "pdf_revisions").apply { mkdirs() }
            val stagedExcerptsDir = File(restoreStagingDir, "excerpts").apply { mkdirs() }

            for ((entryName, tempFile) in unpacked.binaryEntries) {
                when {
                    entryName.startsWith(WorkspaceBackupFormat.DIR_EXCERPTS) -> {
                        val leaf = entryName.removePrefix(WorkspaceBackupFormat.DIR_EXCERPTS)
                        val target = WorkspaceBackupCryptoAndSafety.resolveContainedFile(stagedExcerptsDir, leaf)
                            ?: return@withContext AppResult.Err(AppError.Security("Unsafe excerpt filename: $leaf"))
                        tempFile.copyTo(target, overwrite = true)
                    }
                    entryName.startsWith(WorkspaceBackupFormat.DIR_PDF_REVISIONS) -> {
                        val leaf = entryName.removePrefix(WorkspaceBackupFormat.DIR_PDF_REVISIONS)
                        val target = WorkspaceBackupCryptoAndSafety.resolveContainedFile(stagedRevsDir, leaf)
                            ?: return@withContext AppResult.Err(AppError.Security("Unsafe revision PDF filename: $leaf"))
                        tempFile.copyTo(target, overwrite = true)
                    }
                    entryName.startsWith(WorkspaceBackupFormat.DIR_PDFS) -> {
                        val leaf = entryName.removePrefix(WorkspaceBackupFormat.DIR_PDFS)
                        val target = WorkspaceBackupCryptoAndSafety.resolveContainedFile(stagedDocsDir, leaf)
                            ?: return@withContext AppResult.Err(AppError.Security("Unsafe PDF filename: $leaf"))
                        tempFile.copyTo(target, overwrite = true)
                    }
                }
            }

            val summary = executeTransactionalRestore(
                unpacked = unpacked,
                policy = policy,
                providersRequiringApiKey = dryRun.providersRequiringApiKey,
                warnings = dryRun.warnings,
                stagedDocsDir = stagedDocsDir,
                stagedRevsDir = stagedRevsDir,
                stagedExcerptsDir = stagedExcerptsDir,
                failureInjector = failureInjector,
            )
            AppResult.Ok(summary)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            AppResult.Err(AppError.Storage("Restore aborted due to storage error: ${e.message}", e))
        } catch (e: Exception) {
            AppResult.Err(AppError.Storage("Workspace restore failed and rolled back: ${e.message}", e))
        } finally {
            unpacked.binaryTempDir.deleteRecursively()
            restoreStagingDir.deleteRecursively()
        }
    }

    // ---- Internal Unpack & Validation ------------------------------------------

    private data class UnpackedWorkspaceArchive(
        val manifest: WorkspaceBackupManifest,
        val wasEncrypted: Boolean,
        val library: LibraryBackupSection,
        val ink: InkBackupSection,
        val research: ResearchWorkspaceBackupSection,
        val learning: LearningWorkspaceBackupSection,
        val aiConfig: NonSecretAiBackupSection,
        val binaryEntries: Map<String, File>,
        val binaryTempDir: File,
    )

    private fun parseAndValidateManifest(rawManifestBytes: ByteArray): AppResult<WorkspaceBackupManifest> {
        val manifest = try {
            json.decodeFromString(WorkspaceBackupManifest.serializer(), String(rawManifestBytes, Charsets.UTF_8))
        } catch (e: Exception) {
            return AppResult.Err(AppError.InvalidResponse("Backup manifest.json is malformed."))
        }
        if (manifest.format != WorkspaceBackupFormat.FORMAT_IDENTIFIER) {
            return AppResult.Err(AppError.InvalidResponse("Unsupported backup format '${manifest.format}'."))
        }
        if (manifest.formatVersion < 1 || manifest.formatVersion > WorkspaceBackupFormat.CURRENT_FORMAT_VERSION) {
            return AppResult.Err(
                AppError.FeatureUnavailable(
                    "Backup format version ${manifest.formatVersion} is newer than supported (${WorkspaceBackupFormat.CURRENT_FORMAT_VERSION}).",
                ),
            )
        }
        return AppResult.Ok(manifest)
    }

    private fun unpackAndVerifyArchive(
        inputStream: InputStream,
        password: CharArray?,
        wasEncryptedOuter: Boolean,
    ): AppResult<UnpackedWorkspaceArchive> {
        val binaryTempDir = File(stagingRootDir(), "unpack-${UUID.randomUUID()}").apply { mkdirs() }
        try {
            val seenNames = HashSet<String>()
            val inMemoryJsonOrPayload = LinkedHashMap<String, ByteArray>()
            val extractedBinaries = LinkedHashMap<String, File>()
            var cumulativeBytes = 0L

            ZipInputStream(inputStream).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (entry.isDirectory) {
                        val cleanDir = entry.name.trimEnd('/')
                        if (cleanDir != "excerpts" && cleanDir != "pdfs" && cleanDir != "pdfs/revisions") {
                            binaryTempDir.deleteRecursively()
                            return AppResult.Err(AppError.Security("Rejected unexpected directory in archive: '${entry.name}'"))
                        }
                        zis.closeEntry()
                        continue
                    }

                    val pathRes = WorkspaceBackupCryptoAndSafety.validateZipEntryPath(entry.name)
                    if (pathRes is AppResult.Err) {
                        binaryTempDir.deleteRecursively()
                        return pathRes
                    }
                    val safeName = (pathRes as AppResult.Ok).value
                    if (!seenNames.add(safeName)) {
                        binaryTempDir.deleteRecursively()
                        return AppResult.Err(AppError.Security("Duplicate archive entry '$safeName' rejected."))
                    }

                    val remainingAllowance = (maxArchiveUncompressedBytes - cumulativeBytes).coerceAtLeast(0L)
                    if (safeName.startsWith(WorkspaceBackupFormat.DIR_EXCERPTS) ||
                        safeName.startsWith(WorkspaceBackupFormat.DIR_PDFS)
                    ) {
                        val tempOut = File(binaryTempDir, "bin_${extractedBinaries.size}.dat")
                        var entryWritten = 0L
                        FileOutputStream(tempOut).use { fos ->
                            val buf = ByteArray(DEFAULT_BUFFER_SIZE)
                            while (true) {
                                val n = zis.read(buf)
                                if (n < 0) break
                                entryWritten += n
                                if (entryWritten > remainingAllowance) {
                                    binaryTempDir.deleteRecursively()
                                    return AppResult.Err(
                                        AppError.Storage("Archive exceeds maximum uncompressed size ($maxArchiveUncompressedBytes bytes)."),
                                    )
                                }
                                fos.write(buf, 0, n)
                            }
                        }
                        cumulativeBytes += entryWritten
                        extractedBinaries[safeName] = tempOut
                    } else {
                        val cap = minOf(remainingAllowance, maxArchiveUncompressedBytes)
                        val bytesRes = WorkspaceBackupCryptoAndSafety.readBoundedBytes(zis, cap, safeName)
                        if (bytesRes is AppResult.Err) {
                            binaryTempDir.deleteRecursively()
                            return bytesRes
                        }
                        val bytes = (bytesRes as AppResult.Ok).value
                        cumulativeBytes += bytes.size
                        inMemoryJsonOrPayload[safeName] = bytes
                    }
                    zis.closeEntry()
                }
            }

            val manifestBytes = inMemoryJsonOrPayload.remove(WorkspaceBackupFormat.ENTRY_MANIFEST)
            if (manifestBytes == null) {
                binaryTempDir.deleteRecursively()
                return AppResult.Err(AppError.InvalidResponse("Archive is missing manifest.json."))
            }
            val manifestRes = parseAndValidateManifest(manifestBytes)
            if (manifestRes is AppResult.Err) {
                binaryTempDir.deleteRecursively()
                return manifestRes
            }
            val manifest = (manifestRes as AppResult.Ok).value

            if (manifest.encrypted) {
                if (wasEncryptedOuter) {
                    binaryTempDir.deleteRecursively()
                    return AppResult.Err(AppError.Security("Nested encrypted backup archives are not permitted."))
                }
                val ciphertext = inMemoryJsonOrPayload.remove(WorkspaceBackupFormat.ENTRY_ENCRYPTED_PAYLOAD)
                if (ciphertext == null || inMemoryJsonOrPayload.isNotEmpty() || extractedBinaries.isNotEmpty()) {
                    binaryTempDir.deleteRecursively()
                    return AppResult.Err(AppError.Security("Encrypted archive contains unexpected plaintext entries."))
                }
                if (password == null || password.isEmpty()) {
                    binaryTempDir.deleteRecursively()
                    return AppResult.Err(AppError.Authentication("Archive is encrypted; password is required."))
                }
                val decryptedRes = WorkspaceBackupCryptoAndSafety.decryptInnerArchive(ciphertext, manifest, password)
                binaryTempDir.deleteRecursively()
                if (decryptedRes is AppResult.Err) return decryptedRes
                val innerBytes = (decryptedRes as AppResult.Ok).value
                return unpackAndVerifyArchive(ByteArrayInputStream(innerBytes), password = null, wasEncryptedOuter = true)
            }

            // Verify 1-to-1 SHA-256 digests and sizes against manifest.entryDigests
            val actualEntryNames = inMemoryJsonOrPayload.keys + extractedBinaries.keys
            val declaredNames = manifest.entryDigests.keys
            val undeclared = actualEntryNames - declaredNames
            if (undeclared.isNotEmpty()) {
                binaryTempDir.deleteRecursively()
                return AppResult.Err(
                    AppError.Security("Archive contains undeclared entries: ${undeclared.joinToString()}"),
                )
            }
            val missing = declaredNames - actualEntryNames
            if (missing.isNotEmpty()) {
                binaryTempDir.deleteRecursively()
                return AppResult.Err(
                    AppError.Security("Archive is missing declared entries: ${missing.joinToString()}"),
                )
            }

            for ((entryName, expectedDigest) in manifest.entryDigests) {
                val memBytes = inMemoryJsonOrPayload[entryName]
                val actualSize: Long
                val actualHash: String
                if (memBytes != null) {
                    actualSize = memBytes.size.toLong()
                    actualHash = WorkspaceBackupCryptoAndSafety.sha256Hex(memBytes)
                } else {
                    val binFile = extractedBinaries.getValue(entryName)
                    actualSize = binFile.length()
                    actualHash = WorkspaceBackupCryptoAndSafety.sha256Hex(binFile)
                }
                if (actualSize != expectedDigest.sizeBytes || !actualHash.equals(expectedDigest.sha256, ignoreCase = true)) {
                    binaryTempDir.deleteRecursively()
                    return AppResult.Err(
                        AppError.Security("SHA-256 manifest verification failed for '$entryName'."),
                    )
                }
            }

            fun decodeRequiredJson(name: String): AppResult<String> {
                val raw = inMemoryJsonOrPayload[name]
                    ?: return AppResult.Err(AppError.InvalidResponse("Archive is missing required section '$name'."))
                val text = String(raw, Charsets.UTF_8)
                val secretCheck = WorkspaceBackupCryptoAndSafety.assertContainsNoSecrets(text, name)
                if (secretCheck is AppResult.Err) return secretCheck
                return AppResult.Ok(text)
            }

            val libJson = decodeRequiredJson(WorkspaceBackupFormat.ENTRY_LIBRARY)
                .let { if (it is AppResult.Err) { binaryTempDir.deleteRecursively(); return it } else (it as AppResult.Ok).value }
            val inkJson = decodeRequiredJson(WorkspaceBackupFormat.ENTRY_INK)
                .let { if (it is AppResult.Err) { binaryTempDir.deleteRecursively(); return it } else (it as AppResult.Ok).value }
            val resJson = decodeRequiredJson(WorkspaceBackupFormat.ENTRY_RESEARCH)
                .let { if (it is AppResult.Err) { binaryTempDir.deleteRecursively(); return it } else (it as AppResult.Ok).value }
            val lrnJson = decodeRequiredJson(WorkspaceBackupFormat.ENTRY_LEARNING)
                .let { if (it is AppResult.Err) { binaryTempDir.deleteRecursively(); return it } else (it as AppResult.Ok).value }
            val aiJson = decodeRequiredJson(WorkspaceBackupFormat.ENTRY_AI_CONFIG)
                .let { if (it is AppResult.Err) { binaryTempDir.deleteRecursively(); return it } else (it as AppResult.Ok).value }

            val library = json.decodeFromString(LibraryBackupSection.serializer(), libJson)
            val ink = json.decodeFromString(InkBackupSection.serializer(), inkJson)
            val research = json.decodeFromString(ResearchWorkspaceBackupSection.serializer(), resJson)
            val learning = json.decodeFromString(LearningWorkspaceBackupSection.serializer(), lrnJson)
            val aiConfig = json.decodeFromString(NonSecretAiBackupSection.serializer(), aiJson)

            return AppResult.Ok(
                UnpackedWorkspaceArchive(
                    manifest = manifest,
                    wasEncrypted = wasEncryptedOuter,
                    library = library,
                    ink = ink,
                    research = research,
                    learning = learning,
                    aiConfig = aiConfig,
                    binaryEntries = extractedBinaries,
                    binaryTempDir = binaryTempDir,
                ),
            )
        } catch (e: Exception) {
            binaryTempDir.deleteRecursively()
            return AppResult.Err(AppError.InvalidResponse("Corrupted or unreadable backup archive: ${e.message}"))
        }
    }

    private suspend fun buildDryRunReport(
        unpacked: UnpackedWorkspaceArchive,
        policy: WorkspaceConflictPolicy,
    ): AppResult<WorkspaceDryRunReport> {
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        fun verifySafeId(label: String, id: String?) {
            if (id == null) return
            if (id.contains("..") || id.contains("file://", ignoreCase = true) || id.contains("content://", ignoreCase = true)) {
                errors += "$label contains unsafe path/URI characters."
            }
        }

        val docIds = HashSet<String>()
        for (doc in unpacked.library.documents) {
            verifySafeId("Document ${doc.documentId}", doc.documentId)
            if (doc.localFileName != null && !WorkspaceBackupCryptoAndSafety.isSafeLeafFileName(doc.localFileName)) {
                errors += "Document '${doc.documentId}' has unsafe localFileName '${doc.localFileName}'."
            }
            if (!docIds.add(doc.documentId)) {
                errors += "Duplicate documentId '${doc.documentId}' in library_metadata.json."
            }
        }
        for (ex in unpacked.research.figureExcerpts) {
            verifySafeId("Excerpt ${ex.excerptId}", ex.excerptId)
            if (!WorkspaceBackupCryptoAndSafety.isSafeLeafFileName(ex.imageFileName)) {
                errors += "Figure excerpt '${ex.excerptId}' has unsafe imageFileName '${ex.imageFileName}'."
            }
        }
        for (preset in unpacked.learning.learningData.presets) {
            val check = scheduler.validateConfiguration(preset.configuration)
            if (check.isFailure) {
                errors += "Invalid FSRS preset '${preset.id}': ${check.exceptionOrNull()?.message}"
            }
        }
        for (stateEntry in unpacked.learning.learningData.schedulingStates) {
            val check = scheduler.validateState(stateEntry.state)
            if (check.isFailure) {
                errors += "Invalid FSRS card state '${stateEntry.cardId}': ${check.exceptionOrNull()?.message}"
            }
        }

        val decoder = Base64.getDecoder()
        for (stroke in unpacked.ink.strokes) {
            verifySafeId("InkStroke ${stroke.strokeId}", stroke.strokeId)
            val decoded = runCatching { decoder.decode(stroke.samplesBase64) }.getOrNull()
            if (decoded == null || decoded.isEmpty()) {
                errors += "Ink stroke '${stroke.strokeId}' has invalid Base64 sample payload."
            }
        }

        // Compute conflict preview against current local DB
        val existingDocs = db.documentDao().all().associateBy { it.documentId }
        val existingAnns = db.annotationDao().allAnnotations().associateBy { it.annotationId }
        val existingStrokes = db.inkStrokeDao().all().associateBy { it.strokeId }
        val existingNotes = db.learningNoteDao().all().associateBy { it.noteId }
        val existingCards = db.studyCardDao().all().associateBy { it.cardId }
        val existingEvents = db.reviewEventDao().allIncludingUndone().mapTo(HashSet()) { it.eventId }

        var wouldInsert = 0
        var wouldUpdate = 0
        var wouldSkip = 0
        val totalExistingPrimaryEntities = existingDocs.size + existingAnns.size +
            existingStrokes.size + existingNotes.size + existingCards.size

        fun tallyTimestamped(id: String, incomingUpdatedAt: Long, localUpdatedAt: Long?) {
            when (policy) {
                WorkspaceConflictPolicy.REPLACE_ALL -> {
                    if (localUpdatedAt == null) wouldInsert++ else wouldUpdate++
                }
                WorkspaceConflictPolicy.SKIP_EXISTING -> {
                    if (localUpdatedAt == null) wouldInsert++ else wouldSkip++
                }
                WorkspaceConflictPolicy.MERGE_NEWEST -> {
                    when {
                        localUpdatedAt == null -> wouldInsert++
                        incomingUpdatedAt > localUpdatedAt -> wouldUpdate++
                        else -> wouldSkip++
                    }
                }
            }
        }

        for (d in unpacked.library.documents) {
            tallyTimestamped(d.documentId, d.lastOpenedAt, existingDocs[d.documentId]?.lastOpenedAt)
        }
        for (a in unpacked.research.annotations) {
            tallyTimestamped(a.annotationId, a.updatedAt, existingAnns[a.annotationId]?.updatedAt)
        }
        for (s in unpacked.ink.strokes) {
            tallyTimestamped(s.strokeId, s.updatedAt, existingStrokes[s.strokeId]?.updatedAt)
        }
        for (n in unpacked.learning.learningData.notes) {
            tallyTimestamped(n.id, n.updatedAt, existingNotes[n.id]?.updatedAt)
        }
        for (c in unpacked.learning.learningData.cards) {
            tallyTimestamped(c.id, c.updatedAt, existingCards[c.id]?.updatedAt)
        }
        for (ev in unpacked.learning.learningData.reviewEvents) {
            if (ev.id in existingEvents && policy != WorkspaceConflictPolicy.REPLACE_ALL) {
                wouldSkip++
            } else {
                wouldInsert++
            }
        }

        val providersRequiringKey = buildList {
            for (p in unpacked.aiConfig.customProviders) {
                if (p.requiresApiKey && !p.isLocalEndpoint()) add(p.displayName)
            }
            for (c in unpacked.aiConfig.dbConnections) {
                if (c.requiresApiKey && !c.isLocal) add(c.displayName)
            }
            if (unpacked.aiConfig.activeProviderId != "disabled" &&
                unpacked.aiConfig.activeProviderId == "evren"
            ) {
                add("EVREN")
            }
        }.distinct()

        if (providersRequiringKey.isNotEmpty()) {
            warnings += "API keys are never included in backups. Re-enter credentials in AI Settings for: ${providersRequiringKey.joinToString(", ")}."
        }
        if (!unpacked.manifest.includePdfs && unpacked.library.documents.isNotEmpty()) {
            warnings += "Archive does not bundle raw PDF files; library metadata and notes will link to matching local PDFs or await re-import."
        }

        val counts = WorkspaceSectionCounts(
            documents = unpacked.library.documents.size,
            revisions = unpacked.library.revisions.size,
            shelves = unpacked.library.shelves.size,
            bookmarks = unpacked.library.bookmarks.size,
            inkStrokes = unpacked.ink.strokes.size,
            brushPresets = unpacked.ink.brushPresets.size,
            annotations = unpacked.research.annotations.size,
            comments = unpacked.research.comments.size,
            tags = unpacked.research.tags.size,
            collections = unpacked.research.collections.size,
            relations = unpacked.research.relations.size,
            categories = unpacked.research.categories.size,
            synthesisMatrices = unpacked.research.synthesisMatrices.size,
            researchConcepts = unpacked.research.concepts.size,
            figureExcerpts = unpacked.research.figureExcerpts.size,
            vocabularyCaptures = unpacked.learning.vocabularyCaptures.size,
            learningDecks = unpacked.learning.learningData.decks.size,
            learningNotes = unpacked.learning.learningData.notes.size,
            studyCards = unpacked.learning.learningData.cards.size,
            reviewEvents = unpacked.learning.learningData.reviewEvents.size,
            incrementalReadingItems = unpacked.learning.learningData.incrementalReadingItems.size,
            aiConnections = unpacked.aiConfig.customProviders.size + unpacked.aiConfig.dbConnections.size,
            aiTaskRoutes = unpacked.aiConfig.taskRoutes.size + unpacked.aiConfig.dbTaskRoutes.size,
            bundledExcerptFiles = unpacked.binaryEntries.keys.count { it.startsWith(WorkspaceBackupFormat.DIR_EXCERPTS) },
            bundledPdfFiles = unpacked.binaryEntries.keys.count { it.startsWith(WorkspaceBackupFormat.DIR_PDFS) },
        )

        return AppResult.Ok(
            WorkspaceDryRunReport(
                valid = errors.isEmpty(),
                encrypted = unpacked.wasEncrypted,
                formatVersion = unpacked.manifest.formatVersion,
                createdAtMillis = unpacked.manifest.createdAtMillis,
                includePdfs = unpacked.manifest.includePdfs,
                policy = policy,
                counts = counts,
                wouldInsertCount = wouldInsert,
                wouldUpdateCount = wouldUpdate,
                wouldSkipCount = wouldSkip,
                wouldReplaceExistingCount = if (policy == WorkspaceConflictPolicy.REPLACE_ALL) totalExistingPrimaryEntities else 0,
                providersRequiringApiKey = providersRequiringKey,
                errors = errors,
                warnings = warnings,
            ),
        )
    }

    // ---- Transactional Execution -----------------------------------------------

    private suspend fun executeTransactionalRestore(
        unpacked: UnpackedWorkspaceArchive,
        policy: WorkspaceConflictPolicy,
        providersRequiringApiKey: List<String>,
        warnings: List<String>,
        stagedDocsDir: File,
        stagedRevsDir: File,
        stagedExcerptsDir: File,
        failureInjector: (() -> Unit)?,
    ): WorkspaceRestoreSummary {
        var restoredDocs = 0
        var restoredAnnotations = 0
        var restoredInk = 0
        var restoredNotes = 0
        var restoredCards = 0
        var restoredEvents = 0
        var restoredExcerpts = 0
        var restoredAiRoutes = 0
        var skippedExisting = 0

        val decoder = Base64.getDecoder()
        val docsDir = documentsDir()

        db.withTransaction {
            if (policy == WorkspaceConflictPolicy.REPLACE_ALL) {
                // Purge virtual FTS4 tables explicitly (SQLite FTS4 has no FK cascade).
                db.researchFtsDao().deleteAll()
                db.pdfSearchIndexDao().clearAllPdfPages()
                db.researchRagDao().clearAllChunkFts()

                db.learningNoteTagDao().deleteAll()
                db.practiceAttemptDao().deleteAll()
                db.studySessionDao().deleteAll()
                db.learningNoteDao().deleteAll()
                db.learningDeckDao().deleteAll()
                db.schedulerPresetDao().deleteAll()
                db.incrementalReadingDao().deleteAll()
                db.vocabularyReviewDao().deleteAll()
                db.vocabularyDao().deleteAll()

                db.synthesisMatrixDao().deleteAllMatrices()
                db.researchRagDao().deleteAllConcepts()
                db.figureExcerptDao().deleteAll()
                db.relationDao().deleteAll()
                db.collectionDao().deleteAllMemberships()
                db.collectionDao().deleteAllCollections()
                db.tagDao().deleteAllAssignments()
                db.tagDao().deleteAllTags()
                db.categoryDao().deleteAll()
                db.commentDao().deleteAllThreads()
                db.annotationDao().deleteAllAnchorHistory()
                db.annotationDao().deleteAllAnnotations()

                db.inkStrokeDao().deleteAll()
                db.brushPresetDao().deleteAll()

                db.libraryShelfDao().deleteAllMemberships()
                db.libraryShelfDao().deleteAllShelves()
                db.documentDao().deleteAll()

                db.aiV2MetricsDao().deleteAllTaskRoutes()
                db.aiV2MetricsDao().deleteAllConnections()
            }

            // 1. Restore Documents & Library tables
            val existingDocsById = db.documentDao().all().associateBy { it.documentId }.toMutableMap()
            val existingDocsByHash = existingDocsById.values
                .mapNotNull { doc -> doc.contentHash?.let { it to doc } }
                .toMap()

            for (doc in unpacked.library.documents) {
                val localExisting = existingDocsById[doc.documentId]
                if (policy == WorkspaceConflictPolicy.SKIP_EXISTING && localExisting != null) {
                    skippedExisting++
                    continue
                }
                if (policy == WorkspaceConflictPolicy.MERGE_NEWEST &&
                    localExisting != null &&
                    doc.lastOpenedAt <= localExisting.lastOpenedAt
                ) {
                    skippedExisting++
                    continue
                }

                val hasStagedPdf = doc.bundledArchiveEntry != null &&
                    doc.localFileName != null &&
                    File(stagedDocsDir, doc.localFileName).isFile
                val existingLocalPdfFile = localExisting?.localFileName
                    ?.let { WorkspaceBackupCryptoAndSafety.resolveContainedFile(docsDir, it) }
                    ?.takeIf { it.isFile }
                    ?: doc.contentHash?.let { existingDocsByHash[it]?.localFileName }
                        ?.let { WorkspaceBackupCryptoAndSafety.resolveContainedFile(docsDir, it) }
                        ?.takeIf { it.isFile }

                val resolvedFileName = when {
                    hasStagedPdf -> doc.localFileName
                    existingLocalPdfFile != null -> existingLocalPdfFile.name
                    else -> null
                }
                val resolvedStorageMode = if (resolvedFileName != null) "COPIED" else "REFERENCED"
                val resolvedSourceUri = localExisting?.sourceUri ?: "tomevo://backup/document/${doc.documentId}"
                val resolvedRevoked = resolvedFileName == null && (localExisting == null || localExisting.accessRevoked)

                val entity = DocumentEntity(
                    documentId = doc.documentId,
                    title = doc.title,
                    sourceUri = resolvedSourceUri,
                    storageMode = resolvedStorageMode,
                    localFileName = resolvedFileName,
                    sizeBytes = doc.sizeBytes,
                    pageCount = doc.pageCount,
                    mimeType = doc.mimeType,
                    contentHash = doc.contentHash,
                    documentRevision = doc.documentRevision,
                    addedAt = doc.addedAt,
                    lastOpenedAt = doc.lastOpenedAt,
                    accessRevoked = resolvedRevoked,
                    appearanceOverrideId = doc.appearanceOverrideId,
                )
                if (localExisting != null) {
                    // Use UPDATE rather than INSERT OR REPLACE so child FK rows (annotations, bookmarks, etc.) never cascade-delete!
                    db.documentDao().update(entity)
                } else {
                    db.documentDao().upsert(entity)
                }
                existingDocsById[doc.documentId] = entity
                restoredDocs++
            }

            for (meta in unpacked.library.metadata) {
                if (meta.documentId !in existingDocsById) continue
                val existingMeta = db.documentMetadataDao().getByDocumentId(meta.documentId)
                if (policy == WorkspaceConflictPolicy.SKIP_EXISTING && existingMeta != null) continue
                if (policy == WorkspaceConflictPolicy.MERGE_NEWEST &&
                    existingMeta != null &&
                    meta.updatedAt <= existingMeta.updatedAt
                ) {
                    continue
                }
                db.documentMetadataDao().upsert(
                    DocumentMetadataEntity(
                        documentId = meta.documentId,
                        displayTitle = meta.displayTitle,
                        authorsJson = meta.authorsJson,
                        publicationYear = meta.publicationYear,
                        venue = meta.venue,
                        volume = meta.volume,
                        issue = meta.issue,
                        pages = meta.pages,
                        doi = meta.doi,
                        arxivId = meta.arxivId,
                        isbn = meta.isbn,
                        citekey = meta.citekey,
                        abstractText = meta.abstractText,
                        readingStatus = meta.readingStatus,
                        pinned = meta.pinned,
                        domainHint = meta.domainHint,
                        metadataSource = meta.metadataSource,
                        updatedAt = meta.updatedAt,
                    ),
                )
            }

            val existingShelves = db.libraryShelfDao().listShelves().associateBy { it.shelfId }.toMutableMap()
            for (shelf in unpacked.library.shelves) {
                if (policy == WorkspaceConflictPolicy.SKIP_EXISTING && shelf.shelfId in existingShelves) continue
                val entity = LibraryShelfEntity(
                    shelfId = shelf.shelfId,
                    name = shelf.name,
                    description = shelf.description,
                    colorArgb = shelf.colorArgb,
                    sortOrder = shelf.sortOrder,
                    createdAt = shelf.createdAt,
                )
                db.libraryShelfDao().upsertShelf(entity)
                existingShelves[shelf.shelfId] = entity
            }
            val validMemberships = unpacked.library.shelfMemberships
                .filter { it.shelfId in existingShelves && it.documentId in existingDocsById }
                .map { ShelfDocumentEntity(it.shelfId, it.documentId) }
            if (validMemberships.isNotEmpty()) {
                db.libraryShelfDao().addDocumentsToShelf(validMemberships)
            }

            for (bm in unpacked.library.bookmarks) {
                if (bm.documentId !in existingDocsById) continue
                val existingBm = db.documentBookmarkDao().byId(bm.bookmarkId)
                if (policy == WorkspaceConflictPolicy.SKIP_EXISTING && existingBm != null) continue
                if (policy == WorkspaceConflictPolicy.MERGE_NEWEST &&
                    existingBm != null &&
                    bm.updatedAt <= existingBm.updatedAt
                ) {
                    continue
                }
                db.documentBookmarkDao().upsert(
                    DocumentBookmarkEntity(
                        bookmarkId = bm.bookmarkId,
                        documentId = bm.documentId,
                        pageIndex = bm.pageIndex,
                        pageOffsetFraction = bm.pageOffsetFraction,
                        label = bm.label,
                        colorArgb = bm.colorArgb,
                        createdAt = bm.createdAt,
                        updatedAt = bm.updatedAt,
                    ),
                )
            }

            for (pos in unpacked.library.readingPositions) {
                if (pos.documentId !in existingDocsById) continue
                val existingPos = db.readingPositionDao().get(pos.documentId)
                if (policy == WorkspaceConflictPolicy.SKIP_EXISTING && existingPos != null) continue
                if (policy == WorkspaceConflictPolicy.MERGE_NEWEST &&
                    existingPos != null &&
                    pos.updatedAt <= existingPos.updatedAt
                ) {
                    continue
                }
                db.readingPositionDao().upsert(
                    ReadingPositionEntity(pos.documentId, pos.pageIndex, pos.pageOffsetFraction, pos.zoom, pos.updatedAt),
                )
            }

            val existingSessionIds = db.readingSessionDao().all().mapTo(HashSet()) { it.sessionId }
            val newSessions = unpacked.library.readingSessions
                .filter { it.documentId in existingDocsById && (policy != WorkspaceConflictPolicy.SKIP_EXISTING || it.sessionId !in existingSessionIds) }
                .map { rs ->
                    ReadingSessionEntity(
                        sessionId = rs.sessionId,
                        documentId = rs.documentId,
                        startedAt = rs.startedAt,
                        endedAt = rs.endedAt,
                        durationMs = rs.durationMs,
                        pagesRead = rs.pagesRead,
                        startPage = rs.startPage,
                        endPage = rs.endPage,
                    )
                }
            if (newSessions.isNotEmpty()) {
                db.readingSessionDao().upsertAll(newSessions)
            }

            val restoredRevisionIds = db.pdfEditDao().allRevisions().mapTo(HashSet()) { it.revisionId }
            for (rev in unpacked.library.revisions) {
                if (rev.documentId !in existingDocsById) continue
                if (policy == WorkspaceConflictPolicy.SKIP_EXISTING && rev.revisionId in restoredRevisionIds) continue
                val hasWorkingCopy = rev.bundledWorkingArchiveEntry != null &&
                    rev.workingFileName != null &&
                    File(stagedRevsDir, rev.workingFileName).isFile
                db.pdfEditDao().upsertRevision(
                    DocumentRevisionEntity(
                        revisionId = rev.revisionId,
                        documentId = rev.documentId,
                        parentRevisionId = rev.parentRevisionId,
                        revisionNumber = rev.revisionNumber,
                        sourceFingerprint = rev.sourceFingerprint,
                        outputFingerprint = rev.outputFingerprint,
                        operationSummary = rev.operationSummary,
                        pageIdentityMapJson = rev.pageIdentityMapJson,
                        workingFileName = if (hasWorkingCopy) rev.workingFileName else null,
                        exportLocation = null,
                        revisionState = rev.revisionState,
                        createdAt = rev.createdAt,
                    ),
                )
                restoredRevisionIds += rev.revisionId
            }

            val validPageIdentities = unpacked.library.pageIdentities
                .filter { it.documentId in existingDocsById && it.revisionId in restoredRevisionIds }
                .map { pi ->
                    DocumentPageIdentityEntity(
                        identityId = pi.identityId,
                        documentId = pi.documentId,
                        revisionId = pi.revisionId,
                        stablePageId = pi.stablePageId,
                        currentPageIndex = pi.currentPageIndex,
                        sourcePageId = pi.sourcePageId,
                        sourceDocumentId = pi.sourceDocumentId,
                        pageFingerprint = pi.pageFingerprint,
                        rotationDegrees = pi.rotationDegrees,
                        deleted = pi.deleted,
                    )
                }
            if (validPageIdentities.isNotEmpty()) {
                db.pdfEditDao().upsertPageIdentities(validPageIdentities)
            }

            for (imp in unpacked.library.importedPdfAnnotations) {
                if (imp.documentId !in existingDocsById) continue
                val existingImp = db.pdfEditDao().importedAnnotationByFingerprint(imp.documentId, imp.pdfFingerprint)
                if (existingImp != null && policy == WorkspaceConflictPolicy.SKIP_EXISTING) continue
                db.pdfEditDao().upsertImportedAnnotation(
                    ImportedPdfAnnotationEntity(
                        importId = existingImp?.importId ?: imp.importId,
                        documentId = imp.documentId,
                        revisionId = imp.revisionId,
                        pdfAnnotationName = imp.pdfAnnotationName,
                        pdfFingerprint = imp.pdfFingerprint,
                        pdfSubtype = imp.pdfSubtype,
                        pageIndex = imp.pageIndex,
                        stablePageId = imp.stablePageId,
                        lexpiraAnnotationId = imp.lexpiraAnnotationId,
                        lexpiraInkStrokeId = imp.lexpiraInkStrokeId,
                        portability = imp.portability,
                        preservedRaw = imp.preservedRaw,
                        importedAt = imp.importedAt,
                    ),
                )
            }

            // 2. Restore Ink Brush Presets & Strokes
            for (bp in unpacked.ink.brushPresets) {
                if (policy == WorkspaceConflictPolicy.SKIP_EXISTING && db.brushPresetDao().byId(bp.presetId) != null) {
                    continue
                }
                db.brushPresetDao().upsert(
                    BrushPresetEntity(
                        presetId = bp.presetId,
                        name = bp.name,
                        kind = bp.kind,
                        colorArgb = bp.colorArgb,
                        thickness = bp.thickness,
                        opacity = bp.opacity,
                        pressureSensitivity = bp.pressureSensitivity,
                        tiltSensitivity = bp.tiltSensitivity,
                        pinch = bp.pinch,
                        slantDegrees = bp.slantDegrees,
                        tipScaleX = bp.tipScaleX,
                        tipScaleY = bp.tipScaleY,
                        cornerRounding = bp.cornerRounding,
                        brushFamilyBlob = bp.brushFamilyBase64?.let(decoder::decode),
                        isBuiltin = bp.isBuiltin,
                        sortOrder = bp.sortOrder,
                    ),
                )
            }

            val existingStrokes = db.inkStrokeDao().all().associateBy { it.strokeId }
            val strokesToUpsert = ArrayList<InkStrokeEntity>()
            for (s in unpacked.ink.strokes) {
                val localStroke = existingStrokes[s.strokeId]
                if (policy == WorkspaceConflictPolicy.SKIP_EXISTING && localStroke != null) {
                    skippedExisting++
                    continue
                }
                if (policy == WorkspaceConflictPolicy.MERGE_NEWEST &&
                    localStroke != null &&
                    s.updatedAt <= localStroke.updatedAt
                ) {
                    skippedExisting++
                    continue
                }
                strokesToUpsert += InkStrokeEntity(
                    strokeId = s.strokeId,
                    documentId = s.documentId,
                    documentRevision = s.documentRevision,
                    pageIndex = s.pageIndex,
                    brushPresetId = s.brushPresetId,
                    colorArgb = s.colorArgb,
                    baseThickness = s.baseThickness,
                    opacity = s.opacity,
                    pressureSensitivity = s.pressureSensitivity,
                    coordinateSpaceVersion = s.coordinateSpaceVersion,
                    samplesBlob = decoder.decode(s.samplesBase64),
                    brushFamilyBlob = s.brushFamilyBase64?.let(decoder::decode),
                    boundsLeft = s.boundsLeft,
                    boundsTop = s.boundsTop,
                    boundsRight = s.boundsRight,
                    boundsBottom = s.boundsBottom,
                    zOrder = s.zOrder,
                    createdAt = s.createdAt,
                    updatedAt = s.updatedAt,
                )
                restoredInk++
            }
            if (strokesToUpsert.isNotEmpty()) {
                db.inkStrokeDao().upsertAll(strokesToUpsert)
            }

            // 3. Restore Research Categories, Tags, Collections, Annotations, Comments, Matrices, Concepts & Excerpts
            for (cat in unpacked.research.categories) {
                if (policy == WorkspaceConflictPolicy.SKIP_EXISTING && db.categoryDao().byId(cat.categoryId) != null) continue
                db.categoryDao().upsert(NoteCategoryEntity(cat.categoryId, cat.name, cat.colorArgb, cat.sortOrder))
            }

            val tagIdRemap = HashMap<String, String>()
            for (tag in unpacked.research.tags) {
                val normalized = TagNormalizer.normalize(tag.name).ifBlank { tag.normalizedName.trim().lowercase() }
                if (normalized.isEmpty()) continue
                val byId = db.tagDao().byId(tag.tagId)
                val byNorm = db.tagDao().byNormalizedName(normalized)
                when {
                    byId != null -> {
                        if (policy != WorkspaceConflictPolicy.SKIP_EXISTING && (byNorm == null || byNorm.tagId == byId.tagId)) {
                            db.tagDao().update(
                                byId.copy(
                                    name = tag.name.trim().ifBlank { byId.name },
                                    normalizedName = normalized,
                                    colorArgb = tag.colorArgb ?: byId.colorArgb,
                                ),
                            )
                        }
                        tagIdRemap[tag.tagId] = byId.tagId
                    }
                    byNorm != null -> {
                        tagIdRemap[tag.tagId] = byNorm.tagId
                    }
                    else -> {
                        db.tagDao().insertIgnore(
                            TagEntity(tag.tagId, tag.name.trim(), normalized, tag.colorArgb, tag.createdAt),
                        )
                        tagIdRemap[tag.tagId] = tag.tagId
                    }
                }
            }

            for (col in unpacked.research.collections) {
                val existingCol = db.collectionDao().byId(col.collectionId)
                if (existingCol != null) {
                    if (policy != WorkspaceConflictPolicy.SKIP_EXISTING) {
                        db.collectionDao().update(CollectionEntity(col.collectionId, col.name, col.description, col.createdAt))
                    }
                } else {
                    db.collectionDao().insertIgnore(CollectionEntity(col.collectionId, col.name, col.description, col.createdAt))
                }
            }

            val anchorsByAnnId = unpacked.research.textAnchors.groupBy { it.annotationId }
            val existingAnnotations = db.annotationDao().allAnnotations().associateBy { it.annotationId }.toMutableMap()
            for (ann in unpacked.research.annotations) {
                if (ann.documentId != null && ann.documentId !in existingDocsById) {
                    skippedExisting++
                    continue
                }
                val localAnn = existingAnnotations[ann.annotationId]
                if (policy == WorkspaceConflictPolicy.SKIP_EXISTING && localAnn != null) {
                    skippedExisting++
                    continue
                }
                if (policy == WorkspaceConflictPolicy.MERGE_NEWEST &&
                    localAnn != null &&
                    ann.updatedAt <= localAnn.updatedAt
                ) {
                    skippedExisting++
                    continue
                }
                val entity = AnnotationEntity(
                    annotationId = ann.annotationId,
                    documentId = ann.documentId,
                    documentRevision = ann.documentRevision,
                    type = ann.type,
                    authorLocalId = ann.authorLocalId,
                    colorArgb = ann.colorArgb,
                    opacity = ann.opacity,
                    title = ann.title,
                    content = ann.content,
                    payloadJson = ann.payloadJson,
                    createdAt = ann.createdAt,
                    updatedAt = ann.updatedAt,
                    deletedAt = ann.deletedAt,
                    annotationVersion = ann.annotationVersion,
                )
                if (localAnn != null) {
                    db.annotationDao().updateAnnotation(entity)
                } else {
                    db.annotationDao().insertAnnotationIgnore(entity)
                }
                existingAnnotations[ann.annotationId] = entity
                db.annotationDao().deleteAnchors(ann.annotationId)
                val anchors = anchorsByAnnId[ann.annotationId].orEmpty().map { ta ->
                    TextAnchorEntity(
                        anchorId = ta.anchorId,
                        annotationId = ta.annotationId,
                        documentId = ta.documentId,
                        documentRevision = ta.documentRevision,
                        ordinal = ta.ordinal,
                        startPageIndex = ta.startPageIndex,
                        endPageIndex = ta.endPageIndex,
                        selectedText = ta.selectedText,
                        exactTextHash = ta.exactTextHash,
                        prefixText = ta.prefixText,
                        suffixText = ta.suffixText,
                        startTextOffset = ta.startTextOffset,
                        endTextOffset = ta.endTextOffset,
                        pageGeometryJson = ta.pageGeometryJson,
                        extractionMethod = ta.extractionMethod,
                        extractionVersion = ta.extractionVersion,
                        anchorVersion = ta.anchorVersion,
                        createdAt = ta.createdAt,
                        updatedAt = ta.updatedAt,
                    )
                }
                if (anchors.isNotEmpty()) {
                    db.annotationDao().insertAnchors(anchors)
                }
                restoredAnnotations++
            }

            for (at in unpacked.research.annotationTags) {
                val mappedTagId = tagIdRemap[at.tagId] ?: at.tagId
                if (at.annotationId in existingAnnotations && db.tagDao().byId(mappedTagId) != null) {
                    db.tagDao().assign(AnnotationTagEntity(at.annotationId, mappedTagId))
                }
            }
            for (ci in unpacked.research.collectionItems) {
                if (ci.annotationId in existingAnnotations && db.collectionDao().byId(ci.collectionId) != null) {
                    db.collectionDao().addItem(CollectionItemEntity(ci.collectionId, ci.annotationId))
                }
            }

            val knownThreadIds = db.commentDao().allThreads().mapTo(HashSet()) { it.threadId }
            for (th in unpacked.research.commentThreads) {
                if (th.annotationId !in existingAnnotations) continue
                val existingThread = db.commentDao().threadById(th.threadId)
                val entity = CommentThreadEntity(th.threadId, th.annotationId, th.rootCommentId, th.createdAt, th.updatedAt)
                if (existingThread == null) {
                    db.commentDao().insertThreadIgnore(entity)
                    knownThreadIds += th.threadId
                } else if (policy == WorkspaceConflictPolicy.REPLACE_ALL ||
                    (policy == WorkspaceConflictPolicy.MERGE_NEWEST && th.updatedAt > existingThread.updatedAt)
                ) {
                    db.commentDao().updateThread(entity)
                }
            }

            val orderedComments = unpacked.research.comments.sortedWith(
                compareBy({ it.parentCommentId != null }, { it.createdAt }, { it.commentId }),
            )
            for (cm in orderedComments) {
                if (cm.threadId !in knownThreadIds) continue
                val existingComment = db.commentDao().commentById(cm.commentId)
                val entity = CommentEntity(cm.commentId, cm.threadId, cm.parentCommentId, cm.body, cm.status, cm.createdAt, cm.updatedAt)
                if (existingComment == null) {
                    db.commentDao().insertCommentIgnore(entity)
                } else if (policy == WorkspaceConflictPolicy.REPLACE_ALL ||
                    (policy == WorkspaceConflictPolicy.MERGE_NEWEST && cm.updatedAt > existingComment.updatedAt)
                ) {
                    db.commentDao().updateComment(entity)
                }
            }

            for (rel in unpacked.research.relations) {
                val existingRel = db.relationDao().byId(rel.relationId)
                if (existingRel != null && policy == WorkspaceConflictPolicy.SKIP_EXISTING) continue
                db.relationDao().upsert(
                    AnnotationRelationEntity(rel.relationId, rel.fromType, rel.fromId, rel.relation, rel.toType, rel.toId, rel.createdAt),
                )
            }

            val knownMatrixIds = db.synthesisMatrixDao().allMatrices().mapTo(HashSet()) { it.matrixId }
            for (sm in unpacked.research.synthesisMatrices) {
                val existingMatrix = db.synthesisMatrixDao().matrixById(sm.matrixId)
                if (policy == WorkspaceConflictPolicy.SKIP_EXISTING && existingMatrix != null) continue
                if (policy == WorkspaceConflictPolicy.MERGE_NEWEST &&
                    existingMatrix != null &&
                    sm.updatedAt <= existingMatrix.updatedAt
                ) {
                    continue
                }
                db.synthesisMatrixDao().upsertMatrix(
                    SynthesisMatrixEntity(sm.matrixId, sm.title, sm.description, sm.collectionId, sm.createdAt, sm.updatedAt),
                )
                knownMatrixIds += sm.matrixId
            }
            val knownColumnIds = db.synthesisMatrixDao().allColumns().mapTo(HashSet()) { it.columnId }
            for (col in unpacked.research.matrixColumns) {
                if (col.matrixId !in knownMatrixIds) continue
                if (policy == WorkspaceConflictPolicy.SKIP_EXISTING && col.columnId in knownColumnIds) continue
                db.synthesisMatrixDao().upsertColumn(
                    MatrixColumnEntity(col.columnId, col.matrixId, col.title, col.sortOrder, col.columnType),
                )
                knownColumnIds += col.columnId
            }
            for (cell in unpacked.research.matrixCells) {
                if (cell.matrixId !in knownMatrixIds || cell.columnId !in knownColumnIds) continue
                val existingCell = db.synthesisMatrixDao().cellFor(cell.matrixId, cell.documentId, cell.columnId)
                if (policy == WorkspaceConflictPolicy.SKIP_EXISTING && existingCell != null) continue
                if (policy == WorkspaceConflictPolicy.MERGE_NEWEST &&
                    existingCell != null &&
                    cell.updatedAt <= existingCell.updatedAt
                ) {
                    continue
                }
                db.synthesisMatrixDao().upsertCell(
                    MatrixCellEntity(
                        cellId = existingCell?.cellId ?: cell.cellId,
                        matrixId = cell.matrixId,
                        documentId = cell.documentId,
                        columnId = cell.columnId,
                        content = cell.content,
                        linkedAnnotationIdsJson = cell.linkedAnnotationIdsJson,
                        updatedAt = cell.updatedAt,
                    ),
                )
            }

            val conceptIdRemap = HashMap<String, String>()
            for (con in unpacked.research.concepts) {
                val byId = db.researchRagDao().conceptById(con.conceptId)
                val byNorm = db.researchRagDao().conceptByNormalizedName(con.normalizedName)
                when {
                    byId != null -> {
                        if (policy == WorkspaceConflictPolicy.REPLACE_ALL ||
                            (policy == WorkspaceConflictPolicy.MERGE_NEWEST && con.updatedAt > byId.updatedAt)
                        ) {
                            db.researchRagDao().updateConcept(
                                ResearchConceptEntity(
                                    conceptId = con.conceptId,
                                    canonicalName = con.canonicalName,
                                    normalizedName = con.normalizedName,
                                    description = con.description,
                                    domainHint = con.domainHint,
                                    extractionMethod = con.extractionMethod,
                                    modelProvenance = con.modelProvenance,
                                    reviewStatus = con.reviewStatus,
                                    createdAt = con.createdAt,
                                    updatedAt = con.updatedAt,
                                ),
                            )
                        }
                        conceptIdRemap[con.conceptId] = byId.conceptId
                    }
                    byNorm != null -> {
                        conceptIdRemap[con.conceptId] = byNorm.conceptId
                    }
                    else -> {
                        db.researchRagDao().insertConcept(
                            ResearchConceptEntity(
                                conceptId = con.conceptId,
                                canonicalName = con.canonicalName,
                                normalizedName = con.normalizedName,
                                description = con.description,
                                domainHint = con.domainHint,
                                extractionMethod = con.extractionMethod,
                                modelProvenance = con.modelProvenance,
                                reviewStatus = con.reviewStatus,
                                createdAt = con.createdAt,
                                updatedAt = con.updatedAt,
                            ),
                        )
                        conceptIdRemap[con.conceptId] = con.conceptId
                    }
                }
            }
            val validOccurrences = unpacked.research.conceptOccurrences.mapNotNull { occ ->
                val resolvedConceptId = conceptIdRemap[occ.conceptId] ?: return@mapNotNull null
                val resolvedDocId = occ.documentId?.takeIf { it in existingDocsById }
                if (occ.documentId != null && resolvedDocId == null) return@mapNotNull null
                ConceptOccurrenceEntity(
                    occurrenceId = occ.occurrenceId,
                    conceptId = resolvedConceptId,
                    documentId = resolvedDocId,
                    documentRevisionId = occ.documentRevisionId,
                    stablePageId = occ.stablePageId,
                    pageIndex = occ.pageIndex,
                    chunkId = occ.chunkId?.takeIf { db.researchRagDao().chunkById(it) != null },
                    annotationId = occ.annotationId,
                    relationType = occ.relationType,
                    evidenceQuote = occ.evidenceQuote,
                    confidence = occ.confidence,
                    extractionMethod = occ.extractionMethod,
                    modelProvenance = occ.modelProvenance,
                    confirmedByUser = occ.confirmedByUser,
                    createdAt = occ.createdAt,
                )
            }
            if (validOccurrences.isNotEmpty()) {
                db.researchRagDao().upsertOccurrences(validOccurrences)
            }

            for (ex in unpacked.research.figureExcerpts) {
                val existingEx = db.figureExcerptDao().byId(ex.excerptId)
                if (policy == WorkspaceConflictPolicy.SKIP_EXISTING && existingEx != null) continue
                db.figureExcerptDao().upsert(
                    FigureExcerptEntity(
                        excerptId = ex.excerptId,
                        documentId = ex.documentId?.takeIf { it in existingDocsById },
                        documentTitleSnapshot = ex.documentTitleSnapshot,
                        pageIndex = ex.pageIndex,
                        cropRectJson = ex.cropRectJson,
                        imageFileName = ex.imageFileName,
                        caption = ex.caption,
                        ocrText = ex.ocrText,
                        createdAt = ex.createdAt,
                    ),
                )
                restoredExcerpts++
            }

            // 4. Restore FSRS-6 Learning Ecosystem & Vocabulary Captures
            val (defaultDeck, defaultPreset) = decks.ensureDefaults()
            templates.ensureDefaultTemplates()

            val learningData = unpacked.learning.learningData
            val existingPresets = db.schedulerPresetDao().all().associateBy { it.presetId }.toMutableMap()
            for (preset in learningData.presets) {
                val localPreset = existingPresets[preset.id]
                if (policy == WorkspaceConflictPolicy.SKIP_EXISTING && localPreset != null) continue
                if (policy == WorkspaceConflictPolicy.MERGE_NEWEST &&
                    localPreset != null &&
                    preset.updatedAt <= localPreset.updatedAt
                ) {
                    continue
                }
                val entity = LearningEntityMappers.toEntity(preset)
                db.schedulerPresetDao().upsert(entity)
                existingPresets[preset.id] = entity
            }

            val existingDecks = db.learningDeckDao().all().associateBy { it.deckId }.toMutableMap()
            for (deck in learningData.decks) {
                val localDeck = existingDecks[deck.id]
                if (policy == WorkspaceConflictPolicy.SKIP_EXISTING && localDeck != null) continue
                if (policy == WorkspaceConflictPolicy.MERGE_NEWEST &&
                    localDeck != null &&
                    deck.updatedAt <= localDeck.updatedAt
                ) {
                    continue
                }
                val entity = LearningEntityMappers.toEntity(deck)
                db.learningDeckDao().upsert(entity)
                existingDecks[deck.id] = entity
            }

            for (tpl in learningData.templates) {
                val localTpl = db.cardTemplateDao().byId(tpl.id)
                if (policy == WorkspaceConflictPolicy.SKIP_EXISTING && localTpl != null) continue
                if (policy == WorkspaceConflictPolicy.MERGE_NEWEST &&
                    localTpl != null &&
                    tpl.updatedAt <= localTpl.updatedAt
                ) {
                    continue
                }
                db.cardTemplateDao().upsert(LearningEntityMappers.toEntity(tpl))
            }

            val existingNotes = db.learningNoteDao().all().associateBy { it.noteId }.toMutableMap()
            for (note in learningData.notes) {
                val localNote = existingNotes[note.id]
                if (policy == WorkspaceConflictPolicy.SKIP_EXISTING && localNote != null) {
                    skippedExisting++
                    continue
                }
                if (policy == WorkspaceConflictPolicy.MERGE_NEWEST &&
                    localNote != null &&
                    note.updatedAt <= localNote.updatedAt
                ) {
                    skippedExisting++
                    continue
                }
                val entity = LearningEntityMappers.toEntity(note)
                db.learningNoteDao().upsert(entity)
                existingNotes[note.id] = entity
                restoredNotes++
            }

            for (lnt in unpacked.learning.noteTagMappings) {
                val resolvedTagId = tagIdRemap[lnt.tagId] ?: lnt.tagId
                if (lnt.noteId in existingNotes && db.tagDao().byId(resolvedTagId) != null) {
                    db.learningNoteTagDao().assign(LearningNoteTagEntity(lnt.noteId, resolvedTagId))
                }
            }

            val existingCards = db.studyCardDao().all().associateBy { it.cardId }.toMutableMap()
            val touchedCardIds = HashSet<String>()
            for (card in learningData.cards) {
                if (card.learningNoteId !in existingNotes) continue
                val localCard = existingCards[card.id]
                if (policy == WorkspaceConflictPolicy.SKIP_EXISTING && localCard != null) {
                    skippedExisting++
                    continue
                }
                if (policy == WorkspaceConflictPolicy.MERGE_NEWEST &&
                    localCard != null &&
                    card.updatedAt <= localCard.updatedAt
                ) {
                    skippedExisting++
                } else {
                    val safeDeckId = if (card.deckId in existingDecks) card.deckId else defaultDeck.id
                    val entity = LearningEntityMappers.toEntity(card.copy(deckId = safeDeckId))
                    db.studyCardDao().upsert(entity)
                    existingCards[card.id] = entity
                    touchedCardIds += card.id
                    restoredCards++
                }
            }

            // Idempotent ReviewEvent union + deterministic FSRS replay on merged event histories
            val existingEventsById = db.reviewEventDao().allIncludingUndone().associateBy { it.eventId }
            val eventsToUpsert = ArrayList<com.lexpira.core.database.entity.ReviewEventEntity>()
            val cardsWithMergedEvents = HashSet<String>()

            for (ev in learningData.reviewEvents) {
                if (ev.cardId !in existingCards) continue
                val localEv = existingEventsById[ev.id]
                if (localEv != null) {
                    if (policy == WorkspaceConflictPolicy.MERGE_NEWEST && ev.undone && !localEv.undone) {
                        eventsToUpsert += LearningEntityMappers.toEntity(ev)
                        cardsWithMergedEvents += ev.cardId
                    } else {
                        skippedExisting++
                    }
                    continue
                }
                eventsToUpsert += LearningEntityMappers.toEntity(ev)
                cardsWithMergedEvents += ev.cardId
                restoredEvents++
            }
            if (eventsToUpsert.isNotEmpty()) {
                db.reviewEventDao().upsertAll(eventsToUpsert)
            }

            val incomingStatesByCard = learningData.schedulingStates.associateBy { it.cardId }
            for ((cardId, incomingEntry) in incomingStatesByCard) {
                if (cardId !in existingCards) continue
                val localState = db.cardSchedulingStateDao().byCardId(cardId)
                if (policy == WorkspaceConflictPolicy.SKIP_EXISTING && localState != null) continue

                if (policy == WorkspaceConflictPolicy.MERGE_NEWEST && cardId in cardsWithMergedEvents && localState != null) {
                    // Both devices may have reviewed this card; replay full merged history deterministically!
                    replayCardSchedulingState(cardId, defaultPreset.id)
                } else if (policy == WorkspaceConflictPolicy.MERGE_NEWEST &&
                    localState != null &&
                    incomingEntry.state.updatedAtMillis <= localState.updatedAt
                ) {
                    continue
                } else {
                    val safePresetId = if (incomingEntry.state.schedulerPresetId in existingPresets) {
                        incomingEntry.state.schedulerPresetId
                    } else {
                        defaultPreset.id
                    }
                    db.cardSchedulingStateDao().upsert(
                        LearningEntityMappers.toEntity(cardId, incomingEntry.state.copy(schedulerPresetId = safePresetId)),
                    )
                }
            }

            // Ensure any card that received merged events (or has no state yet) is consistent
            for (cardId in (cardsWithMergedEvents + touchedCardIds)) {
                val currentState = db.cardSchedulingStateDao().byCardId(cardId)
                if (policy == WorkspaceConflictPolicy.MERGE_NEWEST && cardId in cardsWithMergedEvents) {
                    replayCardSchedulingState(cardId, defaultPreset.id)
                } else if (currentState == null) {
                    val fallback = SchedulerMemoryState(
                        learningState = LearningState.NEW,
                        dueAtMillis = clock.nowMillis(),
                        schedulerPresetId = defaultPreset.id,
                        updatedAtMillis = clock.nowMillis(),
                    )
                    db.cardSchedulingStateDao().upsert(LearningEntityMappers.toEntity(cardId, fallback))
                }
            }

            learningData.settings?.let { incomingSettings ->
                val localSettings = db.learningSettingsDao().get()
                if (localSettings == null ||
                    policy == WorkspaceConflictPolicy.REPLACE_ALL ||
                    (policy == WorkspaceConflictPolicy.MERGE_NEWEST && incomingSettings.updatedAt > localSettings.updatedAt)
                ) {
                    db.learningSettingsDao().upsert(LearningEntityMappers.toEntity(incomingSettings))
                }
            }

            val existingIr = db.incrementalReadingDao().all().associateBy { it.itemId }
            for (ir in learningData.incrementalReadingItems) {
                val localIr = existingIr[ir.id]
                if (policy == WorkspaceConflictPolicy.SKIP_EXISTING && localIr != null) continue
                if (policy == WorkspaceConflictPolicy.MERGE_NEWEST &&
                    localIr != null &&
                    (ir.lastReviewedAtMillis ?: ir.createdAtMillis) <= (localIr.lastReviewedAt ?: localIr.createdAt)
                ) {
                    continue
                }
                db.incrementalReadingDao().upsert(LearningEntityMappers.toEntity(ir))
            }

            val existingCaptures = db.vocabularyDao().all().associateBy { it.captureId }
            val capturesToUpsert = unpacked.learning.vocabularyCaptures.mapNotNull { vc ->
                val localVc = existingCaptures[vc.captureId]
                if (localVc != null && policy == WorkspaceConflictPolicy.SKIP_EXISTING) return@mapNotNull null
                VocabularyCaptureEntity(
                    captureId = vc.captureId,
                    surfaceForm = vc.surfaceForm,
                    lemma = vc.lemma,
                    normalizedLemma = vc.normalizedLemma,
                    sourceLanguage = vc.sourceLanguage,
                    targetLanguage = vc.targetLanguage,
                    selectedSenseId = vc.selectedSenseId,
                    contextualMeaning = vc.contextualMeaning,
                    sourceSentence = vc.sourceSentence,
                    translatedSentence = vc.translatedSentence,
                    documentId = vc.documentId,
                    documentRevision = vc.documentRevision,
                    pageIndex = vc.pageIndex,
                    documentAnchorId = vc.documentAnchorId,
                    alternativeMeaningsJson = vc.alternativeMeaningsJson,
                    selectedSynonymsJson = vc.selectedSynonymsJson,
                    pronunciationIpa = vc.pronunciationIpa,
                    provenanceJson = vc.provenanceJson,
                    savedAt = vc.savedAt,
                    schemaVersion = vc.schemaVersion,
                )
            }
            if (capturesToUpsert.isNotEmpty()) {
                db.vocabularyDao().upsertAll(capturesToUpsert)
            }
            val validCaptureIds = (existingCaptures.keys + capturesToUpsert.map { it.captureId }).toHashSet()
            val reviewsToUpsert = unpacked.learning.vocabularyReviews
                .filter { it.captureId in validCaptureIds }
                .map { vr ->
                    VocabularyReviewEntity(
                        captureId = vr.captureId,
                        dueAt = vr.dueAt,
                        intervalDays = vr.intervalDays,
                        repetitions = vr.repetitions,
                        ease = vr.ease,
                        lapses = vr.lapses,
                        lastReviewedAt = vr.lastReviewedAt,
                    )
                }
            if (reviewsToUpsert.isNotEmpty()) {
                db.vocabularyReviewDao().upsertAll(reviewsToUpsert)
            }

            val existingAttemptIds = db.practiceAttemptDao().all().mapTo(HashSet()) { it.attemptId }
            val attemptsToUpsert = unpacked.learning.practiceAttempts
                .filter { it.learningNoteId in existingNotes && (policy != WorkspaceConflictPolicy.SKIP_EXISTING || it.attemptId !in existingAttemptIds) }
                .map { pa ->
                    PracticeAttemptEntity(
                        attemptId = pa.attemptId,
                        cardId = pa.cardId,
                        learningNoteId = pa.learningNoteId,
                        mode = pa.mode,
                        userResponse = pa.userResponse,
                        expectedAnswer = pa.expectedAnswer,
                        evaluatorMatch = pa.evaluatorMatch,
                        userAcceptedCorrect = pa.userAcceptedCorrect,
                        durationMs = pa.durationMs,
                        attemptedAt = pa.attemptedAt,
                    )
                }
            if (attemptsToUpsert.isNotEmpty()) {
                db.practiceAttemptDao().upsertAll(attemptsToUpsert)
            }

            // 5. Restore Non-Secret AI Connections & Task Routes
            for (conn in unpacked.aiConfig.dbConnections) {
                val safeUrl = WorkspaceBackupCryptoAndSafety.sanitizeUrlNoCredentials(conn.baseUrl)
                if (AiProviderPresets.validateEndpointUrl(safeUrl, conn.allowCleartextLan) == null) continue
                val existingConn = db.aiV2MetricsDao().connectionById(conn.connectionId)
                if (policy == WorkspaceConflictPolicy.SKIP_EXISTING && existingConn != null) continue
                if (policy == WorkspaceConflictPolicy.MERGE_NEWEST &&
                    existingConn != null &&
                    conn.updatedAt <= existingConn.updatedAt
                ) {
                    continue
                }
                db.aiV2MetricsDao().upsertConnection(
                    AiProviderConnectionEntity(
                        connectionId = conn.connectionId,
                        definitionId = conn.definitionId,
                        displayName = conn.displayName,
                        baseUrl = safeUrl,
                        protocol = conn.protocol,
                        authScheme = conn.authScheme,
                        isLocal = conn.isLocal,
                        allowCleartextLan = conn.allowCleartextLan,
                        enabled = conn.enabled,
                        requiresApiKey = conn.requiresApiKey,
                        defaultModelId = conn.defaultModelId,
                        defaultEmbeddingModelId = conn.defaultEmbeddingModelId,
                        defaultRerankModelId = conn.defaultRerankModelId,
                        defaultVisionModelId = conn.defaultVisionModelId,
                        createdAt = conn.createdAt,
                        updatedAt = conn.updatedAt,
                    ),
                )
            }

            for (route in unpacked.aiConfig.dbTaskRoutes) {
                val existingRoute = db.aiV2MetricsDao().taskRouteByType(route.taskType)
                if (policy == WorkspaceConflictPolicy.SKIP_EXISTING && existingRoute != null) continue
                if (policy == WorkspaceConflictPolicy.MERGE_NEWEST &&
                    existingRoute != null &&
                    route.updatedAt <= existingRoute.updatedAt
                ) {
                    continue
                }
                db.aiV2MetricsDao().upsertTaskRoute(
                    AiTaskRouteEntity(
                        taskType = route.taskType,
                        connectionId = route.connectionId,
                        modelId = route.modelId,
                        fallbackPolicy = route.fallbackPolicy,
                        enabled = route.enabled,
                        updatedAt = route.updatedAt,
                    ),
                )
                restoredAiRoutes++
            }

            rebuildResearchFtsInTransaction()

            // Test-only fault injection hook to verify atomic transaction rollback on crash/disk error.
            failureInjector?.invoke()
        }

        // Commit staged binary files now that DB transaction has succeeded.
        var restoredPdfCount = 0
        val targetDocsDir = documentsDir()
        val targetRevsDir = revisionsDir()
        val targetExcDir = excerptsDir()

        stagedExcerptsDir.listFiles()?.forEach { file ->
            val dest = WorkspaceBackupCryptoAndSafety.resolveContainedFile(targetExcDir, file.name) ?: return@forEach
            if (policy != WorkspaceConflictPolicy.SKIP_EXISTING || !dest.exists()) {
                file.copyTo(dest, overwrite = true)
            }
        }
        stagedDocsDir.listFiles()?.forEach { file ->
            val dest = WorkspaceBackupCryptoAndSafety.resolveContainedFile(targetDocsDir, file.name) ?: return@forEach
            if (policy != WorkspaceConflictPolicy.SKIP_EXISTING || !dest.exists()) {
                file.copyTo(dest, overwrite = true)
                restoredPdfCount++
            }
        }
        stagedRevsDir.listFiles()?.forEach { file ->
            val dest = WorkspaceBackupCryptoAndSafety.resolveContainedFile(targetRevsDir, file.name) ?: return@forEach
            if (policy != WorkspaceConflictPolicy.SKIP_EXISTING || !dest.exists()) {
                file.copyTo(dest, overwrite = true)
                restoredPdfCount++
            }
        }

        applyRestoredPreferences(unpacked.aiConfig, policy)
        restoredAiRoutes += unpacked.aiConfig.taskRoutes.size

        return WorkspaceRestoreSummary(
            policy = policy,
            restoredDocuments = restoredDocs,
            restoredAnnotations = restoredAnnotations,
            restoredInkStrokes = restoredInk,
            restoredLearningNotes = restoredNotes,
            restoredStudyCards = restoredCards,
            restoredReviewEvents = restoredEvents,
            restoredExcerpts = restoredExcerpts,
            restoredPdfFiles = restoredPdfCount,
            restoredAiRoutes = restoredAiRoutes,
            skippedExisting = skippedExisting,
            providersRequiringApiKey = providersRequiringApiKey,
            warnings = warnings,
        )
    }

    private suspend fun replayCardSchedulingState(cardId: String, fallbackPresetId: String) {
        val card = db.studyCardDao().byId(cardId) ?: return
        val deck = db.learningDeckDao().byId(card.deckId)
        val presetEntity = deck?.schedulerPresetId?.let { db.schedulerPresetDao().byId(it) }
            ?: db.schedulerPresetDao().byId(fallbackPresetId)
        val preset = presetEntity?.let(LearningEntityMappers::toDomain)
        val activeEvents = db.reviewEventDao().forCardActive(cardId)
            .sortedWith(compareBy({ it.reviewedAt }, { it.eventId }))

        if (preset == null) return
        if (activeEvents.isEmpty()) {
            val fresh = SchedulerMemoryState(
                learningState = LearningState.NEW,
                dueAtMillis = card.createdAt,
                schedulerVersion = preset.configuration.schedulerVersion.id,
                schedulerPresetId = preset.id,
                updatedAtMillis = clock.nowMillis(),
            )
            db.cardSchedulingStateDao().upsert(LearningEntityMappers.toEntity(cardId, fresh))
            return
        }

        val records = activeEvents.mapNotNull { ev ->
            val grade = runCatching { RecallGrade.valueOf(ev.grade) }.getOrNull() ?: return@mapNotNull null
            HistoricalReviewRecord(
                grade = grade,
                reviewedAtMillis = ev.reviewedAt,
            )
        }
        val replayed = scheduler.replayHistory(
            cardId = cardId,
            createdAt = Instant.ofEpochMilli(card.createdAt),
            reviews = records,
            configuration = preset.configuration,
            presetId = preset.id,
        )
        db.cardSchedulingStateDao().upsert(LearningEntityMappers.toEntity(cardId, replayed))
    }

    private suspend fun rebuildResearchFtsInTransaction() {
        db.researchFtsDao().deleteAll()
        val docsById = db.documentDao().all().associate { it.documentId to it.title }
        val activeAnnotations = db.annotationDao().allAnnotations().filter { it.deletedAt == null }
        if (activeAnnotations.isEmpty()) return

        val ftsRows = ArrayList<ResearchFtsEntity>(activeAnnotations.size)
        for (ann in activeAnnotations) {
            val anchors = db.annotationDao().anchorsFor(ann.annotationId)
            val tags = db.tagDao().tagsFor(ann.annotationId)
            val threads = db.commentDao().threadsWithCommentsForAnnotation(ann.annotationId)
            val commentBodies = threads.flatMap { it.comments }.joinToString(" ") { it.body }
            val bodyCombined = listOfNotNull(ann.content, commentBodies.takeIf { it.isNotBlank() }).joinToString("\n")
            val quoteText = anchors.joinToString(" ") { it.selectedText }
            ftsRows += ResearchFtsEntity(
                annotationId = ann.annotationId,
                title = ann.title.orEmpty(),
                body = bodyCombined,
                quote = quoteText,
                tags = tags.joinToString(" ") { it.name },
                documentTitle = ann.documentId?.let { docsById[it] }.orEmpty(),
            )
        }
        if (ftsRows.isNotEmpty()) {
            db.researchFtsDao().insertAll(ftsRows)
        }
    }

    private suspend fun applyRestoredPreferences(
        aiSection: NonSecretAiBackupSection,
        policy: WorkspaceConflictPolicy,
    ) {
        val sanitizedIncomingProviders = aiSection.customProviders
            .map(WorkspaceBackupCryptoAndSafety::sanitizeProviderProfile)
            .filter { AiProviderPresets.validateEndpointUrl(it.baseUrl, it.allowCleartextLan) != null }

        preferenceSource.updateAi { current ->
            when (policy) {
                WorkspaceConflictPolicy.SKIP_EXISTING -> {
                    val existingIds = current.customProviders.mapTo(HashSet()) { it.id }
                    val mergedProviders = current.customProviders + sanitizedIncomingProviders.filter { it.id !in existingIds }
                    val mergedRoutes = aiSection.taskRoutes + current.taskRoutes
                    val mergedModels = aiSection.providerModels + current.providerModels
                    current.copy(
                        customProviders = mergedProviders,
                        taskRoutes = mergedRoutes,
                        providerModels = mergedModels,
                    )
                }
                WorkspaceConflictPolicy.MERGE_NEWEST -> {
                    val incomingById = sanitizedIncomingProviders.associateBy { it.id }
                    val mergedProviders = buildList {
                        for (existing in current.customProviders) {
                            add(incomingById[existing.id] ?: existing)
                        }
                        val currentIds = current.customProviders.mapTo(HashSet()) { it.id }
                        for (inc in sanitizedIncomingProviders) {
                            if (inc.id !in currentIds) add(inc)
                        }
                    }
                    current.copy(
                        providerId = if (current.providerId == "disabled") aiSection.activeProviderId else current.providerId,
                        modelId = current.modelId ?: aiSection.activeModelId,
                        customProviders = mergedProviders,
                        providerModels = current.providerModels + aiSection.providerModels,
                        taskRoutes = current.taskRoutes + aiSection.taskRoutes,
                        fallbackPolicy = aiSection.fallbackPolicy,
                        approvedFallbackProviderIds = current.approvedFallbackProviderIds + aiSection.approvedFallbackProviderIds,
                    )
                }
                WorkspaceConflictPolicy.REPLACE_ALL -> {
                    current.copy(
                        providerId = aiSection.activeProviderId,
                        modelId = aiSection.activeModelId,
                        cloudProcessingEnabled = aiSection.cloudProcessingEnabled,
                        sendSelectedTextOnly = aiSection.sendSelectedTextOnly,
                        showDataPreview = aiSection.showDataPreview,
                        rememberConsent = false,
                        requestTimeoutMs = aiSection.requestTimeoutMs,
                        maxOutputTokens = aiSection.maxOutputTokens,
                        responseLanguage = aiSection.responseLanguage,
                        translationTargetLanguage = aiSection.translationTargetLanguage,
                        webSearchForTranslation = aiSection.webSearchForTranslation,
                        contextLengthChars = aiSection.contextLengthChars,
                        customProviders = sanitizedIncomingProviders,
                        providerModels = aiSection.providerModels,
                        fallbackPolicy = aiSection.fallbackPolicy,
                        approvedFallbackProviderIds = aiSection.approvedFallbackProviderIds.toSet(),
                        taskRoutes = aiSection.taskRoutes,
                        allowRemoteBulkEmbedding = aiSection.allowRemoteBulkEmbedding,
                        dailyTokenBudget = aiSection.dailyTokenBudget,
                    )
                }
            }
        }

        if (policy == WorkspaceConflictPolicy.REPLACE_ALL) {
            val g = aiSection.generalPreferences
            preferenceSource.setAppLanguage(g.appLanguage)
            preferenceSource.setAppThemeMode(g.appThemeMode)
            preferenceSource.setAutoNightAppearanceId(g.autoNightAppearanceId)
            preferenceSource.setReaderLayoutMode(g.readerLayoutMode)
            preferenceSource.setLockHorizontalPan(g.lockHorizontalPan)
            preferenceSource.setSPenButtonAction(g.sPenButtonAction)
            preferenceSource.setHoverButtonScrollMode(g.hoverButtonScrollMode)
            preferenceSource.setHoverButtonScrollStepFraction(g.hoverButtonScrollStepFraction)
            preferenceSource.setHoverButtonScrollSpeed(g.hoverButtonScrollSpeed)
            preferenceSource.setHoldToSnapEnabled(g.holdToSnapEnabled)
            preferenceSource.setStraightHighlighterEnabled(g.straightHighlighterEnabled)
            preferenceSource.setEraserPartialMode(g.eraserPartialMode)
            preferenceSource.setEraserHighlighterOnly(g.eraserHighlighterOnly)
            preferenceSource.setEraserDiameterDp(g.eraserDiameterDp)
            preferenceSource.setDirectFsrsCardOnWordSave(g.directFsrsCardOnWordSave)
            preferenceSource.setOcrScript(g.ocrScript)
        }
    }

    companion object {
        const val MAX_MANIFEST_BYTES: Long = 8L * 1024L * 1024L
        const val DEFAULT_MAX_UNCOMPRESSED_BYTES: Long = 512L * 1024L * 1024L
    }
}
