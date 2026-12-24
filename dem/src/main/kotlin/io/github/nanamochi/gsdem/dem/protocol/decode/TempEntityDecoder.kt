package io.github.nanamochi.gsdem.dem.protocol.decode

import io.github.nanamochi.gsdem.dem.MalformedMessageException
import io.github.nanamochi.gsdem.dem.binary.BinaryReader
import io.github.nanamochi.gsdem.dem.message.NetMessage
import io.github.nanamochi.gsdem.dem.message.SvcTempEntity

/**
 * Byte length of each temp-entity body. -2 marks unknown types and -1 marks the two variable-length
 * types. TE_PLAYERSPRITES (121) uses a fixed length of 5 bytes.
 */
private val TE_LENGTH: IntArray =
    IntArray(128) { -2 }
        .apply {
            listOf(
                    0 to 24,
                    1 to 20,
                    2 to 6,
                    3 to 11,
                    4 to 6,
                    5 to 10,
                    6 to 12,
                    7 to 17,
                    8 to 16,
                    9 to 6,
                    10 to 6,
                    11 to 6,
                    12 to 8,
                    13 to -1,
                    14 to 9,
                    15 to 19,
                    17 to 10,
                    18 to 16,
                    19 to 24,
                    20 to 24,
                    21 to 24,
                    22 to 10,
                    23 to 11,
                    24 to 16,
                    25 to 19,
                    27 to 12,
                    28 to 16,
                    29 to -1,
                    30 to 17,
                    31 to 17,
                    99 to 2,
                    100 to 10,
                    101 to 14,
                    102 to 12,
                    103 to 14,
                    104 to 9,
                    105 to 5,
                    106 to 17,
                    107 to 13,
                    108 to 24,
                    109 to 9,
                    110 to 17,
                    111 to 7,
                    112 to 10,
                    113 to 19,
                    114 to 19,
                    115 to 12,
                    116 to 7,
                    117 to 7,
                    118 to 9,
                    119 to 16,
                    120 to 18,
                )
                .forEach { (index, length) -> this[index] = length }
            this[121] = 5
            this[122] = 10
            this[123] = 13
            this[124] = 7
            this[125] = 1
            this[126] = 18
            this[127] = 15
        }

private const val TE_BSPDECAL = 13
private const val TE_TEXTMESSAGE = 29

fun readTempEntity(reader: BinaryReader): NetMessage {
    val kind = reader.readUByte()
    val start = reader.bytePosition

    val length = if (kind in TE_LENGTH.indices) TE_LENGTH[kind] else -2
    when (length) {
        -2 -> throw MalformedMessageException("temp entity type $kind has no known layout")
        -1 if kind == TE_BSPDECAL -> {
            reader.readBytes(8)
            if (reader.readUShort() != 0) {
                reader.readBytes(2)
            }
        }
        -1 if kind == TE_TEXTMESSAGE -> {
            reader.readBytes(5)
            val effect = reader.readUByte()
            reader.readBytes(14)
            if (effect == 2) {
                reader.readBytes(2)
            }
            reader.readString()
        }
        -1 -> error("unreachable")
        else -> reader.readBytes(length)
    }

    return SvcTempEntity(kind, reader.slice(start, reader.bytePosition))
}
