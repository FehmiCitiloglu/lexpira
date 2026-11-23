package com.lexpira.core.document

/**
 * Reader appearance presets (Foxit-inspired). Appearance is entirely independent from
 * the app's Material theme and is applied at render time — source PDF bytes are never
 * modified and the filter is never written into exported PDF content.
 */
data class ReadingAppearance(
    val id: String,
    val displayName: String,
    /** ARGB page tint applied to white/near-white page pixels; null = original. */
    val pageTint: Int?,
    /**
     * How text-like dark pixels are treated:
     * KEEP = leave as-is, RECOLOR = map luminance to [darkContentColor],
     * INVERT = full inversion (used only for hard dark modes on light-on-white scans).
     */
    val darkContentMode: DarkContentMode,
    val darkContentColor: Int?,
    /** Luminance-aware treatment of image regions (figures, photos, graphs). */
    val imagePolicy: ImagePolicy,
    val isDark: Boolean,
    /**
     * When true on a dark preset, applies luminance inversion paired with a 180-degree
     * hue rotation so dark mode keeps figures, color charts, and highlights close to their
     * original hues rather than inverting red ↔ cyan and blue ↔ yellow.
     */
    val preserveHue: Boolean = false,
) {
    enum class DarkContentMode { KEEP, RECOLOR, INVERT }

    /**
     * PRESERVE renders image regions as captured (default),
     * SOFTEN applies a mild dark-mode adaptation for images in dark presets.
     */
    enum class ImagePolicy { PRESERVE, SOFTEN }

    companion object {
        const val ID_ORIGINAL = "original"
        const val ID_IVORY = "ivory"
        const val ID_SEPIA = "sepia"
        const val ID_ICE_BLUE = "ice_blue"
        const val ID_SLATE_DARK = "slate_dark"
        const val ID_HUE_PRESERVE_DARK = "hue_preserve_dark"
        const val ID_OLED_DARK = "oled_dark"
        const val ID_FOREST_DARK = "forest_dark"
        const val ID_SAGE_GREEN = "sage_green"

        val PRESETS: List<ReadingAppearance> = listOf(
            ReadingAppearance(
                id = ID_ORIGINAL, displayName = "Original",
                pageTint = null, darkContentMode = DarkContentMode.KEEP,
                darkContentColor = null, imagePolicy = ImagePolicy.PRESERVE, isDark = false,
            ),
            ReadingAppearance(
                id = ID_IVORY, displayName = "Ivory",
                pageTint = 0xFFFFF8EC.toInt(), darkContentMode = DarkContentMode.RECOLOR,
                darkContentColor = 0xFF2B2A26.toInt(), imagePolicy = ImagePolicy.PRESERVE, isDark = false,
            ),
            ReadingAppearance(
                id = ID_SEPIA, displayName = "Sepia",
                pageTint = 0xFFF4E4C1.toInt(), darkContentMode = DarkContentMode.RECOLOR,
                darkContentColor = 0xFF3E2F1C.toInt(), imagePolicy = ImagePolicy.PRESERVE, isDark = false,
            ),
            ReadingAppearance(
                id = ID_ICE_BLUE, displayName = "Ice Blue",
                pageTint = 0xFFEAF4FB.toInt(), darkContentMode = DarkContentMode.RECOLOR,
                darkContentColor = 0xFF14212B.toInt(), imagePolicy = ImagePolicy.PRESERVE, isDark = false,
            ),
            ReadingAppearance(
                id = ID_HUE_PRESERVE_DARK, displayName = "Dark (Preserve Colors)",
                pageTint = 0xFF14181F.toInt(), darkContentMode = DarkContentMode.INVERT,
                darkContentColor = 0xFFE6ECF2.toInt(), imagePolicy = ImagePolicy.PRESERVE,
                isDark = true, preserveHue = true,
            ),
            ReadingAppearance(
                id = ID_SLATE_DARK, displayName = "Slate Dark",
                pageTint = 0xFF1E252D.toInt(), darkContentMode = DarkContentMode.RECOLOR,
                darkContentColor = 0xFFD7DEE6.toInt(), imagePolicy = ImagePolicy.SOFTEN, isDark = true,
            ),
            ReadingAppearance(
                id = ID_OLED_DARK, displayName = "OLED Dark",
                pageTint = 0xFF000000.toInt(), darkContentMode = DarkContentMode.INVERT,
                darkContentColor = 0xFFE6E6E6.toInt(), imagePolicy = ImagePolicy.SOFTEN, isDark = true,
            ),
            ReadingAppearance(
                id = ID_FOREST_DARK, displayName = "Forest Night",
                pageTint = 0xFF0F1A14.toInt(), darkContentMode = DarkContentMode.INVERT,
                darkContentColor = 0xFFD9EAE0.toInt(), imagePolicy = ImagePolicy.SOFTEN, isDark = true,
            ),
            ReadingAppearance(
                id = ID_SAGE_GREEN, displayName = "Eye Care Green",
                pageTint = 0xFFCDE5D0.toInt(), darkContentMode = DarkContentMode.KEEP,
                darkContentColor = null, imagePolicy = ImagePolicy.PRESERVE, isDark = false,
            ),
        )

        val DARK_PRESETS: List<ReadingAppearance>
            get() = PRESETS.filter { it.isDark }

        fun byId(id: String?): ReadingAppearance =
            PRESETS.firstOrNull { it.id == id } ?: PRESETS.first()
    }
}

/**
 * Renders a page's pixels according to a [ReadingAppearance].
 *
 * Implementations must distinguish text-like and image-like regions where feasible.
 * A plain translucent overlay is NOT acceptable for the named presets; where true
 * luminance-aware recoloring cannot be applied, the implementation must report
 * [ProcessingReport] honestly (e.g. processedWith = OVERLAY_ONLY).
 */
interface ReadingThemeProcessor {
    /**
     * @param argbPixels ARGB page bitmap pixels, mutated copy.
     * @param width bitmap width in pixels.
     * @param height bitmap height in pixels.
     */
    fun process(argbPixels: IntArray, width: Int, height: Int, appearance: ReadingAppearance): ProcessingReport

    data class ProcessingReport(
        val mode: Mode,
        val imageRegionsPreserved: Int,
        val limitations: List<String> = emptyList(),
    ) {
        enum class Mode {
            /** Luminance-aware recoloring applied. */
            LUMINANCE_AWARE,

            /** Full inversion applied. */
            INVERSION,

            /** Only a tint/overlay could be applied — a documented limitation. */
            OVERLAY_ONLY,

            /** No processing (Original). */
            PASSTHROUGH,
        }
    }
}