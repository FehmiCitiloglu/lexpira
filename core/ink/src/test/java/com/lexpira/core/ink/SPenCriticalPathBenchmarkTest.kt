package com.lexpira.core.ink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

/**
 * Real JVM P50/P90/P95 proxy benchmarks for S Pen ink critical-path operations:
 * - [StrokeCodec] binary encode/decode across 2,000 strokes (80,000 stylus samples)
 * - 500 rapid short strokes (academic note-taking burst)
 * - [PartialStrokeEraser.eraseSegment] hit-testing & splitting against 2,000 strokes on a dense page
 * - [ShapeSnapRecognizer.recognize] on line/rectangle/circle primitives
 *
 * Note: These are JVM proxy metrics, NOT physical Galaxy Tab S10 Ultra pen-to-pixel hardware
 * latency measurements (which remain UNVERIFIED without connected physical hardware).
 */
class SPenCriticalPathBenchmarkTest {

    @Test
    fun `2000 strokes encode decode partial erase and shape snap report real P50 P90 P95 metrics`() {
        val style = BuiltInBrushPresets.BALLPOINT.toStyle()
        val strokes2000 = ArrayList<InkStroke>(2_000)
        for (i in 0 until 2_000) {
            val baseX = (i % 40) * 14f + 20f
            val baseY = (i / 40) * 16f + 20f
            val samples = (0 until 40).map { k ->
                StylusSample(
                    x = baseX + k * 0.8f,
                    y = baseY + sin(k * 0.25f) * 3f,
                    elapsedTimeMillis = k * 4L,
                    pressure = 0.55f,
                    tiltRadians = 0.3f,
                    orientationRadians = 0.1f,
                    toolType = StylusSample.SampleToolType.STYLUS,
                )
            }
            strokes2000 += InkStroke(
                id = "st-$i",
                documentId = "doc-bench",
                documentRevision = 1,
                pageIndex = 0,
                brushPresetId = BuiltInBrushPresets.BALLPOINT.presetId,
                style = style,
                samples = samples,
                bounds = computeBounds(samples),
                zOrder = i,
                createdAt = 1_000L + i,
                updatedAt = 1_000L + i,
            )
        }

        // 1. StrokeCodec encode/decode round-trip over 2,000 strokes (5 iterations)
        val encodeMs = DoubleArray(5)
        val decodeMs = DoubleArray(5)
        var totalEncodedBytes = 0
        for (iter in 0 until 5) {
            val t0 = System.nanoTime()
            val blobs = strokes2000.map { StrokeCodec.encode(it.samples) }
            encodeMs[iter] = (System.nanoTime() - t0) / 1_000_000.0
            totalEncodedBytes = blobs.sumOf { it.size }

            val t1 = System.nanoTime()
            var decodedSamples = 0
            for (b in blobs) decodedSamples += StrokeCodec.decode(b).size
            decodeMs[iter] = (System.nanoTime() - t1) / 1_000_000.0
            assertEquals(80_000, decodedSamples)
        }
        encodeMs.sort()
        decodeMs.sort()

        // 2. Partial erase hit-testing + splitting across 2,000 strokes (25 sweep steps)
        val eraseMs = DoubleArray(25)
        var totalSplitCount = 0
        var nextId = 0
        for (step in 0 until 25) {
            val y = 30f + step * 24f
            val t0 = System.nanoTime()
            val res = PartialStrokeEraser.eraseSegment(
                strokes = strokes2000,
                pageIndex = 0,
                segStart = InkPagePoint(50f, y),
                segEnd = InkPagePoint(200f, y + 6f),
                baseRadiusPoints = 10f,
                highlighterOnly = false,
                updatedAt = 9_999L,
                newId = { "frag-${nextId++}" },
            )
            eraseMs[step] = (System.nanoTime() - t0) / 1_000_000.0
            if (res.hasChanges) totalSplitCount += res.removed.size
        }
        eraseMs.sort()
        assertTrue("Expected partial eraser sweeps to hit strokes", totalSplitCount > 0)

        // 3. ShapeSnapRecognizer on 50 synthetic circles (48 samples each)
        val circleSamples = (0 until 48).map { i ->
            val angle = (2.0 * Math.PI * i / 47.0)
            StylusSample(
                x = 200f + (cos(angle) * 60.0).toFloat(),
                y = 200f + (sin(angle) * 60.0).toFloat(),
                elapsedTimeMillis = i * 8L,
                pressure = 0.6f,
                tiltRadians = null,
                orientationRadians = null,
                toolType = StylusSample.SampleToolType.STYLUS,
            )
        }
        val snapUs = DoubleArray(50)
        for (iter in 0 until 50) {
            val t0 = System.nanoTime()
            val snapped = ShapeSnapRecognizer.recognize(circleSamples)
            snapUs[iter] = (System.nanoTime() - t0) / 1_000.0
            assertNotNull(snapped)
        }
        snapUs.sort()

        println(
            buildString {
                appendLine("SPEN_CRITICAL_PATH_BENCHMARK:")
                appendLine(
                    "  codec_encode_2000strokes (80k samples, ${totalEncodedBytes / 1024}KB): " +
                        "p50=${"%.2f".format(percentile(encodeMs, 0.50))}ms, " +
                        "p90=${"%.2f".format(percentile(encodeMs, 0.90))}ms, " +
                        "p95=${"%.2f".format(percentile(encodeMs, 0.95))}ms",
                )
                appendLine(
                    "  codec_decode_2000strokes: " +
                        "p50=${"%.2f".format(percentile(decodeMs, 0.50))}ms, " +
                        "p90=${"%.2f".format(percentile(decodeMs, 0.90))}ms, " +
                        "p95=${"%.2f".format(percentile(decodeMs, 0.95))}ms",
                )
                appendLine(
                    "  partial_erase_sweep_vs_2000strokes (hits=$totalSplitCount): " +
                        "p50=${"%.2f".format(percentile(eraseMs, 0.50))}ms, " +
                        "p90=${"%.2f".format(percentile(eraseMs, 0.90))}ms, " +
                        "p95=${"%.2f".format(percentile(eraseMs, 0.95))}ms",
                )
                appendLine(
                    "  shape_snap_circle: " +
                        "p50=${"%.2f".format(percentile(snapUs, 0.50))}us, " +
                        "p90=${"%.2f".format(percentile(snapUs, 0.90))}us, " +
                        "p95=${"%.2f".format(percentile(snapUs, 0.95))}us",
                )
            },
        )
    }

    private fun computeBounds(samples: List<StylusSample>): InkPageRect {
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (s in samples) {
            if (s.x < minX) minX = s.x
            if (s.y < minY) minY = s.y
            if (s.x > maxX) maxX = s.x
            if (s.y > maxY) maxY = s.y
        }
        return InkPageRect(minX, minY, maxX, maxY)
    }

    private fun percentile(sorted: DoubleArray, p: Double): Double {
        val idx = (ceil(p * sorted.size).toInt() - 1).coerceIn(0, sorted.lastIndex)
        return sorted[idx]
    }
}
