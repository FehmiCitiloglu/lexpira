package com.lexpira.core.ink

import androidx.annotation.ColorInt
import androidx.ink.brush.Brush
import androidx.ink.brush.BrushBehavior
import androidx.ink.brush.BrushBehavior.OutOfRange
import androidx.ink.brush.BrushBehavior.Source
import androidx.ink.brush.BrushBehavior.SourceNode
import androidx.ink.brush.BrushBehavior.Target
import androidx.ink.brush.BrushBehavior.TargetNode
import androidx.ink.brush.BrushFamily
import androidx.ink.brush.BrushPaint
import androidx.ink.brush.BrushPaint.BlendMode
import androidx.ink.brush.BrushPaint.TextureLayer
import androidx.ink.brush.BrushPaint.TextureMapping
import androidx.ink.brush.BrushPaint.TextureOrigin
import androidx.ink.brush.BrushPaint.TextureSizeUnit
import androidx.ink.brush.BrushPaint.TextureWrap
import androidx.ink.brush.BrushTip
import androidx.ink.brush.EasingFunction
import androidx.ink.brush.ExperimentalInkCustomBrushApi
import androidx.ink.brush.InputToolType
import androidx.ink.brush.SelfOverlap
import androidx.ink.brush.StockBrushes
import androidx.ink.brush.color.Color as InkColor
import androidx.ink.geometry.Angle
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/**
 * Editable, tool-agnostic description of a pen / pencil / marker / brush preset.
 * Stored presets map directly to Room [com.lexpira.core.database.entity.BrushPresetEntity].
 */
data class BrushSpec(
    val presetId: String,
    val name: String,
    val kind: InkToolKind,
    @ColorInt val colorArgb: Int,
    val thickness: Float,
    val opacity: Float,
    val pressureSensitivity: Float,
    val tiltSensitivity: Float = 0f,
    val pinch: Float = 0f,
    val slantDegrees: Float = 0f,
    val tipScaleX: Float = 1f,
    val tipScaleY: Float = 1f,
    val cornerRounding: Float = 1f,
) {
    init {
        require(thickness > 0f && thickness.isFinite()) { "Invalid thickness: $thickness" }
        require(opacity in 0f..1f) { "Opacity out of range: $opacity" }
        require(pressureSensitivity in 0f..1f) { "Pressure sensitivity out of range: $pressureSensitivity" }
        require(tiltSensitivity in 0f..1f) { "Tilt sensitivity out of range: $tiltSensitivity" }
    }

    fun toStyle(): InkStrokeStyle = InkStrokeStyle(
        colorArgb = colorArgb,
        baseThickness = thickness,
        opacity = opacity,
        pressureSensitivity = pressureSensitivity,
    )
}

/**
 * Converts a [BrushSpec] into a tuned `androidx.ink` [Brush], isolating experimental
 * custom-brush APIs inside `:core:ink`.
 *
 * Uses [BrushFamily.SlidingWindowModel] input smoothing, [StockBrushes.predictionFadeOutBehavior],
 * per-tool nib geometry & dynamics, and seamless procedural textures via
 * [LexpiraTextureBitmapStore].
 */
@OptIn(ExperimentalInkCustomBrushApi::class)
@Suppress("RestrictedApi")
object InkBrushFactory {

    private data class FamilyKey(
        val kind: InkToolKind,
        val pressureBucket: Int,
        val tiltBucket: Int,
        val scaleXBucket: Int,
        val scaleYBucket: Int,
        val roundingBucket: Int,
        val pinchBucket: Int,
        val slantBucket: Int,
    )

    private data class BrushKey(
        val family: FamilyKey,
        val argb: Int,
        val sizeBits: Int,
        val epsilonBits: Int,
    )

    private const val BRUSH_CACHE_MAX_SIZE = 64

