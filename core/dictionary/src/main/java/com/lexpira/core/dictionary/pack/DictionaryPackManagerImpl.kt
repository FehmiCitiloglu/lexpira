package com.lexpira.core.dictionary.pack

import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.DefaultDispatcherProvider
import com.lexpira.core.common.DispatcherProvider
import com.lexpira.core.dictionary.domain.DictionaryPack
import com.lexpira.core.dictionary.domain.DictionaryPackManager
import com.lexpira.core.dictionary.domain.PackCapability
import com.lexpira.core.dictionary.domain.PackId
import com.lexpira.core.dictionary.domain.PackSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/**
 * Resolves a [PackSource] to a readable pack database file on disk. The app layer wires
 * this to SAF (user files) or APK asset extraction (bundled packs); tests point it at
 * fixture files. Returning null means "source unavailable" (typed as [AppError.NotFound]).
 */
fun interface PackSourceFileResolver {
    fun resolve(source: PackSource): File?
}

/**
 * Default resolver: looks the source up by name inside [importDir]. The name is
 * reduced to its last path segment so a crafted display name cannot escape the dir.
 */
class ImportDirPackSourceResolver(
    private val importDir: File,
) : PackSourceFileResolver {
    override fun resolve(source: PackSource): File? {
        val name = when (source) {
            is PackSource.UserFile -> source.displayName
            is PackSource.Bundled -> source.assetName
        }
        val file = File(importDir, File(name).name)
        return file.takeIf { it.isFile }
    }
}

/**
 * [DictionaryPackManager] over a caller-provided directory, so the whole lifecycle is
 * unit-testable without Android app directories.
 *
 * Installed layout (one manifest per pack next to its db):
 *  - `<packsDir>/<packId>.db` — the pack database
 *  - `<packsDir>/<packId>.json` — its [PackManifest]
 *
 * Guarantees:
 *  - [install] copies to a temp file, runs the full [PackValidator] (checksum, format
 *    version, schema, meta, languages) and only then atomically renames into place. On
 *    ANY failure the previous state is untouched and temps are deleted.
 *  - [update] validates the new pack while the old files are still in place, then swaps
 *    with backups kept until the swap completes; any failure restores the old pack.
 *  - [remove] deletes the database AND its manifest.
 *  - [observeInstalled] is backed by a [MutableStateFlow] refreshed on every change.
 *
 * Threading: lifecycle operations are serialized on [lifecycleLock] and run on
 * [dispatchers].io.
 */
