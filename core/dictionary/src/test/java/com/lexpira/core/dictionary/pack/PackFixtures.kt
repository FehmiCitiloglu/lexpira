package com.lexpira.core.dictionary.pack

import android.database.sqlite.SQLiteDatabase
import com.lexpira.core.common.DispatcherProvider
import com.lexpira.core.dictionary.domain.LexicalProvenance
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.serialization.json.Json
import java.io.File

/**
 * SYNTHETIC TEST FIXTURES ONLY.
 *
 * Everything here builds tiny hand-written pack databases for tests. The rows are
 * invented for testing (they are NOT real dictionary data) and carry the attribution
 * "SYNTHETIC TEST FIXTURE" so no fixture content can ever be mistaken for sourced
 * lexical data. Tests create real SQLite files with the FROZEN pack schema from
 * [PackSchema] and then exercise the production reader/validator against them.
 */
object PackFixtures {

    const val SYNTHETIC_ATTRIBUTION = "SYNTHETIC TEST FIXTURE - not real dictionary data"

    /** How the optional `entries_fts` table should be created for a fixture. */
    enum class FtsMode {
        /** Real `CREATE VIRTUAL TABLE ... USING fts4` (may be unavailable on some SQLite builds). */
        VIRTUAL,

        /** No full-text table at all (forces the LIKE search path). */
        NONE,

        /** A plain (non-virtual) table named `entries_fts` (reader must treat it as absent). */
        PLAIN_TABLE,
    }

    private val fixtureJson = Json { ignoreUnknownKeys = true }

    /** The frozen `meta` table contents for a synthetic en→tr pack. */
    fun defaultMeta(overrides: Map<String, String> = emptyMap()): Map<String, String> = linkedMapOf(
        PackSchema.META_FORMAT_VERSION to "1",
        PackSchema.META_SOURCE_ID to "synthetic-source",
        PackSchema.META_SOURCE_VERSION to "1.0",
        PackSchema.META_LICENSE_ID to "CC0-1.0",
        PackSchema.META_ATTRIBUTION to SYNTHETIC_ATTRIBUTION,
        PackSchema.META_SOURCE_LANGUAGE to "en",
        PackSchema.META_TARGET_LANGUAGE to "tr",
        PackSchema.META_BUILT_AT to "1700000000",
    ) + overrides

