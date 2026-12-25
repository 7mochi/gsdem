package io.github.nanamochi.gsdem.dem.protocol.versions

import io.github.nanamochi.gsdem.dem.message.*
import io.github.nanamochi.gsdem.dem.message.types.MessageType
import io.github.nanamochi.gsdem.dem.protocol.MessageIdMappingV35
import io.github.nanamochi.gsdem.dem.protocol.Protocol
import io.github.nanamochi.gsdem.dem.protocol.ProtocolBuilder
import io.github.nanamochi.gsdem.dem.protocol.decode.*
import io.github.nanamochi.gsdem.dem.protocol.derive
import io.github.nanamochi.gsdem.dem.protocol.encode.writeServerInfoV35

/**
 * Network protocol 35, used by Half-Life 1 WON-era engine builds 738 and 742 (November 1998) and
 * WON build 1000 with demo protocol 4. The opcode table grows to 53 entries, and the byte-oriented
 * messages expand the serverinfo, movevars and delta fields.
 */
val P35: Protocol =
    P27.derive(35) {
        idMapping = MessageIdMappingV35
        firstUserMessage = 53
        registerInbound()
        registerOutbound()
    }

private fun ProtocolBuilder.registerInbound() {
    decode(MessageType.SvcUpdateUserInfo) { reader, _ -> readUpdateUserInfoNoHash(reader) }
    removeDecoder(MessageType.SvcUpdateFrags)
    decode(MessageType.SvcSoundFade) { reader, _ -> readSoundFadeV35(reader) }
    decode(MessageType.SvcClientMaxSpeed) { reader, _ ->
        LegacySvcClientMaxSpeed(reader.readUByte(), reader.readUInt().toInt())
    }
    decode(MessageType.SvcServerInfo) { reader, _ -> readServerInfoV35(reader) }
    decode(MessageType.SvcClientData) { reader, _ -> readClientDataV35(reader) }
    decode(MessageType.SvcPlayerInfo) { reader, _ -> readPlayerInfoV35(reader) }
    decode(MessageType.SvcSpawnStatic) { protocol, reader, _ ->
        readSpawnStaticV35(reader, protocol.version)
    }
    decode(MessageType.SvcSpawnBaseline) { protocol, reader, _ ->
        readSpawnBaselineV35(reader, protocol.version)
    }
    decode(MessageType.SvcPacketEntities) { protocol, reader, context ->
        readBytePacketEntitiesV35(reader, delta = false, context, protocol.version)
    }
    decode(MessageType.SvcDeltaPacketEntities) { protocol, reader, context ->
        readBytePacketEntitiesV35(reader, delta = true, context, protocol.version)
    }
    decode(MessageType.SvcNewMovevars) { reader, _ -> readMoveVarsV35(reader) }
}

private fun ProtocolBuilder.registerOutbound() {
    encode<SvcUpdateUserInfo>(MessageType.SvcUpdateUserInfo) { message, writer, _ ->
        writer.writeUByte(message.slot)
        writer.writeUInt(message.userId)
        writer.writeString(message.info)
    }
    removeEncoder(LegacySvcUpdateName::class)
    removeEncoder(LegacySvcUpdateFrags::class)
    encode<LegacySvcSoundFade>(MessageType.SvcSoundFade) { message, writer, _ ->
        writer.writeBytes(message.raw)
    }
    encode<LegacySvcClientMaxSpeed>(MessageType.SvcClientMaxSpeed) { message, writer, _ ->
        writer.writeUByte(message.slot)
        writer.writeUInt(message.speedBits.toLong() and 0xFFFF_FFFFL)
    }
    encode<LegacySvcServerInfo>(MessageType.SvcServerInfo) { message, writer, _ ->
        writer.writeServerInfoV35(message)
    }
}
