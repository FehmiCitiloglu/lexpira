package com.lexpira.core.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One completed ink stroke, stored in PDF page coordinates (coordinateSpaceVersion 1).
 * Samples are the editable source of truth (binary blob, format LexpiraStroke v1);
 * the optional brush-family blob caches the androidx.ink brush used to author it.
 */
@Entity(
    tableName = "ink_strokes",
    indices = [
        Index(value = ["documentId"]),
        Index(value = ["documentId", "pageIndex"]),
    ],
)
data class InkStrokeEntity(
    @PrimaryKey val strokeId: String,
    val documentId: String,
    val documentRevision: Int,
    val pageIndex: Int,
    val brushPresetId: String,
    val colorArgb: Int,
    val baseThickness: Float,
    val opacity: Float,
    val pressureSensitivity: Float,
    val coordinateSpaceVersion: Int,
    val samplesBlob: ByteArray,
    val brushFamilyBlob: ByteArray?,
    val boundsLeft: Float,
    val boundsTop: Float,
    val boundsRight: Float,
    val boundsBottom: Float,
    val zOrder: Int,
    val createdAt: Long,
    val updatedAt: Long,
) {
    override fun equals(other: Any?): Boolean =
        this === other || (other is InkStrokeEntity && other.strokeId == strokeId)

    override fun hashCode(): Int = strokeId.hashCode()
}

/** User-editable brush preset (built-ins ship in code; user presets live here). */
@Entity(tableName = "ink_brush_presets")
data class BrushPresetEntity(
    @PrimaryKey val presetId: String,
    val name: String,
    val kind: String,
    val colorArgb: Int,
    val thickness: Float,
    val opacity: Float,
    val pressureSensitivity: Float,
    val tiltSensitivity: Float,
    val pinch: Float,
    val slantDegrees: Float,
    val tipScaleX: Float,
    val tipScaleY: Float,
    val cornerRounding: Float,
    val brushFamilyBlob: ByteArray?,
    val isBuiltin: Boolean,
    val sortOrder: Int,
) {
    override fun equals(other: Any?): Boolean =
        this === other || (other is BrushPresetEntity && other.presetId == presetId)

    override fun hashCode(): Int = presetId.hashCode()
}