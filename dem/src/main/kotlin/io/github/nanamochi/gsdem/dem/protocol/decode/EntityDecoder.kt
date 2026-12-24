package io.github.nanamochi.gsdem.dem.protocol.decode

import io.github.nanamochi.gsdem.dem.MAX_PACKET_ENTITIES
import io.github.nanamochi.gsdem.dem.MalformedMessageException
import io.github.nanamochi.gsdem.dem.binary.BinaryReader
import io.github.nanamochi.gsdem.dem.message.LegacySvcDeltaPacketEntities
import io.github.nanamochi.gsdem.dem.message.LegacySvcPacketEntities
import io.github.nanamochi.gsdem.dem.message.LegacySvcSpawnBaseline
import io.github.nanamochi.gsdem.dem.message.LegacySvcSpawnStatic
import io.github.nanamochi.gsdem.dem.message.NetMessage
import io.github.nanamochi.gsdem.dem.message.SvcSpawnBaseline
import io.github.nanamochi.gsdem.dem.message.types.BaselineEntry
import io.github.nanamochi.gsdem.dem.message.types.Delta
import io.github.nanamochi.gsdem.dem.message.types.DeltaField
import io.github.nanamochi.gsdem.dem.message.types.DeltaKind
import io.github.nanamochi.gsdem.dem.message.types.DeltaSchema
import io.github.nanamochi.gsdem.dem.message.types.DeltaUpdate
import io.github.nanamochi.gsdem.dem.message.types.DemoState
import io.github.nanamochi.gsdem.dem.message.types.EntityPacket
import io.github.nanamochi.gsdem.dem.message.types.EntityUpdate
import io.github.nanamochi.gsdem.dem.message.types.LegacyBaselineState
import io.github.nanamochi.gsdem.dem.message.types.LegacySchemaTable
import io.github.nanamochi.gsdem.dem.message.types.RawValue
import io.github.nanamochi.gsdem.dem.message.types.SignMagnitude
import java.util.TreeMap

fun readEntities(
    reader: BinaryReader,
    context: DemoState,
    delta: Boolean,
    alwaysBaselineBit: Boolean = false,
    offsetBit: Boolean = true,
): EntityPacket {
    val declaredCount = reader.readUShort()
    val deltaFrom = if (delta) reader.readUByte() else null

    val full = !delta
    val updates = mutableListOf<EntityUpdate>()
    var numbase = 0

    while (reader.peekBits(16) != 0L) {
        val isDelta: Boolean
        val remove: Boolean
        if (full) {
            isDelta = reader.readBit()
            remove = false
        } else {
            isDelta = false
            remove = reader.readBit()
        }

        val number =
            if (isDelta) {
                numbase + 1
            } else if (reader.readBit()) {
                reader.readBits(11).toInt()
            } else {
                numbase + reader.readBits(6).toInt()
            }
        numbase = number
        if (number >= 2048) {
            throw MalformedMessageException("entity number count $number exceeds limit 2047")
        }

        var custom = false
        var newBaseline: Int? = null
        var offset = 0
        var schema: DeltaSchema? = null
        var updateDelta: DeltaUpdate? = null

        if (!remove) {
            custom = reader.readBit()
            if ((context.instancedBaselines > 0 || alwaysBaselineBit) && reader.readBit()) {
                newBaseline = reader.readBits(6).toInt()
            }
            if (full && offsetBit && newBaseline == null && reader.readBit()) {
                offset = reader.readBits(6).toInt()
            }

            schema = context.entitySchema(number, custom)
            updateDelta = parseDelta(reader, schema, context.timeBits)
        }

        updates.add(EntityUpdate(number, remove, custom, newBaseline, offset, schema, updateDelta))
        if (updates.size > 2 * MAX_PACKET_ENTITIES) {
            throw MalformedMessageException(
                "entity update count ${updates.size} exceeds limit ${2 * MAX_PACKET_ENTITIES}"
            )
        }
    }

    reader.readBits(16)
    return EntityPacket(declaredCount, deltaFrom, updates)
}

