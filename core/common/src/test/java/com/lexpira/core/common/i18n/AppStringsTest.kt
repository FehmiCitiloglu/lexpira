package com.lexpira.core.common.i18n

import com.lexpira.core.common.AppError
import com.lexpira.core.common.preferences.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppStringsTest {

    @Test
    fun `forLanguage resolves explicit English and Turkish and follows system locale`() {
        assertEquals(AppStrings.en, AppStrings.forLanguage(AppLanguage.ENGLISH, "tr"))
        assertEquals(AppStrings.tr, AppStrings.forLanguage(AppLanguage.TURKISH, "en"))
        assertEquals(AppStrings.tr, AppStrings.forLanguage(AppLanguage.SYSTEM, "tr"))
        assertEquals(AppStrings.tr, AppStrings.forSystemLocale("TR"))
        assertEquals(AppStrings.en, AppStrings.forLanguage(AppLanguage.SYSTEM, "en"))
        assertEquals(AppStrings.en, AppStrings.forSystemLocale("de"))
    }

    @Test
    fun `dynamic label and error helpers localize distinctly across English and Turkish`() {
        val en = AppStrings.en
        val tr = AppStrings.tr

        assertEquals("Tomevo", en.common.appName)
        assertEquals("Tomevo", tr.common.appName)

        assertNotEquals(en.brushName("builtin_ballpoint", "Ballpoint"), tr.brushName("builtin_ballpoint", "Ballpoint"))
        assertNotEquals(en.inkKindLabel("HIGHLIGHTER"), tr.inkKindLabel("HIGHLIGHTER"))
        assertNotEquals(en.annotationTypeLabel("RESEARCH_REFERENCE"), tr.annotationTypeLabel("RESEARCH_REFERENCE"))
        assertNotEquals(en.noteTypeLabel("QUESTION"), tr.noteTypeLabel("QUESTION"))
        assertNotEquals(en.partOfSpeechLabel("verb"), tr.partOfSpeechLabel("verb"))
        assertNotEquals(
            en.formatAppError(AppError.Timeout(), "fallback"),
            tr.formatAppError(AppError.Timeout(), "fallback"),
        )
        assertEquals("fallback", en.formatAppError(AppError.NotFound(""), "fallback"))
        assertTrue(tr.formatAiError(AppError.QuotaExceeded("Quota"), "EVREN").isNotBlank())
        assertTrue(en.formatAiError(AppError.QuotaExceeded("Quota"), "EVREN").isNotBlank())
    }

    @Test
    fun `no user-facing string property in en or tr contains blank text or Lexpira branding`() {
        for ((langLabel, root) in listOf("en" to AppStrings.en, "tr" to AppStrings.tr)) {
            assertCleanStringProperties(langLabel, root)
        }
    }

    private fun assertCleanStringProperties(path: String, target: Any) {
        for (field in target.javaClass.declaredFields) {
            field.isAccessible = true
            val value = field.get(target) ?: continue
            val fieldPath = "$path.${field.name}"
            when (value) {
                is String -> {
                    assertTrue("$fieldPath should not be blank", value.isNotBlank())
                    assertFalse(
                        "$fieldPath still contains Lexpira branding: $value",
                        value.contains("lexpira", ignoreCase = true),
                    )
                }
                else -> {
                    if (value.javaClass.name.startsWith("com.lexpira.core.common.i18n.")) {
                        assertCleanStringProperties(fieldPath, value)
                    }
                }
            }
        }
    }
}
