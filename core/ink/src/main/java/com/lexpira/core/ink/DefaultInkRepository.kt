package com.lexpira.core.ink

import com.lexpira.core.common.TimeProvider
import com.lexpira.core.database.dao.BrushPresetDao
import com.lexpira.core.database.dao.InkStrokeDao
import com.lexpira.core.database.entity.BrushPresetEntity
import com.lexpira.core.database.entity.InkStrokeEntity
import com.lexpira.core.database.sync.SyncChangelogRecorder
import com.lexpira.core.database.sync.SyncEntityTypes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Room-backed [InkRepository]. Samples are the durable source of truth
 * ([StrokeCodec] v1 binary); stroke rows are written in batched transactions and
 * only when strokes complete — never per pointer event.
 */
private data class InkOptionalDeps(
    val syncRecorder: SyncChangelogRecorder? = null,
)

@Singleton
class DefaultInkRepository private constructor(
    private val strokeDao: InkStrokeDao,
    private val presetDao: BrushPresetDao,
    private val timeProvider: TimeProvider,
    private val optionalDeps: InkOptionalDeps,
) : InkRepository {

    private val syncRecorder: SyncChangelogRecorder? get() = optionalDeps.syncRecorder

    @Inject
    constructor(
        strokeDao: InkStrokeDao,
        presetDao: BrushPresetDao,
        timeProvider: TimeProvider,
        syncRecorder: SyncChangelogRecorder,
    ) : this(
        strokeDao = strokeDao,
        presetDao = presetDao,
        timeProvider = timeProvider,
        optionalDeps = InkOptionalDeps(syncRecorder = syncRecorder),
    )

    constructor(
        strokeDao: InkStrokeDao,
        presetDao: BrushPresetDao,
        timeProvider: TimeProvider,
    ) : this(
        strokeDao = strokeDao,
        presetDao = presetDao,
        timeProvider = timeProvider,
        optionalDeps = InkOptionalDeps(),
    )

    override fun strokesForDocument(documentId: String): Flow<List<InkStroke>> =
        strokeDao.observeForDocument(documentId).map { rows ->
            rows.mapNotNull { it.toDomainOrNull() }
        }

    override suspend fun strokesForPage(documentId: String, pageIndex: Int): List<InkStroke> =
        strokeDao.forPage(documentId, pageIndex).mapNotNull { it.toDomainOrNull() }

    override suspend fun saveStrokes(strokes: List<InkStroke>) {
        if (strokes.isEmpty()) return
        withContext(Dispatchers.IO) {
            val rows = strokes.map { it.toEntity() }
            strokeDao.saveBatch(rows)
        }
    }

    override suspend fun deleteStrokes(documentId: String, strokeIds: List<String>) {
        if (strokeIds.isEmpty()) return
        withContext(Dispatchers.IO) {
            strokeDao.delete(documentId, strokeIds)
            val recorder = syncRecorder
            if (recorder != null) {
                for (id in strokeIds) {
                    recorder.recordDelete(SyncEntityTypes.INK_STROKE, id)
                }
            }
        }
    }

    override suspend fun strokeCount(documentId: String): Int =
        strokeDao.countForDocument(documentId)

    override fun brushPresets(): Flow<List<BrushSpec>> =
        presetDao.observeAll().map { rows -> rows.map { it.toSpec() } }

    override suspend fun saveBrushPreset(preset: BrushSpec) {
        presetDao.upsert(preset.toEntity(timeProvider.nowMillis()))
    }

    override suspend fun deleteBrushPreset(presetId: String) {
        presetDao.delete(presetId)
        syncRecorder?.recordDelete(SyncEntityTypes.BRUSH_PRESET, presetId)
    }

    suspend fun nextZOrder(documentId: String): Int = strokeDao.maxZOrder(documentId) + 1

    // ---- mapping ---------------------------------------------------------------

    private fun InkStroke.toEntity(): InkStrokeEntity = InkStrokeEntity(
        strokeId = id,
        documentId = documentId,
        documentRevision = documentRevision,
        pageIndex = pageIndex,
        brushPresetId = brushPresetId,
        colorArgb = style.colorArgb,
        baseThickness = style.baseThickness,
        opacity = style.opacity,
        pressureSensitivity = style.pressureSensitivity,
        coordinateSpaceVersion = coordinateSpaceVersion,
        samplesBlob = StrokeCodec.encode(samples),
        brushFamilyBlob = brushFamilyBlob,
        boundsLeft = bounds.left,
        boundsTop = bounds.top,
        boundsRight = bounds.right,
        boundsBottom = bounds.bottom,
        zOrder = zOrder,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )

    /**
     * Decodes a row; corrupted or unreadable rows are dropped (never crash the reader
     * on bad annotation data — the migration/repair path is documented in
     * docs/architecture/annotation-model.md).
     */
    private fun InkStrokeEntity.toDomainOrNull(): InkStroke? = try {
        val samples = StrokeCodec.decode(samplesBlob)
        InkStroke(
            id = strokeId,
            documentId = documentId,
            documentRevision = documentRevision,
            pageIndex = pageIndex,
            brushPresetId = brushPresetId,
            style = InkStrokeStyle(
                colorArgb = colorArgb,
                baseThickness = baseThickness,
                opacity = opacity,
                pressureSensitivity = pressureSensitivity,
            ),
            coordinateSpaceVersion = coordinateSpaceVersion,
            samples = samples,
            bounds = InkPageRect(boundsLeft, boundsTop, boundsRight, boundsBottom),
            zOrder = zOrder,
            createdAt = createdAt,
            updatedAt = updatedAt,
            inputBatchBlob = null,
            brushFamilyBlob = brushFamilyBlob,
        )
    } catch (e: Exception) {
        null
    }

    private fun BrushSpec.toEntity(now: Long): BrushPresetEntity = BrushPresetEntity(
        presetId = presetId,
        name = name,
        kind = kind.name,
        colorArgb = colorArgb,
        thickness = thickness,
        opacity = opacity,
        pressureSensitivity = pressureSensitivity,
        tiltSensitivity = tiltSensitivity,
        pinch = pinch,
        slantDegrees = slantDegrees,
        tipScaleX = tipScaleX,
        tipScaleY = tipScaleY,
        cornerRounding = cornerRounding,
        brushFamilyBlob = null,
        isBuiltin = false,
        sortOrder = now.toInt(),
    )

    private fun BrushPresetEntity.toSpec(): BrushSpec = BrushSpec(
        presetId = presetId,
        name = name,
        kind = runCatching { InkToolKind.valueOf(kind) }.getOrDefault(InkToolKind.BALLPOINT),
        colorArgb = colorArgb,
        thickness = thickness,
        opacity = opacity,
        pressureSensitivity = pressureSensitivity,
        tiltSensitivity = tiltSensitivity,
        pinch = pinch,
        slantDegrees = slantDegrees,
        tipScaleX = tipScaleX,
        tipScaleY = tipScaleY,
        cornerRounding = cornerRounding,
    )
}