    /** Creates the frozen schema in [file]; the caller inserts rows and closes the db. */
    fun createSchema(
        file: File,
        meta: Map<String, String> = defaultMeta(),
        fts: FtsMode = FtsMode.VIRTUAL,
        omitTables: Set<String> = emptySet(),
    ): SQLiteDatabase {
        file.parentFile?.mkdirs()
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        if (PackSchema.TABLE_META !in omitTables) {
            db.execSQL("CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT)")
            meta.forEach { (key, value) ->
                db.execSQL("INSERT INTO meta(key, value) VALUES (?, ?)", arrayOf(key, value))
            }
        }
        if (PackSchema.TABLE_ENTRIES !in omitTables) {
            db.execSQL(
                "CREATE TABLE entries(entry_id TEXT PRIMARY KEY, language TEXT, lemma TEXT, " +
                    "normalized_lemma TEXT, display_form TEXT, pronunciation_ipa TEXT, etymology TEXT, pos TEXT)",
            )
            db.execSQL("CREATE INDEX idx_entries_norm ON entries(normalized_lemma)")
        }
        if (PackSchema.TABLE_FORMS !in omitTables) {
            db.execSQL(
                "CREATE TABLE forms(form_id INTEGER PRIMARY KEY AUTOINCREMENT, entry_id TEXT, form TEXT, " +
                    "normalized_form TEXT, pos TEXT, tag TEXT)",
            )
            db.execSQL("CREATE INDEX idx_forms_norm ON forms(normalized_form)")
        }
        if (PackSchema.TABLE_SENSES !in omitTables) {
            db.execSQL(
                "CREATE TABLE senses(sense_id TEXT PRIMARY KEY, entry_id TEXT, pos TEXT, gloss TEXT, " +
                    "domain TEXT, usage_labels TEXT, source_sense_id TEXT)",
            )
            db.execSQL("CREATE INDEX idx_senses_entry ON senses(entry_id)")
        }
        if (PackSchema.TABLE_SENSE_TRANSLATIONS !in omitTables) {
            db.execSQL(
                "CREATE TABLE sense_translations(id INTEGER PRIMARY KEY AUTOINCREMENT, sense_id TEXT, " +
                    "target_language TEXT, text TEXT, provenance TEXT)",
            )
            db.execSQL("CREATE INDEX idx_translations_sense ON sense_translations(sense_id)")
        }
        if (PackSchema.TABLE_SENSE_RELATIONS !in omitTables) {
            db.execSQL(
                "CREATE TABLE sense_relations(id INTEGER PRIMARY KEY AUTOINCREMENT, sense_id TEXT, kind TEXT, " +
                    "text TEXT, target_sense_id TEXT, usage_note TEXT)",
            )
            db.execSQL("CREATE INDEX idx_relations_sense_kind ON sense_relations(sense_id, kind)")
        }
        if (PackSchema.TABLE_EXAMPLES !in omitTables) {
            db.execSQL(
                "CREATE TABLE examples(id INTEGER PRIMARY KEY AUTOINCREMENT, sense_id TEXT, text TEXT, " +
                    "translation TEXT)",
            )
            db.execSQL("CREATE INDEX idx_examples_sense ON examples(sense_id)")
        }
        if (PackSchema.TABLE_ENTRIES !in omitTables) {
            when (fts) {
                FtsMode.VIRTUAL -> try {
                    db.execSQL(
                        "CREATE VIRTUAL TABLE entries_fts USING fts4(lemma, display_form, glosses)",
                    )
                } catch (e: Exception) {
                    // Some SQLite builds lack fts4; the FTS tests guard with isFtsVirtual().
                }
                FtsMode.PLAIN_TABLE ->
                    db.execSQL("CREATE TABLE entries_fts(lemma TEXT, display_form TEXT, glosses TEXT, entry_id TEXT)")
                FtsMode.NONE -> Unit
            }
        }
        return db
    }

    /** True when the fixture's `entries_fts` is a real FTS virtual table. */
    fun isFtsVirtual(db: SQLiteDatabase): Boolean = PackSchema.hasFtsTable(db)

    fun insertEntry(
        db: SQLiteDatabase,
        entryId: String,
        lemma: String,
        normalizedLemma: String = lemma,
        displayForm: String = lemma,
        language: String = "en",
        ipa: String? = null,
        etymology: String? = null,
        pos: String? = null,
    ) {
        db.execSQL(
            "INSERT INTO entries(entry_id, language, lemma, normalized_lemma, display_form, " +
                "pronunciation_ipa, etymology, pos) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
            arrayOf(entryId, language, lemma, normalizedLemma, displayForm, ipa, etymology, pos),
        )
    }

    fun insertForm(
        db: SQLiteDatabase,
        entryId: String,
        form: String,
        normalizedForm: String = form,
        pos: String? = null,
        tag: String? = null,
    ) {
        db.execSQL(
            "INSERT INTO forms(entry_id, form, normalized_form, pos, tag) VALUES (?, ?, ?, ?, ?)",
            arrayOf(entryId, form, normalizedForm, pos, tag),
        )
    }

    fun insertSense(
        db: SQLiteDatabase,
        senseId: String,
        entryId: String,
        gloss: String,
        pos: String? = null,
        domain: String? = null,
        usageLabels: String = "[]",
        sourceSenseId: String? = null,
    ) {
        db.execSQL(
            "INSERT INTO senses(sense_id, entry_id, pos, gloss, domain, usage_labels, source_sense_id) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?)",
            arrayOf(senseId, entryId, pos, gloss, domain, usageLabels, sourceSenseId),
        )
    }

    fun insertTranslation(
        db: SQLiteDatabase,
        senseId: String,
        targetLanguage: String,
        text: String,
        provenance: String? = null,
    ) {
        db.execSQL(
            "INSERT INTO sense_translations(sense_id, target_language, text, provenance) VALUES (?, ?, ?, ?)",
            arrayOf(senseId, targetLanguage, text, provenance),
        )
    }

