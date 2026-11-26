package com.lexpira.core.learning.interoperability.workspace

import com.lexpira.core.common.preferences.AiFallbackPolicy
import com.lexpira.core.common.preferences.AiProviderProfile
import com.lexpira.core.common.preferences.AiTaskRoutePref
import com.lexpira.core.common.preferences.AppLanguage
import com.lexpira.core.common.preferences.AppThemeMode
import com.lexpira.core.common.preferences.ExtendedMarginPref
import com.lexpira.core.common.preferences.HoverButtonScrollMode
import com.lexpira.core.common.preferences.ReaderLayoutMode
import com.lexpira.core.common.preferences.SPenButtonAction
import com.lexpira.core.learning.interoperability.backup.LearningBackupData
import kotlinx.serialization.Serializable

/**
 * Versioned `.tomevo-backup` archive schema (Phase 9).
 *
 * Container layout:
 * - Unencrypted archive:
 *   - `manifest.json` (`encrypted = false`, SHA-256 + byte size of every other ZIP entry)
 *   - `library_metadata.json`
 *   - `ink_strokes.json`
 *   - `research.json`
 *   - `learning.json`
 *   - `ai_config.json` (strictly non-secret routing & preferences; ZERO API keys)
 *   - `excerpts/<fileName>`
 *   - `pdfs/<fileName>` (optional when `includePdfs = true`)
 * - Password-encrypted archive:
 *   - `manifest.json` (`encrypted = true`, PBKDF2-HMAC-SHA256 salt/iterations, AES-256-GCM IV, SHA-256 of `payload.enc`)
 *   - `payload.enc` (AES-256-GCM authenticated ciphertext of the inner unencrypted `.tomevo-backup` ZIP)
 */
object WorkspaceBackupFormat {
    const val FORMAT_IDENTIFIER = "tomevo-workspace-backup"
    const val CURRENT_FORMAT_VERSION = 1
    const val FILE_EXTENSION = ".tomevo-backup"

    const val ENTRY_MANIFEST = "manifest.json"
    const val ENTRY_ENCRYPTED_PAYLOAD = "payload.enc"
    const val ENTRY_LIBRARY = "library_metadata.json"
    const val ENTRY_INK = "ink_strokes.json"
    const val ENTRY_RESEARCH = "research.json"
    const val ENTRY_LEARNING = "learning.json"
    const val ENTRY_AI_CONFIG = "ai_config.json"
    const val DIR_EXCERPTS = "excerpts/"
    const val DIR_PDFS = "pdfs/"
    const val DIR_PDF_REVISIONS = "pdfs/revisions/"
}

enum class WorkspaceConflictPolicy {
    SKIP_EXISTING,
    MERGE_NEWEST,
    REPLACE_ALL,
}

@Serializable
data class BackupEntryDigest(
    val sha256: String,
    val sizeBytes: Long,
)

@Serializable
data class WorkspaceSectionCounts(
    val documents: Int = 0,
    val revisions: Int = 0,
    val shelves: Int = 0,
    val bookmarks: Int = 0,
    val inkStrokes: Int = 0,
    val brushPresets: Int = 0,
    val annotations: Int = 0,
    val comments: Int = 0,
    val tags: Int = 0,
    val collections: Int = 0,
    val relations: Int = 0,
    val categories: Int = 0,
    val synthesisMatrices: Int = 0,
    val researchConcepts: Int = 0,
    val figureExcerpts: Int = 0,
    val vocabularyCaptures: Int = 0,
    val learningDecks: Int = 0,
    val learningNotes: Int = 0,
    val studyCards: Int = 0,
    val reviewEvents: Int = 0,
    val incrementalReadingItems: Int = 0,
    val aiConnections: Int = 0,
    val aiTaskRoutes: Int = 0,
    val bundledExcerptFiles: Int = 0,
    val bundledPdfFiles: Int = 0,
)

@Serializable
data class WorkspaceBackupManifest(
    val format: String = WorkspaceBackupFormat.FORMAT_IDENTIFIER,
    val formatVersion: Int = WorkspaceBackupFormat.CURRENT_FORMAT_VERSION,
    val createdAtMillis: Long = 0L,
    val encrypted: Boolean = false,
    val includePdfs: Boolean = false,
    val kdfAlgorithm: String? = null,
    val kdfIterations: Int? = null,
    val saltBase64: String? = null,
    val ivBase64: String? = null,
    val cipherAlgorithm: String? = null,
    val tagBits: Int? = null,
    val ciphertextSha256: String? = null,
    val ciphertextSizeBytes: Long? = null,
    val entryDigests: Map<String, BackupEntryDigest> = emptyMap(),
    val sectionCounts: WorkspaceSectionCounts = WorkspaceSectionCounts(),
)

