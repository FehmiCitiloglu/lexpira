package com.lexpira.core.dictionary.pack

import android.net.Uri
import com.lexpira.core.common.AppResult
import com.lexpira.core.dictionary.domain.PackSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DictionaryPackImporterTest {
    @get:Rule val temp = TemporaryFolder()
    @Test fun `imports a monolingual database via content resolver and cleans up temporary copy`() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val manager = DictionaryPackManagerImpl(temp.newFolder("installed"),
            ImportDirPackSourceResolver(File(context.cacheDir, "dictionary-imports")))
        val source = PackFixtures.writePack(temp.newFolder("source"), "test",
            meta = PackFixtures.defaultMeta(mapOf(PackSchema.META_TARGET_LANGUAGE to "")),
            withManifest = false,
            insert = { PackFixtures.insertStandardRows(it) })
        val result = DictionaryPackImporter(context, manager).import(Uri.fromFile(source))
        assertTrue("$result", result is AppResult.Ok)
        assertNull(result.getOrNull()!!.targetLanguage)
        assertEquals(1, manager.installed().size)
        assertTrue(File(context.cacheDir, "dictionary-imports").listFiles().orEmpty().isEmpty())
        assertTrue(source.exists())
        // A second import cannot silently overwrite an installed dictionary.
        assertTrue(DictionaryPackImporter(context, manager).import(Uri.fromFile(source)) is AppResult.Err)
        assertEquals(1, manager.installed().size)
    }
    @Test fun `invalid selection leaves installed packs untouched and removes temporary copy`() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val manager = DictionaryPackManagerImpl(temp.newFolder("installed"),
            ImportDirPackSourceResolver(File(context.cacheDir, "dictionary-imports")))
        val source = temp.newFile("not-a-pack.db").apply { writeText("not a SQLite database") }
        assertTrue(DictionaryPackImporter(context, manager).import(Uri.fromFile(source)) is AppResult.Err)
        assertTrue(manager.installed().isEmpty())
        assertTrue(File(context.cacheDir, "dictionary-imports").listFiles().orEmpty().isEmpty())
    }
}
