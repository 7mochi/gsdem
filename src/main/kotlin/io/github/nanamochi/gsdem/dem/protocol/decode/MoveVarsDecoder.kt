package io.github.nanamochi.gsdem.dem.protocol.decode

import io.github.nanamochi.gsdem.dem.binary.BinaryReader
import io.github.nanamochi.gsdem.dem.message.SvcNewMovevars

fun readMoveVarsV27(reader: BinaryReader): SvcNewMovevars =
    SvcNewMovevars(
        reader.captureBytes {
            repeat(14) { reader.readUInt() }
        },
    )

fun readMoveVarsV35(reader: BinaryReader): SvcNewMovevars =
    SvcNewMovevars(
        reader.captureBytes {
            repeat(16) { reader.readUInt() }
            reader.readString()
        },
    )

fun readMoveVarsV38(reader: BinaryReader): ByteArray = reader.captureBytes {
    reader.readUByte()
    repeat(16) { reader.readUInt() }
    reader.readString()
}

fun readMoveVarsV41(reader: BinaryReader): ByteArray = reader.captureBytes {
    reader.readBytes(16 * 4 + 1 + 2 * 4 + 6 * 4)
    reader.readString()
}
