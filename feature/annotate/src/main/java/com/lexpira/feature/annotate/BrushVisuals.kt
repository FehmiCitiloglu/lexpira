package com.lexpira.feature.annotate

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import com.lexpira.core.ink.BrushSpec
import com.lexpira.core.ink.InkToolKind
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal val INK_STUDIO_SWATCHES: List<Pair<Int, String>> = listOf(
    0xFF111827.toInt() to "Ink Black",
    0xFF1B3A6B.toInt() to "Academic Navy",
    0xFF2563EB.toInt() to "Cobalt Blue",
    0xFF0284C7.toInt() to "Ocean Cyan",
    0xFF0D9488.toInt() to "Deep Teal",
    0xFF15803D.toInt() to "Forest Green",
    0xFFD97706.toInt() to "Amber Ochre",
    0xFFEA580C.toInt() to "Warm Terracotta",
    0xFFDC2626.toInt() to "Crimson",
    0xFFBE185D.toInt() to "Ruby Rose",
    0xFF7C3AED.toInt() to "Violet Plum",
    0xFFF8FAFC.toInt() to "Chalk White",
)

internal val HIGHLIGHTER_STUDIO_SWATCHES: List<Pair<Int, String>> = listOf(
    0xFFFACC15.toInt() to "Solar Yellow",
    0xFF4ADE80.toInt() to "Mint Green",
    0xFF38BDF8.toInt() to "Sky Blue",
    0xFFF472B6.toInt() to "Blossom Pink",
    0xFFFB923C.toInt() to "Peach Orange",
    0xFFC084FC.toInt() to "Lavender",
)

/**
 * Custom Canvas-drawn physical instrument nib that reflects [spec]'s kind and active ink color,
 * sliding upward smoothly when [selected] like a real physical pen resting on a dock.
 */
