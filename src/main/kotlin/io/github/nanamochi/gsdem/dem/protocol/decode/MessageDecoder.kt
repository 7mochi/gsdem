package io.github.nanamochi.gsdem.dem.protocol.decode

import io.github.nanamochi.gsdem.dem.MalformedMessageException
import io.github.nanamochi.gsdem.dem.binary.BinaryReader
import io.github.nanamochi.gsdem.dem.message.LegacySvcDownload
import io.github.nanamochi.gsdem.dem.message.LegacySvcNextUpload
import io.github.nanamochi.gsdem.dem.message.LegacySvcRestore
import io.github.nanamochi.gsdem.dem.message.LegacySvcUpdateName
import io.github.nanamochi.gsdem.dem.message.SvcCustomization
import io.github.nanamochi.gsdem.dem.message.SvcDecalName
import io.github.nanamochi.gsdem.dem.message.SvcDirector
import io.github.nanamochi.gsdem.dem.message.SvcExec
import io.github.nanamochi.gsdem.dem.message.SvcHltv
import io.github.nanamochi.gsdem.dem.message.SvcLightStyle
import io.github.nanamochi.gsdem.dem.message.SvcNewUserMsg
import io.github.nanamochi.gsdem.dem.message.SvcPings
import io.github.nanamochi.gsdem.dem.message.SvcRestore
import io.github.nanamochi.gsdem.dem.message.SvcSendCvarValue2
import io.github.nanamochi.gsdem.dem.message.SvcSendExtraInfo
import io.github.nanamochi.gsdem.dem.message.SvcUpdateUserInfo
import io.github.nanamochi.gsdem.dem.message.SvcVoiceData
import io.github.nanamochi.gsdem.dem.message.SvcVoiceInit
import io.github.nanamochi.gsdem.dem.message.types.UserMessageDef

fun readCustomizationV27(reader: BinaryReader): SvcCustomization =
    SvcCustomization(
        reader.captureBytes {
            val slot = reader.readUByte()
            if (slot in 0..31) {
                reader.readUByte()
                reader.readString()
                reader.readUShort()
                reader.readUInt()
                val flags = reader.readUByte()
                if (flags and 4 != 0) reader.readBytes(16)
            }
        }
    )

fun readRestoreV27(reader: BinaryReader): LegacySvcRestore =
    LegacySvcRestore(reader.captureBytes { reader.readString() })

fun readDownloadV27(reader: BinaryReader): LegacySvcDownload =
    LegacySvcDownload(
        reader.captureBytes {
            reader.readUShort()
            reader.readUShort()
            reader.readUInt()
            reader.readUByte()
        }
    )

fun readNextUploadV27(reader: BinaryReader): LegacySvcNextUpload =
    LegacySvcNextUpload(reader.captureBytes {})

fun readRestoreV41(reader: BinaryReader): SvcRestore {
    val save = reader.readString()
    val count = reader.readUByte()
    val maps = ArrayList<ByteArray>(count)
    repeat(count) { maps.add(reader.readString()) }
    return SvcRestore(save, maps)
}

fun readCustomizationV41(reader: BinaryReader): SvcCustomization =
    SvcCustomization(
        reader.captureBytes {
            reader.readBytes(2)
            reader.readString()
            reader.readBytes(2 + 4)
            if (reader.readUByte() and 4 != 0) {
                reader.readBytes(16)
            }
        }
    )

fun readLightStyle(reader: BinaryReader): SvcLightStyle {
    val index = reader.readUByte()
    val style = reader.readString()
    return SvcLightStyle(index, style)
}

fun readDecalName(reader: BinaryReader): SvcDecalName {
    val index = reader.readUByte()
    val name = reader.readString()
    return SvcDecalName(index, name)
}

fun readNewUserMsg(reader: BinaryReader): SvcNewUserMsg {
    val id = reader.readUByte()
    val size = reader.readUByte()
    val name = reader.readBytes(16)
    return SvcNewUserMsg(id, UserMessageDef(name, if (size != 255) size else null))
}

fun readUpdateNameV27(reader: BinaryReader): LegacySvcUpdateName {
    val raw = reader.readUByte()
    val name = reader.readString()
    return LegacySvcUpdateName(raw and 0x7F, name, raw and 0x80 != 0)
}

fun readUpdateUserInfoNoHash(reader: BinaryReader): SvcUpdateUserInfo {
    val slot = reader.readUByte()
    val userId = reader.readUInt()
    val info = reader.readString()
    return SvcUpdateUserInfo(slot, userId, info, ByteArray(0))
}

fun readUpdateUserInfoV45(reader: BinaryReader): SvcUpdateUserInfo {
    val slot = reader.readUByte()
    val userId = reader.readUInt()
    val info = reader.readString()
    val hash = reader.readBytes(16)
    return SvcUpdateUserInfo(slot, userId, info, hash)
}

fun readPingsV41(reader: BinaryReader): SvcPings {
    val packed = mutableListOf<Long>()
    while (reader.readBit()) {
        packed.add(reader.readBits(24))
        if (packed.size > 64) {
            throw MalformedMessageException("ping count ${packed.size} exceeds limit 64")
        }
    }
    return SvcPings(packed)
}

fun readHltvV45(reader: BinaryReader): SvcHltv {
    val command = reader.readUByte()
    if (command != 0) {
        throw MalformedMessageException("svc_hltv command $command (only HLTV_ACTIVE is known)")
    }
    return SvcHltv(command)
}

fun readDirectorV45(reader: BinaryReader): SvcDirector {
    val count = reader.readUByte()
    return SvcDirector(reader.readBytes(count))
}

fun readVoiceDataV45(reader: BinaryReader): SvcVoiceData {
    val slot = reader.readUByte()
    val count = reader.readUShort()
    return SvcVoiceData(slot, reader.readBytes(count))
}

fun readSendExtraInfoV45(reader: BinaryReader): SvcSendExtraInfo {
    val fallbackDir = reader.readString()
    val canCheat = reader.readUByte()
    return SvcSendExtraInfo(fallbackDir, canCheat)
}

fun readVoiceInitV47(reader: BinaryReader): SvcVoiceInit {
    val codec = reader.readString()
    val quality = reader.readUByte()
    return SvcVoiceInit(codec, quality)
}

fun readSendCvarValue2V48(reader: BinaryReader): SvcSendCvarValue2 {
    val request = reader.readUInt()
    val name = reader.readString()
    return SvcSendCvarValue2(request, name)
}

fun readExecV48(reader: BinaryReader): SvcExec {
    val kind = reader.readUByte()
    val option = if (kind == 1) reader.readUByte() else null
    return SvcExec(kind, option)
}
