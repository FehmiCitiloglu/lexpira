package com.lexpira.core.dictionary.pack

import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.dictionary.domain.PackCapability
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * [PackValidator] / [PackManifest] behavior against REAL tiny SQLite pack files built
 * from SYNTHETIC fixture rows ([PackFixtures]): happy path, checksum failures, missing
 * meta keys, wrong format versions, missing tables and language sanity.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PackManifestTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun writeStandardPack(
        name: String = "pack",
        meta: Map<String, String> = PackFixtures.defaultMeta(),
        omitTables: Set<String> = emptySet(),
        withManifest: Boolean = true,
        manifestOverride: (PackManifest) -> PackManifest = { it },
    ): File = PackFixtures.writePack(
        directory = tmp.root,
        packId = name,
        meta = meta,
        omitTables = omitTables,
        withManifest = withManifest,
        manifestOverride = manifestOverride,
        insert = { db ->
            // Row inserts only make sense when their tables exist.
            if (omitTables.isEmpty()) {
                PackFixtures.insertStandardRows(db)
                PackFixtures.insertStandardFtsRows(db)
            }
        },
    )

    @Test
    fun `manifest round-trips through its json encoding`() {
        val dbFile = writeStandardPack()
        val original = PackFixtures.defaultManifest(dbFile, "pack")
        val decoded = PackValidator.parseManifestJson(PackValidator.encodeManifest(original))
        assertTrue(decoded is AppResult.Ok)
        assertEquals(original, decoded.getOrNull())
    }

    @Test
    fun `malformed manifest json is a typed document corrupted error`() {
        val result = PackValidator.parseManifestJson("{not json")
        assertTrue(result is AppResult.Err)
        assertTrue(result.errorOrNull() is AppError.DocumentCorrupted)
    }

    @Test
    fun `validate accepts a well-formed pack and maps it to the domain identity`() {
        val dbFile = writeStandardPack()
        val manifest = PackFixtures.defaultManifest(dbFile, "pack")
        val result = PackValidator.validate(dbFile, manifest)
        val validated = result.getOrNull()
        assertNotNull("expected Ok, got ${result.errorOrNull()}", validated)
        assertEquals("pack", validated!!.pack.id.value)
        assertEquals("synthetic-source", validated.pack.sourceId)
        assertEquals("en", validated.pack.sourceLanguage)
        assertEquals("tr", validated.pack.targetLanguage)
        assertEquals("1.0", validated.pack.version)
        assertEquals(1, validated.pack.formatVersion)
        assertEquals("CC0-1.0", validated.pack.licenseId)
        assertEquals(PackFixtures.SYNTHETIC_ATTRIBUTION, validated.pack.attribution)
        assertEquals(PackValidator.sha256Hex(dbFile), validated.pack.checksumSha256)
        assertEquals(dbFile.length(), validated.pack.sizeBytes)
    }

    @Test
    fun `validate derives a manifest when the pack ships none`() {
        val dbFile = writeStandardPack(withManifest = false)
        val result = PackValidator.validate(dbFile)
        val validated = result.getOrNull()
        assertNotNull("expected Ok, got ${result.errorOrNull()}", validated)
        // Derived id comes from meta.source_id.
        assertEquals("synthetic-source", validated!!.pack.id.value)
        assertEquals("synthetic-source", validated.manifest.displayName)
        assertEquals(1_700_000_000L, validated.manifest.builtAt)
    }

    @Test
    fun `sha256Hex matches the well-known digest of abc`() {
        val file = File(tmp.root, "abc.txt").apply { writeText("abc") }
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            PackValidator.sha256Hex(file),
        )
    }

    @Test
    fun `capabilities are derived from actual data presence`() {
        val dbFile = writeStandardPack()
        val validated = PackValidator.validate(dbFile, PackFixtures.defaultManifest(dbFile, "pack")).getOrNull()
        val capabilities = validated!!.pack.capabilities
        assertTrue(capabilities.containsAll(
            listOf(
                PackCapability.EN_DEFINITIONS,
                PackCapability.EN_SYNONYMS,
                PackCapability.EN_ANTONYMS,
                PackCapability.EN_EXAMPLES,
                PackCapability.EN_IPA,
                PackCapability.EN_FORMS,
                PackCapability.TR_GLOSSES,
                PackCapability.TR_EXAMPLES,
            ),
        ))
    }

    @Test
    fun `checksum mismatch is rejected as document corrupted`() {
        val dbFile = writeStandardPack(
            manifestOverride = { it.copy(checksumSha256 = "0".repeat(64)) },
        )
        val manifest = PackValidator.parseManifestFile(File(tmp.root, "pack.json")).getOrNull()!!
        val result = PackValidator.validate(dbFile, manifest)
        assertTrue(result is AppResult.Err)
        val error = result.errorOrNull()
        assertTrue("expected DocumentCorrupted, got $error", error is AppError.DocumentCorrupted)
        assertTrue((error as AppError.DocumentCorrupted).message.contains("checksum"))
    }

    @Test
    fun `malformed checksum string is rejected`() {
        val dbFile = writeStandardPack(
            manifestOverride = { it.copy(checksumSha256 = "not-a-sha") },
        )
        val manifest = PackValidator.parseManifestFile(File(tmp.root, "pack.json")).getOrNull()!!
        val result = PackValidator.validate(dbFile, manifest)
        assertTrue(result.errorOrNull() is AppError.DocumentCorrupted)
    }

    @Test
    fun `unsupported manifest format version is feature unavailable`() {
        val dbFile = writeStandardPack(
            meta = PackFixtures.defaultMeta(mapOf(PackSchema.META_FORMAT_VERSION to "99")),
            manifestOverride = { it.copy(formatVersion = 99) },
        )
        val manifest = PackValidator.parseManifestFile(File(tmp.root, "pack.json")).getOrNull()!!
        val result = PackValidator.validate(dbFile, manifest)
        assertTrue(result.errorOrNull() is AppError.FeatureUnavailable)
    }

    @Test
    fun `unsupported meta format version is feature unavailable on the derived path`() {
        val dbFile = writeStandardPack(
            meta = PackFixtures.defaultMeta(mapOf(PackSchema.META_FORMAT_VERSION to "99")),
            withManifest = false,
        )
        val result = PackValidator.validate(dbFile)
        assertTrue(result.errorOrNull() is AppError.FeatureUnavailable)
    }

    @Test
    fun `missing meta keys are rejected as document corrupted`() {
        val dbFile = writeStandardPack(
            meta = PackFixtures.defaultMeta() - PackSchema.META_ATTRIBUTION,
        )
        val manifest = PackValidator.parseManifestFile(File(tmp.root, "pack.json")).getOrNull()!!
        val result = PackValidator.validate(dbFile, manifest)
        val error = result.errorOrNull()
        assertTrue("expected DocumentCorrupted, got $error", error is AppError.DocumentCorrupted)
        assertTrue((error as AppError.DocumentCorrupted).message.contains(PackSchema.META_ATTRIBUTION))
    }

    @Test
    fun `missing required tables are rejected as document corrupted`() {
        val dbFile = writeStandardPack(omitTables = setOf(PackSchema.TABLE_SENSES))
        val manifest = PackValidator.parseManifestFile(File(tmp.root, "pack.json")).getOrNull()!!
        val result = PackValidator.validate(dbFile, manifest)
        val error = result.errorOrNull()
        assertTrue("expected DocumentCorrupted, got $error", error is AppError.DocumentCorrupted)
        assertTrue((error as AppError.DocumentCorrupted).message.contains(PackSchema.TABLE_SENSES))
    }

    @Test
    fun `missing tables are rejected on the derived path too`() {
        val dbFile = writeStandardPack(omitTables = setOf(PackSchema.TABLE_EXAMPLES), withManifest = false)
        val result = PackValidator.validate(dbFile)
        assertTrue(result.errorOrNull() is AppError.DocumentCorrupted)
    }

    @Test
    fun `blank source language is rejected`() {
        val dbFile = writeStandardPack(
            meta = PackFixtures.defaultMeta(mapOf(PackSchema.META_SOURCE_LANGUAGE to "  ")),
            manifestOverride = { it.copy(sourceLanguage = "  ") },
        )
        val manifest = PackValidator.parseManifestFile(File(tmp.root, "pack.json")).getOrNull()!!
        assertTrue(PackValidator.validate(dbFile, manifest).errorOrNull() is AppError.DocumentCorrupted)
    }

    @Test
    fun `source language equal to target language is rejected`() {
        val dbFile = writeStandardPack(
            meta = PackFixtures.defaultMeta(
                mapOf(
                    PackSchema.META_SOURCE_LANGUAGE to "en",
                    PackSchema.META_TARGET_LANGUAGE to "EN",
                ),
            ),
            manifestOverride = { it.copy(targetLanguage = "EN") },
        )
        val manifest = PackValidator.parseManifestFile(File(tmp.root, "pack.json")).getOrNull()!!
        assertTrue(PackValidator.validate(dbFile, manifest).errorOrNull() is AppError.DocumentCorrupted)
    }

    @Test
    fun `non language tag source language is rejected`() {
        val dbFile = writeStandardPack(
            meta = PackFixtures.defaultMeta(mapOf(PackSchema.META_SOURCE_LANGUAGE to "english!")),
            manifestOverride = { it.copy(sourceLanguage = "english!") },
        )
        val manifest = PackValidator.parseManifestFile(File(tmp.root, "pack.json")).getOrNull()!!
        assertTrue(PackValidator.validate(dbFile, manifest).errorOrNull() is AppError.DocumentCorrupted)
    }

    @Test
    fun `unsafe pack id is rejected`() {
        val dbFile = writeStandardPack(
            manifestOverride = { it.copy(packId = "../evil") },
        )
        val manifest = PackValidator.parseManifestFile(File(tmp.root, "pack.json")).getOrNull()!!
        assertTrue(PackValidator.validate(dbFile, manifest).errorOrNull() is AppError.DocumentCorrupted)
    }

    @Test
    fun `manifest disagreeing with the meta table is rejected`() {
        val dbFile = writeStandardPack(
            manifestOverride = { it.copy(sourceVersion = "9.9") },
        )
        val manifest = PackValidator.parseManifestFile(File(tmp.root, "pack.json")).getOrNull()!!
        val result = PackValidator.validate(dbFile, manifest)
        val error = result.errorOrNull()
        assertTrue("expected DocumentCorrupted, got $error", error is AppError.DocumentCorrupted)
        assertTrue((error as AppError.DocumentCorrupted).message.contains("disagrees"))
    }

    @Test
    fun `missing database file is a typed not found error`() {
        val missing = File(tmp.root, "nope.db")
        val result = PackValidator.validate(missing)
        assertTrue(result.errorOrNull() is AppError.NotFound)
    }

    @Test
    fun `non sqlite file is rejected as document corrupted`() {
        val garbage = File(tmp.root, "garbage.db").apply { writeText("this is not a sqlite file") }
        val result = PackValidator.validate(garbage)
        assertTrue(result.errorOrNull() is AppError.DocumentCorrupted)
    }

    @Test
    fun `monolingual pack with blank target language validates with null target`() {
        val dbFile = writeStandardPack(
            meta = PackFixtures.defaultMeta(mapOf(PackSchema.META_TARGET_LANGUAGE to "")),
            withManifest = false,
        )
        val validated = PackValidator.validate(dbFile).getOrNull()
        assertNotNull(validated)
        assertNull(validated!!.pack.targetLanguage)
    }
}