// ---- Section 1: Library, Metadata, Shelves, Bookmarks & Revisions ----------

@Serializable
data class LibraryBackupSection(
    val documents: List<DocumentBackupRecord> = emptyList(),
    val metadata: List<DocumentMetadataBackupRecord> = emptyList(),
    val shelves: List<ShelfBackupRecord> = emptyList(),
    val shelfMemberships: List<ShelfMembershipBackupRecord> = emptyList(),
    val bookmarks: List<BookmarkBackupRecord> = emptyList(),
    val readingPositions: List<ReadingPositionBackupRecord> = emptyList(),
    val readingSessions: List<ReadingSessionBackupRecord> = emptyList(),
    val revisions: List<DocumentRevisionBackupRecord> = emptyList(),
    val pageIdentities: List<PageIdentityBackupRecord> = emptyList(),
    val importedPdfAnnotations: List<ImportedPdfAnnotationBackupRecord> = emptyList(),
)

@Serializable
data class DocumentBackupRecord(
    val documentId: String,
    val title: String,
    val storageMode: String,
    val localFileName: String? = null,
    val sizeBytes: Long,
    val pageCount: Int,
    val mimeType: String = "application/pdf",
    val contentHash: String? = null,
    val documentRevision: Int = 0,
    val addedAt: Long,
    val lastOpenedAt: Long,
    val appearanceOverrideId: String? = null,
    val bundledArchiveEntry: String? = null,
)

@Serializable
data class DocumentMetadataBackupRecord(
    val documentId: String,
    val displayTitle: String? = null,
    val authorsJson: String = "[]",
    val publicationYear: Int? = null,
    val venue: String? = null,
    val volume: String? = null,
    val issue: String? = null,
    val pages: String? = null,
    val doi: String? = null,
    val arxivId: String? = null,
    val isbn: String? = null,
    val citekey: String? = null,
    val abstractText: String? = null,
    val readingStatus: String = "TO_READ",
    val pinned: Boolean = false,
    val domainHint: String? = null,
    val metadataSource: String = "PDF_INFO",
    val updatedAt: Long = 0L,
)

@Serializable
data class ShelfBackupRecord(
    val shelfId: String,
    val name: String,
    val description: String? = null,
    val colorArgb: Int? = null,
    val sortOrder: Int = 0,
    val createdAt: Long = 0L,
)

@Serializable
data class ShelfMembershipBackupRecord(
    val shelfId: String,
    val documentId: String,
)