class DictionaryPackManagerImpl(
    private val packsDir: File,
    private val sourceResolver: PackSourceFileResolver,
    private val dispatchers: DispatcherProvider = DefaultDispatcherProvider,
    private val timeProvider: () -> Long = System::currentTimeMillis,
) : DictionaryPackManager {

    private val lifecycleLock = Any()
    private val installedState = MutableStateFlow<List<DictionaryPack>>(emptyList())

    override fun observeInstalled(): Flow<List<DictionaryPack>> = installedState.asStateFlow()

    override suspend fun installed(): List<DictionaryPack> = withContext(dispatchers.io) {
        synchronized(lifecycleLock) {
            val packs = scanInstalled()
            installedState.value = packs
            packs
        }
    }

    override suspend fun availableCapabilities(): List<PackCapability> = withContext(dispatchers.io) {
        synchronized(lifecycleLock) {
            scanInstalled().flatMap { it.capabilities }.distinct()
        }
    }

    override suspend fun install(source: PackSource): AppResult<DictionaryPack> = withContext(dispatchers.io) {
        synchronized(lifecycleLock) {
            val staged = stage(source) ?: return@synchronized run {
                cleanupTemps()
                AppResult.err(AppError.NotFound("Pack source not available: $source"))
            }
            when (staged) {
                is AppResult.Err -> {
                    cleanupTemps()
                    AppResult.err(staged.error)
                }
                is AppResult.Ok -> {
                    val stagedPack = staged.value
                    val id = stagedPack.pack.id
                    if (dbPath(id).exists() || manifestPath(id).exists()) {
                        stagedPack.dbTmp.delete()
                        stagedPack.jsonTmp.delete()
                        return@synchronized AppResult.err(
                            AppError.Storage("Pack ${id.value} is already installed; use update() to replace it"),
                        )
                    }
                    val installed = stagedPack.pack.copy(installedAt = timeProvider())
                    val committed = commit(stagedPack.copy(pack = installed), hadPrevious = false)
                    if (committed is AppResult.Err) {
                        cleanupTemps()
                        return@synchronized AppResult.err(committed.error)
                    }
                    refreshState()
                    AppResult.ok(installed)
                }
            }
        }
    }

    override suspend fun update(packId: PackId, source: PackSource): AppResult<DictionaryPack> =
        withContext(dispatchers.io) {
            synchronized(lifecycleLock) {
                val existing = scanInstalled().firstOrNull { it.id == packId }
                    ?: return@synchronized AppResult.err(AppError.NotFound("Pack ${packId.value} is not installed"))
                val staged = stage(source) ?: return@synchronized run {
                    cleanupTemps()
                    AppResult.err(AppError.NotFound("Pack source not available: $source"))
                }
                when (staged) {
                    is AppResult.Err -> {
                        cleanupTemps()
                        AppResult.err(staged.error)
                    }
                    is AppResult.Ok -> {
                        val stagedPack = staged.value
                        if (stagedPack.pack.sourceId != existing.sourceId) {
                            stagedPack.dbTmp.delete()
                            stagedPack.jsonTmp.delete()
                            return@synchronized AppResult.err(
                                AppError.Storage(
                                    "Update source mismatch: pack ${packId.value} is '${existing.sourceId}', " +
                                        "new pack is '${stagedPack.pack.sourceId}'",
                                ),
                            )
                        }
                        // A new version of the same pack keeps the installed id.
                        val installed = stagedPack.pack.copy(id = packId, installedAt = timeProvider())
                        val committed = commit(
                            stagedPack.copy(pack = installed, manifest = stagedPack.manifest.copy(packId = packId.value)),
                            hadPrevious = true,
                        )
                        if (committed is AppResult.Err) {
                            cleanupTemps()
                            refreshState()
                            return@synchronized AppResult.err(committed.error)
                        }
                        refreshState()
                        AppResult.ok(installed)
                    }
                }
            }
        }

    override suspend fun remove(packId: PackId): AppResult<Unit> = withContext(dispatchers.io) {
        synchronized(lifecycleLock) {
            val db = dbPath(packId)
            val manifest = manifestPath(packId)
            if (!db.exists() && !manifest.exists()) {
                return@synchronized AppResult.err(AppError.NotFound("Pack ${packId.value} is not installed"))
            }
            val failed = mutableListOf<String>()
            if (db.exists() && !db.delete()) failed += db.name
            if (manifest.exists() && !manifest.delete()) failed += manifest.name
            File(packsDir, "$BACKUP_PREFIX${packId.value}.db").delete()
            File(packsDir, "$BACKUP_PREFIX${packId.value}.json").delete()
            if (failed.isNotEmpty()) {
                refreshState()
                return@synchronized AppResult.err(
                    AppError.Storage("Could not delete pack files: ${failed.joinToString(", ")}"),
                )
            }
            refreshState()
            AppResult.ok(Unit)
        }
    }

    // ---- install pipeline --------------------------------------------------

    /** Staged copy of a source pack: temp files plus their validated identity. */
    private data class Staged(
        val dbTmp: File,
        val jsonTmp: File,
        val pack: DictionaryPack,
        val manifest: PackManifest,
    )

    /**
     * Copies the source database to a temp file and validates it there (checksum +
     * format BEFORE anything touches installed state). Also stages the manifest JSON
     * that will be persisted next to the installed database.
     */
    private fun stage(source: PackSource): AppResult<Staged>? {
        val sourceFile = sourceResolver.resolve(source) ?: return null
        val sidecar = findSidecarManifest(sourceFile)
        var manifest: PackManifest? = null
        if (sidecar != null) {
            when (val parsed = PackValidator.parseManifestFile(sidecar)) {
                is AppResult.Err -> return parsed
                is AppResult.Ok -> manifest = parsed.value
            }
        }
        packsDir.mkdirs()
        val dbTmp = File(packsDir, "$TMP_PREFIX${UUID.randomUUID()}.db")
        val jsonTmp = File(packsDir, "$TMP_PREFIX${UUID.randomUUID()}.json")
        try {
            sourceFile.copyTo(dbTmp, overwrite = true)
        } catch (e: Exception) {
            dbTmp.delete()
            return AppResult.err(AppError.Storage("Cannot copy pack source ${sourceFile.name}: ${e.message}", e))
        }
        return when (val validated = PackValidator.validate(dbTmp, manifest)) {
            is AppResult.Err -> {
                dbTmp.delete()
                AppResult.err(validated.error)
            }
            is AppResult.Ok -> {
                try {
                    jsonTmp.writeText(PackValidator.encodeManifest(validated.value.manifest))
                } catch (e: Exception) {
                    dbTmp.delete()
                    jsonTmp.delete()
                    return AppResult.err(AppError.Storage("Cannot write pack manifest: ${e.message}", e))
                }
                AppResult.ok(
                    Staged(
                        dbTmp = dbTmp,
                        jsonTmp = jsonTmp,
                        pack = validated.value.pack,
                        manifest = validated.value.manifest,
                    ),
                )
            }
        }
    }

    /**
     * Atomically moves the staged files into their installed names. With [hadPrevious]
     * the old files are parked as backups first and restored if the swap fails at any
     * point (rollback), so an update failure always leaves the old pack in place.
     */
    private fun commit(staged: Staged, hadPrevious: Boolean): AppResult<Unit> {
        val id = staged.pack.id
        val dbTarget = dbPath(id)
        val manifestTarget = manifestPath(id)
        val dbBackup = File(packsDir, "$BACKUP_PREFIX${id.value}.db")
        val manifestBackup = File(packsDir, "$BACKUP_PREFIX${id.value}.json")
        try {
            if (hadPrevious) {
                if (dbTarget.exists()) atomicMove(dbTarget, dbBackup)
                if (manifestTarget.exists()) atomicMove(manifestTarget, manifestBackup)
            }
            atomicMove(staged.dbTmp, dbTarget)
            atomicMove(staged.jsonTmp, manifestTarget)
        } catch (e: Exception) {
            // Roll back: restore the parked previous state, drop partial new files.
            runCatching {
                if (hadPrevious) {
                    if (dbBackup.exists()) atomicMove(dbBackup, dbTarget) else dbTarget.delete()
                    if (manifestBackup.exists()) atomicMove(manifestBackup, manifestTarget) else manifestTarget.delete()
                } else {
                    dbTarget.delete()
                    manifestTarget.delete()
                }
            }
            return AppResult.err(AppError.Storage("Cannot commit pack ${id.value}: ${e.message}", e))
        }
        dbBackup.delete()
        manifestBackup.delete()
        return AppResult.ok(Unit)
    }

    private fun atomicMove(from: File, to: File) {
        try {
            Files.move(
                from.toPath(),
                to.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (e: AtomicMoveNotSupportedException) {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    /** A user source may ship `name.json` or `name.db.json` next to `name.db`. */
    private fun findSidecarManifest(dbFile: File): File? {
        val parent = dbFile.parentFile
        val name = dbFile.name
        val candidates = listOf(
            File(parent, name.removeSuffix(".db") + ".json"),
            File(parent, "$name.json"),
        )
        return candidates.firstOrNull { it.isFile }
    }

    // ---- disk state --------------------------------------------------------

    private fun dbPath(id: PackId): File = File(packsDir, "${id.value}.db")

    private fun manifestPath(id: PackId): File = File(packsDir, "${id.value}.json")

    private fun refreshState() {
        installedState.value = scanInstalled()
    }

    /**
     * Reads every installed manifest. Corrupt manifests are skipped (never crash the
     * lifecycle); the list is sorted by source language then id per the contract.
     */
    private fun scanInstalled(): List<DictionaryPack> {
        val files = packsDir.listFiles() ?: return emptyList()
        return files
            .filter { it.isFile && it.name.endsWith(".json") && !it.name.startsWith(".") }
            .mapNotNull { manifestFile ->
                when (val parsed = PackValidator.parseManifestFile(manifestFile)) {
                    is AppResult.Ok -> toPack(parsed.value, manifestFile)
                    is AppResult.Err -> null
                }
            }
            .sortedWith(compareBy({ it.sourceLanguage }, { it.id.value }))
    }

    private fun toPack(manifest: PackManifest, manifestFile: File): DictionaryPack = DictionaryPack(
        id = PackId(manifest.packId),
        sourceLanguage = manifest.sourceLanguage,
        targetLanguage = manifest.targetLanguage,
        version = manifest.sourceVersion,
        formatVersion = manifest.formatVersion,
        licenseId = manifest.licenseId,
        attribution = manifest.attribution,
        checksumSha256 = manifest.checksumSha256,
        installedAt = manifest.installedAt ?: manifestFile.lastModified().takeIf { it > 0 },
        sizeBytes = manifest.sizeBytes,
        capabilities = manifest.capabilities,
        sourceId = manifest.sourceId,
        displayName = manifest.displayName.ifBlank { manifest.sourceId },
    )

    private fun cleanupTemps() {
        packsDir.listFiles()
            ?.filter { it.isFile && it.name.startsWith(TMP_PREFIX) }
            ?.forEach { it.delete() }
    }

    private companion object {
        const val TMP_PREFIX = ".tmp-pack-"
        const val BACKUP_PREFIX = ".bak-pack-"
    }
}