fun readBaseline(
    reader: BinaryReader,
    context: DemoState,
): SvcSpawnBaseline {
    val entities = mutableListOf<BaselineEntry>()
    while (reader.peekBits(16) != 0xFFFFL) {
        val number = reader.readBits(11).toInt()
        val entityType = reader.readBits(2).toInt()

        // ENTITY_NORMAL is 1 and ENTITY_BEAM is 2. Clearing bit 0 marks a custom entity
        val custom = entityType and 1 == 0
        val schema = context.entitySchema(number, custom)
        val delta = parseDelta(reader, schema, context.timeBits)

        entities.add(BaselineEntry(number, entityType, schema, delta))
        if (entities.size > 2048) {
            throw MalformedMessageException("baseline count ${entities.size} exceeds limit 2048")
        }
    }

    reader.readBits(16)

    val count = reader.readBits(6).toInt()
    val schema = context.requireSchema("entity_state_t")
    val instanced = List(count) { parseDelta(reader, schema, context.timeBits) }
    return SvcSpawnBaseline(entities, instanced)
}

private fun readByteBaselineFields(reader: BinaryReader, wide44: Boolean) {
    val field10 = reader.readUByte()
    reader.readUShort()
    reader.readUByte()
    reader.readUByte()
    if (field10 == 0) reader.readUShort() else reader.readUByte()
    reader.readUByte()
    if (wide44) reader.readUShort() else reader.readUByte()
    reader.readUByte()
    repeat(3) {
        reader.readUShort()
        reader.readUInt()
        reader.readUShort()
        reader.readUShort()
    }
    repeat(6) { reader.readUByte() }
}

private class LegacyDeltaBuilder(private val schema: DeltaSchema) {
    private val values = TreeMap<Int, RawValue>()

    fun putValue(name: String, value: RawValue) {
        val index = schema.fieldIndex(name) ?: return
        values[index] = value
    }

    fun putPhysical(name: String, value: Double) {
        val index = schema.fieldIndex(name) ?: return
        val field: DeltaField = schema.fields[index]
        values[index] = legacyPhysicalValue(field, value)
    }

    fun build(): DeltaUpdate =
        DeltaUpdate(0, IntArray(8), values.map { (index, raw) -> index to raw })
}

internal fun legacyPhysicalValue(field: DeltaField, value: Double): RawValue {
    val raw =
        if (field.kind == DeltaKind.Angle) {
            kotlin.math.round(value * (1L shl field.bits).toDouble() / 360.0).toLong()
        } else {
            var scaled = value
            val pre = field.premultiply()
            if (pre <= 0.9999 || pre >= 1.0001) scaled *= pre
            val post = field.postmultiply()
            if (post <= 0.9999 || post >= 1.0001) scaled /= post
            kotlin.math.round(scaled).toLong()
        }
    return if (field.signed || raw < 0) {
        RawValue.Signed(SignMagnitude(raw < 0, kotlin.math.abs(raw)))
    } else {
        RawValue.Unsigned(raw)
    }
}

/** Old engine time-window byte encoding: 100 Hz blocks with a 2.56 s wrap window. */
internal fun legacyTimeWindowValue(raw: Int, timeBits: Int): RawValue {
    val time = Float.fromBits(timeBits).toDouble()
    val centi = time * 100.0
    val whole = centi.toLong()
    val blockCenti = whole.toFloat() - (whole and 0xFFL).toFloat()
    val blockSeconds = (blockCenti.toDouble() / 100.0).toFloat()
    var candidate = blockSeconds + raw.toFloat() / 100.0f
    val limit = time + 0.1
    while (candidate.toDouble() > limit) {
        candidate = (candidate.toDouble() - 2.56).toFloat()
    }
    val offset = kotlin.math.round(time * 100.0 - candidate.toDouble() * 100.0).toLong()
    return RawValue.TimeWindow(SignMagnitude(offset < 0, kotlin.math.abs(offset)), timeBits)
}

private fun signedShortValue(reader: BinaryReader): RawValue {
    val value = reader.readUShort().toShort().toInt()
    return RawValue.Signed(SignMagnitude(value < 0, kotlin.math.abs(value).toLong()))
}

private fun signedByteValue(value: Int): RawValue {
    val signed = value.toByte().toInt()
    return RawValue.Signed(SignMagnitude(signed < 0, kotlin.math.abs(signed).toLong()))
}

private fun signedValue(value: Int): RawValue =
    RawValue.Signed(SignMagnitude(value < 0, kotlin.math.abs(value).toLong()))

