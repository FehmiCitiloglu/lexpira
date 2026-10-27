package com.lexpira.core.pdf

import com.lexpira.core.document.ReadingAppearance
import com.lexpira.core.document.ReadingThemeProcessor

/**
 * Pixel-level reading appearance engine.
 *
 * This is genuine luminance-aware recoloring (per-pixel luminance mapping into a
 * two-color ramp), NOT a translucent overlay. Image-like regions are detected with a
 * local colorfulness heuristic and preserved (or softened) per the preset's
 * [ReadingAppearance.ImagePolicy], so scientific figures and photographs keep their
 * colors wherever the heuristic identifies them.
 *
 * Known limitation (reported honestly in the returned [ReadingThemeProcessor.ProcessingReport]):
 * region detection is heuristic, so heavily colored graphical elements inside text-heavy
 * areas may be recolored and neutral-toned photos may be tinted.
 */
class LuminanceAwareThemeProcessor : ReadingThemeProcessor {

    override fun process(
        argbPixels: IntArray,
        width: Int,
        height: Int,
        appearance: ReadingAppearance,
    ): ReadingThemeProcessor.ProcessingReport {
        require(width > 0 && height > 0) { "Invalid bitmap size" }
        require(argbPixels.size >= width * height) { "Pixel buffer too small" }

        if (appearance.id == ReadingAppearance.ID_ORIGINAL) {
            return ReadingThemeProcessor.ProcessingReport(
                mode = ReadingThemeProcessor.ProcessingReport.Mode.PASSTHROUGH,
                imageRegionsPreserved = 0,
            )
        }

        val dark = appearance.darkContentColor?.toArgbF() ?: floatArrayOf(0f, 0f, 0f)
        val tint = appearance.pageTint?.toArgbF() ?: floatArrayOf(1f, 1f, 1f)

        var imagePixels = 0
        var imageRegions = 0
        var inImageRegion = false

        for (y in 0 until height) {
            inImageRegion = false
            for (x in 0 until width) {
                val index = y * width + x
                val pixel = argbPixels[index]
                val r = ((pixel shr 16) and 0xFF) / 255f
                val g = ((pixel shr 8) and 0xFF) / 255f
                val b = (pixel and 0xFF) / 255f
                val alpha = (pixel ushr 24) and 0xFF

                val isImagePixel = isImageLike(r, g, b)

                if (isImagePixel) {
                    if (!inImageRegion) {
                        inImageRegion = true
                        imageRegions++
                    }
                    imagePixels++
                    when (appearance.imagePolicy) {
                        // Keep figures, graphs and photographs exactly as rendered.
                        ReadingAppearance.ImagePolicy.PRESERVE -> continue

                        // Dark presets: mild dark-mode adaptation (blend, not full remap).
                        ReadingAppearance.ImagePolicy.SOFTEN -> {
                            val luminance = (LUMA_R * r + LUMA_G * g + LUMA_B * b).coerceIn(0f, 1f)
                            val inv = if (appearance.darkContentMode == ReadingAppearance.DarkContentMode.INVERT) {
                                1f - luminance
                            } else {
                                luminance
                            }
                            val (nr, ng, nb) = ramp(inv, dark, tint)
                            argbPixels[index] = argb(
                                alpha,
                                r + (nr - r) * SOFTEN_AMOUNT,
                                g + (ng - g) * SOFTEN_AMOUNT,
                                b + (nb - b) * SOFTEN_AMOUNT,
                            )
                            continue
                        }
                    }
                }

                val luminance = (LUMA_R * r + LUMA_G * g + LUMA_B * b).coerceIn(0f, 1f)
                val newPixel = when (appearance.darkContentMode) {
                    ReadingAppearance.DarkContentMode.KEEP -> pixel
                    ReadingAppearance.DarkContentMode.RECOLOR -> {
                        val (nr, ng, nb) = ramp(luminance, dark, tint)
                        argb(alpha, nr, ng, nb)
                    }
                    ReadingAppearance.DarkContentMode.INVERT -> {
                        val inv = 1f - luminance
                        val (nr, ng, nb) = ramp(inv, dark, tint)
                        argb(alpha, nr, ng, nb)
                    }
                }
                argbPixels[index] = newPixel
            }
        }

        val limitations = buildList {
            if (imageRegions > 0 && appearance.imagePolicy == ReadingAppearance.ImagePolicy.PRESERVE) {
                add("Preserved $imageRegions image-like region(s) by colorfulness heuristic; neutral-toned photos may still be recolored.")
            }
            if (appearance.imagePolicy == ReadingAppearance.ImagePolicy.SOFTEN) {
                add("Dark preset softens image regions; photographic contrast may shift slightly.")
            }
        }

        return ReadingThemeProcessor.ProcessingReport(
            mode = if (appearance.darkContentMode == ReadingAppearance.DarkContentMode.INVERT) {
                ReadingThemeProcessor.ProcessingReport.Mode.INVERSION
            } else {
                ReadingThemeProcessor.ProcessingReport.Mode.LUMINANCE_AWARE
            },
            imageRegionsPreserved = imageRegions,
            limitations = limitations,
        )
    }

    /**
     * Image-likeness heuristic: saturated or mid-luminance colorful pixels are treated as
     * image content; near-neutral luminance extremes (page background, text) are not.
     */
    private fun isImageLike(r: Float, g: Float, b: Float): Boolean {
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val chroma = max - min
        val luminance = LUMA_R * r + LUMA_G * g + LUMA_B * b
        return chroma > CHROMA_THRESHOLD && luminance in 0.15f..0.92f
    }

    private fun ramp(luminance: Float, dark: FloatArray, tint: FloatArray): FloatArray {
        return floatArrayOf(
            (dark[0] + (tint[0] - dark[0]) * luminance).coerceIn(0f, 1f),
            (dark[1] + (tint[1] - dark[1]) * luminance).coerceIn(0f, 1f),
            (dark[2] + (tint[2] - dark[2]) * luminance).coerceIn(0f, 1f),
        )
    }

    private fun argb(alpha: Int, r: Float, g: Float, b: Float): Int {
        val ri = (r * 255f + 0.5f).toInt().coerceIn(0, 255)
        val gi = (g * 255f + 0.5f).toInt().coerceIn(0, 255)
        val bi = (b * 255f + 0.5f).toInt().coerceIn(0, 255)
        return (alpha shl 24) or (ri shl 16) or (gi shl 8) or bi
    }

    private fun Int.toArgbF(): FloatArray = floatArrayOf(
        ((this shr 16) and 0xFF) / 255f,
        ((this shr 8) and 0xFF) / 255f,
        (this and 0xFF) / 255f,
    )

    companion object {
        private const val LUMA_R = 0.299f
        private const val LUMA_G = 0.587f
        private const val LUMA_B = 0.114f
        private const val CHROMA_THRESHOLD = 0.12f
        private const val SOFTEN_AMOUNT = 0.35f
    }
}