package com.lexpira.core.dictionary.pack

import android.database.sqlite.SQLiteDatabase
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.dictionary.domain.DictionaryPack
import com.lexpira.core.dictionary.domain.PackCapability
import com.lexpira.core.dictionary.domain.PackId
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

/**
 * Serialized sidecar manifest of an installed dictionary pack: one `<packId>.json` next
 * to each `<packId>.db` (spec §7). Produced by the pack builder (and re-derived on
 * install) so a pack can be validated WITHOUT executing anything inside it.
 *
 * [checksumSha256] is the lowercase hex SHA-256 of the pack database file bytes.
 */
@Serializable
data class PackManifest(
    val packId: String,
    val displayName: String,
    val formatVersion: Int,
    val sourceId: String,
    val sourceVersion: String,
    val licenseId: String,
    val attribution: String,
    val sourceLanguage: String,
    val targetLanguage: String? = null,
    val builtAt: Long? = null,
    val checksumSha256: String,
    val sizeBytes: Long,
    val capabilities: List<PackCapability> = emptyList(),
    /** Set by the pack manager when the pack is installed; null for source manifests. */
    val installedAt: Long? = null,
)

/** A pack database plus its manifest that passed every [PackValidator] check. */
data class ValidatedPack(
    val pack: DictionaryPack,
    val manifest: PackManifest,
)

/**
 * Validates a pack database file against its manifest and the frozen `meta` contract.
 *
 * Checks, in order: file existence, SHA-256 checksum (manifest vs. actual bytes),
 * safe pack id, file size, supported format version, required tables, required meta
 * keys, language sanity and manifest/meta agreement. Every failure is a typed
 * [AppResult.Err]: [AppError.NotFound] for a missing file, [AppError.FeatureUnavailable]
 * for an unsupported format version, [AppError.DocumentCorrupted] for content problems.
 */
object PackValidator {

    /** Manifest JSON codec: tolerant of unknown keys, never lenient about types. */
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /** Pack ids become file names; keep them traversal-free and portable. */
    private val SAFE_PACK_ID = Regex("^[A-Za-z0-9_-][A-Za-z0-9._-]{0,127}$")

    /** BCP-47-ish language tag: `en`, `tr`, `pt-BR`, `zh-Hans`. */
    private val LANGUAGE_TAG = Regex("^[A-Za-z]{2,3}(-[A-Za-z0-9]{2,8})*$")

    private val SHA256_HEX = Regex("^[0-9a-fA-F]{64}$")

    private const val HEX_DIGITS = "0123456789abcdef"

    /** Lowercase hex SHA-256 of [file]'s bytes. */
    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(8 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { HEX_DIGITS[(it.toInt() shr 4) and 0xf].toString() + HEX_DIGITS[it.toInt() and 0xf].toString() }
    }

    /** Parses a manifest JSON document, mapping any failure to a typed error. */
    fun parseManifestJson(text: String): AppResult<PackManifest> = try {
        AppResult.ok(json.decodeFromString(PackManifest.serializer(), text))
    } catch (e: Exception) {
        AppResult.err(AppError.DocumentCorrupted("Pack manifest is not valid JSON: ${e.message}"))
    }

    /** Reads and parses a manifest file; missing/corrupt files are typed errors. */
    fun parseManifestFile(file: File): AppResult<PackManifest> {
        if (!file.isFile) return AppResult.err(AppError.NotFound("Pack manifest not found: ${file.name}"))
        val text = try {
            file.readText()
        } catch (e: Exception) {
            return AppResult.err(AppError.Storage("Cannot read pack manifest ${file.name}: ${e.message}", e))
        }
        return parseManifestJson(text)
    }

    /** Serializes [manifest] the way [parseManifestJson] expects to read it back. */
    fun encodeManifest(manifest: PackManifest): String =
        json.encodeToString(PackManifest.serializer(), manifest)

    /**
     * Validates [dbFile] and derives its manifest from the `meta` table. Used when a pack
     * ships without a sidecar manifest; the manifest produced here is what the manager
     * persists next to the installed database.
     */
    fun validate(dbFile: File): AppResult<ValidatedPack> = validate(dbFile, manifest = null)