private fun readBaselineTail(reader: BinaryReader, builder: LegacyDeltaBuilder) {
    val names =
        listOf(
            "rendermode",
            "renderamt",
            "rendercolor.r",
            "rendercolor.g",
            "rendercolor.b",
            "renderfx",
        )
    for (name in names) builder.putPhysical(name, reader.readUByte().toDouble())
}

private fun decodeBaselineV38(reader: BinaryReader, version: Int): LegacyBaselineState {
    val flag = reader.readUByte()
    val custom = flag != 0
    val schema = LegacySchemaTable.entity(version, custom)
    val builder = LegacyDeltaBuilder(schema)

    builder.putPhysical("modelindex", reader.readUShort().toDouble())
    builder.putPhysical("sequence", reader.readUByte().toDouble())
    builder.putPhysical("frame", reader.readUByte().toDouble())
    val scale = if (flag == 0) reader.readUShort() / 256.0 else reader.readUByte() * 0.1
    builder.putPhysical("scale", scale)
    builder.putPhysical("colormap", reader.readUShort().toDouble())
    builder.putPhysical("skin", reader.readUShort().toDouble())
    builder.putPhysical("solid", reader.readUByte().toDouble())
    for (index in 0 until 3) {
        builder.putPhysical("origin[$index]", reader.readUShort().toShort() / 8.0)
        val angle = Float.fromBits(reader.readUInt().toInt()).toDouble()
        builder.putPhysical("angles[$index]", angle)
        builder.putPhysical("mins[$index]", reader.readUShort().toShort() / 8.0)
        builder.putPhysical("maxs[$index]", reader.readUShort().toShort() / 8.0)
    }
    readBaselineTail(reader, builder)
    return LegacyBaselineState(custom, Delta().applyUpdate(schema, builder.build()))
}

private fun decodeBaselineByte(
    reader: BinaryReader,
    version: Int,
    wide44: Boolean,
): LegacyBaselineState {
    val flag = reader.readUByte()
    val custom = flag != 0
    val schema = LegacySchemaTable.entity(version, custom)
    val builder = LegacyDeltaBuilder(schema)

    builder.putPhysical("modelindex", reader.readUShort().toDouble())
    builder.putPhysical("sequence", reader.readUByte().toDouble())
    builder.putPhysical("frame", reader.readUByte().toDouble())
    val scale = if (flag == 0) reader.readUShort() / 256.0 else reader.readUByte() * 0.1
    builder.putPhysical("scale", scale)
    builder.putPhysical("colormap", reader.readUByte().toDouble())
    val skin = if (wide44) reader.readUShort() else reader.readUByte()
    builder.putPhysical("skin", skin.toDouble())
    builder.putPhysical("solid", reader.readUByte().toDouble())
    for (index in 0 until 3) {
        builder.putPhysical("origin[$index]", reader.readUShort().toShort() / 8.0)
        val angle = Float.fromBits(reader.readUInt().toInt()).toDouble()
        builder.putPhysical("angles[$index]", angle)
        builder.putPhysical("mins[$index]", reader.readUShort().toShort() / 8.0)
        builder.putPhysical("maxs[$index]", reader.readUShort().toShort() / 8.0)
    }
    readBaselineTail(reader, builder)
    return LegacyBaselineState(custom, Delta().applyUpdate(schema, builder.build()))
}

private fun decodeSpawnStaticV38(raw: ByteArray, version: Int): LegacySvcSpawnStatic =
    LegacySvcSpawnStatic(raw, decodeBaselineV38(BinaryReader(raw), version))

private fun decodeSpawnBaselineV38(raw: ByteArray, version: Int): LegacySvcSpawnBaseline {
    val reader = BinaryReader(raw)
    val number = reader.readUShort()
    return LegacySvcSpawnBaseline(raw, number, decodeBaselineV38(reader, version))
}

private fun decodeSpawnStaticByte(
    raw: ByteArray,
    version: Int,
    wide44: Boolean,
): LegacySvcSpawnStatic =
    LegacySvcSpawnStatic(raw, decodeBaselineByte(BinaryReader(raw), version, wide44))

private fun decodeSpawnBaselineByte(
    raw: ByteArray,
    version: Int,
    wide44: Boolean,
): LegacySvcSpawnBaseline {
    val reader = BinaryReader(raw)
    val number = reader.readUShort()
    return LegacySvcSpawnBaseline(
        raw,
        number,
        decodeBaselineByte(reader, version, wide44),
    )
}