@Composable
internal fun PenNibGlyph(
    spec: BrushSpec,
    selected: Boolean,
    darkSurface: Boolean,
    modifier: Modifier = Modifier,
) {
    val liftY by animateDpAsState(targetValue = if (selected) (-3).dp else 1.dp, label = "nibLift")
    val inkScale by animateFloatAsState(targetValue = if (selected) 1.06f else 0.96f, label = "nibScale")
    val inkColor = Color(spec.colorArgb).let { base ->
        // Ensure near-black inks remain legible on dark surfaces without mutating stored color.
        if (darkSurface && base.luminance() < 0.08f) Color(0xFF93C5FD) else base
    }
    val metalBody = if (darkSurface) Color(0xFF475569) else Color(0xFFE2E8F0)
    val metalStroke = if (darkSurface) Color(0xFF94A3B8) else Color(0xFF64748B)
    val gripDark = if (darkSurface) Color(0xFF334155) else Color(0xFFCBD5E1)

    Canvas(
        modifier = modifier
            .size(28.dp)
            .offset(y = liftY),
    ) {
        val w = size.width
        val h = size.height
        val cx = w * 0.5f

        when (spec.kind) {
            InkToolKind.BALLPOINT -> {
                // Sleek conical metallic tip + precision ink ballpoint dot.
                val tipTop = h * 0.14f
                val collarY = h * 0.48f
                val body = Path().apply {
                    moveTo(w * 0.24f, h)
                    lineTo(w * 0.26f, collarY)
                    lineTo(cx - 2.2f, tipTop + 3f)
                    lineTo(cx + 2.2f, tipTop + 3f)
                    lineTo(w * 0.74f, collarY)
                    lineTo(w * 0.76f, h)
                    close()
                }
                drawPath(body, color = metalBody)
                drawPath(body, color = metalStroke, style = Stroke(width = 1.4f))
                drawRect(
                    color = inkColor,
                    topLeft = Offset(w * 0.25f, collarY),
                    size = Size(w * 0.50f, h * 0.14f),
                )
                drawCircle(color = inkColor, radius = (2.6f * inkScale), center = Offset(cx, tipTop + 1f))
            }

            InkToolKind.GEL -> {
                // Modern translucent barrel + liquid-ink collar & bead tip.
                val tipY = h * 0.12f
                val shoulderY = h * 0.44f
                val needle = Path().apply {
                    moveTo(cx - 2f, shoulderY)
                    lineTo(cx - 1.2f, tipY + 2.5f)
                    lineTo(cx + 1.2f, tipY + 2.5f)
                    lineTo(cx + 2f, shoulderY)
                    close()
                }
                drawPath(needle, color = metalStroke)
                drawRoundRect(
                    color = inkColor.copy(alpha = 0.22f),
                    topLeft = Offset(w * 0.22f, shoulderY),
                    size = Size(w * 0.56f, h - shoulderY),
                    cornerRadius = CornerRadius(4f, 4f),
                )
                drawRect(
                    color = inkColor,
                    topLeft = Offset(w * 0.22f, shoulderY + 3f),
                    size = Size(w * 0.56f, h * 0.16f),
                )
                drawRoundRect(
                    color = metalStroke,
                    topLeft = Offset(w * 0.22f, shoulderY),
                    size = Size(w * 0.56f, h - shoulderY + 2f),
                    cornerRadius = CornerRadius(4f, 4f),
                    style = Stroke(width = 1.4f),
                )
                drawCircle(color = inkColor, radius = 3.2f * inkScale, center = Offset(cx, tipY + 1.5f))
            }

            InkToolKind.FOUNTAIN -> {
                // Classic tapered calligraphy nib with breather hole & split tines.
                val nibTop = h * 0.10f
                val nibBase = h * 0.62f
                val nib = Path().apply {
                    moveTo(cx, nibTop)
                    lineTo(w * 0.78f, h * 0.42f)
                    lineTo(w * 0.68f, nibBase)
                    lineTo(w * 0.32f, nibBase)
                    lineTo(w * 0.22f, h * 0.42f)
                    close()
                }
                drawPath(nib, color = Color(0xFFFDE68A))
                drawPath(nib, color = metalStroke, style = Stroke(width = 1.4f, join = StrokeJoin.Round))
                drawLine(
                    color = inkColor,
                    start = Offset(cx, nibTop + 2f),
                    end = Offset(cx, h * 0.43f),
                    strokeWidth = 1.6f,
                )
                drawCircle(color = inkColor, radius = 2.5f, center = Offset(cx, h * 0.45f))
                drawRect(
                    color = inkColor,
                    topLeft = Offset(w * 0.26f, nibBase),
                    size = Size(w * 0.48f, h - nibBase),
                )
            }

            InkToolKind.FINELINER -> {
                // Precision drafting sleeve + hair-thin technical tip.
                val collarY = h * 0.50f
                val sleeveTop = h * 0.13f
                drawLine(
                    color = inkColor,
                    start = Offset(cx, sleeveTop),
                    end = Offset(cx, h * 0.34f),
                    strokeWidth = 2.0f,
                    cap = StrokeCap.Round,
                )
                drawRect(
                    color = metalStroke,
                    topLeft = Offset(cx - 2.6f, h * 0.32f),
                    size = Size(5.2f, collarY - h * 0.32f),
                )
                drawRect(
                    color = metalBody,
                    topLeft = Offset(w * 0.27f, collarY),
                    size = Size(w * 0.46f, h - collarY),
                )
                drawRect(
                    color = inkColor,
                    topLeft = Offset(w * 0.27f, collarY + 3f),
                    size = Size(w * 0.46f, h * 0.12f),
                )
                drawRect(
                    color = metalStroke,
                    topLeft = Offset(w * 0.27f, collarY),
                    size = Size(w * 0.46f, h - collarY + 1f),
                    style = Stroke(width = 1.3f),
                )
            }

            InkToolKind.PENCIL -> {
                // Wood-grain cedar cone + sharpened graphite core tip.
                val coneY = h * 0.48f
                val tipY = h * 0.12f
                val cone = Path().apply {
                    moveTo(w * 0.24f, coneY)
                    lineTo(cx, tipY)
                    lineTo(w * 0.76f, coneY)
                    close()
                }
                drawPath(cone, color = Color(0xFFF3D5B5))
                val lead = Path().apply {
                    moveTo(cx - w * 0.10f, h * 0.25f)
                    lineTo(cx, tipY)
                    lineTo(cx + w * 0.10f, h * 0.25f)
                    close()
                }
                drawPath(lead, color = inkColor)
                drawRect(
                    color = gripDark,
                    topLeft = Offset(w * 0.24f, coneY),
                    size = Size(w * 0.52f, h - coneY),
                )
                drawLine(color = metalStroke, start = Offset(w * 0.41f, coneY), end = Offset(w * 0.41f, h), strokeWidth = 1f)
                drawLine(color = metalStroke, start = Offset(w * 0.59f, coneY), end = Offset(w * 0.59f, h), strokeWidth = 1f)
            }

            InkToolKind.BRUSH -> {
                // Organic curved artist bristle tuft + metallic ferrule.
                val ferruleY = h * 0.52f
                val bristle = Path().apply {
                    moveTo(w * 0.28f, ferruleY)
                    quadraticTo(w * 0.22f, h * 0.28f, cx + 1.5f, h * 0.10f)
                    quadraticTo(w * 0.74f, h * 0.28f, w * 0.72f, ferruleY)
                    close()
                }
                drawPath(bristle, color = inkColor)
                drawRect(
                    color = metalBody,
                    topLeft = Offset(w * 0.25f, ferruleY),
                    size = Size(w * 0.50f, h * 0.18f),
                )
                drawRect(
                    color = inkColor.copy(alpha = 0.85f),
                    topLeft = Offset(w * 0.23f, ferruleY + h * 0.18f),
                    size = Size(w * 0.54f, h * 0.30f),
                )
            }

            InkToolKind.MARKER -> {
                // Bold beveled felt tip + thick color collar.
                val collarY = h * 0.44f
                val felt = Path().apply {
                    moveTo(w * 0.33f, collarY)
                    lineTo(w * 0.36f, h * 0.18f)
                    lineTo(w * 0.64f, h * 0.13f)
                    lineTo(w * 0.67f, collarY)
                    close()
                }
                drawPath(felt, color = inkColor)
                drawRect(
                    color = metalBody,
                    topLeft = Offset(w * 0.20f, collarY),
                    size = Size(w * 0.60f, h - collarY),
                )
                drawRect(
                    color = inkColor,
                    topLeft = Offset(w * 0.20f, collarY),
                    size = Size(w * 0.60f, h * 0.16f),
                )
                drawRect(
                    color = metalStroke,
                    topLeft = Offset(w * 0.20f, collarY),
                    size = Size(w * 0.60f, h - collarY + 1f),
                    style = Stroke(width = 1.4f),
                )
            }

            InkToolKind.HIGHLIGHTER -> {
                // Wide diagonal chisel tip + soft translucent highlighter glow.
                val collarY = h * 0.45f
                val chisel = Path().apply {
                    moveTo(w * 0.26f, collarY)
                    lineTo(w * 0.30f, h * 0.22f)
                    lineTo(w * 0.70f, h * 0.11f)
                    lineTo(w * 0.74f, collarY)
                    close()
                }
                drawPath(chisel, color = inkColor.copy(alpha = 0.88f))
                drawRect(
                    color = inkColor.copy(alpha = 0.30f),
                    topLeft = Offset(w * 0.16f, collarY),
                    size = Size(w * 0.68f, h - collarY),
                )
                drawRect(
                    color = inkColor,
                    topLeft = Offset(w * 0.16f, collarY),
                    size = Size(w * 0.68f, h * 0.14f),
                )
            }

            InkToolKind.DASHED -> {
                // Clean pointer body emitting dashed ink stitches.
                val collarY = h * 0.56f
                drawLine(
                    color = inkColor,
                    start = Offset(w * 0.30f, h * 0.20f),
                    end = Offset(w * 0.70f, h * 0.42f),
                    strokeWidth = 3.2f,
                    cap = StrokeCap.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f), 0f),
                )
                drawRect(
                    color = metalBody,
                    topLeft = Offset(w * 0.24f, collarY),
                    size = Size(w * 0.52f, h - collarY),
                )
                drawRect(
                    color = inkColor,
                    topLeft = Offset(w * 0.24f, collarY),
                    size = Size(w * 0.52f, h * 0.14f),
                )
            }
        }
    }
}