    private val familyCache = ConcurrentHashMap<FamilyKey, BrushFamily>()
    private val brushCache = object : LinkedHashMap<BrushKey, Brush>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<BrushKey, Brush>?): Boolean =
            size > BRUSH_CACHE_MAX_SIZE
    }

    fun createBrush(spec: BrushSpec, @ColorInt colorArgbOverride: Int? = null): Brush {
        val fKey = familyKeyOf(spec)
        val baseArgb = colorArgbOverride ?: spec.colorArgb
        val alphaByte = (spec.opacity.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
        val argb = (baseArgb and 0x00FFFFFF) or (alphaByte shl 24)
        val size = spec.thickness.coerceAtLeast(0.5f)
        val epsilon = (spec.thickness * 0.035f).coerceIn(0.02f, 0.22f)
        val bKey = BrushKey(fKey, argb, size.toBits(), epsilon.toBits())
        synchronized(brushCache) {
            brushCache[bKey]?.let { return it }
        }
        val family = familyCache.getOrPut(fKey) { buildBrushFamily(spec) }
        val brush = Brush.createWithColorIntArgb(
            family = family,
            colorIntArgb = argb,
            size = size,
            epsilon = epsilon,
        )
        synchronized(brushCache) {
            brushCache[bKey] = brush
        }
        return brush
    }

    /** Utility used by UI previews and dark-mode contrast calculators. */
    fun colorWithOpacity(@ColorInt colorArgb: Int, opacity: Float): InkColor {
        val alpha = opacity.coerceIn(0f, 1f)
        val r = ((colorArgb shr 16) and 0xFF) / 255f
        val g = ((colorArgb shr 8) and 0xFF) / 255f
        val b = (colorArgb and 0xFF) / 255f
        return InkColor(r, g, b, alpha)
    }

    private fun familyKeyOf(spec: BrushSpec): FamilyKey = FamilyKey(
        kind = spec.kind,
        pressureBucket = (spec.pressureSensitivity * 20f).roundToInt(),
        tiltBucket = (spec.tiltSensitivity * 20f).roundToInt(),
        scaleXBucket = (spec.tipScaleX * 100f).roundToInt(),
        scaleYBucket = (spec.tipScaleY * 100f).roundToInt(),
        roundingBucket = (spec.cornerRounding * 100f).roundToInt(),
        pinchBucket = (spec.pinch * 100f).roundToInt(),
        slantBucket = spec.slantDegrees.roundToInt(),
    )

    private val stylusOnly = setOf(InputToolType.STYLUS)

    // Calibrated for 4096-level Wacom/Samsung S Pen digitizers: normal glass writing sits
    // in ~0.04..0.72 of raw AXIS_PRESSURE, so an ease-out curve reaches full stroke range
    // comfortably without crushing the nib against the display.
    private val stylusPressureCurve: EasingFunction = EasingFunction.CubicBezier(0.24f, 0.72f, 0.34f, 1.0f)

    private fun stylusPressureBehavior(
        target: Target,
        minModifier: Float,
        maxModifier: Float,
        responseTimeMillis: Long = 10L,
    ): BrushBehavior = BrushBehavior(
        source = Source.NORMALIZED_PRESSURE,
        target = target,
        sourceValueRangeStart = 0.03f,
        sourceValueRangeEnd = 0.72f,
        targetModifierRangeStart = minModifier,
        targetModifierRangeEnd = maxModifier,
        sourceOutOfRangeBehavior = OutOfRange.CLAMP,
        responseCurve = stylusPressureCurve,
        responseTimeMillis = responseTimeMillis,
        enabledToolTypes = stylusOnly,
    )

    private fun stylusTiltBehavior(
        maxWidthMultiplier: Float,
        responseTimeMillis: Long = 16L,
    ): BrushBehavior = BrushBehavior(
        source = Source.TILT_IN_RADIANS,
        target = Target.SIZE_MULTIPLIER,
        sourceValueRangeStart = 0.35f,
        sourceValueRangeEnd = 1.15f,
        targetModifierRangeStart = 1f,
        targetModifierRangeEnd = maxWidthMultiplier,
        sourceOutOfRangeBehavior = OutOfRange.CLAMP,
        responseCurve = EasingFunction.Predefined.EASE_OUT,
        responseTimeMillis = responseTimeMillis,
        enabledToolTypes = stylusOnly,
    )

    private fun buildBrushFamily(spec: BrushSpec): BrushFamily {
        val p = spec.pressureSensitivity.coerceIn(0f, 1f)
        val t = spec.tiltSensitivity.coerceIn(0f, 1f)
        val inputModel: BrushFamily.InputModel = BrushFamily.SlidingWindowModel()
        val fadeOut = StockBrushes.predictionFadeOutBehavior

        val behaviors = buildList {
            add(fadeOut)
            when (spec.kind) {
                InkToolKind.BALLPOINT -> {
                    if (p > 0.02f) {
                        add(
                            stylusPressureBehavior(
                                target = Target.SIZE_MULTIPLIER,
                                minModifier = (1f - 0.36f * p).coerceAtLeast(0.55f),
                                maxModifier = 1f + 0.68f * p,
                                responseTimeMillis = 10L,
                            )
                        )
                        add(
                            stylusPressureBehavior(
                                target = Target.OPACITY_MULTIPLIER,
                                minModifier = (1f - 0.36f * p).coerceIn(0.55f, 1f),
                                maxModifier = 1.04f,
                                responseTimeMillis = 10L,
                            )
                        )
                    }
                    add(
                        BrushBehavior(
                            source = Source.DISTANCE_REMAINING_IN_MULTIPLES_OF_BRUSH_SIZE,
                            target = Target.SIZE_MULTIPLIER,
                            sourceValueRangeStart = 2.0f,
                            sourceValueRangeEnd = 0f,
                            targetModifierRangeStart = 1f,
                            targetModifierRangeEnd = 0.84f,
                            sourceOutOfRangeBehavior = OutOfRange.CLAMP,
                        )
                    )
                }

                InkToolKind.GEL -> {
                    // Velvety rollerball/gel pen inspired by Ink's pressurePen physics:
                    // fluid curve swell + micro entry/exit taper + responsive S Pen pressure.
                    add(
                        BrushBehavior(
                            source = Source.DISTANCE_TRAVELED_IN_MULTIPLES_OF_BRUSH_SIZE,
                            target = Target.SIZE_MULTIPLIER,
                            sourceValueRangeStart = 0f,
                            sourceValueRangeEnd = 1.6f,
                            targetModifierRangeStart = 0.78f,
                            targetModifierRangeEnd = 1f,
                            sourceOutOfRangeBehavior = OutOfRange.CLAMP,
                        )
                    )
                    add(
                        BrushBehavior(
                            source = Source.DISTANCE_REMAINING_IN_MULTIPLES_OF_BRUSH_SIZE,
                            target = Target.SIZE_MULTIPLIER,
                            sourceValueRangeStart = 2.6f,
                            sourceValueRangeEnd = 0f,
                            targetModifierRangeStart = 1f,
                            targetModifierRangeEnd = 0.70f,
                            sourceOutOfRangeBehavior = OutOfRange.CLAMP,
                        )
                    )
                    add(
                        BrushBehavior(
                            source = Source.NORMALIZED_DIRECTION_Y,
                            target = Target.SIZE_MULTIPLIER,
                            sourceValueRangeStart = 0.45f,
                            sourceValueRangeEnd = 0.65f,
                            targetModifierRangeStart = 1f,
                            targetModifierRangeEnd = 1.15f,
                            sourceOutOfRangeBehavior = OutOfRange.CLAMP,
                            responseTimeMillis = 20L,
                        )
                    )
                    add(
                        BrushBehavior(
                            source = Source.INPUT_ACCELERATION_LATERAL_IN_CENTIMETERS_PER_SECOND_SQUARED,
                            target = Target.SIZE_MULTIPLIER,
                            sourceValueRangeStart = -75f,
                            sourceValueRangeEnd = -225f,
                            targetModifierRangeStart = 1f,
                            targetModifierRangeEnd = 1.22f,
                            sourceOutOfRangeBehavior = OutOfRange.CLAMP,
                            responseTimeMillis = 20L,
                        )
                    )
                    if (p > 0.02f) {
                        add(
                            stylusPressureBehavior(
                                target = Target.SIZE_MULTIPLIER,
                                minModifier = (1f - 0.42f * p).coerceAtLeast(0.48f),
                                maxModifier = 1f + 0.78f * p,
                                responseTimeMillis = 10L,
                            )
                        )
                    }
                }

                InkToolKind.FOUNTAIN -> {
                    // Graceful entry/exit calligraphic taper + expressive nib pressure spread + tilt.
                    add(
                        BrushBehavior(
                            source = Source.DISTANCE_TRAVELED_IN_MULTIPLES_OF_BRUSH_SIZE,
                            target = Target.SIZE_MULTIPLIER,
                            sourceValueRangeStart = 0f,
                            sourceValueRangeEnd = 1.8f,
                            targetModifierRangeStart = 0.62f,
                            targetModifierRangeEnd = 1f,
                            sourceOutOfRangeBehavior = OutOfRange.CLAMP,
                        )
                    )
                    add(
                        BrushBehavior(
                            source = Source.DISTANCE_REMAINING_IN_MULTIPLES_OF_BRUSH_SIZE,
                            target = Target.SIZE_MULTIPLIER,
                            sourceValueRangeStart = 3.2f,
                            sourceValueRangeEnd = 0f,
                            targetModifierRangeStart = 1f,
                            targetModifierRangeEnd = 0.46f,
                            sourceOutOfRangeBehavior = OutOfRange.CLAMP,
                        )
                    )
                    if (p > 0.02f) {
                        add(
                            stylusPressureBehavior(
                                target = Target.SIZE_MULTIPLIER,
                                minModifier = (1f - 0.56f * p).coerceAtLeast(0.35f),
                                maxModifier = 1f + 1.05f * p,
                                responseTimeMillis = 9L,
                            )
                        )
                    }
                    if (t > 0.05f) {
                        add(stylusTiltBehavior(maxWidthMultiplier = 1f + 0.65f * t))
                    }
                }

                InkToolKind.FINELINER -> {
                    // Architectural precision: uniform steady line with tiny fast-lift anti-blob taper.
                    add(
                        BrushBehavior(
                            source = Source.DISTANCE_REMAINING_IN_MULTIPLES_OF_BRUSH_SIZE,
                            target = Target.SIZE_MULTIPLIER,
                            sourceValueRangeStart = 1.4f,
                            sourceValueRangeEnd = 0f,
                            targetModifierRangeStart = 1f,
                            targetModifierRangeEnd = 0.90f,
                            sourceOutOfRangeBehavior = OutOfRange.CLAMP,
                        )
                    )
                }

                InkToolKind.PENCIL -> {
                    // Natural graphite response: light strokes whisper onto paper tooth; firm darkens & widens.
                    val minOpacity = (1f - 0.74f * p).coerceIn(0.22f, 1f)
                    if (p > 0.02f) {
                        add(
                            stylusPressureBehavior(
                                target = Target.OPACITY_MULTIPLIER,
                                minModifier = minOpacity,
                                maxModifier = 1.12f,
                                responseTimeMillis = 10L,
                            )
                        )
                        add(
                            stylusPressureBehavior(
                                target = Target.SIZE_MULTIPLIER,
                                minModifier = (1f - 0.32f * p).coerceAtLeast(0.55f),
                                maxModifier = 1f + 0.48f * p,
                                responseTimeMillis = 12L,
                            )
                        )
                    }
                    if (t > 0.05f) {
                        // Tilted stylus widens the graphite contact area smoothly for side-shading.
                        add(stylusTiltBehavior(maxWidthMultiplier = 1f + 1.05f * t, responseTimeMillis = 18L))
                    }
                }

                InkToolKind.BRUSH -> {
                    // Expressive soft-bristle brush pen with wide pressure swell, tilt spread & tail taper.
                    add(
                        BrushBehavior(
                            source = Source.DISTANCE_TRAVELED_IN_MULTIPLES_OF_BRUSH_SIZE,
                            target = Target.SIZE_MULTIPLIER,
                            sourceValueRangeStart = 0f,
                            sourceValueRangeEnd = 2.2f,
                            targetModifierRangeStart = 0.42f,
                            targetModifierRangeEnd = 1f,
                            sourceOutOfRangeBehavior = OutOfRange.CLAMP,
                        )
                    )
                    add(
                        BrushBehavior(
                            source = Source.DISTANCE_REMAINING_IN_MULTIPLES_OF_BRUSH_SIZE,
                            target = Target.SIZE_MULTIPLIER,
                            sourceValueRangeStart = 4.0f,
                            sourceValueRangeEnd = 0f,
                            targetModifierRangeStart = 1f,
                            targetModifierRangeEnd = 0.28f,
                            sourceOutOfRangeBehavior = OutOfRange.CLAMP,
                        )
                    )
                    if (p > 0.02f) {
                        add(
                            stylusPressureBehavior(
                                target = Target.SIZE_MULTIPLIER,
                                minModifier = (1f - 0.74f * p).coerceAtLeast(0.22f),
                                maxModifier = 1f + 1.38f * p,
                                responseTimeMillis = 9L,
                            )
                        )
                    }
                    if (t > 0.05f) {
                        add(stylusTiltBehavior(maxWidthMultiplier = 1f + 0.85f * t))
                    }
                }

                InkToolKind.MARKER -> {
                    if (p > 0.02f) {
                        add(
                            stylusPressureBehavior(
                                target = Target.SIZE_MULTIPLIER,
                                minModifier = (1f - 0.22f * p).coerceAtLeast(0.70f),
                                maxModifier = 1f + 0.36f * p,
                                responseTimeMillis = 12L,
                            )
                        )
                    }
                }

                InkToolKind.HIGHLIGHTER -> {
                    // Crisp chisel cap shaping at start & end of strokes (matches Ink Stock highlighter).
                    add(
                        BrushBehavior(
                            source = Source.DISTANCE_TRAVELED_IN_MULTIPLES_OF_BRUSH_SIZE,
                            target = Target.CORNER_ROUNDING_OFFSET,
                            sourceValueRangeStart = 0f,
                            sourceValueRangeEnd = 1f,
                            targetModifierRangeStart = 0.3f,
                            targetModifierRangeEnd = 1f,
                            sourceOutOfRangeBehavior = OutOfRange.CLAMP,
                            responseTimeMillis = 15L,
                        )
                    )
                    add(
                        BrushBehavior(
                            source = Source.DISTANCE_REMAINING_IN_MULTIPLES_OF_BRUSH_SIZE,
                            target = Target.CORNER_ROUNDING_OFFSET,
                            sourceValueRangeStart = 0f,
                            sourceValueRangeEnd = 1f,
                            targetModifierRangeStart = 0.3f,
                            targetModifierRangeEnd = 1f,
                            sourceOutOfRangeBehavior = OutOfRange.CLAMP,
                            responseTimeMillis = 15L,
                        )
                    )
                }

                InkToolKind.DASHED -> {
                    // Align dashed particles cleanly along the direction of motion.
                    add(
                        BrushBehavior(
                            listOf(
                                TargetNode(
                                    Target.ROTATION_OFFSET_IN_RADIANS,
                                    -Angle.HALF_TURN_RADIANS,
                                    Angle.HALF_TURN_RADIANS,
                                    SourceNode(
                                        Source.DIRECTION_ABOUT_ZERO_IN_RADIANS,
                                        -Angle.HALF_TURN_RADIANS,
                                        Angle.HALF_TURN_RADIANS,
                                        OutOfRange.CLAMP,
                                    ),
                                )
                            )
                        )
                    )
                }
            }
        }

        val rotationDeg = when (spec.kind) {
            InkToolKind.HIGHLIGHTER -> 150f
            InkToolKind.FOUNTAIN -> 32f
            else -> 0f
        }
        val gapScale = if (spec.kind == InkToolKind.DASHED) 2.8f else 0f

        val tip = BrushTip(
            scaleX = spec.tipScaleX.coerceAtLeast(0.05f),
            scaleY = spec.tipScaleY.coerceAtLeast(0.05f),
            cornerRounding = spec.cornerRounding.coerceIn(0f, 1f),
            slantDegrees = spec.slantDegrees.coerceIn(-90f, 90f),
            pinch = spec.pinch.coerceIn(0f, 1f),
            rotationDegrees = rotationDeg,
            particleGapDistanceScale = gapScale,
            behaviors = behaviors,
        )

        val selfOverlap = if (spec.kind == InkToolKind.HIGHLIGHTER) {
            SelfOverlap.DISCARD
        } else {
            SelfOverlap.ANY
        }

        val textureLayers = when (spec.kind) {
            InkToolKind.PENCIL -> listOf(
                TextureLayer(
                    clientTextureId = LexpiraTextureBitmapStore.TEXTURE_PENCIL_GRAPHITE,
                    sizeX = 6f,
                    sizeY = 6f,
                    sizeUnit = TextureSizeUnit.BRUSH_SIZE,
                    origin = TextureOrigin.FIRST_STROKE_INPUT,
                    mapping = TextureMapping.TILING,
                    wrapX = TextureWrap.REPEAT,
                    wrapY = TextureWrap.REPEAT,
                    blendMode = BlendMode.MODULATE,
                )
            )

            InkToolKind.BRUSH -> listOf(
                TextureLayer(
                    clientTextureId = LexpiraTextureBitmapStore.TEXTURE_BRUSH_FIBERS,
                    sizeX = 4f,
                    sizeY = 4f,
                    sizeUnit = TextureSizeUnit.BRUSH_SIZE,
                    origin = TextureOrigin.FIRST_STROKE_INPUT,
                    mapping = TextureMapping.TILING,
                    wrapX = TextureWrap.REPEAT,
                    wrapY = TextureWrap.REPEAT,
                    blendMode = BlendMode.MODULATE,
                )
            )

            else -> emptyList()
        }

        val paint = BrushPaint(
            textureLayers = textureLayers,
            selfOverlap = selfOverlap,
        )
        return BrushFamily(
            tip = tip,
            paint = paint,
            clientBrushFamilyId = spec.presetId,
            inputModel = inputModel,
        )
    }
}

