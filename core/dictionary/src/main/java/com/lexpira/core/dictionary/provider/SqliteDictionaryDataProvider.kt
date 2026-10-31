package com.lexpira.core.dictionary.provider

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.dictionary.domain.AcademicDomain
import com.lexpira.core.dictionary.domain.DictionaryDataProvider
import com.lexpira.core.dictionary.domain.DictionaryPack
import com.lexpira.core.dictionary.domain.EntryId
import com.lexpira.core.dictionary.domain.InflectedForm
import com.lexpira.core.dictionary.domain.LexicalEntry
import com.lexpira.core.dictionary.domain.LexicalProvenance
import com.lexpira.core.dictionary.domain.LexicalSense
import com.lexpira.core.dictionary.domain.PartOfSpeech
import com.lexpira.core.dictionary.domain.Pronunciation
import com.lexpira.core.dictionary.domain.RelationKind
import com.lexpira.core.dictionary.domain.SenseExample
import com.lexpira.core.dictionary.domain.SenseId
import com.lexpira.core.dictionary.domain.SenseRelation
import com.lexpira.core.dictionary.domain.TranslatedGloss
import com.lexpira.core.dictionary.pack.PackSchema
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File

/**
 * [DictionaryDataProvider] over one installed pack database, opened READ-ONLY with
 * `android.database.sqlite.SQLiteDatabase` (no Room). The frozen pack schema is
 * documented on [PackSchema]; a database that does not implement it is rejected at
 * [open] with a typed error instead of failing later during a query.
 *
 * Threading: one shared READ-ONLY connection guarded by a per-provider monitor; every
 * query materializes its rows inside the lock, so no cursor ever crosses threads and
 * concurrent lookups serialize per pack instead of racing the connection.
 *
 * Robustness contract: row mapping NEVER throws — malformed `usage_labels` JSON becomes
 * an empty label list, unparseable `sense_translations.provenance` JSON falls back to the
 * pack-level [LexicalProvenance.Dataset], unknown `pos`/`domain`/`kind` values become
 * null (or are skipped for relations), and queries on a closed provider return empty.
 */