    /**
     * Validates [dbFile] against [manifest] when one is provided (its checksum must match
     * the file bytes and its fields must agree with the `meta` table), or derives a
     * manifest from `meta` when [manifest] is null.
     */
    fun validate(dbFile: File, manifest: PackManifest?): AppResult<ValidatedPack> {
        if (!dbFile.isFile) {
            return AppResult.err(AppError.NotFound("Pack database not found: ${dbFile.name}"))
        }
        val computedChecksum = try {
            sha256Hex(dbFile)
        } catch (e: Exception) {
            return AppResult.err(AppError.Storage("Cannot hash pack database ${dbFile.name}: ${e.message}", e))
        }

        if (manifest != null) {
            manifestValidation(manifest, dbFile, computedChecksum).errorOrNull()?.let {
                return AppResult.err(it)
            }
        }

        val db = try {
            SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        } catch (e: Exception) {
            return AppResult.err(AppError.DocumentCorrupted("Pack database is not readable SQLite: ${e.message}"))
        }
        try {
            PackSchema.validateTables(db).errorOrNull()?.let { return AppResult.err(it) }

            val meta = when (val read = PackSchema.readMeta(db)) {
                is AppResult.Ok -> read.value
                is AppResult.Err -> return AppResult.err(read.error)
            }
            metaValidation(meta).errorOrNull()?.let { return AppResult.err(it) }

            val formatVersion = meta.getValue(PackSchema.META_FORMAT_VERSION).trim().toInt()
            if (formatVersion != DictionaryPack.CURRENT_FORMAT_VERSION) {
                return AppResult.err(
                    AppError.FeatureUnavailable(
                        "Pack format version $formatVersion is not supported " +
                            "(this build supports ${DictionaryPack.CURRENT_FORMAT_VERSION})",
                    ),
                )
            }

            val sourceId = meta.getValue(PackSchema.META_SOURCE_ID).trim()
            val sourceVersion = meta.getValue(PackSchema.META_SOURCE_VERSION).trim()
            val licenseId = meta.getValue(PackSchema.META_LICENSE_ID).trim()
            val attribution = meta.getValue(PackSchema.META_ATTRIBUTION).trim()
            val sourceLanguage = meta.getValue(PackSchema.META_SOURCE_LANGUAGE).trim()
            val targetLanguage = meta.getValue(PackSchema.META_TARGET_LANGUAGE).trim().ifEmpty { null }
            val builtAt = meta.getValue(PackSchema.META_BUILT_AT).trim().toLongOrNull()

            languagesValidation(sourceLanguage, targetLanguage).errorOrNull()?.let { return AppResult.err(it) }

            val derived = PackManifest(
                packId = sourceId,
                displayName = sourceId,
                formatVersion = formatVersion,
                sourceId = sourceId,
                sourceVersion = sourceVersion,
                licenseId = licenseId,
                attribution = attribution,
                sourceLanguage = sourceLanguage,
                targetLanguage = targetLanguage,
                builtAt = builtAt,
                checksumSha256 = computedChecksum,
                sizeBytes = dbFile.length(),
                capabilities = deriveCapabilities(db, sourceLanguage, targetLanguage),
            )

            val resolved = if (manifest == null) {
                derived
            } else {
                // Manifest is authoritative for presentation; meta won on content checks.
                metaManifestMismatch(manifest, derived)?.let { mismatch ->
                    return AppResult.err(
                        AppError.DocumentCorrupted("Pack manifest disagrees with meta table: $mismatch"),
                    )
                }
                manifest.copy(
                    checksumSha256 = computedChecksum,
                    sizeBytes = dbFile.length(),
                    capabilities = manifest.capabilities.ifEmpty { derived.capabilities },
                )
            }

            if (!SAFE_PACK_ID.matches(resolved.packId)) {
                return AppResult.err(
                    AppError.DocumentCorrupted("Pack id '${resolved.packId}' is not a safe file-name id"),
                )
            }

            val pack = DictionaryPack(
                id = PackId(resolved.packId),
                sourceLanguage = sourceLanguage,
                targetLanguage = targetLanguage,
                version = sourceVersion,
                formatVersion = formatVersion,
                licenseId = licenseId,
                attribution = attribution,
                checksumSha256 = computedChecksum,
                installedAt = resolved.installedAt,
                sizeBytes = dbFile.length(),
                capabilities = resolved.capabilities,
                sourceId = sourceId,
                displayName = resolved.displayName.ifBlank { sourceId },
            )
            return AppResult.ok(ValidatedPack(pack = pack, manifest = resolved.copy(displayName = pack.displayName)))
        } catch (e: Exception) {
            return AppResult.err(AppError.DocumentCorrupted("Pack database is not readable SQLite: ${e.message}"))
        } finally {
            runCatching { db.close() }
        }
    }

