package io.github.nanamochi.gsdem.dem.protocol.decode

import com.badlogic.gdx.math.Vector3
import io.github.nanamochi.gsdem.dem.binary.BinaryReader
import io.github.nanamochi.gsdem.dem.message.LegacySvcPlayerInfo
import io.github.nanamochi.gsdem.dem.message.types.FL_CLIENT
import io.github.nanamochi.gsdem.dem.message.types.FL_DUCKING
import io.github.nanamochi.gsdem.dem.message.types.FL_FROZEN
import io.github.nanamochi.gsdem.dem.message.types.FL_ONTRAIN
import io.github.nanamochi.gsdem.dem.message.types.FL_SPECTATOR
import io.github.nanamochi.gsdem.dem.message.types.FL_WATERJUMP
import io.github.nanamochi.gsdem.dem.message.types.LegacyPlayerDetails
import io.github.nanamochi.gsdem.dem.message.types.LegacyPlayerState

private fun readLegacyOriginCoordinate(reader: BinaryReader): Float {
    val raw = reader.readUShort().toShort().toInt()
    return raw * 0.125f
}

private fun BinaryReader.readPlayerStateFields() {
    val flags = readUByte()
    if (flags and 1 != 0) readUShort()
    if (flags and 2 != 0) readUShort()
    if (flags and 4 != 0) readUByte()
    if (flags and 8 != 0) readUInt()
    if (flags and 0x10 != 0) readUInt()
    if (flags and 0x20 != 0) readUInt()
    if (flags and 0x40 != 0) readUShort()
    if (flags and 0x80 != 0) readUByte()
    readUByte()
    readUByte()
}

private fun BinaryReader.readPlayerInfoV27Fields(
    extra: Boolean
): Pair<LegacyPlayerState, ByteArray> {
    var state: LegacyPlayerState? = null
    val raw = captureBytes {
        val slot = readUByte()
        val mask = readUInt().toInt()
        readUInt()
        val origin =
            Vector3(
                readLegacyOriginCoordinate(this),
                readLegacyOriginCoordinate(this),
                readLegacyOriginCoordinate(this),
            )
        readUByte()
        if (mask and 1 != 0) readUByte()
        if (mask and 2 != 0) readPlayerStateFields()
        for (bit in intArrayOf(0x4, 0x8, 0x10)) {
            if (mask and bit != 0) readUShort()
        }
        if (mask and 0x20 != 0) readUShort()
        if (mask and 0x40 != 0) readUByte()
        if (mask and 0x80 != 0) readUByte()
        if (mask and 0x100 != 0) {
            if (extra) readUByte() else readUShort()
        }
        if (mask and 0x1000 != 0) readUByte()
        if (mask and 0x2000 != 0) {
            readUByte()
            readUByte()
        }
        if (mask and 0x4000 != 0) repeat(6) { readUByte() }
        if (mask and 0x8000 != 0) readUByte()
        for (bit in intArrayOf(0x10000, 0x20000, 0x40000, 0x80000, 0x100000, 0x200000, 0x400000)) {
            if (mask and bit != 0) readUByte()
        }
        if (mask and 0x800000 != 0) repeat(3) { readUShort() }
        if (mask and 0x1000000 != 0) readUShort()
        if (mask and 0x2000000 != 0) {
            if (extra) readUInt() else readUShort()
        }
        if (!extra && mask and 0x4000000 != 0) readUByte()
        state = LegacyPlayerState(slot and 0x7F, mask, origin)
    }
    return state!! to raw
}

fun readPlayerInfoV27(reader: BinaryReader): LegacySvcPlayerInfo {
    val (state, raw) = reader.readPlayerInfoV27Fields(extra = true)
    return LegacySvcPlayerInfo(raw, state)
}

fun readPlayerInfoV35(reader: BinaryReader): LegacySvcPlayerInfo {
    val (state, raw) = reader.readPlayerInfoV27Fields(extra = false)
    return LegacySvcPlayerInfo(raw, state)
}

private fun readLegacyMaskV38(reader: BinaryReader): Int {
    var mask = reader.readUByte()
    if (mask and 0x80 != 0) mask = mask or (reader.readUByte() shl 8)
    if (mask and 0x8000 != 0) mask = mask or (reader.readUByte() shl 16)
    if (mask and 0x800000 != 0) mask = mask or (reader.readUByte() shl 24)
    return mask
}

private fun readLegacyAngle(reader: BinaryReader, bits: Int, scale: Float): Float {
    var angle = reader.readBits(bits).toFloat() * scale
    if (angle > 180f) angle -= 360f
    if (angle < -180f) angle += 360f
    return angle
}

private fun readLegacyPhysFlags(physBits: Int): Int {
    var flags = FL_CLIENT
    if (physBits and 1 != 0) flags = flags or FL_ONTRAIN
    if (physBits and 2 != 0) flags = flags or FL_DUCKING
    if (physBits and 4 != 0) flags = flags or FL_FROZEN
    if (physBits and 8 != 0) flags = flags or FL_SPECTATOR
    if (physBits and 0x10 != 0) flags = flags or FL_WATERJUMP
    return flags
}

