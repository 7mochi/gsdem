package io.github.nanamochi.gsdem.dem.protocol.decode

import io.github.nanamochi.gsdem.dem.MAX_SCHEMA_FIELDS
import io.github.nanamochi.gsdem.dem.MalformedDeltaException
import io.github.nanamochi.gsdem.dem.binary.BinaryReader
import io.github.nanamochi.gsdem.dem.message.types.DeltaField
import io.github.nanamochi.gsdem.dem.message.types.DeltaKind
import io.github.nanamochi.gsdem.dem.message.types.DeltaSchema
import io.github.nanamochi.gsdem.dem.message.types.DeltaType
import io.github.nanamochi.gsdem.dem.message.types.DeltaUpdate
import io.github.nanamochi.gsdem.dem.message.types.DeltaValue
import io.github.nanamochi.gsdem.dem.message.types.RawValue
import io.github.nanamochi.gsdem.dem.message.types.SignMagnitude

/** Engine `ReadSBits` reads one sign bit followed by [count] - 1 magnitude bits. */
fun BinaryReader.readSBits(count: Int): SignMagnitude {
    val negative = readBit()
    val magnitude = if (count == 0) 0L else readBits(count - 1)
    return SignMagnitude(negative, magnitude)
}

private fun readFieldValue(reader: BinaryReader, field: DeltaField, timeBaseBits: Int): RawValue =
    when (field.kind) {
        DeltaKind.String -> RawValue.Text(reader.readBitString())
        DeltaKind.TimeWindow8 -> RawValue.TimeWindow(reader.readSBits(8), timeBaseBits)
        DeltaKind.TimeWindowBig -> RawValue.TimeWindow(reader.readSBits(field.bits), timeBaseBits)
        DeltaKind.Angle -> RawValue.Unsigned(reader.readBits(field.bits))
        else ->
            if (field.signed) {
                RawValue.Signed(reader.readSBits(field.bits))
            } else {
                RawValue.Unsigned(reader.readBits(field.bits))
            }
    }

/** Decode one delta against [schema]. */
fun parseDelta(reader: BinaryReader, schema: DeltaSchema, timeBaseBits: Int): DeltaUpdate {
    val maskLen = reader.readBits(3).toInt()
    val mask = IntArray(8)
    for (i in 0 until maskLen) {
        mask[i] = reader.readBits(8).toInt()
    }

    val values = mutableListOf<Pair<Int, RawValue>>()
    for ((i, field) in schema.fields.withIndex()) {
        if (i >= 64) break
        if (mask[i / 8] and (1 shl (i % 8)) != 0) {
            values.add(i to readFieldValue(reader, field, timeBaseBits))
        }
    }

    return DeltaUpdate(maskLen, mask, values)
}

/** Decode the body of `svc_deltadescription` after the name string. */
fun parseDescription(reader: BinaryReader, name: ByteArray, meta: DeltaSchema): DeltaSchema {
    if (name.isEmpty()) throw MalformedDeltaException("empty delta description name")
    val count = reader.readBits(16).toInt()
    if (count > MAX_SCHEMA_FIELDS) {
        throw MalformedDeltaException(
            "schema \"${name.decodeToString()}\" has $count fields (limit $MAX_SCHEMA_FIELDS)"
        )
    }

    val fields = ArrayList<DeltaField>(count)
    repeat(count) {
        val update = parseDelta(reader, meta, 0)
        fun uint(index: Int): Long = (update.get(index) as? RawValue.Unsigned)?.value ?: 0L
        val fieldName = (update.get(1) as? RawValue.Text)?.bytes?.toByteArray() ?: ByteArray(0)
        fields.add(
            DeltaField(
                fieldName,
                DeltaType(uint(0).toInt()),
                uint(2).toInt(),
                uint(3).toInt(),
                uint(4).toInt(),
                uint(5),
                uint(6),
            )
        )
    }

    return DeltaSchema(name, fields)
}

private fun notOne(multiplier: Double): Boolean = multiplier <= 0.9999 || multiplier >= 1.0001

/** Engine conversion for a field value decoded with [field]. */
fun convertDeltaValue(field: DeltaField, raw: RawValue): DeltaValue {
    fun scaled(value: Double): Double {
        var result = value
        val pre = field.premultiply()
        if (notOne(pre)) result /= pre
        val post = field.postmultiply()
        if (notOne(post)) result *= post
        return result
    }

    if (raw is RawValue.Text) return DeltaValue.Bytes(raw.bytes)

    val number =
        when (raw) {
            is RawValue.TimeWindow -> {
                val time = Float.fromBits(raw.baseTimeBits).toDouble()
                val addt = raw.offset.value().toDouble()
                val t =
                    if (field.kind == DeltaKind.TimeWindow8) {
                        (time * 100.0 - addt) / 100.0
                    } else {
                        val pre = field.premultiply()
                        if (notOne(pre)) (time * pre - addt) / pre else time - addt
                    }
                return DeltaValue.Float(t.toFloat())
            }
            is RawValue.Unsigned -> raw.value.toDouble()
            is RawValue.Signed -> raw.value.value().toDouble()
            is RawValue.Text -> error("handled above")
        }

    val signed = field.signed
    return when (field.kind) {
        DeltaKind.Angle ->
            DeltaValue.Float((number * (360.0 / (1L shl field.bits).toDouble())).toFloat())
        DeltaKind.Float -> DeltaValue.Float(scaled(number).toFloat())
        DeltaKind.Byte ->
            if (signed) {
                DeltaValue.Integer(scaled(number).toLong().toByte().toLong())
            } else {
                DeltaValue.Integer(scaled(number).toLong() and 0xFFL)
            }
        DeltaKind.Short ->
            if (signed) {
                DeltaValue.Integer(scaled(number).toLong().toShort().toLong())
            } else {
                DeltaValue.Integer(scaled(number).toLong() and 0xFFFFL)
            }
        DeltaKind.Integer ->
            if (signed) {
                DeltaValue.Integer(scaled(number).toLong().toInt().toLong())
            } else {
                DeltaValue.Integer(scaled(number).toLong() and 0xFFFF_FFFFL)
            }
        else -> DeltaValue.Integer(scaled(number).toLong() and 0xFFFF_FFFFL)
    }
}