    /** Human-readable description of the first manifest/meta disagreement, or null. */
    private fun metaManifestMismatch(manifest: PackManifest, derived: PackManifest): String? {
        fun mismatch(field: String, fromManifest: String?, fromMeta: String?): String? {
            val a = fromManifest?.trim().orEmpty()
            val b = fromMeta?.trim().orEmpty()
            return if (a.equals(b, ignoreCase = true)) null else "$field (manifest='$a', meta='$b')"
        }
        return mismatch("formatVersion", manifest.formatVersion.toString(), derived.formatVersion.toString())
            ?: mismatch("sourceId", manifest.sourceId, derived.sourceId)
            ?: mismatch("sourceVersion", manifest.sourceVersion, derived.sourceVersion)
            ?: mismatch("licenseId", manifest.licenseId, derived.licenseId)
            ?: mismatch("sourceLanguage", manifest.sourceLanguage, derived.sourceLanguage)
            ?: mismatch("targetLanguage", manifest.targetLanguage, derived.targetLanguage)
    }

    private fun manifestValidation(
        manifest: PackManifest,
        dbFile: File,
        computedChecksum: String,
    ): AppResult<Unit> {
        if (!SAFE_PACK_ID.matches(manifest.packId)) {
            return AppResult.err(
                AppError.DocumentCorrupted("Pack id '${manifest.packId}' is not a safe file-name id"),
            )
        }
        if (!SHA256_HEX.matches(manifest.checksumSha256)) {
            return AppResult.err(AppError.DocumentCorrupted("Pack manifest checksum is not a SHA-256 hex string"))
        }
        if (!manifest.checksumSha256.equals(computedChecksum, ignoreCase = true)) {
            return AppResult.err(
                AppError.DocumentCorrupted(
                    "Pack checksum mismatch: manifest declares ${manifest.checksumSha256}, file is $computedChecksum",
                ),
            )
        }
        if (manifest.sizeBytes > 0 && manifest.sizeBytes != dbFile.length()) {
            return AppResult.err(
                AppError.DocumentCorrupted(
                    "Pack size mismatch: manifest declares ${manifest.sizeBytes}, file is ${dbFile.length()}",
                ),
            )
        }
        if (manifest.formatVersion != DictionaryPack.CURRENT_FORMAT_VERSION) {
            return AppResult.err(
                AppError.FeatureUnavailable(
                    "Pack format version ${manifest.formatVersion} is not supported " +
                        "(this build supports ${DictionaryPack.CURRENT_FORMAT_VERSION})",
                ),
            )
        }
        return languagesValidation(manifest.sourceLanguage, manifest.targetLanguage)
    }

    private fun metaValidation(meta: Map<String, String>): AppResult<Unit> {
        val missing = PackSchema.REQUIRED_META_KEYS.filterNot { it in meta }
        if (missing.isNotEmpty()) {
            return AppResult.err(
                AppError.DocumentCorrupted("Pack meta table is missing required keys: ${missing.joinToString(", ")}"),
            )
        }
        if (meta.getValue(PackSchema.META_FORMAT_VERSION).trim().toIntOrNull() == null) {
            return AppResult.err(
                AppError.DocumentCorrupted("Pack meta format_version is not a number"),
            )
        }
        val blanks = listOf(
            PackSchema.META_SOURCE_ID,
            PackSchema.META_SOURCE_VERSION,
            PackSchema.META_LICENSE_ID,
            PackSchema.META_SOURCE_LANGUAGE,
        ).filter { meta.getValue(it).isBlank() }
        if (blanks.isNotEmpty()) {
            return AppResult.err(
                AppError.DocumentCorrupted("Pack meta values must not be blank: ${blanks.joinToString(", ")}"),
            )
        }
        return AppResult.ok(Unit)
    }

