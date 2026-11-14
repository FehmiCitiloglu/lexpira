package com.lexpira.core.dictionary.language

import android.graphics.Bitmap
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LanguageConsentTest {
    @Test fun `on-device summaries enforce input bounds and Google tool consent before opening a client`() = runBlocking {
        assertTrue(runCatching { SummaryInputPolicy.validate("x".repeat(400)) }.isFailure)
        SummaryInputPolicy.validate("x".repeat(401))
        assertTrue(runCatching { SummaryInputPolicy.validate("x".repeat(12001)) }.isFailure)
        val context = RuntimeEnvironment.getApplication()
        val prefs = LanguagePreferences(context).apply { mlKitEnabled = false }
        val service = LocalSummaryService(context, GoogleToolsRuntime(context, prefs))
        assertTrue(runCatching { service.summarize("English article text. ".repeat(30), true) }.isFailure)
    }
    @Test fun `Google language tools are disabled by default and cannot process or download without consent`() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("language-settings", 0).edit().clear().commit()
        val prefs = LanguagePreferences(context)
        assertFalse(prefs.mlKitEnabled)
        val tools = MlKitLanguageTools(context, prefs, GoogleToolsRuntime(context, prefs))
        assertNull(tools.detect("This sentence contains enough text to identify its language."))
        assertEquals(setOf("en"), tools.models())
        assertTrue(runCatching { tools.translate("bank", "en", "tr") }.isFailure)
        assertTrue(runCatching { tools.download("tr", true) }.isFailure)
        val bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        try { assertTrue(runCatching { tools.recognize(bitmap, 2f, 2f, "fixture") }.isFailure) }
        finally { bitmap.recycle() }
    }
    @Test fun `consent and Wi-Fi choices persist independently from AI settings`() {
        val context = RuntimeEnvironment.getApplication()
        val prefs = LanguagePreferences(context)
        prefs.mlKitEnabled = true; prefs.wifiOnly = false
        val reloaded = LanguagePreferences(context)
        assertTrue(reloaded.mlKitEnabled); assertFalse(reloaded.wifiOnly)
        reloaded.mlKitEnabled = false
        assertFalse(LanguagePreferences(context).mlKitEnabled)
    }
}