/** Curated built-in study instruments ordered from everyday writing to expressive/marking tools. */
object BuiltInBrushPresets {

    val BALLPOINT = BrushSpec(
        presetId = "builtin_ballpoint",
        name = "Ballpoint",
        kind = InkToolKind.BALLPOINT,
        colorArgb = 0xFF1B3A6B.toInt(),
        thickness = 2.2f,
        opacity = 1.0f,
        pressureSensitivity = 0.50f,
    )

    val GEL = BrushSpec(
        presetId = "builtin_gel",
        name = "Gel Pen",
        kind = InkToolKind.GEL,
        colorArgb = 0xFF111827.toInt(),
        thickness = 2.5f,
        opacity = 1.0f,
        pressureSensitivity = 0.65f,
    )

    val FOUNTAIN = BrushSpec(
        presetId = "builtin_fountain",
        name = "Fountain",
        kind = InkToolKind.FOUNTAIN,
        colorArgb = 0xFF1E293B.toInt(),
        thickness = 3.0f,
        opacity = 1.0f,
        pressureSensitivity = 0.80f,
        tiltSensitivity = 0.35f,
        pinch = 0.2f,
        slantDegrees = -22f,
        tipScaleX = 1.25f,
        tipScaleY = 0.5f,
        cornerRounding = 0.35f,
    )