    private fun languagesValidation(sourceLanguage: String, targetLanguage: String?): AppResult<Unit> {
        if (!LANGUAGE_TAG.matches(sourceLanguage.trim())) {
            return AppResult.err(
                AppError.DocumentCorrupted("Pack source language '${sourceLanguage}' is not a valid language tag"),
            )
        }
        val target = targetLanguage?.trim()
        if (target != null && target.isNotEmpty() && !LANGUAGE_TAG.matches(target)) {
            return AppResult.err(
                AppError.DocumentCorrupted("Pack target language '${targetLanguage}' is not a valid language tag"),
            )
        }
        if (target != null && target.isNotEmpty() && target.equals(sourceLanguage.trim(), ignoreCase = true)) {
            return AppResult.err(
                AppError.DocumentCorrupted(
                    "Pack source and target language must differ (both are '${sourceLanguage}')",
                ),
            )
        }
        return AppResult.ok(Unit)
    }

    /**
     * Derives the [PackCapability] list from actual data presence (cheap `LIMIT 1`
     * probes) and the pack's declared [sourceLanguage]/[targetLanguage].
     * Emits generalized language-agnostic capabilities for all `SupportedLanguages`
     * plus legacy `EN_*` / `TR_*` aliases when matching English/Turkish packs.
     */
    private fun deriveCapabilities(
        db: SQLiteDatabase,
        sourceLanguage: String,
        targetLanguage: String?,
    ): List<PackCapability> {
        val capabilities = mutableListOf<PackCapability>()
        fun has(sql: String): Boolean = db.rawQuery(sql, null).use { it.moveToFirst() }

        val src = sourceLanguage.trim().lowercase().substringBefore('-').substringBefore('_')
        val dst = targetLanguage?.trim()?.lowercase()?.substringBefore('-')?.substringBefore('_')
        val isEnSource = src == "en"
        val isTrTarget = dst == "tr" || (dst == null && isEnSource)

        if (has("SELECT 1 FROM ${PackSchema.TABLE_SENSES} LIMIT 1")) {
            capabilities += PackCapability.DEFINITIONS
            if (isEnSource) capabilities += PackCapability.EN_DEFINITIONS
        }
        if (has("SELECT 1 FROM ${PackSchema.TABLE_SENSE_RELATIONS} WHERE kind = 'SYNONYM' LIMIT 1")) {
            capabilities += PackCapability.SYNONYMS
            if (isEnSource) capabilities += PackCapability.EN_SYNONYMS
        }
        if (has("SELECT 1 FROM ${PackSchema.TABLE_SENSE_RELATIONS} WHERE kind = 'ANTONYM' LIMIT 1")) {
            capabilities += PackCapability.ANTONYMS
            if (isEnSource) capabilities += PackCapability.EN_ANTONYMS
        }
        if (has("SELECT 1 FROM ${PackSchema.TABLE_EXAMPLES} LIMIT 1")) {
            capabilities += PackCapability.EXAMPLES
            if (isEnSource) capabilities += PackCapability.EN_EXAMPLES
        }
        if (has("SELECT 1 FROM ${PackSchema.TABLE_ENTRIES} WHERE pronunciation_ipa IS NOT NULL AND pronunciation_ipa != '' LIMIT 1")) {
            capabilities += PackCapability.IPA
            if (isEnSource) capabilities += PackCapability.EN_IPA
        }
        if (has("SELECT 1 FROM ${PackSchema.TABLE_FORMS} LIMIT 1")) {
            capabilities += PackCapability.FORMS
            if (isEnSource) capabilities += PackCapability.EN_FORMS
        }
        if (has("SELECT 1 FROM ${PackSchema.TABLE_SENSE_TRANSLATIONS} LIMIT 1")) {
            capabilities += PackCapability.TRANSLATION_GLOSSES
            if (isTrTarget) capabilities += PackCapability.TR_GLOSSES
        }
        if (has("SELECT 1 FROM ${PackSchema.TABLE_EXAMPLES} WHERE translation IS NOT NULL AND translation != '' LIMIT 1")) {
            capabilities += PackCapability.TRANSLATED_EXAMPLES
            if (isTrTarget) capabilities += PackCapability.TR_EXAMPLES
        }
        return capabilities
    }
}