    fun insertRelation(
        db: SQLiteDatabase,
        senseId: String,
        kind: String,
        text: String,
        targetSenseId: String? = null,
        usageNote: String? = null,
    ) {
        db.execSQL(
            "INSERT INTO sense_relations(sense_id, kind, text, target_sense_id, usage_note) VALUES (?, ?, ?, ?, ?)",
            arrayOf(senseId, kind, text, targetSenseId, usageNote),
        )
    }

    fun insertExample(db: SQLiteDatabase, senseId: String, text: String, translation: String? = null) {
        db.execSQL(
            "INSERT INTO examples(sense_id, text, translation) VALUES (?, ?, ?)",
            arrayOf(senseId, text, translation),
        )
    }

    /**
     * Adds an `entries_fts` row aligned with the `entries` rowid of [entryId]
     * (the rowid-alignment convention documented on [PackSchema]).
     */
    fun insertFtsRow(db: SQLiteDatabase, entryId: String, lemma: String, displayForm: String, glosses: String) {
        db.execSQL(
            "INSERT INTO entries_fts(rowid, lemma, display_form, glosses) " +
                "SELECT rowid, ?, ?, ? FROM entries WHERE entry_id = ?",
            arrayOf(lemma, displayForm, glosses, entryId),
        )
    }

    /** Encodes real [LexicalProvenance] JSON the way a pack builder would. */
    fun encodeProvenance(provenance: LexicalProvenance): String =
        fixtureJson.encodeToString(LexicalProvenance.serializer(), provenance)

    /** The canonical synthetic Dataset provenance used by fixture rows. */
    fun syntheticDataset(sourceId: String = "synthetic-source") = LexicalProvenance.Dataset(
        sourceId = sourceId,
        sourceVersion = "1.0",
        licenseId = "CC0-1.0",
        attribution = SYNTHETIC_ATTRIBUTION,
    )

    /**
     * Writes a complete synthetic pack: `<directory>/<packId>.db` with the frozen schema
     * plus hand-written rows via [insert], and (unless [withManifest] is false) a
     * checksum-correct `<packId>.json` manifest, customizable via [manifestOverride].
     */
    fun writePack(
        directory: File,
        packId: String,
        meta: Map<String, String> = defaultMeta(),
        fts: FtsMode = FtsMode.VIRTUAL,
        omitTables: Set<String> = emptySet(),
        withManifest: Boolean = true,
        manifestOverride: (PackManifest) -> PackManifest = { it },
        insert: (SQLiteDatabase) -> Unit = {},
    ): File {
        val dbFile = File(directory, "$packId.db")
        val db = createSchema(dbFile, meta, fts, omitTables)
        insert(db)
        db.close()
        if (withManifest) {
            val manifest = manifestOverride(defaultManifest(dbFile, packId, meta))
            File(directory, "$packId.json").writeText(PackValidator.encodeManifest(manifest))
        }
        return dbFile
    }

    /** A checksum-correct manifest for [dbFile] derived from its [meta] values. */
    fun defaultManifest(dbFile: File, packId: String, meta: Map<String, String> = defaultMeta()): PackManifest =
        PackManifest(
            packId = packId,
            displayName = "Synthetic pack $packId",
            formatVersion = meta[PackSchema.META_FORMAT_VERSION]?.trim()?.toIntOrNull() ?: 1,
            sourceId = meta[PackSchema.META_SOURCE_ID].orEmpty(),
            sourceVersion = meta[PackSchema.META_SOURCE_VERSION].orEmpty(),
            licenseId = meta[PackSchema.META_LICENSE_ID].orEmpty(),
            attribution = meta[PackSchema.META_ATTRIBUTION].orEmpty(),
            sourceLanguage = meta[PackSchema.META_SOURCE_LANGUAGE].orEmpty(),
            targetLanguage = meta[PackSchema.META_TARGET_LANGUAGE]?.trim()?.ifEmpty { null },
            builtAt = meta[PackSchema.META_BUILT_AT]?.trim()?.toLongOrNull(),
            checksumSha256 = PackValidator.sha256Hex(dbFile),
            sizeBytes = dbFile.length(),
        )

