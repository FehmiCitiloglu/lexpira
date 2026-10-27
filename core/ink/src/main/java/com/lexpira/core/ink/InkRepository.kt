package com.lexpira.core.ink

import kotlinx.coroutines.flow.Flow

/**
 * Durable annotation storage. Writes are batched per stroke (never per pointer event)
 * and transactional where several rows change together. The source PDF is never
 * touched — annotations live in Lexpira's own editable sidecar representation.
 */
interface InkRepository {

    fun strokesForDocument(documentId: String): Flow<List<InkStroke>>

    suspend fun strokesForPage(documentId: String, pageIndex: Int): List<InkStroke>

    suspend fun saveStrokes(strokes: List<InkStroke>)

    suspend fun deleteStrokes(documentId: String, strokeIds: List<String>)

    suspend fun strokeCount(documentId: String): Int

    fun brushPresets(): Flow<List<BrushSpec>>

    suspend fun saveBrushPreset(preset: BrushSpec)

    suspend fun deleteBrushPreset(presetId: String)
}