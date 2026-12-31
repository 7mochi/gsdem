package io.github.nanamochi.gsdem.dem.binary

import kotlinx.io.EOFException

/**
 * Reads little-endian byte values and bit-packed fields from a byte array, using [bitOrder] for
 * packed fields. [start] and [limit] choose the range to read, and byte reads start at the next
 * whole byte.
 *
 * ```kotlin
 * val reader = BinaryReader(byteArrayOf(0x0b, 0xd2.toByte(), 0x04, 0x00, 0x00, 0x05))
 * val opcode = reader.readUByte() // 11
 * val id = reader.readInt() // 1234
 * val flags = reader.readBits(3) // 5
 * ```
 *
 * @param bytes array to read
 * @param start first byte to read
 * @param limit byte after the last byte to read
 * @param bitOrder bit order for packed fields
 */
class BinaryReader(
    private val bytes: ByteArray,
    start: Int = 0,
    private val limit: Int = bytes.size,
    private val bitOrder: BitOrder = BitOrder.LsbFirst,
) {
    /** Read position, in bits from the start of the array. */
    var bitPosition: Int = start * 8
        private set

    /** Byte that contains the read position. */
    val bytePosition: Int
        get() = bitPosition / 8

    /** Same as [bytePosition]. */
    val position: Int
        get() = bytePosition

    /** True when no bits remain before [limit]. */
    val isEmpty: Boolean
        get() = bitsLeft == 0

    /** Moves the read position to byte [position]. */
    fun seek(position: Int) {
        bitPosition = position * 8
    }

    /** Reads [count] bits (0 to 32), throwing [EOFException] if the range ends first. */
    fun readBits(count: Int): Long {
        ensure(count)
        if (count == 0) return 0L

        val value = peekBitsAt(bitPosition, count)
        bitPosition += count

        return value
    }

    /** Reads one bit. */
    fun readBit(): Boolean = readBits(1) != 0L

    /** Reads [count] bits without moving the read position. */
    fun peekBits(count: Int): Long {
        ensure(count)

        return peekBitsAt(bitPosition, count)
    }

    /**
     * Reads 8-bit characters until a zero byte, which is consumed. Used for delta string fields.
     */
    fun readBitString(): ByteArray {
        val out = mutableListOf<Byte>()
        while (true) {
            val c = readBits(8).toInt() and 0xFF
            if (c == 0) return out.toByteArray()

            out.add(c.toByte())
        }
    }

    /** Reads an unsigned byte. */
    fun readUByte(): Int {
        val at = (bitPosition + 7) / 8
        bitPosition = at * 8
        ensure(8)

        val value = bytes[at].toInt() and 0xFF
        bitPosition += 8

        return value
    }

    /** Reads a little-endian unsigned 16-bit value. */
    fun readUShort(): Int {
        val at = (bitPosition + 7) / 8
        bitPosition = at * 8
        ensure(16)

        val value = (bytes[at].toInt() and 0xFF) or ((bytes[at + 1].toInt() and 0xFF) shl 8)
        bitPosition += 16

        return value
    }

    /** Reads a little-endian unsigned 32-bit value. */
    fun readUInt(): Long {
        val at = (bitPosition + 7) / 8
        bitPosition = at * 8
        ensure(32)

        val value =
            (bytes[at].toLong() and 0xFFL) or
                ((bytes[at + 1].toLong() and 0xFFL) shl 8) or
                ((bytes[at + 2].toLong() and 0xFFL) shl 16) or
                ((bytes[at + 3].toLong() and 0xFFL) shl 24)
        bitPosition += 32

        return value
    }

    /** Reads a little-endian signed 32-bit value. */
    fun readInt(): Int {
        val at = (bitPosition + 7) / 8
        bitPosition = at * 8
        ensure(32)

        val value =
            (bytes[at].toInt() and 0xFF) or
                ((bytes[at + 1].toInt() and 0xFF) shl 8) or
                ((bytes[at + 2].toInt() and 0xFF) shl 16) or
                (bytes[at + 3].toInt() shl 24)
        bitPosition += 32

        return value
    }

    /** Reads a little-endian float. */
    fun readFloat(): Float = Float.fromBits(readInt())

    /** Reads [count] bytes, throwing [EOFException] if the range ends first. */
    fun readBytes(count: Int): ByteArray {
        val at = (bitPosition + 7) / 8
        bitPosition = at * 8
        if (count.toLong() > remaining) {
            throw EOFException(
                "read of $count bytes at byte $position exceeds remaining $remaining",
            )
        }
        val value = bytes.copyOfRange(at, at + count)
        bitPosition += count * 8

        return value
    }

    /** Reads a zero-terminated string from the next whole byte. */
    fun readString(): ByteArray {
        bitPosition = ((bitPosition + 7) / 8) * 8

        return readBitString()
    }

    /** Returns a copy of the bytes from [start] until [end] in the source array. */
    fun slice(start: Int, end: Int): ByteArray = bytes.copyOfRange(start, end)

    /** Runs [block] and returns the bytes it read, always starting and ending on a whole byte. */
    fun captureBytes(block: () -> Unit): ByteArray {
        val start = (bitPosition + 7) / 8
        bitPosition = start * 8
        block()
        val end = (bitPosition + 7) / 8
        bitPosition = end * 8

        return slice(start, end)
    }

    private val bitsLeft: Int
        get() = limit * 8 - bitPosition

    private val remaining: Long
        get() = (limit - position).toLong()

    private fun ensure(count: Int) {
        if (count > bitsLeft) {
            throw EOFException("read of $count bits at bit $bitPosition past end ($limit bytes)")
        }
    }

    private fun peekBitsAt(position: Int, count: Int): Long {
        if (bitOrder == BitOrder.MsbFirst) {
            var value = 0L
            repeat(count) { offset ->
                val bit = position + offset
                val byte = bytes[bit / 8].toInt() and 0xFF
                value = (value shl 1) or ((byte ushr (7 - bit % 8)) and 1).toLong()
            }

            return value
        }

        var value = 0L
        var got = 0
        while (got < count) {
            val bit = position + got
            val byte = bytes[bit / 8].toInt() and 0xFF
            val shift = bit % 8
            val take = minOf(8 - shift, count - got)
            val mask = (1 shl take) - 1
            value = value or (((byte ushr shift) and mask).toLong() shl got)
            got += take
        }

        return value
    }
}