@Serializable
data class BookmarkBackupRecord(
    val bookmarkId: String,
    val documentId: String,
    val pageIndex: Int,
    val pageOffsetFraction: Float,
    val label: String,
    val colorArgb: Int,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class ReadingPositionBackupRecord(
    val documentId: String,
    val pageIndex: Int,
    val pageOffsetFraction: Float,
    val zoom: Float,
    val updatedAt: Long,
)

@Serializable
data class ReadingSessionBackupRecord(
    val sessionId: String,
    val documentId: String,
    val startedAt: Long,
    val endedAt: Long,
    val durationMs: Long,
    val pagesRead: Int,
    val startPage: Int,
    val endPage: Int,
)

@Serializable
data class DocumentRevisionBackupRecord(
    val revisionId: String,
    val documentId: String,
    val parentRevisionId: String? = null,
    val revisionNumber: Int,
    val sourceFingerprint: String,
    val outputFingerprint: String? = null,
    val operationSummary: String,
    val pageIdentityMapJson: String,
    val workingFileName: String? = null,
    val revisionState: String,
    val createdAt: Long,
    val bundledWorkingArchiveEntry: String? = null,
)

@Serializable
data class PageIdentityBackupRecord(
    val identityId: String,
    val documentId: String,
    val revisionId: String,
    val stablePageId: String,
    val currentPageIndex: Int,
    val sourcePageId: String? = null,
    val sourceDocumentId: String? = null,
    val pageFingerprint: String = "",
    val rotationDegrees: Int = 0,
    val deleted: Boolean = false,
)

@Serializable
data class ImportedPdfAnnotationBackupRecord(
    val importId: String,
    val documentId: String,
    val revisionId: String,
    val pdfAnnotationName: String? = null,
    val pdfFingerprint: String,
    val pdfSubtype: String,
    val pageIndex: Int,
    val stablePageId: String? = null,
    val lexpiraAnnotationId: String? = null,
    val lexpiraInkStrokeId: String? = null,
    val portability: String,
    val preservedRaw: Boolean,
    val importedAt: Long,
)

// ---- Section 2: Ink Strokes & Brush Presets --------------------------------

@Serializable
data class InkBackupSection(
    val strokes: List<InkStrokeBackupRecord> = emptyList(),
    val brushPresets: List<BrushPresetBackupRecord> = emptyList(),
)

@Serializable
data class InkStrokeBackupRecord(
    val strokeId: String,
    val documentId: String,
    val documentRevision: Int,
    val pageIndex: Int,
    val brushPresetId: String,
    val colorArgb: Int,
    val baseThickness: Float,
    val opacity: Float,
    val pressureSensitivity: Float,
    val coordinateSpaceVersion: Int,
    val samplesBase64: String,
    val brushFamilyBase64: String? = null,
    val boundsLeft: Float,
    val boundsTop: Float,
    val boundsRight: Float,
    val boundsBottom: Float,
    val zOrder: Int,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class BrushPresetBackupRecord(
    val presetId: String,
    val name: String,
    val kind: String,
    val colorArgb: Int,
    val thickness: Float,
    val opacity: Float,
    val pressureSensitivity: Float,
    val tiltSensitivity: Float,
    val pinch: Float,
    val slantDegrees: Float,
    val tipScaleX: Float,
    val tipScaleY: Float,
    val cornerRounding: Float,
    val brushFamilyBase64: String? = null,
    val isBuiltin: Boolean,
    val sortOrder: Int,
)

// ---- Section 3: Research Workspace, Matrices, Concepts & Excerpts ----------

@Serializable
data class ResearchWorkspaceBackupSection(
    val annotations: List<AnnotationBackupRecord> = emptyList(),
    val textAnchors: List<TextAnchorBackupRecord> = emptyList(),
    val commentThreads: List<CommentThreadBackupRecord> = emptyList(),
    val comments: List<CommentBackupRecord> = emptyList(),
    val tags: List<TagBackupRecord> = emptyList(),
    val annotationTags: List<AnnotationTagBackupRecord> = emptyList(),
    val collections: List<CollectionBackupRecord> = emptyList(),
    val collectionItems: List<CollectionItemBackupRecord> = emptyList(),
    val relations: List<RelationBackupRecord> = emptyList(),
    val categories: List<CategoryBackupRecord> = emptyList(),
    val synthesisMatrices: List<SynthesisMatrixBackupRecord> = emptyList(),
    val matrixColumns: List<MatrixColumnBackupRecord> = emptyList(),
    val matrixCells: List<MatrixCellBackupRecord> = emptyList(),
    val concepts: List<ResearchConceptBackupRecord> = emptyList(),
    val conceptOccurrences: List<ConceptOccurrenceBackupRecord> = emptyList(),
    val figureExcerpts: List<FigureExcerptBackupRecord> = emptyList(),
)

@Serializable
data class AnnotationBackupRecord(
    val annotationId: String,
    val documentId: String? = null,
    val documentRevision: Int,
    val type: String,
    val authorLocalId: String,
    val colorArgb: Long,
    val opacity: Float,
    val title: String? = null,
    val content: String? = null,
    val payloadJson: String,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    val annotationVersion: Int,
)

@Serializable
data class TextAnchorBackupRecord(
    val anchorId: String,
    val annotationId: String,
    val documentId: String,
    val documentRevision: Int,
    val ordinal: Int,
    val startPageIndex: Int,
    val endPageIndex: Int,
    val selectedText: String,
    val exactTextHash: String,
    val prefixText: String,
    val suffixText: String,
    val startTextOffset: Int,
    val endTextOffset: Int,
    val pageGeometryJson: String,
    val extractionMethod: String,
    val extractionVersion: Int,
    val anchorVersion: Int,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class CommentThreadBackupRecord(
    val threadId: String,
    val annotationId: String,
    val rootCommentId: String,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class CommentBackupRecord(
    val commentId: String,
    val threadId: String,
    val parentCommentId: String? = null,
    val body: String,
    val status: String,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class TagBackupRecord(
    val tagId: String,
    val name: String,
    val normalizedName: String,
    val colorArgb: Long? = null,
    val createdAt: Long,
)

@Serializable
data class AnnotationTagBackupRecord(
    val annotationId: String,
    val tagId: String,
)

@Serializable
data class CollectionBackupRecord(
    val collectionId: String,
    val name: String,
    val description: String? = null,
    val createdAt: Long,
)

@Serializable
data class CollectionItemBackupRecord(
    val collectionId: String,
    val annotationId: String,
)

@Serializable
data class RelationBackupRecord(
    val relationId: String,
    val fromType: String,
    val fromId: String,
    val relation: String,
    val toType: String,
    val toId: String,
    val createdAt: Long,
)

@Serializable
data class CategoryBackupRecord(
    val categoryId: String,
    val name: String,
    val colorArgb: Long? = null,
    val sortOrder: Int,
)

@Serializable
data class SynthesisMatrixBackupRecord(
    val matrixId: String,
    val title: String,
    val description: String? = null,
    val collectionId: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class MatrixColumnBackupRecord(
    val columnId: String,
    val matrixId: String,
    val title: String,
    val sortOrder: Int,
    val columnType: String,
)

@Serializable
data class MatrixCellBackupRecord(
    val cellId: String,
    val matrixId: String,
    val documentId: String,
    val columnId: String,
    val content: String,
    val linkedAnnotationIdsJson: String,
    val updatedAt: Long,
)

@Serializable
data class ResearchConceptBackupRecord(
    val conceptId: String,
    val canonicalName: String,
    val normalizedName: String,
    val description: String? = null,
    val domainHint: String? = null,
    val extractionMethod: String,
    val modelProvenance: String? = null,
    val reviewStatus: String,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class ConceptOccurrenceBackupRecord(
    val occurrenceId: String,
    val conceptId: String,
    val documentId: String? = null,
    val documentRevisionId: String? = null,
    val stablePageId: String? = null,
    val pageIndex: Int,
    val chunkId: String? = null,
    val annotationId: String? = null,
    val relationType: String,
    val evidenceQuote: String,
    val confidence: Float? = null,
    val extractionMethod: String,
    val modelProvenance: String? = null,
    val confirmedByUser: Boolean,
    val createdAt: Long,
)

@Serializable
data class FigureExcerptBackupRecord(
    val excerptId: String,
    val documentId: String? = null,
    val documentTitleSnapshot: String,
    val pageIndex: Int,
    val cropRectJson: String,
    val imageFileName: String,
    val caption: String,
    val ocrText: String? = null,
    val createdAt: Long,
    val bundledArchiveEntry: String? = null,
)

// ---- Section 4: FSRS-6 Learning Ecosystem & Captures -----------------------

@Serializable
data class LearningWorkspaceBackupSection(
    val learningData: LearningBackupData = LearningBackupData(),
    val noteTagMappings: List<LearningNoteTagBackupRecord> = emptyList(),
    val vocabularyCaptures: List<VocabularyCaptureBackupRecord> = emptyList(),
    val vocabularyReviews: List<VocabularyReviewBackupRecord> = emptyList(),
    val practiceAttempts: List<PracticeAttemptBackupRecord> = emptyList(),
)

@Serializable
data class LearningNoteTagBackupRecord(
    val noteId: String,
    val tagId: String,
)

@Serializable
data class VocabularyCaptureBackupRecord(
    val captureId: String,
    val surfaceForm: String,
    val lemma: String,
    val normalizedLemma: String,
    val sourceLanguage: String,
    val targetLanguage: String,
    val selectedSenseId: String? = null,
    val contextualMeaning: String,
    val sourceSentence: String,
    val translatedSentence: String? = null,
    val documentId: String,
    val documentRevision: Int,
    val pageIndex: Int,
    val documentAnchorId: String? = null,
    val alternativeMeaningsJson: String,
    val selectedSynonymsJson: String,
    val pronunciationIpa: String? = null,
    val provenanceJson: String,
    val savedAt: Long,
    val schemaVersion: Int,
)

@Serializable
data class VocabularyReviewBackupRecord(
    val captureId: String,
    val dueAt: Long,
    val intervalDays: Int,
    val repetitions: Int,
    val ease: Double,
    val lapses: Int,
    val lastReviewedAt: Long? = null,
)

@Serializable
data class PracticeAttemptBackupRecord(
    val attemptId: String,
    val cardId: String? = null,
    val learningNoteId: String,
    val mode: String,
    val userResponse: String? = null,
    val expectedAnswer: String,
    val evaluatorMatch: String,
    val userAcceptedCorrect: Boolean? = null,
    val durationMs: Long? = null,
    val attemptedAt: Long,
)

// ---- Section 5: Strictly Non-Secret AI Routing & App Preferences -----------

@Serializable
data class NonSecretAiBackupSection(
    val activeProviderId: String = "disabled",
    val activeModelId: String? = null,
    val cloudProcessingEnabled: Boolean = false,
    val sendSelectedTextOnly: Boolean = true,
    val showDataPreview: Boolean = true,
    val rememberConsent: Boolean = false,
    val requestTimeoutMs: Long = 60_000L,
    val maxOutputTokens: Int = 1024,
    val responseLanguage: String? = null,
    val translationTargetLanguage: String? = null,
    val webSearchForTranslation: Boolean = false,
    val contextLengthChars: Int = 600,
    val customProviders: List<AiProviderProfile> = emptyList(),
    val providerModels: Map<String, String> = emptyMap(),
    val fallbackPolicy: AiFallbackPolicy = AiFallbackPolicy.DISABLED,
    val approvedFallbackProviderIds: List<String> = emptyList(),
    val taskRoutes: Map<String, AiTaskRoutePref> = emptyMap(),
    val allowRemoteBulkEmbedding: Boolean = false,
    val dailyTokenBudget: Int? = null,
    val dbConnections: List<AiConnectionBackupRecord> = emptyList(),
    val dbTaskRoutes: List<AiDbTaskRouteBackupRecord> = emptyList(),
    val generalPreferences: NonSecretGeneralPrefsBackupRecord = NonSecretGeneralPrefsBackupRecord(),
)

@Serializable
data class AiConnectionBackupRecord(
    val connectionId: String,
    val definitionId: String,
    val displayName: String,
    val baseUrl: String,
    val protocol: String,
    val authScheme: String,
    val isLocal: Boolean,
    val allowCleartextLan: Boolean,
    val enabled: Boolean,
    val requiresApiKey: Boolean,
    val defaultModelId: String? = null,
    val defaultEmbeddingModelId: String? = null,
    val defaultRerankModelId: String? = null,
    val defaultVisionModelId: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class AiDbTaskRouteBackupRecord(
    val taskType: String,
    val connectionId: String,
    val modelId: String? = null,
    val fallbackPolicy: String,
    val enabled: Boolean,
    val updatedAt: Long,
)

@Serializable
data class NonSecretGeneralPrefsBackupRecord(
    val appLanguage: AppLanguage = AppLanguage.SYSTEM,
    val appThemeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val globalAppearanceId: String = "original",
    val autoNightAppearanceId: String? = null,
    val readerLayoutMode: ReaderLayoutMode = ReaderLayoutMode.SINGLE_CONTINUOUS,
    val lockHorizontalPan: Boolean = false,
    val sPenButtonAction: SPenButtonAction = SPenButtonAction.ERASER,
    val hoverButtonScrollMode: HoverButtonScrollMode = HoverButtonScrollMode.ZONE_TAP_HOLD,
    val hoverButtonScrollStepFraction: Float = 0.35f,
    val hoverButtonScrollSpeed: Float = 1.0f,
    val holdToSnapEnabled: Boolean = true,
    val straightHighlighterEnabled: Boolean = false,
    val eraserPartialMode: Boolean = false,
    val eraserHighlighterOnly: Boolean = false,
    val eraserDiameterDp: Float = 24f,
    val documentExtendedMargins: Map<String, ExtendedMarginPref> = emptyMap(),
    val directFsrsCardOnWordSave: Boolean = true,
    val ocrScript: String = "LATIN",
)

// ---- Export, Inspection, Dry-Run & Restore Summaries -----------------------

data class ArchiveHeaderInfo(
    val encrypted: Boolean,
    val formatVersion: Int,
    val createdAtMillis: Long,
    val includePdfs: Boolean,
)

data class WorkspaceExportSummary(
    val archiveSizeBytes: Long,
    val encrypted: Boolean,
    val includePdfs: Boolean,
    val counts: WorkspaceSectionCounts,
    val manifestSha256: String,
)

data class WorkspaceDryRunReport(
    val valid: Boolean,
    val encrypted: Boolean,
    val formatVersion: Int,
    val createdAtMillis: Long,
    val includePdfs: Boolean,
    val policy: WorkspaceConflictPolicy,
    val counts: WorkspaceSectionCounts,
    val wouldInsertCount: Int,
    val wouldUpdateCount: Int,
    val wouldSkipCount: Int,
    val wouldReplaceExistingCount: Int,
    val providersRequiringApiKey: List<String>,
    val errors: List<String>,
    val warnings: List<String>,
)

data class WorkspaceRestoreSummary(
    val policy: WorkspaceConflictPolicy,
    val restoredDocuments: Int,
    val restoredAnnotations: Int,
    val restoredInkStrokes: Int,
    val restoredLearningNotes: Int,
    val restoredStudyCards: Int,
    val restoredReviewEvents: Int,
    val restoredExcerpts: Int,
    val restoredPdfFiles: Int,
    val restoredAiRoutes: Int,
    val skippedExisting: Int,
    val providersRequiringApiKey: List<String>,
    val warnings: List<String>,
)