/**
 * Interactive preview card drawing a smooth S-curve reflecting live [brushSpec]
 * thickness, opacity, pressure taper, chisel cap, grain stipple, or dash spacing.
 */
@Composable
internal fun LiveStrokePreviewCanvas(
    brushSpec: BrushSpec,
    darkAppearance: Boolean,
    modifier: Modifier = Modifier,
) {
    val paperBg = if (darkAppearance) Color(0xFF141B29) else Color(0xFFFCFAF5)
    val guideColor = if (darkAppearance) Color(0x26FFFFFF) else Color(0x1E1B3A6B)
    val shape = RoundedCornerShape(14.dp)

    Box(
        modifier = modifier
            .height(58.dp)
            .clip(shape)
            .background(paperBg)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // Subtle faint academic guide lines so highlighter & pen contrast is immediately visible.
            drawLine(
                color = guideColor,
                start = Offset(0f, size.height * 0.32f),
                end = Offset(size.width, size.height * 0.32f),
                strokeWidth = 1.2f,
            )
            drawLine(
                color = guideColor,
                start = Offset(0f, size.height * 0.68f),
                end = Offset(size.width, size.height * 0.68f),
                strokeWidth = 1.2f,
            )

            val strokeColor = previewDisplayColor(brushSpec, darkAppearance)
            val basePx = (brushSpec.thickness * 1.65f).coerceIn(2f, size.height * 0.58f)

            when (brushSpec.kind) {
                InkToolKind.HIGHLIGHTER, InkToolKind.DASHED, InkToolKind.FINELINER -> {
                    val path = buildWavePath(size.width, size.height)
                    val effect = if (brushSpec.kind == InkToolKind.DASHED) {
                        PathEffect.dashPathEffect(floatArrayOf(basePx * 2.2f, basePx * 1.4f), 0f)
                    } else {
                        null
                    }
                    val cap = if (brushSpec.kind == InkToolKind.HIGHLIGHTER) StrokeCap.Square else StrokeCap.Round
                    drawPath(
                        path = path,
                        color = strokeColor,
                        style = Stroke(
                            width = basePx,
                            cap = cap,
                            join = StrokeJoin.Round,
                            pathEffect = effect,
                        ),
                    )
                }

                else -> {
                    drawVariableWave(brushSpec, strokeColor, basePx)
                }
            }
        }
    }
}