    /**
     * Inserts the standard SYNTHETIC rows used by most tests:
     *  - entry `e-run` ("run", /rʌn/, VERB) with forms `ran`/`runs`, two senses,
     *    one tr translation with Dataset provenance, SYNONYM/ANTONYM/HYPERNYM
     *    relations and one translated example;
     *  - entry `e-bank` ("bank", NOUN) with two senses (economics / river) and one
     *    untranslated example.
     */
    fun insertStandardRows(db: SQLiteDatabase) {
        insertEntry(
            db, entryId = "e-run", lemma = "run", normalizedLemma = "run", displayForm = "run",
            ipa = "/rʌn/", etymology = "synthetic fixture entry", pos = "VERB",
        )
        insertEntry(
            db, entryId = "e-bank", lemma = "bank", normalizedLemma = "bank", displayForm = "bank",
            pos = "NOUN",
        )
        insertForm(db, "e-run", form = "ran", normalizedForm = "ran", pos = "VERB", tag = "past tense")
        insertForm(db, "e-run", form = "runs", normalizedForm = "runs", pos = "VERB", tag = "3rd person singular")
        insertSense(
            db, senseId = "s-run-1", entryId = "e-run", pos = "VERB",
            gloss = "to move quickly on foot", domain = "GENERAL_ACADEMIC",
            usageLabels = """["informal","synthetic"]""", sourceSenseId = "syn:run:1",
        )
        insertSense(
            db, senseId = "s-run-2", entryId = "e-run", pos = "NOUN",
            gloss = "a continuous period of running", sourceSenseId = "syn:run:2",
        )
        insertSense(
            db, senseId = "s-bank-1", entryId = "e-bank", pos = "NOUN",
            gloss = "a financial institution that holds money", domain = "ECONOMICS",
            sourceSenseId = "syn:bank:1",
        )
        insertSense(
            db, senseId = "s-bank-2", entryId = "e-bank", pos = "NOUN",
            gloss = "the land alongside a river or lake", usageLabels = """["literary"]""",
            sourceSenseId = "syn:bank:2",
        )
        insertTranslation(
            db, senseId = "s-run-1", targetLanguage = "tr", text = "koşmak",
            provenance = encodeProvenance(syntheticDataset(sourceId = "translation-source")),
        )
        insertTranslation(db, senseId = "s-bank-1", targetLanguage = "tr", text = "banka")
        insertRelation(db, "s-run-1", kind = "SYNONYM", text = "sprint", targetSenseId = "syn:sprint:1", usageNote = "faster than running")
        insertRelation(db, "s-run-1", kind = "ANTONYM", text = "walk")
        insertRelation(db, "s-run-1", kind = "HYPERNYM", text = "move", targetSenseId = "syn:move:1")
        insertExample(db, "s-run-1", text = "I run every morning.", translation = "Her sabah koşarım.")
        insertExample(db, "s-bank-2", text = "We camped on the bank.")
    }

    /**
     * Inserts the standard FTS mirror rows for [insertStandardRows]. Skipped silently
     * when the fixture could not create a real FTS table (the LIKE tests cover search).
     */
    fun insertStandardFtsRows(db: SQLiteDatabase) {
        if (!isFtsVirtual(db)) return
        insertFtsRow(db, "e-run", lemma = "run", displayForm = "run", glosses = "to move quickly on foot")
        insertFtsRow(
            db, "e-bank", lemma = "bank", displayForm = "bank",
            glosses = "a financial institution that holds money; the land alongside a river or lake",
        )
    }
}

/** Dispatcher provider that runs everything eagerly so lifecycle tests stay deterministic. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ImmediateDispatcherProvider : DispatcherProvider {
    override val main: CoroutineDispatcher = UnconfinedTestDispatcher()
    override val io: CoroutineDispatcher = UnconfinedTestDispatcher()
    override val default: CoroutineDispatcher = UnconfinedTestDispatcher()
}