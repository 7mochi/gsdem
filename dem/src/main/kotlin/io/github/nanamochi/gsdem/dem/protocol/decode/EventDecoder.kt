package io.github.nanamochi.gsdem.dem.protocol.decode

import io.github.nanamochi.gsdem.dem.binary.BinaryReader
import io.github.nanamochi.gsdem.dem.message.SvcEventReliable
import io.github.nanamochi.gsdem.dem.message.types.DeltaSchema
import io.github.nanamochi.gsdem.dem.message.types.DeltaUpdate
import io.github.nanamochi.gsdem.dem.message.types.DemoState
import io.github.nanamochi.gsdem.dem.message.types.EventEntry

fun readEvents(reader: BinaryReader, context: DemoState): List<EventEntry> {
    val count = reader.readBits(5).toInt()
    val out = ArrayList<EventEntry>(count)
    var schema: DeltaSchema? = null

    repeat(count) {
        val index = reader.readBits(10).toInt()
        var packetIndex: Int? = null
        var args: DeltaUpdate? = null
        if (reader.readBit()) {
            packetIndex = reader.readBits(11).toInt()
            if (reader.readBit()) {
                val current = schema ?: context.requireSchema("event_t").also { schema = it }
                args = parseDelta(reader, current, context.timeBits)
            }
        }

        val fireTime = if (reader.readBit()) reader.readBits(16).toInt() else null
        out.add(EventEntry(index, packetIndex, args, fireTime))
    }

    return out
}

fun readReliableEventV41(reader: BinaryReader, context: DemoState): SvcEventReliable {
    val index = reader.readBits(10).toInt()
    val schema = context.requireSchema("event_t")
    val args = parseDelta(reader, schema, context.timeBits)
    val delay = if (reader.readBit()) reader.readBits(16).toInt() else null
    return SvcEventReliable(index, args, delay)
}