class SqliteDictionaryDataProvider private constructor(
    override val pack: DictionaryPack,
    private val db: SQLiteDatabase,
    private val hasFts: Boolean,
    private val ftsHasEntryIdColumn: Boolean,
) : DictionaryDataProvider {

    private val lock = Any()

    /** Pack-level provenance from `meta`; used for every row without its own provenance. */
    private val packProvenance = LexicalProvenance.Dataset(
        sourceId = pack.sourceId,
        sourceVersion = pack.version,
        licenseId = pack.licenseId,
        attribution = pack.attribution,
    )

    override fun entriesFor(normalizedLemma: String): List<LexicalEntry> = synchronized(lock) {
        if (!db.isOpen || normalizedLemma.isBlank()) return emptyList()
        runCatching {
            val ids = linkedSetOf<String>()
            collectIds(ids, "SELECT entry_id FROM entries WHERE normalized_lemma = ?", normalizedLemma)
            // Inflected forms resolve to their headword; the matched entry arrives with
            // its full forms list so callers can show why the match happened.
            collectIds(ids, "SELECT entry_id FROM forms WHERE normalized_form = ?", normalizedLemma)
            ids.mapNotNull { loadEntry(it) }
        }.getOrElse { emptyList() }
    }

    override fun search(query: String, limit: Int): List<LexicalEntry> = synchronized(lock) {
        if (!db.isOpen || limit <= 0) return emptyList()
        val tokens = ftsTokens(query)
        if (tokens.isEmpty()) return emptyList()
        runCatching {
            val viaFts = if (hasFts) searchFts(tokens, limit) else emptyList()
            if (hasFts) viaFts else searchLike(tokens, limit)
        }.getOrElse { emptyList() }
    }

    override fun sensesFor(entryId: EntryId): List<LexicalSense> = synchronized(lock) {
        if (!db.isOpen) return emptyList()
        runCatching { loadSenses(entryId) }.getOrElse { emptyList() }
    }

    override fun relationsFor(senseId: SenseId, kind: RelationKind): List<SenseRelation> = synchronized(lock) {
        if (!db.isOpen) return emptyList()
        runCatching {
            queryRows(
                "SELECT * FROM sense_relations WHERE sense_id = ? ORDER BY rowid",
                arrayOf(senseId.value),
            ) { c -> mapRelation(c) }
                .filter { it.relationKind == kind }
        }.getOrElse { emptyList() }
    }

    override fun close() {
        synchronized(lock) {
            runCatching { if (db.isOpen) db.close() }
        }
    }

    // ---- row loading -------------------------------------------------------

    private fun collectIds(into: MutableSet<String>, sql: String, arg: String) {
        db.rawQuery(sql, arrayOf(arg)).use { c ->
            while (c.moveToNext()) {
                c.getString(0)?.let { into += it }
            }
        }
    }

    private fun loadEntry(entryId: String): LexicalEntry? {
        var entry: LexicalEntry? = null
        db.rawQuery("SELECT * FROM entries WHERE entry_id = ?", arrayOf(entryId)).use { c ->
            if (c.moveToFirst()) {
                entry = LexicalEntry(
                    id = EntryId(c.str("entry_id")),
                    language = c.str("language"),
                    lemma = c.str("lemma"),
                    normalizedLemma = c.str("normalized_lemma"),
                    displayForm = c.str("display_form").ifBlank { c.str("lemma") },
                    pronunciation = c.strOrNull("pronunciation_ipa")
                        ?.takeIf { it.isNotBlank() }
                        ?.let { Pronunciation(ipa = it, hasSourcedAudio = false) },
                    etymology = c.strOrNull("etymology")?.takeIf { it.isNotBlank() },
                    forms = loadForms(entryId),
                    senses = loadSenses(EntryId(entryId)),
                    provenance = packProvenance,
                )
            }
        }
        return entry
    }

    private fun loadForms(entryId: String): List<InflectedForm> =
        queryRows(
            "SELECT * FROM forms WHERE entry_id = ? ORDER BY rowid",
            arrayOf(entryId),
        ) { c ->
            InflectedForm(
                form = c.str("form"),
                normalizedForm = c.str("normalized_form"),
                partOfSpeech = parsePos(c.strOrNull("pos")),
                tag = c.strOrNull("tag")?.takeIf { it.isNotBlank() },
            )
        }

    private fun loadSenses(entryId: EntryId): List<LexicalSense> =
        queryRows(
            "SELECT * FROM senses WHERE entry_id = ? ORDER BY rowid",
            arrayOf(entryId.value),
        ) { c -> mapSense(c, entryId) }

    private fun mapSense(c: Cursor, entryId: EntryId): LexicalSense {
        val senseId = SenseId(c.str("sense_id"))
        val relations = queryRows(
            "SELECT * FROM sense_relations WHERE sense_id = ? ORDER BY rowid",
            arrayOf(senseId.value),
        ) { rc -> mapRelation(rc) }
        return LexicalSense(
            id = senseId,
            lexicalEntryId = entryId,
            partOfSpeech = parsePos(c.strOrNull("pos")),
            gloss = c.str("gloss"),
            translatedGlosses = queryRows(
                "SELECT * FROM sense_translations WHERE sense_id = ? ORDER BY rowid",
                arrayOf(senseId.value),
            ) { tc ->
                TranslatedGloss(
                    targetLanguage = tc.str("target_language"),
                    text = tc.str("text"),
                    // Row provenance is pack-level unless the row sets its own (JSON).
                    provenance = parseProvenance(tc.strOrNull("provenance")) ?: packProvenance,
                )
            },
            domain = parseDomain(c.strOrNull("domain")),
            usageLabels = parseUsageLabels(c.strOrNull("usage_labels")),
            // Hypernyms/hyponyms/related terms are NOT synonyms; they stay reachable
            // through DictionaryDataProvider.relationsFor().
            synonyms = relations.filter { it.relationKind == RelationKind.SYNONYM },
            antonyms = relations.filter { it.relationKind == RelationKind.ANTONYM },
            examples = queryRows(
                "SELECT * FROM examples WHERE sense_id = ? ORDER BY rowid",
                arrayOf(senseId.value),
            ) { ec ->
                SenseExample(
                    text = ec.str("text"),
                    translation = ec.strOrNull("translation")?.takeIf { it.isNotBlank() },
                    provenance = packProvenance,
                )
            },
            provenance = packProvenance,
            sourceSenseId = c.strOrNull("source_sense_id")?.takeIf { it.isNotBlank() },
        )
    }

    private fun mapRelation(c: Cursor): SenseRelation {
        val kind = parseRelationKind(c.strOrNull("kind")) ?: RelationKind.RELATED_TERM
        return SenseRelation(
            text = c.str("text"),
            targetSenseId = c.strOrNull("target_sense_id")
                ?.takeIf { it.isNotBlank() }
                ?.let { SenseId(it) },
            relationKind = kind,
            usageNote = c.strOrNull("usage_note")?.takeIf { it.isNotBlank() },
            provenance = packProvenance,
        )
    }

    // ---- search ------------------------------------------------------------

    private fun searchFts(tokens: List<String>, limit: Int): List<LexicalEntry> {
        val matchExpr = sanitizeFtsQuery(tokens)
        val sql = if (ftsHasEntryIdColumn) {
            "SELECT e.* FROM entries e WHERE e.entry_id IN " +
                "(SELECT entry_id FROM entries_fts WHERE entries_fts MATCH ?) ORDER BY e.rowid LIMIT ?"
        } else {
            "SELECT e.* FROM entries e WHERE e.rowid IN " +
                "(SELECT rowid FROM entries_fts WHERE entries_fts MATCH ?) ORDER BY e.rowid LIMIT ?"
        }
        return try {
            loadEntriesFor(sql, arrayOf(matchExpr, limit.toString()))
        } catch (e: SQLiteException) {
            // A MATCH expression the FTS module rejects must never break search.
            searchLike(tokens, limit)
        }
    }

    private fun searchLike(tokens: List<String>, limit: Int): List<LexicalEntry> {
        val clauses = mutableListOf<String>()
        val args = mutableListOf<String>()
        for (token in tokens) {
            val pattern = "%${escapeLike(token)}%"
            clauses += "(e.normalized_lemma LIKE ? ESCAPE '\\' OR e.lemma LIKE ? ESCAPE '\\' " +
                "OR e.display_form LIKE ? ESCAPE '\\' " +
                "OR e.entry_id IN (SELECT entry_id FROM senses WHERE gloss LIKE ? ESCAPE '\\'))"
            repeat(4) { args += pattern }
        }
        args += limit.toString()
        val sql = "SELECT e.* FROM entries e WHERE ${clauses.joinToString(" OR ")} ORDER BY e.rowid LIMIT ?"
        return loadEntriesFor(sql, args.toTypedArray())
    }

    private fun loadEntriesFor(sql: String, args: Array<String>): List<LexicalEntry> {
        val ids = mutableListOf<String>()
        db.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) ids += c.str("entry_id")
        }
        return ids.mapNotNull { loadEntry(it) }
    }

    // ---- tolerant parsing --------------------------------------------------

    /** `usage_labels` is a JSON string array; anything malformed degrades to empty. */
    private fun parseUsageLabels(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            json.decodeFromString(ListSerializer(String.serializer()), raw)
                .filter { it.isNotBlank() }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * `sense_translations.provenance` is polymorphic [LexicalProvenance] JSON. Accepts
     * the canonical encoding plus pack builders that use short type names; anything
     * unparseable falls back to pack-level provenance instead of crashing.
     */
    private fun parseProvenance(raw: String?): LexicalProvenance? {
        if (raw.isNullOrBlank()) return null
        return try {
            json.decodeFromString(LexicalProvenance.serializer(), raw)
        } catch (e: Exception) {
            parseProvenanceLenient(raw)
        }
    }

    private fun parseProvenanceLenient(raw: String): LexicalProvenance? = try {
        val element = json.parseToJsonElement(raw)
        val obj = element as? JsonObject ?: return null
        val type = (obj["type"] as? JsonPrimitive)?.content?.substringAfterLast('.') ?: return null
        when (type) {
            "Dataset" -> json.decodeFromJsonElement(LexicalProvenance.Dataset.serializer(), obj)
            "AiGenerated" -> json.decodeFromJsonElement(LexicalProvenance.AiGenerated.serializer(), obj)
            "UserAuthored" -> json.decodeFromJsonElement(LexicalProvenance.UserAuthored.serializer(), obj)
            "MachineTranslated" -> json.decodeFromJsonElement(LexicalProvenance.MachineTranslated.serializer(), obj)
            else -> null
        }
    } catch (e: Exception) {
        null
    }

    private fun parsePos(raw: String?): PartOfSpeech? =
        PartOfSpeech.entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) }

    private fun parseDomain(raw: String?): AcademicDomain? =
        AcademicDomain.entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) }

    private fun parseRelationKind(raw: String?): RelationKind? =
        RelationKind.entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) }

    // ---- cursor helpers ----------------------------------------------------

    private inline fun <T> queryRows(sql: String, args: Array<String>?, map: (Cursor) -> T): List<T> {
        val out = mutableListOf<T>()
        db.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) out += map(c)
        }
        return out
    }

    private fun Cursor.str(column: String): String =
        getString(getColumnIndexOrThrow(column)) ?: ""

    private fun Cursor.strOrNull(column: String): String? =
        getString(getColumnIndexOrThrow(column))

    companion object {
        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        /**
         * Opens [dbFile] READ-ONLY and validates the frozen pack schema. Returns a typed
         * error — [AppError.NotFound] for a missing file, [AppError.DocumentCorrupted]
         * for a structurally invalid pack — instead of an unusable provider.
         */
        fun open(pack: DictionaryPack, dbFile: File): AppResult<SqliteDictionaryDataProvider> {
            if (!dbFile.isFile) {
                return AppResult.err(AppError.NotFound("Pack database not found: ${dbFile.name}"))
            }
            val db = try {
                SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
            } catch (e: Exception) {
                return AppResult.err(
                    AppError.DocumentCorrupted("Pack database is not readable SQLite: ${e.message}"),
                )
            }
            try {
                PackSchema.validateTables(db).errorOrNull()?.let { error ->
                    runCatching { db.close() }
                    return AppResult.err(error)
                }
                return AppResult.ok(
                    SqliteDictionaryDataProvider(
                        pack = pack,
                        db = db,
                        hasFts = PackSchema.hasFtsTable(db),
                        ftsHasEntryIdColumn = PackSchema.ftsHasEntryIdColumn(db),
                    ),
                )
            } catch (e: Exception) {
                runCatching { db.close() }
                return AppResult.err(
                    AppError.DocumentCorrupted("Pack database is not readable SQLite: ${e.message}"),
                )
            }
        }

        /** All user tokens stripped to FTS-safe characters (letters, digits, hyphen). */
        fun ftsTokens(query: String): List<String> =
            query.split(Regex("\\s+"))
                .map { token -> token.filter { ch -> ch.isLetterOrDigit() || ch == '-' } }
                .filter { it.isNotBlank() && it.any { ch -> ch.isLetterOrDigit() } }
                .take(MAX_SEARCH_TOKENS)

        /**
         * Builds a safe FTS4 MATCH expression: every token becomes a quoted phrase with
         * an inner prefix wildcard (`"term*"` — FTS4 ignores a wildcard outside the
         * quotes), so quotes/operators from user input are inert data while prefix
         * search keeps working.
         */
        fun sanitizeFtsQuery(query: String): String = sanitizeFtsQuery(ftsTokens(query))

        private fun sanitizeFtsQuery(tokens: List<String>): String =
            tokens.joinToString(" ") { "\"$it*\"" }

        /** Escapes LIKE metacharacters; callers bind the result as a `?` argument. */
        fun escapeLike(raw: String): String =
            raw.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

        private const val MAX_SEARCH_TOKENS = 8
    }
}

/**
 * Creates [DictionaryDataProvider] instances for installed packs. Injectable so the
 * repository layer can be tested without SQLite, while production uses
 * [SqliteDictionaryDataProviderFactory].
 */
fun interface DictionaryDataProviderFactory {
    fun open(pack: DictionaryPack): AppResult<DictionaryDataProvider>
}

/**
 * Production factory: opens `<packsDir>/<packId>.db` through
 * [SqliteDictionaryDataProvider.open]. The manager is the single writer of that layout.
 */
class SqliteDictionaryDataProviderFactory(
    private val packsDir: File,
) : DictionaryDataProviderFactory {
    override fun open(pack: DictionaryPack): AppResult<DictionaryDataProvider> =
        SqliteDictionaryDataProvider.open(pack, File(packsDir, "${pack.id.value}.db"))
}