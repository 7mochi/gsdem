package io.github.nanamochi.gsdem.dem.protocol.encode

import io.github.nanamochi.gsdem.dem.binary.BinaryWriter
import io.github.nanamochi.gsdem.dem.message.types.DeltaSchema

fun BinaryWriter.writeDescription(schema: DeltaSchema) {
    writeString(schema.name)
    writeBits(schema.fields.size.toLong(), 16)
    for ((name, flags, offset, size, bits, premultiplyRaw, postmultiplyRaw) in schema.fields) {
        writeBits(1, 3)
        writeBits(0x7F, 8)
        writeBits(flags.bits.toLong() and 0xFFFF_FFFFL, 32)
        writeBitString(name)
        writeBits(offset.toLong() and 0xFFFFL, 16)
        writeBits(size.toLong() and 0xFFL, 8)
        writeBits(bits.toLong() and 0xFFL, 8)
        writeBits(premultiplyRaw and 0xFFFF_FFFFL, 32)
        writeBits(postmultiplyRaw and 0xFFFF_FFFFL, 32)
    }
}
