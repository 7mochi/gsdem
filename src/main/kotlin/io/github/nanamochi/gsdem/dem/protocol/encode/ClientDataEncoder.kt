package io.github.nanamochi.gsdem.dem.protocol.encode

import io.github.nanamochi.gsdem.dem.binary.BinaryWriter
import io.github.nanamochi.gsdem.dem.message.SvcClientData
import io.github.nanamochi.gsdem.dem.message.types.DeltaSchema
import io.github.nanamochi.gsdem.dem.protocol.EncodeContext

fun BinaryWriter.writeClientData(
    data: SvcClientData,
    context: EncodeContext,
    weaponSlotBits: Int,
) {
    if (data.client == null) return

    if (data.deltaFrom != null) {
        writeBit(true)
        writeBits(data.deltaFrom.toLong() and 0xFFL, 8)
    } else {
        writeBit(false)
    }

    val clientSchema = context.requireSchema("clientdata_t")
    writeDelta(clientSchema, data.client, context)

    var weaponSchema: DeltaSchema? = null
    for ((slot, delta) in data.weapons) {
        writeBit(true)
        writeBits(slot.toLong() and ((1L shl weaponSlotBits) - 1), weaponSlotBits)
        val current =
            weaponSchema ?: context.requireSchema("weapon_data_t").also { weaponSchema = it }
        writeDelta(current, delta, context)
    }
    writeBit(false)
}
