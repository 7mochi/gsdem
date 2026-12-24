package io.github.nanamochi.gsdem.dem.protocol.encode

import io.github.nanamochi.gsdem.dem.MalformedMessageException
import io.github.nanamochi.gsdem.dem.binary.BinaryWriter
import io.github.nanamochi.gsdem.dem.message.SvcEventReliable
import io.github.nanamochi.gsdem.dem.message.types.DeltaSchema
import io.github.nanamochi.gsdem.dem.message.types.EventEntry
import io.github.nanamochi.gsdem.dem.protocol.EncodeContext

fun BinaryWriter.writeEvents(entries: List<EventEntry>, context: EncodeContext) {
    if (entries.size > 31) {
        throw MalformedMessageException("svc_event entry count ${entries.size} exceeds 31")
    }
    writeBits(entries.size.toLong(), 5)

    var schema: DeltaSchema? = null
    for ((index, packetIndex, args, fireTime) in entries) {
        writeBits(index.toLong() and 0x3FFL, 10)
        if (packetIndex != null) {
            writeBit(true)
            writeBits(packetIndex.toLong() and 0x7FFL, 11)
            if (args != null) {
                writeBit(true)
                val current = schema ?: context.requireSchema("event_t").also { schema = it }
                writeDelta(current, args, context)
            } else {
                writeBit(false)
            }
        } else {
            writeBit(false)
        }

        if (fireTime != null) {
            writeBit(true)
            writeBits(fireTime.toLong() and 0xFFFFL, 16)
        } else {
            writeBit(false)
        }
    }
}

fun BinaryWriter.writeReliableEvent(
    event: SvcEventReliable,
    context: EncodeContext,
) {
    writeBits(event.index.toLong() and 0x3FFL, 10)
    val schema = context.requireSchema("event_t")
    writeDelta(schema, event.args, context)
    if (event.delay != null) {
        writeBit(true)
        writeBits(event.delay.toLong() and 0xFFFFL, 16)
    } else {
        writeBit(false)
    }
}
