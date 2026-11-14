package com.lexpira.core.ink

import androidx.ink.brush.Brush
import androidx.ink.brush.BrushBehavior
import androidx.ink.brush.BrushFamily
import androidx.ink.brush.BrushPaint
import androidx.ink.brush.BrushTip
import androidx.ink.brush.InputToolType
import androidx.ink.brush.SelfOverlap

/**
 * Brush specifications and the factory that maps them onto verified androidx.ink
 * 1.0.0 brush primitives (BrushTip/BrushBehavior.Builder — signatures confirmed against
 * the published API reference and AARs).
 *
 * Pressure and tilt responses are modeled with [BrushBehavior] trees (Source ->
 * Target modifier ranges); devices that report no pressure simply produce the neutral
 * size because the behavior only applies to STYLUS inputs with data.
 */
data class BrushSpec(
    val presetId: String,
    val name: String,
    val kind: InkToolKind,
    val colorArgb: Int,
    /** Neutral diameter in PDF points. */
    val thickness: Float,
    val opacity: Float,
    /** 0..1 pressure -> thickness modulation strength. */
    val pressureSensitivity: Float,
    /** 0..1 tilt -> thickness modulation strength (pencil-like shading). */
    val tiltSensitivity: Float = 0f,
    /** Tip shape: 0 = circular, 1 = fully pinched/triangular. */
    val pinch: Float = 0f,
    /** Tip slant in degrees (-90..90), e.g. fountain-pen nib angle. */
    val slantDegrees: Float = 0f,
    /** 1 = circular tip; >1 widens (marker/highlighter). */
    val tipScaleX: Float = 1f,
    val tipScaleY: Float = 1f,
    val cornerRounding: Float = 1f,
) {
    init {
        require(presetId.isNotBlank())
        require(thickness > 0f)
        require(opacity in 0f..1f)
        require(pressureSensitivity in 0f..1f)
        require(tiltSensitivity in 0f..1f)
    }

    fun toStyle(): InkStrokeStyle = InkStrokeStyle(
        colorArgb = colorArgb,
        baseThickness = thickness,
        opacity = opacity,
        pressureSensitivity = pressureSensitivity,
    )
}

/**
 * Builds renderable androidx.ink brushes from specs.
 *
 * OPT-IN NOTE: custom BrushTip/BrushBehavior construction is gated behind
 * `@ExperimentalInkCustomBrushApi` in Ink 1.0.0. It is the ONLY way to obtain
 * pressure/tilt-responsive ink, so the experimental surface is isolated to this
 * single factory (every call site goes through [createBrush]/[restoreBrush]) and
 * covered by on-device tests. If the API changes in 1.1.x, only this file moves.
 */
@OptIn(androidx.ink.brush.ExperimentalInkCustomBrushApi::class)
object InkBrushFactory {

    /** Builds a renderable androidx.ink Brush from a spec (color includes opacity). */
    fun createBrush(spec: BrushSpec, colorArgbOverride: Int? = null): Brush {
        val behaviors = buildList {
            if (spec.pressureSensitivity > 0f) {
                add(pressureSizeBehavior(spec.pressureSensitivity))
            }
            if (spec.tiltSensitivity > 0f) {
                add(tiltSizeBehavior(spec.tiltSensitivity))
            }
        }
        val tip = BrushTip(
            scaleX = spec.tipScaleX,
            scaleY = spec.tipScaleY,
            cornerRounding = spec.cornerRounding,
            slantDegrees = spec.slantDegrees,
            pinch = spec.pinch,
            rotationDegrees = 0f,
            behaviors = behaviors,
        )
        val selfOverlap = if (spec.kind == InkToolKind.HIGHLIGHTER) {
            SelfOverlap.DISCARD
        } else {
            SelfOverlap.ANY
        }
        val family = BrushFamily(tip = tip, paint = BrushPaint(selfOverlap = selfOverlap))
        val argb = colorArgbOverride ?: withOpacity(spec.colorArgb, spec.opacity)
        val brush = Brush(family, size = spec.thickness, epsilon = epsilonFor(spec.thickness))
        return brush.copyWithColorIntArgb(argb)
    }

    /** Rehydrates the brush used to author a stored stroke. */
    fun restoreBrush(
        family: BrushFamily,
        thickness: Float,
        colorArgb: Int,
    ): Brush = Brush(family, size = thickness, epsilon = epsilonFor(thickness))
        .copyWithColorIntArgb(colorArgb)

