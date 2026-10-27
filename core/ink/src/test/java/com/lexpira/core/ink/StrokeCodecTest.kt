package com.lexpira.core.ink

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure-JVM tests for [StrokeCodec] binary round-trips and validation. */
class StrokeCodecTest {

    private fun sample(
        x: Float,
        y: Float,
        pressure: Float? = null,
        tilt: Float? = null,
        orientation: Float? = null,
        t: Long = 0L,
        tool: StylusSample.SampleToolType = StylusSample.SampleToolType.STYLUS,
    ) = StylusSample(x, y, pressure, tilt, orientation, t, tool)

    @Test
    fun roundTripsSampleWithAllAxesPresent() {
        val s = sample(
            x = 12.5f, y = -3.25f, pressure = 0.75f, tilt = 1.1f, orientation = -0.5f,
            t = 123456789L, tool = StylusSample.SampleToolType.STYLUS,
        )
        assertEquals(listOf(s), StrokeCodec.decode(StrokeCodec.encode(listOf(s))))
    }

    @Test
    fun nullAxesRoundTripAsNullAndAreNeverInvented() {
        val noAxes = sample(x = 1f, y = 2f, t = 5L)
        val pressureOnly = sample(x = 3f, y = 4f, pressure = 0.5f)
        val tiltOnly = sample(x = 5f, y = 6f, tilt = 0.25f)
        val orientationOnly = sample(x = 7f, y = 8f, orientation = 2f)

        val decoded = StrokeCodec.decode(
            StrokeCodec.encode(listOf(noAxes, pressureOnly, tiltOnly, orientationOnly)),
        )

        assertEquals(listOf(noAxes, pressureOnly, tiltOnly, orientationOnly), decoded)
        assertNull(decoded[0].pressure)
        assertNull(decoded[0].tiltRadians)
        assertNull(decoded[0].orientationRadians)
        assertNull(decoded[1].tiltRadians)
        assertNull(decoded[1].orientationRadians)
        assertNull(decoded[2].pressure)
        assertNull(decoded[3].pressure)
        assertNull(decoded[3].tiltRadians)
    }

    @Test
    fun everyToolTypeRoundTrips() {
        val samples = StylusSample.SampleToolType.entries.mapIndexed { i, tool ->
            sample(x = i.toFloat(), y = 0f, pressure = 0.1f * i, t = i.toLong(), tool = tool)
        }
        assertEquals(samples, StrokeCodec.decode(StrokeCodec.encode(samples)))
    }

    @Test
    fun emptyListRoundTripsAndFieldValuesSurvive() {
        assertEquals(emptyList<StylusSample>(), StrokeCodec.decode(StrokeCodec.encode(emptyList())))

        // Negative coordinates, large elapsed times and 0.0/-0.0 pressure values survive.
        val samples = listOf(
            sample(x = -1000.5f, y = -0.001f, pressure = 0f, t = Long.MAX_VALUE),
            sample(x = 0f, y = 1e10f, tilt = 0f, orientation = 0f, t = Long.MIN_VALUE + 1),
        )
        assertEquals(samples, StrokeCodec.decode(StrokeCodec.encode(samples)))
    }

    @Test
    fun badMagicAndUnsupportedVersionThrowAndFailValidation() {
        val badMagic = StrokeCodec.encode(listOf(sample(1f, 2f)))
        badMagic[0] = 0x00 // corrupt magic "LXIS"
        assertFalse(StrokeCodec.isValid(badMagic))
        assertThrows(IllegalArgumentException::class.java) { StrokeCodec.decode(badMagic) }

        val badVersion = StrokeCodec.encode(listOf(sample(1f, 2f)))
        badVersion[4] = 99 // version byte follows the 4-byte magic
        assertFalse(StrokeCodec.isValid(badVersion))
        assertThrows(IllegalArgumentException::class.java) { StrokeCodec.decode(badVersion) }
    }

    @Test
    fun corruptPayloadsAndUnreasonableCountsAreRejected() {
        val bytes = StrokeCodec.encode(listOf(sample(1f, 2f, pressure = 0.5f)))
        val truncated = bytes.copyOfRange(0, bytes.size - 3) // cuts mid-payload
        assertFalse(StrokeCodec.isValid(truncated))
        assertFalse(StrokeCodec.isValid(ByteArray(0)))
        assertTrue(StrokeCodec.isValid(bytes))

        fun headerWithCount(count: Int): ByteArray {
            val out = ByteArrayOutputStream()
            DataOutputStream(out).use { data ->
                data.writeInt(StrokeCodec.MAGIC)
                data.writeByte(StrokeCodec.VERSION.toInt())
                data.writeInt(count)
            }
            return out.toByteArray()
        }
        assertFalse(StrokeCodec.isValid(headerWithCount(-1)))
        assertFalse(StrokeCodec.isValid(headerWithCount(Int.MAX_VALUE)))
        assertThrows(IllegalArgumentException::class.java) {
            StrokeCodec.decode(headerWithCount(-5))
        }
    }
}