fun readSpawnStaticV27(reader: BinaryReader, version: Int = 27): LegacySvcSpawnStatic {
    val raw = reader.captureBytes { readByteBaselineFields(reader, wide44 = false) }
    return decodeSpawnStaticByte(raw, version, wide44 = false)
}

fun readSpawnBaselineV27(reader: BinaryReader, version: Int = 27): LegacySvcSpawnBaseline {
    val raw = reader.captureBytes {
        reader.readUShort()
        readByteBaselineFields(reader, wide44 = false)
    }
    return decodeSpawnBaselineByte(raw, version, wide44 = false)
}

fun readSpawnStaticV35(reader: BinaryReader, version: Int = 35): LegacySvcSpawnStatic {
    val raw = reader.captureBytes { readByteBaselineFields(reader, wide44 = true) }
    return decodeSpawnStaticByte(raw, version, wide44 = true)
}

fun readSpawnBaselineV35(reader: BinaryReader, version: Int = 35): LegacySvcSpawnBaseline {
    val raw = reader.captureBytes {
        reader.readUShort()
        readByteBaselineFields(reader, wide44 = true)
    }
    return decodeSpawnBaselineByte(raw, version, wide44 = true)
}

private fun readByteCustomFields(
    reader: BinaryReader,
    mask: Int,
    builder: LegacyDeltaBuilder,
) {
    if (mask and 0x2 != 0) builder.putValue("origin[0]", signedShortValue(reader))
    if (mask and 0x4 != 0) builder.putValue("origin[1]", signedShortValue(reader))
    if (mask and 0x8 != 0) builder.putValue("origin[2]", signedShortValue(reader))
    if (mask and 0x20 != 0) builder.putValue("angles[0]", signedShortValue(reader))
    if (mask and 0x40 != 0) builder.putValue("angles[1]", signedShortValue(reader))
    if (mask and 0x80 != 0) builder.putValue("angles[2]", signedShortValue(reader))
    if (mask and 0x200 != 0) {
        builder.putValue("sequence", RawValue.Unsigned(reader.readUShort().toLong()))
        builder.putValue("skin", RawValue.Unsigned(reader.readUShort().toLong()))
    }
    if (mask and 0x400 != 0)
        builder.putValue("rendermode", RawValue.Unsigned(reader.readUByte().toLong()))
    if (mask and 0x800 != 0) {
        builder.putValue("modelindex", RawValue.Unsigned(reader.readUShort().toLong()))
    }
    if (mask and 0x1000 != 0)
        builder.putValue("scale", RawValue.Unsigned(reader.readUByte().toLong()))
    if (mask and 0x4000 != 0)
        builder.putValue("body", RawValue.Unsigned(reader.readUByte().toLong()))
    if (mask and 0x10000 != 0) {
        builder.putValue("rendercolor.r", RawValue.Unsigned(reader.readUByte().toLong()))
        builder.putValue("rendercolor.g", RawValue.Unsigned(reader.readUByte().toLong()))
        builder.putValue("rendercolor.b", RawValue.Unsigned(reader.readUByte().toLong()))
        builder.putValue("renderfx", RawValue.Unsigned(reader.readUByte().toLong()))
    }
    if (mask and 0x20000 != 0) {
        builder.putValue("renderamt", RawValue.Unsigned(reader.readUByte().toLong()))
    }
    if (mask and 0x80000 != 0)
        builder.putValue("frame", RawValue.Unsigned(reader.readUByte().toLong()))
    if (mask and 0x40000 != 0) {
        builder.putValue("animtime", RawValue.Unsigned(reader.readUByte().toLong()))
    }
}

