package com.lexpira.core.ink

/**
 * Domain model for one completed ink stroke. Pure Kotlin — no engine types — so
 * geometry, history and selection logic are JVM-testable.
 *
 * Samples are stored in PdfPageSpace. The rendered mesh is always regenerated from
 * samples + brush (never a flattened bitmap), so strokes stay editable forever.
 */

enum class InkToolKind {
    BALLPOINT,
    GEL,
    FOUNTAIN,
    FINELINER,
    PENCIL,
    BRUSH,
    MARKER,
    HIGHLIGHTER,
    DASHED,
}

/** One raw stylus input. Nullable axes mean "not reported by the device" — never 0-guessed. */
data class StylusSample(
    val x: Float,
    val y: Float,
    /** Normalized 0..1, or null when the device reported no pressure. */
    val pressure: Float?,
    /** Radians, or null when unsupported. */
    val tiltRadians: Float?,
    /** Radians, or null when unsupported. */
    val orientationRadians: Float?,
    /** Milliseconds since stroke start. */
    val elapsedTimeMillis: Long,
    val toolType: SampleToolType,
) {
    enum class SampleToolType { STYLUS, TOUCH, MOUSE, UNKNOWN }
}

data class InkStrokeStyle(
    val colorArgb: Int,
    /** Brush diameter in PDF points at neutral pressure. */
    val baseThickness: Float,
    /** 0..1. */
    val opacity: Float,
    /** 0..1: how strongly pressure modulates thickness. */
    val pressureSensitivity: Float,
) {
    init {
        require(baseThickness > 0f) { "Thickness must be positive" }
        require(opacity in 0f..1f) { "Opacity must be 0..1" }
        require(pressureSensitivity in 0f..1f) { "Pressure sensitivity must be 0..1" }
    }
}

data class InkStroke(
    val id: String,
    val documentId: String,
    val documentRevision: Int,
    val pageIndex: Int,
    val brushPresetId: String,
    val style: InkStrokeStyle,
    val coordinateSpaceVersion: Int = COORDINATE_SPACE_VERSION,
    /** PdfPageSpace samples, ordered by time. */
    val samples: List<StylusSample>,
    val bounds: InkPageRect,
    val zOrder: Int,
    val createdAt: Long,
    val updatedAt: Long,
    /** Serialized androidx.ink input batch (editable source of truth alongside samples). */
    val inputBatchBlob: ByteArray? = null,
    /** Serialized androidx.ink brush family used to author the stroke. */
    val brushFamilyBlob: ByteArray? = null,
) {
    init {
        require(samples.isNotEmpty()) { "A stroke needs at least one sample" }
        require(coordinateSpaceVersion == COORDINATE_SPACE_VERSION) {
            "Unsupported coordinate space version $coordinateSpaceVersion"
        }
    }

    fun withSamples(samples: List<StylusSample>, updatedAt: Long): InkStroke {
        require(samples.isNotEmpty())
        return copy(
            samples = samples,
            bounds = InkPageRect.of(samples.map { InkPagePoint(it.x, it.y) }),
            updatedAt = updatedAt,
            inputBatchBlob = null, // invalidated; re-encoded on save
        )
    }

    fun translated(dx: Float, dy: Float, updatedAt: Long): InkStroke = copy(
        samples = samples.map { it.copy(x = it.x + dx, y = it.y + dy) },
        bounds = bounds.translated(dx, dy),
        updatedAt = updatedAt,
        inputBatchBlob = null,
    )

    fun transformed(scale: Float, dx: Float, dy: Float, updatedAt: Long): InkStroke {
        require(scale > 0f)
        return copy(
            samples = samples.map { it.copy(x = it.x * scale + dx, y = it.y * scale + dy) },
            bounds = InkPageRect(
                bounds.left * scale + dx,
                bounds.top * scale + dy,
                bounds.right * scale + dx,
                bounds.bottom * scale + dy,
            ),
            updatedAt = updatedAt,
            inputBatchBlob = null,
        )
    }

    /** Rotates every sample around `(pivotX, pivotY)` by [angleRadians] in `PdfPageSpace`. */
    fun rotated(angleRadians: Float, pivotX: Float, pivotY: Float, updatedAt: Long): InkStroke {
        val cosA = kotlin.math.cos(angleRadians.toDouble()).toFloat()
        val sinA = kotlin.math.sin(angleRadians.toDouble()).toFloat()
        val rotatedSamples = samples.map { s ->
            val rx = s.x - pivotX
            val ry = s.y - pivotY
            s.copy(
                x = pivotX + rx * cosA - ry * sinA,
                y = pivotY + rx * sinA + ry * cosA,
            )
        }
        return copy(
            samples = rotatedSamples,
            bounds = InkPageRect.of(rotatedSamples.map { InkPagePoint(it.x, it.y) }),
            updatedAt = updatedAt,
            inputBatchBlob = null,
        )
    }

    fun withStyle(style: InkStrokeStyle, updatedAt: Long): InkStroke =
        copy(style = style, updatedAt = updatedAt, brushFamilyBlob = null)

    override fun equals(other: Any?): Boolean = this === other || (other is InkStroke && other.id == id)

    override fun hashCode(): Int = id.hashCode()
}