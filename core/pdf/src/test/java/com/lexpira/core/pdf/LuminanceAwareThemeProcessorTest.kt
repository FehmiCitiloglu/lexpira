package com.lexpira.core.pdf

import com.lexpira.core.document.ReadingAppearance
import com.lexpira.core.document.ReadingThemeProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LuminanceAwareThemeProcessorTest {

    private val processor = LuminanceAwareThemeProcessor()

    private fun pixel(a: Int, r: Int, g: Int, b: Int): Int =
        (a shl 24) or (r shl 16) or (g shl 8) or b

    @Test
    fun `original is passthrough`() {
        val pixels = intArrayOf(pixel(255, 255, 255, 255), pixel(255, 0, 0, 0))
        val copy = pixels.copyOf()
        val report = processor.process(pixels, 2, 1, ReadingAppearance.byId(ReadingAppearance.ID_ORIGINAL))
        assertEquals(ReadingThemeProcessor.ProcessingReport.Mode.PASSTHROUGH, report.mode)
        assertTrue(pixels.contentEquals(copy))
    }

    @Test
    fun `sepia maps white page to tint and black text to content color`() {
        val white = pixel(255, 255, 255, 255)
        val black = pixel(255, 0, 0, 0)
        val pixels = intArrayOf(white, black)
        processor.process(pixels, 2, 1, ReadingAppearance.byId(ReadingAppearance.ID_SEPIA))
        // Sepia tint is 0xFFF4E4C1
        assertEquals(0xFFF4E4C1.toInt(), pixels[0])
        // Sepia content color is 0xFF3E2F1C
        assertEquals(0xFF3E2F1C.toInt(), pixels[1])
    }

    @Test
    fun `image-like saturated pixels are preserved in light presets`() {
        val saturatedPhotoPixel = pixel(255, 210, 60, 40)
        val pixels = intArrayOf(saturatedPhotoPixel, pixel(255, 255, 255, 255))
        val report = processor.process(pixels, 2, 1, ReadingAppearance.byId(ReadingAppearance.ID_IVORY))
        assertEquals(saturatedPhotoPixel, pixels[0])
        assertTrue(report.imageRegionsPreserved >= 1)
    }

    @Test
    fun `oled dark inverts white background to near black and text to near white`() {
        val white = pixel(255, 255, 255, 255)
        val black = pixel(255, 0, 0, 0)
        val pixels = intArrayOf(white, black)
        val report = processor.process(pixels, 2, 1, ReadingAppearance.byId(ReadingAppearance.ID_OLED_DARK))
        assertEquals(ReadingThemeProcessor.ProcessingReport.Mode.INVERSION, report.mode)
        val bg = pixels[0]
        val fg = pixels[1]
        val bgLuma = ((bg shr 16) and 0xFF) + ((bg shr 8) and 0xFF) + (bg and 0xFF)
        val fgLuma = ((fg shr 16) and 0xFF) + ((fg shr 8) and 0xFF) + (fg and 0xFF)
        assertTrue("background should be dark", bgLuma < 30)
        assertTrue("text should be light", fgLuma > 600)
    }

    @Test
    fun `soften policy only partially adapts image pixels`() {
        val photoPixel = pixel(255, 210, 60, 40)
        val pixels = intArrayOf(photoPixel)
        processor.process(pixels, 1, 1, ReadingAppearance.byId(ReadingAppearance.ID_SLATE_DARK))
        assertNotEquals(photoPixel, pixels[0])
        // 35% blend: red channel must stay meaningfully above the full-remap value.
        val red = (pixels[0] shr 16) and 0xFF
        assertTrue("red=$red should stay closer to the original 210", red > 150)
    }
}
