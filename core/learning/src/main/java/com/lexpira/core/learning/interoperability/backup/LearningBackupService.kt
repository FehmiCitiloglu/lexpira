package com.lexpira.core.learning.interoperability.backup

import android.content.Context
import androidx.room.withTransaction
import com.lexpira.core.annotation.repository.FigureExcerptRepository
import com.lexpira.core.annotation.repository.TagNormalizer
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.LearningNoteTagEntity
import com.lexpira.core.database.entity.TagEntity
import com.lexpira.core.learning.domain.CardTemplate
import com.lexpira.core.learning.domain.CardTemplateRepository
import com.lexpira.core.learning.domain.CardType
import com.lexpira.core.learning.domain.DeckExportResult
import com.lexpira.core.learning.domain.DeckExportService
import com.lexpira.core.learning.domain.DeckImportResult
import com.lexpira.core.learning.domain.DeckImportService
import com.lexpira.core.learning.domain.DeckRepository
import com.lexpira.core.learning.domain.ExportFormat
import com.lexpira.core.learning.domain.IncrementalReadingItem
import com.lexpira.core.learning.domain.LearningDeck
import com.lexpira.core.learning.domain.LearningEntityMappers
import com.lexpira.core.learning.domain.LearningNote
import com.lexpira.core.learning.domain.LearningNoteKind
import com.lexpira.core.learning.domain.LearningSettings
import com.lexpira.core.learning.domain.LearningSettingsRepository
import com.lexpira.core.learning.domain.NoteExtractionSource
import com.lexpira.core.learning.domain.ReviewEvent
import com.lexpira.core.learning.domain.StudyCard
import com.lexpira.core.learning.interoperability.anki.AnkiTextExporter
import com.lexpira.core.learning.interoperability.anki.ApkgCodec
import com.lexpira.core.learning.interoperability.csv.CsvTsvCodec
import com.lexpira.core.learning.scheduler.LearningState
import com.lexpira.core.learning.scheduler.SchedulerMemoryState
import com.lexpira.core.learning.scheduler.SchedulerPreset
import com.lexpira.core.learning.scheduler.SchedulerVersion
import com.lexpira.core.learning.scheduler.SpacedRepetitionScheduler
import com.lexpira.core.learning.scheduler.StudyDayClock
import com.lexpira.core.learning.templates.BuiltInCardTemplates
import com.lexpira.core.learning.templates.CardGenerationService
import com.lexpira.core.learning.templates.ClozeEngine
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Versioned Learning Backup & Restore (Section 29).
 *
 * Includes:
 * - Learning notes (with user-edited fields, tags, and textual source references)
 * - Study cards & card templates
 * - Decks & scheduler presets (with versioned FSRS-6 parameters)
 * - Card scheduling states (preserving stability, difficulty, due dates, versions)
 * - Full durable review event history
 * - Learning settings
 *
 * Strictly excludes:
 * - API credentials / secrets
 * - Private source PDF bytes / file paths / SAF URIs
 *
 * Safety defenses:
 * - Size cap (32 MiB default, injectable for tests) checked BEFORE JSON parsing
 * - Rejects corrupted JSON & unsupported future schema versions
 * - Validates unique IDs, referential integrity (cards -> notes/decks, states -> cards,
 *   events -> cards), valid FSRS configurations and scheduling states
 * - Rejects path-traversal strings (`../`, `file://`, `content://`) in metadata fields
 * - Supports dry-run [validate] report and transactional restore with conflict resolution
 */

@Serializable
data class CardSchedulingBackupEntry(
    val cardId: String,
    val state: SchedulerMemoryState,
)

@Serializable
data class LearningBackupData(
    val presets: List<SchedulerPreset> = emptyList(),
    val decks: List<LearningDeck> = emptyList(),
    val templates: List<CardTemplate> = emptyList(),
    val notes: List<LearningNote> = emptyList(),
    val cards: List<StudyCard> = emptyList(),
    val schedulingStates: List<CardSchedulingBackupEntry> = emptyList(),
    val reviewEvents: List<ReviewEvent> = emptyList(),
    val settings: LearningSettings? = null,
    val incrementalReadingItems: List<IncrementalReadingItem> = emptyList(),
)

