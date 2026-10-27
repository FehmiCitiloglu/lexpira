package com.lexpira.core.ink

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

/**
 * Binary codec for stroke sample lists — the durable, engine-independent source of
 * truth. Format v1 (little-endian via DataOutputStream):
 *
 * magic "LXIS" | version u8 | count i32 | per sample: x f32, y f32, elapsedMs i64,
 * flags u8 (bit0 pressure, bit1 tilt, bit2 orientation present; bits 4..7 toolType),
 * optional pressure f32, tilt f32, orientation f32.
 *
 * Nullable axes round-trip as absent — unknown values are never invented.
 */
object StrokeCodec {

    const val MAGIC = 0x4C584953 // "LXIS"
    const val VERSION: Byte = 1

    private const val FLAG_PRESSURE = 0x01
    private const val FLAG_TILT = 0x02
    private const val FLAG_ORIENTATION = 0x04

    fun encode(samples: List<StylusSample>): ByteArray {
        val out = ByteArrayOutputStream(samples.size * 16 + 16)
        DataOutputStream(out).use { data ->
            data.writeInt(MAGIC)
            data.writeByte(VERSION.toInt())
            data.writeInt(samples.size)
            for (s in samples) {
                data.writeFloat(s.x)
                data.writeFloat(s.y)
                data.writeLong(s.elapsedTimeMillis)
                var flags = (s.toolType.ordinal and 0x0F) shl 4
                if (s.pressure != null) flags = flags or FLAG_PRESSURE
                if (s.tiltRadians != null) flags = flags or FLAG_TILT
                if (s.orientationRadians != null) flags = flags or FLAG_ORIENTATION
                data.writeByte(flags)
                s.pressure?.let { data.writeFloat(it) }
                s.tiltRadians?.let { data.writeFloat(it) }
                s.orientationRadians?.let { data.writeFloat(it) }
            }
        }
        return out.toByteArray()
    }

    fun decode(bytes: ByteArray): List<StylusSample> {
        DataInputStream(ByteArrayInputStream(bytes)).use { data ->
            require(data.readInt() == MAGIC) { "Not a Lexpira stroke blob" }
            val version = data.readByte()
            require(version == VERSION) { "Unsupported stroke blob version $version" }
            val count = data.readInt()
            require(count >= 0 && count < MAX_SAMPLES) { "Unreasonable sample count $count" }
            val samples = ArrayList<StylusSample>(count)
            repeat(count) {
                val x = data.readFloat()
                val y = data.readFloat()
                val elapsed = data.readLong()
                val flags = data.readByte().toInt()
                val pressure = if (flags and FLAG_PRESSURE != 0) data.readFloat() else null
                val tilt = if (flags and FLAG_TILT != 0) data.readFloat() else null
                val orientation = if (flags and FLAG_ORIENTATION != 0) data.readFloat() else null
                val toolOrdinal = (flags shr 4) and 0x0F
                val tool = StylusSample.SampleToolType.entries.getOrElse(toolOrdinal) {
                    StylusSample.SampleToolType.UNKNOWN
                }
                samples += StylusSample(x, y, pressure, tilt, orientation, elapsed, tool)
            }
            return samples
        }
    }

    /** Cheap structural validation used before trusting persisted bytes. */
    fun isValid(bytes: ByteArray): Boolean = try {
        decode(bytes)
        true
    } catch (e: Exception) {
        false
    }

    private const val MAX_SAMPLES = 2_000_000
}