private fun readByteNormalFields(
    reader: BinaryReader,
    mask: Int,
    extra: Int,
    wide80000: Boolean,
    builder: LegacyDeltaBuilder,
    timeBits: Int,
) {
    if (mask and 0x800 != 0) {
        builder.putValue("modelindex", RawValue.Unsigned(reader.readUShort().toLong()))
    }
    if (mask and 0x80 != 0)
        builder.putValue("frame", RawValue.Unsigned(reader.readUShort().toLong()))
    if (mask and 0x40 != 0)
        builder.putValue("movetype", RawValue.Unsigned(reader.readUByte().toLong()))
    if (mask and 0x40000 != 0) {
        builder.putValue("colormap", RawValue.Unsigned(reader.readUByte().toLong()))
    }
    if (mask and 0x80000 != 0) {
        val skin = if (wide80000) reader.readUShort().toLong() else reader.readUByte().toLong()
        builder.putValue("skin", RawValue.Unsigned(skin))
        builder.putValue("solid", RawValue.Unsigned(reader.readUByte().toLong()))
    }
    if (mask and 0x40000000 != 0) {
        builder.putValue("scale", RawValue.Unsigned(reader.readUShort().toLong()))
    }
    if (mask and 0x4000 != 0)
        builder.putValue("effects", RawValue.Unsigned(reader.readUByte().toLong()))
    if (mask and 0x2 != 0) builder.putValue("origin[0]", signedShortValue(reader))
    if (mask and 0x200 != 0)
        builder.putValue("angles[0]", RawValue.Unsigned(reader.readUShort().toLong()))
    if (mask and 0x4 != 0) builder.putValue("origin[1]", signedShortValue(reader))
    if (mask and 0x20 != 0)
        builder.putValue("angles[1]", RawValue.Unsigned(reader.readUShort().toLong()))
    if (mask and 0x8 != 0) builder.putValue("origin[2]", signedShortValue(reader))
    if (mask and 0x400 != 0)
        builder.putValue("angles[2]", RawValue.Unsigned(reader.readUShort().toLong()))
    if (mask and 0x1000 != 0) {
        builder.putValue("sequence", RawValue.Unsigned(reader.readUByte().toLong()))
        val rawTime = reader.readUByte()
        builder.putValue("animtime", legacyTimeWindowValue(rawTime, timeBits))
    }
    if (mask and 0x10000 != 0) {
        builder.putValue("framerate", signedByteValue(reader.readUByte()))
    }
    val componentBits =
        intArrayOf(
            0x1000000,
            0x2000000,
            0x4000000,
            0x8000000,
            0x10000000,
            0x20000000,
        )
    val componentNames =
        listOf(
            "controller[0]",
            "controller[1]",
            "controller[2]",
            "controller[3]",
            "blending[0]",
            "blending[1]",
        )
    for ((index, bit) in componentBits.withIndex()) {
        if (mask and bit != 0) {
            builder.putValue(componentNames[index], RawValue.Unsigned(reader.readUByte().toLong()))
        }
    }
    if (mask and 0x400000 != 0)
        builder.putValue("body", RawValue.Unsigned(reader.readUByte().toLong()))
    if (mask and 0x100000 != 0) {
        builder.putValue("rendermode", RawValue.Unsigned(reader.readUByte().toLong()))
        builder.putValue("renderamt", RawValue.Unsigned(reader.readUByte().toLong()))
        builder.putValue("rendercolor.r", RawValue.Unsigned(reader.readUByte().toLong()))
        builder.putValue("rendercolor.g", RawValue.Unsigned(reader.readUByte().toLong()))
        builder.putValue("rendercolor.b", RawValue.Unsigned(reader.readUByte().toLong()))
        builder.putValue("renderfx", RawValue.Unsigned(reader.readUByte().toLong()))
    }
    val extraNames = listOf("mins[0]", "mins[1]", "mins[2]", "maxs[0]", "maxs[1]", "maxs[2]")
    for ((index, bit) in intArrayOf(1, 2, 4, 8, 0x10, 0x20).withIndex()) {
        if (extra and bit != 0) builder.putValue(extraNames[index], signedShortValue(reader))
    }
}

