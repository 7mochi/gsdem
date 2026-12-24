package io.github.nanamochi.gsdem.dem.protocol.encode

import io.github.nanamochi.gsdem.dem.MalformedMessageException
import io.github.nanamochi.gsdem.dem.binary.BinaryWriter
import io.github.nanamochi.gsdem.dem.message.SvcSpawnBaseline
import io.github.nanamochi.gsdem.dem.message.types.EntityPacket
import io.github.nanamochi.gsdem.dem.message.types.EntityUpdate
import io.github.nanamochi.gsdem.dem.protocol.EncodeContext

fun BinaryWriter.writeEntities(
    packet: EntityPacket,
    full: Boolean,
    context: EncodeContext,
    alwaysBaselineBit: Boolean = false,
    offsetBit: Boolean = true,
) {
    writeUShort(packet.declaredCount)
    if (!full) writeUByte(packet.deltaFrom ?: 0)

    var numbase = 0
    for (update in packet.updates) {
        val step = update.number - numbase
        if (full) {
            if (step == 1) {
                writeBit(true)
            } else {
                writeBit(false)
                writeNumber(update.number, step)
            }
            writeBit(update.custom)
            writeBaselineBits(update, context, alwaysBaselineBit)
            if (offsetBit && update.newBaseline == null) {
                if (update.offset != 0) {
                    writeBit(true)
                    writeBits(update.offset.toLong() and 0x3FL, 6)
                } else {
                    writeBit(false)
                }
            }
        } else {
            writeBit(update.remove)
            writeNumber(update.number, step)
            if (!update.remove) {
                writeBit(update.custom)
                if (context.instancedBaselines > 0 || alwaysBaselineBit) {
                    if (update.newBaseline != null) {
                        writeBit(true)
                        writeBits(update.newBaseline.toLong() and 0x3FL, 6)
                    } else {
                        writeBit(false)
                    }
                }
            }
        }

        if (!update.remove) {
            val schema =
                update.schema
                    ?: throw MalformedMessageException(
                        "entity ${update.number} has no delta schema"
                    )
            val delta =
                update.delta
                    ?: throw MalformedMessageException(
                        "entity ${update.number} has no delta update"
                    )
            writeDelta(schema, delta, context)
        }
        numbase = update.number
    }

    writeBits(0, 16)
}

private fun BinaryWriter.writeNumber(number: Int, step: Int) {
    if (step in 0..63) {
        writeBit(false)
        writeBits(step.toLong(), 6)
    } else {
        writeBit(true)
        writeBits(number.toLong() and 0x7FFL, 11)
    }
}

private fun BinaryWriter.writeBaselineBits(
    update: EntityUpdate,
    context: EncodeContext,
    alwaysBaselineBit: Boolean,
) {
    if (context.instancedBaselines <= 0 && !alwaysBaselineBit) return

    if (update.newBaseline != null) {
        writeBit(true)
        writeBits(update.newBaseline.toLong() and 0x3FL, 6)
    } else {
        writeBit(false)
    }
}

fun BinaryWriter.writeBaseline(
    baseline: SvcSpawnBaseline,
    context: EncodeContext,
) {
    for ((number, entityType, schema, delta) in baseline.entities) {
        writeBits(number.toLong() and 0x7FFL, 11)
        writeBits(entityType.toLong() and 0x3L, 2)
        writeDelta(schema, delta, context)
    }
    writeBits(0xFFFF, 16)

    if (baseline.instanced.size > 63) {
        throw MalformedMessageException(
            "instanced baseline count ${baseline.instanced.size} exceeds 63"
        )
    }
    writeBits(baseline.instanced.size.toLong(), 6)
    val schema = context.requireSchema("entity_state_t")
    for (delta in baseline.instanced) writeDelta(schema, delta, context)
}
