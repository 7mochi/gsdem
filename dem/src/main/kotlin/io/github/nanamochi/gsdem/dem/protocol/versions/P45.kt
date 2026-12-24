package io.github.nanamochi.gsdem.dem.protocol.versions

import io.github.nanamochi.gsdem.dem.binary.BitOrder
import io.github.nanamochi.gsdem.dem.message.*
import io.github.nanamochi.gsdem.dem.message.types.MessageType
import io.github.nanamochi.gsdem.dem.protocol.MessageIdMappingV45
import io.github.nanamochi.gsdem.dem.protocol.Protocol
import io.github.nanamochi.gsdem.dem.protocol.ProtocolBuilder
import io.github.nanamochi.gsdem.dem.protocol.decode.readDirectorV45
import io.github.nanamochi.gsdem.dem.protocol.decode.readEntities
import io.github.nanamochi.gsdem.dem.protocol.decode.readHltvV45
import io.github.nanamochi.gsdem.dem.protocol.decode.readSendExtraInfoV45
import io.github.nanamochi.gsdem.dem.protocol.decode.readServerInfoV45
import io.github.nanamochi.gsdem.dem.protocol.decode.readUpdateUserInfoV45
import io.github.nanamochi.gsdem.dem.protocol.decode.readVoiceDataV45
import io.github.nanamochi.gsdem.dem.protocol.derive
import io.github.nanamochi.gsdem.dem.protocol.encode.writeDirectorV45
import io.github.nanamochi.gsdem.dem.protocol.encode.writeEntities
import io.github.nanamochi.gsdem.dem.protocol.encode.writeRaw32
import io.github.nanamochi.gsdem.dem.protocol.encode.writeServerInfoV45
import io.github.nanamochi.gsdem.dem.protocol.encode.writeVoiceDataV45

/**
 * Network protocol 45, used with demo protocol 5 by WON builds 1108 and 1109 and engine build 1792
 * (September 2001). Bit-packed fields switch to LSB-first, and serverinfo, updateuserinfo and
 * entity packets use the modern layouts. Build 1109 uses the director message and timescale, where
 * builds 1108 and 1792 use listen and have no timescale.
 */
val P45: Protocol =
    P43.derive(45) {
        bitOrder = BitOrder.LsbFirst
        idMapping = MessageIdMappingV45
        registerInbound()
        registerOutbound()
    }

private fun ProtocolBuilder.registerInbound() {
    decode(MessageType.SvcServerInfo) { reader, _ -> readServerInfoV45(reader) }
    decode(MessageType.SvcUpdateUserInfo) { reader, _ -> readUpdateUserInfoV45(reader) }
    decode(MessageType.SvcPacketEntities) { reader, context ->
        SvcPacketEntities(readEntities(reader, context, delta = false))
    }
    decode(MessageType.SvcDeltaPacketEntities) { reader, context ->
        SvcDeltaPacketEntities(readEntities(reader, context, delta = true))
    }
    decode(MessageType.SvcHltv) { reader, _ -> readHltvV45(reader) }
    decode(MessageType.SvcDirector) { reader, _ -> readDirectorV45(reader) }
    decode(MessageType.SvcVoiceInit) { reader, _ ->
        SvcVoiceInit(reader.readString(), quality = 0)
    }
    decode(MessageType.SvcVoiceData) { reader, _ -> readVoiceDataV45(reader) }
    decode(MessageType.SvcSendExtraInfo) { reader, _ -> readSendExtraInfoV45(reader) }
    decode(MessageType.SvcTimeScale) { reader, _ -> SvcTimeScale(reader.readUInt().toInt()) }
}

private fun ProtocolBuilder.registerOutbound() {
    encode<SvcServerInfo>(MessageType.SvcServerInfo) { message, writer, _ ->
        writer.writeServerInfoV45(message)
    }
    encode<SvcUpdateUserInfo>(MessageType.SvcUpdateUserInfo) { message, writer, _ ->
        writer.writeUByte(message.slot)
        writer.writeUInt(message.userId)
        writer.writeString(message.info)
        writer.writeBytes(message.hash)
    }
    encode<SvcPacketEntities>(MessageType.SvcPacketEntities) { message, writer, context ->
        writer.writeEntities(message.packet, full = true, context)
    }
    encode<SvcDeltaPacketEntities>(MessageType.SvcDeltaPacketEntities) { message, writer, context ->
        writer.writeEntities(message.packet, full = false, context)
    }
    encode<SvcHltv>(MessageType.SvcHltv) { message, writer, _ ->
        writer.writeUByte(message.command)
    }
    encode<SvcDirector>(MessageType.SvcDirector) { message, writer, _ ->
        writer.writeDirectorV45(message)
    }
    encode<SvcVoiceInit>(MessageType.SvcVoiceInit) { message, writer, _ ->
        writer.writeString(message.codec)
    }
    encode<SvcVoiceData>(MessageType.SvcVoiceData) { message, writer, _ ->
        writer.writeVoiceDataV45(message)
    }
    encode<SvcSendExtraInfo>(MessageType.SvcSendExtraInfo) { message, writer, _ ->
        writer.writeString(message.fallbackDir)
        writer.writeUByte(message.canCheat)
    }
    encode<SvcTimeScale>(MessageType.SvcTimeScale) { message, writer, _ ->
        writer.writeRaw32(message.bits)
    }
}
