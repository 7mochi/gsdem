package io.github.nanamochi.gsdem.dem.protocol.encode

import io.github.nanamochi.gsdem.dem.MalformedMessageException
import io.github.nanamochi.gsdem.dem.binary.BinaryWriter
import io.github.nanamochi.gsdem.dem.message.types.DeltaField
import io.github.nanamochi.gsdem.dem.message.types.DeltaKind
import io.github.nanamochi.gsdem.dem.message.types.DeltaSchema
import io.github.nanamochi.gsdem.dem.message.types.DeltaUpdate
import io.github.nanamochi.gsdem.dem.message.types.OriginCoord
import io.github.nanamochi.gsdem.dem.message.types.RawValue
import io.github.nanamochi.gsdem.dem.message.types.SignMagnitude
import io.github.nanamochi.gsdem.dem.protocol.EncodeContext

/** Sign bit followed by [count] - 1 magnitude bits. */
fun BinaryWriter.writeSBits(value: SignMagnitude, count: Int) {
    writeBit(value.negative)
    if (count > 0) writeBits(value.magnitude, count - 1)
}

fun BinaryWriter.writeRaw32(bits: Int) {
    writeUInt(bits.toLong() and 0xFFFF_FFFFL)
}

fun BinaryWriter.writeDelta(schema: DeltaSchema, update: DeltaUpdate, context: EncodeContext) {
    writeBits(update.maskLen.toLong(), 3)
    for (i in 0 until update.maskLen) {
        writeBits(update.mask[i].toLong() and 0xFFL, 8)
    }

    for ((index, raw) in update.values.sortedBy { it.first }) {
        val field =
            schema.fields.getOrNull(index)
                ?: throw MalformedMessageException(
                    "delta \"${schema.nameLossy()}\" has no field index $index"
                )
        writeValue(field, raw)
    }
}

private fun BinaryWriter.writeValue(field: DeltaField, raw: RawValue) {
    when (raw) {
        is RawValue.Text -> writeBitString(raw.bytes)
        is RawValue.TimeWindow -> {
            val width = if (field.kind == DeltaKind.TimeWindow8) 8 else field.bits
            writeSBits(raw.offset, width)
        }
        is RawValue.Unsigned -> writeBits(raw.value, field.bits)
        is RawValue.Signed -> writeSBits(raw.value, field.bits)
    }
}

fun BinaryWriter.writeBitBytes(bytes: ByteArray) {
    for (byte in bytes) {
        writeBits(byte.toLong() and 0xFFL, 8)
    }
}

fun BinaryWriter.writeBitCoord(coord: OriginCoord) {
    val hasInt = coord.int != null
    val hasFrac = coord.frac != null
    writeBit(hasInt)
    writeBit(hasFrac)
    if (!hasInt && !hasFrac) return

    writeBit(coord.negative)
    coord.int?.let { writeBits(it.toLong() and 0xFFFL, 12) }
    coord.frac?.let { writeBits(it.toLong() and 0x7L, 3) }
}