private fun previewDisplayColor(spec: BrushSpec, darkAppearance: Boolean): Color {
    val raw = Color(spec.colorArgb)
    val adjusted = if (darkAppearance && raw.luminance() < 0.12f) {
        Color(0xFFE2E8F0)
    } else {
        raw
    }
    val alpha = if (darkAppearance && spec.kind == InkToolKind.HIGHLIGHTER) {
        spec.opacity.coerceAtMost(0.28f)
    } else {
        spec.opacity
    }
    return adjusted.copy(alpha = alpha.coerceIn(0.05f, 1f))
}

private fun buildWavePath(width: Float, height: Float): Path {
    val path = Path()
    val startX = width * 0.05f
    val spanX = width * 0.90f
    val midY = height * 0.5f
    val amp = height * 0.28f
    path.moveTo(startX, midY)
    val steps = 48
    for (i in 1..steps) {
        val t = i.toFloat() / steps
        val x = startX + spanX * t
        val y = midY - sin(t * 2.0 * PI).toFloat() * amp
        path.lineTo(x, y)
    }
    return path
}

private fun DrawScope.drawVariableWave(
    spec: BrushSpec,
    color: Color,
    basePx: Float,
) {
    val startX = size.width * 0.05f
    val spanX = size.width * 0.90f
    val midY = size.height * 0.5f
    val amp = size.height * 0.28f
    val steps = 72
    var prev = Offset(startX, midY)
    for (i in 1..steps) {
        val t = i.toFloat() / steps
        val x = startX + spanX * t
        val y = midY - sin(t * 2.0 * PI).toFloat() * amp
        val cur = Offset(x, y)

        // Simulate realistic pressure swell across the stroke body plus entry/tail taper.
        val envelope = sin(t * PI).toFloat()
        val pressureDelta = spec.pressureSensitivity * (0.45f + 0.70f * (0.5f - 0.5f * cos(t * 2.0 * PI).toFloat()))
        val taper = when (spec.kind) {
            InkToolKind.BRUSH -> 0.30f + 1.15f * envelope
            InkToolKind.FOUNTAIN -> 0.45f + 0.85f * envelope
            InkToolKind.GEL -> 0.72f + 0.38f * envelope
            InkToolKind.PENCIL -> 0.65f + 0.45f * envelope
            else -> 0.86f + 0.22f * envelope
        }
        val segWidth = (basePx * taper * (1f - spec.pressureSensitivity * 0.35f + pressureDelta * 0.45f))
            .coerceIn(1.2f, size.height * 0.65f)
        val segAlpha = if (spec.kind == InkToolKind.PENCIL) {
            (color.alpha * (0.62f + 0.38f * ((i % 3) / 2f))).coerceIn(0.15f, 1f)
        } else {
            color.alpha
        }
        drawLine(
            color = color.copy(alpha = segAlpha),
            start = prev,
            end = cur,
            strokeWidth = segWidth,
            cap = StrokeCap.Round,
        )
        prev = cur
    }
}
