package com.lexpira.core.dictionary.pack

import android.database.sqlite.SQLiteDatabase
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult

/**
 * The FROZEN on-disk schema of a dictionary pack database (`dict_pack.db`, spec §7).
 *
 * A pack file MUST contain these tables:
 *  - `meta(key TEXT PRIMARY KEY, value TEXT)` with the [REQUIRED_META_KEYS]
 *  - `entries(entry_id TEXT PK, language TEXT, lemma TEXT, normalized_lemma TEXT,
 *    display_form TEXT, pronunciation_ipa TEXT, etymology TEXT, pos TEXT)` + index on `normalized_lemma`
 *  - `forms(form_id INTEGER PK AUTOINCREMENT, entry_id TEXT, form TEXT, normalized_form TEXT,
 *    pos TEXT, tag TEXT)` + index on `normalized_form`
 *  - `senses(sense_id TEXT PK, entry_id TEXT, pos TEXT, gloss TEXT, domain TEXT,
 *    usage_labels TEXT /*JSON array*/, source_sense_id TEXT)` + index on `entry_id`
 *  - `sense_translations(id INTEGER PK AUTOINCREMENT, sense_id TEXT, target_language TEXT,
 *    text TEXT, provenance TEXT /*JSON*/)` + index on `sense_id`
 *  - `sense_relations(id INTEGER PK AUTOINCREMENT, sense_id TEXT, kind TEXT, text TEXT,
 *    target_sense_id TEXT, usage_note TEXT)` + index on `(sense_id, kind)`
 *  - `examples(id INTEGER PK AUTOINCREMENT, sense_id TEXT, text TEXT, translation TEXT)`
 *    + index on `sense_id`
 *  - `entries_fts(lemma, display_form, glosses) USING FTS4` — OPTIONAL full-text index.
 *
 * Index declarations are the pack builder's responsibility; the reader validates the
 * required tables and meta keys and reports a typed error otherwise. Row provenance is
 * pack-level (the `meta` table) unless `sense_translations.provenance` is set.
 *
 * Readers use this object both when a pack is installed ([PackValidator]) and when it is
 * opened for reading ([com.lexpira.core.dictionary.provider.SqliteDictionaryDataProvider]),
 * so a structurally invalid pack is rejected at every entry point with the same taxonomy.
 */
object PackSchema {

    const val TABLE_META = "meta"
    const val TABLE_ENTRIES = "entries"
    const val TABLE_FORMS = "forms"
    const val TABLE_SENSES = "senses"
    const val TABLE_SENSE_TRANSLATIONS = "sense_translations"
    const val TABLE_SENSE_RELATIONS = "sense_relations"
    const val TABLE_EXAMPLES = "examples"
    const val TABLE_ENTRIES_FTS = "entries_fts"

    /** Tables every pack must define. [TABLE_ENTRIES_FTS] is optional. */
    val REQUIRED_TABLES: List<String> = listOf(
        TABLE_META,
        TABLE_ENTRIES,
        TABLE_FORMS,
        TABLE_SENSES,
        TABLE_SENSE_TRANSLATIONS,
        TABLE_SENSE_RELATIONS,
        TABLE_EXAMPLES,
    )

    const val META_FORMAT_VERSION = "format_version"
    const val META_SOURCE_ID = "source_id"
    const val META_SOURCE_VERSION = "source_version"
    const val META_LICENSE_ID = "license_id"
    const val META_ATTRIBUTION = "attribution"
    const val META_SOURCE_LANGUAGE = "source_language"
    const val META_TARGET_LANGUAGE = "target_language"
    const val META_BUILT_AT = "built_at"

    /** Meta keys every pack must define (values may be blank for optional ones). */
    val REQUIRED_META_KEYS: List<String> = listOf(
        META_FORMAT_VERSION,
        META_SOURCE_ID,
        META_SOURCE_VERSION,
        META_LICENSE_ID,
        META_ATTRIBUTION,
        META_SOURCE_LANGUAGE,
        META_TARGET_LANGUAGE,
        META_BUILT_AT,
    )

    /** Returns the required tables that are missing from [db] (empty list = schema OK). */
    fun missingTables(db: SQLiteDatabase): List<String> {
        val present = mutableSetOf<String>()
        db.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table'", null).use { c ->
            while (c.moveToNext()) {
                c.getString(0)?.let { present += it.lowercase() }
            }
        }
        return REQUIRED_TABLES.filterNot { it in present }
    }

    /**
     * Validates that every required table exists. Returns a typed
     * [AppError.DocumentCorrupted] listing the missing tables otherwise.
     */
    fun validateTables(db: SQLiteDatabase): AppResult<Unit> {
        val missing = missingTables(db)
        return if (missing.isEmpty()) {
            AppResult.ok(Unit)
        } else {
            AppResult.err(
                AppError.DocumentCorrupted("Pack schema invalid: missing tables ${missing.joinToString(", ")}"),
            )
        }
    }

    /** Reads the `meta` table into a map; missing keys are reported by the caller. */
    fun readMeta(db: SQLiteDatabase): AppResult<Map<String, String>> {
        val meta = mutableMapOf<String, String>()
        db.rawQuery("SELECT key, value FROM $TABLE_META", null).use { c ->
            while (c.moveToNext()) {
                val key = c.getString(0) ?: continue
                meta[key] = c.getString(1) ?: ""
            }
        }
        return AppResult.ok(meta)
    }

    /** True when `entries_fts` exists AND is a real FTS virtual table (not a plain table). */
    fun hasFtsTable(db: SQLiteDatabase): Boolean {
        db.rawQuery("SELECT sql FROM sqlite_master WHERE name = ?", arrayOf(TABLE_ENTRIES_FTS)).use { c ->
            if (c.moveToFirst()) {
                val sql = c.getString(0) ?: return false
                return sql.startsWith("CREATE VIRTUAL TABLE", ignoreCase = true)
            }
        }
        return false
    }

    /**
     * True when `entries_fts` links rows to `entries` through an explicit `entry_id`
     * column; false means the builder used the rowid-alignment convention
     * (`entries_fts.rowid = entries.rowid`).
     */
    fun ftsHasEntryIdColumn(db: SQLiteDatabase): Boolean {
        db.rawQuery("PRAGMA table_info($TABLE_ENTRIES_FTS)", null).use { c ->
            while (c.moveToNext()) {
                if (c.getString(1)?.equals("entry_id", ignoreCase = true) == true) return true
            }
        }
        return false
    }
}