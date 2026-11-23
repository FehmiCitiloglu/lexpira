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

    @Test
    fun `sage green tints white paper while keeping black text dark and images preserved`() {
        val white = pixel(255, 255, 255, 255)
        val black = pixel(255, 0, 0, 0)
        val photo = pixel(255, 210, 60, 40)
        val pixels = intArrayOf(white, black, photo)
        val appearance = ReadingAppearance.byId(ReadingAppearance.ID_SAGE_GREEN)
        val report = processor.process(pixels, 3, 1, appearance)

        assertEquals(ReadingThemeProcessor.ProcessingReport.Mode.LUMINANCE_AWARE, report.mode)
        assertEquals(0xFFCDE5D0.toInt(), pixels[0])
        assertEquals(black, pixels[1])
        assertEquals(photo, pixels[2])
        assertTrue(report.imageRegionsPreserved >= 1)
    }

    @Test
    fun `hue-preserving dark mode inverts paper and text while preserving color hues`() {
        val white = pixel(255, 255, 255, 255)
        val black = pixel(255, 0, 0, 0)
        // Subtle desaturated tint that won't trip image-like threshold still preserves hue;
        // saturated photo pixel is preserved verbatim under ImagePolicy.PRESERVE.
        val mutedRed = pixel(255, 250, 224, 224)
        val saturatedPhoto = pixel(255, 220, 50, 40)
        val pixels = intArrayOf(white, black, mutedRed, saturatedPhoto)
        val appearance = ReadingAppearance.byId(ReadingAppearance.ID_HUE_PRESERVE_DARK)
        val report = processor.process(pixels, 4, 1, appearance)

        assertEquals(ReadingThemeProcessor.ProcessingReport.Mode.LUMINANCE_AWARE, report.mode)
        // White paper -> dark tint (0xFF14181F)
        assertEquals(0xFF14181F.toInt(), pixels[0])
        // Black text -> light foreground (0xFFE6ECF2)
        assertEquals(0xFFE6ECF2.toInt(), pixels[1])
        // Muted red stays red-dominant (red channel > green and blue)
        val r = (pixels[2] shr 16) and 0xFF
        val g = (pixels[2] shr 8) and 0xFF
        val b = pixels[2] and 0xFF
        assertTrue("Expected red-dominant output, got ($r,$g,$b)", r > g && r > b)
        // Saturated photo pixel stays untouched under PRESERVE
        assertEquals(saturatedPhoto, pixels[3])
    }

    @Test
    fun `color matrix for hue-preserving dark mode keeps red red and blue blue`() {
        val appearance = ReadingAppearance.byId(ReadingAppearance.ID_HUE_PRESERVE_DARK)
        val matrix = appearance.toColorMatrixValues()!!

        fun transform(r: Float, g: Float, b: Float): Triple<Float, Float, Float> {
            val outR = (matrix[0] * r + matrix[1] * g + matrix[2] * b + matrix[4]).coerceIn(0f, 255f)
            val outG = (matrix[5] * r + matrix[6] * g + matrix[7] * b + matrix[9]).coerceIn(0f, 255f)
            val outB = (matrix[10] * r + matrix[11] * g + matrix[12] * b + matrix[14]).coerceIn(0f, 255f)
            return Triple(outR, outG, outB)
        }

        val (wR, wG, wB) = transform(255f, 255f, 255f)
        assertTrue("white should map dark: $wR,$wG,$wB", wR < 40f && wG < 40f && wB < 45f)

        val (kR, kG, kB) = transform(0f, 0f, 0f)
        assertTrue("black should map light: $kR,$kG,$kB", kR > 210f && kG > 210f && kB > 210f)

        val (rR, rG, rB) = transform(255f, 0f, 0f)
        assertTrue("pure red must stay red-dominant (not cyan): $rR,$rG,$rB", rR > rG + 80f && rR > rB + 80f)

        val (bR, bG, bB) = transform(0f, 0f, 255f)
        assertTrue("pure blue must stay blue-dominant (not yellow): $bR,$bG,$bB", bB > bR + 60f && bB > bG + 60f)

        val (gR, gG, gB) = transform(0f, 255f, 0f)
        assertTrue("pure green must stay green-dominant (not magenta): $gR,$gG,$gB", gG > gR + 80f && gG > gB + 80f)
    }
}
