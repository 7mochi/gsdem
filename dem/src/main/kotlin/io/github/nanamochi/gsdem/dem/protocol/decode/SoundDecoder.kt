package io.github.nanamochi.gsdem.dem.protocol.decode

import com.badlogic.gdx.math.Vector3
import io.github.nanamochi.gsdem.dem.binary.BinaryReader
import io.github.nanamochi.gsdem.dem.message.LegacySvcSound
import io.github.nanamochi.gsdem.dem.message.LegacySvcSoundFade
import io.github.nanamochi.gsdem.dem.message.SvcSound
import io.github.nanamochi.gsdem.dem.message.SvcSpawnStaticSound
import io.github.nanamochi.gsdem.dem.message.types.LegacySound
import io.github.nanamochi.gsdem.dem.message.types.OriginCoord
import io.github.nanamochi.gsdem.dem.message.types.StaticSound

fun readSound(reader: BinaryReader): SvcSound {
    val flags = reader.readBits(9).toInt()
    val volume = if (flags and 1 != 0) reader.readBits(8).toInt() else null
    val attenuation = if (flags and 2 != 0) reader.readBits(8).toInt() else null

    val channel = reader.readBits(3).toInt()
    val entity = reader.readBits(11).toInt()
    val soundIndex = reader.readBits(if (flags and 4 != 0) 16 else 8).toInt()

    val present = List(3) { reader.readBit() }
    val origin = List(3) { index -> if (present[index]) readBitCoord(reader) else null }

    val pitch = if (flags and 8 != 0) reader.readBits(8).toInt() else null
    return SvcSound(flags, volume, attenuation, channel, entity, soundIndex, origin, pitch)
}

fun readSoundV27(reader: BinaryReader): LegacySvcSound {
    lateinit var sound: LegacySound
    val raw = reader.captureBytes {
        val flags = reader.readUByte()
        val volume = if (flags and 1 != 0) reader.readUByte() else null
        val attenuation = if (flags and 2 != 0) reader.readUByte() else null
        val packed = reader.readUShort()
        val channel = packed and 7
        val entity = packed ushr 3
        val soundIndex = if (flags and 4 != 0) reader.readUShort() else reader.readUByte()
        val origin = List(3) { reader.readUShort().toShort().toFloat() / 8f }
        val pitch = if (flags and 8 != 0) reader.readUByte() else null
        sound =
            LegacySound(
                flags,
                volume,
                attenuation,
                channel,
                entity,
                soundIndex,
                origin,
                pitch,
            )
    }
    return LegacySvcSound(raw, sound)
}

fun readSoundFadeV35(reader: BinaryReader): LegacySvcSoundFade =
    LegacySvcSoundFade(
        reader.captureBytes {
            reader.readUByte()
            reader.readUByte()
            reader.readUByte()
            reader.readUByte()
        }
    )

fun readSoundV38(reader: BinaryReader): LegacySvcSound {
    lateinit var sound: LegacySound
    val raw = reader.captureBytes {
        val flags = reader.readBits(9).toInt()
        val volume = if (flags and 1 != 0) reader.readBits(8).toInt() else null
        val attenuation = if (flags and 2 != 0) reader.readBits(8).toInt() else null
        val channel = reader.readBits(3).toInt()
        val entity = reader.readBits(10).toInt()
        val soundIndex = reader.readBits(if (flags and 4 != 0) 16 else 8).toInt()
        val origin = List(3) { reader.readSBits(16).value().toFloat() / 8f }
        val pitch = if (flags and 8 != 0) reader.readBits(8).toInt() else null
        sound =
            LegacySound(
                flags,
                volume,
                attenuation,
                channel,
                entity,
                soundIndex,
                origin,
                pitch,
            )
    }
    return LegacySvcSound(raw, sound)
}

fun readSpawnStaticSound(reader: BinaryReader): SvcSpawnStaticSound {
    val body = reader.readBytes(STATIC_SOUND_BODY_LEN)
    return SvcSpawnStaticSound(body, parseStaticSound(body))
}

private const val STATIC_SOUND_BODY_LEN: Int = 14

fun parseStaticSound(body: ByteArray): StaticSound {
    require(body.size == STATIC_SOUND_BODY_LEN) {
        "spawnstaticsound body is ${body.size} bytes, expected $STATIC_SOUND_BODY_LEN"
    }
    val reader = BinaryReader(body)
    val origin =
        Vector3(
            reader.readUShort().toShort().toFloat() / 8f,
            reader.readUShort().toShort().toFloat() / 8f,
            reader.readUShort().toShort().toFloat() / 8f,
        )
    val soundIndex = reader.readUShort()
    val volume = reader.readUByte().toFloat() / 255f
    val attenuation = reader.readUByte().toFloat() / 64f
    val entity = reader.readUShort()
    val pitch = reader.readUByte()
    val flags = reader.readUByte()
    return StaticSound(origin, soundIndex, volume, attenuation, entity, pitch, flags)
}

private fun readBitCoord(reader: BinaryReader): OriginCoord {
    val hasInt = reader.readBit()
    val hasFrac = reader.readBit()
    if (!hasInt && !hasFrac) return OriginCoord(false, null, null)

    val negative = reader.readBit()
    val int = if (hasInt) reader.readBits(12).toInt() else null
    val frac = if (hasFrac) reader.readBits(3).toInt() else null
    return OriginCoord(negative, int, frac)
}
