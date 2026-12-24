package io.github.nanamochi.gsdem.dem.protocol.decode

import io.github.nanamochi.gsdem.dem.MalformedMessageException
import io.github.nanamochi.gsdem.dem.binary.BinaryReader
import io.github.nanamochi.gsdem.dem.message.LegacySvcResourceList
import io.github.nanamochi.gsdem.dem.message.NetMessage
import io.github.nanamochi.gsdem.dem.message.SvcResourceList
import io.github.nanamochi.gsdem.dem.message.types.Resource
import io.github.nanamochi.gsdem.dem.message.types.ResourceType

fun readResources(reader: BinaryReader): NetMessage {
    val count = reader.readBits(12).toInt()
    val resources = ArrayList<Resource>(count)
    repeat(count) {
        val kind = reader.readBits(4).toInt()
        val name = reader.readBitString()
        val index = reader.readBits(12).toInt()
        val downloadSize = reader.readBits(24)
        val flags = reader.readBits(3).toInt()

        val md5 = if (flags and 4 != 0) readBitBytes(reader, 16) else null
        val reserved = if (reader.readBit()) readBitBytes(reader, 32) else null

        resources.add(
            Resource(ResourceType.from(kind), name, index, downloadSize, flags, md5, reserved)
        )
    }

    val consistency =
        if (reader.readBit()) {
            val entries = mutableListOf<Pair<Boolean, Int>>()
            while (reader.readBit()) {
                val short = reader.readBit()
                entries.add(short to reader.readBits(if (short) 5 else 10).toInt())
                if (entries.size > 4096) {
                    throw MalformedMessageException(
                        "consistency entry count ${entries.size} exceeds limit 4096"
                    )
                }
            }
            entries
        } else {
            null
        }

    return SvcResourceList(resources, consistency)
}

private fun readBitBytes(reader: BinaryReader, count: Int): ByteArray =
    ByteArray(count) { reader.readBits(8).toInt().toByte() }

fun readResourceListV27(reader: BinaryReader): LegacySvcResourceList {
    var total = 0
    var start = 0
    var end = 0
    val resources = mutableListOf<Resource>()
    val raw = reader.captureBytes {
        total = reader.readUShort()
        start = reader.readUShort()
        end = reader.readUShort()
        val count = if (end > start) end - start else 0
        repeat(count) {
            val kind = ResourceType.from(reader.readUByte())
            val name = reader.readString()
            val index = reader.readUShort()
            val downloadSize = reader.readUInt()
            val flags = reader.readUByte()
            val md5 = if (flags and 4 != 0) reader.readBytes(16) else null
            resources.add(
                Resource(
                    kind,
                    name,
                    index,
                    downloadSize,
                    flags,
                    md5,
                    extraInfo = null,
                )
            )
        }
    }
    return LegacySvcResourceList(raw, total, start, end, resources)
}
