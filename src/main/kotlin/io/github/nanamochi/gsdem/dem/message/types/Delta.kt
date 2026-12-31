package io.github.nanamochi.gsdem.dem.message.types

import io.github.nanamochi.gsdem.MalformedDeltaException
import io.github.nanamochi.gsdem.MalformedMessageException
import io.github.nanamochi.gsdem.dem.protocol.decode.convertDeltaValue
import kotlin.jvm.JvmInline
import kotlinx.io.bytestring.ByteString
import kotlinx.io.bytestring.decodeToString

/** Field values of one struct instance by offset. Missing offsets read as zero. */
data class Delta(val entries: List<Entry> = emptyList()) {
    data class Entry(val offset: Int, val field: DeltaField, val raw: RawValue)

    val size: Int
        get() = entries.size

    val isEmpty: Boolean
        get() = entries.isEmpty()

    /** Converted value of the named field of [schema], zero when absent. */
    fun value(schema: DeltaSchema, name: String): DeltaValue? =
        valueAt(schema, schema.fieldIndex(name) ?: return null)

    /**
     * Applies [update] for [schema]. Fields in [update] take the new value. Other fields keep the
     * offset value from this delta, and offsets outside [schema] are ignored.
     */
    fun applyUpdate(schema: DeltaSchema, update: DeltaUpdate): Delta {
        val sentByIndex = HashMap<Int, RawValue>(update.values.size)
        for ([index, raw] in update.values) sentByIndex[index] = raw

        val merged = ArrayList<Entry>(schema.fields.size)
        for ([index, field] in schema.fields.withIndex()) {
            val raw = sentByIndex[index]
            if (raw != null) {
                merged.add(Entry(field.offset, field, raw))
            } else {
                val fromBase = entry(field.offset)
                if (fromBase != null) merged.add(fromBase)
            }
        }

        merged.sortBy { it.offset }
        val dedup = ArrayList<Entry>(merged.size)
        for (entry in merged) {
            if (dedup.isEmpty() || dedup.last().offset != entry.offset) {
                dedup.add(entry)
            }
        }
        return Delta(dedup)
    }

    private fun entry(offset: Int): Entry? {
        var low = 0
        var high = entries.size - 1
        while (low <= high) {
            val mid = (low + high) ushr 1
            val candidate = entries[mid]
            when {
                candidate.offset == offset -> return candidate
                candidate.offset < offset -> low = mid + 1
                else -> high = mid - 1
            }
        }
        return null
    }

    private fun valueAt(schema: DeltaSchema, index: Int): DeltaValue? {
        val field = schema.fields.getOrNull(index) ?: return null
        val found = entry(field.offset)
        if (found != null) return convertDeltaValue(found.field, found.raw)

        return when (field.kind) {
            DeltaKind.String -> DeltaValue.Bytes(ByteArray(0))
            DeltaKind.Float,
            DeltaKind.Angle,
            DeltaKind.TimeWindow8,
            DeltaKind.TimeWindowBig -> DeltaValue.Float(0f)
            else -> DeltaValue.Integer(0)
        }
    }
}

/** Transmitted mask and field values of one decoded delta. */
data class DeltaUpdate(
    val maskLen: Int,
    val mask: List<Int>,
    /** (field index, value) in field order. */
    val values: List<Pair<Int, RawValue>>,
) {
    constructor(
        maskLen: Int,
        mask: IntArray,
        values: List<Pair<Int, RawValue>>,
    ) : this(maskLen, mask.toList(), values)

    fun get(index: Int): RawValue? = values.firstOrNull { it.first == index }?.second
}

/** Converted field value. */
sealed interface DeltaValue {
    data class Integer(val value: Long) : DeltaValue

    data class Float(val value: kotlin.Float) : DeltaValue

    data class Bytes(val bytes: ByteString) : DeltaValue {
        constructor(bytes: ByteArray) : this(ByteString(bytes))
    }

    fun asF64(): Double? =
        when (this) {
            is Integer -> value.toDouble()
            is Float -> value.toDouble()
            is Bytes -> null
        }

    fun asI64(): Long? =
        when (this) {
            is Integer -> value
            is Float -> value.toLong()
            is Bytes -> null
        }
}

/** A sign-magnitude value as transmitted. Negative zero is representable. */
data class SignMagnitude(val negative: Boolean, val magnitude: Long) {
    fun value(): Long = if (negative) -magnitude else magnitude
}

/** A field value exactly as transmitted. */
sealed interface RawValue {
    data class Unsigned(val value: Long) : RawValue

    data class Signed(val value: SignMagnitude) : RawValue

    data class Text(val bytes: ByteString) : RawValue {
        constructor(bytes: ByteArray) : this(ByteString(bytes))
    }

    /** Time-window offset from the server time of the same packet. */
    data class TimeWindow(val offset: SignMagnitude, val baseTimeBits: Int) : RawValue
}