    val FINELINER = BrushSpec(
        presetId = "builtin_fineliner",
        name = "Fineliner",
        kind = InkToolKind.FINELINER,
        colorArgb = 0xFF2563EB.toInt(),
        thickness = 1.5f,
        opacity = 1.0f,
        pressureSensitivity = 0.0f,
    )

    val PENCIL = BrushSpec(
        presetId = "builtin_pencil",
        name = "Pencil",
        kind = InkToolKind.PENCIL,
        colorArgb = 0xFF374151.toInt(),
        thickness = 2.8f,
        opacity = 0.88f,
        pressureSensitivity = 0.86f,
        tiltSensitivity = 0.72f,
    )

    val BRUSH = BrushSpec(
        presetId = "builtin_brush",
        name = "Brush Pen",
        kind = InkToolKind.BRUSH,
        colorArgb = 0xFF0F172A.toInt(),
        thickness = 5.2f,
        opacity = 0.96f,
        pressureSensitivity = 0.92f,
        tiltSensitivity = 0.35f,
    )

    val MARKER = BrushSpec(
        presetId = "builtin_marker",
        name = "Marker",
        kind = InkToolKind.MARKER,
        colorArgb = 0xFFDC2626.toInt(),
        thickness = 6.2f,
        opacity = 0.92f,
        pressureSensitivity = 0.28f,
        slantDegrees = -10f,
        tipScaleX = 1.15f,
        tipScaleY = 0.85f,
        cornerRounding = 0.65f,
    )