private fun readPlayerInfoV38Fields(
    reader: BinaryReader,
    originBits: Int,
    originScale: Float,
): LegacySvcPlayerInfo {
    var state: LegacyPlayerState? = null
    val raw = reader.captureBytes {
        val mask = readLegacyMaskV38(reader)
        val playerNum = reader.readBits(6).toInt()
        val physFlags = readLegacyPhysFlags(reader.readBits(5).toInt())
        val origin =
            Vector3(
                reader.readSBits(originBits).value() * originScale,
                reader.readSBits(originBits).value() * originScale,
                reader.readSBits(originBits).value() * originScale,
            )
        val frame = reader.readBits(8).toInt()

        var pitch = 0f
        var yaw = 0f
        var roll = 0f
        if (mask and 1 != 0) {
            val flags = reader.readBits(8).toInt()
            if (flags and 1 != 0) pitch = readLegacyAngle(reader, 10, 360f / 1024f)
            if (flags and 2 != 0) yaw = readLegacyAngle(reader, 10, 360f / 1024f)
            if (flags and 4 != 0) roll = readLegacyAngle(reader, 6, 360f / 64f)
            if (flags and 8 != 0) reader.readBits(8)
            if (flags and 0x10 != 0) reader.readBits(8)
            if (flags and 0x20 != 0) reader.readBits(8)
            if (flags and 0x40 != 0) reader.readBits(16)
            if (flags and 0x80 != 0) reader.readBits(8)
            reader.readBits(6)
            reader.readBits(8)
        }
        if (mask and 0x10 != 0) reader.readBits(8)
        val velocityBits = if (originBits == 16) 9 else 14
        if (mask and 0x20 != 0) {
            reader.readSBits(velocityBits)
            reader.readSBits(velocityBits)
        }
        if (mask and 0x400 != 0) reader.readSBits(velocityBits)

        val modelIndex =
            when {
                mask and 0x100 != 0 -> reader.readBits(10).toInt()
                mask and 2 != 0 -> reader.readBits(8).toInt()
                else -> null
            }
        val skin = if (mask and 0x1000000 != 0) reader.readBits(8).toInt() else 0
        val effects = if (mask and 0x1000 != 0) reader.readBits(8).toInt() else 0
        val weaponModel =
            when {
                mask and 0x200 != 0 -> reader.readBits(10).toInt()
                mask and 0x40 != 0 -> reader.readBits(8).toInt()
                else -> 0
            }
        val moveType = if (mask and 0x10000000 != 0) reader.readBits(4).toInt() else 3

        var sequence: Int? = null
        var animTimeRaw: Int? = null
        if (mask and 4 != 0) {
            sequence = reader.readBits(8).toInt()
            animTimeRaw = reader.readBits(8).toInt()
        }

        var renderMode = 0
        var renderAmount = 0
        var renderColorR = 0
        var renderColorG = 0
        var renderColorB = 0
        var renderFx = 0
        if (mask and 0x4000000 != 0) {
            renderMode = reader.readBits(8).toInt()
            renderAmount = reader.readBits(8).toInt()
            renderColorR = reader.readBits(8).toInt()
            renderColorG = reader.readBits(8).toInt()
            renderColorB = reader.readBits(8).toInt()
            renderFx = reader.readBits(8).toInt()
        }
        val frameRate = if (mask and 0x2000 != 0) reader.readBits(8).toFloat() / 16f else 1f
        val body = if (mask and 0x400000 != 0) reader.readBits(8).toInt() else 0
        val controllers =
            List(4) { index ->
                if (mask and (0x10000 shl index) != 0) reader.readBits(8).toInt() else 0
            }
        val blending =
            List(2) { index ->
                if (mask and (0x100000 shl index) != 0) reader.readBits(8).toInt() else 0
            }
        val baseVelocity =
            if (mask and 0x4000 != 0) {
                Vector3(
                    reader.readSBits(16).value().toFloat() / 8f,
                    reader.readSBits(16).value().toFloat() / 8f,
                    reader.readSBits(16).value().toFloat() / 8f,
                )
            } else {
                Vector3(0f, 0f, 0f)
            }
        val friction =
            if (mask and 0x2000000 != 0) reader.readSBits(16).value().toFloat() / 8f else 1f
        if (mask and 0x800 != 0) {
            reader.readBits(12)
            reader.readBits(6)
        }
        val gaitSequence = if (mask and 8 != 0) reader.readBits(8).toInt() else 0

        state =
            LegacyPlayerState(
                playerNum,
                mask,
                origin,
                LegacyPlayerDetails(
                    physFlags = physFlags,
                    frame = frame,
                    viewAngles = Vector3(pitch, yaw, roll),
                    modelIndex = modelIndex,
                    skin = skin,
                    effects = effects,
                    weaponModel = weaponModel,
                    moveType = moveType,
                    sequence = sequence,
                    animTimeRaw = animTimeRaw,
                    renderMode = renderMode,
                    renderAmount = renderAmount,
                    renderColorR = renderColorR,
                    renderColorG = renderColorG,
                    renderColorB = renderColorB,
                    renderFx = renderFx,
                    frameRate = frameRate,
                    body = body,
                    controllers = controllers,
                    blending = blending,
                    baseVelocity = baseVelocity,
                    friction = friction,
                    gaitSequence = gaitSequence,
                ),
            )
    }
    return LegacySvcPlayerInfo(raw, state)
}

fun readPlayerInfoV38(reader: BinaryReader): LegacySvcPlayerInfo =
    readPlayerInfoV38Fields(reader, originBits = 16, originScale = 1f / 8f)

fun readPlayerInfoV39(reader: BinaryReader): LegacySvcPlayerInfo =
    readPlayerInfoV38Fields(reader, originBits = 18, originScale = 1f / 32f)