private fun readBytePacketBody(
    reader: BinaryReader,
    delta: Boolean,
    wide80000: Boolean,
    version: Int,
    context: DemoState,
): EntityPacket {
    val declaredCount = reader.readUShort()
    val deltaFrom = if (delta) reader.readUByte() else null
    val updates = mutableListOf<EntityUpdate>()

    while (true) {
        if (reader.peekBits(32) == 0L) {
            reader.readUInt()
            break
        }

        var mask = reader.readUByte()
        if (mask and 1 != 0) mask = mask or (reader.readUByte() shl 8)
        if (mask and 0x100 != 0) mask = mask or (reader.readUByte() shl 16)
        if (mask and 0x800000 != 0) mask = mask or (reader.readUByte() shl 24)
        var extra = 0
        if (mask and Int.MIN_VALUE != 0) extra = reader.readUByte()
        val number = if (mask and 0x8000 != 0) reader.readUShort() else reader.readUByte()
        if (number >= 2048) {
            throw MalformedMessageException("entity number count $number exceeds limit 2047")
        }

        if (mask and 0x10 != 0) {
            updates.add(EntityUpdate(number, true, false, null, 0, null, null))
        } else {
            val custom = mask and 0x2000 != 0
            val schema = LegacySchemaTable.entity(version, custom)
            val builder = LegacyDeltaBuilder(schema)
            if (custom) {
                readByteCustomFields(reader, mask, builder)
            } else {
                readByteNormalFields(reader, mask, extra, wide80000, builder, context.timeBits)
            }
            updates.add(EntityUpdate(number, false, custom, null, 0, schema, builder.build()))
        }
        if (updates.size > 2 * MAX_PACKET_ENTITIES) {
            throw MalformedMessageException(
                "entity update count ${updates.size} exceeds limit ${2 * MAX_PACKET_ENTITIES}"
            )
        }
    }
    return EntityPacket(declaredCount, deltaFrom, updates)
}

private fun readByteEntityPacket(
    reader: BinaryReader,
    delta: Boolean,
    wide80000: Boolean,
    version: Int,
    context: DemoState,
): NetMessage {
    var packet: EntityPacket? = null
    val raw = reader.captureBytes {
        packet = readBytePacketBody(reader, delta, wide80000, version, context)
    }
    return if (delta) {
        LegacySvcDeltaPacketEntities(raw, packet)
    } else {
        LegacySvcPacketEntities(raw, packet)
    }
}

fun readBytePacketEntitiesV27(
    reader: BinaryReader,
    delta: Boolean,
    context: DemoState,
    version: Int = 27,
): NetMessage = readByteEntityPacket(reader, delta, wide80000 = false, version, context)

fun readBytePacketEntitiesV35(
    reader: BinaryReader,
    delta: Boolean,
    context: DemoState,
    version: Int = 35,
): NetMessage = readByteEntityPacket(reader, delta, wide80000 = true, version, context)

fun readSpawnStaticV41(reader: BinaryReader): ByteArray = reader.captureBytes {
    reader.readBytes(2 + 1 + 1 + 2 + 1 + 9)
    if (reader.readUByte() != 0) {
        reader.readBytes(5)
    }
}

private data class EntityHeaderV38(val number: Int, val mask: Int, val extra: Int)

private fun readEntityHeaderV38(reader: BinaryReader): EntityHeaderV38 {
    var mask = reader.readBits(8).toInt()
    if (mask and 1 != 0) mask = mask or (reader.readBits(8).toInt() shl 8)
    if (mask and 0x100 != 0) mask = mask or (reader.readBits(8).toInt() shl 16)
    if (mask and 0x800000 != 0) mask = mask or (reader.readBits(8).toInt() shl 24)
    var extra = 0
    if (mask and Int.MIN_VALUE != 0) extra = reader.readBits(8).toInt()
    val number =
        if (mask and 0x8000 != 0) reader.readBits(10).toInt() else reader.readBits(8).toInt()
    return EntityHeaderV38(number, mask, extra)
}