/** `fieldType` flags of a delta schema field. */
@JvmInline
value class DeltaType(val bits: Int) {
    val hasSigned: Boolean
        get() = bits and Signed.bits != 0

    fun baseBits(): Int = bits and Signed.bits.inv()

    operator fun plus(other: DeltaType): DeltaType = DeltaType(bits or other.bits)

    companion object {
        val Byte = DeltaType(1 shl 0)
        val Short = DeltaType(1 shl 1)
        val Float = DeltaType(1 shl 2)
        val Integer = DeltaType(1 shl 3)
        val Angle = DeltaType(1 shl 4)
        val TimeWindow8 = DeltaType(1 shl 5)
        val TimeWindowBig = DeltaType(1 shl 6)
        val String = DeltaType(1 shl 7)
        val Signed = DeltaType(Int.MIN_VALUE)
    }
}

/** Logical type of a delta schema field after removing the signed flag. */
enum class DeltaKind {
    Byte,
    Short,
    Float,
    Integer,
    Angle,
    TimeWindow8,
    TimeWindowBig,
    String,
}

/** Named delta schema transmitted by `svc_deltadescription`. */
data class DeltaSchema(
    val name: ByteString,
    val fields: List<DeltaField>,
) {
    constructor(name: ByteArray, fields: List<DeltaField>) : this(ByteString(name), fields)

    private val fieldsByName: Map<String, Int> by lazy {
        fields.withIndex().associate { [index, field] -> field.name.decodeToString() to index }
    }

    fun nameLossy(): String = name.decodeToString()

    fun fieldIndex(name: String): Int? = fieldsByName[name]
}

/** One field of a delta schema. */
data class DeltaField(
    val name: ByteString,
    val flags: DeltaType,
    val offset: Int,
    val size: Int,
    val bits: Int,
    val premultiplyRaw: Long,
    val postmultiplyRaw: Long,
) {
    constructor(
        name: ByteArray,
        flags: DeltaType,
        offset: Int,
        size: Int,
        bits: Int,
        premultiplyRaw: Long,
        postmultiplyRaw: Long,
    ) : this(ByteString(name), flags, offset, size, bits, premultiplyRaw, postmultiplyRaw)

    val kind: DeltaKind =
        when (flags.baseBits()) {
            DeltaType.Byte.bits -> DeltaKind.Byte
            DeltaType.Short.bits -> DeltaKind.Short
            DeltaType.Float.bits -> DeltaKind.Float
            DeltaType.Integer.bits -> DeltaKind.Integer
            DeltaType.Angle.bits -> DeltaKind.Angle
            DeltaType.TimeWindow8.bits -> DeltaKind.TimeWindow8
            DeltaType.TimeWindowBig.bits -> DeltaKind.TimeWindowBig
            DeltaType.String.bits -> DeltaKind.String
            else ->
                throw MalformedDeltaException(
                    "field \"${name.decodeToString()}\": unsupported field type " +
                        "0x${flags.bits.toUInt().toString(16)}",
                )
        }

    init {
        val needsBits = kind != DeltaKind.String && kind != DeltaKind.TimeWindow8
        if (needsBits && bits !in 1..32) {
            throw MalformedDeltaException(
                "field \"${name.decodeToString()}\": $bits significant bits is out of range",
            )
        }
    }

    val signed: Boolean
        get() = flags.hasSigned

    fun premultiply(): Double = multiplier(premultiplyRaw)

    fun postmultiply(): Double = multiplier(postmultiplyRaw)

    fun nameLossy(): String = name.decodeToString()
}

/** The fixed schema used to transmit field descriptions. */
fun metaSchema(): DeltaSchema {
    fun field(name: String, flags: DeltaType, bits: Int, pre: Long): DeltaField =
        DeltaField(name.encodeToByteArray(), flags, 0, 0, bits, pre, 4000)

    return DeltaSchema(
        "delta_description_t".encodeToByteArray(),
        listOf(
            field("fieldType", DeltaType.Integer, 32, 4000),
            field("fieldName", DeltaType.String, 1, 4000),
            field("fieldOffset", DeltaType.Integer, 16, 4000),
            field("fieldSize", DeltaType.Integer, 8, 4000),
            field("significant_bits", DeltaType.Integer, 8, 4000),
            field("premultiply", DeltaType.Float, 32, 4000L * 4000L),
            field("postmultiply", DeltaType.Float, 32, 4000L * 4000L),
        ),
    )
}

/** The parts of decoder state that change how later bytes are parsed. */
data class DemoState(
    val meta: DeltaSchema,
    val schema: (String) -> DeltaSchema?,
    val userMessages: List<UserMessageDef?>,
    val maxClients: Int,
    val instancedBaselines: Int,
    val hltv: Boolean,
    val timeBits: Int,
) {
    fun requireSchema(name: String): DeltaSchema =
        schema(name) ?: throw MalformedMessageException("missing delta schema \"$name\"")

    fun entitySchema(number: Int, custom: Boolean): DeltaSchema {
        val name =
            when {
                custom -> "custom_entity_state_t"
                number in 1..maxClients -> "entity_state_player_t"
                else -> "entity_state_t"
            }
        return requireSchema(name)
    }
}

private fun multiplier(raw: Long): Double = ((raw.toDouble() / 4000.0).toFloat()).toDouble()
