package com.lexpira.core.annotation.repository

import androidx.room.Room
import com.lexpira.core.annotation.export.BackupAnnotation
import com.lexpira.core.annotation.export.MarkdownExporter
import com.lexpira.core.annotation.export.ResearchExportBundle
import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.model.AnnotationId
import com.lexpira.core.annotation.model.AnnotationPayload
import com.lexpira.core.annotation.model.AnnotationType
import com.lexpira.core.annotation.model.FigureExcerpt
import com.lexpira.core.annotation.model.FigureExcerptId
import com.lexpira.core.annotation.model.MatrixColumnType
import com.lexpira.core.annotation.model.NoteType
import com.lexpira.core.annotation.model.ResearchFilter
import com.lexpira.core.annotation.repository.impl.DefaultAnnotationRepository
import com.lexpira.core.annotation.repository.impl.DefaultResearchBackupRepository
import com.lexpira.core.annotation.repository.impl.DefaultResearchNotebookRepository
import com.lexpira.core.annotation.repository.impl.ResearchIndexer
import com.lexpira.core.annotation.repository.search.FtsResearchSearchEngine
import com.lexpira.core.common.AppResult
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.DocumentEntity
import com.lexpira.core.document.DocumentId
import com.lexpira.core.document.PageRect
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FigureExcerptAndSynthesisIntegrationTest {

    private lateinit var db: LexpiraDatabase
    private lateinit var excerptsDir: File
    private lateinit var excerptRepo: DefaultFigureExcerptRepository
    private lateinit var matrixRepo: DefaultSynthesisMatrixRepository
    private lateinit var annotationRepo: DefaultAnnotationRepository
    private lateinit var notebookRepo: DefaultResearchNotebookRepository
    private lateinit var searchEngine: FtsResearchSearchEngine
    private lateinit var backupRepo: DefaultResearchBackupRepository

    @Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, LexpiraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        excerptsDir = File(context.cacheDir, "test-excerpts-${System.nanoTime()}").apply { mkdirs() }
        excerptRepo = DefaultFigureExcerptRepository(db.figureExcerptDao(), excerptsDir)
        matrixRepo = DefaultSynthesisMatrixRepository(db, db.synthesisMatrixDao())
        val indexer = ResearchIndexer(db.researchFtsDao(), db.documentDao(), db.commentDao())
        annotationRepo = DefaultAnnotationRepository(db, db.annotationDao(), db.tagDao(), indexer)
        notebookRepo = DefaultResearchNotebookRepository(db.annotationDao(), db.tagDao(), db.collectionDao(), db.categoryDao())
        searchEngine = FtsResearchSearchEngine(db.researchFtsDao(), db.annotationDao(), db.tagDao(), db.collectionDao())
        backupRepo = DefaultResearchBackupRepository(
            db = db,
            documentDao = db.documentDao(),
            annotationDao = db.annotationDao(),
            commentDao = db.commentDao(),
            tagDao = db.tagDao(),
            collectionDao = db.collectionDao(),
            categoryDao = db.categoryDao(),
            relationDao = db.relationDao(),
            indexer = indexer,
        )
    }

    @After
    fun tearDown() {
        db.close()
        excerptsDir.deleteRecursively()
    }

    @Test
    fun `standalone synthesis note saves without documentId or anchors, searches via FTS, and survives backup restore`() =
        runBlocking {
            val synthesis = Annotation(
                id = AnnotationId("synth-101"),
                documentId = null,
                documentRevision = 0,
                type = AnnotationType.SYNTHESIS_NOTE,
                anchors = emptyList(),
                authorLocalId = "local",
                colorArgb = 0xFF1B2A4AL,
                opacity = 1f,
                title = "Cross-Paper Synthesis",
                content = "Comparing sparse attention scaling laws across surveys.",
                payload = AnnotationPayload.ResearchNote(noteType = NoteType.SUMMARY),
                createdAt = 1000L,
                updatedAt = 1200L,
                deletedAt = null,
            )

            assertTrue(annotationRepo.upsert(synthesis) is AppResult.Ok)
            val browsed = notebookRepo.query(ResearchFilter())
            assertEquals(listOf("synth-101"), browsed.map { it.id.value })

            val hits = searchEngine.search(ResearchFilter(query = "scaling"))
            assertEquals(1, hits.size)
            assertNull(hits.first().documentId)

            // Non-synthesis note without documentId is rejected.
            val invalid = synthesis.copy(id = AnnotationId("bad-1"), type = AnnotationType.RESEARCH_REFERENCE)
            assertTrue(annotationRepo.upsert(invalid) is AppResult.Err)

            // Restore standalone synthesis note from backup without needing a parent document.
            val restoreBundle = ResearchExportBundle(
                annotations = listOf(
                    BackupAnnotation(
                        annotationId = "synth-restored",
                        documentId = null,
                        type = AnnotationType.SYNTHESIS_NOTE.name,
                        title = "Restored Synthesis",
                        content = "Restored cross-paper argument",
                        payloadType = "RESEARCH_NOTE",
                        noteType = NoteType.SUMMARY.name,
                        createdAt = 2000L,
                        updatedAt = 2000L,
                    ),
                ),
            )
            val outcome = backupRepo.restore(restoreBundle)
            assertEquals(0, outcome.errors.size)
            assertNotNull(annotationRepo.get(AnnotationId("synth-restored")).getOrNull())

            val md = MarkdownExporter.export(restoreBundle)
            assertTrue(md.contains("## Synthesis Notes"))
            assertTrue(md.contains("Restored Synthesis"))
        }

    @Test
    fun `figure excerpt saves PNG inside excerpts dir, blocks path traversal, and survives document delete`() =
        runBlocking {
            db.documentDao().upsert(
                DocumentEntity(
                    documentId = "doc-fig",
                    title = "Vision Paper",
                    sourceUri = "content://vision",
                    storageMode = "COPIED",
                    localFileName = "vision.pdf",
                    sizeBytes = 1234L,
                    pageCount = 10,
                    mimeType = "application/pdf",
                    contentHash = "hash-fig",
                    documentRevision = 1,
                    addedAt = 100L,
                    lastOpenedAt = 100L,
                    accessRevoked = false,
                    appearanceOverrideId = null,
                ),
            )
            val fakePng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3, 4)
            val saved = (excerptRepo.saveExcerpt(
                documentId = DocumentId("doc-fig"),
                documentTitleSnapshot = "Vision Paper",
                pageIndex = 4,
                cropRect = PageRect(10f, 20f, 210f, 180f),
                pngBytes = fakePng,
                caption = "Figure 2: Attention Map",
                ocrText = "Head 1..8",
                createdAt = 5000L,
            ) as AppResult.Ok).value

            val file = excerptRepo.resolveImageFile(saved)
            assertNotNull(file)
            assertTrue(file!!.isFile)
            assertEquals("![Figure 2: Attention Map](excerpt://${saved.id.value})", saved.markdownEmbed())

            // Path traversal guard rejects malicious filenames
            val malicious = FigureExcerpt(
                id = FigureExcerptId("evil"),
                documentId = null,
                documentTitleSnapshot = "Evil",
                pageIndex = 0,
                cropRect = null,
                imageFileName = "../secrets.png",
                caption = "Evil",
                ocrText = null,
                createdAt = 0L,
            )
            assertNull(excerptRepo.resolveImageFile(malicious))

            // Deleting source document sets documentId to NULL while preserving excerpt + PNG
            db.documentDao().delete("doc-fig")
            val surviving = excerptRepo.get(saved.id)
            assertNotNull(surviving)
            assertNull(surviving?.documentId)
            assertEquals("Vision Paper", surviving?.documentTitleSnapshot)

            // Deleting excerpt removes file and row
            assertTrue(excerptRepo.delete(saved.id) is AppResult.Ok)
            assertFalse(file.exists())
            assertNull(excerptRepo.get(saved.id))
        }

    @Test
    fun `synthesis matrix repository appends highlights and preserves linked annotation ids`() = runBlocking {
        val created = (matrixRepo.createMatrix(
            title = "NLP Review",
            description = "Models",
            collectionId = null,
            initialColumns = listOf("Methods" to MatrixColumnType.TEXT, "Score" to MatrixColumnType.RATING),
            createdAt = 100L,
        ) as AppResult.Ok).value

        val methodCol = created.columns.first()
        val cell1 = (matrixRepo.appendHighlightToCell(
            matrixId = created.matrix.id,
            documentId = DocumentId("doc-1"),
            columnId = methodCol.id,
            snippet = "\"Sparse attention reduces complexity\" (p. 4)",
            annotationId = "ann-1",
            updatedAt = 200L,
        ) as AppResult.Ok).value
        assertEquals(listOf("ann-1"), cell1.linkedAnnotationIds)

        val cell2 = (matrixRepo.appendHighlightToCell(
            matrixId = created.matrix.id,
            documentId = DocumentId("doc-1"),
            columnId = methodCol.id,
            snippet = "\"Linear time in sequence length\" (p. 5)",
            annotationId = "ann-2",
            updatedAt = 300L,
        ) as AppResult.Ok).value
        assertEquals(listOf("ann-1", "ann-2"), cell2.linkedAnnotationIds)
        assertTrue(cell2.content.contains("Sparse attention"))
        assertTrue(cell2.content.contains("Linear time"))
    }
}