private fun readV38CustomFields(
    reader: BinaryReader,
    mask: Int,
    builder: LegacyDeltaBuilder,
) {
    if (mask and 0x2 != 0) builder.putValue("origin[0]", RawValue.Signed(reader.readSBits(16)))
    if (mask and 0x4 != 0) builder.putValue("origin[1]", RawValue.Signed(reader.readSBits(16)))
    if (mask and 0x8 != 0) builder.putValue("origin[2]", RawValue.Signed(reader.readSBits(16)))
    if (mask and 0x20 != 0) builder.putValue("angles[0]", RawValue.Signed(reader.readSBits(16)))
    if (mask and 0x40 != 0) builder.putValue("angles[1]", RawValue.Signed(reader.readSBits(16)))
    if (mask and 0x80 != 0) builder.putValue("angles[2]", RawValue.Signed(reader.readSBits(16)))
    if (mask and 0x200 != 0) {
        builder.putValue("sequence", RawValue.Unsigned(reader.readBits(16)))
        builder.putValue("skin", RawValue.Unsigned(reader.readBits(16)))
    }
    if (mask and 0x400 != 0) builder.putValue("rendermode", RawValue.Unsigned(reader.readBits(8)))
    if (mask and 0x800 != 0) builder.putValue("modelindex", RawValue.Unsigned(reader.readBits(16)))
    if (mask and 0x1000 != 0) builder.putValue("scale", RawValue.Unsigned(reader.readBits(8)))
    if (mask and 0x4000 != 0) builder.putValue("body", RawValue.Unsigned(reader.readBits(8)))
    if (mask and 0x10000 != 0) {
        builder.putValue("rendercolor.r", RawValue.Unsigned(reader.readBits(8)))
        builder.putValue("rendercolor.g", RawValue.Unsigned(reader.readBits(8)))
        builder.putValue("rendercolor.b", RawValue.Unsigned(reader.readBits(8)))
        builder.putValue("renderfx", RawValue.Unsigned(reader.readBits(8)))
    }
    if (mask and 0x20000 != 0) {
        builder.putValue("renderamt", RawValue.Unsigned(reader.readBits(8)))
    }
    if (mask and 0x80000 != 0) builder.putValue("frame", RawValue.Unsigned(reader.readBits(8)))
    if (mask and 0x40000 != 0) builder.putValue("animtime", RawValue.Unsigned(reader.readBits(8)))
}

private fun readV38NormalFields(
    reader: BinaryReader,
    mask: Int,
    extra: Int,
    builder: LegacyDeltaBuilder,
    timeBits: Int,
) {
    if (mask and 0x800 != 0) {
        val wide = reader.readBit()
        val bits = if (wide) 10 else 8
        builder.putValue("modelindex", RawValue.Unsigned(reader.readBits(bits)))
    }
    if (mask and 0x80 != 0) builder.putValue("frame", RawValue.Unsigned(reader.readBits(8)))
    if (mask and 0x40 != 0) builder.putValue("movetype", RawValue.Unsigned(reader.readBits(4)))
    if (mask and 0x40000 != 0) builder.putValue("colormap", RawValue.Unsigned(reader.readBits(16)))
    if (mask and 0x80000 != 0) {
        builder.putValue("skin", RawValue.Unsigned(reader.readBits(8)))
        builder.putValue("solid", RawValue.Unsigned(reader.readBits(3)))
    }
    if (mask and 0x40000000 != 0) builder.putValue("scale", RawValue.Unsigned(reader.readBits(16)))
    if (mask and 0x4000 != 0) builder.putValue("effects", RawValue.Unsigned(reader.readBits(8)))
    if (mask and 0x2 != 0) builder.putValue("origin[0]", RawValue.Signed(reader.readSBits(16)))
    if (mask and 0x200 != 0) {
        builder.putValue("angles[0]", RawValue.Unsigned(reader.readBits(11) shl 5))
    }
    if (mask and 0x4 != 0) builder.putValue("origin[1]", RawValue.Signed(reader.readSBits(16)))
    if (mask and 0x20 != 0) {
        builder.putValue("angles[1]", RawValue.Unsigned(reader.readBits(13) shl 3))
    }
    if (mask and 0x8 != 0) builder.putValue("origin[2]", RawValue.Signed(reader.readSBits(16)))
    if (mask and 0x400 != 0) {
        builder.putValue("angles[2]", RawValue.Unsigned(reader.readBits(11) shl 5))
    }
    if (mask and 0x1000 != 0) {
        builder.putValue("sequence", RawValue.Unsigned(reader.readBits(8)))
        val rawTime = reader.readBits(8).toInt()
        builder.putValue("animtime", legacyTimeWindowValue(rawTime, timeBits))
    }
    if (mask and 0x10000 != 0) {
        builder.putValue("framerate", RawValue.Signed(reader.readSBits(8)))
    }
    val componentBits =
        intArrayOf(
            0x1000000,
            0x2000000,
            0x4000000,
            0x8000000,
            0x10000000,
            0x20000000,
        )
    val componentNames =
        listOf(
            "controller[0]",
            "controller[1]",
            "controller[2]",
            "controller[3]",
            "blending[0]",
            "blending[1]",
        )
    for ((index, bit) in componentBits.withIndex()) {
        if (mask and bit != 0) {
            builder.putValue(componentNames[index], RawValue.Unsigned(reader.readBits(8)))
        }
    }
    if (mask and 0x400000 != 0) builder.putValue("body", RawValue.Unsigned(reader.readBits(8)))
    if (mask and 0x100000 != 0) {
        builder.putValue("rendermode", RawValue.Unsigned(reader.readBits(8)))
        builder.putValue("renderamt", RawValue.Unsigned(reader.readBits(8)))
        builder.putValue("rendercolor.r", RawValue.Unsigned(reader.readBits(8)))
        builder.putValue("rendercolor.g", RawValue.Unsigned(reader.readBits(8)))
        builder.putValue("rendercolor.b", RawValue.Unsigned(reader.readBits(8)))
        builder.putValue("renderfx", RawValue.Unsigned(reader.readBits(8)))
    }
    val extraNames = listOf("mins[0]", "mins[1]", "mins[2]", "maxs[0]", "maxs[1]", "maxs[2]")
    for ((index, bit) in intArrayOf(1, 2, 4, 8, 0x10, 0x20).withIndex()) {
        if (extra and bit != 0) {
            builder.putValue(extraNames[index], RawValue.Signed(reader.readSBits(16)))
        }
    }
    if (extra and 0x40 != 0) builder.putValue("aiment", RawValue.Unsigned(reader.readBits(10)))
}