@Serializable
data class LearningBackupEnvelope(
    val format: String = FORMAT_IDENTIFIER,
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val exportedAtMillis: Long = 0L,
    val schedulerVersion: String = SchedulerVersion.FSRS_6_1_0.id,
    val data: LearningBackupData = LearningBackupData(),
) {
    companion object {
        const val FORMAT_IDENTIFIER = "lexpira-learning-backup"
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

enum class RestoreConflictPolicy {
    SKIP_EXISTING,
    MERGE_KEEP_HISTORY,
    REPLACE_ALL,
}

data class BackupValidationReport(
    val valid: Boolean,
    val errors: List<String>,
    val warnings: List<String>,
    val noteCount: Int,
    val cardCount: Int,
    val deckCount: Int,
    val reviewEventCount: Int,
)

data class BackupRestoreSummary(
    val restoredPresets: Int,
    val restoredDecks: Int,
    val restoredNotes: Int,
    val restoredCards: Int,
    val restoredSchedulingStates: Int,
    val restoredReviewEvents: Int,
    val skippedExisting: Int,
)

@Singleton
class LearningBackupService @Inject constructor(
    private val db: LexpiraDatabase,
    private val scheduler: SpacedRepetitionScheduler,
    private val decks: DeckRepository,
    private val templates: CardTemplateRepository,
    private val settingsRepo: LearningSettingsRepository,
    private val clock: StudyDayClock,
) {
    private val maxBytes: Int = MAX_BACKUP_BYTES

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    suspend fun createBackupJson(deckId: String? = null): AppResult<String> = try {
        val envelope = buildBackupEnvelope(deckId)
        AppResult.ok(json.encodeToString(LearningBackupEnvelope.serializer(), envelope))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppResult.err(AppError.Storage("Could not create learning backup", e))
    }

    suspend fun buildBackupEnvelope(deckId: String? = null): LearningBackupEnvelope {
        decks.ensureDefaults()
        templates.ensureDefaultTemplates()
        val allPresets = db.schedulerPresetDao().all().map(LearningEntityMappers::toDomain)
        val allDecks = db.learningDeckDao().all().map(LearningEntityMappers::toDomain)
        val allTemplates = db.cardTemplateDao().all().map(LearningEntityMappers::toDomain)
        val allCards = db.studyCardDao().all().map(LearningEntityMappers::toDomain)
            .let { list -> if (deckId != null) list.filter { it.deckId == deckId } else list }
        val cardIds = allCards.mapTo(HashSet(allCards.size)) { it.id }
        val noteIds = allCards.mapTo(HashSet(allCards.size)) { it.learningNoteId }
        val allNotes = db.learningNoteDao().all().map(LearningEntityMappers::toDomain)
            .let { list -> if (deckId != null) list.filter { it.id in noteIds } else list }
        val states = db.cardSchedulingStateDao().all()
            .filter { it.cardId in cardIds }
            .map { CardSchedulingBackupEntry(it.cardId, LearningEntityMappers.toDomain(it)) }
        val events = db.reviewEventDao().allActive()
            .filter { it.cardId in cardIds }
            .map(LearningEntityMappers::toDomain)
        val filteredDecks = if (deckId != null) allDecks.filter { it.id == deckId } else allDecks
        val currentSettings = settingsRepo.getSettings()
        val irItems = if (deckId == null) {
            db.incrementalReadingDao().all().map(LearningEntityMappers::toDomain)
        } else {
            emptyList()
        }

        return LearningBackupEnvelope(
            exportedAtMillis = clock.nowMillis(),
            data = LearningBackupData(
                presets = allPresets,
                decks = filteredDecks,
                templates = allTemplates,
                notes = allNotes,
                cards = allCards,
                schedulingStates = states,
                reviewEvents = events,
                settings = currentSettings,
                incrementalReadingItems = irItems,
            ),
        )
    }

    fun parse(rawJson: String, byteLimit: Int = maxBytes): AppResult<LearningBackupEnvelope> {
        val bytes = rawJson.toByteArray(Charsets.UTF_8).size
        if (bytes > byteLimit) {
            return AppResult.err(AppError.Storage("Backup exceeds size limit ($bytes bytes > $byteLimit bytes)."))
        }
        val envelope = try {
            json.decodeFromString(LearningBackupEnvelope.serializer(), rawJson)
        } catch (e: Exception) {
            return AppResult.err(AppError.InvalidResponse("Backup file is corrupted or not valid JSON."))
        }
        if (envelope.format != LearningBackupEnvelope.FORMAT_IDENTIFIER) {
            return AppResult.err(AppError.InvalidResponse("Unsupported backup format '${envelope.format}'."))
        }
        if (envelope.schemaVersion < 1 || envelope.schemaVersion > LearningBackupEnvelope.CURRENT_SCHEMA_VERSION) {
            return AppResult.err(
                AppError.FeatureUnavailable(
                    "Backup schema version ${envelope.schemaVersion} is not supported (max ${LearningBackupEnvelope.CURRENT_SCHEMA_VERSION}).",
                ),
            )
        }
        return AppResult.ok(envelope)
    }

    /** Dry-run validation verifying uniqueness, referential integrity, path safety, and FSRS state validity. */
    fun validate(envelope: LearningBackupEnvelope): BackupValidationReport {
        val data = envelope.data
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        // Path traversal / credential safety checks
        fun checkSafeId(label: String, value: String?) {
            if (value == null) return
            if (value.contains("..") || value.contains("file://", ignoreCase = true) || value.contains("content://", ignoreCase = true)) {
                errors += "$label contains forbidden path or URI pattern."
            }
        }

        // Duplicate checks
        val noteIds = HashSet<String>(data.notes.size)
        for (n in data.notes) {
            checkSafeId("Note ${n.id}", n.id)
            checkSafeId("DocumentTitleSnapshot", n.documentTitleSnapshot)
            if (n.id.isBlank()) errors += "Found learning note with blank id."
            if (!noteIds.add(n.id)) errors += "Duplicate learning note id '${n.id}'."
            if (n.lemma.isBlank() || n.contextualMeaning.isBlank()) {
                errors += "Learning note '${n.id}' is missing lemma or contextual meaning."
            }
        }

        val deckIds = HashSet<String>(data.decks.size)
        for (d in data.decks) {
            checkSafeId("Deck ${d.id}", d.id)
            if (!deckIds.add(d.id)) errors += "Duplicate deck id '${d.id}'."
        }

        val presetIds = HashSet<String>(data.presets.size)
        for (p in data.presets) {
            if (!presetIds.add(p.id)) errors += "Duplicate scheduler preset id '${p.id}'."
            val cfgCheck = scheduler.validateConfiguration(p.configuration)
            if (cfgCheck.isFailure) {
                errors += "Scheduler preset '${p.id}' is invalid: ${cfgCheck.exceptionOrNull()?.message}"
            }
        }

        val cardIds = HashSet<String>(data.cards.size)
        for (c in data.cards) {
            checkSafeId("Card ${c.id}", c.id)
            if (c.id.isBlank()) errors += "Found study card with blank id."
            if (!cardIds.add(c.id)) errors += "Duplicate study card id '${c.id}'."
            if (c.learningNoteId !in noteIds) {
                errors += "Study card '${c.id}' references missing learning note '${c.learningNoteId}'."
            }
            if (deckIds.isNotEmpty() && c.deckId !in deckIds) {
                warnings += "Study card '${c.id}' references deck '${c.deckId}' not listed in backup; will map to default deck on restore if missing."
            }
        }

        val stateCardIds = HashSet<String>(data.schedulingStates.size)
        for (entry in data.schedulingStates) {
            if (!stateCardIds.add(entry.cardId)) {
                errors += "Duplicate scheduling state for card '${entry.cardId}'."
            }
            if (entry.cardId !in cardIds) {
                errors += "Scheduling state references unknown card '${entry.cardId}'."
            }
            val stateCheck = scheduler.validateState(entry.state)
            if (stateCheck.isFailure) {
                errors += "Invalid scheduling state for card '${entry.cardId}': ${stateCheck.exceptionOrNull()?.message}"
            }
        }

        val eventIds = HashSet<String>(data.reviewEvents.size)
        for (ev in data.reviewEvents) {
            if (!eventIds.add(ev.id)) errors += "Duplicate review event id '${ev.id}'."
            if (ev.cardId !in cardIds) {
                errors += "Review event '${ev.id}' references unknown card '${ev.cardId}'."
            }
            if (SchedulerVersion.fromIdOrNull(ev.schedulerVersion) == null) {
                errors += "Review event '${ev.id}' references unsupported scheduler version '${ev.schedulerVersion}'."
            }
        }

        return BackupValidationReport(
            valid = errors.isEmpty(),
            errors = errors,
            warnings = warnings,
            noteCount = data.notes.size,
            cardCount = data.cards.size,
            deckCount = data.decks.size,
            reviewEventCount = data.reviewEvents.size,
        )
    }

    /**
     * Atomically restores a validated backup into Room with selectable conflict resolution.
     * Any validation or SQL error aborts the entire transaction with zero partial state.
     */
    suspend fun restoreFromJson(
        rawJson: String,
        policy: RestoreConflictPolicy = RestoreConflictPolicy.MERGE_KEEP_HISTORY,
        byteLimit: Int = maxBytes,
    ): AppResult<BackupRestoreSummary> = try {
        val parsed = parse(rawJson, byteLimit)
        if (parsed is AppResult.Err) return parsed
        val envelope = (parsed as AppResult.Ok).value
        val report = validate(envelope)
        if (!report.valid) {
            return AppResult.err(AppError.InvalidResponse(report.errors.joinToString("; ")))
        }
        val data = envelope.data

        val summary = db.withTransaction {
            val (defaultDeck, defaultPreset) = decks.ensureDefaults()
            templates.ensureDefaultTemplates()

            if (policy == RestoreConflictPolicy.REPLACE_ALL) {
                db.learningNoteDao().deleteAll()
            }

            var restoredPresets = 0
            var restoredDecks = 0
            var restoredNotes = 0
            var restoredCards = 0
            var restoredStates = 0
            var restoredEvents = 0
            var skippedExisting = 0

            val existingPresetIds = db.schedulerPresetDao().all().map { it.presetId }.toHashSet()
            for (p in data.presets) {
                if (policy == RestoreConflictPolicy.SKIP_EXISTING && p.id in existingPresetIds) {
                    skippedExisting++; continue
                }
                db.schedulerPresetDao().upsert(LearningEntityMappers.toEntity(p))
                restoredPresets++
            }

            val existingDeckIds = db.learningDeckDao().all().map { it.deckId }.toHashSet()
            for (d in data.decks) {
                if (policy == RestoreConflictPolicy.SKIP_EXISTING && d.id in existingDeckIds) {
                    skippedExisting++; continue
                }
                db.learningDeckDao().upsert(LearningEntityMappers.toEntity(d))
                existingDeckIds += d.id
                restoredDecks++
            }

            for (t in data.templates) {
                db.cardTemplateDao().upsert(LearningEntityMappers.toEntity(t))
            }

            val existingNoteIds = db.learningNoteDao().all().map { it.noteId }.toHashSet()
            val tagDao = db.tagDao()
            val noteTagDao = db.learningNoteTagDao()
            for (n in data.notes) {
                if (policy == RestoreConflictPolicy.SKIP_EXISTING && n.id in existingNoteIds) {
                    skippedExisting++; continue
                }
                db.learningNoteDao().upsert(LearningEntityMappers.toEntity(n))
                syncUnifiedNoteTags(tagDao, noteTagDao, n.id, n.tags, clock.nowMillis())
                existingNoteIds += n.id
                restoredNotes++
            }

            val existingCardIds = db.studyCardDao().all().map { it.cardId }.toHashSet()
            val restoredCardIdSet = HashSet<String>()
            for (c in data.cards) {
                if (policy == RestoreConflictPolicy.SKIP_EXISTING && c.id in existingCardIds) {
                    skippedExisting++; continue
                }
                val safeDeckId = if (c.deckId in existingDeckIds) c.deckId else defaultDeck.id
                db.studyCardDao().upsert(LearningEntityMappers.toEntity(c.copy(deckId = safeDeckId)))
                restoredCardIdSet += c.id
                restoredCards++
            }

            for (entry in data.schedulingStates) {
                if (policy == RestoreConflictPolicy.SKIP_EXISTING && entry.cardId !in restoredCardIdSet) {
                    continue
                }
                val safeState = entry.state.copy(
                    schedulerPresetId = if (db.schedulerPresetDao().byId(entry.state.schedulerPresetId) != null) {
                        entry.state.schedulerPresetId
                    } else {
                        defaultPreset.id
                    },
                )
                db.cardSchedulingStateDao().upsert(LearningEntityMappers.toEntity(entry.cardId, safeState))
                restoredStates++
            }

            // Ensure every restored card has a valid scheduling state even if omitted from backup.
            for (cardId in restoredCardIdSet) {
                if (db.cardSchedulingStateDao().byCardId(cardId) == null) {
                    val fallbackState = SchedulerMemoryState(
                        learningState = LearningState.NEW,
                        dueAtMillis = clock.nowMillis(),
                        schedulerPresetId = defaultPreset.id,
                        updatedAtMillis = clock.nowMillis(),
                    )
                    db.cardSchedulingStateDao().upsert(LearningEntityMappers.toEntity(cardId, fallbackState))
                    restoredStates++
                }
            }

            val existingEventIds = db.reviewEventDao().allIncludingUndone().map { it.eventId }.toHashSet()
            val eventsToUpsert = mutableListOf<com.lexpira.core.database.entity.ReviewEventEntity>()
            for (ev in data.reviewEvents) {
                if (ev.id in existingEventIds) {
                    skippedExisting++
                    continue
                }
                if (db.studyCardDao().byId(ev.cardId) == null) continue
                eventsToUpsert += LearningEntityMappers.toEntity(ev)
                restoredEvents++
            }
            if (eventsToUpsert.isNotEmpty()) {
                db.reviewEventDao().upsertAll(eventsToUpsert)
            }

            data.settings?.let { s ->
                if (policy == RestoreConflictPolicy.REPLACE_ALL || db.learningSettingsDao().get() == null) {
                    db.learningSettingsDao().upsert(LearningEntityMappers.toEntity(s))
                }
            }

            if (data.incrementalReadingItems.isNotEmpty()) {
                val existingIrIds = db.incrementalReadingDao().all().map { it.itemId }.toHashSet()
                for (ir in data.incrementalReadingItems) {
                    if (policy == RestoreConflictPolicy.SKIP_EXISTING && ir.id in existingIrIds) continue
                    db.incrementalReadingDao().upsert(LearningEntityMappers.toEntity(ir))
                }
            }

            BackupRestoreSummary(
                restoredPresets = restoredPresets,
                restoredDecks = restoredDecks,
                restoredNotes = restoredNotes,
                restoredCards = restoredCards,
                restoredSchedulingStates = restoredStates,
                restoredReviewEvents = restoredEvents,
                skippedExisting = skippedExisting,
            )
        }
        AppResult.ok(summary)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppResult.err(AppError.Storage("Could not restore learning backup", e))
    }

    companion object {
        const val MAX_BACKUP_BYTES = 32 * 1024 * 1024
    }
}

internal suspend fun syncUnifiedNoteTags(
    tagDao: com.lexpira.core.database.dao.TagDao,
    noteTagDao: com.lexpira.core.database.dao.LearningNoteTagDao,
    noteId: String,
    tagNames: List<String>,
    nowMillis: Long,
) {
    noteTagDao.clearForNote(noteId)
    val seen = LinkedHashSet<String>()
    for (raw in tagNames) {
        val display = TagNormalizer.displayName(raw)
        if (display.isEmpty()) continue
        val normalized = TagNormalizer.normalize(display)
        if (normalized.isEmpty() || !seen.add(normalized)) continue
        val existing = tagDao.byNormalizedName(normalized)
        val tagId = if (existing != null) {
            existing.tagId
        } else {
            val createdId = "tag-${UUID.randomUUID()}"
            tagDao.insertIgnore(
                TagEntity(
                    tagId = createdId,
                    name = display,
                    normalizedName = normalized,
                    colorArgb = null,
                    createdAt = nowMillis,
                ),
            )
            tagDao.byNormalizedName(normalized)?.tagId ?: createdId
        }
        noteTagDao.assign(LearningNoteTagEntity(noteId = noteId, tagId = tagId))
    }
}

@Singleton
class DefaultDeckExportImportService private constructor(
    private val db: LexpiraDatabase,
    private val decks: DeckRepository,
    private val templates: CardTemplateRepository,
    private val cardGenerator: CardGenerationService,
    private val backupService: LearningBackupService,
    private val clock: StudyDayClock,
    private val figureExcerptRepository: FigureExcerptRepository?,
    private val workDirProvider: () -> File,
) : DeckExportService, DeckImportService {

    @Inject
    constructor(
        db: LexpiraDatabase,
        decks: DeckRepository,
        templates: CardTemplateRepository,
        cardGenerator: CardGenerationService,
        backupService: LearningBackupService,
        clock: StudyDayClock,
        figureExcerptRepository: FigureExcerptRepository,
        @ApplicationContext appContext: Context,
    ) : this(
        db = db,
        decks = decks,
        templates = templates,
        cardGenerator = cardGenerator,
        backupService = backupService,
        clock = clock,
        figureExcerptRepository = figureExcerptRepository as FigureExcerptRepository?,
        workDirProvider = { appContext.cacheDir },
    )

    constructor(
        db: LexpiraDatabase,
        decks: DeckRepository,
        templates: CardTemplateRepository,
        cardGenerator: CardGenerationService,
        backupService: LearningBackupService,
        clock: StudyDayClock,
        figureExcerptRepository: FigureExcerptRepository? = null,
        workDir: File? = null,
    ) : this(
        db = db,
        decks = decks,
        templates = templates,
        cardGenerator = cardGenerator,
        backupService = backupService,
        clock = clock,
        figureExcerptRepository = figureExcerptRepository,
        workDirProvider = { workDir ?: File(System.getProperty("java.io.tmpdir") ?: ".") },
    )

    override suspend fun export(format: ExportFormat, deckId: String?): AppResult<DeckExportResult> = try {
        val allDecks = db.learningDeckDao().all().map(LearningEntityMappers::toDomain)
        val decksById = allDecks.associateBy { it.id }
        val cards = db.studyCardDao().all().map(LearningEntityMappers::toDomain)
            .let { list -> if (deckId != null) list.filter { it.deckId == deckId } else list }
        val notesById = db.learningNoteDao().all().map(LearningEntityMappers::toDomain).associateBy { it.id }
        val noteCount = cards.map { it.learningNoteId }.distinct().size
        val singleDeckName = deckId?.let { decksById[it]?.title }

        val result = when (format) {
            ExportFormat.CSV -> DeckExportResult(
                format = format,
                suggestedFileName = "tomevo-vocabulary.csv",
                mimeType = "text/csv",
                content = CsvTsvCodec.export(cards, notesById, decksById, delimiter = ','),
                noteCount = noteCount,
                cardCount = cards.size,
            )

            ExportFormat.TSV -> DeckExportResult(
                format = format,
                suggestedFileName = "tomevo-vocabulary.tsv",
                mimeType = "text/tab-separated-values",
                content = CsvTsvCodec.export(cards, notesById, decksById, delimiter = '\t'),
                noteCount = noteCount,
                cardCount = cards.size,
            )

            ExportFormat.ANKI_TEXT_BASIC -> {
                val out = AnkiTextExporter.export(AnkiTextExporter.AnkiNoteFormat.BASIC, cards, notesById, decksById, singleDeckName)
                DeckExportResult(
                    format = format,
                    suggestedFileName = "tomevo-anki-basic.tsv",
                    mimeType = "text/tab-separated-values",
                    content = out.content,
                    noteCount = out.exportedCount,
                    cardCount = out.exportedCount,
                    warnings = out.warnings,
                )
            }

            ExportFormat.ANKI_TEXT_REVERSED -> {
                val out = AnkiTextExporter.export(AnkiTextExporter.AnkiNoteFormat.BASIC_AND_REVERSED, cards, notesById, decksById, singleDeckName)
                DeckExportResult(
                    format = format,
                    suggestedFileName = "tomevo-anki-reversed.tsv",
                    mimeType = "text/tab-separated-values",
                    content = out.content,
                    noteCount = out.exportedCount,
                    cardCount = out.exportedCount * 2,
                    warnings = out.warnings,
                )
            }

            ExportFormat.ANKI_TEXT_CLOZE -> {
                val out = AnkiTextExporter.export(AnkiTextExporter.AnkiNoteFormat.CLOZE, cards, notesById, decksById, singleDeckName)
                DeckExportResult(
                    format = format,
                    suggestedFileName = "tomevo-anki-cloze.tsv",
                    mimeType = "text/tab-separated-values",
                    content = out.content,
                    noteCount = out.exportedCount,
                    cardCount = out.exportedCount,
                    warnings = out.warnings,
                )
            }

            ExportFormat.ANKI_APKG -> {
                val states = db.cardSchedulingStateDao().all()
                    .associate { it.cardId to LearningEntityMappers.toDomain(it) }
                val excerptFileById = HashMap<String, File>()
                val figRepo = figureExcerptRepository
                if (figRepo != null) {
                    for (ex in figRepo.all()) {
                        figRepo.resolveImageFile(ex)?.let { f -> excerptFileById[ex.id.value] = f }
                    }
                }
                val filteredNotes = if (deckId != null) {
                    val ids = cards.mapTo(HashSet()) { it.learningNoteId }
                    notesById.values.filter { it.id in ids }
                } else {
                    notesById.values.toList()
                }
                val out = ApkgCodec.exportToApkg(
                    notes = filteredNotes,
                    cards = cards,
                    decks = allDecks,
                    schedulingStates = states,
                    resolveImageFile = { exId -> excerptFileById[exId] },
                    workDir = workDirProvider(),
                    nowMillis = clock.nowMillis(),
                    deckTitleOverride = singleDeckName,
                )
                DeckExportResult(
                    format = format,
                    suggestedFileName = out.suggestedFileName,
                    mimeType = "application/octet-stream",
                    content = "",
                    noteCount = out.noteCount,
                    cardCount = out.cardCount,
                    binaryContent = out.bytes,
                    mediaCount = out.mediaCount,
                )
            }

            ExportFormat.JSON_BACKUP -> {
                when (val jsonRes = backupService.createBackupJson(deckId)) {
                    is AppResult.Ok -> DeckExportResult(
                        format = format,
                        suggestedFileName = "tomevo-learning-backup.json",
                        mimeType = "application/json",
                        content = jsonRes.value,
                        noteCount = noteCount,
                        cardCount = cards.size,
                    )
                    is AppResult.Err -> return jsonRes
                }
            }
        }
        AppResult.ok(result)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppResult.err(AppError.Storage("Could not export learning data", e))
    }

    override suspend fun importDelimited(
        content: String,
        delimiter: Char,
        targetDeckId: String,
    ): AppResult<DeckImportResult> {
        val trimmedStart = content.trimStart()
        if (trimmedStart.startsWith("#separator:", ignoreCase = true) ||
            trimmedStart.startsWith("#notetype:", ignoreCase = true) ||
            trimmedStart.startsWith("#columns:", ignoreCase = true)
        ) {
            return importAnkiHeaderedTsv(content, targetDeckId)
        }
        return try {
            val (defaultDeck, defaultPreset) = decks.ensureDefaults()
            val activeTemplates = templates.ensureDefaultTemplates()
            val rows = CsvTsvCodec.parse(content, delimiter)
            if (rows.isEmpty()) {
                return AppResult.err(AppError.InvalidResponse("No valid vocabulary rows found in file."))
            }
            val now = clock.nowMillis()
            val warnings = mutableListOf<String>()
            var importedNotes = 0
            var importedCards = 0
            var skippedDuplicates = 0

            db.withTransaction {
                val deck = db.learningDeckDao().byId(targetDeckId)?.let(LearningEntityMappers::toDomain) ?: defaultDeck
                val presetId = deck.schedulerPresetId.ifBlank { defaultPreset.id }

                for (row in rows) {
                    val existingCard = db.studyCardDao().byId(row.stableId)
                    if (existingCard != null) {
                        skippedDuplicates++
                        continue
                    }
                    val note = CsvTsvCodec.rowToNote(row, now)
                    if (db.learningNoteDao().byId(note.id) == null) {
                        db.learningNoteDao().upsert(LearningEntityMappers.toEntity(note))
                        syncUnifiedNoteTags(db.tagDao(), db.learningNoteTagDao(), note.id, note.tags, now)
                        importedNotes++
                    }
                    val requestedType = runCatching { CardType.valueOf(row.cardType.uppercase()) }.getOrNull()
                    val report = cardGenerator.generateCards(
                        note = note,
                        deckId = deck.id,
                        enabledTemplates = activeTemplates,
                        requestedTypes = requestedType?.let(::setOf) ?: setOf(CardType.WORD_RECOGNITION),
                        existingCardTypes = emptySet(),
                        nowMillis = now,
                        idFactory = { row.stableId },
                    )
                    val cardsToSave = if (report.cards.isNotEmpty()) {
                        report.cards
                    } else {
                        listOf(
                            StudyCard(
                                id = row.stableId,
                                learningNoteId = note.id,
                                cardType = CardType.WORD_RECOGNITION,
                                templateId = BuiltInCardTemplates.ID_WORD_RECOGNITION,
                                deckId = deck.id,
                                siblingGroupId = note.id,
                                createdAt = now,
                                updatedAt = now,
                            ),
                        )
                    }
                    for (card in cardsToSave) {
                        db.studyCardDao().upsert(LearningEntityMappers.toEntity(card))
                        val state = SchedulerMemoryState(
                            learningState = LearningState.NEW,
                            dueAtMillis = now,
                            schedulerPresetId = presetId,
                            updatedAtMillis = now,
                        )
                        db.cardSchedulingStateDao().upsert(LearningEntityMappers.toEntity(card.id, state))
                        importedCards++
                    }
                }
            }

            AppResult.ok(
                DeckImportResult(
                    importedNotes = importedNotes,
                    importedCards = importedCards,
                    skippedDuplicates = skippedDuplicates,
                    warnings = warnings,
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppResult.err(AppError.Storage("Could not import delimited vocabulary file", e))
        }
    }

    override suspend fun importApkg(
        archiveBytes: ByteArray,
        targetDeckId: String,
    ): AppResult<DeckImportResult> = try {
        val payload = ApkgCodec.parseApkg(archiveBytes, workDirProvider())
        if (payload.notes.isEmpty()) {
            return AppResult.err(AppError.InvalidResponse("APKG archive contained no importable notes."))
        }
        persistImportedAnkiNotes(
            notes = payload.notes,
            mediaByFileName = payload.mediaByFileName,
            initialWarnings = payload.warnings,
            targetDeckId = targetDeckId,
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: IllegalArgumentException) {
        AppResult.err(AppError.InvalidResponse(e.message ?: "Invalid or unsafe APKG archive"))
    } catch (e: Exception) {
        AppResult.err(AppError.Storage("Could not import APKG archive", e))
    }

    override suspend fun importAnkiHeaderedTsv(
        content: String,
        targetDeckId: String,
    ): AppResult<DeckImportResult> = try {
        val parsed = ApkgCodec.parseAnkiHeaderedTsv(content)
        if (parsed.isEmpty()) {
            return AppResult.err(AppError.InvalidResponse("No valid Anki rows found in TSV file."))
        }
        persistImportedAnkiNotes(
            notes = parsed,
            mediaByFileName = emptyMap(),
            initialWarnings = emptyList(),
            targetDeckId = targetDeckId,
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppResult.err(AppError.Storage("Could not import Anki TSV file", e))
    }

    private suspend fun persistImportedAnkiNotes(
        notes: List<ApkgCodec.ImportedApkgNote>,
        mediaByFileName: Map<String, ApkgCodec.ImportedMediaFile>,
        initialWarnings: List<String>,
        targetDeckId: String,
    ): AppResult<DeckImportResult> {
        val (defaultDeck, defaultPreset) = decks.ensureDefaults()
        val activeTemplates = templates.ensureDefaultTemplates()
        val now = clock.nowMillis()
        val warnings = initialWarnings.toMutableList()
        var importedNotes = 0
        var importedCards = 0
        var skippedDuplicates = 0

        // Save any image media files into FigureExcerptRepository before the Room transaction.
        val savedExcerptIdByFileName = HashMap<String, String>()
        val figRepo = figureExcerptRepository
        if (figRepo != null) {
            for (item in notes) {
                val imgName = item.imageFileName ?: continue
                if (imgName in savedExcerptIdByFileName) continue
                val media = mediaByFileName[imgName] ?: continue
                val saved = figRepo.saveExcerpt(
                    documentId = null,
                    documentTitleSnapshot = item.deckName.ifBlank { "Anki Import" },
                    pageIndex = 0,
                    cropRect = null,
                    pngBytes = media.bytes,
                    caption = item.promptFront.take(80).ifBlank { imgName },
                    ocrText = null,
                    createdAt = now,
                )
                if (saved is AppResult.Ok) {
                    savedExcerptIdByFileName[imgName] = saved.value.id.value
                }
            }
        }

        db.withTransaction {
            val deck = db.learningDeckDao().byId(targetDeckId)?.let(LearningEntityMappers::toDomain) ?: defaultDeck
            val presetId = deck.schedulerPresetId.ifBlank { defaultPreset.id }

            for (item in notes) {
                val stableNoteId = if (item.externalGuid.startsWith("note-")) {
                    item.externalGuid
                } else {
                    "note-anki-${item.externalGuid}"
                }
                if (db.learningNoteDao().byId(stableNoteId) != null) {
                    skippedDuplicates++
                    continue
                }

                val surface = when (item.noteKind) {
                    LearningNoteKind.PASSAGE_CLOZE -> ClozeEngine.stripMultiClozeMarkup(item.promptFront).take(120)
                    else -> item.promptFront.take(120)
                }.ifBlank { "Imported card" }
                val resolvedExcerptId = item.imageFileName?.let { savedExcerptIdByFileName[it] }
                val note = LearningNote(
                    id = stableNoteId,
                    lemma = surface.take(100),
                    normalizedLemma = surface.take(100).lowercase(Locale.ROOT),
                    surfaceForm = surface,
                    sourceLanguage = "en",
                    targetLanguage = "en",
                    contextualMeaning = item.answerBack.ifBlank { surface },
                    sourceSentence = item.sourceSentence.ifBlank { item.promptFront },
                    tags = item.tags,
                    extractionMethod = NoteExtractionSource.MANUAL,
                    createdAt = now,
                    updatedAt = now,
                    noteKind = item.noteKind,
                    promptFront = item.promptFront,
                    answerBack = item.answerBack,
                    formulaLatex = item.formulaLatex,
                    imageExcerptId = resolvedExcerptId,
                    occlusionMasks = item.occlusionMasks,
                )

                db.learningNoteDao().upsert(LearningEntityMappers.toEntity(note))
                syncUnifiedNoteTags(db.tagDao(), db.learningNoteTagDao(), note.id, note.tags, now)
                importedNotes++

                val requestedTypes: Set<CardType>? = when (item.noteKind) {
                    LearningNoteKind.IMAGE_OCCLUSION -> setOf(
                        if (item.hideAllOcclusion) CardType.IMAGE_OCCLUSION_ALL else CardType.IMAGE_OCCLUSION_ONE,
                    )
                    LearningNoteKind.PASSAGE_CLOZE -> setOf(CardType.MULTI_CLOZE_PASSAGE)
                    LearningNoteKind.FORMULA -> setOf(CardType.FORMULA_RECALL)
                    LearningNoteKind.CONCEPT_QA -> setOf(CardType.CONCEPT_QA)
                    LearningNoteKind.VOCABULARY -> if (item.reversedAlso) {
                        setOf(CardType.WORD_RECOGNITION, CardType.REVERSE_TRANSLATION)
                    } else {
                        setOf(CardType.WORD_RECOGNITION)
                    }
                }

                val report = cardGenerator.generateCards(
                    note = note,
                    deckId = deck.id,
                    enabledTemplates = activeTemplates,
                    requestedTypes = requestedTypes,
                    existingCardTypes = emptySet(),
                    nowMillis = now,
                )
                val cardsToSave = if (report.cards.isNotEmpty()) {
                    report.cards
                } else {
                    listOf(
                        StudyCard(
                            id = "card-anki-${UUID.randomUUID()}",
                            learningNoteId = note.id,
                            cardType = CardType.CONCEPT_QA,
                            templateId = BuiltInCardTemplates.ID_CONCEPT_QA,
                            deckId = deck.id,
                            siblingGroupId = note.id,
                            createdAt = now,
                            updatedAt = now,
                        ),
                    )
                }

                for (card in cardsToSave) {
                    db.studyCardDao().upsert(LearningEntityMappers.toEntity(card))
                    val state = SchedulerMemoryState(
                        learningState = LearningState.NEW,
                        dueAtMillis = now,
                        schedulerPresetId = presetId,
                        updatedAtMillis = now,
                    )
                    db.cardSchedulingStateDao().upsert(LearningEntityMappers.toEntity(card.id, state))
                    importedCards++
                }
            }
        }

        return AppResult.ok(
            DeckImportResult(
                importedNotes = importedNotes,
                importedCards = importedCards,
                skippedDuplicates = skippedDuplicates,
                warnings = warnings,
            ),
        )
    }
}
