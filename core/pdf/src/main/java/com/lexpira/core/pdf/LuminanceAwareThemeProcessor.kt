package com.lexpira.core.pdf

import com.lexpira.core.document.ReadingAppearance
import com.lexpira.core.document.ReadingThemeProcessor

/**
 * Pixel-level reading appearance engine.
 *
 * This is genuine luminance-aware recoloring (per-pixel luminance mapping into a
 * two-color ramp, multiplicative paper tint for [ReadingAppearance.DarkContentMode.KEEP],
 * or luminance-inversion with 180-degree hue preservation when [ReadingAppearance.preserveHue]
 * is enabled), NOT a translucent overlay. Image-like regions are detected with a
 * local colorfulness heuristic and preserved (or softened) per the preset's
 * [ReadingAppearance.ImagePolicy], so scientific figures and photographs keep their
 * colors wherever the heuristic identifies them.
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

        var imageRegions = 0
        var inImageRegion: Boolean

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
                    when (appearance.imagePolicy) {
                        // Keep figures, graphs and photographs exactly as rendered.
                        ReadingAppearance.ImagePolicy.PRESERVE -> continue

                        // Dark presets: mild dark-mode adaptation (blend, not full remap).
                        ReadingAppearance.ImagePolicy.SOFTEN -> {
                            val (nr, ng, nb) = if (appearance.preserveHue) {
                                huePreservingDarkInvert(r, g, b, tint, dark)
                            } else {
                                val luminance = (LUMA_R * r + LUMA_G * g + LUMA_B * b).coerceIn(0f, 1f)
                                ramp(luminance, dark, tint)
                            }
                            argbPixels[index] = argb(
                                alpha,
                                r + (nr - r) * SOFTEN_AMOUNT,
                                g + (ng - g) * SOFTEN_AMOUNT,
                                b + (nb - b) * SOFTEN_AMOUNT,
                            )
                            continue
                        }
                    }
                } else {
                    inImageRegion = false
                }

                val luminance = (LUMA_R * r + LUMA_G * g + LUMA_B * b).coerceIn(0f, 1f)
                val newPixel = when {
                    appearance.preserveHue && appearance.isDark -> {
                        val (nr, ng, nb) = huePreservingDarkInvert(r, g, b, tint, dark)
                        argb(alpha, nr, ng, nb)
                    }
                    appearance.darkContentMode == ReadingAppearance.DarkContentMode.KEEP -> {
                        // Multiplicative paper tint: preserves pure black text (0 * tint = 0)
                        // while mapping white page background (1 * tint = pageTint, e.g. ID_SAGE_GREEN).
                        if (appearance.pageTint != null) {
                            argb(alpha, r * tint[0], g * tint[1], b * tint[2])
                        } else {
                            pixel
                        }
                    }
                    else -> {
                        val (nr, ng, nb) = ramp(luminance, dark, tint)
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

        val mode = when {
            appearance.preserveHue -> ReadingThemeProcessor.ProcessingReport.Mode.LUMINANCE_AWARE
            appearance.darkContentMode == ReadingAppearance.DarkContentMode.INVERT ->
                ReadingThemeProcessor.ProcessingReport.Mode.INVERSION
            else -> ReadingThemeProcessor.ProcessingReport.Mode.LUMINANCE_AWARE
        }

        return ReadingThemeProcessor.ProcessingReport(
            mode = mode,
            imageRegionsPreserved = imageRegions,
            limitations = limitations,
        )
    }

    /**
     * Composes RGB inversion with a 180-degree luminance-preserving hue rotation:
     * `base_c = clamp(1 - 2L + c)` maps white (1,1,1) -> (0,0,0) and black (0,0,0) -> (1,1,1)
     * while preserving original chroma hue (red stays red, blue stays blue, green stays green),
     * then linearly maps [0, 1] into `[pageTint, darkContentColor]`.
     */
    private fun huePreservingDarkInvert(
        r: Float,
        g: Float,
        b: Float,
        tint: FloatArray,
        darkContent: FloatArray,
    ): FloatArray {
        val l = (LUMA_R * r + LUMA_G * g + LUMA_B * b).coerceIn(0f, 1f)
        val invR = (1f - 2f * l + r).coerceIn(0f, 1f)
        val invG = (1f - 2f * l + g).coerceIn(0f, 1f)
        val invB = (1f - 2f * l + b).coerceIn(0f, 1f)
        return floatArrayOf(
            (tint[0] + (darkContent[0] - tint[0]) * invR).coerceIn(0f, 1f),
            (tint[1] + (darkContent[1] - tint[1]) * invG).coerceIn(0f, 1f),
            (tint[2] + (darkContent[2] - tint[2]) * invB).coerceIn(0f, 1f),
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