    fun pressureSizeBehavior(sensitivity: Float): BrushBehavior {
        val spread = 0.6f * sensitivity
        return BrushBehavior.Builder()
            .setSource(BrushBehavior.Source.NORMALIZED_PRESSURE)
            .setTarget(BrushBehavior.Target.SIZE_MULTIPLIER)
            .setSourceValueRangeStart(0f)
            .setSourceValueRangeEnd(1f)
            .setTargetModifierRangeStart(1f - spread)
            .setTargetModifierRangeEnd(1f + spread)
            .setSourceOutOfRangeBehavior(BrushBehavior.OutOfRange.CLAMP)
            .setEnabledToolTypes(setOf(InputToolType.STYLUS))
            .build()
    }

    fun tiltSizeBehavior(sensitivity: Float): BrushBehavior {
        val spread = 0.5f * sensitivity
        return BrushBehavior.Builder()
            .setSource(BrushBehavior.Source.TILT_IN_RADIANS)
            .setTarget(BrushBehavior.Target.SIZE_MULTIPLIER)
            .setSourceValueRangeStart(0f)
            .setSourceValueRangeEnd(1.5707964f) // pi/2
            .setTargetModifierRangeStart(1f + spread) // upright: sharper
            .setTargetModifierRangeEnd(1f - spread * 0.5f) // tilted: broader, pencil-like
            .setSourceOutOfRangeBehavior(BrushBehavior.OutOfRange.CLAMP)
            .setEnabledToolTypes(setOf(InputToolType.STYLUS))
            .build()
    }

    private fun epsilonFor(thickness: Float): Float = (thickness * 0.05f).coerceIn(0.05f, 1f)

    private fun withOpacity(colorArgb: Int, opacity: Float): Int {
        val alpha = (((colorArgb ushr 24) and 0xFF) * opacity).toInt().coerceIn(0, 255)
        return (colorArgb and 0x00FFFFFF) or (alpha shl 24)
    }
}

/** Built-in academic presets (user presets extend the same model). */
object BuiltInBrushPresets {

    val BALLPOINT = BrushSpec(
        presetId = "builtin_ballpoint",
        name = "Ballpoint",
        kind = InkToolKind.BALLPOINT,
        colorArgb = 0xFF1B2A4A.toInt(),
        thickness = 2.2f,
        opacity = 1f,
        pressureSensitivity = 0.25f,
    )

    val FOUNTAIN = BrushSpec(
        presetId = "builtin_fountain",
        name = "Fountain",
        kind = InkToolKind.FOUNTAIN,
        colorArgb = 0xFF20305B.toInt(),
        thickness = 2.8f,
        opacity = 0.95f,
        pressureSensitivity = 0.85f,
        slantDegrees = 20f,
        tipScaleX = 1.1f,
        tipScaleY = 0.8f,
        cornerRounding = 0.9f,
    )

    val PENCIL = BrushSpec(
        presetId = "builtin_pencil",
        name = "Pencil",
        kind = InkToolKind.PENCIL,
        colorArgb = 0xFF3A3A3A.toInt(),
        thickness = 2.4f,
        opacity = 0.85f,
        pressureSensitivity = 0.5f,
        tiltSensitivity = 0.45f,
        tipScaleX = 1.3f,
        tipScaleY = 0.7f,
        cornerRounding = 0.6f,
    )

    val MARKER = BrushSpec(
        presetId = "builtin_marker",
        name = "Marker",
        kind = InkToolKind.MARKER,
        colorArgb = 0xFF274C77.toInt(),
        thickness = 6.5f,
        opacity = 1f,
        pressureSensitivity = 0f,
        tipScaleX = 1.6f,
        tipScaleY = 1.0f,
        cornerRounding = 1f,
    )

    val HIGHLIGHTER = BrushSpec(
        presetId = "builtin_highlighter",
        name = "Highlighter",
        kind = InkToolKind.HIGHLIGHTER,
        colorArgb = 0xFFFFE066.toInt(),
        thickness = 10.5f,
        opacity = 0.28f,
        pressureSensitivity = 0f,
        slantDegrees = 15f,
        tipScaleX = 0.42f,
        tipScaleY = 1.0f,
        cornerRounding = 0.35f,
    )

    val ALL: List<BrushSpec> = listOf(BALLPOINT, FOUNTAIN, PENCIL, MARKER, HIGHLIGHTER)

    fun byId(id: String): BrushSpec? = ALL.firstOrNull { it.presetId == id }
}