package io.github.nanamochi.gsdem.dem.protocol.decode

import com.badlogic.gdx.math.Vector3
import io.github.nanamochi.gsdem.dem.MalformedMessageException
import io.github.nanamochi.gsdem.dem.binary.BinaryReader
import io.github.nanamochi.gsdem.dem.message.LegacySvcClientData
import io.github.nanamochi.gsdem.dem.message.SvcClientData
import io.github.nanamochi.gsdem.dem.message.types.DeltaSchema
import io.github.nanamochi.gsdem.dem.message.types.DeltaUpdate
import io.github.nanamochi.gsdem.dem.message.types.DemoState
import io.github.nanamochi.gsdem.dem.message.types.LegacyClientData

fun readClientData(
    reader: BinaryReader,
    context: DemoState,
    weaponSlotBits: Int,
): SvcClientData {
    if (context.hltv) return SvcClientData(null, null, emptyList())

    val deltaFrom = if (reader.readBit()) reader.readBits(8).toInt() else null

    val schema = context.requireSchema("clientdata_t")
    val client = parseDelta(reader, schema, context.timeBits)

    val weapons = mutableListOf<Pair<Int, DeltaUpdate>>()
    var weaponSchema: DeltaSchema? = null
    while (reader.readBit()) {
        val slot = reader.readBits(weaponSlotBits).toInt()
        val current =
            weaponSchema ?: context.requireSchema("weapon_data_t").also { weaponSchema = it }

        weapons.add(slot to parseDelta(reader, current, context.timeBits))
        if (weapons.size > 64) {
            throw MalformedMessageException("weapon data count ${weapons.size} exceeds limit 64")
        }
    }

    return SvcClientData(deltaFrom, client, weapons)
}

private fun BinaryReader.readChar(): Int = readUByte().toByte().toInt()

private fun BinaryReader.readSignedShort(): Int = readUShort().toShort().toInt()

private fun turnToDegrees(raw: Int): Float = (raw * (360.0 / 65536.0)).toFloat()

private class LegacyClientDataBuilder(val mask: Int) {
    var viewOfsZ: Float = 22f
    val punch = FloatArray(3)
    val velocity = FloatArray(3)
    var weapons: Long? = null
    var viewmodel: Int = 0
    var health: Int = 0

    fun build(): LegacyClientData =
        LegacyClientData(
            mask,
            viewOfsZ,
            Vector3(punch[0], punch[1], punch[2]),
            Vector3(velocity[0], velocity[1], velocity[2]),
            weapons,
            viewmodel,
            health,
        )
}

private fun BinaryReader.readLegacyClientDataFields(
    mask: Int,
    viewmodelBit: Int,
    extraFields: Boolean,
): LegacyClientDataBuilder {
    val state = LegacyClientDataBuilder(mask)

    if (mask and 1 != 0) state.viewOfsZ = readChar().toFloat()
    if (mask and 2 != 0) readChar()
    for (i in 0 until 3) {
        if (mask and (4 shl i) != 0) {
            state.punch[i] = turnToDegrees(readSignedShort())
        }
        if (mask and (0x20 shl i) != 0) {
            state.velocity[i] = (readChar() shl 4).toFloat()
        }
    }
    if (extraFields) {
        // Protocol 27 has an unconditional uint32 before the mask-selected weapons.
        readUInt()
    }
    if (mask and 0x100 != 0) state.weapons = readUInt()
    if (extraFields) {
        if (mask and 0x1000 != 0) readUByte()
        if (mask and 0x2000 != 0) readUByte()
    }
    if (mask and viewmodelBit != 0) state.viewmodel = readUShort()
    state.health = readUShort()

    return state
}

fun readClientDataV27(reader: BinaryReader): LegacySvcClientData {
    var state: LegacyClientData? = null
    val raw = reader.captureBytes {
        val mask = reader.readUShort()
        state = reader.readLegacyClientDataFields(mask, 0x4000, extraFields = true).build()
    }
    return LegacySvcClientData(raw, state)
}

fun readClientDataV35(reader: BinaryReader): LegacySvcClientData {
    var state: LegacyClientData? = null
    val raw = reader.captureBytes {
        val mask = reader.readUShort()
        state = reader.readLegacyClientDataFields(mask, 0x200, extraFields = false).build()
    }
    return LegacySvcClientData(raw, state)
}
