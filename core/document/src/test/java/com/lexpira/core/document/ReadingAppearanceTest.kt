package com.lexpira.core.document

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingAppearanceTest {

    @Test
    fun `nine documented presets exist including hue-preserving dark mode`() {
        val ids = ReadingAppearance.PRESETS.map { it.id }
        assertEquals(
            listOf(
                "original",
                "ivory",
                "sepia",
                "ice_blue",
                "hue_preserve_dark",
                "slate_dark",
                "oled_dark",
                "forest_dark",
                "sage_green",
            ),
            ids,
        )
        val hueDark = ReadingAppearance.byId(ReadingAppearance.ID_HUE_PRESERVE_DARK)
        assertTrue(hueDark.isDark)
        assertTrue(hueDark.preserveHue)
        assertEquals(ReadingAppearance.ImagePolicy.PRESERVE, hueDark.imagePolicy)
    }

    @Test
    fun `theme ids are stable serialization keys`() {
        // Room/DataStore persist only the id; the mapping must never change silently.
        assertEquals("sepia", ReadingAppearance.byId("sepia").id)
        assertEquals("Ivory", ReadingAppearance.byId("ivory").displayName)
    }

    @Test
    fun `unknown or missing ids fall back to original`() {
        assertEquals(ReadingAppearance.ID_ORIGINAL, ReadingAppearance.byId(null).id)
        assertEquals(ReadingAppearance.ID_ORIGINAL, ReadingAppearance.byId("does-not-exist").id)
    }

    @Test
    fun `dark presets are marked dark and preserve or soften images`() {
        assertTrue(ReadingAppearance.byId("slate_dark").isDark)
        assertTrue(ReadingAppearance.byId("oled_dark").isDark)
        assertTrue(ReadingAppearance.byId("forest_dark").isDark)
        assertFalse(ReadingAppearance.byId("sepia").isDark)
        assertFalse(ReadingAppearance.byId("sage_green").isDark)
        assertEquals(ReadingAppearance.ImagePolicy.SOFTEN, ReadingAppearance.byId("oled_dark").imagePolicy)
        assertEquals(ReadingAppearance.ImagePolicy.SOFTEN, ReadingAppearance.byId("forest_dark").imagePolicy)
        assertEquals(ReadingAppearance.ImagePolicy.PRESERVE, ReadingAppearance.byId("sepia").imagePolicy)
        assertEquals(ReadingAppearance.ImagePolicy.PRESERVE, ReadingAppearance.byId("sage_green").imagePolicy)
    }
}