    val HIGHLIGHTER = BrushSpec(
        presetId = "builtin_highlighter",
        name = "Highlighter",
        kind = InkToolKind.HIGHLIGHTER,
        colorArgb = 0xFFFACC15.toInt(),
        thickness = 11.5f,
        opacity = 0.28f,
        pressureSensitivity = 0.0f,
        tipScaleX = 0.28f,
        tipScaleY = 1.0f,
        cornerRounding = 0.3f,
    )

    val DASHED = BrushSpec(
        presetId = "builtin_dashed",
        name = "Dashed",
        kind = InkToolKind.DASHED,
        colorArgb = 0xFF7C3AED.toInt(),
        thickness = 2.2f,
        opacity = 0.95f,
        pressureSensitivity = 0.0f,
        tipScaleX = 2.0f,
        tipScaleY = 1.0f,
        cornerRounding = 0.45f,
    )

    val ALL: List<BrushSpec> = listOf(
        BALLPOINT,
        GEL,
        FOUNTAIN,
        FINELINER,
        PENCIL,
        BRUSH,
        MARKER,
        HIGHLIGHTER,
        DASHED,
    )

    fun byId(id: String): BrushSpec? = ALL.firstOrNull { it.presetId == id }

    fun byKind(kind: InkToolKind): BrushSpec = ALL.firstOrNull { it.kind == kind } ?: BALLPOINT

    /**
     * Resolves a persisted stroke's `brushPresetId` (either a built-in preset id or a
     * kind-encoded favorite id `"fav_<kind>_<uuid>"`) back to its base [BrushSpec].
     */
    fun forStrokePresetId(id: String): BrushSpec? {
        byId(id)?.let { return it }
        if (id.startsWith("fav_")) {
            val token = id.removePrefix("fav_").substringBefore('_').uppercase(java.util.Locale.US)
            val kind = runCatching { InkToolKind.valueOf(token) }.getOrNull()
            if (kind != null) return byKind(kind)
        }
        return null
    }
}