private fun readPacketEntitiesV38Body(
    reader: BinaryReader,
    context: DemoState,
    version: Int,
    delta: Boolean,
): EntityPacket {
    val declaredCount = reader.readUShort()
    val deltaFrom = if (delta) reader.readUByte() else null
    val updates = mutableListOf<EntityUpdate>()

    while (true) {
        if (reader.peekBits(32) == 0L) {
            reader.readBits(32)
            break
        }
        val header = readEntityHeaderV38(reader)
        if (header.number >= 2048) {
            throw MalformedMessageException(
                "entity number count ${header.number} exceeds limit 2047"
            )
        }
        if (header.mask and 0x10 != 0) {
            updates.add(EntityUpdate(header.number, true, false, null, 0, null, null))
        } else {
            val custom = header.mask and 0x2000 != 0
            val schema = LegacySchemaTable.entity(version, custom)
            val builder = LegacyDeltaBuilder(schema)
            if (custom) {
                readV38CustomFields(reader, header.mask, builder)
            } else {
                readV38NormalFields(
                    reader,
                    header.mask,
                    header.extra,
                    builder,
                    context.timeBits,
                )
            }
            updates.add(
                EntityUpdate(header.number, false, custom, null, 0, schema, builder.build())
            )
        }
        if (updates.size > 2 * MAX_PACKET_ENTITIES) {
            throw MalformedMessageException(
                "entity update count ${updates.size} exceeds limit ${2 * MAX_PACKET_ENTITIES}"
            )
        }
    }
    return EntityPacket(declaredCount, deltaFrom, updates)
}

fun readPacketEntitiesV38(
    reader: BinaryReader,
    context: DemoState,
    version: Int,
    delta: Boolean,
): NetMessage {
    var packet: EntityPacket? = null
    val raw = reader.captureBytes {
        packet = readPacketEntitiesV38Body(reader, context, version, delta)
    }
    return if (delta) {
        LegacySvcDeltaPacketEntities(raw, packet)
    } else {
        LegacySvcPacketEntities(raw, packet)
    }
}

private fun readSpawnBaselineStructV38(reader: BinaryReader) {
    val field10 = reader.readUByte()
    reader.readUShort()
    reader.readUByte()
    reader.readUByte()
    if (field10 == 0) reader.readUShort() else reader.readUByte()
    reader.readUShort()
    reader.readUShort()
    reader.readUByte()
    repeat(3) {
        reader.readUShort()
        reader.readUInt()
        reader.readUShort()
        reader.readUShort()
    }
    repeat(6) { reader.readUByte() }
}

fun readSpawnStaticV38(reader: BinaryReader, version: Int = 38): LegacySvcSpawnStatic {
    val raw = reader.captureBytes {
        readSpawnBaselineStructV38(reader)
    }
    return decodeSpawnStaticV38(raw, version)
}

fun readSpawnBaselineV38(reader: BinaryReader, version: Int = 38): LegacySvcSpawnBaseline {
    val raw = reader.captureBytes {
        reader.readUShort()
        readSpawnBaselineStructV38(reader)
    }
    return decodeSpawnBaselineV38(raw, version)
}
