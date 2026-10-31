package com.lexpira.core.dictionary.pack

import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.dictionary.domain.DictionaryPack
import com.lexpira.core.dictionary.domain.PackId
import com.lexpira.core.dictionary.domain.PackSource
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * [DictionaryPackManagerImpl] install/update/remove lifecycle against REAL tiny
 * SYNTHETIC pack files ([PackFixtures]): atomic install, rollback on update failure,
 * duplicate refusal, and StateFlow-backed observation.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DictionaryPackManagerImplTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var packsDir: File
    private lateinit var importDir: File

    @Before
    fun setUp() {
        packsDir = tmp.newFolder("packs")
        importDir = tmp.newFolder("import")
    }

    private fun newManager(time: Long = 4242L) = DictionaryPackManagerImpl(
        packsDir = packsDir,
        sourceResolver = ImportDirPackSourceResolver(importDir),
        dispatchers = ImmediateDispatcherProvider(),
        timeProvider = { time },
    )

    private fun source(name: String) = PackSource.UserFile("$name.db")

    /** Writes a synthetic import source `<importDir>/<name>.db` (+ manifest). */
    private fun writeSource(
        name: String,
        meta: Map<String, String> = PackFixtures.defaultMeta(),
        withManifest: Boolean = true,
        manifestOverride: (PackManifest) -> PackManifest = { it },
    ): File = PackFixtures.writePack(
        directory = importDir,
        packId = name,
        meta = meta,
        withManifest = withManifest,
        manifestOverride = manifestOverride,
        insert = { db -> PackFixtures.insertStandardRows(db) },
    )

    private fun installedIds(manager: DictionaryPackManagerImpl): List<String> = runBlocking {
        manager.installed().map { it.id.value }
    }

    @Test
    fun `install copies the pack writes a manifest and emits on observeInstalled`() = runBlocking {
        writeSource("pack-a")
        val manager = newManager()
        val emissions = mutableListOf<List<DictionaryPack>>()
        val job = launch(ImmediateDispatcherProvider().io, start = CoroutineStart.UNDISPATCHED) {
            manager.observeInstalled().collect { emissions.add(it) }
        }

        val result = manager.install(source("pack-a"))
        val pack = result.getOrNull()
        assertNotNull("expected Ok, got ${result.errorOrNull()}", pack)
        assertEquals("pack-a", pack!!.id.value)
        assertEquals(4242L, pack.installedAt)
        assertEquals("synthetic-source", pack.sourceId)

        // Installed layout: one manifest next to the db.
        assertTrue(File(packsDir, "pack-a.db").isFile)
        assertTrue(File(packsDir, "pack-a.json").isFile)

        manager.remove(PackId("pack-a"))
        job.cancel()

        assertEquals(listOf(emptyList(), listOf("pack-a"), emptyList()), emissions.map { p -> p.map { it.id.value } })
    }

    @Test
    fun `install derives a manifest when the source ships none`() = runBlocking {
        writeSource("imported", withManifest = false)
        val manager = newManager()
        val pack = manager.install(source("imported")).getOrNull()
        assertNotNull(pack)
        // Derived id comes from meta.source_id.
        assertEquals("synthetic-source", pack!!.id.value)
        assertTrue(File(packsDir, "synthetic-source.db").isFile)
        val manifest = PackValidator.parseManifestFile(File(packsDir, "synthetic-source.json")).getOrNull()
        assertNotNull(manifest)
        assertEquals(PackValidator.sha256Hex(File(packsDir, "synthetic-source.db")), manifest!!.checksumSha256)
    }

    @Test
    fun `install rejects an unresolvable source with not found`() = runBlocking {
        val manager = newManager()
        val result = manager.install(PackSource.UserFile("ghost.db"))
        assertTrue(result.errorOrNull() is AppError.NotFound)
        assertTrue(installedIds(manager).isEmpty())
    }

    @Test
    fun `install rejects a bad checksum and leaves no state behind`() = runBlocking {
        writeSource("pack-bad", manifestOverride = { it.copy(checksumSha256 = "0".repeat(64)) })
        val manager = newManager()
        val result = manager.install(source("pack-bad"))
        val error = result.errorOrNull()
        assertTrue("expected DocumentCorrupted, got $error", error is AppError.DocumentCorrupted)
        assertTrue(installedIds(manager).isEmpty())
        // No leftovers: no db, no manifest, no temp files.
        val leftovers = packsDir.listFiles()?.map { it.name }.orEmpty()
        assertTrue("unexpected files: $leftovers", leftovers.none { it.endsWith(".db") || it.endsWith(".json") })
    }

    @Test
    fun `install rejects an unsupported format version`() = runBlocking {
        writeSource(
            "pack-future",
            meta = PackFixtures.defaultMeta(mapOf(PackSchema.META_FORMAT_VERSION to "99")),
            manifestOverride = { it.copy(formatVersion = 99) },
        )
        val manager = newManager()
        assertTrue(manager.install(source("pack-future")).errorOrNull() is AppError.FeatureUnavailable)
        assertTrue(installedIds(manager).isEmpty())
    }

    @Test
    fun `install rejects missing meta keys`() = runBlocking {
        writeSource("pack-nometa", meta = PackFixtures.defaultMeta() - PackSchema.META_LICENSE_ID)
        val manager = newManager()
        assertTrue(manager.install(source("pack-nometa")).errorOrNull() is AppError.DocumentCorrupted)
        assertTrue(installedIds(manager).isEmpty())
    }

    @Test
    fun `install refuses a duplicate pack id and keeps state unchanged`() = runBlocking {
        writeSource("pack-a")
        val manager = newManager()
        assertTrue(manager.install(source("pack-a")).isOk)
        val result = manager.install(source("pack-a"))
        assertTrue(result.errorOrNull() is AppError.Storage)
        assertEquals(listOf("pack-a"), installedIds(manager))
    }

    @Test
    fun `update replaces the pack and keeps the installed id`() = runBlocking {
        writeSource("pack-a")
        val manager = newManager()
        manager.install(source("pack-a"))

        writeSource(
            "pack-a-v2",
            meta = PackFixtures.defaultMeta(mapOf(PackSchema.META_SOURCE_VERSION to "2.0")),
            manifestOverride = { it.copy(packId = "pack-a") },
        )
        val updated = manager.update(PackId("pack-a"), source("pack-a-v2")).getOrNull()
        assertNotNull(updated)
        assertEquals("pack-a", updated!!.id.value)
        assertEquals("2.0", updated.version)

        val installed = manager.installed().single()
        assertEquals("2.0", installed.version)
        assertEquals("pack-a", installed.id.value)
        // The persisted manifest describes the NEW version.
        val manifest = PackValidator.parseManifestFile(File(packsDir, "pack-a.json")).getOrNull()!!
        assertEquals("2.0", manifest.sourceVersion)
        // No backup or temp files survive a successful update.
        val leftovers = packsDir.listFiles()?.map { it.name }.orEmpty()
        assertTrue("unexpected files: $leftovers", leftovers.none { it.startsWith(".tmp-pack-") || it.startsWith(".bak-pack-") })
    }

    @Test
    fun `update failure keeps the old pack intact`() = runBlocking {
        writeSource("pack-a")
        val manager = newManager()
        val original = manager.install(source("pack-a")).getOrNull()!!
        val originalChecksum = PackValidator.sha256Hex(File(packsDir, "pack-a.db"))

        writeSource(
            "pack-a-v3",
            meta = PackFixtures.defaultMeta(mapOf(PackSchema.META_SOURCE_VERSION to "3.0")),
            manifestOverride = { it.copy(packId = "pack-a", checksumSha256 = "0".repeat(64)) },
        )
        val result = manager.update(PackId("pack-a"), source("pack-a-v3"))
        val error = result.errorOrNull()
        assertTrue("expected DocumentCorrupted, got $error", error is AppError.DocumentCorrupted)

        // Old pack untouched: same version, same bytes, still installed once.
        val installed = manager.installed().single()
        assertEquals(original.id, installed.id)
        assertEquals("1.0", installed.version)
        assertEquals(originalChecksum, PackValidator.sha256Hex(File(packsDir, "pack-a.db")))
        assertEquals(originalChecksum, installed.checksumSha256)
    }

    @Test
    fun `update rejects a source with a different source id`() = runBlocking {
        writeSource("pack-a")
        val manager = newManager()
        manager.install(source("pack-a"))

        writeSource(
            "impostor",
            meta = PackFixtures.defaultMeta(mapOf(PackSchema.META_SOURCE_ID to "other-source")),
            manifestOverride = { it.copy(packId = "pack-a", sourceId = "other-source") },
        )
        val result = manager.update(PackId("pack-a"), source("impostor"))
        assertTrue(result.errorOrNull() is AppError.Storage)
        assertEquals("1.0", manager.installed().single().version)
    }

    @Test
    fun `update of an unknown pack is not found`() = runBlocking {
        writeSource("pack-a")
        val manager = newManager()
        val result = manager.update(PackId("never-installed"), source("pack-a"))
        assertTrue(result.errorOrNull() is AppError.NotFound)
    }

    @Test
    fun `remove deletes the database and the manifest`() = runBlocking {
        writeSource("pack-a")
        val manager = newManager()
        manager.install(source("pack-a"))
        assertTrue(File(packsDir, "pack-a.db").isFile)

        val result = manager.remove(PackId("pack-a"))
        assertTrue(result.isOk)
        assertFalse(File(packsDir, "pack-a.db").exists())
        assertFalse(File(packsDir, "pack-a.json").exists())
        assertTrue(installedIds(manager).isEmpty())
    }

    @Test
    fun `remove of an unknown pack returns not found`() = runBlocking {
        val manager = newManager()
        val result = manager.remove(PackId("ghost"))
        assertTrue(result.errorOrNull() is AppError.NotFound)
    }

    @Test
    fun `installed is sorted by source language then id`() = runBlocking {
        writeSource(
            "z-pack",
            meta = PackFixtures.defaultMeta(
                mapOf(PackSchema.META_SOURCE_LANGUAGE to "tr", PackSchema.META_TARGET_LANGUAGE to "en"),
            ),
        )
        writeSource(
            "a-pack",
            meta = PackFixtures.defaultMeta(
                mapOf(PackSchema.META_SOURCE_LANGUAGE to "de", PackSchema.META_TARGET_LANGUAGE to "tr"),
            ),
        )
        val manager = newManager()
        manager.install(source("z-pack"))
        manager.install(source("a-pack"))
        assertEquals(listOf("a-pack", "z-pack"), installedIds(manager))
    }

    @Test
    fun `available capabilities are the union across installed packs`() = runBlocking {
        writeSource("pack-a")
        val manager = newManager()
        assertTrue(manager.availableCapabilities().isEmpty())
        manager.install(source("pack-a"))
        val capabilities = manager.availableCapabilities()
        assertTrue(capabilities.isNotEmpty())
        assertEquals(capabilities.distinct(), capabilities)
    }
}