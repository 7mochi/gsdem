package io.github.nanamochi.gsdem.dem.binary

import kotlinx.io.Buffer
import kotlinx.io.bytestring.ByteString
import kotlinx.io.readByteArray
import kotlinx.io.writeFloatLe
import kotlinx.io.writeIntLe
import kotlinx.io.writeUByte
import kotlinx.io.writeUIntLe
import kotlinx.io.writeUShortLe

/**
 * Writes little-endian byte values and bit-packed fields into a buffer, using [bitOrder] for packed
 * fields. Byte writes pad the current byte with zeros first, and [toByteArray] pads the last byte
 * the same way.
 *
 * ```kotlin
 * val writer = BinaryWriter()
 * writer.writeUByte(11)
 * writer.writeInt(1234)
 * writer.writeBits(5, 3)
 * val bytes = writer.toByteArray() // 0b d2 04 00 00 05
 * ```
 *
 * @param bitOrder bit order for packed fields
 */
class BinaryWriter(private val bitOrder: BitOrder = BitOrder.LsbFirst) {
    private val buffer = Buffer()
    private var current = 0
    private var used = 0

    /** Writes the low [count] bits of [value] (0 to 32). */
    fun writeBits(value: Long, count: Int) {
        if (bitOrder == BitOrder.LsbFirst) {
            for (i in 0 until count) {
                append(((value ushr i) and 1L) != 0L)
            }
        } else {
            for (i in count - 1 downTo 0) {
                append(((value ushr i) and 1L) != 0L)
            }
        }
    }

    /** Writes one bit. */
    fun writeBit(value: Boolean) {
        append(value)
    }

    /** Writes a zero-terminated string bit by bit for delta string fields and resources. */
    fun writeBitString(bytes: ByteArray) {
        for (c in bytes) {
            writeBits(c.toLong() and 0xFF, 8)
        }
        writeBits(0, 8)
    }

    /** Writes a zero-terminated string bit by bit. */
    fun writeBitString(bytes: ByteString) {
        writeBitString(bytes.toByteArray())
    }

    /** Pads the current byte with zeros, then writes a zero-terminated string. */
    fun writeString(bytes: ByteArray) {
        flush()
        writeBitString(bytes)
    }

    /** Pads the current byte with zeros, then writes a zero-terminated string. */
    fun writeString(bytes: ByteString) {
        writeString(bytes.toByteArray())
    }

    /** Writes an unsigned byte. */
    fun writeUByte(value: Int) {
        flush()
        buffer.writeUByte(value.toUByte())
    }

    /** Writes a little-endian unsigned 16-bit value. */
    fun writeUShort(value: Int) {
        flush()
        buffer.writeUShortLe(value.toUShort())
    }

    /** Writes a little-endian unsigned 32-bit value. */
    fun writeUInt(value: Long) {
        flush()
        buffer.writeUIntLe(value.toUInt())
    }

    /** Writes a little-endian signed 32-bit value. */
    fun writeInt(value: Int) {
        flush()
        buffer.writeIntLe(value)
    }

    /** Writes a little-endian float. */
    fun writeFloat(value: Float) {
        flush()
        buffer.writeFloatLe(value)
    }

    /** Writes the bytes. */
    fun writeBytes(value: ByteArray) {
        flush()
        buffer.write(value)
    }

    /** Writes the bytes. */
    fun writeBytes(value: ByteString) {
        writeBytes(value.toByteArray())
    }

    /** Returns the written bytes, padding the last byte with zero bits. */
    fun toByteArray(): ByteArray {
        flush()

        return buffer.readByteArray()
    }

    private fun append(value: Boolean) {
        val bitIndex = if (bitOrder == BitOrder.LsbFirst) used else 7 - used
        if (value) current = current or (1 shl bitIndex)
        used++
        if (used == 8) flush()
    }

    /** Writes the current byte if it has any bits, then clears it. */
    private fun flush() {
        if (used == 0) return

        buffer.writeUByte(current.toUByte())
        current = 0
        used = 0
    }
}
